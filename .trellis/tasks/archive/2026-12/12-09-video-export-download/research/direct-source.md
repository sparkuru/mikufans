# 当前播放视频的直接来源调查

调查时间：2026-12-09。结论：**发现可供验证的宿主播放器身份、内容类型和媒体解析候选，但直接下载来源的事实门槛尚未通过。** 本次仅做静态检查与公开资料查阅，没有运行宿主、读取账号资料、取得签名媒体地址或操作设备；也没有证明下述候选在实际普通播放页被调用。

## 已有项目证据：当前视频与分 P

- [3.20.4 播放器适配](../../../../app/src/main/java/im/majo/mikufans/feats/hook/SkipVideoAdInternational3204.kt)在进度控件对应的播放上下文中，通过 director 取得 `Video$f`，再通过 `D()` 取得 `Video$b`，读取 `c(): long` 和 `d(): long`，作为 AID、CID 构造 BV／CID 身份。该适配及签名检查只针对目标版本；[hook 注册](../../../../app/src/main/java/im/majo/mikufans/feats/hook/SkipVideoAdHook.kt)依赖空降助手开关，不能要求用户打开该开关才能下载。
- [先前的 Android 11 验证](../../archive/2026-12/12-05-implement-bilibili-skip-assistant/verification.md)曾用临时测试构建观察公开视频 `BV1MW411H79p` 的 P1、P2 分别产生不同的 CID，并验证切 P 后播放操作。该证据仅覆盖当时的空降助手播放身份，不能证明下载时身份仍一致、能判断内容类别，或能获取任何视频流。
- [历史片段实现](../../../../app/src/main/java/im/majo/mikufans/feats/HistoricalSponsorSegments.kt)使用的是视频元数据接口；它不是视频流来源。它因历史片段缺少原始 CID 而拒绝多 P，不能据此推断下载功能也应拒绝多 P。

## 目标 APK 的静态观察

输入为 `archive/apks/bilibili-international-3.20.4/base.apk`，SHA-256 为 `2e4726395b401fb3df72715aed1f13cb60b8674582b320b6ac6e7c5d2fc28aba`。以下只表示该文件中存在所列声明和局部指令，不能替代目标设备上的执行观察。

| 主题 | 观察 | 尚不能证明 |
| --- | --- | --- |
| 身份与类别 | `classes27.dex` 的 `Video$f.C(): VideoBizType` 读取类型字段；构造函数把它初始化为 `UNKNOWN`，`m0(VideoBizType)` 可写入。枚举声明有 `UGC`、`PGC`、`PUGV`、`UNKNOWN`。`classes10.dex` 中 `e80/d` 构造时写入 `UGC`，`e80/c` 写入 `PUGV`；`classes27.dex` 中 `ms3/i` 构造时也写入 `UGC`。 | 未验证普通详情页、非普通内容和所有未知情况的实际赋值；也不能从正数 BV／CID 或 `VideoType.NORMAL` 单独推出普通投稿。应把 `UGC` 作为候选信号，先证明页面和身份绑定，再对非普通及未知情况拒绝。 |
| 播放身份的动态类型 | `Video$b.c()`、`d()` 分别返回其两个 `long` 字段；`Video$f.D()` 的基类实现返回 `null`。 | 字段的 AID／CID 语义来自现有适配及以往实机记录，不是由混淆字段名自行证明；基类 `D()` 也不能证明所有运行时子类均提供身份。 |
| 普通视频解析候选 | `classes27.dex` 的 `bw3/c.c(UGCResolverParams): MediaResource` 局部指令读取 `getAvid()`、`getCid()` 和视频编码类型；同一方法内读取 `PlayViewReply.getVideoInfo()`、`VideoInfo.getStreamListList()`、`getDashAudioList()`，并对 `MediaResource` 做构造和赋值。 | 静态同一方法中出现这些指令，不证明实际播放页走到这些分支、响应与当前分 P 一致、可以读取完整媒体，或模块可安全复用对象。也未核实请求边界和地址有效期。 |
| 媒体形式 | `classes4.dex` 声明的 `VideoInfo` 包含 `streamList_` 和 `dashAudio_`；`Stream` 有 DASH 和分段视频的访问器；`DashVideo`、`DashItem` 声明地址、备用地址、编码、码率等字段。`StreamInfo` 声明画质、需登录／会员、预览及 DRM 等字段；DASH 模型也声明 DRM 相关字段。 | 字段名不能证明某个样本实际返回哪种流、是否有音轨、可用画质或当前账号权益，更不能推断 DRM 内容可处理；应仅处理账号当前确实可访问且可合法读取的非加密来源，无法确认时失败。 |

这些模型及方法提供了下一步设备观察的定位点，而非已经实现的下载方式。尤其不能假定一个视频地址就包含声音，或把模型中列出的所有画质当作当前账号可用画质；不能借用空降助手或试用高画质功能来扩大权限。

### 另一条播放器请求与媒体模型候选

`bw3.c.resolveMediaResource` 在本次设备观察中没有命中，且宿主曾异常退出，具体记录见 [direct-runtime.md](direct-runtime.md)。后续对同一目标 APK 做有界只读 `dexdump`，发现另一组静态调用关系：

1. `classes19.dex` 中 `PlayFromInitialPlayViewCallService.c(...)` 调用 `com.bilibili.ship.theseus.united.page.playview.PlayViewRepository.c(...)`。后者调用自己的 `b(aid, cid)`，构建包含 AID 和 CID 的 `playershared.VideoVod`，再将它和 BVID 写入 `PlayViewUniteReq`，最后调用 `PlayeruniteMossKtxKt.suspendPlayViewUnite(...)`。对应指令位置分别包括 `3ea3a4`、`3ea3aa`、`3ea470`、`3ea48c`、`3ea4fc`；`classes4.dex` 的 `23186c` 显示后者调用 `PlayerMoss.playViewUnite(req, handler)`。
2. 独立的播放器侧，`classes18.dex` 中 `TheseusPlayableKt.o(...)` 同时接收播放器 `f0` 与 `PlayViewUniteReply`，读取回复的 `PlayArc.getAid()/getCid()` 和 `VodInfo.getQuality()`，并在另一条静态调用边把回复传给 `TheseusPlayableKt.r(...)`。后者将同一个回复参数传给 `gemini.base.resolver.c$a.c(...)`，把得到的 `MediaResource` 再交给 `TheseusPlayableKt.g(...)`；相应位置包括 `3f6d36`、`3f6d46`、`3f6d76`、`3f6c68`、`3f74fa` 和 `3f7516`。
3. `classes9.dex` 中该 resolver 的 `c(...)` 检查并取得回复的 `VodInfo`，经 `f(...)` 调用 `e(VodInfo, DrmType, ...)`；`e` 读取 `getStreamListList()` 和 `getDashAudioList()`，构造并填充 `DashResource`，同时存在分段视频处理分支。相应位置包括 `2bf868`、`2bf878`、`2bf88e`、`2bfb32`、`2bfb58` 和 `2c02cc`。`classes7.dex` 的声明显示请求 `VideoVod` 和回复 `PlayArc` 均有 `getAid()/getCid()`；回复 `VodInfo` 的流和音频项支持读取编码、尺寸、画质等结构信息。

这些是独立的静态调用边，并未证明 `PlayViewRepository` 的某次响应就是上述播放器当前接收的同一对象，也未证明设备上的普通详情页实际经过这些方法。它们与独立公开接口返回的数据各自构成证据，不能用后者的成功推断宿主走了此路径或使用了任何特定账号权益。静态检查及既有脱敏记录不能单独证明当前分 P 的实际媒体可完整读取；已有 P1 离线缓存也不能替代 P2 的直接来源。

上述增补所查 `classes7.dex`、`classes9.dex`、`classes18.dex`、`classes19.dex` 的 SHA-256 分别为 `1a72016f0dba4b1c12ba2bb708af8dff7ab068ee872ff0bc41f4658742d2ef23`、`34f26910b6497233488d5934af5f4f3e5c15067f019ea8e5dfe4f98536ef6f18`、`e3cd489f63ed18bb8354bdf685a25e7b13954dd997c402eb8b67b9cf7bef8877`、`5d37812015598cc21cf2ef002048a5066b240605015f6bb118b57d9b9aa1dc0e`。所选调用指令作为材料 `3b2e6f89baf732222301` 导入下述 REA 会话；素材和目标绑定是调查者声明，REA 不验证运行语义。仅查看声明与所选调用指令，没有读取运行时媒体地址、重新附加进程或操作设备。

## 可行路径与需要补齐的证据

**候选路径，未验证：** 在已验证的普通详情页，从当前播放器对象同步读取类别和 AID／CID，在身份仍匹配时关联该分 P 实际使用的 UGC 解析结果；只选取当前账号获准、未加密且实际存在的媒体表示，核对音视频组合与编码后再决定是否可用本机能力封装。任务一旦创建，来源及 BV／CID 应固定，页面切换不能把新分 P 的结果交给旧任务。具体如何关联、传递、读取和处理该解析结果仍待验证，不能把这里的候选当成已确认接口。

在授权 Android 11 测试板上，后续仍需以可公开访问的普通多 P 样本核实：

1. 空降助手关闭时，普通详情页可独立取得身份；分别切换两个分 P，证明类别、AID／BV、CID 与页面一致。再以可控非普通和未知类别验证不会误判。此调查未操作设备。
2. 当前播放是否确实经过上述 UGC 解析候选；该结果是否不依赖预先下载缓存，且与当前视频及分 P 一致。只记录类别、计数、编码、画质和必要的布尔结果，不记录凭据、私人数据或完整临时媒体地址。
3. 在当前账号正常权限内，确认实际可用画质、音视频组成、分段／DASH 形式及完整读取能力；限制、预览、加密和无法判定时明确失败，不使用权益提升或 DRM 绕过。签名地址可能失效，不能将它们持久化作为重试状态。
4. 用实际获得的授权、非加密样本验证容器封装、画音同步及目标 Android 版本支持。官方 [MediaMuxer 文档](https://developer.android.com/reference/android/media/MediaMuxer)对容器和编码有版本限制；例如 AV1 写入 MP4 从 API 34 起支持，而项目最低 API 为 26。模型声明或轨道元数据都不能代替完整画音解码验证。

在直接来源及已有缓存来源均完成计划中的前置核实之前，不应进入产品实现；任一路径无法满足既定范围时，应带证据返回规划。

## 公开资料与证据来源

- 公开的 [yt-dlp Bilibili 提取器](https://github.com/yt-dlp/yt-dlp/blob/master/yt_dlp/extractor/bilibili.py)在 2026-12-09 查看时分别处理 DASH 音频／视频和分段形式，并考虑可用画质差异；其 `master` 的具体提交未记录，且不是本项目的目标 APK 或运行时证据，仅作媒体形式与账号限制的背景参考，未引入代码或依赖。
- 本地只读检查使用 Python 3 `zipfile` 与 Android SDK Build Tools 37.0.0 `dexdump`，限制 DEX 成员大小、进程内存、CPU 时间及执行时长；对提取字节和原 APK 成员分别计算哈希，仅保留所选声明及指令。关键成员 SHA-256：`classes4.dex` 为 `2c57967af9621379ff9c4b588d69becbb56faad2ed274249cfc706ffa0b48748`；`classes10.dex` 为 `639dc291dbb6b51613693c83a9dda01ea9a176fda1f404bc819e2e4980bcdd82`；`classes27.dex` 为 `b67c7e4d5b79bb5f4f22033c34aae4847bc83ee52f479f00d8a718ff842e0c57`。
- REA 会话 `9ae2defa-70db-47e9-9884-2a0d2e2403e5` 的静态材料记录为 `dec7840bb5873449430d`，公开资料记录为 `5d3b2efd4bde0d623191`；临时会话位于 `/tmp/mikufans-direct-rea.GrQNDWCi`，不保证跨环境留存。材料由现有 `dexdump` 独立完成并导入 REA，并非经过已验证的 REA DEX 语义引擎；REA 对目标绑定和观察结论不作独立认证。Docker 元数据探测受到当前沙箱权限限制，不能据此判断 daemon、镜像或其他引擎是否可用。该调查没有安装依赖或更改客户端配置。
- REA 导出结构检查无记录错误、没有待处理客户端动作，状态为 `review_required`；它不确认语义充分性或任务完成，结论仍以上列实际局部指令及其限制为准。
