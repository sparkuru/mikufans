# 方案 4 正式版验收预检记录（脱敏）

- 作业名：`video-options-preflight`
- 范围：正式版验收准备，仅只读检查设备可用性与部署/恢复条件；仅方案 4（方案 3 已取消）。本轮不安装、不改变任何设备状态、配置或账号，不操作代码，不切换任务、提交、归档、派工或管理 Catrice。
- 隐私与安全边界：未接触或输出账号凭据、身份、序列号、截图、原始日志、签名 URL 或原始响应；未绕过访问权限或设备安全提示；只回传脱敏布尔与通用结论；仅新建本文件，保留全部已有改动。

## 1. Android 15 xagapro 可用性（优先）

| 项 | 脱敏结果 |
| --- | --- |
| 设备在线 | `XAGAPRO_AVAILABLE=true`，`ANDROID_MAJOR=15` |
| 宿主 | `HOST_3_20_4=true`（`3.20.4` / `8230800`） |
| 原模块 | `MODULE_INSTALLED=true`，`MODULE_VERSION=v1.0.3-233`，`MODULE_VERSION_CODE=233`，单 APK 路径 |
| 是否 debuggable | `MODULE_DEBUGGABLE=true`（`DEBUGGABLE` 标志与标志行均命中） |
| 原 APK 完整性 | `MODULE_APK_SHA256_MATCHES_PROTOTYPE_BASELINE=true`（与 `research/prototype.md:77` 基线一致，前缀 `307832b13977`） |
| 签名方案 | v2 单签名（`APK_V2_VERIFY=Verifies`，`SIGNER_COUNT=1`） |
| 签名归属 | `DEVICE_SIGNER_MATCHES_RELEASE_CERT=true`（匹配 `signing/release-cert.sha256`）；与本地 `mikufans_v1.0.3-233.apk`、`mikufans-v1.0.0-1000.apk`、`app-debug.apk` 同签名；`SIGNER_SHA256_MATCHES_PROTOTYPE_DEBUG=false`（原型使用独立临时 debug 签名） |

## 2. 部署与无损恢复条件

1. 233 → 1000 为版本升级（1000 > 233）且签名兼容，标准 `adb install -r` 即可覆盖；`-d` 在升级方向不是必需条件。
2. 由 1000 回退 233 属降级，需 `adb install -r -d`、同签名与原始 233 APK。设备当前仍保留完整原 APK，但仓库内无字节一致的本地副本（扫描 14 个 APK，`LOCAL_BASELINE_APK_COPIES=0`；`dist/` 中存在同名 `mikufans_v1.0.3-233.apk` 但 SHA-256 与设备基线不一致）。
3. 因此**允许后续替换的前提**：替换前先从设备只读导出当前 233 APK 作本地备份并核对与基线一致；若备份不可得，则不替换。本轮未执行导出或安装。
4. 安装安全提示风险沿用 `research/prototype.md:68`：`INSTALL_BLOCKED` 曾出现 Play Protect 确认窗口，类型/文案/结论未知，未查看或点击确认、未改安全设置，仅转入后台后以 root `pm install -r` 安装临时原型。下一轮标准 `adb install -r` / `adb install -r -d` 若遇任何安全提示必须停下，不确认、不绕过、不改安全设置。
5. 本轮判定：`INSTALL_RESTORE_CONDITIONAL=true`（签名与版本方向可行，原 APK 备份与安全提示为先决条件）。

## 3. 其他授权设备（备用核对）

- 仅 Android 11 开发板在线：模块 `v1.0.3-222` 且 `DEBUGGABLE` 标志存在；宿主版本经 `dumpsys package` 未解析（`BOARD_HOST_VERSION=unresolved`），不能作为同版对照。
- Android 13 kugo、Android 16 PLR110 本轮不在线；`BACKUP_DEVICES_INSUFFICIENT=true`。以 xagapro 为唯一优先目标。

## 4. 正式版导出入口、SAF 与同样本匿名对照方法（归档依据）

- **正式版导出入口**：宿主视频页工具栏模块视图 `content-desc="导出视频"`，位于宿主「更多操作」左侧（归档 `[890,118][985,213]` vs `[985,118][1080,213]`）；确认菜单含「下载当前分 P」与「导出已有缓存」（`12-09-video-export-download/research/ui-feedback-2026-12-11.md:45`、`12-16-video-export-api/verification.md:5,15`）。按 `android-conventions.md:407-409` 保持宿主菜单不被重写、入口对齐、遮挡时隐藏。本轮不更改 `video_export_enabled` 或任何配置。
- **正常 SAF 输出**：宿主 activity 的 `ACTION_CREATE_DOCUMENT`（`video/mp4`）+ 仅消费模块请求码的 `onActivityResult` 钩子；`MediaMuxer(FileDescriptor, MUXER_OUTPUT_MPEG_4)` 直写 DocumentsUI 描述符，私有临时文件+流复制为回退；取消、无效 URI、不可写描述符、已存在文档分别处理（`android-conventions.md:413`）。Android 15 DocumentsUI 可能静默重命名（`name (1).mp4`），须核对新文档创建语义（`development.md:49`）。
- **同一样本匿名对照**：`implement.md:14` 指定普通公开短视频 `BV1g1Ufz4EYQ`（AID `117823468733905`、CID `44639127918`、32 秒、非付费/无预览/DRM，`research/prototype.md:10-11`）或等价普通短片；同接口 `https://api.bilibili.com/x/player/playurl` 与 `avid/cid/qn=64/fnval=16/fourk=1`（与 `PublicPlayurlSource.kt` 一致），登录态仅取 `/x/web-interface/nav` 的 `isLogin` 布尔值；媒体下载无凭据、不向 CDN 或重定向目标转发账号信息。原型单例为 ANON `id=32` / 852×480、AUTH `id=80` / 1920×1080，仅作方法参考，不承诺固定画质且非严格单变量对照（`prototype.md:2.1`）。
- **完整解码验收命令**：按 `implement.md:16-19` 对每个新 MP4 单独执行 `ffprobe -v error -show_entries stream=codec_name,width,height,duration "$file"` 与 `ffmpeg -v error -xerror -i "$file" -map 0:v:0 -map 0:a:0 -f null -`，直接记录退出码、不接管道；不得用原型 `ffmpeg -c copy` 流复制冒充完整解码（`prototype.md:1.1`）。

## 5. 非敏感分类与下一步

- 分类：`XAGAPRO_AVAILABLE`、`HOST_3_20_4`、`MODULE_DEBUGGABLE`、`MODULE_APK_MATCHES_PROTOTYPE_BASELINE`、`MODULE_SIGNER_MATCHES_RELEASE_CERT`、`INSTALL_RESTORE_CONDITIONAL`、`PLAY_PROTECT_PROMPT_RISK_UNRESOLVED`、`BACKUP_DEVICES_INSUFFICIENT`、`NO_STATE_CHANGE`。
- 下一轮等待最终 APK 另行派工；先完成设备原 233 APK 只读备份与哈希核对，再按标准 `adb install -r` 执行，遇安全确认停下。

## 第 7 轮：正式版安装前只读备份与恢复条件（作业名 `video-options-device`）

- 授权：沿用原会话；此次授权覆盖原只读限制，允许正式版实机验收与恢复；仅追加本文件，不编辑产品代码或重编译；仅执行端可操作账号；遇安全确认立即停止相关操作、不绕过、不隐藏、不用 root 替代；禁止卸载清数据、改安全设置或配置、登录登出、接触凭据或动已有缓存。
- 正式代码：`app/build/outputs/apk/debug/app-debug.apk`，`NEW_APK_HASH_MATCH=true`（`5cd4b444f204…`），定向 232/232、lint 0/31（由主会话提供，本轮不重跑）。
- 只读备份与核对：设备原 APK 拉取至私有临时目录，`ORIGINAL_APK_HASH_MATCHES_BASELINE=true`（`307832b13977…`）；原 `v1.0.3-233` / `233`、`ORIGINAL_DEBUGGABLE_FLAG=true`；新清单含 `1000` 与 debuggable 属性；两包均 v2 单签名且 `SIGNER_MATCH_ORIGINAL_VS NEW=true`、`ORIGINAL_SIGNER_MATCHES_RELEASE_CERT=true`。
- 恢复条件：`INSTALL_RESTORE_CONDITIONAL` 已满足——原 APK 已在私有临时目录精确保留，签名一致，233→1000 为升级，`adb install -r -d` 原 APK 可无损回退；确认后才进入第 8 轮安装。Vector CLI 路径本轮未解析，作用域以恢复后模块与宿主实际状态核对（不以 CLI 缺失推断作用域变化）。

## 第 8 轮：正式版实机验收尝试与本机独立匿名对照（作业名 `video-options-device`）

### 1. 安装被安全确认阻断（立即停止）

- 执行标准 `adb install -r app/build/outputs/apk/debug/app-debug.apk` 时，设备出现安全确认窗口（`FOCUS_PLAY_PROTECT=true`，Play Protect 类别），安装未完成。按授权立即停止相关操作（终止本机等待进程，SIGTERM），**未确认、未隐藏、未以 root 替代、未改任何安全或未知来源设置**。
- `PLAY_PROTECT_PROMPT_STILL_PRESENT=true`：该提示仍在设备上，留待用户按本人意愿处理；本轮不对其做任何输入。
- 非敏感分类：`INSTALL_BLOCKED_BY_SECURITY_CONFIRMATION`、`NO_ROOT_FALLBACK`、`NO_SECURITY_SETTING_CHANGE`。

### 2. 原安装完好与恢复复核

- 正式 APK 未安装，原模块未被替换，因此无需执行 `adb install -r -d` 回退；复核 `RESTORED_MODULE_VERSION_CODE=233`、`DEVICE_MODULE_HASH_MATCHES_BASELINE=true`、`HOST_VERSION=3.20.4`。
- 未重启宿主主进程、未打开视频 deep link、未触发导出入口或 SAF、未提交下载或缓存、未登录登出、未接触凭据或动已有缓存、未改配置；本轮私有临时目录已清理（`TEMP_DIR_REMAINING=false`）。
- 因此：**「宿主会话」授权成功、实际画质、取消、多 P、已有缓存只读导出在本轮均未取得实机证据**，不能以原型历史样本代替本轮正式版验收。

### 3. 本机可独立部分：同一公开视频匿名对照与完整解码（与原型严格分开）

- 独立完成、不依赖设备安装与账号会话；未携带凭据、未输出签名 URL 或原始响应。
- 条件：普通公开视频 `BV1g1Ufz4EYQ` / CID `44639127918`，同接口 `https://api.bilibili.com/x/player/playurl` 与 `avid/cid/qn=64/fnval=16/fourk=1`（与 `PublicPlayurlSource.kt` 一致）。
- 结果：`ANON_HTTP=200`、`ANON_CODE=0`、`ANON_QUALITY=64`、视频表示 4（H.264 2）、音频表示 3；选轨 `id=32`、`852×480`、视频 `2,821,860` B、音频 `559,112` B；媒体 HTTP 均 200。
- 封装与校验：`MUX_RC=0`；`ffprobe` H.264 852×480 31.066625 s + AAC 31.068367 s，`FFPROBE_RC=0`；`ffmpeg -v error -xerror -i "$file" -map 0:v:0 -map 0:a:0 -f null -` 直接取退出码 `FULL_DECODE_RC=0`（不接管道）。文件 SHA-256 前 12 位 `e1a92f80f7fb`，仅与原型历史匿名样本区分记录，不合并为正式版授权实测。
- 非敏感分类：`HOST_ANON_BASELINE_COMPLETE`、`FULL_DECODE_PASS`、`NO_AUTHORIZED_SESSION_TEST`。

### 4. 下一步最小必要条件

1. 用户先在设备上按本人意愿处理 Play Protect 安全确认（本作业不代为确认、隐藏或绕过），再另行派工执行正式版 `adb install -r` 与第 8 轮实机验收。
2. 验收时按 implement.md 覆盖：正常导出入口与 SAF 新文件、「宿主会话」成功标记与实际分辨率、同 CID 独立匿名对照、取消、多 P、已有缓存只读导出；结束后以 `adb install -r -d` 原 APK 恢复并复核哈希、作用域与运行状态。

## 第 9 轮：仅回退保障备份（作业名 `video-options-device`）

- 范围：只做回退保障；不安装、不触碰安全确认、不打开应用、不重试设备验收；不输出身份信息或设备序列。
- 只读核对：设备模块仍为 `v1.0.3-233` / `233`（`MODULE_VERSION_CODE=233`），Play Protect 安全确认仍在（`PLAY_PROTECT_PROMPT_PRESENT=true`），未对其做任何输入。
- 持久备份：设备原 233 APK 只读拉取至 git 忽略的 `.devhome/video-options-rollback/original-233.apk`（`.gitignore:15` 覆盖 `/.devhome`）；`BACKUP_CREATED=true`、`BACKUP_HASH_MATCHES_BASELINE=true`（`307832b13977…`），`BACKUP_DIR_MODE=700`、`BACKUP_FILE_MODE=600`、`BACKUP_BYTES=2685695`。未覆盖任何既有备份（创建前该文件不存在）。
- 保留条件：保留至正式版实机验收完成并恢复原安装后再清理；本轮不清理。
- 非敏感分类：`ROLLBACK_BACKUP_AVAILABLE`、`BASELINE_HASH_VERIFIED`、`NO_INSTALL_OR_PROMPT_ACTION`。

## 第 10 轮：正式版安装核对与实机验收（作业名 `video-options-device`）

### 1. 安装状态与哈希核对（免重复安装）

- 只读核对：设备模块已为 `mikufans-v1.0.0-1000` / `1000`，`MODULE_APK_HASH_TARGET=true`（`5cd4b444f204…`），本机正式 APK 哈希一致（`NEW_APK_HASH_MATCH=true`），`SECURITY_PROMPT_PRESENT=false`；用户已处理安全确认。
- 按条件跳过 `adb install -r`；保留 `.devhome/video-options-rollback/original-233.apk`（`ROLLBACK_BACKUP_PRESENT=true`），不回退、不卸载、不改设置。
- 非敏感分类：`TARGET_VERSION_ALREADY_INSTALLED`、`HASH_VERIFIED`、`INSTALL_SKIPPED`、`ROLLBACK_BACKUP_RETAINED`。

### 2. 正式版实机验收阶段结果

- 仅重启宿主主进程（未主动操作 `:download`；宿主自行保持其进程），`MAIN_PROCESS_RUNNING=true`、`FOCUS_HOST=true`、`SECURITY_PROMPT=false`。
- 新版模块加载证据：在视频详情页 `UnitedBizDetailsActivity` 切至「简介」页签后，设备端过滤观察到精确的 `content-desc="导出视频"` 于 `[890,118][985,213]`，紧邻宿主更多操作 `[985,118][1080,213]`；评论页签激活时按设计隐藏入口。故 `MODULE_1000_HOOK_INJECTION_OBSERVED=true`。
- 目标样本 `BV1g1Ufz4EYQ`：通过正常 deep link（`https://www.bilibili.com/video/BV1g1Ufz4EYQ` 与 `bilibili://video/117823468733905?cid=44639127918`）及首页普通入口均可进入 `UnitedBizDetailsActivity`，但在目标页及后续页面状态下未能稳定取得 `toolbar_action_overflow` 与「导出视频」入口（`TARGET_CID_EXPORT_ENTRY_UNSTABLE=true`）；按「勿长时间无效重试」停止重复尝试，未盲点未知控件。
- 因此本轮**未触发导出确认、未经过 SAF、未新建 MP4、未取得「宿主会话」成功标记或新文件分辨率**；取消、多 P、已有缓存只读导出均未执行。复用第 8 轮本机独立匿名对照（ANON `id=32` / 852×480、`FULL_DECODE_RC=0`），未重复测试、不与本轮授权结果混同。
- 边界：未改账号、配置、既有缓存，未开启本地 API，未回退卸载或改源码，未触碰安全确认；设备端临时观察文件即时删除，本机无新建验收文件；`.devhome/video-options-rollback/original-233.apk` 保留，设备模块保持 1000。
- 非敏感分类：`MODULE_1000_HOOK_INJECTION_OBSERVED`、`TARGET_CID_EXPORT_ENTRY_UNSTABLE`、`NO_AUTHORIZED_SESSION_TEST`、`NO_NEW_FILE_CREATED`、`ROLLBACK_BACKUP_RETAINED`、`NO_STATE_OR_SECURITY_CHANGE`。

### 3. 下一步最小必要条件

1. 需主会话/产品侧确认目标短片在 `UnitedBizDetailsActivity` 下导出入口被隐藏或布局不稳定的原因；若需改源码，按既定规则先恢复原 233 安装（保留 `.devhome/video-options-rollback/original-233.apk`）再处理。
2. 提供可稳定显示「导出视频」入口的正常视频详情页路径后，再执行同 CID 授权导出、SAF 新文件、宿主会话标记与分辨率、`ffprobe` 双轨及 `ffmpeg` 完整解码直接退出码验收。

## 第 12 轮：R6 新版安装与四态核对（作业名 `video-options-device`）

### 1. 安装与哈希核对

- 新正式调试 APK：`a72086a3cc63…`，`NEW_APK_HASH_MATCH=true`（240/240 测试、Lint 0/30 由主会话提供，本轮不重跑）。
- 安装前设备为 `1000` / `5cd4b444f204…`；已私有备份已安装 5cd4 APK 至 `.devhome/video-options-rollback/installed-5cd4.apk`（`BACKUP_5CD4_CREATED=true`、`BACKUP_5CD4_HASH_MATCH=true`、目录 700、文件 600）；`original-233.apk` 未触碰且仍匹配基线（`BACKUP_233_HASH_MATCH=true`）。
- 同签名核对 `SIGNER_MATCH_5CD4_VS_NEW=true`；无安全弹窗（`SECURITY_PROMPT_PRESENT=false`）；标准 `adb install -r` 成功（`INSTALL_RESULT=success`，`INSTALL_RC=0`），`INSTALLED_HASH_MATCHES_NEW=true`。仅重启宿主主进程（`MAIN_PROCESS_RUNNING=true`），未操作 `:download`、未用 root、未改配置或卸载。
- 非敏感分类：`INSTALL_SUCCESS`、`NEW_HASH_VERIFIED`、`ROLLBACK_BACKUPS_RETAINED`、`MAIN_PROCESS_RESTARTED`。

### 2. R6 四态核对与问题诊断（设备端过滤 View Hierarchy / 无障碍树）

- 样本：`BV1g1Ufz4EYQ`，正常视频 deep link 进入 `UnitedBizDetailsActivity`；点击视频框中央（540,304）唤出原生控制栏后立即抓取。
- **简介页**：`app:id/gemini_halfscreen_bottom_bg` V、`app:id/gemini_halfscreen_play` V、`app:id/toolbar_action_overflow` V；无障碍树精确 `content-desc="导出视频"` 数量 `EXPORT_EXACT_COUNT=0`。
- **评论页**：`app:id/gemini_halfscreen_bottom_bg` V、`app:id/gemini_halfscreen_play` V、`app:id/toolbar_action_overflow` V；`COMMENT_EXPORT_COUNT=0`。收起/自动隐藏与粉色折叠栏两页均无入口（符合「收起栏不显示」，但展开态也未出现入口）。
- **诊断（可证实）**：点击视频框中央后，`app:id/toolbar_action_play` V 95,0-568,132、`app:id/title_play_icon` V 120,37-191,94、`app:id/title_play` V 200,38-352,94 与 `gemini_halfscreen_play` V 同时可见。按 `VideoExportHook.kt:392-412`，`collapsedTitleShown = isOnScreen(title_play) && effectiveAlpha > MIN_VISIBLE_ALPHA` 为真时 `ExportEntryControl.shouldShow` 判定入口隐藏；因此本版在该宿主上 `title_play` 与播放器控件同时可见导致入口被持续否决，即使原生控制栏已展开。
- 因入口未出现，未盲点未知控件，未触发导出确认/SAF、未新建 MP4、未取得「宿主会话」标记或新文件分辨率；取消、多 P、已有缓存只读导出未执行。已过匿名对照未重跑。
- 边界：未改配置、未启动本地 API、未操作账号凭据或已有缓存；设备端临时观察文件即时删除；新 `a72086a3…` 保留，`original-233.apk` 与 `installed-5cd4.apk` 备份均保留。
- 非敏感分类：`R6_EXPANDED_ENTRY_MISSING_BOTH_TABS`、`COLLAPSED_BAR_NO_ENTRY`、`TITLE_PLAY_VETO_ACTIVE`、`NO_EXPORT_OR_SAF`、`NEW_VERSION_RETAINED`、`NO_CONFIG_OR_ACCOUNT_CHANGE`。

### 3. 下一步最小必要条件

- 需主会话/产品侧修正 `collapsedTitleShown` 判据：在 `gemini_halfscreen_play` / `gemini_halfscreen_bottom_bg` 已展开时，不应仅因 `title_play` 同屏可见而否决入口；修正后重新构建并另行派工执行 R6 四态与授权导出验收。本轮不编辑源码。

## 第 13 轮：R6 修正版安装与四态/导出验收（作业名 `video-options-device`）

### 1. 安装与哈希核对

- 新 APK `5b3fcc0767fd…`（241/241 测试、Lint 0/30 由主会话提供，本轮不重跑）；`NEW_APK_HASH_MATCH=true`。
- 安装前设备为 `a72086a3cc63…`（`DEVICE_HASH_A720=true`），`SIGNER_MATCH_A720_VS_NEW=true`，无安全弹窗；保留 `original-233.apk` 与 `installed-5cd4.apk` 备份，按授权未另备份 a720。
- 标准 `adb install -r` 成功（`INSTALL_RESULT=success`），安装后 `INSTALLED_HASH_MATCHES_NEW=true`；仅重启宿主主进程（`MAIN_PROCESS_RUNNING=true`），未操作 `:download`、未用 root、未改配置或卸载。
- 非敏感分类：`INSTALL_SUCCESS`、`NEW_HASH_VERIFIED`、`ROLLBACK_BACKUPS_RETAINED`、`MAIN_PROCESS_RESTARTED`。

### 2. R6 四态核对与导出验收（阶段结果）

- 样本：`BV1g1Ufz4EYQ`，正常视频 deep link 进入 `UnitedBizDetailsActivity`；点击视频框中央（540,304）唤出原生控制栏并快速抓取。
- **简介 + 展开控制栏（通过）**：无障碍树精确 `content-desc="导出视频"` 唯一命中（`EXPORT_EXACT_COUNT=1`）于 `[890,118][985,213]`，紧邻宿主更多操作 `[985,118][1080,213]` 左侧；View Hierarchy 中 `toolbar_action_overflow` V 853,18-948,113，其前为宿主动作组 `none | V | 758,18-853,113`，未见重复入口。
- **评论 + 展开控制栏（未通过）**：切换至评论页签（`selected=true` 边界 `[270,730][332,775]`）并多次重新唤出控制栏，`gemini_halfscreen_bottom_bg` V、`gemini_halfscreen_play` V、`toolbar_action_overflow` V，但 `COMMENT_EXPORT_COUNT=0`、`COMMENT_FRESH_EXPORT=0`、`COMMENT_RELOAD_EXPORT=0`；View Hierarchy 中 `toolbar_action_overflow` 前无模块 ImageView。
- **自动隐藏 / 粉色折叠栏**：`AUTOHIDE_EXPORT=0`、`COLLAPSED_EXPORT=0`，两页均无入口，符合折叠栏不显示要求；但自动隐藏样本中播放器控件仍为 V（暂停态未触发自动隐藏），故该项仅覆盖折叠栏与静态无入口。
- **诊断日志**：`VideoExport entry state` 过滤计数在所有 logcat 缓冲区均为 0（Vector 标签白名单过滤模块普通日志，缺失不作为状态证据）；View Hierarchy 与无障碍树为本次主证据。
- **导出验收未执行**：评论页入口缺失；简介页再次重载后尝试趁可见点击 `[890,118][985,213]` 时入口计数已为 0，未盲点未知控件，未出现确认菜单。因此无 SAF 新文件、无新 MP4、无「宿主会话」标记或新文件分辨率/完整解码；已过匿名对照未重跑；取消、多 P、缓存只读导出未测。
- 现有证据表明 `5b3fcc…` 解决了第 12 轮 `title_play` 同屏否决问题（简介页可出现唯一入口），但评论页仍被 `ExportEntryControl.shouldShow` 判为不可显示（需主会话/产品侧排查 `playerBelowToolbar` 或 `isOnScreen`/alpha 在评论页布局下的实际取值）。本轮不编辑源码。
- 边界：保留 `original-233.apk` 与 `installed-5cd4.apk`，保留新版 `5b3fcc…`；未改配置、未启动本地 API、未操作凭据或既有缓存；设备端临时观察文件即时删除。
- 非敏感分类：`R6_INTRO_EXPANDED_PASS`、`R6_COMMENT_EXPANDED_FAIL`、`R6_COLLAPSED_NO_ENTRY`、`LOG_STATE_FILTERED_ABSENT`、`NO_EXPORT_OR_SAF`、`NEW_VERSION_RETAINED`、`NO_CONFIG_OR_ACCOUNT_CHANGE`。

### 3. 下一步最小必要条件

- 需主会话/产品侧定位评论页 `shouldShow` 仍为 false 的具体输入（优先 `playerBelowToolbar` / `playerWidgetOnScreen` / `playerAlpha`），修正后重新构建并另派工完成 R6 四态与同 CID 授权导出、完整解码验收。本轮不编辑源码。

## 第 14 轮：R6 延迟绑定修复与四态实测闭环（作业名 `video-options-r6-loop`）

### 1. 定位与代码修正（仅原 R6 入口文件与测试）

- 根因：宿主 `gemini_halfscreen_play` 等播放器控件晚于页面 `MenuService` 创建（临时布尔诊断显示安装初期连续 `bind=0`，约 3.3 秒后才 `bind=1`）；此前 `MAX_INSTALL_ATTEMPTS=40 × 150ms` 与 `MAX_REBIND_ATTEMPTS=3` 会在控件创建前耗尽，且成功后缓存弱引用可能因宿主重建而脱离 decor，导致简介偶尔出现、评论与重载后不稳定。
- 修正：在 `VideoExportHook` 保留原 `OnPreDrawListener` 逐帧同步与复用 Rect、不触发 requestLayout 的轻量判断；新增页面 resumed 期间的 500ms 节流待绑检查（暂停/停止/销毁即移除回调），以及 detached 时 400ms 节流的异步重绑，不再按尝试次数一次性耗尽。保持 `nav_top_bar` 原生工具栏状态与 `video_area/control_container` 播放器控件状态分别判断；仅保留状态变化时的极少量布尔日志（正式代码不含临时 `VectorContext` 诊断）。
- 校验：导出定向 JVM 241/241 通过、assembleDebug 成功、lintDebug 0 错误 30 警告、`git diff --check` 通过。

### 2. 安装与四态实测（Android 15 xagapro，宿主 3.20.4）

- 标准 `adb install -r` 两次均成功，无安全弹窗；仅重启宿主主进程；无 root、未改配置权限、未清数据、未卸载、未登录登出、未触碰凭据或缓存。
- 临时诊断包 `7e14b7ade4e5…` 的布尔证据：点击中心后 `tV=true tS=true tA=true pV=true pS=true pA=true below=true toolbar=true player=true shown=true`；入口点击 `click=1`，确认菜单 `menu=2 shown=true`；自动隐藏 5 秒后 `shown=false`。诊断代码在最终包已移除。
- 最终包 `a65795e94e6a…` 设备哈希一致，快速 `dumpsys activity top` 过滤同一棵树核对：
  - 简介 + 展开控制栏：模块 `android.widget.ImageView` 为 `VFED..C..`（V），局部 `758,18-853,113`，紧邻 `toolbar_action_overflow` `VFED..C..` `853,18-948,113` 左侧；点击入口窗口计数 12→13（确认菜单出现），BACK 取消后 13→12。无重复入口。
  - 评论 + 展开控制栏：同一模块 ImageView 为 `VFED..C..` `758,18-853,113`，紧邻 overflow；点击入口窗口计数 12→13，BACK 取消后关闭。
  - 折叠「继续播放」栏：overflow 仍为 V `853,18-948,113`，模块 ImageView 为 `GFED..C..` `0,0-0,0`（GONE）。
  - 自动隐藏 / 工具栏隐藏：`nav_top_bar` V=I 且模块 ImageView 为 `GFED..C..` `758,18-853,113`（GONE）。
- 未执行下载、SAF 或新 MP4 解码；同 CID 授权下载与画质验收仍待后续独立验收。保留 `original-233.apk` 与 `installed-5cd4.apk`，保留最终新版 `a65795…` 安装。
- 非敏感分类：`R6_LATE_PLAYER_WIDGET_BIND_FIXED`、`R6_INTRO_EXPANDED_PASS`、`R6_COMMENT_EXPANDED_PASS`、`R6_ENTRY_CLICK_MENU_PASS`、`R6_COLLAPSED_NO_ENTRY`、`R6_AUTOHIDE_NO_ENTRY`、`DIAGNOSTICS_REMOVED`、`NO_EXPORT_OR_SAF`、`NEW_VERSION_RETAINED`、`NO_CONFIG_OR_ACCOUNT_CHANGE`。

## 第 15 轮：正式版 R2 授权直下与逐帧解码验收（作业名 `video-options-r2-final`）

### 1. 范围与边界

- 沿用已安装 `a65795e94e6a…`（`INSTALLED_HASH_MATCHES_FINAL=true`），保留 `original-233.apk` 与 `installed-5cd4.apk` 两份备份；未安装、未改源码/设备设置/现有文件、未回退。
- 公开样本 `BV1g1Ufz4EYQ`（同第 8 轮匿名样本，普通单 P）；仅使用第 14 轮已验证的入口点击方式：唤出原生控制栏 → 导出视频 → 下载当前分 P → 确定 → SAF 新建本轮唯一命名文件 → 后台路径读取官方结果。
- 设备端只输出布尔标志、固定标签计数与几何；未接触或输出账号资料、凭据、私人文件名、截图、原始日志、签名 URL 或原始响应；未启动本地 API、未改登录态或安全设置、未触碰已有缓存。

### 2. 官方成功来源与画质证据

- 后台结果通知的脱敏布尔计数：`导出完成=1`、`宿主会话=1`、`1080P=1`、`H.264=1`、`公开来源=0`。因此本次成功命中授权来源，未计为匿名回退。
- 仅本次新文件 `12,254,990` B，与授权选轨结果一致；无覆盖已有文件。

### 3. 主机逐帧解码（直接退出码，无管道）

- `ffprobe -v error -show_entries stream=codec_name,width,height,duration`：H.264 `1920×1080` `31.066300` s；AAC `31.068299` s；`FFPROBE_RC=0`。
- `ffmpeg -v error -xerror -i "$file" -map 0:v:0 -map 0:a:0 -f null -`：`FULL_DECODE_RC=0`。
- 已清除本轮全部新测试文件（`TEST_FILES_REMAINING=false`）及设备端临时观察文件；已过匿名对照未重复。

### 4. 非敏感分类与限制

- 分类：`R2_HOST_SESSION_SOURCE_CONFIRMED`、`R2_1080P_H264_AAC_FULL_DECODE_PASS`、`FFPROBE_RC_0`、`FULL_DECODE_RC_0`、`NO_OVERWRITE`、`TEST_FILES_CLEANED`、`NEW_VERSION_AND_BACKUPS_RETAINED`、`NO_CONFIG_OR_ACCOUNT_CHANGE`。
- 限制：仅覆盖普通公开单 P、Android 15 xagapro、宿主 3.20.4 与当前宿主会话；取消、多 P、已有缓存只读导出与失效登录仍未在本轮执行。

## 第 16 轮：R7「导出视频」首层弹窗实机核对（作业名 `video-options-r7-dialog`）

### 1. 安装与边界

- 安装前设备为 `a65795e94e6a…`；本地与待装 APK 哈希一致 `86861e084b08…`（`NEW_APK_HASH_MATCH=true`），`versionCode=1000`，同签名。标准 `adb install -r` 成功（`INSTALL_RC=0`），无安全弹窗，未使用 root；`INSTALLED_HASH_MATCHES_NEW=true`。仅重启宿主主进程，保留 `original-233.apk` 与 `installed-5cd4.apk`，保留新版 `86861e…`。
- 未改源码、未重编、未改配置/权限/登录态、未清数据、未卸载；未提交下载、SAF 保存或缓存导出；未接触凭据、私人数据或既有缓存。

### 2. 首层弹窗结构与几何（脱敏 UI 层级，公开视频详情页）

- 圆角居中对话框容器 `[54,972][1025,1587]`（971×615，左右边距 54/55，居中；24dp 圆角背景与裁剪轮廓）。
- 标题「导出视频」`[81,990][998,1112]`。
- 两项整行可点击且可聚焦：
  - 行 1 `[81,1112][998,1282]`（`clickable=true`，`focusable=true`，组合无障碍标签）：图标框/ImageView `[104,1150][198,1244]`；上行标题 `[231,1144][975,1198]`、下行说明 `[231,1198][975,1249]`。
  - 分隔线 `[104,1282][975,1284]`。
  - 行 2 `[81,1284][998,1454]`（`clickable=true`，`focusable=true`）：图标框/ImageView `[104,1322][198,1416]`；上行标题 `[231,1316][975,1370]`、下行说明 `[231,1370][975,1421]`。
  - 分隔线 `[104,1454][975,1456]`。
- 居中取消 `[81,1456][998,1569]`（`clickable=true`，`focusable=true`，水平中心 539.5 ≈ 屏宽中心 540）。
- 正常截屏可用；仅严格裁至对话框矩形保存 `research/export-dialog.png`（971×615），不含账号背景或页面内容；原始全屏截屏与设备临时文件即时删除，未向模型输出截图或原始文本。

### 3. 三条分支核对（均取消/关闭，无副作用）

- 点「取消」：弹窗关闭（`CANCEL_CLOSED=1`）。
- 点「下载当前分 P」：进入直接下载确认（固定确认文案计数=1、确定=1、取消=1），BACK 取消后关闭；`MP4_COUNT=0`、未触发 SAF。
- 点「导出已有缓存」：进入对应只读分支（无缓存提示计数=1），BACK 关闭；无缓存写入或文件产生。

### 4. 非敏感分类与限制

- 分类：`R7_DIALOG_ROUNDED_CENTERED`、`R7_TWO_ICONS_AND_TWO_LINE_ROWS`、`R7_FULL_ROW_CLICKABLE`、`R7_CENTERED_CANCEL`、`R7_CANCEL_BRANCH_PASS`、`R7_DIRECT_CONFIRM_CANCEL_PASS`、`R7_CACHE_BRANCH_CLOSE_PASS`、`DIALOG_CROP_SAVED`、`NO_DOWNLOAD_OR_SAF`、`NEW_VERSION_RETAINED`、`NO_CONFIG_OR_ACCOUNT_CHANGE`。
- 限制：本轮仅公开视频单 P 的首次弹窗与三分支取消；不同字体缩放、深色主题、横屏与小屏未覆盖；视觉主观评估留待人工查看 `research/export-dialog.png`。

## 提交与归档审阅

human-required，已满足。登录态复用涉及账号边界。用户确认功能可用，审阅弹窗实机效果和验证范围后明确同意提交归档当前进度。没有批准发布或推送。

- R1、R3、R4、R5 以实现审查、导出定向测试、单 P 实机下载及缓存分支验证为依据。多 P、实际下载中取消、切换或失效登录、已有缓存完整导出未在本轮实机复测。保留这些限制，不把早期归档或测试替代品作为本轮设备实测。
- R2 见第 8、15 轮。匿名对照为独立客户端，宿主会话为 a65795e94e6a，两个样本均完成逐帧解码。R6 见第 14 轮，R7 见第 16 轮。最终 86861e084b08 版验证了菜单和分支，未重新下载。
- 最终构建成功，导出 JVM 241/241，Lint 0 错误、30 警告，git diff --check 通过。仅在 Android 15 国际版 3.20.4 验证，未覆盖横屏、小屏、深色和不同字体缩放。保留手机新版，备份与构建产物仅存本地。
