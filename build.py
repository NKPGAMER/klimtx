#!/usr/bin/env python3
import argparse
import os
import shutil
import subprocess
import zipfile

ROOT = os.path.dirname(os.path.abspath(__file__))
HOME = os.environ["HOME"]
SDK_DIR = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME") or os.path.join(HOME, "Android", "Sdk")
BUILD_TOOLS = os.path.join(SDK_DIR, "build-tools", "35.0.0")
ANDROID_JAR = os.path.join(SDK_DIR, "platforms", "android-35", "android.jar")
JDK_BIN = os.path.join(HOME, ".local", "tools", "jdk-17.0.12+7", "bin")

AAPT = os.path.join(BUILD_TOOLS, "aapt")
D8 = os.path.join(BUILD_TOOLS, "d8")
ZIPALIGN = os.path.join(BUILD_TOOLS, "zipalign")
APKSIGNER = os.path.join(BUILD_TOOLS, "apksigner")
JAVAC = os.path.join(JDK_BIN, "javac") if os.path.exists(os.path.join(JDK_BIN, "javac")) else "javac"

API_JAR = os.path.join(ROOT, "libs", "api-82.jar")
KEYSTORE = os.environ.get("KLIMTX_KEYSTORE") or os.path.join(HOME, ".android", "debug.keystore")
KS_PASS = os.environ.get("KLIMTX_KS_PASS", "android")
KEY_PASS = os.environ.get("KLIMTX_KEY_PASS", KS_PASS)
KEY_ALIAS = os.environ.get("KLIMTX_KEY_ALIAS", "androiddebugkey")

BUILD = os.path.join(ROOT, "build")
GEN = os.path.join(BUILD, "gen")
CLASSES = os.path.join(BUILD, "classes")
DEX_DIR = os.path.join(BUILD, "dex")
OUT_APK = os.path.join(BUILD, "KlimtX.apk")


RUST_DIR = os.path.join(ROOT, "rust", "grip_core")
NDK_CLANG = os.environ.get("ANDROID_NDK_CLANG") or os.path.join(
    HOME, ".local", "share", "android-ndk-r26d", "toolchains", "llvm",
    "prebuilt", "linux-x86_64", "bin", "aarch64-linux-android29-clang"
)
RUST_SO = os.path.join(RUST_DIR, "target", "aarch64-linux-android", "release", "libgrip_core.so")


def run(cmd, env=None):
    print("Running:", " ".join(cmd))
    res = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, env=env)
    if res.returncode != 0:
        print("STDOUT:\n", res.stdout)
        print("STDERR:\n", res.stderr)
        raise RuntimeError(f"Command failed with code {res.returncode}")
    return res


def build_rust():
    env = os.environ.copy()
    env["CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER"] = NDK_CLANG
    env["RUSTFLAGS"] = "-C link-arg=-Wl,-z,max-page-size=16384"
    run(["cargo", "build", "--manifest-path", os.path.join(RUST_DIR, "Cargo.toml"),
         "--release", "--target", "aarch64-linux-android"], env=env)
    if not os.path.exists(RUST_SO):
        raise RuntimeError(f"Missing Rust output: {RUST_SO}")
    print(f"Rust arm64 build succeeded ({os.path.getsize(RUST_SO) / 1024:.1f} KB)")


def build():
    build_rust()
    for d in [GEN, CLASSES, DEX_DIR]:
        shutil.rmtree(d, ignore_errors=True)
        os.makedirs(d, exist_ok=True)

    unaligned = os.path.join(BUILD, "unaligned.apk")
    aligned = os.path.join(BUILD, "aligned.apk")
    if os.path.exists(unaligned):
        os.remove(unaligned)

    run([
        AAPT, "package", "-f", "-m",
        "-M", os.path.join(ROOT, "AndroidManifest.xml"),
        "-S", os.path.join(ROOT, "res"),
        "-A", os.path.join(ROOT, "assets"),
        "-I", ANDROID_JAR,
        "-J", GEN,
        "-F", unaligned,
    ])

    java_files = []
    for base in [os.path.join(ROOT, "src"), GEN]:
        for dp, _, fns in os.walk(base):
            for fn in fns:
                if fn.endswith(".java"):
                    java_files.append(os.path.join(dp, fn))

    run([
        JAVAC, "-source", "8", "-target", "8",
        "-Xlint:none",
        "-cp", f"{ANDROID_JAR}:{API_JAR}",
        "-d", CLASSES,
    ] + sorted(java_files))
    print(f"Java compilation succeeded ({len(java_files)} files)!")

    class_files = []
    for dp, _, fns in os.walk(CLASSES):
        for fn in fns:
            if fn.endswith(".class"):
                class_files.append(os.path.join(dp, fn))

    run([
        D8, "--min-api", "29",
        "--lib", ANDROID_JAR,
        "--output", DEX_DIR,
    ] + sorted(class_files))
    dex_path = os.path.join(DEX_DIR, "classes.dex")
    print("DEX generation succeeded!")

    with zipfile.ZipFile(unaligned, "a", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.write(dex_path, "classes.dex")
        # Native .so stored uncompressed so zipalign -P 16 aligns it for Android 15+/16KB kernels
        zf.write(RUST_SO, "lib/arm64-v8a/libgrip_core.so", compress_type=zipfile.ZIP_STORED)

    run([ZIPALIGN, "-P", "16", "-f", "4", unaligned, aligned])
    if not os.path.exists(KEYSTORE):
        raise RuntimeError(
            f"Keystore not found: {KEYSTORE}. Set KLIMTX_KEYSTORE/KLIMTX_KS_PASS/KLIMTX_KEY_ALIAS "
            "or generate a debug keystore via keytool."
        )
    run([
        APKSIGNER, "sign",
        "--v1-signing-enabled", "true",
        "--v2-signing-enabled", "true",
        "--v3-signing-enabled", "true",
        "--v4-signing-enabled", "false",
        "--ks", KEYSTORE,
        "--ks-pass", f"pass:{KS_PASS}",
        "--key-pass", f"pass:{KEY_PASS}",
        "--ks-key-alias", KEY_ALIAS,
        "--out", OUT_APK,
        aligned,
    ])
    size_kb = os.path.getsize(OUT_APK) / 1024
    print(f"Success -> {OUT_APK} ({size_kb:.1f} KB)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--install", action="store_true", help="Install APK via adb")
    parser.add_argument("--adb-host", default=None, help="Optional ADB host (-H)")
    parser.add_argument("-s", "--serial", default=None, help="Optional ADB serial (-s)")
    args = parser.parse_args()
    build()
    if args.install:
        adb_cmd = ["adb"]
        if args.adb_host:
            adb_cmd += ["-H", args.adb_host]
        if args.serial:
            adb_cmd += ["-s", args.serial]
        run(adb_cmd + ["wait-for-device"])
        run(adb_cmd + ["install", "-r", OUT_APK])
