import struct
import sys

def zipalign(in_apk, out_apk, alignment=4):
    with open(in_apk, "rb") as f:
        data = f.read()

    eocd_sig = b"\x50\x4b\x05\x06"
    eocd_pos = data.rfind(eocd_sig)
    if eocd_pos < 0:
        raise RuntimeError("Invalid ZIP: EOCD not found")

    _, _, _, _, total_entries, cd_size, cd_offset, comment_len = struct.unpack_from(
        "<IHHHHIIH", data, eocd_pos
    )
    eocd_comment = data[eocd_pos + 22 : eocd_pos + 22 + comment_len]

    pos = cd_offset
    entries = []
    for _ in range(total_entries):
        sig = struct.unpack_from("<I", data, pos)[0]
        if sig != 0x02014B50:
            raise RuntimeError(f"Invalid Central Directory signature at {pos}")
        (
            _, ver_made, ver_need, flags, method, mod_time, mod_date,
            crc32, comp_size, uncomp_size, fn_len, extra_len, cmt_len,
            disk_start, int_attr, ext_attr, local_offset
        ) = struct.unpack_from("<IHHHHHHIIIHHHHHII", data, pos)
        fn = data[pos + 46 : pos + 46 + fn_len]
        cd_extra = data[pos + 46 + fn_len : pos + 46 + fn_len + extra_len]
        cd_cmt = data[pos + 46 + fn_len + extra_len : pos + 46 + fn_len + extra_len + cmt_len]
        pos += 46 + fn_len + extra_len + cmt_len

        lsig = struct.unpack_from("<I", data, local_offset)[0]
        if lsig != 0x04034B50:
            raise RuntimeError(f"Invalid Local File Header at {local_offset}")
        _, _, _, _, _, _, _, _, _, l_fn_len, l_extra_len = struct.unpack_from(
            "<IHHHHHIIIHH", data, local_offset
        )
        l_extra = data[local_offset + 30 + l_fn_len : local_offset + 30 + l_fn_len + l_extra_len]
        payload_start = local_offset + 30 + l_fn_len + l_extra_len
        payload = data[payload_start : payload_start + comp_size]

        entries.append({
            "ver_made": ver_made, "ver_need": ver_need,
            "flags": flags & ~0x0008,
            "method": method, "mod_time": mod_time, "mod_date": mod_date,
            "crc32": crc32, "comp_size": comp_size, "uncomp_size": uncomp_size,
            "fn": fn, "cd_extra": cd_extra, "cd_cmt": cd_cmt,
            "disk_start": disk_start, "int_attr": int_attr, "ext_attr": ext_attr,
            "l_extra": l_extra, "payload": payload,
        })

    out = bytearray()
    new_cd = bytearray()
    aligned_count = 0

    for e in entries:
        new_local_offset = len(out)
        l_extra = e["l_extra"]
        if e["method"] == 0 and alignment > 1:
            hdr_end = new_local_offset + 30 + len(e["fn"]) + len(l_extra)
            pad = (alignment - (hdr_end % alignment)) % alignment
            if pad:
                l_extra = l_extra + (b"\x00" * pad)
            aligned_count += 1

        local_hdr = struct.pack(
            "<IHHHHHIIIHH",
            0x04034B50, e["ver_need"], e["flags"], e["method"],
            e["mod_time"], e["mod_date"], e["crc32"],
            e["comp_size"], e["uncomp_size"], len(e["fn"]), len(l_extra)
        )
        out.extend(local_hdr)
        out.extend(e["fn"])
        out.extend(l_extra)
        out.extend(e["payload"])

        cd_hdr = struct.pack(
            "<IHHHHHHIIIHHHHHII",
            0x02014B50, e["ver_made"], e["ver_need"], e["flags"], e["method"],
            e["mod_time"], e["mod_date"], e["crc32"],
            e["comp_size"], e["uncomp_size"], len(e["fn"]),
            len(e["cd_extra"]), len(e["cd_cmt"]),
            e["disk_start"], e["int_attr"], e["ext_attr"], new_local_offset
        )
        new_cd.extend(cd_hdr)
        new_cd.extend(e["fn"])
        new_cd.extend(e["cd_extra"])
        new_cd.extend(e["cd_cmt"])

    new_cd_offset = len(out)
    out.extend(new_cd)
    new_eocd = struct.pack(
        "<IHHHHIIH",
        0x06054B50, 0, 0, len(entries), len(entries),
        len(new_cd), new_cd_offset, len(eocd_comment)
    )
    out.extend(new_eocd)
    out.extend(eocd_comment)

    with open(out_apk, "wb") as f:
        f.write(out)
    print(f"[zipalign_py] Aligned {aligned_count} STORED entries to {alignment}-byte boundary -> {out_apk} ({len(out)} bytes)")

if __name__ == "__main__":
    if len(sys.argv) < 3:
        sys.exit("Usage: zipalign_py.py <in.apk> <out.apk> [alignment]")
    zipalign(sys.argv[1], sys.argv[2], int(sys.argv[3]) if len(sys.argv) > 3 else 4)
