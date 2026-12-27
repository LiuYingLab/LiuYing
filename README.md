<img src="docs/images/icon.png" width="86" alt="流影图标">

# 流影 · LiuYing

一款好用的 Android SMB 播放器。直接浏览路由器硬盘、NAS 和电脑共享文件夹，也能播放手机里的视频。无需注册，无广告。

把常看的共享目录设为启动目录，打开流影就能像翻手机文件夹一样选片。记不清片名时，输入几个拼音首字母。昨天看到一半的视频，今天从「继续看」直接接上。

## 第一次使用

1. [下载流影 1.1.3 正式版 APK](https://github.com/LiuYingLab/LiuYing/releases/download/v1.1.3/LiuYing-1.1.3.apk) · [更新说明](CHANGELOG.md) · [发布页与校验值](https://github.com/LiuYingLab/LiuYing/releases/tag/v1.1.3)。支持 Android 10 或更高版本的 ARM 设备。已安装 GitHub 1.0 正式版的用户可直接覆盖升级。
2. 手机连上共享设备所在的局域网，打开「切换来源 → 添加 SMB 来源」。输入服务器 IP，或直接填入共享路径，例如 `nas/Movies`。按需填写账号和密码。
3. 打开常用的视频目录，保存为启动目录。以后可以直接回到这里。
4. 如果只想看手机上的视频，选择「本机视频」，按系统提示授权即可。

## 找片、续播和整理

- 只记得《流浪地球》的首字母？试试输入 `lldq`。搜索框右侧可以切换当前层、子目录或所有来源的已收录列表。
- 想知道哪个文件夹最近加了新片？按「最新修改」排序，文件夹会参考下级目录里最新视频的修改时间。首次统计需要读取目录。
- 在任何子目录点「继续看」，都能找回已收录的未看完视频。重新进入 SMB 目录时，流影会先连接设备，成功后再显示目录内容。
- 可选仅文件名、紧凑列表、预览列表和 2 至 4 列封面墙。删除、移动、改名会影响原文件，建议先用只读账号体验。

<p>
<img src="docs/images/wall.png" width="30%" alt="封面墙">
<img src="docs/images/search.png" width="30%" alt="搜索范围">
<img src="docs/images/settings.png" width="30%" alt="播放设置">
</p>

## 看全景和 3D 视频

用默认播放器打开本机或 SMB 视频，点顶部的「VR」。一张铺开的全景图可先试「360° 全景 + 单画面」，左右两幅半球画面可先试「180° 全景 + 左右」，两个圆形鱼眼可试「180° 鱼眼 + 左右」。普通立体电影选择「平面 3D」，再按片源选择左右或上下。

设置会立即生效，暂停时也能调。单指在全景画面上拖动转向，双指捏合缩放，点 × 或按返回键收起设置。每部影片单独记忆，选择「普通播放」可清除本片的 VR 记忆。眼镜分屏可交换左右眼、调整眼距，不含特定镜片的畸变校准。

<details>
<summary>查看 VR 设置和双眼预览（合成测试画面）</summary>

<img src="docs/images/vr-settings.png" width="26%" alt="竖屏实时 VR 设置">
<img src="docs/images/vr-split.png" width="70%" alt="横屏分屏与眼距调整">

</details>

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
| [ffmpeg-kit-main-min-16kb-6.1.4.aar](https://repo.maven.apache.org/maven2/io/github/jamaismagic/ffmpeg/ffmpeg-kit-main-min-16kb/6.1.4/ffmpeg-kit-main-min-16kb-6.1.4.aar) | 9F7BBF88628A8C0C5B30063E545C25D78183971EB088635CA11D1112950F3518 |
| [smart-exception-common-0.2.1.jar](https://repo.maven.apache.org/maven2/com/arthenica/smart-exception-common/0.2.1/smart-exception-common-0.2.1.jar) | 1CAD0FB4DFA01755A014331B5ED199281D2C3FAB5ACA5C9D7ABD0B41D0EC3F7B |
| [smart-exception-java-0.2.1.jar](https://repo.maven.apache.org/maven2/com/arthenica/smart-exception-java/0.2.1/smart-exception-java-0.2.1.jar) | 5B96AAA5F191DEDBEF72FB0C38F1A2B01807920AFC0D92A75A2ACD6E0CC7703C |

运行 `gradle assembleDebug`，输出在 `build/outputs/apk/debug/`。Gradle 还会解析 LibVLC 和 jcifs-ng 等依赖。测试脚本位于 checks，Windows PowerShell 7 下可用 JDK、Python 3、FFmpeg 和 ffprobe 运行 `./checks/fragments.ps1` 验证合成分片视频。请在独立模拟器中运行 checks/phone 测试。

运行 `./checks/search.ps1` 可测试搜索、耳机路由和 VR 投影参数。运行 `python checks/elf_alignment.py <APK路径>` 和 Android Build Tools 的 `zipalign -c -P 16 4 <APK路径>` 可检查原生库与 APK 对齐。

## 许可证

流影自有源码和测试以 [GNU GPL 第 3 版或任何后续版本](LICENSE) 发布（SPDX-License-Identifier: GPL-3.0-or-later）。可按许可使用、修改和分发，包括商业使用。软件按现状提供，不附带担保。

[第三方依赖、许可和源码说明](docs/THIRD_PARTY.md)。分发 APK 前应另行核实原生组件的实际编译选项、许可兼容性和对应源码提供义务。
