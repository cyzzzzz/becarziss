"""Run the production timeout shell functions against a temporary SettingsProvider fixture."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

FUNCTIONS = (Path(__file__).resolve().parents[1] / "timeout-functions.sh").read_text()
MOCK = r'''
am() {
    [ "$*" = "get-current-user" ] || return 1
    printf '%s\n' "$MOCK_USER"
}
settings() {
    printf '%s\n' "$*" >> "$MOCK_DIR/trace"
    [ "$1" = --user ] && [ "$2" = 10 ] && [ "$4" = system ] &&
        [ "$5" = cover_screen_timeout ] || return 1
    case "$3" in
        get)
            if [ "$MOCK_MODE" = unreadable ]; then return 1; fi
            if [ "$MOCK_MODE" = readback_fail ] && [ -e "$MOCK_DIR/changed" ]; then
                return 1
            fi
            cat "$MOCK_DIR/value"
            ;;
        put)
            [ "$MOCK_MODE" != denied ] || return 1
            if [ "$MOCK_MODE" = clamp ]; then value=30; else value=$6; fi
            printf '%s\n' "$value" > "$MOCK_DIR/value"
            : > "$MOCK_DIR/changed"
            ;;
        *) return 1 ;;
    esac
}
cover_timeout "$@"
'''

class CoverTimeoutTests(unittest.TestCase):
    def simulate(self, initial, *arguments, user="10", mode=""):
        with tempfile.TemporaryDirectory() as directory:
            base = Path(directory)
            (base / "value").write_text(initial + "\n")
            (base / "trace").touch()
            result = subprocess.run(["sh", "-c", FUNCTIONS + MOCK, "timeout-test", *arguments],
                                    env=dict(os.environ, MOCK_DIR=directory, MOCK_USER=user, MOCK_MODE=mode),
                                    text=True, capture_output=True)
            trace = (base / "trace").read_text().splitlines()
            return result.returncode, result.stdout.strip(), trace

    def test_read_and_same_value_never_write(self):
        for arguments in ((), ("5",)):
            status, actual, trace = self.simulate("5", *arguments)
            self.assertEqual((status, actual, trace), (0, "5", ["--user 10 get system cover_screen_timeout"]))

    def test_all_choices_write_only_cover_seconds_and_verify(self):
        for chosen in ("5", "10", "15", "30", "60", "120", "300"):
            status, actual, trace = self.simulate("99", chosen)
            self.assertEqual((status, actual), (0, chosen))
            self.assertEqual(trace, ["--user 10 get system cover_screen_timeout",
                                     "--user 10 put system cover_screen_timeout " + chosen,
                                     "--user 10 get system cover_screen_timeout"])

    def test_out_of_range_or_extra_arguments_rejected(self):
        for args in (("",), ("0",), ("-1",), ("299",), ("301",), ("300000",), ("60", "2")):
            status, _, trace = self.simulate("5", *args)
            self.assertNotEqual(status, 0)
            self.assertFalse(trace)

    def test_absent_or_unreadable_key_never_created(self):
        for initial, mode in (("null", ""), ("", ""), ("-1", ""), ("0", ""), ("5", "unreadable")):
            status, _, trace = self.simulate(initial, "300", mode=mode)
            self.assertNotEqual(status, 0)
            self.assertFalse(any(" put " in line for line in trace))

    def test_verification_and_provider_error(self):
        self.assertEqual(self.simulate("5", "300", mode="clamp")[:2], (0, "30"))
        for mode in ("denied", "readback_fail"):
            self.assertNotEqual(self.simulate("5", "300", mode=mode)[0], 0)

    def test_bad_user_rejected(self):
        self.assertEqual(self.simulate("5", "300", user="bad")[2], [])

if __name__ == "__main__":
    unittest.main()
