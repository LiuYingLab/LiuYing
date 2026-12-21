param([string]$Python='python')
$ErrorActionPreference='Stop'
$bin=Join-Path $env:JAVA_HOME bin
$src='src/main/java/cn/liuying/player'
& $Python checks/fragment_fixture.py
if($LASTEXITCODE){throw 'fixture failed'}
& "$bin/javac" -encoding UTF-8 -d build/checks "$src/Mp4.java" "$src/FlatIndex.java" checks/FragmentChecks.java checks/MatrixCheck.java
if($LASTEXITCODE){throw 'compile failed'}
& "$bin/java" -cp build/checks cn.liuying.player.FragmentChecks
if($LASTEXITCODE){throw 'fragment test failed'}
$types=@('combined','split','signed','dash','single','interleaved')
foreach($type in $types){
    $flags='+empty_moov+frag_keyframe'
    $options=@()
    if($type -ne 'combined'){$flags+='+default_base_moof'}
    if($type -eq 'split'){$flags+='+separate_moof'}
    if($type -eq 'signed'){$flags+='+negative_cts_offsets'}
    if($type -eq 'dash'){$flags+='+dash'}
    if($type -eq 'single'){$options=@('-an')}
    if($type -eq 'interleaved'){$options=@('-frag_interleave','8')}
    ffmpeg -v error -y -nostdin -protocol_whitelist file -i build/checks/reference19.mp4 -t 10 -c copy -movflags $flags @options "build/checks/$type.mp4"
    if($LASTEXITCODE){throw "$type fixture failed"}
}
& "$bin/java" -cp build/checks cn.liuying.player.MatrixCheck
if($LASTEXITCODE){throw 'matrix failed'}
$files=@('flat19','partial20')+($types | ForEach-Object {"$_-mapped"})
foreach($file in $files){
    $path="build/checks/$file.mp4"
    $duration=[double](& ffprobe -v error -protocol_whitelist file -show_entries format=duration -of csv=p=0 $path)
    if($LASTEXITCODE -or $duration -lt 9){throw "duration $file"}
    ffmpeg -v error -xerror -protocol_whitelist file -i $path -f null -
    if($LASTEXITCODE){throw "decode $file"}
    foreach($part in 0,0.33,0.7,0.94){
        $at=[int][Math]::Floor($part*$duration)
        $frames=& ffmpeg -v error -xerror -protocol_whitelist file -ss $at -i $path -frames:v 3 -an -f framemd5 - |Where-Object { $_ -match '^0,' }
        if($LASTEXITCODE -or $frames.Count -ne 3){throw "$file seek at $at failed"}
    }
    Write-Output "$file playback and seeks OK"
}
