"""Verify ELF64 load segment alignment for native libraries in APK."""
import struct
import sys
import zipfile

with zipfile.ZipFile(sys.argv[1]) as z:
    libs = [p for p in z.namelist() if p.startswith("lib/") and p.endswith(".so")]
    assert libs, "No native libraries"
    for name in libs:
        data = z.read(name)
        assert data[:6] == b"\x7fELF\x02\x01", name
        off = struct.unpack_from("<Q", data, 32)[0]
        size, count = struct.unpack_from("<HH", data, 54)
        assert size >= 56 and count > 0, name
        loads = 0
        for i in range(count):
            pos = off + size*i
            kind, _, offset, vaddr, _, _, _, align = struct.unpack_from("<IIQQQQQQ", data, pos)
            if kind == 1:
                loads += 1
                assert align >= 16384 and (vaddr-offset) % 16384 == 0, (name, align)
        assert loads > 0, name
        print(name, "16 KiB PT_LOAD alignment OK")
