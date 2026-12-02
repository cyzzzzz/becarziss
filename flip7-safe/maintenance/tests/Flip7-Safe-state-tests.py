#!/usr/bin/env python3
"""Local-only regression tests for v1.1.0 state parsing and script preparation.

Usage: python3 Flip7-Safe-state-tests.py --source /path/to/flipctl.sh
       --java /path/to/FlipShell.java

Use only the reviewed source: its function definitions are evaluated locally.
Device operations are mock functions. Cache tests use a temporary local folder
and a harmless fake `sh` executable, never a device or the real controller.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import sys
import tempfile


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', type=Path, required=True)
    parser.add_argument('--java', type=Path, required=True)
    args = parser.parse_args()
    source = args.source.read_text()
    marker = 'action=${1:-status}'
    assert source.count(marker) == 1
    head, dispatch = source.split(marker, 1)
    dispatch = marker + dispatch
    results = []
    env = {'PATH': '/usr/bin:/bin:/usr/sbin:/sbin', 'LC_ALL': 'C'}

    def record(name, passed, **details):
        item = dict(case=name, passed=bool(passed), **details)
        results.append(item)
        print(json.dumps(item))

    safety = r'''
exec 3>&1
adb() { printf 'UNSAFE_ADB\n'; return 97; }
cmd() { printf 'UNEXPECTED_CMD\n'; return 97; }
dumpsys() { printf 'UNEXPECTED_DUMP\n'; return 97; }
getprop() { printf 'SM-F7660\n'; }
ps() { printf 'ARGS\n'; }
cat() { return 1; }
sleep() { :; }
kill() { printf 'KILL:%s\n' "$*"; }
rm() { printf 'RM:%s\n' "$*"; }
am() { printf 'UNSAFE_ACTIVITY\n'; return 97; }
nohup() { printf 'NOHUP:%s\n' "$*" >&3; }
'''

    def shell(name, body, check, argv=(), whole=False):
        script = head + '\n' + safety + '\n' + body + '\n' + (dispatch if whole else '')
        p = subprocess.run(['/bin/sh', '-s', '--', *argv], input=script,
                           text=True, capture_output=True, timeout=5, env=env)
        record(name, check(p), exit_code=p.returncode,
               stdout=p.stdout.strip(), stderr=p.stderr.strip())

    # The bare value is the sanitized stdout from the actual read-only capture.
    # Rich text is a compatibility fixture, not a claim about this firmware's print-state.
    fixtures = [('actual_integer_sample', '3\n', '3'),
                ('rich_state_sample', "DeviceState{identifier=4, name='CONCURRENT_INNER_DEFAULT'}\n", '4'),
                ('numeric_whitespace', '  3  \n', '3')]
    for name, raw, expected in fixtures:
        shell(name, 'cmd() { printf %s ' + shlex.quote(raw) + '; }\ncurrent_state',
              lambda p, expected=expected: p.returncode == 0 and p.stdout.strip() == expected)
    shell('malformed_state_rejected', 'cmd() { printf "not a device state\\n"; }\ncurrent_state',
          lambda p: p.returncode != 0)
    shell('failed_state_query_rejected', 'cmd() { printf "permission denied" >&2; return 1; }\ncurrent_state',
          lambda p: p.returncode != 0)
    for name, raw in [('request_numeric', '4'), ('request_rich', "DeviceState{identifier=4, name='CONCURRENT_INNER_DEFAULT'}")]:
        body = ('cmd() { if [ "$2" = print-state ]; then printf %s ' + shlex.quote(raw)
                + '; fi; }\nstate_name() { printf CONCURRENT_INNER_DEFAULT; }\nrequest_state 4')
        shell(name, body, lambda p: p.returncode == 0 and 'now in state 4' in p.stdout)
    shell('request_mismatch_rejected', r'''
cmd() { if [ "$2" = print-state ]; then printf '3'; fi; }
request_state 4
''', lambda p: p.returncode != 0)
    shell('reset_failure_not_reported_success', r'''
cmd() { printf 'permission denied' >&2; return 1; }
reset_states
''', lambda p: p.returncode != 0 and 'reset completed' not in p.stdout)
    shell('reset_readback_failure_rejected', r'''
cmd() { if [ "$2" = print-state ]; then return 1; fi; return 0; }
reset_states
''', lambda p: p.returncode != 0)
    shell('reset_success_readback', r'''
cmd() { if [ "$2" = print-state ]; then printf '3'; fi; return 0; }
state_name() { printf OPENED; }
reset_states
''', lambda p: p.returncode == 0 and 'reset completed; state 3' in p.stdout)
    shell('reset_remaining_override_rejected', r'''
cmd() {
  if [ "$2" = print-state ]; then printf '3';
  elif [ "$2" = state ] && [ "$#" = 2 ]; then printf 'Override state: DeviceState{identifier=4}'; fi
}
reset_states
''', lambda p: p.returncode != 0 and 'override still present' in p.stderr)
    shell('stop_keep_own_only_no_state_change', r'''
cat() { printf '4321'; }
ps() { printf 'sh /data/local/tmp/flip7safe.sh keep-loop 4'; }
stop_keep
''', lambda p: p.returncode == 0 and 'KILL:-9 -- -4321' in p.stdout
          and 'UNEXPECTED_CMD' not in p.stdout and 'revert.pid' not in p.stdout)
    shell('stop_keep_stale_official_pid_not_killed', r'''
cat() { printf '4321'; }
ps() { printf 'sh /data/local/tmp/flipctl.sh keep-loop 4'; }
stop_keep
''', lambda p: p.returncode == 0 and 'KILL:' not in p.stdout and 'UNEXPECTED_CMD' not in p.stdout)
    shell('mode_query_retains_conflict_guard', r'''
ps() { printf 'ARGS\nsh /data/local/tmp/flipctl.sh keep-loop 4\n'; }
''', lambda p: p.returncode != 0 and 'official Screens' in p.stderr
          and 'UNEXPECTED_CMD' not in p.stdout, argv=('mode',), whole=True)
    dual = r'''
stop_jobs() { :; }
mode_state() { printf 4; }
request_state() { printf 'REQUEST:%s\n' "$*"; }
launch() { printf 'LAUNCH:%s\n' "$*"; }
'''
    shell('dual_without_keep_creates_no_loop', dual,
          lambda p: p.returncode == 0 and 'NOHUP:' not in p.stdout,
          argv=('dual',), whole=True)
    shell('dual_keep_option_preserved', dual,
          lambda p: p.returncode == 0 and 'NOHUP:' in p.stdout and 'keep-loop 4' in p.stdout,
          argv=('dual', '--keep'), whole=True)

    with tempfile.TemporaryDirectory(prefix='flip7-safe-local-tests-') as temporary:
        local = Path(temporary)
        body = ('KEEP_PIDFILE=' + shlex.quote(str(local / 'own.pid')) + '\n' + r'''
cat() { if [ "${done:-0}" = 0 ]; then printf '%s' "$$"; fi; }
cmd() { printf 'Override state: active'; }
sleep() { printf 'SLEEP:%s\n' "$1"; done=1; }
keep_loop 4
''')
        shell('opt_in_idle_loop_backoff_no_heavy_dump', body,
              lambda p: p.returncode == 0 and 'SLEEP:5' in p.stdout and 'UNEXPECTED_DUMP' not in p.stdout)

        # Evaluate the exact string-concatenation expressions from FlipShell.java,
        # substituting only SCRIPT's device path with a temporary local path.
        java = args.java.read_text()
        script_path = local / 'flip7safe.sh'
        content = args.source.read_bytes()
        values = {'SCRIPT': str(script_path), 'scriptHash': hashlib.sha256(content).hexdigest(),
                  'MISSING': '__FLIP7_SAFE_SCRIPT_MISSING__'}
        def expression(name, ending):
            match = re.search(r'String ' + name + r' = (.*?)' + ending, java, re.S)
            assert match, name
            expr = match.group(1)
            tokens = re.findall(r'"(?:\\.|[^"\\])*"|SCRIPT|scriptHash|MISSING|\+', expr)
            residual = re.sub(r'"(?:\\.|[^"\\])*"|SCRIPT|scriptHash|MISSING|\+|\s+', '', expr)
            assert not residual, residual
            return ''.join(json.loads(t) if t.startswith('"') else values[t]
                           for t in tokens if t != '+')
        check = expression('check', r';\s*Result result')
        install = expression('install', r';\s*result = call')
        fake_bin = local / 'bin'
        fake_bin.mkdir()
        fake_sh = fake_bin / 'sh'
        fake_sh.write_text('#!/bin/sh\nprintf "EXECUTED:%s\\n" "$@"\n')
        fake_sh.chmod(0o700)
        cache_env = dict(env, PATH=str(fake_bin) + os.pathsep + env['PATH'])
        hash_python = 'import hashlib,sys; p=sys.argv[1]; print(hashlib.sha256(open(p,"rb").read()).hexdigest()+"  "+p)'
        hash_function = ('sha256sum() { ' + shlex.quote(sys.executable) + ' -c '
                         + shlex.quote(hash_python) + ' "$1"; }\n')
        def prepare(script, data=None):
            return subprocess.run(['/bin/sh', '-c', hash_function + script, 'flip7safe', 'mode', 'literal arg'],
                                  input=data, capture_output=True, timeout=5, env=cache_env)
        first = prepare(check)
        record('cache_missing_requests_upload', first.returncode == 75 and not script_path.exists())
        uploaded = prepare(install, content)
        record('cache_first_upload_atomic_and_verified', uploaded.returncode == 0
               and script_path.read_bytes() == content and b'EXECUTED:literal arg' in uploaded.stdout)
        before = script_path.stat().st_mtime_ns
        second = prepare(check)
        record('cache_second_action_reuses_script', second.returncode == 0
               and script_path.stat().st_mtime_ns == before,
               first_action_process_calls=2, subsequent_action_process_calls=1,
               first_action_script_uploads=1, subsequent_action_script_uploads=0)
        script_path.write_text('changed by a different local build\n')
        mismatch = prepare(check)
        record('cache_external_change_detected', mismatch.returncode == 75)
        repaired = prepare(install, content)
        record('cache_external_change_reinstalled', repaired.returncode == 0 and script_path.read_bytes() == content)

    summary = {'passed': sum(r['passed'] for r in results), 'total': len(results),
               'source_sha256': hashlib.sha256(args.source.read_bytes()).hexdigest(),
               'java_sha256': hashlib.sha256(args.java.read_bytes()).hexdigest(),
               'scope': 'Local mocks/temporary files only; no ADB or device commands'}
    print(json.dumps(summary))
    return 0 if summary['passed'] == summary['total'] else 1


if __name__ == '__main__':
    sys.exit(main())
