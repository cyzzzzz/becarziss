# Samsung's cover timeout is per user and expressed in seconds.
cover_timeout_value() {
    timeout_read=$(settings --user "$1" get system cover_screen_timeout) || return 1
    case "$timeout_read" in
        ''|0|*[!0-9]*) return 1 ;;
    esac
    printf '%s\n' "$timeout_read"
}

cover_timeout() {
    [ "$#" -le 1 ] || return 1
    if [ "$#" -eq 1 ]; then
        case "$1" in 5|10|15|30|60|120|300) ;; *) return 1 ;; esac
    fi
    # Resolve once so a profile switch cannot split the read, write and verification.
    timeout_user=$(am get-current-user) || return 1
    case "$timeout_user" in ''|*[!0-9]*) return 1 ;; esac
    timeout_current=$(cover_timeout_value "$timeout_user") || return 1
    if [ "$#" -eq 0 ] || [ "$1" = "$timeout_current" ]; then
        printf '%s\n' "$timeout_current"
        return 0
    fi
    settings --user "$timeout_user" put system cover_screen_timeout "$1" >&2 || return 1
    cover_timeout_value "$timeout_user"
}
