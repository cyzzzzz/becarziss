"""Offline reproduction of the pinned APK payload. Uses temporary build files and no signing key."""
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

BASE = Path(__file__).resolve().parent
SRC = BASE / "source"
APP = SRC / "app"
SDK = Path(os.environ.get("ANDROID_HOME", str(Path.home() / "Library/Android/sdk")))
TOOLS = SDK / "build-tools/35.0.0"
PLATFORM = SDK / "platforms/android-35/android.jar"
JAVA = Path(os.environ.get("FLIP7_JDK", "/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home"))
RELEASE = BASE.parent / "outputs/v1.1.1"
PINS = {
    "Screens-Flip7-Safe-1.1.1.apk": (4, "5c8caae951b71b9e739789a21fadd0b4423681c0784d85fee2f7e40e311eb89f"),
    "Screens-Flip7-Safe-1.1.1-rollback.apk": (5, "4a2afbbc9443121a0f63137c348e9397272d04045d3a5c91b77414657ee7d0db"),
}
CERT = "ccee5b7991ec9dc64b510ef7f69cf7b84a363ab25a41fa9b52e7f87951519bcc"
env = dict(os.environ, JAVA_HOME=str(JAVA), PATH=str(JAVA / "bin") + os.pathsep + os.environ["PATH"])

def run(*args, capture=False):
    return subprocess.run(list(map(str, args)), env=env, check=True, text=True,
                          stdout=subprocess.PIPE if capture else None).stdout

def verify():
    with tempfile.TemporaryDirectory(prefix="flip7-verify-") as temporary:
        b = Path(temporary)
        for name in ["assets/licenses", "gen", "classes", "dex"]:
            (b / name).mkdir(parents=True)
        shutil.copyfile(SRC / "flipctl.sh", b / "assets/flipctl.sh")
        for name in ("LICENSE", "THIRD_PARTY_NOTICES.md"):
            shutil.copyfile(SRC / name, b / "assets/licenses" / name)
        run(TOOLS / "aapt2", "compile", "--dir", APP / "res", "-o", b / "res.zip")
        jars = sorted((BASE / "libs").glob("*.jar"))
        for name, (code, digest) in PINS.items():
            archive = RELEASE / name
            if hashlib.sha256(archive.read_bytes()).hexdigest() != digest:
                raise ValueError("Unexpected archive digest: " + name)
            cert = run(TOOLS / "apksigner", "verify", "--print-certs", archive, capture=True)
            if "Signer #1 certificate SHA-256 digest: " + CERT not in cert:
                raise ValueError("Unexpected signer: " + name)
            pkg = b / (str(code) + ".apk")
            run(TOOLS / "aapt2", "link", "-I", PLATFORM, "--manifest", APP / "AndroidManifest.xml",
                "--min-sdk-version", "33", "--target-sdk-version", "35", "--version-code", code,
                "--version-name", "1.1.1-flip7safe", "-A", b / "assets", "--java", b / "gen",
                "-o", pkg, b / "res.zip")
            if not (b / "dex/classes.dex").exists():
                sources = sorted((APP / "src").rglob("*.java")) + sorted((b / "gen").rglob("*.java"))
                run(JAVA / "bin/javac", "-encoding", "UTF-8", "--release", "8", "-cp",
                    os.pathsep.join(map(str, [PLATFORM] + jars)), "-d", b / "classes", *sources)
                run(JAVA / "bin/jar", "cf", b / "classes.jar", "-C", b / "classes", ".")
                run(TOOLS / "d8", "--release", "--min-api", "33", "--lib", PLATFORM,
                    "--output", b / "dex", b / "classes.jar", *jars)
            with zipfile.ZipFile(pkg) as built, zipfile.ZipFile(archive) as previous:
                expected = {s for s in previous.namelist() if not s.startswith("META-INF/")}
                actual = {s: built.read(s) for s in built.namelist()}
                actual["classes.dex"] = (b / "dex/classes.dex").read_bytes()
                mismatch = sorted(s for s in expected | actual.keys()
                                  if s not in expected or actual.get(s) != previous.read(s))
                if mismatch:
                    raise ValueError("Payload differences: " + ", ".join(mismatch))
                print(f"PASS {name}: archive SHA-256, signer and all {len(expected)} payload entries")

if __name__ == "__main__":
    verify()
