"""Build 1.4.1 from the exported APK. Pass --unsigned to build without a release key."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import struct
import subprocess
import tempfile
from zipfile import ZipFile, ZipInfo

import build_patched_dex
import rotation_labels


HERE = Path(__file__).resolve().parent
PROJECT = HERE.parent
BASE = PROJECT / "outputs/device-export-2026-12-01/Flip7-Safe-f54d1efaf4bc.apk"
OUTPUT = PROJECT / "outputs/v1.4.1/Screens-Flip7-Safe-1.4.1.apk"
UNSIGNED_OUTPUT = OUTPUT.with_name(OUTPUT.stem + "-unsigned.apk")
SDK = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or Path.home() / "Library/Android/sdk")
TOOLS = SDK / "build-tools/35.0.0"
ANDROID = SDK / "platforms/android-35/android.jar"
JDK = Path(os.environ.get("FLIP7_JDK") or os.environ.get("JAVA_HOME") or "/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home")
ENV = dict(os.environ, JAVA_HOME=str(JDK), PATH=str(JDK / "bin") + os.pathsep + os.environ["PATH"])
CERT = "ccee5b7991ec9dc64b510ef7f69cf7b84a363ab25a41fa9b52e7f87951519bcc"
ICONS = ["res/drawable/ic_panel_refresh.xml", "res/drawable/ic_turn_cover_right.xml"]


def run(*args, capture=False):
    return subprocess.run(list(map(str, args)), check=True, env=ENV, text=True,
                          stdout=subprocess.PIPE if capture else None).stdout


def replace_once(text, before, after):
    if text.count(before) != 1:
        raise ValueError("Unexpected base text at " + repr(before))
    return text.replace(before, after)


def controller_script(data):
    script = data.decode("utf-8")
    script = replace_once(script,
                          "# Overrides live in memory only: `main` or a reboot always restores normal behaviour.",
                          "# Main clears hinge overrides and restores the saved cover rotation policy.\n"
                          "# Cover timeout is a persistent per-user setting.")
    script = replace_once(script, "  stop-keep           stop only",
                          "  rotate-cover <0..3> set the active cover's WindowManager rotation\n"
                          "  cover-timeout [sec] read the cover timeout, or save 5/10/15/30/60/120/300 seconds\n"
                          "  stop-keep           stop only")
    script = replace_once(script, "reset_states() {", "reset_device_states() {")
    additions = "\n".join((HERE / name).read_text() for name in
                          ("rotation-functions.sh", "timeout-functions.sh"))
    additions += '\nreset_states() { cover_rotation_leaving reset_device_states; }\n'
    script = replace_once(script, "action=${1:-status}", additions + "\naction=${1:-status}")
    script = replace_once(script, " | launch | keep-loop | revert-after)",
                          " | launch | keep-loop | revert-after | rotate-cover)")
    script = replace_once(script, '    guard) check_original_controller ;;',
                          '    rotate-cover) cover_rotate "$@" ;;\n'
                          '    cover-timeout) cover_timeout "$@" ;;\n'
                          '    guard) check_original_controller ;;')
    script = replace_once(script, '        request_state "$id"\n        ;;\n    main | reset)',
                          '        cover_rotation_leaving request_state "$id"\n        ;;\n    main | reset)')
    script = replace_once(script, '        request_state "$id"\n        ;;\n    launch)',
                          '        cover_rotation_leaving request_state "$id"\n        ;;\n    launch)')
    script = replace_once(script, '    try) try_mode "$@" ;;',
                          '    try) cover_rotation_leaving try_mode "$@" ;;')
    if "cover_rotation_leaving()" not in script:
        raise ValueError("Missing rotation restoration function")
    return script.encode("utf-8")


def manifest_update(data):
    # The exported manifest contains a string pool, then a resource map and XML nodes.
    # Keep all other attributes, including exported flags, permissions and components.
    old = "1.4.0-flip7safe"
    new = "1.4.1-flip7safe"
    codecs = [c for c in ("utf-16le", "utf-8") if old.encode(c) in data]
    if len(codecs) != 1:
        raise ValueError("Could not identify versionName")
    encoding = codecs[0]
    data = bytearray(replace_once(data, old.encode(encoding), new.encode(encoding)))
    offset = 8
    ids = ()
    changed = 0
    while offset < len(data):
        kind, header, size = struct.unpack_from("<HHI", data, offset)
        if size < header or header < 8 or offset + size > len(data):
            raise ValueError("Invalid manifest chunk")
        if kind == 0x180:
            ids = struct.unpack_from(f"<{(size - header) // 4}I", data, offset + header)
        elif kind == 0x102:
            node = offset + header
            start, stride, count = struct.unpack_from("<HHH", data, node + 8)
            for index in range(count):
                attr = node + start + index * stride
                name = struct.unpack_from("<I", data, attr + 4)[0]
                if name < len(ids) and ids[name] == 0x0101021B:
                    if data[attr + 15] != 0x10 or struct.unpack_from("<I", data, attr + 16)[0] != 5:
                        raise ValueError("Unexpected versionCode")
                    struct.pack_into("<I", data, attr + 16, 6)
                    changed += 1
        offset += size
    if changed != 1:
        raise ValueError("Expected one versionCode")
    return bytes(data)


def compile_helpers(tmp):
    cp = [str(ANDROID)]
    for name in ("stubs", "java"):
        classes = tmp / name
        classes.mkdir()
        run(JDK / "bin/javac", "--release", "8", "-encoding", "UTF-8", "-cp", os.pathsep.join(cp),
            "-d", classes, *sorted((HERE / name).glob("*.java")))
        jar = tmp / (name + ".jar")
        run(JDK / "bin/jar", "cf", jar, "-C", classes, ".")
        cp.append(str(jar))
    out = tmp / "dex"
    out.mkdir()
    run(TOOLS / "d8", "--release", "--min-api", "33", "--lib", ANDROID,
        "--classpath", tmp / "stubs.jar", "--output", out, tmp / "java.jar")
    return (out / "classes.dex").read_bytes()


def compile_icons(tmp):
    manifest = tmp / "AndroidManifest.xml"
    manifest.write_text('<manifest package="io.github.rakinrkz.flipctl.flip7safe"/>')
    run(TOOLS / "aapt2", "compile", "--dir", HERE / "res", "-o", tmp / "icons.zip")
    run(TOOLS / "aapt2", "link", "-I", ANDROID, "--manifest", manifest, "--min-sdk-version",
        33, "-o", tmp / "icons.apk", tmp / "icons.zip")
    with ZipFile(tmp / "icons.apk") as apk:
        return {name: apk.read(name) for name in ICONS}


def build(apktool, unsigned=False, destination=None):
    destination = destination or (UNSIGNED_OUTPUT if unsigned else OUTPUT)
    if destination.resolve() == BASE.resolve() or (unsigned and destination.resolve() == OUTPUT.resolve()):
        raise ValueError("Output would overwrite the baseline or signed release")
    build_patched_dex.verified(BASE, build_patched_dex.BASE_DIGEST)
    with tempfile.TemporaryDirectory(prefix="flip7-build-141-") as folder:
        tmp = Path(folder)
        build_patched_dex.build(BASE, apktool, tmp / "classes.dex", str(JDK / "bin/java"))
        updates = compile_icons(tmp)
        updates["classes.dex"] = (tmp / "classes.dex").read_bytes()
        updates["classes2.dex"] = compile_helpers(tmp)
        with ZipFile(BASE) as base, ZipFile(tmp / "unsigned.apk", "w") as output:
            updates["AndroidManifest.xml"] = manifest_update(base.read("AndroidManifest.xml"))
            updates["resources.arsc"] = rotation_labels.update(base.read("resources.arsc"))
            updates["assets/flipctl.sh"] = controller_script(base.read("assets/flipctl.sh"))
            for entry in base.infolist():
                if entry.filename.startswith("META-INF/"):
                    continue
                entry.extra = b""
                output.writestr(entry, updates.get(entry.filename, base.read(entry.filename)))
            output.writestr(ZipInfo("classes2.dex"), updates["classes2.dex"])
        shell = tmp / "flipctl.sh"
        shell.write_bytes(updates["assets/flipctl.sh"])
        run("/bin/sh", "-n", shell)
        artifact = tmp / "aligned.apk"
        run(TOOLS / "zipalign", "-p", "4", tmp / "unsigned.apk", artifact)
        signed_inputs = [BASE]
        if not unsigned:
            keys = PROJECT / "maintenance/private-signing"
            signed = tmp / "signed.apk"
            run(TOOLS / "apksigner", "sign", "--ks", keys / "flip7-safe.p12",
                "--ks-key-alias", "flip7safe", "--ks-pass", "file:" + str(keys / "store-password"),
                "--v4-signing-enabled", "false", "--out", signed, artifact)
            artifact = signed
            signed_inputs.append(signed)
        run(TOOLS / "zipalign", "-c", "-p", "4", artifact)
        for apk in signed_inputs:
            result = run(TOOLS / "apksigner", "verify", "--print-certs", apk, capture=True)
            if f"Signer #1 certificate SHA-256 digest: {CERT}" not in result:
                raise ValueError("Unexpected certificate")
        info = run(TOOLS / "aapt2", "dump", "badging", artifact, capture=True)
        expected = "package: name='io.github.rakinrkz.flipctl.flip7safe' versionCode='6' versionName='1.4.1-flip7safe'"
        if expected not in info:
            raise ValueError("Incorrect package or version")
        with ZipFile(BASE) as base, ZipFile(artifact) as final:
            names = {n for n in base.namelist() if not n.startswith("META-INF/")}
            if {n for n in final.namelist() if not n.startswith("META-INF/")} != names | {"classes2.dex"}:
                raise ValueError("Unexpected ZIP entries")
            for name in names | {"classes2.dex"}:
                expected_bytes = updates[name] if name in updates else base.read(name)
                if final.read(name) != expected_bytes:
                    raise ValueError("Payload mismatch: " + name)
        destination.parent.mkdir(exist_ok=True, parents=True)
        with tempfile.NamedTemporaryFile(dir=destination.parent, delete=False) as staging:
            with artifact.open("rb") as source:
                shutil.copyfileobj(source, staging)
        os.replace(staging.name, destination)
        print(info.splitlines()[0])
        print(hashlib.sha256(destination.read_bytes()).hexdigest(), destination)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apktool", required=True, type=Path, help="Official Apktool 3.0.3 JAR")
    parser.add_argument("--unsigned", action="store_true", help="Build an aligned APK for cloud verification")
    parser.add_argument("--output", type=Path, help="Override the default output path")
    args = parser.parse_args()
    build(args.apktool, args.unsigned, args.output)
