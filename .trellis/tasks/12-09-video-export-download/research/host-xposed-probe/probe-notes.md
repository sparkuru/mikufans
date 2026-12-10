# 独立宿主只读探针

该目录是事实门槛 G0 的一次性调查工具，不是产品功能。本次日志修订只做离线准备；此前设备观察及清理见[探针计划](../host-xposed-probe-plan.md)。构建与本机桩测试均不能证明宿主中实际命中。

## 标识与构建

- 包名 `im.majo.mikufans.g0probe`，版本 1；声明的目标作用域只有 `com.bilibili.app.in`。入口在运行时再次限制宿主主进程及 3.20.4 / 8230800。最小 SDK 26，libxposed API 102。
- 初版 APK 暂存于 `/tmp/mikufans-g0probe-q0td0lx6/MikufansG0Probe-debug.apk`；SHA-256 `ade05f9c4581c84c624cde4279371cde83d19af66007cef484dfc189c93f3b5f`；debug 签名证书 SHA-256 `b619ce6b85a75e6626d550645c76722682b2748eb0d91b76e9463fc952645a6f`。`apksigner` v2 验签通过。临时目录若失效，按下列命令构建当前版本后必须重新核对包名、哈希和签名。
- `./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon -p /app/.trellis/tasks/12-09-video-export-download/research/host-xposed-probe assembleDebug` 成功。最终 manifest 未声明权限、导出组件或应用组件；`scope.list` 只有目标宿主。
- 独立 JVM 桩检查覆盖进程过滤、回复过滤、字段和计数、去重、诊断异常放行及宿主原始异常保留。独立路径检查覆盖正常路径和兄弟目录、父目录、下载根及子路径的符号链接逃逸。这些都不是 Android 运行时检查。

## 生命周期修订：离线准备

已有设备观察表明 Vector 报告了探针加载，但旧版没有出现探针自己的 attach 注册日志；原因尚未确定。修订版在 `onModuleLoaded` 里先以固定布尔字段 `process_match=true/false` 报告精确主进程匹配，再注册相同的 `Application.attach` hook。`onPackageLoaded` 保留幂等兜底；单个模块实例只尝试注册一次，注册异常后不重试，以免异常发生在成功安装之后时重复 hook。attach 原方法成功返回后才检查目标包，继而只对目标版本执行一次初始化；非目标 Application 不消耗该一次性机会。

进程、注册、初始化及失败状态分别尝试输出到 libxposed 框架日志和 Android Log，均为固定字段；框架日志失败不会阻碍 Android 日志或 hook。临时模块明确拒绝热重载；首次注入和卸载后清除已加载代码仍依赖按既有授权安排相关进程生命周期。本机 JVM 桩覆盖无包回调的早期注册、双日志及单通道失败、并发包回调不重复注册、包及版本拒绝、重复 attach、拒绝热重载、原异常和返回值不变，以及样本过滤；这不是 Vector 或真实宿主结果。

该次修订版 APK SHA-256 为 `3da3aaf3aacae8c4d77cf87c514dd8b63edc22f5f0d3397cacac0172d72285d6`；证书 SHA-256 为 `b619ce6b85a75e6626d550645c76722682b2748eb0d91b76e9463fc952645a6f`，`apksigner` v2 校验通过。后续设备详细日志确认两版都注册了目标 hook，但未捕获探针固定结果，尚不证明播放器回复命中或缓存读取；现场与清理细节见[探针计划](../host-xposed-probe-plan.md)。

## Vector 收集标签修订：离线准备

对应 Vector 源码的持久收集器只接受固定标签，自定义 `MikufansG0Probe` 标签不在其中，能解释 CLI 模块日志的部分缺失，尚不能证明 Android 日志不可见的全部原因。当前修订统一使用 Android 日志标签 `VectorContext`、固定消息前缀 `MikufansG0Probe `；生命周期状态还调用相同标签与前缀的框架日志，可能出现重复行。播放器回复和缓存状态仍仅走既有白名单数据与固定错误码，不记录异常文本、地址、账号或其他缓存。

当前离线构建 APK 暂存于 `/tmp/mikufans-g0probe-sb72twlm/MikufansG0Probe-debug.apk`，SHA-256 `e25eba654ffb6cde9bc82eb4869b92c2f4a5003556e745b1ea7f9fef6c7f74f1`；证书 SHA-256 `b619ce6b85a75e6626d550645c76722682b2748eb0d91b76e9463fc952645a6f`，v2 验签通过。初版 `/tmp/mikufans-g0probe-q0td0lx6/MikufansG0Probe-debug.apk` 未被覆盖，其 SHA-256 仍为 `ade05f9c4581c84c624cde4279371cde83d19af66007cef484dfc189c93f3b5f`。构建和本机测试中间文件已从任务目录清理；离线 JVM 桩检查了两种日志通道的标签和前缀、缓存公共状态入口、已有过滤和 fail-open。设备上的 Vector CLI 已能收集同标签的 shell 测试消息，但尚未验证宿主进程内的探针消息。

## 读取边界

只观察目标 APK `classes18.dex` 中唯一的 `TheseusPlayableKt.r`：private static，17 个参数，第 14 个参数是 `PlayViewUniteReply`，返回 `Object`；调用原方法一次，不接触原参数或返回值，原异常继续传播。仅 AID 18994029、CID 30988039 / 30988040 的回复可输出对应分 P、回复内的候选分类、DASH/分段表示数量、音频表示数量、质量/视频编码 ID 和协议预览/DRM 字段。protobuf 默认值不证明非预览、未加密或取得权益；同一视频可能存在多个表示，计数不等于实际选择的轨道数量。

缓存查询限类型 1、page 1 和公开 BV；必须唯一命中并验证内层 AID、BV、CID、page 和 `is_completed=true`。随后检查宿主外部应用目录的 `download` 根、唯一条目目录和文件均为允许的非符号链接子路径。只打开两条已知大小的 `.m4s`，以只读且 `O_NOFOLLOW` 的描述符各读取两次，对照公开测试样本 SHA-256；不打印路径、内容或摘要。SQLite 和文件读取仍可能改变访问时间或产生日志，路径检查也不证明并发替换场景无竞争，因此测试样本须先完成且宿主下载空闲，并在探针结束后独立复核源文件。

失败只产生固定状态码；hook 自身不读取 URL、账号、标题或其他缓存内容，也不启动、绑定或停止宿主下载服务。`cache_verified` 表示该样本当次两次读取的摘要相符，不代表一般缓存完整性或可导出；`reply_hook_installed` 仅表示注册，没有命中才不说明候选不可能成立。

## 媒体事实修订（第二版设备结果）

2026-12-10 在真实宿主主进程内确认 `reply` 与 `cache_verified` 均命中（记录见[探针计划](../host-xposed-probe-plan.md)）。为避免只证明“存在表示”却无法说明模块能否取得可用媒体引用，增加一条独立的有界事实行 `media part=<n> …`：对每条 DASH 视频与音频表示，只输出 `video_ids`／`audio_ids` 数字 ID、`*_base` 非空计数、`*_https` 计数、`*_host_ok`（地址主机为 `bilivideo.com` 或 `*.bilivideo.com`）、`*_host_other`、`*_backup` 备用地址计数与 `*_fields_unavailable`，不输出任何地址、域名、路径、查询串或标题。实现上先 `hasDashVideo` 再 `getDashVideo`，字段缺失按不可用计数，host 判定只回传枚举结果。`video_ids` 实测为空而质量 ID 在摘要行，说明视频表示对象没有该名字的 ID 访问器或超出取值上限，不能据此推断表示缺失。

离线 JVM 桩检查新增断言：正常回复产生摘要行与媒体事实行各一条、计数与桩一致、日志中不含 `http://`／`https://`／域名文本，重复回复不重复输出，异常仍只输出固定失败码。重建后的 APK SHA-256 为 `f951286cecd0d04bac502bafb4874122a7ae39ba39ed98aa1fd0d05f6f627512`，证书 SHA-256 仍为 `b619ce6b85a75e6626d550645c76722682b2748eb0d91b76e9463fc952645a6f`，`apksigner` v2 通过；设备内 `base.apk` 哈希一致。设备结果为两条分 P 均 `video_base=4 video_backup=8 audio_base=3 audio_backup=6`，未发现地址文本泄漏。

已知限制：scheme 与主机分类只反映该样本当次回复；视频地址未被判为 https、音频地址未命中 `bilivideo.com` 白名单，说明实现必须做地址规范化与多域名白名单，并需在实现阶段确认实际媒体域名集合，不能把本探针的分类结论当作最终兼容范围。探针在用户授权下完成注入与清理，其后已卸载、作用域撤销，原模块未受影响。

## 输出验证修订（第三版设备结果）

2026-12-10 用同一临时包验证输出路径：hook 宿主 `Activity.onResume`，只在 `UnitedBizDetailsActivity` 首次恢复且已通过缓存校验时以该 Activity 身份发起 `ACTION_CREATE_DOCUMENT`（`video/mp4`，建议名 `mikufans-g0-output.mp4`），再 hook `Activity.onActivityResult` 取结果；工作线程打开文档 `rw` 描述符，用 `MediaExtractor` + `MediaMuxer(FileDescriptor, MUXER_OUTPUT_MPEG_4)` 无转码写入，描述符被拒时回退私有临时文件后流式复制。日志只输出固定状态：`saf_picker_requested`、`saf_result_ok/cancelled/invalid`、`saf_unwritable`、`mux_fd_unsupported`、`mux_done video_samples=… audio_samples=… last_pts_ms=… bytes_bucket=…`、`output_direct_done`／`output_temp_done`、`mux_temp_copy_failed`、`temp_left=1`。

APK SHA-256 `0ccf7af265d97ff495338da52f0c3f743ae4993489e4554a43ffadf4a06453d0`，证书未变。设备结果：`saf_result_ok` → `mux_done video_samples=31729 audio_samples=45555 last_pts_ms=1057716 bytes_bucket=lt40m` → `output_direct_done`，未触发临时回退；产物 29,331,744 字节，主机 `ffprobe` 为 H.264 480×360 / AAC 44.1 kHz 双声道、时长 00:17:37.74，包 DTS 单调、PTS 正常重排，抽帧画面正常，音频平均 −30.7 dB／峰值 −6.0 dB。宿主机目录无临时残留。

限制：hook 框架 `Activity.onResume`／`onActivityResult` 会影响进程内所有 Activity，仅因探针一次性、异常安全而可接受，不可作为产品做法；后台、取消、重名与空间不足场景未测。取证后撤销作用域、禁用并卸载，原模块不受影响；测试输出文件与测试缓存已删除。

## 有界设备执行和恢复

设备操作由主会话单独执行。先确认正确设备/用户、宿主版本、目标进程与下载空闲、唯一测试缓存与原模块状态，复核临时包在有关用户均不存在，并校验 APK 哈希与签名。原模块的偏好读取或同步可能由宿主重启间接触发，不能保证框架数据库、系统日志或播放历史逐字节不变。

只安装该独立包，只为它设置目标宿主用户的作用域并核对结果；不更改原模块。首次注入需要相关宿主进程下一次启动，热重载不能代替首次注入；只在确定无未知作业且可恢复时安排该进程退出/启动，避免波及下载进程。随后只播放/切换公开 P1/P2，在 `VectorContext` 标签下以 `MikufansG0Probe ` 前缀过滤固定状态和白名单字段；若宿主崩溃、进程意外退出、路径/身份或状态不符，停止。

完成后只禁用临时模块、撤销其作用域并核对；安排加载了它的目标进程结束，卸载临时包，核对原模块的启用与作用域基线。独立复核 P1 两轨摘要后，按任务归属通过宿主界面清理本任务唯一缓存并恢复前台、锁屏与休眠状态；不清理未知条目或重置宿主/框架。原模块偏好同步、播放历史和日志等无法严格还原的影响须记录。
