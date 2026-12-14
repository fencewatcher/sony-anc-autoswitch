"""Read-only inspection of the supplied XM6 update container. Python 3, no dependencies."""
import argparse
from collections import Counter
import hashlib
import math
from pathlib import Path
import struct


def inspect(data):
    print("SHA-256", hashlib.sha256(data).hexdigest())
    # Layout observed in the 3.1.5 sample. Stop at padding, never follow destinations.
    header = memoryview(data)[:4096]
    pos = 0x100
    records = {}
    while pos + 4 <= len(header):
        tag, size = struct.unpack_from("<HH", header, pos)
        if tag == 0xFFFF:
            break
        end = pos + 4 + size
        if end > len(header) or tag in records:
            raise ValueError(f"Unexpected record at {pos:#x}")
        value = header[pos + 4:end]
        records[tag] = value
        label = bytes(value).split(b"\0")[0] if tag in (0x13, 0x20, 0x21) else ""
        print(f"{pos:#05x}  tag {tag:#04x}  {size:3} bytes", label)
        pos = end

    _, offset, size = struct.unpack("<HII", records[0x11])
    if not size or offset != 4096 or offset + size != len(data):
        raise ValueError("Unexpected payload extent")
    counts = Counter(memoryview(data)[offset:])
    entropy = -sum((n / size) * math.log2(n / size) for n in counts.values())
    print(f"Payload {offset:#x} + {size:#x}, Shannon entropy {entropy:.6f} bits/byte")

    triples, blocks = records[0x12], records[0x14]
    count, = struct.unpack_from("<I", triples)
    if len(triples) != 4 + count * 12 or len(blocks) != 4 + count * 32 or blocks[:4] != triples[:4]:
        raise ValueError("Unexpected table lengths")
    print("Candidate start, length, third field (hex)")
    cursor = offset
    for start, length, third in struct.iter_unpack("<III", triples[4:]):
        if start != cursor:
            raise ValueError("Non-contiguous table")
        print(f"{start:08x}  {length:08x}  {third:08x}")
        cursor += length
    print(f"Table end {cursor:#x}, physical file end {len(data):#x}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("firmware", type=Path)
    try:
        inspect(parser.parse_args().firmware.read_bytes())
    except (OSError, ValueError, KeyError, struct.error) as error:
        parser.error(str(error))
