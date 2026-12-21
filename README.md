<img src="docs/images/icon.png" width="86" alt="流影图标">

# 流影 · LiuYing

一款好用的 Android SMB 播放器。直接浏览路由器硬盘、NAS 和电脑共享文件夹，也能播放手机里的视频。无需注册，无广告。

把常看的共享目录设为启动目录，打开流影就能像翻手机文件夹一样选片。记不清片名时，输入几个拼音首字母。昨天看到一半的视频，今天从「继续看」直接接上。

## 第一次使用

1. [下载流影 1.0 正式版 APK](https://github.com/LiuYingLab/LiuYing/releases/download/v1.0/LiuYing-1.0.apk) · [版本说明与校验值](https://github.com/LiuYingLab/LiuYing/releases/tag/v1.0)。流影需要 Android 10 或更高版本的 ARM 设备。
2. 手机连上共享设备所在的局域网，打开「切换来源 → 添加 SMB 来源」。输入服务器 IP，或直接填入共享路径，例如 `nas/Movies`。按需填写账号和密码。
3. 打开常用的视频目录，保存为启动目录。以后可以直接回到这里。
4. 如果只想看手机上的视频，选择「本机视频」，按系统提示授权即可。

## 找片、续播和整理

- 只记得《流浪地球》的首字母？试试输入 `lldq`。搜索框右侧可以切换当前层、子目录或所有来源的已收录列表。
- 想知道哪个文件夹最近加了新片？按「最新修改」排序，文件夹会参考下级目录里最新视频的修改时间。首次统计需要读取目录。
- 在任何子目录点「继续看」，都能找回可访问且已收录的未看完视频。离线时可查已有 SMB 清单，播放仍需连接共享设备。
- 可选仅文件名、紧凑列表、预览列表和 2 至 4 列封面墙。删除、移动、改名会影响原文件，建议先用只读账号体验。

<p>
<img src="docs/images/wall.png" width="30%" alt="封面墙">
<img src="docs/images/search.png" width="30%" alt="搜索范围">
<img src="docs/images/settings.png" width="30%" alt="播放设置">
</p>

## 遇到不好拖动的视频

流影会尝试为部分分片 MP4 建立虚拟索引。默认建完再播，可在「设置 → 分片视频」尝试边播边建。没有预览帧时仍可按时间定位。遇到有声无画，可在播放页「⋯ → 解码方式」试用软件解码。

![合成测试片播放界面](docs/images/player.png)

文件损坏、时间轴断裂或编码不兼容时，无法保证正常播放。选择修复会完整读取原片，并在手机上生成缓存副本，请预留空间。

## 这个项目是怎么做的

流影是我和 OpenAI Codex 一起开发的个人项目。我负责提出需求、在自己的手机和家庭局域网里试用，并根据实际体验调整功能。Codex 协助编写代码、排查播放问题和做自动化测试。播放器运行时不调用 AI 服务。

## 反馈与支持

欢迎在 [Issues](https://github.com/LiuYingLab/LiuYing/issues) 提交问题。请先遮住服务器地址、账户、路径和私人文件名，不要提交密码或私人视频。

流影的功能免费使用。愿意支持维护的话，可以前往[爱发电](https://afdian.com/a/LiuYingLab)。赞助完全自愿，不影响下载、更新或功能。



## 从源码构建

使用 JDK 21、Gradle 8.10.2、Android SDK 35。配置 JAVA_HOME 和 ANDROID_HOME。仓库不附带第三方二进制文件。请从可信来源取得以下原始制品，放入根目录下的 libs 文件夹并校验 SHA-256。可从下表获取，哈希不匹配时请勿使用。

| 文件 | SHA-256 |
| --- | --- |
| [ffmpeg-kit-min-6.0-2.aar](https://maven.aliyun.com/repository/central/com/arthenica/ffmpeg-kit-min/6.0-2/ffmpeg-kit-min-6.0-2.aar) | 3A60EF6FECD48B5F1C91396AE942B0EDD138324503CE7962D7C8BADA3CBFBA13 |
| [smart-exception-java-0.2.1.jar](https://repo.maven.apache.org/maven2/com/arthenica/smart-exception-java/0.2.1/smart-exception-java-0.2.1.jar) | 5B96AAA5F191DEDBEF72FB0C38F1A2B01807920AFC0D92A75A2ACD6E0CC7703C |

运行 `gradle assembleDebug`，输出在 `build/outputs/apk/debug/`。Gradle 还会解析 LibVLC 和 jcifs-ng 等依赖。测试脚本位于 checks，Windows PowerShell 7 下可用 JDK、Python 3、FFmpeg 和 ffprobe 运行 `./checks/fragments.ps1` 验证合成分片视频。请在独立模拟器中运行 checks/phone 测试。

## 许可证

流影自有源码和测试以 [GNU GPL 第 3 版或任何后续版本](LICENSE) 发布（SPDX-License-Identifier: GPL-3.0-or-later）。可按许可使用、修改和分发，包括商业使用。软件按现状提供，不附带担保。

[第三方依赖、许可和源码说明](docs/THIRD_PARTY.md)。分发 APK 前应另行核实原生组件的实际编译选项、许可兼容性和对应源码提供义务。
