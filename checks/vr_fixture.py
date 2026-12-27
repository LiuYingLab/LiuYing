"""Add spherical V2 metadata only to a disposable copy of the generated VR pattern."""
import struct
import subprocess
from pathlib import Path

assets = Path('build/stream-assets')
target = assets / 'sphere.mp4'
subprocess.run(['ffmpeg', '-y', '-nostdin', '-loglevel', 'error', '-i', str(assets/'vr.mp4'),
                '-c', 'copy', str(target)], check=True)
video = bytearray(target.read_bytes())

def box(name, data):
    return struct.pack('>I4s', len(data)+8, name)+data

# The fixture has one AVC video track followed by one silent audio track.
pos = video.index(b'moov')-4
assert pos > video.index(b'mdat')
header = box(b'svhd', bytes(4)+b'FlowTest\0')
projection = box(b'proj', box(b'prhd', bytes(16))+box(b'equi',bytes(20)))
metadata = box(b'sv3d',header+projection)
for kind in (b'moov',b'trak',b'mdia',b'minf',b'stbl',b'stsd',b'avc1'):
    pos = video.index(kind,pos)-4
    size = struct.unpack_from('>I', video,pos)[0]
    struct.pack_into('>I',video,pos,size+len(metadata))
    end = pos+size
    pos += 8
video[end:end] = metadata
target.write_bytes(video)
