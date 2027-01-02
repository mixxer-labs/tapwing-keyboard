#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Build/verify memory-mapped binary dictionaries (.twdict) from .tsv.gz assets."""

import argparse
import gzip
import pathlib
import struct

MAGIC_DICT = 0x31445754  # "TWD1"
VERSION = 1


def compile_dictionary(tsv_gz: pathlib.Path, out_file: pathlib.Path) -> int:
    entries: dict[bytes, tuple[bytes, int]] = {}
    with gzip.open(tsv_gz, "rt", encoding="utf-8") as fh:
        for raw in fh:
            line = raw.strip()
            if not line or line.startswith("#"):
                continue
            parts = line.split("\t")
            if len(parts) < 2:
                continue
            word = parts[0].strip()
            try:
                freq = int(parts[1].strip())
            except ValueError:
                continue
            if freq <= 0 or len(word) < 2:
                continue
            key = word.lower().encode("utf-8")
            canon = word.encode("utf-8")
            prev = entries.get(key)
            if prev is None or freq > prev[1]:
                entries[key] = (canon, freq)

    sorted_keys = sorted(entries.keys())
    pool = bytearray()
    index = bytearray()
    canon_tbl = bytearray()
    for key in sorted_keys:
        canon, freq = entries[key]
        k_off = len(pool)
        pool.extend(key)
        index.extend(struct.pack("<III", k_off, len(key), freq))
        if canon != key:
            c_off = len(pool)
            pool.extend(canon)
            canon_tbl.extend(struct.pack("<II", c_off, len(canon)))
        else:
            canon_tbl.extend(struct.pack("<II", 0, 0))

    header_bytes = 28
    idx_off = header_bytes
    can_off = idx_off + len(index)
    pool_off = can_off + len(canon_tbl)
    out_file.parent.mkdir(parents=True, exist_ok=True)
    with out_file.open("wb") as out:
        out.write(struct.pack("<IIIIIII", MAGIC_DICT, VERSION, len(sorted_keys), idx_off, can_off, pool_off, len(pool)))
        out.write(index)
        out.write(canon_tbl)
        out.write(pool)
    return len(sorted_keys)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--src", default="app/src/main/assets/dictionaries")
    parser.add_argument("--out", required=True)
    args = parser.parse_args()
    src_dir = pathlib.Path(args.src)
    out_dir = pathlib.Path(args.out)
    for tsv_gz in sorted(src_dir.glob("*.tsv.gz")):
        dest = out_dir / (tsv_gz.name.replace(".tsv.gz", ".twdict"))
        count = compile_dictionary(tsv_gz, dest)
        print(f"{tsv_gz.name} -> {dest.name}: {count} entries ({dest.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
