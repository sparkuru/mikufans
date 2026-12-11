# 宿主界面入口点：3.20.4 普通播放页「更多」菜单与缓存入口

- **Query**：普通播放页 `com.bilibili.ship.theseus.detail.UnitedBizDetailsActivity` 的「更多操作」溢出菜单由谁构建、如何最小侵入加入「下载当前视频」、同一时刻如何拿到 BV／CID／分 P／标题；既有缓存入口是否可作「导出缓存」入口；宿主轻量 UI 通道；可复用的模块工具。
- **Scope**：internal（目标 APK 静态只读）+ 引用既有实机证据
- **Date**：2026-12-10
- **输入**：`archive/apks/bilibili-international-3.20.4/base.apk`，SHA-256 `2e4726395b401fb3df72715aed1f13cb60b8674582b320b6ac6e7c5d2fc28aba`。全部方法/字段名、偏移均为未压缩 DEX 成员内偏移，工具为 `.devhome/android-sdk/build-tools/37.0.0/dexdump -d -n`；辅助反编译为 jadx 1.5.3（文本是工具推断，语义以 DEX 指令为准）。
- **DEX 校验和**（本次引用）：`classes7.dex` `1a72016f…d2ef23`，`classes8.dex` `d3a5aea7…979a1c`，`classes9.dex` `34f26910…6ef6f18`，`classes13.dex` `4b3be09b…67bb47`，`classes17.dex` `78d340fe…0f378`，`classes18.dex` `e3cd489f…8877`，`classes19.dex` `5d378120…dc0e`，`classes22.dex` `af8c147e…4a39b`，`classes27.dex` `b67c7e4d…2e0c57`，`classes28.dex` `2ad821b3…975d6`。

---

## 0. 结论速览

| 问题 | 结论 | 证据等级 |
| --- | --- | --- |
| 1. 溢出菜单由谁构建 | 由独立页工具栏的 `com.bilibili.ship.theseus.united.page.toolbar.MenuService` 构建，**数据驱动**：先向宿主自己的 `PlayerMoss.executePlayHalfChannels` 取 `PlayHalfChannelsReply.getGroupsList()`（`playershared.SettingGroup` / `SettingItem`），再逐条映射为 `RunningUIComponent` 列表，最后放进 `VideoSettingDialog` 或 `VideoCenterComponentDialog` 的 RecyclerView。不是「资源 id + 监听」的枚举列表。 | 已验证（静态） |
| 2. 最小侵入 | 宿主菜单所有构建方法都是 `private final`，没有公开的“追加条目”API。候选见第 2 节：① hook 两个对话框构造器改 `List` 参数；② hook 私有 `MenuService.q0(Continuation)` 改返回列表；③ hook 私有 `MenuService.Z0(SettingItem, VideoSettingType)` 逐条替换；④ hook 溢出点击 `MenuService.W0(Continuation)` 另建自己的入口。风险见该节表格。 | 已验证签名；侵入性为分析结论 |
| 3. 同一时刻拿身份 | `MenuService` 自身持有 `archiveRepository`（`united/page/view/a`）：`a()=aid`、`c()=bvid`、`d()=cid`、`f()=title`；`h` 字段为 `playingEpisodeRepository`（分集/分 P 数据）；`ViewReply.getSupplement()` 的 `Any` 按 `ViewUgcAny.getPagesList()`/`common.Page.getCid()/getPart()` 结构可解出分 P（载荷类型为推断）。菜单建列表本身就是用 `archiveRepository.a()/d()` 组请求，因此时机完全一致。 | 已验证（静态） |
| 4. 缓存入口 | 列表页 `VideoDownloadListActivity` 只是壳，装载 `tv.danmaku.bili.ui.offline.OfflineHomeFragment`；条目模型 `ss1/d`（OfflineInfo）与详情 Activity 只带 `video_id`/`video_title`。真正稳的 BV／CID／分 P 来源是宿主缓存库：`videodownloader.db.DownloadDatabase.c(): gu2.b`（DAO）与 `gu2.d`（`download_entry`）→ `videodownloader.model.VideoDownloadEntry`（`getAvid/getBvid/getCid`）。详情页「缓存」面板参数 `i22.y` 也带 aid/bvid/title/currentCid。 | 已验证（静态）；运行时与既有 `cache-runtime.md` 一致 |
| 5. 轻量 UI | `android.widget.Toast`；宿主 `com.bilibili.app.comm.list.widget.dialog.LoadingDialog`（`BaseDialogFragment`，`a(String,boolean,boolean)` / `b(String)`）；`com.bilibili.app.comm.supermenu.share.v2.ShareLoadingDialog`（`DialogFragment`，`show(FragmentManager,String)`）；`androidx.appcompat.app.AlertDialog`（宿主 Activity 是 AppCompatActivity）。未找到统一的 Bili Toast 帮助类。 | 已验证（静态） |
| 6. 模块可复用 | 已有：`SkipVideoAdHook` 的 `env.hostContext` + Toast、`decorView` 覆盖层与 `runOnUiThread`；`FreeCopyHook` 的宿主主题 `AlertDialog`；`Reflect.kt` 反射工具；`DownloadThreadHook`（`:download` 进程）。**没有**菜单注入工具或通用对话框组件。 | 已验证（源码） |

---

## 1. 「更多操作」溢出菜单的构建（问题 1）

### 1.1 已验证：入口视图与点击安装

- `com.bilibili.ship.theseus.united.page.toolbar.ToolbarRepository$a` 是工具栏视图持有者，字段含
  `TintToolbar toolbar`、`View shadow`、`LinearLayout containerLeft`、`LinearLayout containerRight`、
  `ImageView actionOverflow`、`LinearLayout actionPlayLayout`、`TextView actionPlay`、`ImageView actionPlayIcon`、`TextView actionReplay`
  （classes19）。`actionOverflow` 就是页面右上角「更多」图标。
- 点击回调安装点：`ToolbarRepository.D(sf3.a<gf3.s>, kotlin.coroutines.c): Object`（classes19，方法起始偏移 `0x41d1e4`，`public final`，suspend）。`sf3.a` 即 Kotlin `Function0`；实现把回调写入 `overflowClick` 字段，并包在 `SuspendingOr`（保持点击期间可观察状态，见 `ToolbarRepository$keepOverflowClick$1`、`ToolbarRepository.overflowSuppressed`）。
- `ToolbarRepository.enforceViews$2` 在拿到 `ToolbarRepository$a` 后调用该安装方法（jadx: `sf3.a aVar = toolbarRepository.overflowClick;`），即“每绑定一次工具栏就重装一次点击”。

### 1.2 已验证：点击后的调用链

1. 点击监听：`MenuService$1$1.invoke():V`（classes19，偏移 `0x413c64`）打印固定日志 `"onClick overflow"`，调用 `playerReportService.d(new kv3.c("player.bilimore.half.player", …))` 上报，然后在内部协程里调用 `MenuService.W0(continuation)`。
   - 外层 `MenuService$1`（匿名 `SuspendLambda`）在 `MenuService` 初始化时把该 `sf3.a` 交给 `ToolbarRepository.D(...)`。
2. `MenuService.W0(kotlin.coroutines.c): Object`（classes19，偏移 `0x41a828`，**private final**，suspend）→ `kotlinx.coroutines.i0.f(MenuService$showNewMenu$2(...))`。
3. `MenuService$showNewMenu$2.invokeSuspend`（classes19；对话框构造指令在文件偏移 `0x418fd4`，随后方法内相对偏移 `0x2c1` 处调用 `Dialog.show()`）：
   - 若已有设置弹窗在展示（`settingDialogShowFlow == true`）则直接返回；若正在处理中则先弹 `ShareLoadingDialog` 等待。
   - 并行构建：`q0(...)`（服务端设置组）+ `r0(...)`（分享项）+ 分享面板 `shareDeferred`；
   - 组装 `ArrayList<RunningUIComponent>`；
   - 按屏幕/模式分支创建对话框后 `Dialog.show()`：
     - `new com.bilibili.playerbizcommonv2.widget.dialog.VideoCenterComponentDialog(androidx.activity.h, java.util.List)`（classes18，构造偏移 `0x24d3b0`），或
     - `new com.bilibili.playerbizcommonv2.widget.setting.channel.VideoSettingDialog(android.content.Context, java.util.List, com.bilibili.playerbizcommonv2.widget.setting.channel.b, float)`（classes18，构造偏移 `0x269634`/`0x269680`），
     二者都持有 `java.util.List` 与 `RecyclerView`（字段 `d`=list，`g`/`h`=RecyclerView、adapter）。
4. 列表内容来源（关键）——`MenuService.q0(Continuation)`（classes19，偏移 `0x41a3f4`，**private final**，suspend）→ `MenuService$createSettingGroup$2.invokeSuspend`（classes19）：

```
PlayHalfChannelsReq.Builder
  .setAid(archiveRepository.a())       // 0x415f14
  .setCid(archiveRepository.d())       // 0x415f30
  .setFromScene(pageSceneRepository.b() ? "offline" : "normal")  // 0x415f5a
  .putAllExtraContent(strategy.j())    // 0x415f76
PlayerMoss.executePlayHalfChannels(req)                       // 0x415fa6
  -> PlayHalfChannelsReply.getGroupsList()                    // 0x415fb8
  -> for (SettingGroup) for (SettingItem) MenuService.Z0(item, VideoSettingType)  // 0x419e90
```

   - `GroupStyle.GROUP_STYLE_DEFAULT`：逐条 `Z0(item, type)`，`type` 依据位置取 `TOP_BOTTOM / TOP / MIDDLE / BOTTOM`；组间插入 `new channel.j(16)` 间距。
   - `GroupStyle.GROUP_STYLE_HORIZON`：`a1(item)` 生成横排按钮组 `channel.c`，包进 `VideoSettingButtonComponent`。
5. `MenuService.Z0(com.bapis.bilibili.playershared.SettingItem, com.bilibili.playerbizcommonv2.widget.setting.channel.VideoSettingType): RunningUIComponent`（classes19，偏移 `0x419e90`，**private final**）按 `SettingItem.style` 与 `SettingItem.base.type` 分派到具体工厂：

| 工厂（classes19） | 起始偏移 | 行日志（点击时） | 说明 |
| --- | --- | --- | --- |
| `MenuService.g0(h, j, type)` | `0x4197d4` | `MenuService$createDownload$1` `0x4154c8` “click download” → `strategy.d()` | 即「缓存」条目 |
| `MenuService.l0` | — | 见 `createWatchLater$1` “…” → `E0(...)` | 稍后再看/追剧类 |
| `MenuService.d0` | `0x4196d4` | `createAutoPlay$1` `0x4150f8` “click auto play” | 自动连播（读写 `pref_player_completion_action_key3`） |
| `MenuService.e0` | `0x419730` | `createBackgroundPlay$1` `0x415240` “click background play” | 后台播放 |
| `MenuService.f0` | `0x419780` | `createDislike$1` “click dislike” → `strategy.e()` | 不喜欢 |
| `MenuService.s0` | `0x419b0c` | `createSpeed$1` | 倍速 |
| `MenuService.t0` | `0x419bd0` | `createSubtitle$1` | 字幕开关 |

   “缓存”条目的真实动作链（已验证）：`MenuService.g0` → 点击 → `strategy.d()`；`MenuService.b` 的实现由 `com.bilibili.ship.theseus.ugc.y.a(archiveRepository, cacheVideoRepository, ugcUninterestedService, pageSceneRepository)` 提供（classes19），其 `d()` 为 `cacheVideoRepository.b(true)`；`com.bilibili.ship.theseus.ugc.cachevideo.b.b(boolean)` 只向 `showDownload` flow 发一个信号，由 `UgcCacheVideoService(2)` 收集后调用 `UgcCacheVideoDialogService.j(i22.y)` 打开缓存面板。

### 1.3 已验证：菜单条目的标题不是资源 id

- `playershared.SettingItem` 的结构（classes7）：`getStyle()/getStyleValue()`、`getBase()`（`SettingBase`：`getType()/getTypeValue()`、`getLeftTitle()`、`getLeftIcon()`、`getControl()`）、`getMore()`（`SettingMore`：`getRightTitle()/getRightIcon()/getJumpType()/getUrl()/getNeedLogin()`）、`getVertical()`。标题/图标由服务端返回的 protobuf 字段携带，宿主不做 `getString(R.string.…)`。
- `SettingItemType`（classes7）枚举名包含 `SETTING_DOWNlOAD`、`SETTING_WATCH_LATER`、`SETTING_SMALL_WINDOW`、`SETTING_AUTOMATIC_SCROLL`、`SETTING_BACKGROUND_PLAY`、`SETTING_MORE_PLAY`、`SETTING_DISLIKE`、`SETTING_REPORT`、`SETTING_DEFINITION`、`SETTING_PLAYBACK_RATE`、`SETTING_TIMING_SWITCH`、`SETTING_SUBTITLE` 等，与用户描述的菜单项吻合。
- 因此：**菜单 = 数据列表（`List<SettingItem>` → `List<RunningUIComponent>`）+ 每个组件自带 onClick**；不存在「资源 id ↔ 监听」的固定枚举表。

### 1.4 已验证：另一处同名菜单（播放器自身“设置面板”）

播放器侧（非页面工具栏）另有一套本地构建的面板：`com.bilibili.playerbizcommonv2.widget.setting.PlayerSettingFunctionWidget2`（classes18），其私有方法直接 `context.getString(...)` 后组装 `RunningUIComponent`：

| 方法 | 偏移 | 使用的字符串资源（`qt3.g` 字段 = 资源 id） |
| --- | --- | --- |
| `O0(VideoSettingType)`（跳过头尾） | `0x262930` | `qt3.g.X5` = `0x7f1133ed` `string/player_option_menu_skip_head_tail` |
| `R0()`（定时关闭） | `0x262af0` | `qt3.g.Y5` = `0x7f1133ee` `string/player_option_time_up` |
| `V0()`（顶排快捷：稍后再看/小窗） | `0x262d4c` | `qt3.g.E0` = `0x7f11014f` `string/Player_page_list_selector_pannel_title_watch_later`；`qt3.g.W5` = `0x7f1133ec` `string/player_option_menu_mini_player` |

资源 id 与名称的对应来自 `resources.arsc`（`aapt2 dump resources`），`qt3.g` 字段值来自 classes27 的静态值区（例如 `qt3.g.W5 = 2131833836 = 0x7f1133ec`）。`FeatureSwitchFactory.n()`（classes18，`0x1fd06c`）也用同一批 id 构建「小窗播放」开关行。

结论：如果目标是「用户看到的那个含 缓存/稍后再看/小窗播放/自动连播 的列表」，对应的是 1.2 的 `MenuService` + `PlayHalfChannels` 面板；`PlayerSettingFunctionWidget2` 是播放器内另一块「播放设置」面板，二者共用部分文案资源但不共用构建代码。

---

## 2. 把「下载当前视频」加入菜单的候选与风险（问题 2）

前提事实（已验证）：`MenuService` 的菜单构建与对话框展示方法全部是 `private final`（`W0/q0/r0/Z0/d0/e0/f0/g0/s0/t0/a1`，access `0x0012`），`MenuService` 实例由 Dagger 子组件（classes28 的 `tv.danmaku.bili.b$…$a` 工厂，例如构造点 `0x2465bc`、`0x20f47a`）创建，宿主没有向外暴露“追加条目”的接口。适配层 `VideoSettingAdapter.f(...)` 可以生成带自定义 onClick 的行（见候选 B）。

| # | 注入点（签名） | 可做到 | 主要风险 |
| --- | --- | --- | --- |
| A | `com.bilibili.playerbizcommonv2.widget.setting.channel.VideoSettingDialog.<init>(Context, List, channel.b, float)`（classes18 `0x269634`）与 `com.bilibili.playerbizcommonv2.widget.dialog.VideoCenterComponentDialog.<init>(androidx.activity.h, List)`（`0x24d3b0`） | 在 `before` 中改写 `args[1]` 列表，把自建 `RunningUIComponent` 追加进宿主面板；两条构造都要 hook（运行时按屏幕/模式二选一） | 列表可能被多处共享；组件必须是宿主 Compose/Gemini 组件（`RunningUIComponent` 包 `channel.*`），构造错误会导致面板整体不渲染；`androidx.activity.h` / `channel.b` 为混淆类型，需要按实例取值 |
| B | `com.bilibili.playerbizcommonv2.widget.setting.VideoSettingAdapter.f(adapter, h, j, VideoSettingType, flow, flow, l, l, Z, sf3.a, I, Object)`（classes18 `0x266330`）自建行 | 用宿主同款行渲染器生成「下载当前视频」行并挂自己的点击；`h = i.a(SettingBase)`、`j = i.b(SettingMore)`，`sf3.a` 为自己的点击回调 | 需要 `MenuService` 的私有 `adapter` 字段（`D`）；`h/j` 模型与 `SettingItem` 需手工构造（`SettingBase.setType/setLeftTitle/setLeftIcon`、`SettingMore.setNeedLogin/...`）；默认参数存在 `(…, I, Object)` 合成重载，反射需选 10 参版本；Kotlin 类型 `sf3.a` 在模块内可实现，但跨 dex 版本变化敏感 |
| C | 私有 `MenuService.q0(kotlin.coroutines.c): Object`（classes19 `0x41a3f4`，实际返回 `List<RunningUIComponent>`） | `after` 中把 `param.result` 换成「宿主列表 + 自建行」；不需要碰对话框类型 | suspend 返回可能是 `COROUTINE_SUSPENDED` 哨兵，只能在非哨兵时替换；列表是否可变未知；仍要自建组件（同 B 的构造成本）；异常会打断宿主菜单 |
| D | 私有 `MenuService.Z0(SettingItem, VideoSettingType)`（classes19 `0x419e90`） | 逐条拦截：可替换/隐藏宿主「缓存」行、改其点击行为 | 只能一对一替换，不能“追加”新行；需按 `SettingItemType` 精确识别目标项；同样要与服务端数据顺序耦合 |
| E | 私有 `MenuService.W0(Continuation)`（classes19 `0x41a828`） | 在溢出点击时先执行自己的代码（例如弹出模块自己的 AlertDialog，列「下载当前视频 / 导出缓存」），不改宿主菜单 | 不是“在宿主菜单里加一条”，而是并列入口；suspend 方法 hook 需处理挂起；若同时让宿主菜单弹出，会出现两层 UI（可只用 `before` 且不拦截） |
| F | `ToolbarRepository.D(sf3.a, Continuation)`（classes19 `0x41d1e4`，public final） | 包裹/替换溢出点击回调，控制“点更多”时的整体行为 | 同样只是并列或替换入口，不是追加条目；`SuspendingOr`/`enforceViews` 会重复安装，需要幂等；属于页面工具栏而非播放器全屏三点菜单 |
| G | 构造器 `MenuService.<init>`（26 参，classes19 `0x41a9a4`） | `after` 捕获实例，后续可用反射读 `d`(archiveRepository)/`D`(adapter)/`t`(ToolbarRepository)，或主动触发 `q0/r0` | 构造参数多、Dagger 版本变化即失效；捕获实例不等于“加入菜单”，仍需 A–D 之一 |

补充（已验证的调用面）：

- `ToolbarRepository` 与 `MenuService` 的绑定点是 `MenuService$1`（把 `sf3.a` 传给 `ToolbarRepository.D`），说明溢出点击只有一个入口，hook E/F 不会漏掉其它入口（全屏三点另有 `FullScreenThreePointEventRepository`，见 2.1）。
- 若走“追加行”方案，必须同时覆盖 A 的两个对话框（`VideoSettingDialog` 与 `VideoCenterComponentDialog`），`showNewMenu$2` 中 `0x268: if-eqz` 分支决定用哪个。

### 2.1 全屏「三点」菜单（补充事实，未纳入首版入口）

`com.bilibili.app.gemini.player.widget.like.FullScreenThreePointEventRepository`（classes19）提供投屏/小窗/反馈/稍后再看/听的点击流（`m()/l()/n()` 等），`MenuService` 在 init 时收集这些流并转给 `strategy.*` 或 `B0()`。它的条目是本地事件，不是 `SettingItem` 列表，因此与 1.2 的面板是两套实现。

---

## 3. 菜单构建同一时刻的身份（问题 3）

### 3.1 已验证：`MenuService` 直接持有身份仓库

`MenuService` 实例字段（classes19，按 DEX 顺序）：

```
a  kotlinx.coroutines.h0 (scope)
b  androidx.fragment.app.FragmentActivity (activity)
c  androidx.fragment.app.FragmentManager (fragmentManager)
d  com.bilibili.ship.theseus.united.page.view.a (archiveRepository)
e  RelationRepository
f  FullScreenThreePointEventRepository
g  j92.a  (pageExtraVariadicsRepository)
h  i92.a  (playingEpisodeRepository)
i  t92.b  (noteFloatLayerRepository)
j  online/a
k  backpress/BackActionRepository
l  toolbar/b (menuRepository)
m  tv.danmaku.biliplayerv2.service.s0 (renderService)
n  tv.danmaku.biliplayerv2.service.setting.d (playerSettingService)
o  interact/biz/m (interactLayerService)
p  kv3/a (playerReportService)
q  TheseusKeelPlayer
r  tv.danmaku.biliplayerv2.h (playerContainer)
s  united/di/BusinessType
t  ToolbarRepository
u  DetailMiniPlayerService
v  GeminiPlayerShareService
w  BackgroundPlayService
x  WebFloatLayerService
y  TheseusFloatLayerService
z  MenuService$b (strategy)
A  u92/a (pageSceneRepository)
B  GeminiShare
C  base/y (mPreferencesHelper)
D  VideoSettingAdapter (adapter)
E  MenuService$e (newShareCallback)
F  settingDialogShowFlow
G  settingDialogProcessing
H  androidx.activity.l (settingDialog)
I  List (selects)
J  levelState
K  autoPlayCheckedFlow
L  subtitleEnableStateFlow
```

`com.bilibili.ship.theseus.united.page.view.a`（classes19）字段 `viewReply: com.bapis.bilibili.app.viewunite.v1.ViewReply`，提供：

| 方法 | 偏移 | 语义（由字段来源确认） |
| --- | --- | --- |
| `a(): long` | `0x434be4` | `_avidFlow` 当前值 = 当前 AID |
| `b(): String` | — | `String.valueOf(a())` = AID 字符串 |
| `c(): String` | `0x434af0` | `_bvidFlow` = 当前 BV 号 |
| `d(): long` | `0x434c10` | `_cidFlow` = 当前 CID |
| `e(): String` | — | `String.valueOf(d())` = CID 字符串 |
| `f(): String` | `0x434b48` | `_titleFlow` = 当前标题 |
| `g()/h()/i()` | — | `avidFlow / bvidFlow / cidFlow`（`kotlinx.coroutines.flow.s`） |

`view.a` 的构造器从 `ViewReply.getArc()` 初始化（指令中可见 `arc.getAid()` 与 `arc.getTitle()`；bvid 同源于 Arc），并由页面在切分 P 时更新 `_cidFlow`（setter `t(long)`），所以 `d()` 与 UI 当前播放分 P 同步。

### 3.2 已验证：分 P 列表与“当前分 P”

- 菜单请求本身用 `archiveRepository.a()/d()`（`0x415f14`/`0x415f30`），证明“构建菜单的时刻”与“当前 aid/cid”一致。
- 分 P 列表：`ViewReply.getSupplement(): com.google.protobuf.Any`（classes2）；按 `viewunite.ugcanymodel.ViewUgcAny.getPagesList(): List<com.bapis.bilibili.app.viewunite.common.Page>` 的结构（该消息含 `getPagesList()`、`Page` 含 `getCid()/getPart()/getDlTitle()/getDlSubtitle()`）可解出每个分 P；把 `Page.getCid()` 与 `archiveRepository.d()` 比对即可定位当前分 P。**“supplement 的载荷就是 ViewUgcAny”属推断**（Any 需要 typeUrl 解包，静态未验证实际 typeUrl），但 `getCid/getPart` 字段在 `common.Page` 上已验证。
- `MenuService.h` = `i92.a`（playingEpisodeRepository）：`a(): PlayingAreaDescription`、`b(): i92.a$a`（`EpisodeData`，`a(): long`、`c(): long`、`b(): 类型`），`f(...)`/`g(...)` 写回；用于选集/分集场景。

### 3.3 已验证：现有 `PlayerSeekWidget3.q3` 适配的适用性

- `SkipVideoAdInternational3204.resolve(loader)`（模块源码）验证的是 `PlayerSeekWidget3.q3(int,int,float)` + `tv.danmaku.biliplayerv2.h` → `e.q(): f0` / `e.f(): c0` → `c0.P(): Video$f` → `Video$f.D(): Video$b` → `Video$b.c(): long` / `d(): long`。
- 该路径能得到 aid/cid，但：① 只在 seek 控件的进度回调被调用时才有 `widget` 实例，与“点开菜单”的时刻不同；② 不给标题；③ 需要反射链路完整、任一环节缺失即返回 null；④ 目前默认由空降助手开关控制（`SkipVideoAdHook` 注册）。
- 因此菜单场景应优先用 `MenuService.d`（`view.a`）；`q3` 适配可作为“独立于开关的旁路校验”，但不应作为菜单条目的身份来源。

### 3.4 未知

- `MenuService` 是否在页面切换分 P 后复用同一实例并刷新 `d()`：静态只能确认 `view.a.t(long)` 存在与 `cidFlow`；实际时序需设备验证。
- `PlayHalfChannelsReply` 在真实账号下是否始终包含 `SETTING_DOWNlOAD`/`SETTING_SMALL_WINDOW` 等条目、标题文案是否仍为「缓存/小窗播放」：本次只有类型与代码路径证据，没有抓取真实回复（此前探针只验证了 `TheseusPlayableKt.r` 的播放回复，不含该 RPC）。

---

## 4. 既有缓存入口是否可作「导出缓存」入口（问题 4）

### 4.1 离线缓存列表页（已验证）

- `tv.danmaku.bili.ui.videodownload.VideoDownloadListActivity`（classes28，`public`，父类 `com.bilibili.lib.ui.d` → `androidx.appcompat.app.d`）：`onCreate` 偏移 `0x4a5714`，只做三件事：
  1. `G6(activity)`（页面初始化）；
  2. 以 tag = `OfflineHomeFragment.class.getSimpleName()` 找/建 `tv.danmaku.bili.ui.offline.OfflineHomeFragment` 并 `add(android.R.id.content, fragment, tag)`；
  3. `tv.danmaku.bili.services.videodownload.utils.DownloadTaskTransfer.a.c(activity)`（下载任务转交）。
- 列表条目点击：`tv.danmaku.bili.ui.offline.OfflineHomeHolder$DownloadedVideoHolder$mOnClickListener$1$request$1`（classes28，字段 `$info: Lss1/d;`）→ 用 `ss1.d`（`OfflineInfo`）发起请求。
- `ss1.d`（classes17，实现 `com.bilibili.videodownloader.model.e`）字段含 `a:J`、`b:String`、`c:String`、`d:J`、`title`、`cover`、`bvid`、`offlineStatus/offlineType`、`totalBytes/downloadedBytes`、`playedTime` 等；其 `toString` 常量串为 `OfflineInfo{id=…, title='…', cover='…', totalBytes=…, …, bvid='…', …}`。列表项本身确定带 bvid/title；`a/d` 两个 long 字段按命名与继承关系**推断**为 avid/cid，未逐字段验证。
- 缓存详情页：`tv.danmaku.bili.ui.offline.DownloadedPageActivity`（classes28，`public`），Intent 只读 `"video_id"`、`"video_title"`、`"download_page_scene"`（`const-string` 集合已验证；缺失时分别打印 “video id is missing / video title is missing”）。**该 Activity 的入参没有 CID/分 P**。

结论：从“离线缓存列表 UI 条目”发起导出，可以拿到 BV/avid/title（条目模型），但详情页 Intent 不带 CID；分 P 需要回查该视频的缓存条目集合。UI 层不是最稳的身份来源。

### 4.2 宿主缓存库（已验证，和既有 `cache-runtime.md` 的探针一致）

- Room 库：`com.bilibili.videodownloader.db.DownloadDatabase`（classes22，`public abstract`，父类 `androidx.room.RoomDatabase`），`c(): gu2.b` 为 DAO。
- DAO `gu2.b`（classes22，`public interface`）方法：`a(): List`（全部）、`c(gu2.d)`、`d(gu2.d): long`（插入）、`e(List): List`、`f(EntryType, String): List`、`g(gu2.d)`、`h(gu2.d): int`、`i(List)`、`j(EntryType, String, String): List`。
- 表实体 `gu2.d`（classes22）：字段 `a:String`（key）、`b: com.bilibili.videodownloader.model.VideoDownloadEntry`（JSON 模型）、`c/d:String`、`e: EntryType`、`f: Integer`、`g/h:String`、`i/j: Long`。`EntryType` 枚举：`AV_ENTRY / EP_ENTRY / UNKNOWN_ENTRY`。
- 条目模型 `com.bilibili.videodownloader.model.VideoDownloadEntry`（classes22，abstract）：`getAvid(): long`、`getBvid(): String`、`getCid(): long`、`getFrom(): String`、`getKey(): String`，字段 `mTitle`、`mTotalTimeMilli`、`mState`、`mMediaType`、`mHasDashAudio`、`mDownloadedBytes`、`mTotalBytes` 等。
- AV 子类 `com.bilibili.videodownloader.model.VideoDownloadAVPageEntry`（classes22，Parcelable）：`getAvid` `0x4207f0`、`getBvid` `0x4203f0`、`getCid` `0x420808`、`getFrom` `0x420440`、构造 `0x4209f8`；另有 `mSeasonId/mOwnerId/ownerName/verificationCode/isChargeVideo` 与 `com.bilibili.videodownloader.model.av.Page`（`a:J`、`b:I`、`c:String`…；`<init>(J,String,Z,String,String,I,…)`，即分 P 序号/标题等字段，具体字段语义未逐一验证）。
- 这与既有实测一致：`cache-runtime.md` 记录 `download_entry` 单条记录含类型、page、AV ID、BV、CID、`is_completed`，且宿主内探针可按 BV/CID/分 P/完成状态查询并只读读取两条 `.m4s`。
- **按分 P 导出**：一个缓存条目对应一个 `(avid, cid)`；要“选分 P”，按 avid 取出该视频全部 `AV_ENTRY` 条目，再用 `getCid()/av.Page` 与 UI 展示的 part 对应。DAO `f(EntryType, String)` / `j(EntryType, String, String)` 的 String 参数语义（bvid / cid?）静态未能确认，属于未知。
- **表结构佐证（模块内进行中实现，非本次静态结论）**：未跟踪文件 `app/src/main/java/im/majo/mikufans/feats/export/AndroidCacheEntrySource.kt` 以只读方式打开 `downloader.video_download_database`，查询
  `SELECT video_download_entry, entry_path FROM download_entry WHERE entry_type = ? AND page = ? AND instr(video_download_entry, ?) > 0`；
  即宿主表已直接提供 `entry_type`、`page`（分 P 序号）、`video_download_entry`（条目 JSON）、`entry_path`。这与 `cache-runtime.md` 的实测（类型、page、AV ID、BV、CID、`is_completed`）一致；列名本身未在本次反编译中逐一核对。

### 4.3 详情页「缓存」面板（已验证）

- 打开链：`MenuService.g0`（缓存行）→ `strategy.d()` → `com.bilibili.ship.theseus.ugc.y$a.d()` → `cachevideo.b.b(true)` → `UgcCacheVideoService2`（classes19 `showDownload$2`）构造参数并调用 `UgcCacheVideoDialogService.j(i22.y)`（classes19 `0x2e1880`）。收集方是 `UgcCacheVideoService` 还是 `UgcCacheVideoService2` 由实际注册的页面变体决定（`i22.y` 的构造在 v2 中确认，v1 使用 `i22.z` 系列参数，未展开）。
- `i22.y`（classes13，data class）字段：`a:J`、`b/c:String`、`d:J`、`e:String`、`f: Flow`、`g:String`、`h:J`、`i/j:String`、`k:Z`、`l:String`、`m/n:List`。`UgcCacheVideoService2$showDownload$2`（classes19 `0x2e2a58`）实际构造为
  `new i22.y(authData.l(), authData.c(), authData.m(), archiveRepo.a(), archiveRepo.c(), cacheVideoDialogService.h(), seasonTitle, seasonId, archiveRepo.f(), archiveRepo.getCover(), archiveRepo.p(), "", episodeList, sectionList)`，
  即 **面板参数显式包含当前 aid、bvid、标题、`currentCidFlow`**，并带全部选集/分集列表。
- 面板实现：`i22.e`（blrouter 服务名 `player_download_v3`）接口方法 `a(i22.o)`、`b(FragmentActivity, i22.y)`、`dismiss()`、`isShowing()`、`release()`；宿主弹窗类 `com.bilibili.playerbizcommonv2.widget.dowanload.VideoDownloadDialog`（classes18，`androidx.activity.l`，companion `a`），内部用 Gemini 组件 `VideoDownloadEpisodeComponent` 等。
- 判断：该面板是“发起宿主缓存”的入口，参数齐全，适合作为**读取目标身份的参考位置**，但它本身不提供“导出已有缓存文件”的能力；其 `i22.y` 是运行时对象，只有 hook `UgcCacheVideoDialogService.j` 或 `i22.y` 构造才能拿到（体积大、字段语义未全验证）。

### 4.4 建议的事实边界（不改变产品范围）

- 静态证据只能证明“缓存条目实体提供 avid/bvid/cid”，不能证明条目与 UI 展示的“第 N P”一一对应、也不能证明 `download_entry` 的关键列就是 bvid/cid。后者已有宿主内探针实测（`cache-runtime.md`、`host-xposed-probe-plan.md`）支持单条样本。
- 需要设备阶段补的：`gu2.b.f/j` 的查询语义、`av.Page` 的字段语义、`DownloadedPageActivity` 是否从别处回查缓存集合。

---

## 5. 进度与结果展示的轻量通道（问题 5）

| 通道 | 类（3.20.4 是否存在） | 关键签名 | 备注 |
| --- | --- | --- | --- |
| Toast | `android.widget.Toast`（平台类，必存在） | `makeText(Context,int,int)` / `show()` | 模块已在宿主进程使用：`SkipVideoAdHook.toast()` 用 `env.hostContext`，`DynamicExternalLinkHook`/`CommentPictureHook`/`BlockUpdateHook` 同样用法 |
| 宿主 LoadingDialog | `com.bilibili.app.comm.list.widget.dialog.LoadingDialog`（classes8，`public final`，父类 `tv.danmaku.bili.widget.dialog.BaseDialogFragment`） | companion `a(String, boolean, boolean): LoadingDialog`、`b(String): LoadingDialog`；实例 `Dx()/Gx(View)/Hx()/Jx()/Kx()/onCreate(Bundle)` | 需要 `FragmentManager`；`UnitedBizDetailsActivity` 是 AppCompatActivity，可直接 `getSupportFragmentManager()` |
| 宿主 Loading（分享链） | `com.bilibili.app.comm.supermenu.share.v2.ShareLoadingDialog`（classes9，`androidx.fragment.app.DialogFragment`） | `H.a(): ShareLoadingDialog`、`show(FragmentManager, String)`、`Lx(DialogInterface.OnCancelListener)`、`dismiss()/dismissAllowingStateLoss()` | 宿主自己的菜单在“处理中”时就用它（`showNewMenu$2`），复用不会引入新视觉 |
| AlertDialog | `androidx.appcompat.app.AlertDialog`（宿主是 AppCompatActivity，必存在） | `Builder(Context[, int theme])` | 模块 `FreeCopyHook` 已用宿主主题 `activity.resources.getIdentifier("AppTheme.Dialog.Alert","style",pkg)` 构造 |
| Snackbar | 未找到通用 `Snackbar` 工具类；仅 Compose `androidx.compose.material.SnackbarHostKt` 与 Story/直播专用 `StoryUpGuardianSnackbar`、`playset/widget/favorite/snackbar` 等 | — | 不建议作为跨页面通用通道 |
| 统一 Toast 帮助类 | 未找到 `ToastHelper/BiliToast/ToastUtils` 之类的宿主统一封装（`grep` 仅见 `PlayToastUtilsKt` 等直播专用） | — | 直接用 `android.widget.Toast` |

补充：`MenuService` 自己也有 `settingDialogShowFlow`/`settingDialogProcessing` 状态与 `ShareLoadingDialog` 的使用，说明“弹窗 + 加载中 + 取消回调”是宿主既有交互模式。

---

## 6. 模块内可复用的实现（问题 6）

检索范围：`app/src/main/java/im/majo/mikufans/feats/`。

| 能力 | 现有实现 | 位置 | 可复用点 |
| --- | --- | --- | --- |
| Toast（宿主进程） | `SkipVideoAdHook.toast()`：`mainHandler.post { Toast.makeText(env.hostContext, msg, LENGTH_SHORT).show() }` | `feats/hook/SkipVideoAdHook.kt:605-609` | 直接复用 `env.hostContext`；无需 Activity |
| 在宿主 Activity 上叠加视图 | `SkipVideoAdHook.showManualSkipPrompt`：`activity.findViewById(android.R.id.content) ?: window.decorView`，`findViewWithTag` 去重，`runOnUiThread` | `SkipVideoAdHook.kt:620-640` | 若采用“并列入口/浮层”，这是现成的 decorView 叠加模式 |
| decorView 定位工具 | `RewardAdHook.kt:136`、`AutoLikeHook.kt:37`、`RelationWebLayout.kt:24`、`SystemBarAppearance.kt:19` | 同上 | 统一的 root 查找写法 |
| 宿主主题 AlertDialog | `FreeCopyHook`：`AlertDialog.Builder(activity, themeId)`，`AtomicReference<WeakReference<AlertDialog>>` 去重 | `feats/hook/FreeCopyHook.kt:110-166` | 结果/确认对话框模板（含主题回退） |
| 反射工具 | `Reflect.kt`：`String.from(loader)`、`allMethods/allFields`、`methodOrNull`、`getObjectField/setObjectField`、`callMethod`、`newInstanceOrNull`、`isAssignableFromBoxed`；`SkipVideoAdInternational3204.resolve()` 是“严格校验类/签名再 hook”的范例 | `feats/Reflect.kt`、`feats/hook/SkipVideoAdInternational3204.kt` | 新入口定位与私有方法/字段访问可复用同一风格 |
| 进程/作用域 | `RoamingRuntime.start()` 构造 `RoamingEnv(hostContext, classLoader, …)`；`DownloadThreadHook` 在 `:download` 进程工作 | `feats/RoamingRuntime.kt`、`feats/hook/DownloadThreadHook.kt` | 宿主主进程拿 `hostContext`；下载进程已有独立 hook 点 |
| 菜单注入 / 通用菜单组件 | **不存在**。模块内无 `addContentView/PopupWindow/菜单追加` 代码；`BottomBarHook` 是替换底部栏数据模型，不是菜单注入 | — | 需要新写，且宿主没有公开 API（见第 2 节） |

补充：截至本次检索，未跟踪的进行中包 `feats/export/` 只含导出引擎/数据类（`ExportEngine`、`AndroidCacheEntrySource`、`MediaRemuxer` 等），没有 Toast/Dialog/菜单类 UI 工具；其结果反馈仍需复用上表通道。

---

## 7. 明确未验证 / 未知

1. 运行时 `PlayHalfChannelsReply` 的真实内容（条目集合、标题文案、顺序、是否因账号/地区/实验变化）；静态只能证明结构与映射代码。
2. `VideoSettingDialog` 与 `VideoCenterComponentDialog` 的运行时选择条件（`showNewMenu$2` 的 `if-eqz` 依赖的前置布尔未在源码中定位到符号名）。
3. 构建出的 `List<RunningUIComponent>` 是否可变、是否被其它持有者共享（决定 hook 构造器改 list 是否安全）。
4. `VideoSettingAdapter.f(...)` 手工构造行的实际渲染效果与生命周期（Compose 组件放在宿主 RecyclerView 中的行为）。
5. DAO `gu2.b.f/j` 的 String 参数语义（bvid 还是 cid）、`videodownloader.model.av.Page` 各字段语义、`ss1.d` 的 `a/d` 字段是否就是 avid/cid（由 `toString` 与继承关系推断，未逐字段验证）。
6. `MenuService` 是否随分 P 切换复用同一实例、`archiveRepository.d()` 的更新时机。
7. 全屏三点菜单与页面工具栏溢出菜单在同一设备/布局下的可见性差异（本次未在设备上打开菜单对照）。
8. 上述一切仍为静态只读结论，未在 3.20.4 实机上点击验证；设备行为以 `host-xposed-probe-plan.md`、`output-runtime.md` 中已记录的探针结果为准。

---

## 8. 复核方式（可重复）

```bash
# 1) 资源 id 与名称（对 base.apk 执行）
<build-tools>/aapt2 dump resources base.apk | grep -n "player_option_menu_mini_player\|super_menu_title_"

# 2) 常量定义（R 类静态值）
<build-tools>/dexdump classes27.dex | awk '/in Lqt3\/g;/{f=1} ...'

# 3) 方法签名与偏移
<build-tools>/dexdump -d -n classes19.dex > classes19.dump
grep -n "MenuService.W0:\|MenuService.q0:\|MenuService.Z0:\|executePlayHalfChannels\|VideoSettingDialog;.<init>\|VideoCenterComponentDialog;.<init>" classes19.dump classes18.dump
```

关键锚点（classes19 内偏移）：`MenuService.W0` `0x41a828`、`q0` `0x41a3f4`、`Z0` `0x419e90`、`g0` `0x4197d4`、`<init>` `0x41a9a4`；`createSettingGroup$2` 的 `setAid/setCid/setFromScene/putAllExtraContent/executePlayHalfChannels/getGroupsList` 依次 `0x415f14/0x415f30/0x415f5a/0x415f76/0x415fa6/0x415fb8`；`ToolbarRepository.D` `0x41d1e4`；`UgcCacheVideoDialogService.j` `0x2e1880`；`UgcCacheVideoService2$showDownload$2` 构造 `i22.y` `0x2e2a58`。classes18：`VideoSettingDialog.<init>` `0x269634`、`VideoCenterComponentDialog.<init>` `0x24d3b0`、`VideoSettingAdapter.f` `0x266330`、`PlayerSettingFunctionWidget2.O0/R0/V0` `0x262930/0x262af0/0x262d4c`。classes22：`VideoDownloadAVPageEntry.getAvid/getBvid/getCid` `0x4207f0/0x4203f0/0x420808`。
