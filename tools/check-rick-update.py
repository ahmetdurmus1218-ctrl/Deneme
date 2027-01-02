"""Run on a fresh, root-capable arm64 AOSP emulator only. Never clears app data."""
import argparse
import hashlib
import pathlib
import re
import subprocess

PACKAGE = "io.github.ahmetdurmus1218.jarvis"
BASELINES = {
    13202: "0fcc052fcc39cab71890e72bdac4cb4488da507145f8a542c0b5a1f9f1af8c28",
    13201: "61d307458aae673dc688f7c1c5c31e6f075dbc92ef92e983616e92899b516de4",
    12601: "5bd12df66c6f2e8c2bb21619fe19bee4b05ee5890f56e7c9a48cd4240289b59c",
    12604: "d66ad74e920d6c8a3941df16186215126b542ed8e3dd3d31e564ce64610fa8de",
}
CERT = "165e449e230b221e3df1d93aa30f286ec6989b16f6a4e879c656510a0ca25deb"


def run(*args, data=None):
    return subprocess.check_output(args, input=data).decode().strip()


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def inspect(apk):
    sha = hashlib.sha256(pathlib.Path(apk).read_bytes()).hexdigest()
    signer = run("apksigner", "verify", "--print-certs", apk)
    certs = re.findall(r"certificate SHA-256 digest: ([0-9a-f]+)", signer)
    info = run("aapt", "dump", "badging", apk)
    pkg, code = re.search(r"package: name='([^']+)' versionCode='(\d+)'", info).groups()
    abi = re.search(r"^native-code: (.+)$", info, re.M).group(1)
    permissions = sorted(run("aapt", "dump", "permissions", apk).splitlines())
    print(apk, sha, certs, pkg, code, abi)
    require(certs == [CERT] and pkg == PACKAGE, "Package or signer mismatch")
    return sha, int(code), abi, permissions


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("old")
    parser.add_argument("new")
    parser.add_argument("--baseline-code", type=int, choices=BASELINES, default=12601)
    parser.add_argument("--emulator", help="Fresh AOSP emulator serial, omit for package checks only")
    args = parser.parse_args()
    old = inspect(args.old)
    new = inspect(args.new)
    require(old[:2] == (BASELINES[args.baseline_code], args.baseline_code), "Expected exact published baseline")
    require(new[1] > old[1] and old[2:] == new[2:], "Version, ABI or permissions mismatch")
    if not args.emulator:
        print("Package checks passed. Emulator test not run.")
        return

    def adb(*cmd, data=None):
        return run("adb", "-s", args.emulator, *cmd, data=data)

    require(re.fullmatch("emulator-[0-9]+", args.emulator), "Expected emulator serial")
    require(adb("shell", "getprop", "ro.kernel.qemu") == "1", "Expected emulator")
    require("arm64-v8a" in adb("shell", "getprop", "ro.product.cpu.abilist"), "Requires arm64")
    require(not adb("shell", "pm", "list", "packages", PACKAGE), "Use a fresh emulator")
    adb("root")
    adb("wait-for-device")
    require(adb("shell", "id", "-u") == "0", "Requires root-capable AOSP image")
    adb("install", args.old)
    base = "/data/user/0/" + PACKAGE
    owner = adb("shell", "stat", "-c", "%u:%g", base)
    require(re.fullmatch(r"\d+:\d+", owner), "Missing app directory")
    model = b"synthetic model check\n"
    files = {
        "models/synthetic.bin": model,
        "models/synthetic.bin.verified": hashlib.sha256(model).hexdigest().encode(),
        "app/settings.json": b'{"voiceEnabled":false,"speechRate":0.95}',
    }
    for name, data in files.items():
        path = base + "/files/" + name
        adb("shell", "mkdir", "-p", path.rsplit("/", 1)[0])
        adb("shell", "cat > " + path, data=data)
    adb("shell", "chown", "-R", owner, base + "/files")
    adb("shell", "restorecon", "-R", base + "/files")

    def verify():
        for name, data in files.items():
            actual = adb("shell", "sha256sum", base + "/files/" + name).split()[0]
            require(actual == hashlib.sha256(data).hexdigest(), "Changed " + name)
            print(name, actual)

    verify()
    adb("install", "-r", args.new)
    verify()
    print("Upgrade preserved all three files.")


if __name__ == "__main__":
    main()
