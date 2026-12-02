"""Disassemble a built 1.4.1 APK offline and check hooks, helper linkage and icon bindings."""
import argparse
from collections import Counter
from pathlib import Path
import hashlib
import re
import subprocess
from tempfile import TemporaryDirectory


APKTOOL_SHA256 = "dbf930b076c6b9be08d57c449cacefc3bdd6b71ebd59b3066fc0e1f5b14f9423"
PACKAGE = "Lio/github/rakinrkz/flipctl/flip7safe/"
CONTEXT = "Landroid/content/Context;"
ROTATION = "CoverDesktopRotation;->"
TIMEOUT = "CoverTimeout;->"
APPLY = f"{ROTATION}apply({CONTEXT}I)V"
IF_ACTIVE = f"{ROTATION}applyIfActive({CONTEXT}I)V"
ENTER = f"{ROTATION}enter({CONTEXT}Ljava/lang/String;)V"
ADD_ROW = f"{TIMEOUT}addRow(Landroid/app/Activity;Landroid/widget/LinearLayout;)V"
METHOD = re.compile(r"^\.method [^\n]* (\S+)\n([\s\S]*?)^\.end method", re.M)


def require(condition, message):
    if not condition:
        raise ValueError(message)


def check(decoding, primary_only):
    classes = {}
    helpers = set()
    for path in sorted(decoding.glob("smali*/io/github/rakinrkz/flipctl/flip7safe/*.smali")):
        source = path.read_text()
        require(path.stem not in classes, f"Duplicate class {path.stem}")
        classes[path.stem] = source
        if path.stem.startswith(("CoverDesktopRotation", "CoverTimeout")):
            helpers.add(path.stem)

    expected = {
        ("CoverActivity$$ExternalSyntheticLambda0", "onClick(Landroid/view/View;)V", APPLY): 1,
        ("CoverButtonService$$ExternalSyntheticLambda2", "run()V", APPLY): 2,
        ("SettingsActivity$$ExternalSyntheticLambda11", "onClick(Landroid/content/DialogInterface;I)V", IF_ACTIVE): 1,
        ("FlipShell", f"switchTo({CONTEXT}Ljava/lang/String;){PACKAGE}FlipShell$Result;", ENTER): 1,
        ("SettingsActivity", "onCreate(Landroid/os/Bundle;)V", ADD_ROW): 1,
    }
    observed = Counter()
    referenced = re.compile(re.escape(PACKAGE) + r"((?:CoverDesktopRotation|CoverTimeout);->\S+)")
    for owner, source in classes.items():
        if owner in helpers:
            continue
        for signature, code in METHOD.findall(source):
            for target in referenced.findall(code):
                observed[(owner, signature, target)] += 1
    require(observed == expected, f"Call sites differ: {observed!r}")

    overlay = classes["CoverButtonService$$ExternalSyntheticLambda2"]
    require(overlay.count("->openPanel()V") == 1, "Floating rotation reopens the panel or lost the open shortcut")
    bindings = [
        ("CoverActivity", "addHeaderActions(Landroid/widget/LinearLayout;)V", "0x7f02000b", "0x7f050064"),
        ("MainActivity", "onCreate(Landroid/os/Bundle;)V", "0x7f020008", "0x7f050009"),
    ]
    for owner, method, drawable, label in bindings:
        code = dict(METHOD.findall(classes[owner]))[method]
        binding = (rf"const (\w+), {drawable}\s+const (\w+), {label}"
                   r"\s+invoke-static \{p0, \1, \2, \w+\}, [^\n]+->iconButton\(")
        require(re.search(binding, code), f"{owner} no longer binds the expected icon and accessibility label")
    require(re.search(r"->ok\(\)Z\s+move-result (\w+)\s+if-eqz \1, (:\w+)"
                      r"\s+invoke-static [^\n]+->update[^\n]+\s+invoke-static [^\n]+->enter[^\n]+\s+\2\s+return-object",
                      classes["FlipShell"]), "Explicit switch success guard changed")
    print("Verified six original UI/mode call sites, both icon bindings and the success guard.")
    if primary_only:
        return

    require({"CoverDesktopRotation", "CoverTimeout"} <= helpers, "Final DEX is missing a helper class")
    members = {}
    for name, source in classes.items():
        members[name] = set(dict(METHOD.findall(source)))
        members[name].update(re.findall(r"^\.field [^\n]*? (\S+:\S+)(?: = .*|)$", source, re.M))

    links = set()
    link = re.compile(re.escape(PACKAGE) + r"([^;\s]+);->([^\s,]+)")
    seen = set()
    for name in helpers:
        for owner, member in link.findall(classes[name]):
            require(member in members.get(owner, set()), f"Unresolved {name} reference to {owner}.{member}")
            seen.add((owner, member))
    for _, _, target in expected:
        owner, member = target.split(";->")
        require(member in members[owner], f"Unresolved call from baseline to {target}")
        require(re.search(r"^\.method [^\n]*\bstatic\b[^\n]* " + re.escape(member) + r"$", classes[owner], re.M),
                f"Helper {target} is not static")
        links.add((owner, member))
    print(f"Verified {len(links)} static helper entry points and {len(seen)} distinct in-package helper references.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--apktool", type=Path, required=True, help="Official Apktool 3.0.3 JAR")
    parser.add_argument("--java", default="java")
    parser.add_argument("--primary-only", action="store_true", help="Validate just the patched 1.4 primary DEX")
    args = parser.parse_args()
    require(hashlib.sha256(args.apktool.read_bytes()).hexdigest() == APKTOOL_SHA256, "Unrecognized Apktool JAR")
    with TemporaryDirectory(prefix="flip7-dex-links-") as tmp:
        root = Path(tmp)
        decoding = root / "decoded"
        subprocess.run([args.java, "-jar", str(args.apktool.resolve()), "d", "--no-res",
                        "--frame-path", str(root / "framework"), "-o", str(decoding),
                        str(args.apk.resolve())], check=True)
        check(decoding, args.primary_only)


if __name__ == "__main__":
    main()
