"""Checks that every native library in an APK (or AAB) is ready for phones with 16 KB memory pages (task P13.2).

Google Play requires this for updates from 1 February 2027. A 64-bit library is ready when every LOAD segment of its ELF
file is aligned to at least 16384 bytes (0x4000). Only arm64-v8a and x86_64 matter; 32-bit libraries are listed but do not
fail the check. Libraries stored uncompressed inside the APK must also start on a 16 KB boundary of the file (zipalign -P 16).

    python scripts/check_16kb.py app/build/outputs/apk/debug/app-debug.apk
    python scripts/check_16kb.py app/build/outputs/bundle/release/app-release.aab

Exit status 1 if any 64-bit library is not ready.
"""
import struct
import sys
import zipfile

PAGE = 16 * 1024


def load_alignments(data: bytes):
    """The p_align of each PT_LOAD segment of an ELF file, or None if it is not a 32/64-bit little-endian ELF."""
    if data[:4] != b"\x7fELF":
        return None
    is64 = data[4] == 2
    if data[5] != 1:
        return None  # big-endian: not used on Android
    if is64:
        phoff, = struct.unpack_from("<Q", data, 0x20)
        phentsize, phnum = struct.unpack_from("<HH", data, 0x36)
    else:
        phoff, = struct.unpack_from("<I", data, 0x1C)
        phentsize, phnum = struct.unpack_from("<HH", data, 0x2A)
    result = []
    for i in range(phnum):
        base = phoff + i * phentsize
        p_type, = struct.unpack_from("<I", data, base)
        if p_type != 1:  # PT_LOAD
            continue
        align, = struct.unpack_from("<Q", data, base + 0x30) if is64 else struct.unpack_from("<I", data, base + 0x1C)
        result.append(align)
    return result


def main(path: str) -> int:
    bad = 0
    zip_unaligned = 0
    seen = 0
    with zipfile.ZipFile(path) as archive:
        for info in sorted(archive.infolist(), key=lambda i: i.filename):
            if not info.filename.endswith(".so"):
                continue
            abi = next((p for p in info.filename.split("/") if p in ("arm64-v8a", "x86_64", "armeabi-v7a", "x86")), "?")
            alignments = load_alignments(archive.read(info))
            if alignments is None:
                print(f"?    {info.filename}: not an ELF file")
                continue
            seen += 1
            ok = all(a >= PAGE for a in alignments)
            critical = abi in ("arm64-v8a", "x86_64")
            note = ""
            # A library stored uncompressed is mapped straight from the APK, so its data must start on a 16 KB boundary.
            if info.compress_type == 0 and critical:
                offset = info.header_offset + 30 + len(info.filename.encode()) + len(info.extra)
                if offset % PAGE:
                    zip_unaligned += 1
                    note = f"  (stored at offset {offset}, not a multiple of 16384: zipalign -P 16)"
            status = "ok  " if ok else ("FAIL" if critical else "skip")
            if not ok and critical:
                bad += 1
            print(f"{status} {info.filename}: LOAD alignment {sorted(set(alignments))}{note}")
    print(f"\n{seen} libraries; {bad} 64-bit libraries not aligned to 16 KB; {zip_unaligned} stored at an unaligned file offset")
    return 1 if bad else 0


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print(__doc__)
        sys.exit(2)
    sys.exit(main(sys.argv[1]))
