$ErrorActionPreference="Stop"
$bin=Join-Path $env:JAVA_HOME bin
New-Item -ItemType Directory -Force build/checks | Out-Null
ffmpeg -loglevel error -y -f lavfi -i testsrc2=size=320x180:rate=25 -t 8 -c:v mpeg4 build/checks/tail.mp4
ffmpeg -loglevel error -y -i build/checks/tail.mp4 -c copy -movflags +faststart build/checks/front.mp4
ffmpeg -loglevel error -y -f lavfi -i testsrc2=size=320x180:rate=25 -f lavfi -i sine=frequency=440:sample_rate=48000 -t 10 -c:v libx264 -preset ultrafast -g 50 -c:a aac -f mpegts build/checks/piece.ts
if($LASTEXITCODE){throw "test TS failed"}
$b=[IO.File]::ReadAllBytes("$pwd/build/checks/piece.ts")
$w=[IO.File]::Create("$pwd/build/checks/web.mp4")
try{1..3|ForEach-Object {$w.Write($b,0,$b.Length)}}finally{$w.Dispose()}
ffmpeg -nostdin -y -v error -protocol_whitelist file -fflags +genpts -dts_delta_threshold 1 -f mpegts -i build/checks/web.mp4 -map 0:v:0 -map "0:a:0?" -c copy -movflags +faststart -f mp4 build/checks/clean.mp4
if($LASTEXITCODE){throw "TS remux failed"}
$frames=ffprobe -v error -select_streams v:0 -show_entries stream=nb_frames -of csv=p=0 build/checks/clean.mp4
if($frames -ne 750){throw "wrong frame count"}
ffmpeg -v error -xerror -ss 26 -i build/checks/clean.mp4 -frames:v 5 -f null -
if($LASTEXITCODE){throw "TS seek failed"}
& "$bin/javac" -d build/checks src/main/java/cn/liuying/player/Natural.java src/main/java/cn/liuying/player/Mp4.java src/main/java/cn/liuying/player/Folders.java src/main/java/cn/liuying/player/BlockReader.java src/main/java/cn/liuying/player/Inspect.java src/main/java/cn/liuying/player/Transport.java src/main/java/cn/liuying/player/Scrub.java src/main/java/cn/liuying/player/MountLogin.java src/main/java/cn/liuying/player/Playback.java src/main/java/cn/liuying/player/FlatIndex.java checks/Checks.java
if($LASTEXITCODE){throw "javac failed"}
& "$bin/java" -cp build/checks cn.liuying.player.Checks build/checks/front.mp4 build/checks/tail.mp4
if($LASTEXITCODE){throw "check failed"}
ffmpeg -nostdin -y -v error -protocol_whitelist file -fflags +genpts -f concat -safe 1 -i build/checks/parts.ffconcat -map 0:v:0 -map "0:a:0?" -c copy -movflags +faststart -f mp4 build/checks/out.mp4
if($LASTEXITCODE){throw "remux failed"}
ffmpeg -nostdin -y -v error -protocol_whitelist file -fflags +genpts -f concat -safe 1 -i build/checks/parts.ffconcat -map 0:v:0 -map "0:a:0?" -vf "scale=trunc(iw/2)*2:trunc(ih/2)*2" -pix_fmt yuv420p -c:v mpeg4 -q:v 4 -g 30 -threads 3 -c:a aac -b:a 160k -movflags +faststart -f mp4 build/checks/recode.mp4
if($LASTEXITCODE){throw "recode failed"}
foreach($file in "out","recode"){
    $duration=ffprobe -v error -show_entries format=duration -of csv=p=0 "build/checks/$file.mp4"
    if([double]$duration -ne 24){throw "duration check failed"}
    ffmpeg -v error -ss 20 -i "build/checks/$file.mp4" -frames:v 1 -f null -
    if($LASTEXITCODE){throw "seek failed"}
    Write-Output "$file duration $duration"
}




