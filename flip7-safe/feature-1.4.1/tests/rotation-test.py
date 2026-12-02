"""Exercise the actual Android shell policy using isolated host-side WindowManager fixtures."""
import os
import subprocess
import sys
import tempfile
import time
import unittest
from pathlib import Path

FUNCTIONS = Path(__file__).resolve().parents[1] / "rotation-functions.sh"
MOCK = r'''
COVER_DISPLAY=${FLIPCTL_COVER_DISPLAY:-1}
. "$SCRIPT"
ROTATION_DIR="$FIX/policy"
current_mode() { cat "$FIX/mode"; }
getprop() { [ "$1" = ro.product.model ] && echo "${MODEL:-SM-F7660}"; }
sleep() { :; }
wm() {
    [ "$2" = -d ] && [ "$3" = 1 ] || { echo "wrong display: $*" >>"$FIX/writes"; return 1; }
    case "$1:$#" in
        size:3) echo "Physical size: ${SIZE:-948x1048}" ;;
        user-rotation:3) cat "$FIX/user" ;;
        fixed-to-user-rotation:3) cat "$FIX/fixed" ;;
        *)
            echo "$*" >>"$FIX/writes"
            case "$1:$4" in
                user-rotation:lock)
                    [ "${REFUSE_LOCK:-}" != "$5" ] || return 1
                    echo "lock $5" >"$FIX/user"; echo "$5" >"$FIX/saved" ;;
                user-rotation:free) echo free >"$FIX/user" ;;
                fixed-to-user-rotation:*)
                    [ "${REFUSE_FIXED:-}" != "$4" ] || return 1
                    echo "$4" >"$FIX/fixed"
                    if [ "$4" = enabled ] && [ -n "${HINGE_CHANGE:-}" ]; then
                        echo main >"$FIX/mode"
                    fi ;;
                *) return 1 ;;
            esac ;;
    esac
}
dumpsys() {
    case "$*" in
        display)
            echo '    mBaseDisplayInfo=DisplayInfo{"Main", displayId 0, state ON, committedState ON}'
            echo '    mBaseDisplayInfo=DisplayInfo{"Other", displayId 11, state ON, committedState ON}'
            echo "    mBaseDisplayInfo=DisplayInfo{\"Cover\", displayId 1, displayGroupId 0, real 948 x 1048, state ${POWER:-ON}, committedState ${COMMITTED:-ON}, density 380}"
            [ -z "${POWER_DUMP_FAILED:-}" ] ;;
        'window displays')
            angle=$(cat "$FIX/saved")
            [ -z "${STUCK:-}" ] || angle="$STUCK"
            echo '  Display: mDisplayId=11 (organized)'
            echo '  DisplayRotation'; echo '   mRotation=3 mDeferredRotationPauseCount=0'
            echo '  Display: mDisplayId=1 (organized)'
            if [ "${DUMP_STYLE:-}" = config ]; then
                echo "    overrideConfig={winConfig={ mDisplayRotation=ROTATION_$((angle * 90))}}"
            fi
            echo '  mLayoutSeq=33'
            echo '  Task display areas in top down Z order:'
            echo '      overrideConfig={winConfig={ mDisplayRotation=ROTATION_270}}'
            if [ "${DUMP_STYLE:-}" != config ] && [ "${DUMP_STYLE:-}" != missing ]; then
                echo '  DisplayRotation'; echo "   mRotation=$angle mDeferredRotationPauseCount=0"
                echo "   mUserRotationMode=USER_ROTATION_FREE mUserRotation=ROTATION_$(($(cat "$FIX/saved") * 90)) mCameraRotationMode=0"
            fi
            echo '  Display: mDisplayId=0'
            echo '  DisplayRotation'; echo '   mRotation=3 mDeferredRotationPauseCount=0'
            [ -z "${TRUNCATED:-}" ] ;;
        *) return 1 ;;
    esac
}
leave() {
    echo entered >"$FIX/leaving"
    if [ -n "${HOLD_EXIT:-}" ]; then
        while [ ! -e "$FIX/continue" ]; do /bin/sleep .02; done
    fi
    echo main >"$FIX/mode"
    return "${LEAVE_CODE:-0}"
}
case "$1" in
    rotate) shift; cover_rotate "$@" ;;
    main) cover_rotation_leaving leave ;;
    *) exit 2 ;;
esac
'''


class RotationTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.base = Path(temp.name)
        # Android toybox flock and this shim both use flock(2) on the inherited fd.
        lock = self.base / "flock"
        lock.write_text(f"#!{sys.executable}\nimport fcntl, sys\n"
                        "assert sys.argv[1:] == ['-x', '8']\nfcntl.flock(8, fcntl.LOCK_EX)\n")
        lock.chmod(0o755)
        for name, value in dict(mode="cover", user="lock 2", saved="2", fixed="default", writes="").items():
            self.write(name, value)

    def write(self, name, value):
        (self.base / name).write_text(value + "\n")

    def read(self, name):
        return (self.base / name).read_text().strip()

    def process(self, *args, **extras):
        env = dict(os.environ, PATH=f"{self.base}:{os.environ['PATH']}", FIX=str(self.base),
                   SCRIPT=str(FUNCTIONS), **extras)
        return subprocess.Popen(["/bin/sh", "-c", MOCK, "rotation-test", *args], env=env,
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)

    def call(self, *args, ok=True, **env):
        p = self.process(*args, **env)
        out, err = p.communicate(timeout=7)
        self.assertEqual(p.returncode == 0, ok, (args, out, err))
        return out.strip()

    def test_all_directions_and_first_snapshot_preserved(self):
        for angle in "0123":
            self.assertEqual(self.call("rotate", angle), angle)
            self.assertEqual(self.read("user"), "lock " + angle)
            self.assertEqual(self.read("fixed"), "enabled")
            self.assertEqual(self.read("policy/original"), "lock 2 default")
        self.call("main")
        self.assertEqual(self.read("user"), "lock 2")
        self.assertEqual(self.read("fixed"), "default")
        self.assertFalse((self.base / "policy/original").exists())

    def test_free_policy_and_saved_angle_restored(self):
        self.write("mode", "dual")
        self.write("user", "free")
        self.write("fixed", "disabled")
        self.assertEqual(self.call("rotate", "3"), "3")
        self.assertEqual(self.read("policy/original"), "free 2 disabled")
        self.call("main")
        self.assertEqual([self.read(k) for k in ("user", "saved", "fixed")], ["free", "2", "disabled"])

    def test_guardrails_never_mutate_display_policies(self):
        for args, env in [((), {}), (("4",), {}), (("0", "1"), {}), (("1",), {"MODEL": "different"}),
                          (("1",), {"SIZE": "1080x2520"}), (("1",), {"FLIPCTL_COVER_DISPLAY": "0"}),
                          (("1",), {"POWER": "OFF"}), (("1",), {"COMMITTED": "OFF"}),
                          (("1",), {"POWER_DUMP_FAILED": "1"})]:
            with self.subTest(args=args, env=env):
                self.call("rotate", *args, ok=False, **env)
                self.assertEqual(self.read("writes"), "")
        self.write("mode", "main")
        self.call("rotate", "1", ok=False)
        self.assertEqual(self.read("writes"), "")

    def test_invalid_policy_or_journal_prevents_writes(self):
        self.write("fixed", "unknown")
        self.call("rotate", "0", ok=False)
        self.assertEqual(self.read("writes"), "")
        self.write("policy/original", "free 7 default")
        self.call("rotate", "1", ok=False)
        self.assertEqual(self.read("writes"), "")

    def test_config_only_and_no_false_success_from_task_or_other_display(self):
        self.assertEqual(self.call("rotate", "0", DUMP_STYLE="config"), "0")
        for env in ({"DUMP_STYLE": "missing"}, {"TRUNCATED": "1"}, {"STUCK": "2"}):
            self.call("rotate", "3", ok=False, **env)
            self.assertEqual(self.read("user"), "lock 2")
            self.assertEqual(self.read("fixed"), "default")

    def test_set_partial_failure_restores(self):
        self.call("rotate", "3", REFUSE_FIXED="enabled", ok=False)
        self.assertEqual(self.read("user"), "lock 2")
        self.assertFalse((self.base / "policy/original").exists())

    def test_hinge_change_during_rotation_restores_even_if_cover_remains_lit(self):
        self.call("rotate", "3", HINGE_CHANGE="1", ok=False)
        self.assertEqual(self.read("mode"), "main")
        self.assertEqual(self.read("user"), "lock 2")
        self.assertEqual(self.read("fixed"), "default")
        self.assertFalse((self.base / "policy/original").exists())

    def test_failed_rollback_retains_record_and_main_can_retry_from_inner(self):
        self.call("rotate", "0", REFUSE_LOCK="2", REFUSE_FIXED="enabled", ok=False)
        self.assertEqual(self.read("policy/original"), "lock 2 default")
        self.call("main", REFUSE_LOCK="2", ok=False)
        self.assertEqual(self.read("mode"), "main")
        self.call("main", POWER="OFF")
        self.assertEqual(self.read("user"), "lock 2")
        self.assertFalse((self.base / "policy/original").exists())

    def test_partial_restore_still_releases_forced_rotation(self):
        self.write("user", "free")
        self.call("rotate", "1")
        self.call("main", REFUSE_LOCK="2", ok=False)
        self.assertEqual([self.read(k) for k in ("user", "fixed", "policy/original")],
                         ["free", "default", "free 2 default"])
        self.call("main")
        self.assertEqual(self.read("saved"), "2")

    def test_main_and_rotation_serialized_even_before_first_journal(self):
        main = self.process("main", HOLD_EXIT="1")
        rotate = None
        try:
            deadline = time.monotonic() + 3
            while not (self.base / "leaving").exists() and time.monotonic() < deadline:
                time.sleep(.02)
            self.assertTrue((self.base / "leaving").exists())
            rotate = self.process("rotate", "3")
            time.sleep(.12)
            self.assertIsNone(rotate.poll())
            self.write("continue", "")
            main.communicate(timeout=4)
            rotate.communicate(timeout=4)
            self.assertEqual(main.returncode, 0)
            self.assertNotEqual(rotate.returncode, 0)
            self.assertEqual(self.read("writes"), "")
        finally:
            self.write("continue", "")
            for p in (main, rotate):
                if p is not None and p.poll() is None:
                    p.kill()
                    p.communicate()

    def test_exit_error_code_is_preserved(self):
        main = self.process("main", LEAVE_CODE="7")
        main.communicate(timeout=3)
        self.assertEqual(main.returncode, 7)


if __name__ == "__main__":
    unittest.main()
