param([string]$Python='python')
$ErrorActionPreference='Stop'
New-Item -ItemType Directory -Force build/stream-assets|Out-Null
ffmpeg -nostdin -v error -y -f lavfi -i testsrc2=size=640x360:rate=30 -f lavfi -i anullsrc=channel_layout=stereo:sample_rate=44100 -t 42 -c:v libx264 -preset veryfast -g 300 -keyint_min 300 -sc_threshold 0 -b:v 900k -c:a aac -movflags +faststart build/stream-assets/start.mp4
if($LASTEXITCODE){throw 'Fixture failed'}
ffmpeg -nostdin -v error -y -i build/stream-assets/start.mp4 -c copy build/stream-assets/tail.mp4
if($LASTEXITCODE){throw 'Fixture failed'}
& $Python checks/fragment_fixture.py
if($LASTEXITCODE){throw 'fragment fixture failed'}
Copy-Item -LiteralPath build/checks/drift19.mp4 -Destination build/stream-assets/drift.mp4 -Force
"1`n00:00:00,050 --> 00:00:39,500`nStream test`n" |Set-Content -LiteralPath build/checks/test20.srt
ffmpeg -nostdin -y -v error -i build/stream-assets/start.mp4 -i build/checks/test20.srt -map 0:v:0 -map 0:a:0 -map 0:a:0 -map 1:0 -c copy -c:s mov_text -metadata:s:a:0 language=eng -metadata:s:a:1 language=zho -metadata:s:s:0 language=zho -movflags +faststart build/stream-assets/tracks.mp4
if($LASTEXITCODE){throw 'track fixture failed'}
ffmpeg -nostdin -y -v error -stream_loop 4 -i build/stream-assets/start.mp4 -t 204 -c copy -movflags +faststart build/stream-assets/continuous.mp4
if($LASTEXITCODE){throw 'soak fixture failed'}
