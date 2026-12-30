#!/usr/bin/env python3
"""Runs the desktop-JVM tests for the Phase 3 PIN-bound vault envelope.

Compiles android core classes plus android/tools/VaultCryptoTest.java into a
temporary directory and executes the test class. Android Keystore, BiometricPrompt
and on-device UI paths are not exercised here; they are covered by the manual QA
checklist in docs/phase3-keystore-and-auth.md.
"""
from __future__ import annotations

import json
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CORE_SRC = ROOT / "android" / "app" / "src" / "main" / "java" / "com" / "ibot" / "wallet" / "core"
TEST_SRC = ROOT / "android" / "tools" / "VaultCryptoTest.java"
BC_JAR = ROOT / "android" / "app" / "libs" / "bcprov-jdk18on-1.77.jar"


def find_jdk() -> tuple[str, str]:
    home = os.environ.get("JAVA_HOME")
    if home:
        javac = os.path.join(home, "bin", "javac")
        java = os.path.join(home, "bin", "java")
        if os.path.exists(javac) and os.path.exists(java):
            return javac, java
    javac = shutil.which("javac")
    java = shutil.which("java")
    if not javac or not java:
        raise SystemExit("JDK not found: set JAVA_HOME or put javac/java on PATH")
    return javac, java


def main() -> int:
    javac, java = find_jdk()
    with tempfile.TemporaryDirectory(prefix="ibot-vault-test-") as tmp:
        sources = [str(p) for p in sorted(CORE_SRC.glob("*.java"))] + [str(TEST_SRC)]
        subprocess.run([javac, "-cp", str(BC_JAR), "-d", tmp, *sources], check=True)
        out = subprocess.check_output(
            [java, "-cp", f"{tmp}{os.pathsep}{BC_JAR}", "com.ibot.wallet.core.VaultCryptoTest"],
            text=True,
        )
        result = json.loads(out.strip().splitlines()[-1])
        if not result.get("ok"):
            raise SystemExit("VaultCryptoTest did not report ok")
        print(f"VaultCryptoTest: OK ({result['checks']} checks)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
