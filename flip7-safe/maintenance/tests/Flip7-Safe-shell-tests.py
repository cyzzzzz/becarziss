#!/usr/bin/env python3
"""Test the trusted Flip7 Safe shell source with 22 local-only mock cases.

Usage (Python 3, macOS or Linux):
    python3 Flip7-Safe-shell-tests.py --source path/to/extracted/flipctl.sh

The source must be the reviewed Flip7 Safe script, not arbitrary untrusted code.
Its functions and dispatch are evaluated by /bin/sh, but every device/process
operation used by the tests is replaced by a shell function. No adb, Android cmd,
real ps, kill, activity launch, timer, or device file operation is performed.
This validates shell control flow; it does not demonstrate device compatibility.

Only the Python process reads the source file. Test inputs and subprocess outputs
stay in memory. Results are printed to stdout; redirect them to save a report.
"""

import argparse
import hashlib
import json
import os
from pathlib import Path
import shlex
import subprocess
import sys


# Define these after the source's functions, replacing every mutating/device
# operation a failing guard could otherwise reach. These are MOCK functions, not
# invocations of the similarly named commands. Additional case-specific mocks
# below replace ps/cat with fixed strings or stop_jobs with a trace marker.
SAFETY_MOCKS = r'''
adb() { printf 'UNSAFE_ADB\n'; return 97; }
cmd() { printf 'UNSAFE_CMD\n'; return 97; }
am() { printf 'UNSAFE_ACTIVITY\n'; return 97; }
dumpsys() { printf 'UNSAFE_DUMPSYS\n'; return 97; }
getprop() { printf 'UNSAFE_GETPROP\n'; return 97; }
ps() { printf 'UNEXPECTED_PS\n' >&2; return 97; }
cat() { printf 'UNEXPECTED_CAT\n' >&2; return 97; }
kill() { printf 'UNSAFE_KILL %s\n' "$*"; return 97; }
nohup() { printf 'UNSAFE_NOHUP\n'; return 97; }
setsid() { printf 'UNSAFE_SETSID\n'; return 97; }
sleep() { :; }
rm() { :; }
keep_loop() { printf 'UNSAFE_KEEP_LOOP\n'; return 97; }
revert_after() { printf 'UNSAFE_REVERT_AFTER\n'; return 97; }
'''


def main():
    parser = argparse.ArgumentParser(description=__doc__,
                                     formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--source', required=True, type=Path,
                        help='Path to the reviewed Flip7 Safe flipctl.sh source')
    args = parser.parse_args()
    source_bytes = args.source.read_bytes()
    source = source_bytes.decode('utf-8')
    marker = 'action=${1:-status}'
    if source.count(marker) != 1:
        parser.error('Expected exactly one known dispatch marker in the reviewed source')
    head, dispatch = source.split(marker, 1)
    dispatch = marker + dispatch
    for required in ('SCRIPT_PATH=/data/local/tmp/flip7safe.sh',
                     'check_original_controller() {', 'job_pid() {'):
        if required not in head:
            parser.error('Source is missing the reviewed isolation implementation: ' + required)

    results = []
    # Avoid inherited shell initialization and platform SDK/homebrew paths.
    env = {'PATH': '/usr/bin:/bin:/usr/sbin:/sbin', 'LC_ALL': 'C'}
    if 'TMPDIR' in os.environ:
        env['TMPDIR'] = os.environ['TMPDIR']

    def run(label, body, predicate, argv=(), whole=False):
        script = head + '\n' + SAFETY_MOCKS + '\n' + body + '\n'
        if whole:
            script += dispatch
        process = subprocess.run(['/bin/sh', '-s', '--', *argv], input=script,
                                 text=True, capture_output=True, env=env, timeout=5)
        passed = bool(predicate(process))
        result = {'case': label, 'passed': passed, 'exit_code': process.returncode,
                  'stdout': process.stdout.strip(), 'stderr': process.stderr.strip()}
        results.append(result)
        print(json.dumps(result, ensure_ascii=False))

    # 1-9: identify only a positive PID executing our exact script and role.
    pid_cases = [
        ('own_keep', '4321', 'sh /data/local/tmp/flip7safe.sh keep-loop 4', True),
        ('own_revert', '4321', '/system/bin/sh /data/local/tmp/flip7safe.sh revert-after 15 4', True),
        ('official_pid_reused', '4321', 'sh /data/local/tmp/flipctl.sh keep-loop 4', False),
        ('similar_script', '4321', 'sh /data/local/tmp/flip7safe.sh.old keep-loop 4', False),
        ('other_script', '4321', 'sh /data/local/tmp/elsewhere.sh keep-loop 4', False),
        ('wrong_role', '4321', 'sh /data/local/tmp/flip7safe.sh keep-loop-extra 4', False),
        ('negative_pid', '-4321', 'sh /data/local/tmp/flip7safe.sh keep-loop 4', False),
        ('zero_pid', '0', 'sh /data/local/tmp/flip7safe.sh keep-loop 4', False),
        ('non_numeric_pid', '4321junk', 'sh /data/local/tmp/flip7safe.sh keep-loop 4', False),
    ]
    for label, pid, command_line, expected in pid_cases:
        role = 'revert-after' if label == 'own_revert' else 'keep-loop'
        body = ('cat() { printf %s ' + shlex.quote(pid) + '; }\n'
                + 'ps() { printf %s ' + shlex.quote(command_line) + '; }\n'
                + 'job_pid "$KEEP_PIDFILE" ' + role + '\n')
        run(label, body, lambda p, expected=expected, pid=pid:
            p.returncode == 0 and p.stdout.strip() == pid if expected
            else p.returncode != 0 and not p.stdout.strip())

    # 10: the real stop_jobs function must not invoke even the mock kill when a
    # stale safe PID file now refers to the official controller.
    run('stop_jobs_official_pid_reuse', r'''
cat() { printf '4321'; }
ps() { printf 'sh /data/local/tmp/flipctl.sh keep-loop 4\n'; }
stop_jobs
''', lambda p: p.returncode == 0 and 'UNSAFE_' not in p.stdout)

    # 11-20: all mutating entrypoints stop BEFORE job cancellation, state changes,
    # activity launching, or background jobs when the official controller exists.
    guarded_body = r'''
ps() { printf 'ARGS\nsh /data/local/tmp/flipctl.sh keep-loop 4\n'; }
stop_jobs() { printf 'UNSAFE_STOP\n'; }
'''
    for action in ('cover', 'dual', 'rear', 'main', 'reset', 'set', 'try',
                   'launch', 'keep-loop', 'revert-after'):
        run('guard_' + action, guarded_body,
            lambda p: p.returncode != 0
            and 'official Screens has an active controller' in p.stderr
            and 'UNSAFE_' not in p.stdout,
            argv=(action,), whole=True)

    # 21-22: a failed inspection is unsafe; our own job alone is not an official
    # conflict. These tests call only the guard, never the controller itself.
    run('guard_ps_failure', r'''
ps() { printf 'permission denied' >&2; return 1; }
check_original_controller
''', lambda p: p.returncode != 0
        and 'cannot check the official screen controller' in p.stderr)
    run('guard_own_job_only', r'''
ps() { printf 'ARGS\nsh /data/local/tmp/flip7safe.sh keep-loop 4\n'; }
check_original_controller
''', lambda p: p.returncode == 0 and not p.stdout.strip() and not p.stderr.strip())

    passed = sum(result['passed'] for result in results)
    summary = {'passed': passed, 'total': len(results),
               'source_sha256': hashlib.sha256(source_bytes).hexdigest(),
               'scope': 'Local mocks only; no ADB or device operations'}
    print(json.dumps(summary, ensure_ascii=False))
    return 0 if passed == len(results) == 22 else 1


if __name__ == '__main__':
    sys.exit(main())
