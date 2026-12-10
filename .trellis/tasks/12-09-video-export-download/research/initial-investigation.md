# 视频导出／下载：初步调查

调查日期：2026-12-09。此记录用于收敛产品范围；没有验证视频下载或导出端到端行为。

## 本地代码与宿主

- [项目待办](../../../../readme.md)提出“视频直接导出/下载”，但没有规定入口、数据来源或文件格式。[下载线程 Hook](../../../../app/src/main/java/im/majo/mikufans/feats/hook/DownloadThreadHook.kt)调整宿主的缓存并发设置，并非视频导出实现。
- [国际版播放器适配器](../../../../app/src/main/java/im/majo/mikufans/feats/hook/SkipVideoAdInternational3204.kt)能从已观察到的 3.20.4 普通播放器读取 aid／cid 并形成 BV／cid；[空降助手 Hook](../../../../app/src/main/java/im/majo/mikufans/feats/hook/SkipVideoAdHook.kt)只在对应设置开启时安装。已有身份识别是候选参考，不能假定它覆盖所有播放入口，或在该功能关闭时已运行。已归档的[实机验证](../../archive/2026-12/12-05-implement-bilibili-skip-assistant/verification.md)记录了普通播放器进度及分 P 切换的覆盖和限制。
- [设置页系统文件选择器](../../../../app/src/main/java/im/majo/mikufans/SettingsActivity.kt)和[配置备份控制器](../../../../app/src/main/java/im/majo/mikufans/SettingsBackupController.kt)可作用户选择保存位置和失败反馈的交互参考；现有配置备份处理小型 JSON，不能当作大视频处理、跨进程下载或进程终止后恢复的现成能力。
- [历史空降元数据请求](../../../../app/src/main/java/im/majo/mikufans/feats/HistoricalSponsorSegments.kt)只检查公开视频的 BV、页数和 CID，并未获取播放流；产品源码目前没有可直接复用的视频流解析、音视频下载或媒体封装流程。现有 [AccessKeyHook](../../../../app/src/main/java/im/majo/mikufans/feats/hook/AccessKeyHook.kt) 和 [AccessKeyRepository](../../../../app/src/main/java/im/majo/mikufans/AccessKeyRepository.kt)会读取和缓存密钥，但其跨进程可用性、有效期和对视频下载的适用性均未验证；不能假定必须复用，也不应记录密钥、带签名的完整地址或私人账号数据。
- [宿主 base.apk](../../../../archive/apks/bilibili-international-3.20.4/base.apk)经本地 `aapt dump badging` 确认为 `com.bilibili.app.in` 3.20.4 / 8230800、target SDK 34。`aapt dump xmltree` 显示 `VideoDownloadService` 标记为“视频缓存”，与 `VideoDownloadProvider` 均为 `exported=false` 且属于 `:download` 进程。APK 还包含 downloader 和 videodownloader 的 Kotlin 模块元数据。这些只证明组件存在，不证明缓存格式、可访问性、可播放性或导出接口。
- 本次 REA 检测仅将 APK 识别为 ZIP，未完成 DEX 语义分析；当前 Java/Kotlin 适配器的实作只处理 `.class`／`javap`，并不具备已验证的 DEX 语义路径。Docker 元数据探测被沙箱拒绝，因此镜像和 provider 可用性未确认。宿主可调用的 JADX 版本为 1.5.3，但本任务没有使用它反编译，既往任务对完整 APK 曾遇到内存限制。缓存文件位置、结构、加密状态、播放数据来源、实际权限及运行路径仍待验证。
- 对 APK 的 29 个 DEX 进行有界只读字符串筛选后，`classes22.dex` 含视频缓存服务描述符，SHA-256 `af8c147e72e898ec8cd2f1eed00894a5beea37f02a7b086ca8a4068e0ec4a39b`；`classes28.dex` 同时含该服务和缓存 Provider 描述符，SHA-256 `2ad821b3e4590b5beac28771485623ca787076e4113ba40579d7d78be02975d6`。首次 SDK Build Tools 37.0.0 `dexdump` 对内存文件描述符调用报 `ReadFileToString failed`；随后在受限私有临时目录中校验成员哈希并运行 `dexdump -n -l plain`，确认 `classes22.dex` 定义 `VideoDownloadService`，`classes28.dex` 定义 `VideoDownloadProvider`。这是类和成员声明的静态证据，不证明缓存格式、实际调用或导出能力；临时文件已清理。
- 对 `classes28.dex` 的 Provider 类进行有界 `dexdump -d` 指令检查：其注册 `count`、`videoCount` 和 `audioCount` 路径，已检查的 `query` 分支按 `total`、`downloading`、`downloaded` 列返回计数，而不是逐视频缓存列表或文件路径。此结论仅适用于所查类和分支；其他类与运行时未验证。限定证据的 REA 外部材料 ID 为 `fd9f3f0c108f3a1c4c42`，本次导出审核仍为 `review_required`／语义充分性未验证。
- 2026-12-09 经 ADB 只读确认 Android 11 `rk3568_firefly_aioj` 测试板在线，安装宿主 3.20.4 / 8230800；该设备只读检查未下载视频、读取缓存内容或改变应用数据。
- 同日固定路径检查发现测试板上宿主外部数据目录及其 `files` 目录存在，而根目录下的 `download` 与 `files` 下的 `download`、`video`、`offline` 候选目录均不存在；这不是无缓存或不支持导出的证明。设备当时处于休眠，前台为其他应用，没有唤醒或切换界面。Android 15 `xagapro` 设备亦在线，已安装宿主 3.20.4 / 8230800；设备和签名可用性在实施时仍须重新确认。
- 既往 Android 11 实测覆盖普通视频 P1／P2 切换及不同 CID；Story／内嵌播放器未实测。现有代码对部分剧集字段和播放类型有引用，但没有证据证明国际版 3.20.4 已有可靠的剧集识别或导出路径，不能仅凭 BV／CID 判定内容类别。

## 外部参考

- [BBZQ 当前上游 README](https://github.com/HSSkyBoy/BBZQ)的下载功能列有自定义下载线程和并发缓存数，且当前上游的宿主适配范围不同；不能由此推定支持本项目的国际版视频导出。
- [BiliRoamingX README](https://github.com/BiliRoamingX/BiliRoamingX)将调用外部下载器列为一项功能，可作为产品路线参考；其所列宿主版本与本项目不同，尚未验证本项目兼容，也未决定是否依赖外部应用。该仓库使用 GPL-3.0，任何代码复用都需先核对授权与项目第三方声明。
- [BiliDownOut](https://github.com/10miaomiao/bili-down-out)是独立的 Android 缓存导出工具，README 声称 Android 13 及以后需要通过 Shizuku 访问其他应用的数据目录；它是否支持本项目的国际版 3.20.4 未验证。该说明针对它自身的独立应用，不证明运行在宿主进程内的 mikufans 一定有相同权限要求。其许可证为 GPL-3.0，代码复用须先核对。
- Android 官方的[存储访问框架](https://developer.android.com/training/data-storage/shared/documents-files)支持用户选择新文件的保存位置；Android 11 及以上的系统文件选择器不能直接选择 `Android/data` 内的单个文件，因此如果宿主缓存位于该目录，不能把普通文件选择器当作已验证的缓存访问方案。[MediaMuxer](https://developer.android.com/reference/android/media/MediaMuxer)提供媒体轨道封装能力，并按系统版本限制受支持的编码，例如 AV1 写入 MP4 从 API 34 起支持；项目最低为 API 26。以上平台能力不证明宿主提供的实际媒体一定可读取或合成。
- [BBDown 仓库](https://github.com/nilaoda/BBDown)当前标记为归档且不再维护，不能据此假定现成下载器在此宿主和设备上可用。

## 仍需决定和验证

用户已明确要求直接下载当前视频和导出已有缓存均受支持，并选择普通投稿视频作为首版范围，包括多分 P、按当前或所选分 P 处理；两项功能均由 mikufans 内置完成，不要求额外安装处理应用。需要分别验证两条路径的宿主获取方式、账号和清晰度边界、可播放结果、文件写入与失败处理，并确定两者是否适合拆分为可独立验收的子任务；番剧影视和 API server 当前不属于本任务。
