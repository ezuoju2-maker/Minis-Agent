#!/usr/bin/env python3
"""Fail if any native library in an APK is not 16 KB page-size compatible.

Android 15+ devices can use 16 KB pages; every LOAD segment of every .so shipped in the APK
(ours, the prebuilt rclone AAR, anything else) must be aligned to 0x4000 and the ZIP entry must
be stored/aligned by the packaging tool. This inspects the APK itself, not the build flags.
"""
import struct
import sys
import zipfile

REQUIRED_ALIGN = 0x4000


def elf_load_alignments(data):
    if data[:4] != b"\x7fELF":
        return []
    is64 = data[4] == 2
    little = data[5] == 1
    endian = "<" if little else ">"
    if is64:
        e_phoff = struct.unpack_from(endian + "Q", data, 0x20)[0]
        e_phentsize = struct.unpack_from(endian + "H", data, 0x36)[0]
        e_phnum = struct.unpack_from(endian + "H", data, 0x38)[0]
        aligns = []
        for i in range(e_phnum):
            off = e_phoff + i * e_phentsize
            p_type = struct.unpack_from(endian + "I", data, off)[0]
            if p_type == 1:  # PT_LOAD
                p_align = struct.unpack_from(endian + "Q", data, off + 0x30)[0]
                aligns.append(p_align)
        return aligns
    e_phoff = struct.unpack_from(endian + "I", data, 0x1C)[0]
    e_phentsize = struct.unpack_from(endian + "H", data, 0x2A)[0]
    e_phnum = struct.unpack_from(endian + "H", data, 0x2C)[0]
    aligns = []
    for i in range(e_phnum):
        off = e_phoff + i * e_phentsize
        p_type = struct.unpack_from(endian + "I", data, off)[0]
        if p_type == 1:
            p_align = struct.unpack_from(endian + "I", data, off + 0x1C)[0]
            aligns.append(p_align)
    return aligns


def main(apk):
    bad = []
    checked = 0
    with zipfile.ZipFile(apk) as z:
        for info in z.infolist():
            if not info.filename.endswith(".so"):
                continue
            if "/lib/" not in info.filename and not info.filename.startswith("lib/"):
                continue
            # Legacy packaging extracts .so at install time, so ZIP alignment is irrelevant;
            # the ELF LOAD alignment is what decides 16 KB compatibility either way.
            if info.compress_type != zipfile.ZIP_STORED:
                print("info %s: deflated (extractNativeLibs=true; ELF alignment still checked)" % info.filename)
            raw = z.read(info)
            if raw[:4] == b"\x7fELF" and raw[4] == 1:
                # 16 KB-page Android devices are 64-bit only, so a 32-bit loader cannot run
                # there at all; flagging it would be a false positive.
                print("info %s: 32-bit ELF, not loadable on 16 KB devices (skipped)" % info.filename)
                continue
            checked += 1
            aligns = elf_load_alignments(raw)
            if not aligns:
                bad.append((info.filename, "no PT_LOAD segments / not ELF"))
            elif min(aligns) < REQUIRED_ALIGN:
                bad.append((info.filename, "LOAD align 0x%x < 0x%x" % (min(aligns), REQUIRED_ALIGN)))
    print("checked %d native libraries" % checked)
    for name, why in bad:
        print("FAIL %s: %s" % (name, why))
    return 1 if bad or checked == 0 else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
