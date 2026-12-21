"""Generate only synthetic fragments. Run from the project root with local ffmpeg and ffprobe."""
import itertools
import json
from pathlib import Path
import struct
import subprocess

folder = Path("build/checks")
folder.mkdir(exist_ok=True, parents=True)
src = folder / "reference19.mp4"
subprocess.run(["ffmpeg", "-v", "error", "-f", "lavfi", "-i", "testsrc2=size=320x180:rate=30",
                "-f", "lavfi", "-i", "sine=sample_rate=48000", "-t", "48", "-c:v", "libx264",
                "-g", "60", "-keyint_min", "60", "-sc_threshold", "0", "-bf", "2",
                "-video_track_timescale", "90000", "-c:a", "aac", "-movflags",
                "+frag_keyframe+empty_moov+separate_moof+default_base_moof", "-y", str(src)], check=True)
rows = json.loads(subprocess.check_output(["ffprobe", "-v", "error", "-protocol_whitelist", "file",
                  "-show_packets", "-of", "json", str(src)]))["packets"]
rows.sort(key=lambda row: int(row["pos"]))
source = src.read_bytes()


def nums(*values):
    return struct.pack(">" + "I" * len(values), *values)


def box(kind, data):
    return nums(8 + len(data)) + kind.encode("ascii") + data


start = int.from_bytes(source[:4], "big")
end = start + int.from_bytes(source[start:start+4], "big")
assert source[start+4:start+8] == b"moov"
out = bytearray(source[:end])
for sequence, (track, batch) in enumerate(itertools.groupby(rows, lambda row: row["stream_index"])):
    batch = list(batch)
    # Each boundary drifts by one 90 kHz tick, then drifts back.
    drift = min(sequence // 2, 24 - sequence // 2)
    decode = batch[0]["dts"] + (drift if track == 0 else 3200)
    tfhd = box("tfhd", nums(0x3a, track + 1, 1, 0, 0, 0))
    tfdt = box("tfdt", nums(0x01000000, 0, decode))
    samples = bytearray()
    payload = bytearray()
    for i, row in enumerate(batch):
        pos, size = int(row["pos"]), int(row["size"])
        payload += source[pos:pos+size]
        duration = batch[i+1]["dts"] - row["dts"] if i+1 < len(batch) else row.get("duration", 3000 if track == 0 else 1024)
        samples += nums(duration, size)
        if track == 0:
            samples += nums(0x02000000 if "K" in row["flags"] else 0x01010000, row["pts"] - row["dts"])

    def fragment(offset):
        run = box("trun", nums(0xf01 if track == 0 else 0x301, len(batch), offset) + samples)
        return box("moof", box("mfhd", nums(0, sequence+1)) + box("traf", tfhd + tfdt + run))

    out += fragment(len(fragment(0)) + 8) + box("mdat", payload)
(folder / "drift19.mp4").write_bytes(out)
