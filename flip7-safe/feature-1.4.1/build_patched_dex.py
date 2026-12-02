"""Keep the exported 1.4 program and attach the new Java helpers at its original action paths."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
from zipfile import ZipFile

BASE_DIGEST = "f54d1efaf4bc041ddb2f5c9668eb8119952dd8c975076616aa5589b52daf7c5c"
APKTOOL_DIGEST = "dbf930b076c6b9be08d57c449cacefc3bdd6b71ebd59b3066fc0e1f5b14f9423"
PATCH = Path(__file__).resolve().with_name("base14-hooks.patch")

def verified(path, expected):
    if hashlib.sha256(path.read_bytes()).hexdigest() != expected:
        raise ValueError(f"SHA-256 mismatch for {path}")
    return path.resolve()

def build(base, apktool, output, java):
    tool = [java, "-jar", str(verified(apktool, APKTOOL_DIGEST))]
    base = verified(base, BASE_DIGEST)
    with TemporaryDirectory(prefix="flip7-14-hooks-") as tmp:
        root = Path(tmp)
        decoded = root / "decoded"
        assembled = root / "assembled.apk"
        subprocess.run([*tool,"d","--no-res","--frame-path",str(root/"framework"),"-o",str(decoded),str(base)],check=True)
        subprocess.run(["git","apply","--no-index","--check",str(PATCH)],cwd=decoded,check=True)
        subprocess.run(["git","apply","--no-index",str(PATCH)],cwd=decoded,check=True)
        subprocess.run([*tool,"b","--frame-path",str(root/"framework"),"-o",str(assembled),str(decoded)],check=True)
        with ZipFile(assembled) as apk:
            dex=apk.read("classes.dex")
        if not dex.startswith(b"dex\n") or b"CoverDesktopRotation;" not in dex or b"CoverTimeout;" not in dex:
            raise ValueError("Rebuilt DEX has invalid header or is missing the new helper references")
        output.parent.mkdir(parents=True,exist_ok=True)
        output.write_bytes(dex)

if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base",type=Path,required=True)
    parser.add_argument("--apktool",type=Path,required=True,help="Official Apktool 3.0.3 JAR")
    parser.add_argument("--output",type=Path,required=True,help="Destination classes.dex")
    parser.add_argument("--java",default=str(Path(os.environ["JAVA_HOME"])/"bin/java") if os.environ.get("JAVA_HOME") else "java")
    opts=parser.parse_args()
    build(opts.base,opts.apktool,opts.output,opts.java)
