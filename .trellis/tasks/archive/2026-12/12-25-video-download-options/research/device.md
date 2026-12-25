# 设备端只读核实记录

- 作业名：`video-options-device`
- 范围：Android 15 xagapro 上国际版 `com.bilibili.app.in` 3.20.4 当前已登录会话对普通公开视频下载的可用性；仅限已有授权功能与只读观察。
- 约束执行：只在设备内使用现有登录态；未取出或显示 Cookie/token，未读凭据库，未暴露身份、设备标识、原始日志或截图；设备端过滤仅返回布尔状态、画质与非敏感错误分类。未更改登录、权限、配置、缓存，未提交下载，未写入设备，未外传数据，未改产品、切任务、提交或再委派。仅新增本文件，保留并行改动。

## 验证条件

- 设备在线且为 Android 15（`ANDROID_MAJOR=15`）。
- 宿主已安装：`HOST_INSTALLED=true`，`HOST_VERSION=3.20.4`，`HOST_VERSION_CODE=8230800`。
- 模块已安装：`MODULE_INSTALLED=true`（仅确认包存在，未判定 Xposed 启用或 hook 生效）。
- 宿主进程与前台状态：`HOST_PROCESS=absent`，`HOST_FOREGROUND=false`。
- Android 账户管理器中无 Bilibili 账户类型：`BILIBILI_ACCOUNT_TYPE_PRESENT=false`；这不代表应用内无会话，也不代表有会话。

## 可证实的结论

1. 指定的 Android 15 设备与 3.20.4 / 8230800 宿主包均可用，模块包也在设备上。
2. 观察时宿主未运行、未处于前台，设备上没有可直接观察的宿主登录态或下载界面。
3. 宿主登录会话不在 Android 账户管理器中；按授权边界未检查应用内凭据存储，因此会话存在性与有效性未获证实。
4. 本次未发起任何 playurl 请求、未提交下载、未读取媒体字节，未观察到任何画质值或媒体下载结果。
5. 非敏感错误分类：`HOST_NOT_RUNNING`（观察时宿主未运行）；`SESSION_CHECK_NOT_PERMITTED_READ_ONLY`（会话核查需要读取凭据库或启动并操作宿主界面，超出本次只读边界）；`NO_DOWNLOAD_ATTEMPT`（禁止提交下载）。

## 仍未知

- 当前应用内登录会话是否存在、是否有效，及其是否影响普通公开视频的画质与媒体获取。
- 宿主内已有授权下载入口在当前会话下对未缓存普通公开视频分 P 是否可用。
- 会话请求或宿主下载返回的实际画质、CDN 获取成功率，以及失败时的非敏感错误分类（鉴权失效、权限受限、网络/重定向拒绝等均无法区分）。
- 与匿名公开接口基线在同一分 P、同一画质下的对照结果。

## 后续最小验证（须另行明确授权）

1. 以普通方式启动宿主并仅做只读界面观察（设备端过滤输出，只回传布尔状态；不读取、不显示身份或原始界面文本），确认是否存在已登录指示与宿主下载入口；不点击任何会创建缓存、提交下载或更改配置的控件。
2. 若需判断会话下载可用性，另行授权后在同一普通公开投稿、同一 CID 上执行单次宿主已有授权下载或既有模块直下路径，仅回传布尔成功状态、实得画质与非敏感错误分类；不导出 Cookie/token、不转发凭据到 CDN、不绕过访问限制。
3. 与匿名公开接口基线对照，记录是否出现登录态带来的画质或可用性差异；无差异证据时不承诺画质提升。
4. 涉及缓存创建、导出或清理的验证按任务范围另行确认，不在本设备只读作业内执行。

## 第二轮：第一步执行（扩展授权，仅浏览与只读观察）

- 作业名：`video-options-device`
- 扩展授权：允许正常启动国际版、导航查看登录指示及普通公开投稿下载入口和可选画质；允许正常浏览产生的应用运行状态变动。沿用脱敏与账号边界：只返回设备端过滤的非身份信息，不取出凭据或原始界面资料，不提交缓存或下载、不改变配置。
- 执行方式：正常发起宿主启动与 MAIN/LAUNCHER 启动；观察使用设备端临时无障碍转储，仅在设备端做关键词布尔过滤并立即删除临时文件，未外传原始界面资料。未读取凭据库，未输出身份、设备标识、原始日志或截图。

### 可证实

1. 宿主已正常启动并保持运行：`HOST_LAUNCH_REQUESTED=true`、`HOST_PROCESS=running`、`FOCUSED_APP_HOST=true`、`HOST_WINDOW_REFS=5`。
2. 当前最上层焦点窗口不是宿主：`FOCUS_HOST=false`、`FOCUS_IME=true`；设备端过滤后的界面转储不含宿主资源标识（`HOST_RES_ID=false`），且不含非空文本属性（`NONEMPTY_TEXT_ATTR=false`），说明该转储不代表宿主界面。
3. 在该转储中，登录/退出/下载/我的/首页/搜索/画质相关布尔项均为 `false`；由于转储目标不是宿主，这些 `false` 不能作为宿主未登录或没有下载入口的证据。
4. 未提交缓存或下载，未改变配置、登录或权限；未观察到任何画质值。

### 仍未知

- 当前应用内登录会话是否存在与有效（无法安全判断）。
- 宿主内普通公开投稿的下载入口与可选画质（无法安全判断）。
- 会话对普通公开视频下载可用性、实得画质与失败分类（未测试）。

### 非敏感错误分类

- `TOP_WINDOW_NOT_HOST`：宿主已运行但最上层可观察窗口不是宿主界面，设备端过滤无法取得宿主界面文本。
- `UI_DUMP_TARGET_NOT_HOST`：无障碍转储不含宿主资源标识与非空文本，不能用于登录或下载入口判定。
- `SESSION_NOT_DETERMINED`：未登录与无法安全判断未能区分；本轮结论为无法安全判断。
- `NO_DOWNLOAD_ATTEMPT`：未提交缓存或下载。

### 后续最小验证（须另行明确授权）

1. 先消除遮挡宿主的最上层非宿主窗口（由用户确认其性质与处理方式），再确认 `FOCUS_HOST=true` 且转储含宿主资源标识与非空文本。
2. 在宿主界面仅做只读布尔观察：登录指示（登录/退出登录存在性）、普通公开投稿下载入口可见性、可选画质标签；不点击任何提交缓存或下载、不改变配置的控件。
3. 如需会话下载结论，按首轮第 2–3 项另行授权后执行单次授权下载或既有模块直下路径，仅回传布尔成功状态、实得画质与非敏感错误分类；不导出 Cookie/token、不转发凭据、不绕过访问限制。

## 第三轮：收起输入法 / 唤醒 / 返回 / 重开宿主后复测（停止点）

- 作业名：`video-options-device`
- 授权：原会话原范围，允许正常收起输入法、按返回、唤醒并按项目既有授权正常解锁测试设备、重新打开宿主；不得丢弃用户编辑或处理其他敏感确认；仅脱敏只读观察，保持此前隐私限制；主机 `/tmp` 已满，未使用主机 `/tmp`。

### 可证实

1. 设备最初处于 `WAKEFULNESS=Dozing`，已按授权唤醒至 `WAKEFULNESS=Awake`；`KEYGUARD_SHOWING=false`，因此未输入解锁密码、未触碰任何敏感确认。
2. 已正常按返回键并重新发起宿主 MAIN/LAUNCHER 启动；宿主仍在运行（`HOST_PROCESS=running`、`FOCUSED_APP_HOST=true`、宿主窗口引用存在）。
3. 复测后最上层焦点仍非宿主（`FOCUS_HOST=false`）；设备端过滤后的界面转储仍为 SystemUI 资源（`RES_SYSTEMUI=true`），不含宿主资源标识（`RES_HOST=false`），且无非空文本属性（`NONEMPTY_TEXT=false`），仍不代表宿主界面。
4. 对宿主 activity 的 `dumpsys activity top` 仅做设备端关键词布尔过滤：登录、退出登录、下载、Download、Log in、Sign in、我的、1080P/720P/480P/360P/4K、画质、高清均为 `false`；`Profile` 子串命中但无法归类为界面文本或登录指示，不据此推断登录态。
5. 未提交缓存或下载，未改变配置、登录或权限；未观察到任何画质值。

### 结论与停止原因

仍无法安全判断当前已登录会话、普通公开投稿下载入口与可选画质；按授权要求停止，不再尝试其他系统窗口操作，也不点击任何未确认控件。

### 非敏感错误分类

- `TOP_WINDOW_NOT_HOST`、`UI_DUMP_TARGET_NOT_HOST`、`SESSION_NOT_DETERMINED`（无法安全判断，非"未登录"结论）、`NO_DOWNLOAD_ATTEMPT`、`NO_SENSITIVE_CONFIRMATION_HANDLED`。

### 边界说明

仅更新本文件；未取出凭据、Cookie/token，未输出身份、设备标识、原始日志或截图，未外传原始界面资料（界面转储仅在设备端过滤并即时删除临时文件），保留首轮与第二轮证据及并行改动。

## 第四轮：切换本机离线 OCR 与窗口层级诊断（停止点）

- 作业名：`video-options-device`
- 授权：切换方法，停止重复 UI dump；允许执行端通过 `adb exec-out screencap` 在本机离线 OCR 或本机图像识别/窗口层级诊断，只向模型和报告给出脱敏的非身份布尔结果、画质及通用控件位置；不上传截图、不输出个人资料；可正常导航、收起系统面板、查看普通投稿缓存选择界面；不提交下载、不触碰凭据、不改配置；不安装工具，清理仅本次产生的临时文件；仅更新本文件。

### 可证实

1. 本机离线识别能力可用：`tesseract=true` 且具备 `chi_sim`、`eng` 语言包；`PIL`/`numpy` 可用。未安装任何工具。
2. 窗口层级诊断显示宿主进程仍在运行且宿主窗口存在，但最上层应用窗口为桌面（`TOP_APP_VISIBLE=launcher`），宿主窗口位于其下；宿主 activity 未处于 resumed（`HOST_STATE_RESUMED=false`），尽管 `FOCUSED_APP_HOST=true`。
3. 正常导航尝试（返回、收起系统面板、Home 后重新以 MAIN/LAUNCHER 与宿主组件重新打开、带 NEW_TASK 标志重开）后，最上层应用窗口仍为桌面，宿主未取得可见前台。
4. 对多次本机离线截图的 OCR 仅做白名单类别布尔过滤：登录/退出登录、下载/缓存、画质标签与画质值、通用导航与对话框关键词均为 `false`；未输出任何原始 OCR 文本或身份信息，故未获得通用控件位置或画质值。
5. 本次产生的本机临时帧文件已全部删除（`REMAINING_TEMP_FRAMES=0`）；未提交缓存或下载，未触碰凭据，未改变配置。

### 结论与停止原因

本机离线 OCR 能力具备，但宿主始终被桌面窗口覆盖、未取得可观察的前台界面，因而无法取得登录指示、普通投稿缓存选择界面、下载入口或可选画质的有效证据；按授权简报后结束，不再尝试需要额外系统状态改动或任意坐标点击的操作。

### 非敏感错误分类

- `LOCAL_OCR_AVAILABLE`、`HOST_WINDOW_OBSCURED_BY_LAUNCHER`、`NO_VALID_HOST_UI_EVIDENCE`、`SESSION_NOT_DETERMINED`（无法安全判断，非"未登录"结论）、`NO_DOWNLOAD_ATTEMPT`、`NO_CREDENTIAL_OR_CONFIG_CHANGE`。

### 通用控件位置

无（未观察到宿主界面，未输出任何身份或原始界面资料）。

## 第五轮：锁屏/前台定向排查与分层验证（继续方案 4）

- 作业名：`video-options-device`
- 授权：继续方案 4；执行端可接触本人账号、Master 不接触；只用现有正常功能，允许普通浏览和播放，设备端或本机离线过滤；不提取/导出/展示凭据、不跨域传递账号信息、不绕过访问控制、不输出原始身份与截图；不改产品、不切任务、不提交、不派工；不提交宿主缓存、改配置、登录登出、安装或注入、访问凭据存储；不操作其他私人应用或确认敏感弹窗；`/tmp` 仅用独立小临时目录并清理。
- 参考本仓记录：`.trellis/tasks/archive/2026-12/12-09-video-export-download/research/ui-feedback-2026-12-11.md:43` 记录宿主窗口无法被 `screencap` 捕获（截图为空白）；`.trellis/tasks/archive/2026-12/12-09-video-export-download/research/entry-runtime.md:84` 与 `11-27-rebrand-bbzq-to-mikufans/research/rebrand-verification.md:24` 记录 xagapro 唤醒解锁流程；`.trellis/spec/trellis-plus/development.md:52` 给出既有解锁步骤。

### A. 锁屏 / 前台 / 多显示器排查（可证实）

1. 单显示器（`DISPLAY_ENTRIES=1`）、当前用户为机主用户 0（`CURRENT_USER_CLASS=owner_0`）、`WAKEFULNESS=Awake`、屏幕点亮（`IDLE_SCREEN_ON=true`）、`HOLDING_DISPLAY_BLOCKER=true`，非 doze；锁屏状态为 `KEYGUARD_TRUE_MARKER_NOT_OBSERVED`（第三轮 `KEYGUARD_CHECK_PRESENT=false`，第五轮 `dumpsys windowpolicy` / `dumpsys keyguard` 未返回锁屏显示字段；这是「未观察到锁屏显示为真标记」，不是对 `KEYGUARD_SHOWING=false` 的肯定证明）。本轮没有出现锁屏交互，也未输入测试密码。
2. 宿主进程与窗口存在，常规导航后取得可观察前台：`TOP_RESUMED_HOST=true`、`FOCUSED_APP_HOST=true`，无障碍树含宿主资源标识（`HOST_RES=true`）与 44 个非空文本节点；未重复上轮无效的返回/收起面板开关操作。
3. 前几轮「最上层非宿主」与截图空白与 SystemUI/桌面窗口叠加、宿主窗口禁止 `screencap` 捕获以及宿主未取得可观察前台一致；锁屏密码阻塞未获证据支持，但也不能由缺失字段严格排除。本轮未对锁屏做额外改动，也未输入测试密码。

### B. 原生登录指示（可证实 / 限制）

- 首页、个人页、宿主设置、账号页与下载设置页均通过设备端白名单布尔过滤观察：出现 `HOME`、`PROFILE`、`VIP`、`CACHE`、`ACCOUNT`、`DOWNLOAD` 等条目，未见「登录 / Log in / Sign in」提示，也未见显式「退出登录 / Log out」标签。
- 结论：`LOGIN_INDICATOR_CONSISTENT_WITH_LOGGED_IN`（界面表现与已登录一致），但未以显式退出登录项严格证明会话有效；未读取凭据或账号资料。

### C. 宿主内置网页登录态（未知）

- 向宿主发送 `https://www.bilibili.com/video/BV1MW411H79p` 与 `https://m.bilibili.com/video/BV1MW411H79p` 均被宿主路由到原生视频/播放 activity（`HOST_ACTIVITY_CLASS=video_or_player`），未进入内置网页；本设备宿主包中未解析出 `MWebActivity`，故未取得内置网页是否显示同一登录态的证据（`WEBVIEW_LOGIN_STATE_NOT_VERIFIED`）。

### D. 同一公开视频原生与网页可选画质（未知 / 部分观察）

- 原生视频页上仅观察到数字令牌 `360`，未见 480/720/1080/4K 或「画质/清晰度」标签；无法仅凭该数字确认其为画质档位（`NATIVE_QUALITY_TOKENS_INCOMPLETE`）。
- 网页画质未取得（`WEB_QUALITY_NOT_VERIFIED`）。可选画质不等于下载成功，本轮未据此推断任何下载结果。

### E. 授权直下能力（未知）

- 当前视频页无障碍树未观察到模块导出入口（`content-desc`「导出视频」等，`DIRECT_DOWNLOAD_ENTRY_NOT_OBSERVED`）；宿主设置内存在下载设置页，但未触发下载、未提交缓存、未创建或写入文件（`NO_DOWNLOAD_ATTEMPT`）。
- 未执行单次临时下载验证：本轮未发现无需创建文件/未触碰凭据即可完成的宿主内公开授权下载测试入口。

### F. 其他已授权设备对照

- 仅 xagapro 与 Android 11 开发板在线，二者均安装宿主 3.20.4；开发板宿主进程未运行且不在前台（`BOARD_HOST_PROCESS=absent`），未启动以避免额外状态变动，未取得同版已登录对照。

### 通用控件位置（1080×2460，仅通用类别）

- 底部首页标签 `[0,2347][360,2460]`；底部我的标签 `[720,2347][1080,2460]`；个人页设置入口 `[144,1065][210,1114]`；宿主设置账号行 `[28,298][180,354]`；宿主设置下载行 `[28,1584][180,1640]`；数字令牌 `360` 节点 `[500,2169][986,2209]`（打开前）与 `[171,1842][264,1880]`（通用控件点击后）。未输出任何身份或原始界面文本。

### 非敏感错误分类

`SINGLE_DISPLAY_OWNER_USER_AWAKE`、`KEYGUARD_TRUE_MARKER_NOT_OBSERVED`（校正：非肯定 false）、`HOST_FOREGROUND_ACCESSIBLE`、`HOST_WINDOW_SECURE_SCREENCAP_BLANK`、`LOGIN_INDICATOR_CONSISTENT_WITH_LOGGED_IN`、`WEBVIEW_LOGIN_STATE_NOT_VERIFIED`、`NATIVE_QUALITY_TOKENS_INCOMPLETE`、`WEB_QUALITY_NOT_VERIFIED`、`DIRECT_DOWNLOAD_ENTRY_NOT_OBSERVED`、`NO_DOWNLOAD_ATTEMPT`、`NO_CREDENTIAL_OR_CONFIG_CHANGE`。

### 边界与清理

所有界面诊断仅在设备端过滤并即时删除临时文件；本机本轮未产生临时文件；未输出凭据、身份或截图到模型与回复；未提交宿主缓存、未改配置、未登录登出、未安装或注入、未访问凭据存储、未确认敏感弹窗、未操作其他私人应用；仅追加本文件，保留既有证据与并行改动。

## 第六轮：正常内置网页入口的实际登录信号（接续方案 4，收尾）

- 作业名：`video-options-device`
- 授权：沿用原配置与边界；阅读 `research/session.md` 第 5 节（静态证实宿主在登录/刷新/切换时把原生 `CookieInfo` 同步至系统 WebView 与 `BiliWebView` 两套 Cookie 管理器，退出时清理；`MWebActivity` 无下载类 JSBridge）；勿再直接用视频 deep link 作网页入口；参考归档关系页 `MWebActivity` 记录，走宿主正常 UI（帮助中心、会员中心、账号安全首页或官方非视频网页）只读观察是否进入 WebView、是否存在明确服务端已登录信号；不以单纯无登录按钮推断，不进私人内容，不点交易/安全操作；仅脱敏布尔值与画质，不导出身份凭据、不绕过路由或访问控制；只追加本文件并校正第五轮锁屏布尔表述矛盾。

### 第五轮锁屏布尔校正

- 第五轮 A.1 的 `KEYGUARD_SHOWING=false` 与第三轮 `KEYGUARD_CHECK_PRESENT=false` 存在「过度肯定」矛盾：实际设备未返回锁屏显示字段，只能记为 `KEYGUARD_TRUE_MARKER_NOT_OBSERVED`，不能作为肯定 `false` 的证明；第五轮分类表同步校正。事实不变：未出现锁屏交互、未输入测试密码、未对锁屏做额外改动，锁屏密码阻塞未获证据支持但也不能由缺失字段严格排除。

### 正常入口逐层结果（可证实）

1. **帮助中心（个人页「帮助」）**：进入内置网页容器（`HOST_ACTIVITY_CLASS=webview`、`:web` 进程 `HOST_WEB_PROCESS=true`、`TREE_WEBVIEW=true`、`WEBVIEW_MENTIONS=2`），加载后无障碍树有 163 个非空文本节点（`WEBVIEW_ENTERED_VIA_NORMAL_HELP=true`）。
   - 明确服务端已登录信号：`EXPLICIT_WEBVIEW_LOGIN_SIGNAL=false`。`已登录 / Logged in`、`退出登录 / Log out / Sign out` 均未出现；`登录` 命中 5 处均为 `clickable="false"` 且位于正文区 `[33,1325][1046,1706]`、`[33,1477][1046,1857]` 或零尺寸节点，属帮助文章内容而非登录按钮；`账号 / 会员 / 绑定 / 头像` 命中同样仅见正文或零尺寸节点，无账户页头正信号。按边界**不以无登录按钮推断已登录**，故网页实际登录态仍为未知（`WEBVIEW_LOGIN_STATE_NOT_VERIFIED`）。
2. **会员中心（个人页「会员」）**：进入原生 activity（`HOST_ACTIVITY_CLASS=other_host`、`TREE_WEBVIEW=false`），未进入 WebView，无网页登录信号。
3. **账号安全首页**：宿主设置「账号」页可见 `ACCOUNT=true`，但未见「安全 / 账号安全 / 密码 / 设备 / 手机 / 实名 / 隐私」标签；为避免盲点未标注行或触发安全操作，未继续点击（`ACCOUNT_SECURITY_ENTRY_NOT_REACHED_SAFELY`）。
4. **官方非视频网页（设置隐私/协议行）**：进入原生页（`HOST_ACTIVITY_CLASS=other_host`、`TREE_WEBVIEW=false`）；`登录` 节点 `[28,896][256,952]` 为 `clickable="false"` 描述文字，非登录按钮；无网页登录信号。
5. **原生全屏画质菜单**：本轮从首页通用列表项进入的是非视频 activity，未在无 deep link 且非盲点的条件下到达公开视频播放器与全屏画质菜单（`NATIVE_QUALITY_MENU_NOT_VERIFIED`）；网页画质同样未取得（`WEB_QUALITY_NOT_VERIFIED`）。可选画质不等于下载成功。
6. **授权直下**：本轮未观察到模块导出入口，未提交下载或缓存、未创建文件（`NO_DOWNLOAD_ATTEMPT`）。

### 非敏感分类

`WEBVIEW_ENTERED_VIA_NORMAL_HELP=true`、`EXPLICIT_WEBVIEW_LOGIN_SIGNAL=false`、`WEBVIEW_LOGIN_STATE_NOT_VERIFIED`、`ACCOUNT_SECURITY_ENTRY_NOT_REACHED_SAFELY`、`NATIVE_QUALITY_MENU_NOT_VERIFIED`、`WEB_QUALITY_NOT_VERIFIED`、`NO_DOWNLOAD_ATTEMPT`、`NO_CREDENTIAL_OR_CONFIG_CHANGE`。

### 下一步最小必要条件（收尾）

1. 由用户指明或手动打开一个**宿主正常 UI 中确会渲染账户页头/退出登录项的官方网页入口**（如账号安全首页或会员中心网页），再以设备端过滤只读记录是否进入 WebView 及是否出现明确服务端已登录信号；不读 Cookie、不推断无登录按钮为已登录。
2. 由用户手动打开同一普通公开投稿并进入全屏播放器画质菜单，再以设备端过滤只读记录画质标签；若网页播放器可达，再对照网页标注画质。
3. 如需下载结论，另行明确授权单次不传出凭据的宿主内授权下载测试；在此之前路线 4 保持阻塞/暂缓，不以网页自动同步的静态结论或可选画质替代下载成功证据。

### 边界与清理

仅追加本文件并校正第五轮锁屏布尔；未使用视频 deep link 作网页入口；未输出凭据、Cookie、身份或截图到模型与回复；未改配置、未提交缓存或下载、未登录登出、未安装或注入、未访问凭据存储、未确认敏感弹窗、未操作其他私人应用；设备端临时文件即时删除，本机本轮无临时文件。
