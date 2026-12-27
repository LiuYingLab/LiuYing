"""Check the load segments and APK offsets of all packaged Android 64-bit libraries."""
import struct
import sys
import zipfile
from collections import Counter

PAGE = 16 * 1024
MACHINES = {"arm64-v8a": 183, "x86_64": 62}


def check(archive, entry, abi):
    # Android directly maps uncompressed JNI libraries from the APK. The local
    # header's extra field length can differ from the central directory's.
    if entry.compress_type == zipfile.ZIP_STORED:
        archive.fp.seek(entry.header_offset)
        header = archive.fp.read(30)
        if header[:4] != b"PK\x03\x04":
            raise ValueError("invalid ZIP header")
        name_len, extra_len = struct.unpack_from("<HH", header, 26)
        if (entry.header_offset + 30 + name_len + extra_len) % PAGE:
            raise ValueError("ZIP data not 16 KB aligned")

    with archive.open(entry) as lib:
        header = lib.read(64)
        if header[:6] != b"\x7fELF\x02\x01" or struct.unpack_from("<H", header, 18)[0] != MACHINES[abi]:
            raise ValueError("wrong ELF class, byte order or architecture")
        offset, = struct.unpack_from("<Q", header, 32)
        size, count = struct.unpack_from("<HH", header, 54)
        if size != 56 or offset + size * count > entry.file_size:
            raise ValueError("invalid program header table")
        lib.seek(offset)
        loads = 0
        for i in range(count):
            kind, _, pos, va, _, length, memory, align = struct.unpack("<IIQQQQQQ", lib.read(size))
            if kind != 1:  # PT_LOAD
                continue
            loads += 1
            if align < PAGE or align & (align - 1) or (va - pos) % align:
                raise ValueError(f"PT_LOAD[{i}] offset={pos:#x} vaddr={va:#x} align={align:#x}")
            if memory < length or pos + length > entry.file_size:
                raise ValueError(f"PT_LOAD[{i}] invalid size")
        if not loads:
            raise ValueError("no PT_LOAD segments")
        return loads


def verify(path):
    counts = Counter()
    segments = failed = 0
    with zipfile.ZipFile(path) as archive:
        for entry in archive.infolist():
            parts = entry.filename.split("/")
            if len(parts) != 3 or parts[0] != "lib" or not parts[2].endswith(".so"):
                continue
            abi = parts[1]
            if abi not in MACHINES:
                continue
            counts[abi] += 1
            try:
                segments += check(archive, entry, abi)
            except (ValueError, struct.error) as error:
                print(f"FAIL {entry.filename} {error}")
                failed += 1
    if not counts:
        raise SystemExit("No supported 64-bit libraries found")
    print(f"{path} {dict(counts)} verified LOAD segments={segments} failures={failed}")
    return failed


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: python checks/elf_alignment.py path/to/app.apk")
    sys.exit(1 if verify(sys.argv[1]) else 0)
