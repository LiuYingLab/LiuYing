$ErrorActionPreference="Stop"
$bin=Join-Path $env:JAVA_HOME bin
$android=Join-Path $env:ANDROID_HOME 'platforms/android-35/android.jar'
$cache=if($env:GRADLE_USER_HOME){$env:GRADLE_USER_HOME}else{Join-Path $HOME '.gradle'}
$jcifs=Get-ChildItem "$cache/caches/modules-2/files-2.1/eu.agno3.jcifs/jcifs-ng/2.1.10/*/jcifs-ng-2.1.10.jar" | Select-Object -First 1 -ExpandProperty FullName
if(-not $jcifs){throw "Build the app first to cache jcifs-ng"}
$cp="$android;$jcifs"
New-Item -ItemType Directory -Force build/checks/search | Out-Null
$src='src/main/java/cn/liuying/player'
& "$bin/javac" -encoding UTF-8 -cp $cp -d build/checks/search "$src/MediaOutput.java" checks/OutputChecks.java "$src/Library.java" "$src/SmbAccess.java" "$src/Search.java" "$src/Folders.java" "$src/Natural.java" "$src/Playback.java" "$src/Shelf.java" checks/SearchChecks.java checks/ShelfChecks.java "$src/SubtitleTrack.java" checks/SubtitleChecks.java "$src/VrFormat.java" checks/VrChecks.java
if($LASTEXITCODE){throw "Search test compile failed"}
& "$bin/java" -cp "build/checks/search;$cp" cn.liuying.player.OutputChecks
if($LASTEXITCODE){throw "Audio route checks failed"}
& "$bin/java" -cp "build/checks/search;$cp" cn.liuying.player.VrChecks
if($LASTEXITCODE){throw "VR checks failed"}
& "$bin/java" -cp "build/checks/search;$cp" cn.liuying.player.SearchChecks
if($LASTEXITCODE){throw "Search tests failed"}
& "$bin/java" -cp "build/checks/search;$cp" cn.liuying.player.ShelfChecks
if($LASTEXITCODE){throw "Shelf tests failed"}
& "$bin/java" -cp "build/checks/search;$cp" cn.liuying.player.SubtitleChecks
if($LASTEXITCODE){throw "Subtitle tests failed"}
