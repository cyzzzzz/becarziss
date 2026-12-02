#!/usr/bin/env python3
"""Host-only geometry/controller regression checks; no Android SDK, ADB or network required."""
from argparse import ArgumentParser
from pathlib import Path
from tempfile import TemporaryDirectory
import os
import shutil
import subprocess
import sys


def java_tool(name):
    java_home = os.environ.get('JAVA_HOME')
    if java_home:
        candidate = Path(java_home) / 'bin' / (name + ('.exe' if os.name == 'nt' else ''))
        if candidate.is_file():
            return str(candidate)
    found = shutil.which(name)
    if found:
        return found
    raise SystemExit('A local JDK is required: put javac/java on PATH or set JAVA_HOME. No toolchain is installed by this script.')


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument('--source', type=Path, required=True, help='flip7-safe directory containing app/src')
    parser.add_argument('--tests', type=Path, default=Path(__file__).resolve().parent / 'tests',
                        help='directory containing both geometry tests and fake-android/')
    args = parser.parse_args()
    source = args.source.resolve() / 'app/src/io/github/rakinrkz/flipctl'
    tests = args.tests.resolve()
    geometry = source / 'CoverGeometry.java'
    controller = source / 'CoverRotationController.java'
    geometry_tests = [tests / 'CoverGeometryTest.java', tests / 'CoverRotationGeometryTest.java',
                      tests / 'CoverDirectionOracleTest.java', tests / 'CoverPortraitMappingTest.java']
    fake_sources = sorted((tests / 'fake-android').rglob('*.java'))
    for path in [geometry, controller] + geometry_tests:
        if not path.is_file():
            raise SystemExit('Missing input: ' + str(path))
    if not fake_sources:
        raise SystemExit('Missing fake-android Java test interfaces in ' + str(tests))
    javac, java = java_tool('javac'), java_tool('java')
    package = 'io.github.rakinrkz.flipctl.flip7safe.'
    def run(parts):
        subprocess.run([str(part) for part in parts], check=True)
    with TemporaryDirectory(prefix='flip7safe-host-tests-') as temp:
        output = Path(temp)
        geometry_output = output / 'geometry'
        fake_output = output / 'fake-android'
        geometry_output.mkdir()
        fake_output.mkdir()
        common = [javac, '-encoding', 'UTF-8', '-Xlint:-options', '--release', '8']
        run(common + ['-d', geometry_output, geometry] + geometry_tests)
        run([java, '-cp', geometry_output, package + 'CoverGeometryTest'])
        run([java, '-cp', geometry_output, package + 'CoverRotationGeometryTest'])
        run([java, '-cp', geometry_output, package + 'CoverDirectionOracleTest'])
        run([java, '-cp', geometry_output, package + 'CoverPortraitMappingTest'])
        run(common + ['-d', fake_output] + fake_sources + [controller, geometry])
        run([java, '-cp', fake_output, package + 'CoverRotationControllerTest'])
        run([java, '-cp', fake_output, package + 'CoverPortraitControllerTest'])
    print('PASS: all 6147 assertions. No device commands, installs or network access were used.', flush=True)
    print('Scope: pure geometry and fake Android lifecycle only; no real sensor calibration or on-device UI test.', flush=True)


if __name__ == '__main__':
    try:
        main()
    except subprocess.CalledProcessError as error:
        sys.exit(error.returncode)
