# 路线 1 / 4 静态调研：匿名直下与已授权会话直下

- 作业名：`video-options-session`
- 职责：按 `.trellis/tasks/archive/2026-12/12-25-video-download-options/prd.md` 与 `design.md` 调研路线 1（直接下载）与路线 4（国际版 3.20.4 当前账号在宿主内经已授权会话直下），给出可复核证据、风险、最小后续验证与放弃条件，并按 PRD 维度给出本组两条路线对照表与推荐优先级。仅写本文件。
- 边界：本轮仅静态调研，未联网检索、未操作设备、未读取或导出真实凭据、未改产品、未切任务、未提交、未归档、未再派工。临时 DEX 解压与反编译输出仅位于独立目录 `/tmp/opencode/video-options-session/`。
- 证据分级：`[实测]`＝已有归档设备/本机实测记录（本轮未新增实测）；`[静态]`＝本地 APK、源码或脚本的静态证据；`[未知]`＝本轮找不到可证实证据，不作推断。

## 1. 宿主基线与授权请求能力（路线 4 的核心判定）

### 1.1 基线校验与宿主请求链

- `[静态]` 归档宿主包 `archive/apks/bilibili-international-3.20.4/` 的 `sha256sum -c SHA256SUMS` 六项全部通过；`base.apk` 为 `com.bilibili.app.in` / `versionCode=8230800` / `versionName=3.20.4` / `targetSdk=34`（`aapt dump badging`）。归档研究记录 `base.apk` SHA-256 为 `2e4726395b401fb3df72715aed1f13cb60b8674582b320b6ac6e7c5d2fc28aba`（`.trellis/tasks/archive/2026-12/12-09-video-export-download/research/direct-source.md:13`）。
- `[静态 + 实测]` 宿主视频播放走 app 内 MOSS/gRPC，而非 Web WBI playurl：`PlayFromInitialPlayViewCallService.c` → `PlayViewRepository.c/b(aid,cid)` → `PlayViewUniteReq` → `PlayeruniteMossKtxKt.suspendPlayViewUnite` → `PlayerMoss.playViewUnite`（`.trellis/tasks/archive/2026-12/12-09-video-export-download/research/direct-source.md:28`）；回复 `PlayViewUniteReply` 经 `TheseusPlayableKt.o/r` → `gemini.base.resolver.c$a.c` → `MediaResource`（同文件 `:29-30`，`research/host-source-semantics.md:7-9`）。真实 libxposed 探针在宿主主进程命中 `TheseusPlayableKt.r`，P1/P2 均输出 `category=BIZ_TYPE_UGC`、`dash=4`、`dash_audio_representations=3`、`quality=32`、`video_codec_id=7`、`drm_proto=0`、`preview_proto=false`（`research/direct-runtime.md:38-40`）。
- `[静态]` 对 `base.apk` 的 29 个 `classes*.dex` 做字符串扫描（`strings` / `grep -a`，输出目录 `/tmp/opencode/video-options-session/dex/`）：未发现 `/x/player/wbi/playurl`、`w_rid`、`x/player/playurl` 字面量；仅见 `/x/playurl/bubble_submit`、`/x/playurl/proj/activity`、`/x/tv/playurl`（`classes15.dex`）、`/x/playurl/download/num`（`classes28.dex`）、`http://app.bilibili.com/x/playurl/ott?`（`classes27.dex`）等其他业务路径。此为静态字面量扫描，不能当作宿主绝无 Web WBI 代码的穷尽证明，但足以说明**无证据表明宿主播放/下载复用设计指定的 Web WBI playurl 接口**。

### 1.2 宿主已有的授权/签名请求能力：可复用边界

- `[静态]` 宿主通用 app 请求拦截器 `com.bilibili.okretro.interceptor.a`（`classes17.dex`，JADX 1.5.3 单类反编译见 `/tmp/opencode/video-options-session/jadx/sources/com/bilibili/okretro/interceptor/a.java`）：
  - `intercept(okhttp3.a0)` `:152-162` 对 GET/POST 分别调用 `addCommonParamToUrl`/`addCommonParamToBody`；
  - `addCommonParam(Map)` `:69-85` 注入 `platform=android`、`mobi_app`、`appkey`、`build`、`channel`、`c_locale`、`s_locale` 等；
  - `addHeader(a0.a)` `:110-146` 注入 `Display-ID`、`Buvid`、`Device-ID`、`fp_local`、`fp_remote`、`session_id`、`GuestId` 等设备/会话头；
  - `signQuery(Map)` `:164-166` 调用 native `com.bilibili.nativelibrary.LibBili.h(map)` 做 app 签名。
  - 该拦截器**未见** Web `SESSDATA`/`Cookie` 注入或 WBI `w_rid` 签名；`com.bilibili.okretro.interceptor.c/e`（同目录 `c.java`、`e.java`）只是在其上叠头部/URL 公共参数，`b` 为透传实现。
- `[静态]` 本模块已有一个在宿主已授权请求链内工作的先例：`app/src/main/java/im/majo/mikufans/feats/hook/PaidEmoticonHook.kt:25-48,60-79,93-99` 锁定宿主版本 3.20.4 / 8230800，hook `com.bilibili.okretro.interceptor.a.intercept` 与 `addCommonParam`；`app/src/main/java/im/majo/mikufans/feats/hook/PaidEmoticonCompatibility.kt:9-40` 仅允许 `GET https://api.bilibili.com/x/emote/user/panel`，且仅当宿主参数 `HashMap` 中已有非空 `access_key`、`mobi_app`、`appkey` 时改写后两者为兼容 `appkey`（取 `LibBili.f("android")`，`PaidEmoticonHook.kt:64`），不改变 `access_key` 与其他参数，由宿主原签名流程继续（`android-conventions.md:364`）。
- `[静态]` 结论：宿主具备「app 身份 + 设备上下文 + `LibBili` 签名」的授权请求链，模块也具备在该链上**窄范围适配既有宿主请求**的能力；但**没有证据**表明它提供「对任意 Web WBI `x/player/wbi/playurl` 使用宿主登录态发起请求」的可安全复用入口。用 `LibBili.h` 为一条新的 Web 接口构造 app 签名请求，既不等价于 Web WBI 签名，也不能替代 `SESSDATA`；此点属于方法差异，不是账号权益或画质结论。

### 1.3 等价 Web 登录态：存在性与不可用边界

- `[静态]` 宿主账号层存在登录态模型与接口：`classes13.dex` 的 `dexdump -l plain` 输出（`/tmp/opencode/video-options-session/c13.txt`）中 `Lcom/bilibili/lib/accounts/i;` 位于 `:107735`，含 `d(): OAuthInfo`（#28）、`K/L/M(...): AuthInfo`（#10–12）、`l(): CookieInfo`（#35）；`Lcom/bilibili/lib/accounts/BiliAuthService;` 位于 `:98875`，含 `acquireAccessToken`、`refreshTokenV2`、`signOut` 等；`Lcom/bilibili/jsbridge/api/common/AuthJsbServiceApi;` 位于 `:726008`。`classes13.dex` 字符串池还含 `Landroid/webkit/CookieManager;`。
- `[实测·归档，仅存在性]` `.trellis/tasks/archive/2026-12/12-05-fix-follower-list-info/research/initial-investigation.md:31`：两台设备 `:web` 进程 WebView 存储中观察到未过期的目标站点登录 Cookie 条目，**仅检查存在性与属性、未记录值；不证明服务端会话有效**；直接提取 Cookie 独立发请求的诊断当时被自动审批拒绝、未执行。本轮同样不提供任何凭据提取步骤。
- `[实测·归档]` `.trellis/tasks/archive/2026-12/12-25-video-download-options/research/device.md:9-21,37-67`（并行设备作业 `video-options-device`）：Android 15 xagapro 上宿主包可用，首轮观察时宿主进程未运行、前台未打开，Android 账户管理器中无 Bilibili 账户类型（不能推断应用内有无会话）；第二轮启动宿主后最上层焦点窗口不是宿主（`TOP_WINDOW_NOT_HOST`、`UI_DUMP_TARGET_NOT_HOST`），登录/下载入口/画质均无法安全判断（`SESSION_NOT_DETERMINED`）。两轮均未发起任何 playurl 请求、未提交下载、未观察到画质值或媒体下载结果（`NO_DOWNLOAD_ATTEMPT`）。
- `[静态 + 实测]` 即使宿主播放器拿到了已授权回复，其签名地址带 `mid`/`buvid`/`platform=android_i` 等宿主会话上下文，第三方 HTTP 客户端（含同设备同出口、桌面 UA 与宿主 `BiliDroid/3.20.4` UA）请求时先 302 至 `yirujs.com` 再 403，而同一样本匿名 `playurl` 地址直接 200（`.trellis/tasks/archive/2026-12/12-09-video-export-download/research/entry-runtime.md:45-56`）。**授权回复 ≠ 可下载字节**。
- **路线 4 阻塞点 `[静态]`**：宿主内虽有登录态与 app 签名请求链，但静态证据未发现可安全复用的「等价 Web WBI 已授权下载能力」；`design.md:15` 明确不导出 Cookie、不向 CDN 或重定向目标转发账号凭据。将外部 Cookie 注入独立客户端超出本任务授权边界，因此在现有证据下不能把路线 4 作为可实施路线。

### 1.4 参考脚本的会话获取与失效行为（路线 4）

对照 `design.md:13` 指定的 `/home/wkyuu/cargo/repo/04-flyMe2theStar/03-genshin/code/python/06-bilibili-downloader.py`：

- `[静态]` 会话来源为**外部人工提供**：`PLAYER_API_URL = "https://api.bilibili.com/x/player/wbi/playurl"`、NAV 与 `ENV_SESSDATA_KEY="BILIBILI_SESSDATA"`、`ENV_COOKIE_KEY="BILIBILI_COOKIE"`（`:44-48`）；示例 `init 'SESSDATA=YOUR_SESSDATA; bili_jct=...'`（`:237-260`）；`BilibiliClient.__init__` 将 `parse_cookie_header(cookie)` 与 `sessdata` 写入 `requests.Session` 的 `.bilibili.com` Cookie（`:336-359`）；CLI/环境/配置文件解析见 `:1044-1055,1073-1117`，CLI 参数 `--sessdata`/`--config`（`:1298-1310`），默认保存文件 `.bilibili-downloader.env`（`:49,254`）。脚本不会从宿主自动取得会话。
- `[静态]` 请求形态与 Kotlin 不同：桌面浏览器 `User-Agent`/`Origin`/`Referer` 指向 `https://www.bilibili.com`（`:31-42`），请求经 `_sign_params`（`:761-779`）用 `NAV_API_URL` 的 `wbi_img` key 计算 `wts`/`w_rid`（`:781-811`），`fetch_streams` 只传 `bvid/cid/qn` 并读取 `data.durl`（`:522-538`），默认 `--quality 64`、可选 `[16,32,64,80]`（`:51,249-250,257,1320-1325`），**未传 `fnval`/DASH 参数**，与 `PublicPlayurlSource.kt:40-56` 的匿名 `x/player/playurl`（`qn=64`、`fnval=16`、`fourk=1`）是接口与媒体形式差异。`design.md:13` 已要求不得把接口差异、账号权益与登录态影响混为一谈。
- `[静态]` 分 P 能力：脚本 `fetch_video_details` 取 `data["cid"]`（`:461-498`），参数列表无 `--cid`（`:1268-1347`），因此按现状只下载主 CID，不支持指定分 P；若路线 4 后续实施还需额外分 P 选择与身份绑定设计。
- `[静态]` 登录失效与风控行为：`_request_json` 对 `code != 0` 且非 `allow_logged_out and code == -101` 直接抛错（`:393-418`）；`fetch_streams` 使用默认 `allow_logged_out=False`，故 `SESSDATA` 失效/未登录时会在 playurl 返回 `-101` 报错，**不会静默降级到匿名源**。`NAV_API_URL` 仅用于取 WBI key 时才 `allow_logged_out=True`（`:792`），因此「能取 WBI key」不代表登录态有效。`-352/-412/-509` 触发指数退避重试（`:361-378,401-459`），首次 200/412 时尝试 `_refresh_site_cookies()` 访问 `https://www.bilibili.com/`（`:380-391`）；重试耗尽抛 `BilibiliRiskControlError`，提示等待或重新 `init` 刷新完整浏览器 Cookie（`:441-447`）。这属于外部 Cookie 维护，不是宿主内自动续期。
- `[未知]` 国际版 3.20.4 应用内登录态是否与主站 `www.bilibili.com` 的 Web Cookie 等价、Cookie 是否有效、真实账号下 WBI playurl 返回的画质与 DURL/CDN 下载成功率，均无本轮证据，不承诺画质提升。

### 1.5 登录、画质与媒体可下载性：三层分离

| 层次 | 现有证据 | 不能推出的结论 |
| --- | --- | --- |
| 登录态是否存在 | `[实测·归档]` 两台设备 `:web` WebView 有未过期目标站点 Cookie 条目，仅存在性/属性（`12-05…/initial-investigation.md:31`）；`[实测·归档]` Android 15 账户管理器无 Bilibili 账户类型（`research/device.md:13`）；`[静态]` 宿主有 `CookieInfo`/`AuthInfo`/`OAuthInfo` | 不能推出 Cookie 值有效、服务端会话可用或与主站 Web 登录等价 |
| 接口返回画质 | `[实测·归档]` Android 11 探针宿主回复 `quality=32`（`direct-runtime.md:38`）；匿名公开源样本只给 360P/`id=16`，同响应 `id=32` 为 640×480（`entry-runtime.md:64-66`）；Android 15 直下 P2 产物 640×480（`12-16-video-export-api/verification.md:5`） | 这些是不同设备/分 P/时期的样本，不构成同条件比较；不能归因于登录态，也不能据此承诺路线 4 提升画质 |
| 媒体是否可下载 | `[实测·归档]` 路线 1 在 Android 11/15 均产出可解码 MP4（`entry-runtime.md:62,70`，`12-16…/verification.md:5`）；宿主签名地址对第三方客户端 302→403（`entry-runtime.md:45-56`）；受限样本 `BV1zw4m1k7pa` 最终 `ALL_SOURCES_UNAVAILABLE`（`runtime-2026-12-11.md:20`） | 已授权回复或更高画质不保证外部客户端可下载；`StreamInfo` 的 `needLogin`/`needVip`/`intact`/`supportDrm` 与 `PlayArc.isPreview`/`drmTechType` 的默认值不能当许可（`host-source-semantics.md:23-28`） |

## 2. 路线 1 / 4 对照表（按 PRD 全部维度）

比较条件声明：按 `design.md:3` 应以同一普通投稿、同一 CID、同一目标画质、未缓存状态作对照；下表历史实测来自不同设备/分 P，**不是同条件登录对照**，仅作路线 1 能力基线与路线 4 静态评估。

| PRD 维度 | 路线 1：直接下载（现产品实现） | 路线 4：3.20.4 当前账号已授权会话直下（参考 Python 脚本） |
| --- | --- | --- |
| 前置条件 | `[静态+实测]` 普通投稿可见当前 `aid/cid`（`runtime-2026-12-11.md:9-13`）；`ExportEngine.directResolver` 装配宿主回复捕获、匿名 `PublicPlayurlMediaSource`、只读缓存兜底（`ExportEngine.kt:53-75`）；无需登录、无需先缓存 | `[静态]` 外部人工提供有效 `SESSDATA` 或完整浏览器 Cookie（`06-bilibili-downloader.py:47-48,237-260,336-358,1085-1117`），桌面浏览器请求头与 Web WBI 签名（`:31-44,761-811`）；`[静态]` 宿主无已证实可复用的 Web WBI 已授权请求入口；`[未知]` 当前 3.20.4 应用内会话是否有效、是否与主站 Web Cookie 等价 |
| 手动步骤 | `[静态+实测]` 播放目标分 P → 工具栏「导出视频」→ 选「下载当前分 P」→ 确认框（不承诺档位）→ SAF 选保存位置 → 等待并读实际画质（`entry-runtime.md:60-72`）；无需手动缓存或输入凭据 | `[静态]` 先 `init` 或直接传 `--sessdata`/`BILIBILI_SESSDATA`/`--config`（`:237-260,1298-1310`），再在命令行执行 BV/URL 下载（`:241-251,1450-1518`）；无分 P 参数（`:1268-1347`），需另行扩展；无宿主内 UI 集成证据 |
| 实得画质 | `[实测]` 匿名回退样本 360P H.264 480×360 + AAC，37,283,115 B、00:17:37.74（`entry-runtime.md:62,70`）；Android 15 P2 CID 30988040 640×480、28,042,463 B、806.4674 s（`12-16-video-export-api/verification.md:5`）；`[静态]` 选择只取 H.264（`DashSelection.kt:38,76-78`），完成提示按实际 `qualityId` 映射（`DashSelection.kt:40-53,61-65`） | `[未知]` 未发起任何请求、未观察画质值（`research/device.md:20`）。`[静态]` 脚本请求 `qn=64` 默认 / 可选 80（`:51,1320-1325`），读取 `durl`（`:532`）；实际画质由服务端与账号权益决定，不承诺提升 |
| 额外空间 | `[静态+实测]` 私有缓存内视频轨 + 音频轨（`DirectMediaResolver.kt:113,231-259`）+ 封装临时文件（`ExportEngine.kt:38-40`）+ SAF 目标 MP4；样本产物约 28–37 MB（`entry-runtime.md:62`，`12-16…/verification.md:5`）。完成/取消清理私有临时目录（`DirectMediaResolver.kt:25-28`），取消时用户目标可能残留部分字节（`entry-runtime.md:97`）；低空间可致写盘失败与状态写盘失败（`runtime-2026-12-11.md:28-33`） | `[静态]` 输出目录 `.part` + `.part.json` + 完整 MP4（`:557-559,258-259`），另有本地凭据文件 `.bilibili-downloader.env`（`:49,254`）；`.part` 状态按 `bvid:cid:quality` 校验续传（`:559-564,1538`）。`[未知]` 实际字节数与 Android 端空间占用 |
| 失败恢复 | `[静态+实测]` 宿主回复地址优先 → 失败回退匿名 `x/player/playurl` → 再回退同 BV/CID 已完成缓存（`DirectMediaResolver.kt:119-188`；`ExportEngine.kt:68-73`）；取消/受限/身份不符不降级（`:128,169`，`entry-runtime.md:74-80`）；进程 killed 后旧记录关闭并允许重试（`ExportEngine.kt:12-13`）；宿主签名地址 302→403 已有实测（`entry-runtime.md:45-56`）。遗留：低空间错误被缓存兜底最终码覆盖为 `ALL_SOURCES_UNAVAILABLE`（`runtime-2026-12-11.md:30-33`） | `[静态]` 受限指数退避、412/429 遵守 `Retry-After`（`:361-378,401-459`）；首次风控尝试访问站点首页刷新 Cookie（`:380-391`）；`.part` 断点续传（`:557-564`）；风控耗尽要求重新提供完整 Cookie（`:441-447`）；`-101` 登录失效直接报错不降级（`:412-415`）。`[未知]` 宿主内自动续期或账号恢复能力 |
| 账号风险 | `[静态+实测]` 匿名源不携带账号凭据、不跟随重定向（`PublicPlayurlSource.kt:17-21,31-34`）；宿主回复地址只用现有地址、不导出 Cookie；正常播放可能改变宿主播放历史（`direct-runtime.md:29`）；受限/预览/DRM 保持拒绝，不绕过权限（`DirectMediaResolver.kt:8-18`） | `[静态+未知]` 需人工持久化 `SESSDATA`/完整浏览器 Cookie 文件（`:49,254,1044-1055`）并向主站 API 发送浏览器身份头，存在凭据暴露与风控（`-352/-412`）风险；`design.md:15` 禁止导出 Cookie 或向 CDN/重定向目标转发凭据；国际版与主站 Cookie 域兼容性 `[未知]` |
| 证据等级与结论 | `[实测]` Android 11 + Android 15 均端到端产出可解码 MP4，失败路径有实测；`[静态]` 当前代码口径一致。**推荐优先级 1（保留为基线）** | `[静态]` 仅参考脚本与宿主结构证据；`[未知]` 会话有效性、画质、媒体下载成功率全缺；宿主无可安全复用等价能力。**推荐优先级 2（当前阻塞，暂缓）** |

## 3. 风险、最小后续验证与放弃条件

### 3.1 路线 1 风险与最小后续验证

- 风险 `[静态+实测]`：宿主回复地址与第三方客户端绑定导致 302→403；切 P 后宿主可能不重调被 hook 的解析器而无回复；匿名公开源只提供有限 H.264 档位，不能代表账号权益；受限/预览/DRM 无回复时无法用宿主标记预检（`entry-runtime.md:74-80`）；低空间时错误码误导与目标文件提示不完整（`runtime-2026-12-11.md:28-33`）；取消与进程中断的残留处理依赖用户清理目标文件。
- 最小后续验证（须另行授权，本轮未执行）：在同一普通投稿、同一 CID、同一目标画质且**未缓存**条件下，于 Android 15 xagapro（必要时对照 Android 11）执行一次现有直接导出；记录首源命中/未命中、实际回退源、实际 `qualityId` 与文案、`ffprobe` 音视频编码/分辨率/时长、`ffmpeg -xerror` 完整解码退出码；同 CID 对照匿名基线；补一组取消与低空间的错误码/残留检查。无需接触账号凭据。

### 3.2 路线 4 风险、最小后续验证与放弃条件

- 风险 `[静态]`：外部 Cookie 持久化与外发；主站/国际版账号体系与 Cookie 域不等价的风险；`-101`/`-352`/`-412` 风控导致不稳定；宿主仅提供 app 签名与 MOSS 请求链，构造 Web WBI 请求既无等价能力又扩大凭据边界；即使返回高画质也可能受 `needLogin`/`needVip`/`intact`/DRM/预览限制而不可下载。
- 最小后续验证（须另行明确授权；与 `research/device.md:30-34` 对齐，只回传布尔状态、画质与非敏感错误分类）：
  1. 只读启动宿主并仅确认是否存在应用内已登录指示与宿主下载入口，不读取/显示身份或凭据、不触发缓存/下载/配置变更。
  2. 在同一普通公开投稿、同一 CID、同一目标画质、未缓存条件下，使用**宿主自身已有授权下载能力**或仅在宿主进程内 hook `PlayViewUnite` 回复，记录 `quality`、`needLogin`、`needVip`、`intact`、`drmProto`、`isPreview` 与布尔下载成功率；不导出 Cookie、不记录完整签名地址、不向 CDN 或重定向目标转发凭据。
  3. 与匿名公开接口基线同条件对照，只有实测画质或成功率确有差异才可讨论登录态价值；无差异证据时不承诺画质提升。
  4. 若需覆盖失效场景，经用户明确同意后以登出/重新登录触发 `-101`/风控，观察宿主内自动恢复与否；禁止为了测试复制或转移真实凭据。
- 放弃条件：
  - `[静态]` 宿主无等价的 Web WBI 已授权请求入口且设计禁止 Cookie 提取/转发 → **当前即视为阻塞，不进入实施**；
  - 另行授权的最小对照中，已授权会话相对匿名基线在实得画质和媒体下载成功率均无改善；
  - 稳定出现 `-101`/`-352`/`-412` 且无法在宿主内、无凭据迁移地恢复；
  - 画质提升依赖 DRM/预览/受限权益，需要绕过内容权限（PRD 范围外）。
- 路线 1 放弃/收敛条件：同条件未缓存样本上宿主回复地址与匿名公开源均不能产出可解码 H.264+AAC；或受限/DRM 内容要求绕过权限；或需要引入 Cookie 导出/转发才能提升成功率/画质。此时保留匿名直下与已有缓存导出基线，把高画质需求转交路线 3（宿主缓存后导出），不再追加直下复杂度。

## 4. 本组结论与阻塞简报

- `[实测]` 路线 1 是唯一已有端到端可播放 MP4 实测的未缓存直下路径，已具备宿主回复→匿名公开源→已有缓存兜底、实际画质报告与取消/中断处理；画质受匿名源档位约束（样本 360P/480P），且宿主签名地址对第三方客户端 302→403。
- `[静态]` 路线 4 阻塞于「无可安全复用的宿主等价 Web WBI 已授权请求能力」：宿主播放使用 `PlayViewUnite` + `LibBili` app 签名（`direct-source.md:28-32`、`okretro.interceptor.a.java:69-85,152-166`），模块既有 `PaidEmoticonHook` 只在宿主既有授权请求上做窄范围身份适配（`PaidEmoticonHook.kt:25-79`、`PaidEmoticonCompatibility.kt:9-40`）；账号层虽有 `CookieInfo`/`AuthInfo`/`OAuthInfo` 与 WebView Cookie 存在性证据，但按 `design.md:15` 与既有审批边界不得提取或转发。
- `[未知]` 路线 4 的会话有效性、登录对实际画质与媒体下载成功率的影响、国际版账号与主站 Web Cookie 等价性；`research/device.md` 两轮设备只读作业受宿主未运行/非宿主焦点遮挡限制，未产生 playurl 或下载实测（`SESSION_NOT_DETERMINED`、`NO_DOWNLOAD_ATTEMPT`）。
- 推荐优先级：**路线 1 优先并保留为基线；路线 4 暂缓/阻塞**，仅在另行明确授权的最小对照实验获得同条件差异证据且存在安全复用入口后才重新评估。

## 5. 追加调研：宿主内置网页是否自动获得已登录会话（方案 4 续查）

- 作业名：`video-options-session`（接续原作业，仅追加本节，保留第 1–4 节证据）
- 范围与边界：按用户明确继续方案 4 的规划调研要求，以 `archive/apks/bilibili-international-3.20.4/base.apk` 为基线，定向核对 WebView 初始化、官方域会话同步、登录状态刷新与退出清理的调用证据；只做本地静态分析，未联网、未操作设备、未提取/导出/展示凭据、未获取或传递原始身份与截图、未给获取凭据步骤。独立小临时目录 `/tmp/opencode/video-options-session2/` 仅临时解压 `classes13/16/28.dex`（约 26 MB）并用 JADX 1.5.3 单类反编译，取证后清理。
- 行号口径：下列 `f.java`、`y.java` 等为本次 JADX 单类输出行号；等价可复核定位为 `base.apk` 内对应 DEX 的类/方法名（例如 `classes13.dex` 的 `com.bilibili.lib.accounts.cookie.f`；`dexdump -d -l plain` 可见 `0x20423c`、`0x20438c`、`0x2044cc`、`0x204494` 等调用锚点）。

### 5.1 官方域会话同步：内置网页自动获得原生登录态（静态已证实）

- `[静态]` 账号核心初始化时注册 WebView Cookie 回调：`com.bilibili.gripper.container.account.f.a`（`classes16.dex`，JADX `:10-14`，核心在 `:11`）向 `com.bilibili.lib.accounts.d.a.g(..., new com.bilibili.lib.accounts.a(), ...)` 注册 `com.bilibili.lib.accounts.cookie.b` 实现；`com.bilibili.lib.accounts.cookie.d`（`classes13.dex`，`:7-23`）提供 `a/b/c/d` 四个转发入口。
- `[静态]` `com.bilibili.lib.accounts.a`（`classes13.dex`，`:10-33`）实现 `cookie.b`：`a(Context,boolean)` → `cookie.f.k` 或 `cookie.f.l`；`b(Context)` → `cookie.f.j`；`c(Context,boolean)` → `cookie.f.h` 或 `cookie.f.i`。
- `[静态]` `com.bilibili.lib.accounts.cookie.f`（`classes13.dex`，日志标签 `WebkitCookieHelper`）是原生账号 Cookie 到 WebView 的同步器：
  - `f.l(Context)`（`:156-183`）从原生账号接口 `com.bilibili.lib.accounts.l.n()` 取得 `CookieInfo`，对 `.bilibili.com` / `.biligame.com` 逐个构造带 `Domain`、`Max-Age`、`Expires`、`Secure`、`HttpOnly` 属性的 Cookie，**双写**到 `android.webkit.CookieManager` 与 `com.bilibili.app.comm.bh.BiliWebView.getCookieManager()`（返回 `com.bilibili.app.comm.bhwebview.api.a`，即宿主 WebView 的 Cookie 管理器），随后 `flush()`；`f.c`（`:38-68`）负责属性拼装，`f.d/e`（`:70-77`）受 `account_secure_enable` 开关控制。
  - `f.i(Context)`（`:127-141`）向两个 Cookie 管理器写入 `Buvid`；`f.h(Context)`（`:118-125`）异步执行 `f.i`。
  - `f.j(Context)`（`:143-148`）受 `account_sso_enable` 与 `l.l(context).y()` 控制，调用 `BiliWebView.getCookieManager().h(context, uri)` 做官方域 SSO 跳转同步。
  - `f.g(Context)`（`:79-116`）用于退出/切换清理：先清理原生缓存与两个 Cookie 管理器（`removeAllCookies`、`removeSessionCookies`、`flush`、`c(true)`、`g(null)`、`d(null)`），并把登录相关域 Cookie 置空后再次 `flush()`。
- `[静态]` 同步触发链由账号生命周期消息驱动：`com.bilibili.lib.accounts.y.a(PassportMessage)`（`classes13.dex`，`:239-292`）：
  - `i == 1` `Topic.SIGN_IN`：调用 `f.l`，并按 `t()` 追加 `f.j`；
  - `i == 2` `Topic.SIGN_OUT`：调用 `f.g`；
  - `i == 4` `Topic.TOKEN_REFRESHED`：调用 `f.l`，并按 `t()` 追加 `f.j`；
  - `i == 5` `Topic.ACCOUNT_INFO_UPDATE`：调用 `l.l(context).V()` 刷新账号信息；
  - `i == 6` `Topic.ACCOUNT_SWITCH`：依次 `f.g` → `f.l` → 条件 `f.j`；
  - 非本进程消息（除 `i == 5`）先清空本地 token/cookie 缓存并重载（`:243-252`）；事件末尾 `this.a.b(topic)` 分发给订阅者。
  - `y.C/D/E`（`:201-237`）处理账号切换与同步存储，`y.l/m`（`:349-390`）读取原生 `CookieInfo`，`y.v(boolean)`（`:416-434`）执行登出并清理原生存储。门控 `A()`/`t()` 见 `:62-64,124-126`（`zz0.c0.h() || zz0.c0.g()`、`zz0.c0.h()`）。
- **结论 `[静态]`**：宿主内置网页**在账号生命周期同步生效时会自动得到已登录会话**——原生 `CookieInfo` 被自动写入系统 WebView 与宿主 `BiliWebView` 两套 Cookie 管理器，且随登录、Token 刷新、账号切换、退出同步刷新或清理。这与第 1.3 节归档的「`:web` WebView 存储中观察到未过期目标站点 Cookie 条目」（`12-05-fix-follower-list-info/research/initial-investigation.md:31`）互相印证；但该归档只证实存在性/属性，**不证明服务端会话有效**。本节不提供任何读取 Cookie 值或复用这些 Cookie 发请求的步骤。

### 5.2 WebView 初始化与普通页面播放器

- `[静态]` `tv.danmaku.bili.ui.webview.MWebActivity`（`classes28.dex`）是宿主内置网页容器：`qa()`（`:855-904`）创建 `com.bilibili.lib.biliweb.j` 初始化控制器并绑定 `BiliWebView`（字段 `M1`）、`WebChromeClient`/`WebViewClient`、JSBridge 代理 `com.bilibili.common.webview.js.l` 及各类能力；`h.a`（`:284-295`）记录 `getWebViewInitStartTs/EndTs` 与 WebView 类型；`class l extends BaseAuthLoginBehavior`（`:320-339`）承载网页侧登录跳转，`M1.loadUrl(...)` 在 `:336`。`tv.danmaku.bili.ui.webview.MWebActivityInMainProcess`（`classes28.dex`，`:11-29`）只是主进程容器子类；`tv.danmaku.bili.ui.webview.service.WebInitService`（`classes28.dex`，`:12-36`）仅做 WebView 初始化服务调度，不含 Cookie 同步逻辑。
- `[静态]` `MWebActivity` 的网页链接拦截 `h.i`（`:558-610`）将 http(s) 请求交给 `com.bilibili.lib.blrouter.c.n(RouteRequest)` 路由，未命中路由才留在 WebView 加载（`:592-604`）；因此官方网页里的视频链接可跳转回原生播放页，而页面内 H5 播放器仍在 WebView 内运行。
- `[静态]` `MWebActivity.L9()` 注册的 JSBridge 命名空间为 `bbq`、`upper`、`teenagers`、`garb`、`digital`、`main`、`lessons`、`follow`、`campus`、`topic`、`topix`、`freedata`、`vip`、`chronos`、`live_stream_user_auth`（`:1043-1062`），另 `G9()` 注册 `cheese`（`:660-665`）；**未见下载类命名空间**。这意味着「网页播放器能播放」与「模块可复用一个已授权下载接口」是两件事：网页侧播放由 WebView 自动携带的登录态支撑，而宿主原生播放/下载仍走 `PlayViewUnite` + app 签名（第 1.1–1.3 节），其签名地址在第三方客户端被 CDN 拒绝（302→403，`entry-runtime.md:45-56`）。

### 5.3 公开页面验证路径（待另行授权，本轮未执行）

仅使用宿主已有正常网页功能，不读取凭据、不提取 Cookie、不提交下载/缓存、不输出原始身份或截图，只回传布尔状态、画质标签与非敏感错误分类：

1. 先消除遮挡宿主的最上层非宿主窗口（对应 `research/device.md:37-67` 的 `TOP_WINDOW_NOT_HOST` / `UI_DUMP_TARGET_NOT_HOST`），确认宿主前台焦点正常。
2. 从宿主「我的」或个人空间等正常入口进入官方主站网页（现有 `MWebActivity` / `MWebActivityInMainProcess`，见 `12-05…/initial-investigation.md:30-31`），仅以页面可见的登录/退出登录指示等判断主站登录态是否成立。
3. 在同一宿主打开一个普通公开投稿的官方网页播放页，观察网页播放器是否可播与页面标注画质；再通过页面内视频链接触发 `blrouter` 原生路由（`MWebActivity.java:592-604`），对照原生播放页的登录指示与可选画质标签，判断「内置网页登录态」与「原生会话」在界面行为层是否一致。
4. 经用户明确同意后，用宿主正常退出登录（对应 `accounts/y.java:261-265` → `cookie.f.g` 的清理路径）再打开同一官方网页，观察主站登录指示与播放受限表现是否与原生会话同步变化；如需复测登录态刷新，可在用户重新登录后按 `Topic.SIGN_IN` / `TOKEN_REFRESHED` 路径对照。
5. 将上述结果与匿名公开基线（第 3.1 节路线 1 同 BV/CID/目标画质、未缓存条件）并列记录；无差异证据时不承诺画质提升，也不把网页播放成功当作模块可下载证据。

### 5.4 追加结论与关键未知

- `[静态]` 方案 4 的「登录态来源」问题已有明确答案：宿主内置网页通过 `com.bilibili.lib.accounts.cookie.f` 在登录/刷新/切换时自动从原生账号 `CookieInfo` 同步到系统 WebView 与 `BiliWebView` 两套 Cookie 管理器，在退出/切换时自动清理；因此**官方宿主内置网页会自动得到已登录会话**。
- `[静态]` 但「可复用授权下载接口」仍无证据：网页自动登录只支撑 `MWebActivity` 内官方页面播放与页面跳转；`MWebActivity` 无下载类 JSBridge 命名空间，宿主原生播放/下载走 `PlayViewUnite` + `LibBili` app 签名，签名媒体地址在第三方客户端被拒（302→403）。按 `design.md:15` 与用户边界，不导出 Cookie、不跨域传递账号信息、不向 CDN 转发凭据，因此**路线 4 仍维持第 4 节的阻塞/暂缓结论**，不因「网页自动已登录」而升级为可实施路线。
- `[未知]`（不作推断）：
  1. 进程级门控 `zz0.c0.g/h` 在 `:web`、宿主主进程与 `:download` 的实际取值与多进程 `PassportMessage` 投递时延（`accounts/y.java:243-252`）；
  2. WebView 自动同步的 Cookie 集合是否与主站 Web WBI `x/player/wbi/playurl` 所需会话条件等价，以及国际版账号与主站 `www.bilibili.com` 账号权益是否同源（归档仅证实 Cookie 条目存在性，不证明服务端有效或权益一致）；
  3. 网页 H5 播放器实际请求的画质/媒体可下载性，以及退出/切换账号后 WebView 与原生会话的竞态一致性；
  4. 宿主内是否存在可由模块安全调用、且不迁移凭据的已授权下载接口（当前静态扫描未发现）。
