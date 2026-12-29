#!/usr/bin/env python3
"""
ZELVO Binary Delta Patch Generator (`ZLP1` format).

Produces a compact, byte-exact binary patch between an old APK and a new APK by matching
unchanged ZIP entries and 2 KB blocks from the old APK (native `.so` libraries, ML Kit models,
drawables, fonts, unchanged DEX/resources) and storing ONLY changed bytes gzip-compressed.

Usage:
  python3 scripts/make-delta-patch.py <old.apk> <new.apk> <out.zpatch>
"""
import gzip
import hashlib
import io
import os
import struct
import sys

MAGIC = b"ZLP1"
OP_EOF = 0
OP_COPY = 1
OP_LITERAL = 2

BLOCK_SIZE = 2048
MIN_MATCH = 256
ZIP_LOCAL_SIG = b"PK\x03\x04"


def sha256_bytes(data: bytes) -> bytes:
    return hashlib.sha256(data).digest()


def build_index(old_data: bytes) -> dict[bytes, list[int]]:
    """Index 2 KB aligned blocks AND every ZIP Local File Header start in old_data."""
    index: dict[bytes, list[int]] = {}
    n = len(old_data)

    def add_key(pos: int):
        if pos + 32 > n:
            return
        k = old_data[pos : pos + 32]
        bucket = index.get(k)
        if bucket is None:
            index[k] = [pos]
        elif len(bucket) < 6:
            bucket.append(pos)

    # 1. Fixed-stride 2 KB block anchors (catches huge unchanged .so and asset payloads)
    for pos in range(0, n - 32, BLOCK_SIZE):
        add_key(pos)

    # 2. Every ZIP entry header & payload start (catches unaligned shifted ZIP entries!)
    search_from = 0
    while True:
        pos = old_data.find(ZIP_LOCAL_SIG, search_from)
        if pos < 0:
            break
        add_key(pos)
        if pos + 30 <= n:
            name_len, extra_len = struct.unpack_from("<HH", old_data, pos + 26)
            data_start = pos + 30 + name_len + extra_len
            if data_start + 32 <= n:
                add_key(data_start)
        search_from = pos + 4

    return index


def match_forward(old_data: bytes, old_pos: int, new_data: bytes, new_pos: int) -> int:
    """Fast chunked byte-equality extension."""
    max_len = min(len(old_data) - old_pos, len(new_data) - new_pos)
    matched = 0
    step = 65536
    while matched + step <= max_len and old_data[old_pos + matched : old_pos + matched + step] == new_data[new_pos + matched : new_pos + matched + step]:
        matched += step
    while step >= 64:
        step //= 4
        while matched + step <= max_len and old_data[old_pos + matched : old_pos + matched + step] == new_data[new_pos + matched : new_pos + matched + step]:
            matched += step
    while matched < max_len and old_data[old_pos + matched] == new_data[new_pos + matched]:
        matched += 1
    return matched


def generate_ops(old_data: bytes, new_data: bytes) -> list[tuple[int, int, int]]:
    """
    Returns list of ops:
      (OP_COPY, old_offset, length)
      (OP_LITERAL, new_offset, length)
    """
    index = build_index(old_data)
    new_len = len(new_data)
    ops: list[tuple[int, int, int]] = []

    lit_start = 0
    pos = 0
    # Pre-scan ZIP local headers in new_data for instant anchor hits
    zip_offsets: set[int] = set()
    s = 0
    while True:
        p = new_data.find(ZIP_LOCAL_SIG, s)
        if p < 0:
            break
        zip_offsets.add(p)
        if p + 30 <= new_len:
            nlen, elen = struct.unpack_from("<HH", new_data, p + 26)
            zip_offsets.add(p + 30 + nlen + elen)
        s = p + 4

    sorted_zips = sorted(zip_offsets)
    zip_idx = 0

    while pos + 32 <= new_len:
        # Advance zip pointer
        while zip_idx < len(sorted_zips) and sorted_zips[zip_idx] < pos:
            zip_idx += 1

        key = new_data[pos : pos + 32]
        candidates = index.get(key)
        best_len = 0
        best_old = -1

        if candidates:
            for cand in candidates:
                mlen = match_forward(old_data, cand, new_data, pos)
                if mlen > best_len:
                    best_len = mlen
                    best_old = cand

        if best_len >= MIN_MATCH:
            # Expand backward into pending literal region to get exact byte boundary
            back = 0
            max_back = min(pos - lit_start, best_old)
            while back < max_back and old_data[best_old - 1 - back] == new_data[pos - 1 - back]:
                back += 1
            match_new_start = pos - back
            match_old_start = best_old - back
            match_total = best_len + back

            if match_new_start > lit_start:
                ops.append((OP_LITERAL, lit_start, match_new_start - lit_start))
            ops.append((OP_COPY, match_old_start, match_total))
            pos = match_new_start + match_total
            lit_start = pos
        else:
            # Step forward by 16 bytes, or jump to next ZIP anchor if closer
            next_pos = pos + 16
            if zip_idx < len(sorted_zips) and pos < sorted_zips[zip_idx] < next_pos:
                next_pos = sorted_zips[zip_idx]
            pos = next_pos

    if lit_start < new_len:
        ops.append((OP_LITERAL, lit_start, new_len - lit_start))

    # Merge adjacent COPY ops if contiguous, or adjacent LITERAL ops
    merged: list[tuple[int, int, int]] = []
    for op, off, length in ops:
        if merged and merged[-1][0] == op:
            prev_op, prev_off, prev_len = merged[-1]
            if op == OP_LITERAL and prev_off + prev_len == off:
                merged[-1] = (OP_LITERAL, prev_off, prev_len + length)
                continue
            if op == OP_COPY and prev_off + prev_len == off:
                merged[-1] = (OP_COPY, prev_off, prev_len + length)
                continue
        merged.append((op, off, length))
    return merged


def write_patch(old_data: bytes, new_data: bytes, out_path: str) -> tuple[int, int, int]:
    base_sha = sha256_bytes(old_data)
    target_sha = sha256_bytes(new_data)
    ops = generate_ops(old_data, new_data)

    raw_body = io.BytesIO()
    copy_bytes = 0
    lit_bytes = 0
    for op, off, length in ops:
        if op == OP_COPY:
            raw_body.write(struct.pack(">BQI", OP_COPY, off, length))
            copy_bytes += length
        else:
            raw_body.write(struct.pack(">BI", OP_LITERAL, length))
            raw_body.write(new_data[off : off + length])
            lit_bytes += length
    raw_body.write(struct.pack(">B", OP_EOF))

    gz_buf = io.BytesIO()
    with gzip.GzipFile(fileobj=gz_buf, mode="wb", compresslevel=9, mtime=0) as gz:
        gz.write(raw_body.getvalue())

    with open(out_path, "wb") as f:
        f.write(MAGIC)
        f.write(base_sha)
        f.write(target_sha)
        f.write(struct.pack(">Q", len(new_data)))
        f.write(gz_buf.getvalue())

    patch_size = os.path.getsize(out_path)
    return patch_size, copy_bytes, lit_bytes


def verify_patch(old_data: bytes, patch_path: str, expected_new_data: bytes) -> None:
    with open(patch_path, "rb") as f:
        magic = f.read(4)
        assert magic == MAGIC, f"Bad magic: {magic}"
        base_sha = f.read(32)
        target_sha = f.read(32)
        (target_size,) = struct.unpack(">Q", f.read(8))
        assert base_sha == sha256_bytes(old_data), "Base SHA mismatch"
        body = gzip.decompress(f.read())

    out = bytearray()
    idx = 0
    n = len(body)
    while idx < n:
        op = body[idx]
        idx += 1
        if op == OP_EOF:
            break
        elif op == OP_COPY:
            off, length = struct.unpack_from(">QI", body, idx)
            idx += 12
            out.extend(old_data[off : off + length])
        elif op == OP_LITERAL:
            (length,) = struct.unpack_from(">I", body, idx)
            idx += 4
            out.extend(body[idx : idx + length])
            idx += length
        else:
            raise ValueError(f"Unknown opcode {op}")

    assert len(out) == target_size == len(expected_new_data), f"Size mismatch: {len(out)} vs {target_size}"
    assert sha256_bytes(bytes(out)) == target_sha == sha256_bytes(expected_new_data), "Target SHA mismatch"


def main() -> int:
    if len(sys.argv) != 4:
        print("Usage: make-delta-patch.py <old.apk> <new.apk> <out.zpatch>", file=sys.stderr)
        return 2
    old_path, new_path, out_path = sys.argv[1], sys.argv[2], sys.argv[3]
    with open(old_path, "rb") as f:
        old_data = f.read()
    with open(new_path, "rb") as f:
        new_data = f.read()

    patch_size, copy_bytes, lit_bytes = write_patch(old_data, new_data, out_path)
    verify_patch(old_data, out_path, new_data)

    pct_saved = (1.0 - patch_size / max(1, len(new_data))) * 100.0
    print(
        f"ZLP1 patch OK: {os.path.basename(old_path)} ({len(old_data)/1048576:.2f} MB) -> "
        f"{os.path.basename(new_path)} ({len(new_data)/1048576:.2f} MB) | "
        f"reused={copy_bytes/1048576:.2f} MB, literal={lit_bytes/1048576:.2f} MB, "
        f"PATCH={patch_size/1048576:.2f} MB (saved {pct_saved:.1f}%)"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
