# 流影 1.1.3 · 第三方组件与源码

流影自有代码和测试采用 [GPL-3.0-or-later](../LICENSE)。第三方代码由各自的权利人按原许可提供。下表列出主要组件及获取方式。请保留相应的许可和版权说明。

[发布页](https://github.com/LiuYingLab/LiuYing/releases/tag/v1.1.3) 的 Source code 提供流影源码，附加包 LiuYing-1.1.3-third-party.zip 提供下列主要上游源码、原生构建脚本、补丁和许可文本。源码归档供开发者使用，不需要在手机上安装。

## 播放与文件访问

- VideoLAN LibVLC Android 3.6.5。Java 绑定和库中部分代码使用 [LGPL 2.1](licenses/LGPL-2.1-or-later.txt)，原生构建含 [GPL 组件](licenses/GPL-2.0-or-later.txt)。随附 libvlcjni-3.6.5.zip、vlc-java-sources.jar 和 vlc-core.zip。AAR 标记的 [JNI 提交](https://code.videolan.org/videolan/libvlcjni/-/commit/965e8648717076654f463ae64ee1d008d7ff282d) 为 965e864。其 buildsystem/get-vlc.sh 指向 [VLC 基线](https://github.com/videolan/vlc/tree/c9dde25a62c4612d71250c4eb845154e0ea9e13e)，应用 libvlc/patches 下的补丁，构建入口见 buildsystem/compile-libvlc.sh。归档为基线和补丁，实际二进制来自上游 AAR。未逐字节重建原生库。
- Taner Sener、JamaisMagic 和 FFmpeg 开发者。使用 [FFmpegKit Main Min 16 KB 6.1.4](https://github.com/JamaisMagic/ffmpeg-kit-16KB/releases/tag/ffmpeg-kit-android-min-2026-01-27T12-56-32) 的预构建 AAR，许可见 [LGPL 3](licenses/LGPL-3.0-or-later.txt)。随附 ffmpeg-kit-java-sources.jar 和 [ffmpeg-kit.zip 对应的代码](https://github.com/JamaisMagic/ffmpeg-kit-16KB/tree/c7ca204219d549f563799bacbbdfeb19e31530f2)。该版本的 scripts/source.sh 指向 [FFmpeg n6.1.4](https://github.com/arthenica/FFmpeg/tree/34277e12e80031c7f89494ba543684bc1dd0be8f)，随附 ffmpeg-n6.1.4.zip。原生构建见 .github/workflows/android-build-scripts-min-16kb.yml，主版本使用 NDK r27d 和 `./android.sh --disable-arm-v7a --enable-android-media-codec --enable-android-zlib`。LibVLC 内嵌的 FFmpeg 由 VideoLAN 另行构建。
- [jcifs-ng 2.1.10](https://github.com/AgNO3/jcifs-ng/tree/jcifs-ng-2.1.10)，[LGPL 2.1](licenses/jcifs.txt)。随附 jcifs-ng.zip。
- Smart Exception Java 和 Common 0.2.1，Taner Sener，[BSD 3-Clause](licenses/smart-exception.txt)。随附 smart-sources.jar 和 smart-common-sources.jar。
- [SLF4J](licenses/slf4j.txt) 与 [Bouncy Castle](licenses/BC.txt) 的版权及许可另附。AndroidX、Kotlin 标准库和 JetBrains 注解采用 [Apache 2.0](licenses/Apache-2.0.txt)。Android NDK 的 libc++ 参见 [LLVM 许可及例外](https://github.com/llvm/llvm-project/blob/main/libcxx/LICENSE.TXT)。

## 重新构建

参照[工程说明](../README.md)准备三项本地依赖。在本地副本中可替换 libs 文件，或修改 build.gradle 的依赖声明以使用自行构建的库。运行 gradle assembleDebug 即可构建自行签名的调试包。运行 gradle assembleRelease 后可使用 Android SDK apksigner 和自己的证书签署未签名产物。与官方包使用不同签名时不能覆盖安装，请用独立测试设备。上游构建所需工具链、补充依赖和下载规则见各自源码包。

## Gradle 发布变体解析出的 Maven 依赖

- androidx.annotation:annotation-jvm:1.7.1
- androidx.annotation:annotation:1.7.1
- androidx.arch.core:core-common:2.0.0
- androidx.arch.core:core-runtime:2.0.0
- androidx.asynclayoutinflater:asynclayoutinflater:1.0.0
- androidx.collection:collection:1.0.0
- androidx.coordinatorlayout:coordinatorlayout:1.0.0
- androidx.core:core:1.0.0
- androidx.cursoradapter:cursoradapter:1.0.0
- androidx.customview:customview:1.0.0
- androidx.documentfile:documentfile:1.0.0
- androidx.drawerlayout:drawerlayout:1.0.0
- androidx.fragment:fragment:1.0.0
- androidx.interpolator:interpolator:1.0.0
- androidx.legacy:legacy-support-core-ui:1.0.0
- androidx.legacy:legacy-support-core-utils:1.0.0
- androidx.legacy:legacy-support-v4:1.0.0
- androidx.lifecycle:lifecycle-common:2.0.0
- androidx.lifecycle:lifecycle-livedata-core:2.0.0
- androidx.lifecycle:lifecycle-livedata:2.0.0
- androidx.lifecycle:lifecycle-runtime:2.0.0
- androidx.lifecycle:lifecycle-viewmodel:2.0.0
- androidx.loader:loader:1.0.0
- androidx.localbroadcastmanager:localbroadcastmanager:1.0.0
- androidx.media:media:1.0.0
- androidx.print:print:1.0.0
- androidx.slidingpanelayout:slidingpanelayout:1.0.0
- androidx.swiperefreshlayout:swiperefreshlayout:1.0.0
- androidx.versionedparcelable:versionedparcelable:1.0.0
- androidx.viewpager:viewpager:1.0.0
- eu.agno3.jcifs:jcifs-ng:2.1.10
- org.bouncycastle:bcprov-jdk18on:1.76
- org.jetbrains:annotations:13.0
- org.jetbrains.kotlin:kotlin-stdlib-common:1.7.10
- org.jetbrains.kotlin:kotlin-stdlib:1.7.10
- org.slf4j:slf4j-api:1.7.36
- org.videolan.android:libvlc-all:3.6.5
