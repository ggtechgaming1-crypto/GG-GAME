import os
import struct
import subprocess
import sys
import zipfile

def check_apk(apk_path, expected_pkg=""):
    errors = []
    if not os.path.isfile(apk_path) or os.path.getsize(apk_path) < 10240:
        sys.exit(f"FAIL: APK missing or too small: {apk_path}")

    with zipfile.ZipFile(apk_path, "r") as zf:
        bad = zf.testzip()
        if bad is not None:
            errors.append(f"Corrupt ZIP entry: {bad}")

        dex_found = 0
        for info in zf.infolist():
            if info.filename.startswith("classes") and info.filename.endswith(".dex"):
                dex_found += 1
                magic = zf.read(info.filename)[:8]
                if not magic.startswith(b"dex\n"):
                    errors.append(f"Invalid DEX magic in {info.filename}: {magic!r}")

            if info.compress_type == zipfile.ZIP_STORED and not info.is_dir():
                with open(apk_path, "rb") as raw_f:
                    raw_f.seek(info.header_offset + 26)
                    fn_len, ex_len = struct.unpack("<HH", raw_f.read(4))
                data_offset = info.header_offset + 30 + fn_len + ex_len
                if data_offset % 4 != 0:
                    errors.append(f"Unaligned STORED entry {info.filename}: offset={data_offset} (mod 4 = {data_offset % 4})")

        if dex_found == 0:
            errors.append("No classes*.dex found in APK")

    aapt2 = "/data/data/com.termux/files/usr/bin/aapt2"
    if os.path.isfile(aapt2):
        res = subprocess.run([aapt2, "dump", "badging", apk_path], capture_output=True, text=True)
        if res.returncode != 0:
            errors.append(f"aapt2 badging failed: {res.stderr.strip()[:200]}")
        else:
            out = res.stdout
            if expected_pkg and f"package: name='{expected_pkg}'" not in out:
                errors.append(f"Package mismatch: expected '{expected_pkg}'")
            if "launchable-activity:" not in out:
                errors.append("Missing launchable-activity in AndroidManifest.xml")
            xml_res = subprocess.run([aapt2, "dump", "xmltree", apk_path, "--file", "AndroidManifest.xml"], capture_output=True, text=True)
            if "requiredSplitTypes" in xml_res.stdout or "splitTypes" in xml_res.stdout:
                errors.append("App Bundle split attributes still present in AndroidManifest.xml")

    sig_res = subprocess.run(["apksigner", "verify", apk_path], capture_output=True, text=True)
    if sig_res.returncode != 0:
        errors.append(f"apksigner verify failed: {(sig_res.stderr or sig_res.stdout).strip()[:200]}")

    if errors:
        print("FAIL:")
        for err in errors:
            print("  - " + err)
        sys.exit(1)

    print(f"PASS: {apk_path} ({os.path.getsize(apk_path)} bytes) verified clean, 4-byte aligned, and install-ready!")

if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit("Usage: check_apk.py <apk_path> [expected_package]")
    check_apk(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else "")
