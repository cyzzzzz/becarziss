# 1.4.1 manual rotation uses the WindowManager policy for the physical cover.
# These settings survive process death. Keep the pre-session state until restored.
ROTATION_DIR=/data/local/tmp/flip7safe.rotation

rotation_error() {
    printf 'cover rotation: %s\n' "$*" >&2
    return 1
}

rotation_identity() {
    [ "${COVER_DISPLAY:-1}" = 1 ] &&
        [ "$(getprop ro.product.model)" = SM-F7660 ] &&
        wm size -d 1 | grep -qx 'Physical size: 948x1048'
}

rotation_screen_on() {
    cover_state=$({ dumpsys display && echo __ROTATION_DUMP_OK__; } | sed -nE '
        /^__ROTATION_DUMP_OK__$/p
        /^[[:space:]]*mBaseDisplayInfo=.*displayId 1,/s/^.*[, ]state ([A-Z_]+),.*committedState ([A-Z_]+)[, }].*$/\1 \2/p')
    [ "$cover_state" = 'ON ON
__ROTATION_DUMP_OK__' ]
}

rotation_active_mode() {
    case "$(current_mode)" in cover|dual) return 0 ;; *) return 1 ;; esac
}

rotation_open_lock() {
    umask 077
    [ ! -L "$ROTATION_DIR" ] && mkdir -p "$ROTATION_DIR" || return 1
    [ ! -L "$ROTATION_DIR/lock" ] || return 1
    exec 8>>"$ROTATION_DIR/lock" || return 1
    flock -x 8 || return 1
    record="$ROTATION_DIR/original"
}

# Read only display 1's DisplayContent. Accept the Samsung configuration field
# and the AOSP DisplayRotation dump. mUserRotation is needed even in free mode.
rotation_window_fields() {
    # The first pass retains only the target DisplayContent (and the end marker).
    # In the second pass limit configuration to the display header: child tasks
    # also dump overrideConfig, even when the actual display has not rotated.
    dump=$({ dumpsys window displays && echo __ROTATION_DUMP_OK__; } | sed -nE '
        /^__ROTATION_DUMP_OK__$/p
        /^[[:space:]]*Display: mDisplayId=1([[:space:]]|$)/,/^[[:space:]]*Display: mDisplayId=[0-9]+([[:space:]]|$)/ {
            /^[[:space:]]*Display: mDisplayId=1([[:space:]]|$)/p
            /^[[:space:]]*(mLayoutSeq=|Display areas |Task display areas |DisplayRotation[[:space:]]*$)/p
            /^[[:space:]]*(mOverrideConfig|overrideConfig)=/p
            /^[[:space:]]*(mRotation|mUserRotationMode)=/p
        }')
    case "$dump" in *'
__ROTATION_DUMP_OK__') ;; *) return 1 ;; esac
    printf '%s\n' "$dump" | sed -nE '
        1,/^[[:space:]]*(mLayoutSeq=|Display areas |Task display areas |DisplayRotation[[:space:]]*$)/ {
            s/^[[:space:]]*(mOverrideConfig|overrideConfig)=.*mDisplayRotation=(ROTATION_[0-9]+|[0-3])([[:space:],}].*|$)/config \2/p
        }
        /^[[:space:]]*DisplayRotation[[:space:]]*$/,$ {
            s/^[[:space:]]*mRotation=(ROTATION_[0-9]+|[0-3])([[:space:]].*|$)/actual \1/p
            s/^[[:space:]]*mUserRotationMode=[A-Z_]+ mUserRotation=(ROTATION_[0-9]+|[0-3])([[:space:]].*|$)/saved \1/p
        }'
}

rotation_index() {
    case "$1" in
        0|ROTATION_0) echo 0 ;;
        1|ROTATION_90) echo 1 ;;
        2|ROTATION_180) echo 2 ;;
        3|ROTATION_270) echo 3 ;;
        *) return 1 ;;
    esac
}

rotation_actual() {
    fields=$(rotation_window_fields)
    angle=$(printf '%s\n' "$fields" | sed -n 's/^actual //p' | head -n 1)
    if [ -z "$angle" ]; then
        angle=$(printf '%s\n' "$fields" | sed -n 's/^config //p' | head -n 1)
    fi
    rotation_index "$angle"
}

rotation_valid_record() {
    case "$original_mode" in free|lock) ;; *) return 1 ;; esac
    case "$original_angle" in 0|1|2|3) ;; *) return 1 ;; esac
    case "$original_fixed" in default|disabled|enabled|enabled_if_no_auto_rotation) ;; *) return 1 ;; esac
}

rotation_load_record() {
    IFS=' ' read -r original_mode original_angle original_fixed extra <"$record" &&
        [ -z "$extra" ] && rotation_valid_record
}

rotation_save_record() {
    if [ -e "$record" ]; then
        rotation_load_record || rotation_error 'cannot read the previous display policy'
        return $?
    fi
    user_policy=$(wm user-rotation -d 1) || return 1
    case "$user_policy" in
        "lock "[0-3]) original_mode=lock; original_angle=${user_policy#lock } ;;
        free)
            original_mode=free
            saved=$(rotation_window_fields | sed -n 's/^saved //p' | head -n 1)
            original_angle=$(rotation_index "$saved") || return 1 ;;
        *) return 1 ;;
    esac
    original_fixed=$(wm fixed-to-user-rotation -d 1) || return 1
    rotation_valid_record &&
        printf '%s %s %s\n' "$original_mode" "$original_angle" "$original_fixed" >"$record.tmp" &&
        mv -f "$record.tmp" "$record"
}

rotation_set_user() {
    wanted_user=$1
    [ "$1" != lock ] || wanted_user="lock $2"
    [ "$(wm user-rotation -d 1)" = "$wanted_user" ] && return 0
    wm user-rotation -d 1 "$@" >&2 && [ "$(wm user-rotation -d 1)" = "$wanted_user" ]
}

rotation_set_fixed() {
    [ "$(wm fixed-to-user-rotation -d 1)" = "$1" ] && return 0
    wm fixed-to-user-rotation -d 1 "$1" >&2 && [ "$(wm fixed-to-user-rotation -d 1)" = "$1" ]
}

rotation_restore_locked() {
    rotation_load_record || return 1
    restore_status=0
    rotation_set_user lock "$original_angle" || restore_status=1
    if [ "$original_mode" = free ]; then
        rotation_set_user free || restore_status=1
    fi
    rotation_set_fixed "$original_fixed" || restore_status=1
    [ "$restore_status" = 0 ] && rm -f "$record"
}

# Keep Main/revert serialized with the first rotation, including when the saved
# file does not exist yet. Always perform the exit even if policy recovery fails.
cover_rotation_leaving() (
    restored=0
    if rotation_open_lock; then
        if [ -e "$record" ]; then
            if ! rotation_identity || ! rotation_restore_locked; then
                rotation_error 'original cover policy retained for retry with Main'
                restored=1
            fi
        fi
    elif [ -e "$ROTATION_DIR/original" ]; then
        rotation_error 'cannot lock original cover policy for recovery'
        restored=1
    fi
    "$@" 8>&- || return $?
    return "$restored"
)

# Only explicit cover/dual panel actions get here. Never fall back to display 0.
cover_rotate() (
    [ "$#" = 1 ] || { rotation_error 'expected a rotation in 0..3'; return 1; }
    case "$1" in 0|1|2|3) ;; *) rotation_error 'expected a rotation in 0..3'; return 1 ;; esac
    rotation_open_lock || { rotation_error 'cannot lock cover policy'; return 1; }
    rotation_active_mode || { rotation_error 'cover is not active'; return 1; }
    ready=false
    for delay in 0 0.15 0.25; do
        [ "$delay" = 0 ] || sleep "$delay"
        if rotation_identity && rotation_screen_on; then ready=true; break; fi
    done
    [ "$ready" = true ] || { rotation_error 'active physical cover display 1 unavailable'; return 1; }
    rotation_save_record || { rotation_error 'cannot snapshot the original cover policy'; return 1; }
    if rotation_set_user lock "$1" && rotation_set_fixed enabled; then
        for delay in 0 0.12 0.25 0.45; do
            [ "$delay" = 0 ] || sleep "$delay"
            if [ "$(rotation_actual)" = "$1" ] && rotation_screen_on && rotation_active_mode; then
                printf '%s\n' "$1"
                return 0
            fi
        done
    fi
    if rotation_identity && rotation_restore_locked; then
        rotation_error 'WindowManager did not confirm the cover rotation; previous policy restored'
    else
        rotation_error 'cover rotation unconfirmed; original policy retained for retry with Main'
    fi
)
