# video-options-cache：路线 2 与路线 3 静态调研

- 作业名与职责：`video-options-cache`，仅负责 PRD 中的**路线 2（导出已有缓存）**与**路线 3（由 Mikufans 请求宿主缓存、等待完成、导出、清理）**。路线 1（直接下载）与路线 4（登录态直下）由其他作业负责，本文不评价。
- 阶段与边界：纯规划阶段静态调研。未切换任务、未改产品、未提交/归档、未派工、未操作设备、未接触真实凭据、未联网检索、未上传。临时反编译输出仅位于独立目录 `/tmp/opencode/video-options-cache/`（本文件所引 jadx 行号均指该目录内按文末命令生成的文本）。
- 证据口径：`[实测]` 仅指归档中已记录的设备验证；`[静态]` 指本轮从本地 APK 或产品源码推导；`[未知]` 指本地证据不足以证明。

## 0. 基线与复核方法

- 宿主基线：`archive/apks/bilibili-international-3.20.4/`，`sha256sum -c SHA256SUMS` 六个分片全部通过（本轮实测命令）；`base.apk` SHA-256 `2e4726395b401fb3df72715aed1f13cb60b8674582b320b6ac6e7c5d2fc28aba`（与 `.trellis/tasks/archive/2026-12/12-09-video-export-download/research/host-source-semantics.md:38` 一致）。
- 工具：本机 `jadx 1.5.3`、Android SDK Build Tools `37.0.0` 的 `dexdump`/`aapt`。反编译文本是工具推断，不是宿主源码，也不是运行验证；关键调用链以 DEX 成员与类名锚定。
- 复现命令示例（在 `/tmp/opencode/video-options-cache/` 中）：
  ```sh
  unzip -q -o <repo>/archive/apks/bilibili-international-3.20.4/base.apk 'classes*.dex'
  jadx -r -q --single-class com.bilibili.videodownloader.service.VideoDownloadService \
    --single-class-output jadx/classes22_dex__VideoDownloadService.java dex/classes22.dex
  ```
- 宿主清单核对：`aapt dump xmltree base.apk AndroidManifest.xml`，`manifest.txt:4680–4685` 显示 `com.bilibili.videodownloader.service.VideoDownloadService` 的 `android:exported="false"`、`android:process=":download"`、`foregroundServiceType=1`。同 UID 主进程可显式 `bindService`，但模块 `RoamingRuntime.kt:81–83` 在 `:download` 仅装载 `DownloadThreadHook`，`VideoExportHook` 只在主进程（`VideoExportHook.kt:73–74`）。

## 1. 路线 2：导出已有缓存（基线，可复核）

### 1.1 宿主缓存库与模块读取链（静态）

`classes22.dex` 中宿主 Room 库与产品只读查询完全对应：

| 宿主证据（`classes22.dex`，jadx 行号） | 语义 |
| --- | --- |
| `com.bilibili.videodownloader.db.DownloadDatabase$a.a(Context)` `DownloadDatabase.java:30–48` | 库名 `downloader.video_download_database`；`c()`（`:51`）返回 DAO `gu2.b` |
| `gu2.c.a` `gu2.c.java:33` / `gu2.c.b` `:95` / `gu2.c.C0140c` `:116` | 表 `download_entry` 列 `entry_id,video_download_entry,primary_video_id,secondary_video_id,entry_type,page,root_path,entry_path,create_time,modified_time`；`INSERT OR IGNORE`、按 `entry_id` 删除、按 `entry_id` 更新 |
| `gu2.c.f` `:310–342` / `gu2.c.j` `:382–419` | 按 `primary_video_id + entry_type` 以及 `primary_video_id + secondary_video_id + entry_type` 精确查询 |
| `com.bilibili.videodownloader.db.EntryType` `EntryType.java:15–17` | `UNKNOWN_ENTRY=0`、`AV_ENTRY=1`、`EP_ENTRY=2`；普通投稿对应 1 |
| `gu2.f.a` `gu2.f.java:17–31` + `VideoDownloadEntryEntryJson` `:16` | `video_download_entry` 为 `{"type":1,"json_str":"<VideoDownloadAVPageEntry.b()>"}`；`gu2.f.c` `:41–71` 反序列化 |
| `com.bilibili.videodownloader.model.VideoDownloadEntry.b()` `VideoDownloadEntry.java:324–328` | 写入 `is_completed`，取自 `J()`（`:231–233`：`(mState & 3840)==768 && (mState & 240)!=16`） |
| `com.bilibili.videodownloader.model.VideoDownloadAVPageEntry.b()` `VideoDownloadAVPageEntry.java:176–189` | 写入 `avid`、`bvid`、`page_data`（含 `cid`、`page`、`part` 等） |

产品侧只读链：`AndroidCacheEntrySource.kt:9–24`（`OPEN_READONLY` 见 `:60–64`，`entry_type=1 AND page=? AND instr(video_download_entry, ?)>0`）、`:38–58`（列出同 BV）；`CacheParts.kt:25–41` 解析 `json_str` 得 BVID/AID/CID/page/completed/partTitle，`:106–126` 同页 CID/AID 冲突时丢弃；`CacheMediaResolver.kt:36–99` 要求唯一行、身份全匹配、`is_completed=true`、路径严格在宿主 `download` 目录内且无符号链接、恰好两个 `.m4s` 且 MIME 为 video/audio；`ExportEngine.kt:78–84` 构造 resolver；`ExportSession.kt:83–132,202–212` 给出 `ExportResult.Success`（`ExportStatus.DONE`）；`ExportJobRunner.kt:193–213` 用 `descriptor.use` 关闭输出描述符。

### 1.2 已实测证据与风险

- `[实测]` 归档 `.trellis/tasks/archive/2026-12/12-16-video-export-api/verification.md:13–17`：Android 15 xagapro、国际版 3.20.4、BV1MW411H79p，宿主仅缓存 360P 的 P1（CID 30988039）与 P2（CID 30988040）；播放 P2 时「导出已有缓存」正确列出两项，选 P1 导出 `Download/miku121604.mp4`，`source=cache, page=1, cid=30988039, error_code=null`，29331988 字节，H.264 480×360 1057.599800 秒 + AAC 1057.740159 秒，FFmpeg `1:90000` passthrough 完整解码 `-xerror` 退出 0。
- `[实测]` 归档 `.trellis/tasks/archive/2026-12/12-09-video-export-download/research/cache-runtime.md:9–15,33–37`：Android 11 上宿主界面创建 P1 缓存，`download_entry` 1 条、目录 5 文件（2 个 `.m4s` 共 29,359,894 字节），真实宿主主进程 libxposed 探针 `cache_verified part=1 tracks=2 bytes=29359894 digest_matches_twice=true`；经宿主离线缓存界面删除后表回到 0 条。
- 风险 `[静态]`：
  1. `CacheMediaResolver.kt:46–50` 仅接受唯一行；同页重复/冲突记录会直接失败（`CACHE_ENTRY_NOT_UNIQUE`），不做仲裁。
  2. 只读查询依赖宿主私有 DB 与 `file:` 路径布局（`CacheMediaResolver.kt:66–83,153–170`），宿主版本升级或存储迁移可能破坏；故设计约束明确「不能承担创建与删除」（`design.md:7`）。
  3. `is_completed` 只是序列化布尔，静态上不能证明完整媒体/无 DRM/用户权限；归档实测仅覆盖该公开样本两轨 360P，不代表其他编码/分片/受保护内容。
  4. 导出期间宿主若删除或替换缓存，当前解析器在读轨前已校验，但读轨过程中无文件锁；尚未实测并发替换。
- 最小后续验证 `[未知→待测]`：在同一 Android 15 设备上对同一 BV/CID 做「已缓存 vs 未缓存」同条件对照，按 `implement.md:3,6` 用 `ffprobe` 核对音视频轨、分辨率、时长；补测多 P 缓存选择、取消、锁屏与进程中断（归档 `12-16-video-export-api/verification.md:7` 明确多 P 缓存选择当时未实测，实际后续已有 P1/P2 跨集选择实测，但其余边界仍缺）。
- 放弃条件：宿主 `download_entry` 结构/媒体布局变化且只读解析无法通过身份、路径与双轨校验；或同页缓存行不唯一且无法从宿主获得可靠唯一标识。

## 2. 路线 3：请求宿主缓存 → 观察 → 导出 → 清理

### 2.1 宿主入队、完成观察、单项清理链路（静态）

宿主使用 Messenger 协议，服务在 `:download` 进程（`manifest.txt:4680–4685`）。下表行号对应 `classes22.dex` 的 jadx 输出：

| 环节 | 客户端 / 服务 / 管理器证据 | 说明 |
| --- | --- | --- |
| 绑定与注册 | `eu2.a.F` `eu2.a.java:66–72`、`b(Context)` `:150–158`（`startService` + `bindService`）、`onServiceConnected` `:358–365` 发 `1007`；服务 `VideoDownloadService.S` `VideoDownloadService.java:362–370` 注册 `replyTo` | 客户端只绑定后收发消息；`VideoDownloadService.onCreate` `:698–716` 构造 `Messenger` 与 `nu2.i` |
| 创建并入队 | `ql3.a.I` `ql3.a.java:148–155` 由 `i22.z` + `z.e` 构造 `VideoDownloadAVPageEntry`，设置 `mPreferredVideoQuality`/`mPreferredAudioQuality`/`i` 后 `super.o`；`ql3.a$a.c` `:82–94` 构造 entry；`eu2.a.o→p` `:353–355,372–390` 发 `1015`（`entry` Parcelable + `entry_list_auto_start=true`）；服务 `VideoDownloadService.Y` `:595–607` 调 `nu2.i.V(entry, autoStart)`；`nu2.i.V` `:574–598` → `g(entry,true)` `:413–431` 写任务并经 `nu2.j.v(true)` `nu2.j.java:189–201` → `tu2.p.q` `tu2.p.java:339–359` 写 `download_entry` 与目录，然后 `W(jVar)` `nu2.i.java:304–324` 提交执行 | **入队键是内容身份，不是任务令牌**：`VideoDownloadAVPageEntry.G0()` `VideoDownloadAVPageEntry.java:99–107` 生成 `getKey() = "av-" + mAvid + "-" + cid`；`tu2.b.c()` `tu2.b.java:31–33` 返回 `entry.i()` 即 `entry_id`；`gu2.c.a` `gu2.c.java:33` 为 `INSERT OR IGNORE` |
| 状态观察 | `VideoDownloadService.b` `:645–662` 把 `VideoDownloadEntry.h()` 进度缓存并延迟批量 `H()` `:272–279` 发 `10004`（`entry_list`）；`eu2.a.handleMessage` `:252–268` 收 `10002`（`e()` `:191–203` 发 `1013` 加载列表，服务 `N` `:564–583` 分批回 `10002` 见 `i0` `:487–494`）与 `10004`；`ql3.a.H` `:176–192` 按 `AvDownloadProgress.s`（CID）更新 `mRawEntries`；`nu2.i.G/I/F` `:187–205,220–239,172–185` 处理完成/结束/状态变化 | 完成信号是状态位：`VideoDownloadEntry.J()` `VideoDownloadEntry.java:231–233` 对应 `(mState & 3840)==768 && (mState & 240)!=16`，序列化 `is_completed=true`；`g0()` `:386–388` 为 1024（已移除）；`VideoDownloadEntry.h()` `:121–133` 携带 `AvDownloadProgress(key, avid, page, cid)`。没有单次完成广播，也没有带创建者身份的回调 |
| 暂停/取消/恢复 | `eu2.a.r` `eu2.a.java:406–419` 发 `1017` → 服务 `a0` `VideoDownloadService.java:626–637` → `nu2.i.Z/a0/c0` `:616–618,326–357`（`removeAfterStopped=false`）；`eu2.a.m/n/l` `:319–351,303–317` 发 `1021/1023` 恢复；`eu2.a.q` `:392–404` 发 `1027` 全停 | 用户取消只改状态并保留 DB 行；不触发清理 |
| 单项清理 | `eu2.a.k(List)` `eu2.a.java:284–301` 发 `1019`（`entry_key_arr`）；服务 `U` `VideoDownloadService.java:585–593` → `nu2.i.P` `:513–518` → `a0(str,true)` → `c0(jVar,true,0)` `:339–357`（停止并加入 `e` 回收队列）→ `A()` `:116–138` 启动 `nu2.l` `:39–53` → `nu2.j.h()` `:87–99` 调 `tu2.p.j` `tu2.p.java:236–273`（`p.o` `:317–320` 执行 `DownloadDatabase...c().g(d.h(...))` 即按 `entry_id` 删除 DB 行，并删除任务目录）→ 发 `10022`；`nu2.i.L` `:267–293` 成功时从 `c` 移除并置 1024，`F()` 通知；失败时置 512/3 后仍通知 | **存在宿主单项清理入口**，但它只接受 `entry_key_arr`，不校验调用者是不是任务创建者；`1019` 同时也是用户「删除缓存」的入口 |
| 宿主自有权限 | `com.bilibili.videodownloader.model.PermissionCheckKt.b` `PermissionCheckKt.java:23–44` | 宿主按 VIP/Dolby/OfflinePermissionCode 自行决定；路线 3 复用宿主授权，不新增凭据路径 |

宿主下载对话入口（静态旁证）：`classes19.dex` `com.bilibili.ship.theseus.united.page.toolbar.MenuService$createDownload$1.invoke:()V`（`dump19.txt:2167221–2167270`，`0x415430` 调 `MenuService$b.d()`）；`UgcCacheVideoService` `UgcCacheVideoService.java:401–417,430–474` 构造 `i22.z` 并调 `com.bilibili.ship.theseus.ugc.cachevideo.a.f`（`com.bilibili.ship.theseus.ugc.cachevideo.a.java:68–77`）访问 `i22.d`（`player_download_v2`，`gk3.b.java:20–22`）；`UgcCacheVideoDialogService.java:49–54` 访问 `i22.e`（`player_download_v3`，`gk3.c.java:12–14`）。这说明「按页面全量信息拉起宿主下载 UI」是宿主既有能力；但**模块要绕过 UI 直接为任意指定分 P 构造合法 `i22.z`/`VideoDownloadAVPageEntry` 并入队，目前没有静态证据证明可行**（`ql3.a.I` 需要完整 `i22.z` 与 `z.e`；`VideoExportHook` 当前仅持有 `MenuService` 的 archive repository 与播放器 AID/CID，见 `VideoExportHook.kt:179–186,371–382`）。这是路线 3 全自动化的独立阻塞点。

### 2.2 归属判定与并发/失败条件（PRD 验收全覆盖）

**核心结论 `[静态]`：宿主没有提供任务归属令牌。`entry_id`/`getKey()` 由 `av-<avid>-<cid>` 唯一决定（`VideoDownloadAVPageEntry.java:99–107`、`tu2.b.java:31–33`），INSERT 为 `INSERT OR IGNORE`（`gu2.c.java:33`），Messenger 的 `1015/1017/1019/1021/1023` 消息均无创建者标识。因此仅凭 BVID/CID/创建前快照，无法证明某条缓存是本次由 Mikufans 创建的；与 `design.md:9`「缺乏可靠归属证明时排除自动删除方案」一致。**

| PRD 条件 | 宿主/模块依据 | 静态判断与处置 |
| --- | --- | --- |
| 既有缓存（目标分 P 已缓存） | `gu2.c.j` `gu2.c.java:382–419`；`AndroidCacheEntrySource.kt:16–36` + `CacheParts.kt:25–41`；`nu2.i.V` `nu2.i.java:574–598`、`.f` `:379–404` | 创建前快照若发现同 AID/CID 行，宿主对同 key 只会复用/报错 duplicated，不会有「本次新任务」；**不得入队、不得删除**，直接转路线 2 |
| 并发手动缓存（用户同时点宿主缓存） | `VideoDownloadAVPageEntry.G0()` `:99–107`；`gu2.c.a` `:33`；`nu2.i.V` `:587–596`、`.f` `:389–397` | 同一 `av-<aid>-<cid>` 合并为同一任务，`10004`/`1013` 回包不含发起者；**无法证明归属，禁止自动删除** |
| 取消（用户取消或宿主删除） | `eu2.a.r` `:406–419`；`nu2.i.Z/a0/c0` `:616–618,326–357`；`eu2.a.k` `:284–301`；`nu2.i.L` `:267–293` | 取消后 DB 行保留、状态 512（`taskStopReason` 被设置）；用户若点删除则直接走 `1019`，模块无法区分是谁发的 `1019`。观察到非 `J()` 完成态或行消失即中止流程，**不清理** |
| 导出失败 / 取消 / 状态写失败 | `ExportSession.kt:99–132,202–228`；`ExportJobRunner.kt:193–213` | 仅 `ExportResult.Success` 且 `stateWrite == PERSISTED`、`tempFileLeftover == false`、输出描述符已 `use` 关闭，才可考虑清理；任何 `Failure`/`Cancelled`/未落盘/临时残留均**保留缓存** |
| 宿主清理失败 | `tu2.p.j` `tu2.p.java:236–273`、`nu2.i.L` `nu2.i.java:267–293` | `tu2.p.j` 返回 false 时 DB/目录仍在，`nu2.i.L` 报回收失败且不从 `c` 移除；不能靠模块直接写库或删目录补刀（违反 `design.md:7`），应单独报告并保留已成功 MP4 |
| 进程中断（模块或宿主被杀） | `ExportSession.kt:63–65`；`VideoExportHook.kt:389–403`；`VideoDownloadService.onCreate` `:698–716`、`nu2.i.S` `:547–552`、`z()` `:900`；`ExportJobRunner.kt:32–35` | 模块侧 `ExportStateStore` 只能把导出任务标为 interrupted；宿主 `:download` 重启后仍会从 DB 加载任务，`download_entry` 无归属字段，重启后**禁止自动删除**，须用户确认 |
| 导出时缓存被替换/删除 | `CacheMediaResolver.kt:46–99`；`nu2.i.L` `:267–293` | 导出前后重新读 `download_entry` 并核对 `entry_id`、身份、`is_completed` 与双轨路径；任何不唯一、身份不符、`CACHE_PATH_REJECTED`、行消失都视为归属不成立，**不清理** |
| 非普通投稿 / 受保护内容 | `EntryType.java:15–17`；`PermissionCheckKt.java:23–44` | 仅 `AV_ENTRY(1)`；`EP_ENTRY`、VIP/Dolby 等由宿主权限判定且属于 PRD 范围外，不入队、不清理 |

**明确不能安全自动删除的情形（汇总）**：① 创建前已有同 AID/CID 缓存；② 等待期间用户并发创建/恢复/暂停/取消/删除同一 key；③ 宿主返回的 10004/1013 状态无法与本次入队唯一绑定（当前设计下恒为真）；④ 进程中断后重启恢复；⑤ 导出未成功、未落盘、输出未关闭或临时文件残留；⑥ 导出前后归属复核出现多 row、身份不符、未完成时或清理失败；⑦ 任何非 `AV_ENTRY` 或宿主权限拒绝的情形。结论：**在 3.20.4 宿主契约下，路线 3 的「自动删除本次缓存」不可证明安全，应排除自动删除；只可保留「宿主缓存 + 导出」，由用户在宿主界面自行决定是否删除缓存。**

## 3. 两条路线对照表（按 PRD 全部维度）

| 维度 | 路线 2：导出已有缓存 | 路线 3：请求宿主缓存 → 导出 → 清理 | 证据类型 |
| --- | --- | --- | --- |
| 前置条件 | 宿主已缓存目标分 P 且条目唯一、`is_completed=true`、两轨 `.m4s` 可读；SAF 目标可写 | 路线 2 全部条件 + 目标未缓存且同 AID/CID 无并发任务；模块需绑定 `:download` 服务并构造合法入队对象（后者尚无静态证据）；若清理则需可靠归属令牌（宿主不提供） | 路线 2 `[实测]+[静态]`；路线 3 `[静态]` |
| 手动步骤 | 宿主界面先缓存（选分 P/画质）→ 模块导出按钮 →「导出已有缓存」→ 选择分 P → SAF 选保存位置 | 目标分 P 选择/画质由宿主或模块入队参数决定 → 等待完成 → SAF 选保存位置 → 用户在宿主界面手动删缓存（自动删除不可安全实施） | 路线 2 `[实测]`；路线 3 `[静态]` |
| 实得画质 | 宿主缓存任务所选画质；归档 Android 15 样本为 360P / 480×360（P1 29331988 字节）；其他档位 `[未知]` | 由入队 `mPreferredVideoQuality` 决定（`ql3.a.java:148–155`）；若复用宿主 UI 则由用户选择；模块不能承诺高于宿主缓存画质；其他档位 `[未知]` | 360P `[实测]`；画质决定逻辑 `[静态]` |
| 额外空间 | 不新增宿主缓存；仅 MP4 输出 + 模块封装临时文件 | 新增宿主缓存（样本两 `.m4s` 29,359,894 字节）+ MP4 输出 + 临时文件；自动删除不可靠，故净增约「缓存 + MP4」 | 样本字节 `[实测]`；空间构成 `[静态]` |
| 失败恢复 | 唯一行/身份/路径/双轨校验失败直接报错，保留缓存；SAF 取消不改动宿主数据；进程中断由 `ExportStateStore` 标记后重试 | 复用路线 2 的导出失败恢复；入队/等待阶段失败需按状态位与 DB 复核，无法安全回滚；取消或宿主删除后不自动清理；进程中断留待用户确认 | 路线 2 `[实测]+[静态]`；路线 3 `[静态]` |
| 账号风险 | 只读宿主缓存、不读取/导出凭据；受保护内容由宿主缓存权限把关，范围外 | 通过宿主服务使用宿主自身授权（`PermissionCheckKt.java:23–44`），不新增凭据处理、不绕过权限；但自动发起宿主缓存可能产生用户未预期的账号下发/流量/空间消耗 | `[静态]` |
| 归属与自动清理 | 不需要归属（不删缓存） | `entry_id = av-<avid>-<cid>` 确定性、无令牌；**自动删除不可证明安全，排除** | `[静态]` |
| 推荐优先级 | **优先（P1，已验证基线）**：保持只读、低风险，作为所有后续比较的基准 | **降级为「半自动宿主缓存 + 导出，不自动删」实验项（P2）**；自动删除方案**放弃**；仅当宿主未来提供带创建者令牌或一次性清理句柄时再重评 | 判断 |

## 4. 最小后续验证与放弃条件

1. **路线 2 补验（最小）**：Android 15 xagapro 同 BV/CID 对照多 P 缓存选择、SAF 取消、导出取消、锁屏、进程中断；用 `ffprobe` 核对输出音视频轨/分辨率/时长（沿用 `implement.md:3,6`）。不操作真实未知缓存、不读取凭据。
2. **路线 3 半自动实验（最小，需另行授权的实施任务）**：在隔离测试视频上，先由宿主 UI 创建/观察缓存，记录 `1013/10004` 回包与 `download_entry` 的 `entry_id/create_time/modified_time/mState`；再验证模块能否构造合法 `VideoDownloadAVPageEntry` 入队并稳定观察 `J()` 完成态；导出成功后**不调用 `1019`**，由用户核对后在宿主界面删除。逐项覆盖 §2.2 的既有缓存、并发手动缓存、取消、导出失败、进程中断、清理失败样例。
3. **路线 3 放弃条件（当前已触发自动删除部分）**：宿主不提供任务归属令牌或一次性清理句柄 → 放弃自动删除；若模块无法在不重写宿主 UI 的前提下构造合法入队对象、或 `10004/1013` 无法稳定区分完成/失败/取消 → 放弃全自动缓存路线，仅保留路线 2 与宿主手动缓存配合。
4. **路线 2 放弃条件**：宿主 DB schema 或 `download_entry` JSON envelope 结构变更，且身份/路径/双轨校验不能继续满足；或同页多 row 冲突频繁且宿主无唯一依据。

## 5. 本轮未验证项（与不可行项分开）

- `[未知]` 路线 3 模块直接构造 `i22.z`/`VideoDownloadAVPageEntry` 入队后的实际状态机与画质；`10004/1013` 在真实并发下的到达顺序；`create_time`/`modified_time` 能否作为任何辅助判据（宿主会在 `tu2.p.q` `tu2.p.java:348` 更新 `n`，不足以证明归属）。
- `[未知]` 路线 2 在 Android 11/13/16、其他画质/编码、DRM/受限内容、锁屏与进程中断下的表现；本轮未做设备操作。
- `[不可行/已排除]` 路线 3 自动删除本次创建的缓存：3.20.4 宿主无归属令牌，且 `entry_id` 确定性复用（`VideoDownloadAVPageEntry.java:99–107`）。
