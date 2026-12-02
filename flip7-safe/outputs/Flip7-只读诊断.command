#!/bin/bash
# Reads device state only; writes diagnostic files on this Mac.
set -u
SCRIPT_DIR="$(cd -- "$(dirname -- "$0")" && pwd)"
PYTHON_BIN="$(command -v python3 || true)"
if [ -z "$PYTHON_BIN" ]; then
  echo '未找到 Python 3；没有安装任何依赖，也没有执行手机操作。'
  exit 1
fi
"$PYTHON_BIN" - "$SCRIPT_DIR" <<'PY'
import datetime
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile

root = Path(sys.argv[1])
out = Path(tempfile.mkdtemp(prefix='flip7-readonly-', dir=str(root)))
adb = shutil.which('adb')
if not adb:
    for candidate in ('/opt/homebrew/bin/adb', '/usr/local/bin/adb',
                      str(Path.home() / 'Library/Android/sdk/platform-tools/adb')):
        if Path(candidate).is_file():
            adb = candidate
            break
records = []

def save_index():
    (out / 'index.json').write_text(json.dumps(records, ensure_ascii=False, indent=2), encoding='utf-8')

def run(label, args, timeout=25):
    print('读取：' + label, flush=True)
    try:
        result = subprocess.run([adb] + args, stdout=subprocess.PIPE,
                                stderr=subprocess.PIPE, text=True, errors='replace', timeout=timeout)
        code, stdout, stderr = result.returncode, result.stdout, result.stderr
    except subprocess.TimeoutExpired as exc:
        def decode(value):
            return value.decode('utf-8', errors='replace') if isinstance(value, bytes) else value or ''
        code, stdout, stderr = 124, decode(exc.stdout), decode(exc.stderr) + '\nTIMEOUT\n'
    except OSError as exc:
        code, stdout, stderr = 125, '', str(exc)
    record = {'label': label, 'argv': [adb] + args, 'exit_code': code,
              'time_utc': datetime.datetime.now(datetime.timezone.utc).isoformat()}
    records.append(record)
    (out / (label + '.txt')).write_text(
        json.dumps(record, ensure_ascii=False) + '\n\nSTDOUT\n' + stdout + '\nSTDERR\n' + stderr,
        encoding='utf-8')
    save_index()
    return code, stdout, stderr

def stop(message, status):
    print(message)
    print('本机诊断目录：' + str(out))
    (out / 'RESULT.txt').write_text(message + '\n未执行设置修改、上传、安装、状态切换或重启。\n', encoding='utf-8')
    raise SystemExit(status)

if not adb:
    stop('未找到 ADB。未自动安装软件。', 2)

code, stdout, stderr = run('00-devices', ['devices', '-l'])
if code:
    stop('ADB 枚举失败；不能判断手机显示能力。请查看 00-devices.txt。', 2)
devices = []
for line in stdout.splitlines():
    if not line.strip() or line.startswith('List of devices') or line.startswith('*'):
        continue
    fields = line.split()
    if len(fields) >= 2:
        devices.append((fields[0], fields[1]))
if not devices:
    stop('未发现设备。连接数据线，并在手机上自行允许 USB 调试后重试。', 2)
if len(devices) != 1:
    stop('检测到多个设备/连接端点，已停止。请仅保留目标 Flip7 的一个 ADB 连接后重试。', 2)
serial, state = devices[0]
if state != 'device':
    stop('设备状态为 ' + state + '，尚不可诊断。请在手机端确认授权/连接状态。', 2)
prefix = ['-s', serial, 'shell']
code, model, stderr = run('01-model', prefix + ['getprop', 'ro.product.model'])
if code or model.strip() != 'SM-F7660':
    stop('目标机型不匹配或读取失败：' + model.strip() + '。为避免操作错误设备，已停止。', 2)

queries = [
    ('02-firmware', ['getprop', 'ro.build.PDA']),
    ('03-build-id', ['getprop', 'ro.build.display.id']),
    ('04-android-version', ['getprop', 'ro.build.version.release']),
    ('05-api-level', ['getprop', 'ro.build.version.sdk']),
    ('06-oneui', ['getprop', 'ro.build.version.oneui']),
    ('07-security-patch', ['getprop', 'ro.build.version.security_patch']),
    ('08-kernel', ['uname', '-r']),
    ('09-shell-identity', ['id']),
    ('10-device-state-help', ['cmd', 'device_state', 'help']),
    ('11-supported-states', ['cmd', 'device_state', 'print-states']),
    ('12-committed-state', ['cmd', 'device_state', 'print-state']),
    ('13-device-state-dump', ['dumpsys', '-t', '10', 'device_state']),
    ('14-display-dump', ['dumpsys', '-t', '10', 'display']),
    ('15-physical-displays', ['dumpsys', '-t', '10', 'SurfaceFlinger', '--display-id']),
    ('16-usb-dump', ['dumpsys', '-t', '10', 'usb']),
    ('17-power-dump', ['dumpsys', '-t', '10', 'power']),
    ('18-thermal-dump', ['dumpsys', '-t', '10', 'thermalservice']),
    ('19-window-policy', ['dumpsys', '-t', '10', 'window', 'policy']),
    ('20-shizuku-process', ['pidof', 'shizuku_server']),
    ('21-screens-installed', ['pm', 'path', 'io.github.rakinrkz.flipctl']),
    ('22-shizuku-installed', ['pm', 'path', 'moe.shizuku.privileged.api']),
    ('23-screens-overlay', ['cmd', 'appops', 'get', 'io.github.rakinrkz.flipctl', 'SYSTEM_ALERT_WINDOW']),
    ('24-input-routing', ['dumpsys', '-t', '10', 'input']),
]
for label, args in queries:
    run(label, prefix + args)

# Raw data is deliberately retained; do not infer capability from a fragile parser.
failed = [r['label'] for r in records if r['exit_code']]
message = ('只读采集结束。所有文件仅保存在这台 Mac；没有上传或执行 flip-ctl/Screens。\n'
           '状态列表仅代表当前声明支持，不能证明双屏点亮或触控可用。\n'
           '部分设备命令可能不支持；Shizuku/应用未安装也可能返回非零值。\n'
           '非零返回项：' + (', '.join(failed) if failed else '无'))
stop(message, 0)
PY
RESULT=$?
if [ -t 0 ]; then
  printf '\n按回车关闭窗口…'
  read -r _
fi
exit "$RESULT"
