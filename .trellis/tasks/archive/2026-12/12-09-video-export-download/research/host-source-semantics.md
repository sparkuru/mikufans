# 统一播放回复到宿主媒体对象的静态语义

调查时间：2026-12-09。目标是归档的 Bilibili 国际版 3.20.4 `base.apk`，限定普通公开视频和现有账号权限。本记录只描述目标文件中的声明及局部调用关系；没有操作设备、请求媒体、读取账号信息或输出临时媒体地址。**静态模型可以区分若干类型和限制信号，但尚不能独立证明当前分 P、实际播放来源、完整性、账号权限或媒体未加密。**

## 回复如何变成播放器对象

1. `classes18.dex` 的 `TheseusPlayableKt.r` 在 `0x3f74fa` 把 `PlayViewUniteReply` 传入 `com.bilibili.app.gemini.base.resolver.c$a.c`，取得 `MediaResource`；在 `0x3f7516` 把它传给 `TheseusPlayableKt.g`。`r` 后续在 `0x3f75f0` 调 `i`；`i` 在 `0x3f58e6` 调 `h`；`h` 在 `0x3f590c–0x3f5936` 构造 `playercore.g`，并将 `MediaResource` 传给其构造函数。这建立了静态转换链，不能证明该路径已在目标页面命中或最终播放成功。
2. `g`（`0x3f5660`）的分支会从现有 flow 或 `playercore.g.e()` 取得另一个 `MediaResource`，并在 `0x3f56a8` 或 `0x3f56e6` 调 resolver 的 `h(remote, local, params)`。`classes9.dex` 的 `h`（`0x2c0314`）包含远端与本地对象的合并／回退分支。故原始回复中的列表不一定等于最终播放器实际选择的来源，也不能仅凭回复存在证明未使用本地缓存。
3. resolver 的 `c`（`classes9.dex`，`0x2bf848`）先读取 `PlayArc` 并计算 DRM 类型，再检查 `hasVodInfo()`；为真时经 `f` 调 `e(VodInfo, ...)`，为假时构造空 `MediaResource`。`f`（`0x2bfad4`）在相应默认参数分支读取 `VodInfo.getQuality()`。创建对象或取得非空返回值不等于存在可用轨道。

## 视频、音频和身份

| 观察 | 证据和边界 |
| --- | --- |
| 视频形式 | `playershared.Stream` 有 `getContentCase()`、`hasDashVideo()` 和 `hasSegmentVideo()`。`e` 读取流列表（`classes9.dex:0x2bfb32`），分别处理 `DASH_VIDEO` 与 `SEGMENT_VIDEO`（`0x2bffc4`、`0x2bfff8`、`0x2c010a`）。分段中的音频组成尚须实际解析，不能假设一段就是完整音画。 |
| 普通 DASH 音轨 | `VodInfo.getDashAudioList()` 在 `0x2bfb58` 被读取并转换为 `DashMediaIndex`。`DashVideo.getAudioId()` 在 `0x2c0188` 写入视频索引，是音视频关联的候选字段；还需实测 ID 与选中音轨的对应关系。 |
| 其他音轨 | resolver 还检查并处理 Dolby 音频列表（`0x2bfc0e–0x2bfc88`）和 lossless 项（`0x2bfce2–0x2bfd28`），把它们加入音频候选。单独统计 `getDashAudioList()` 的个数不能证明无音轨，也不等于最终可用音轨数。 |
| 宿主对象中的两类列表 | resolver 把音频和视频列表分别传给 `DashResource.g`、`h`（`0x2c02c0–0x2c02cc`）。`classes15.dex` 的 `g/c` 写／读字段 `b`，`h/d` 写／读字段 `a`（`0x27af90`、`0x27afa8`、`0x27b19c`、`0x27b1b4`）；其 JSON 序列化也区分 `audio` 与 `video`（`0x27b08c`）。这仍是静态对象结构，不等于文件完整可读。 |
| 身份与类别 | `PlayArc.getAid()`、`getCid()` 分别读取回复中的两个 long 字段（`classes7.dex:0x1521c8`、`0x1521e0`）；`getVideoType()` 返回 `playershared.BizType`（`0x151d4c`）。`BizType.forNumber`（`0x132ae0`）定义 0 为 UNKNOWN、1 为 UGC、2 为 PGC、3 为 PUGV，其他值为未识别。UGC 是候选类别信号，仍须证明它与用户点击时实际播放器身份和普通投稿范围一致。 |

`StreamInfo` 每个表示包含画质、格式、错误、限制、登录／会员、免费会员、完整性及 DRM 支持等字段；resolver 在 `0x2bfeb4–0x2bffb8` 将多个字段映射到 `PlayIndex`。resolver 还会依据流类型、画质和设备能力筛选表示，例如 `b(Stream)` 位于 `0x2bf198`。因此回复中的表示数量、当前请求画质、设备最终选择的编码和实际可用内容不能视为同一事实。

## 预览、权益和加密：不能把默认值当许可

- `PlayViewUniteReply` 的 `getPlayArc()` 和 `getVodInfo()` 在相应消息缺失时返回 protobuf 默认实例；`hasPlayArc()`、`hasVodInfo()` 才检查子消息是否存在（`classes4.dex:0x22e9d8`、`0x22eab0`、`0x22e644`、`0x22e724`）。即使子消息存在，`PlayArc.getIsPreview()` 也只是读取布尔字段，默认实例及未设置标量可返回 false（`classes7.dex:0x151ccc`、`0x15226c`），并无这里所见的 `hasIsPreview()`。false 不能单独证明完整内容。回复还可包含 `QnTrialInfo` 或 `FragmentVideo`，实际含义和与当前媒体的关联须验证。
- 每个 `StreamInfo` 声明 `getErrCode()`、`getIntact()`、`getNeedLogin()`、`getNeedVip()`、`getVipFree()`、`getLimit()`／`hasLimit()`、`getSupportDrm()`。这些是不同的限制和能力信号，不能把某一项 false、列表非空或 `NoErr` 单独当作当前账号对整个媒体的授权证明；相应的选择和服务器响应仍需在账号正常权限下确认。
- `PlayArc.getDrmTechType()` 返回的枚举中，数值 0 是 `UNKNOWN_DRM`，1、2、3 分别为 FairPlay、WideVine、Bili DRM；其他值为未识别（`classes7.dex:0x141dac`、`0x151d98`）。`DashItem` 和 `DashVideo` 还声明各自的 DRM 相关字段。`getSupportDrm()` 的名称和映射表示支持信号，不能等同于当前轨道已加密或未加密。
- 特别注意 resolver 的 `k(PlayArc)`（`classes9.dex:0x2c15ac`）：空对象、非正值和其他未匹配值都映射到宿主 `PlayIndex.DrmType.No`。该结果把未知情况折叠到同一枚举值，**不能仅凭 `No` 断言媒体无加密**。本任务不处理权限提升或绕过加密，无法确认时应保持未知。

## 尚需真实运行时证据

1. 证明所选公开普通视频的 P1／P2 实际经过此回复处理点；在用户触发时将回复的 AID、CID、业务类别与当前播放器快照绑定，并测试切 P、延迟回复及未知／非普通类别。一次命中或某个分 P 的首次回复不能代表后续状态。
2. 分别确认用户实际选中表示的画质、编码、完整性、限制／试看片段、音视频关联和最终 `MediaResource` 的远端／本地来源；额外音轨和分段格式不能由基础 DASH 音频个数推断。
3. 在当前账号正常权限及非加密来源可以确认的条件下，验证完整媒体读取、有效时长及音视频解码。不要记录账号数据、完整签名地址或私人条目；未知权限、预览和加密状态不能报告为通过。宿主文件选择授权、后台生命周期以及输出行为仍是独立门槛。

## 可复核的输入与方法

目标 `archive/apks/bilibili-international-3.20.4/base.apk` SHA-256 为 `2e4726395b401fb3df72715aed1f13cb60b8674582b320b6ac6e7c5d2fc28aba`。本次涉及的 DEX 成员 SHA-256：`classes4.dex` `2c57967af9621379ff9c4b588d69becbb56faad2ed274249cfc706ffa0b48748`；`classes7.dex` `1a72016f0dba4b1c12ba2bb708af8dff7ab068ee872ff0bc41f4658742d2ef23`；`classes9.dex` `34f26910b6497233488d5934af5f4f3e5c15067f019ea8e5dfe4f98536ef6f18`；`classes15.dex` `adb144738957588ef7b86cad0dd08666799d942011683b6afa7e7b9517fda5e5`；`classes18.dex` `e3cd489f63ed18bb8354bdf685a25e7b13954dd997c402eb8b67b9cf7bef8877`。

使用 Android SDK Build Tools 37.0.0 的 `dexdump -d -n -l plain` 读取限定类和方法，偏移均指命名的未压缩 DEX 成员而非 APK 绝对地址；用本机 JADX 1.5.3 对 `classes9.dex` 的目标类做单类辅助反编译，并以所列 DEX 指令核对关键调用和分支。反编译文本是工具推断，非宿主源码或运行验证，临时输出已清理。既有 REA 材料及其 `review_required` 边界见 [direct-source.md](direct-source.md)；本次没有把 REA 导出状态当作语义认证。
