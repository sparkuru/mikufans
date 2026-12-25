# 宿主真实控制栏层级核对（R6，脱敏）

- 作业名：`video-options-device`（第 11 轮）
- 设备与版本：Android 15 xagapro；宿主 `com.bilibili.app.in` 3.20.4 / 8230800；模块 `1000`、APK SHA-256 `5cd4b444f204…`（`MODULE_HASH_5CD4=true`）；页面 `com.bilibili.ship.theseus.detail.UnitedBizDetailsActivity`。
- 方法：优先 `dumpsys activity top` 的 View Hierarchy（资源前缀在层级中显示为 `app:id/`），设备端过滤后只抽取非敏感资源 id、类、可见性、相对边界与缩进深度；必要时用 `uiautomator` 辅助。未输出界面文字、个人信息、原始日志、签名 URL 或原始响应；未读取账号；未安装、重启、改配置或回退 233。
- 边界口径：下列边界为 View Hierarchy 的父节点局部坐标（非屏幕绝对坐标）；`V/I/G` 表示 VISIBLE / INVISIBLE / GONE。

## 1. 两套独立控制栏（关键区分）

### A. 折叠/继续播放栏：`app:id/nav_top_bar`（`TintToolbar`，V，0,0-1080,132）

缩进深度 D=22，子组件与父节点关系：

| D | 资源 id / 类 | 可见性 | 局部边界 | 说明 |
| --- | --- | --- | --- | --- |
| 26 | `app:id/actions_container_left` | V | 0,0-95,132 | 左侧容器 |
| 28 | `com.bilibili.ship.theseus.united.page.toolbar.actionview.home.a` | V | 0,18-95,113 | 主页动作 |
| 30 | `app:id/back_to_home` | V | 0,0-95,95 | 返回主页图标 |
| 26 | `app:id/toolbar_action_play` | V | 95,0-568,132 | 继续播放标题区 |
| 28 | `app:id/title_play_icon` / `app:id/title_play` | V | 120,37-191,94 / 200,38-352,94 | 播放图标与标题 |
| 26 | `app:id/actions_container_right` | V | 568,0-758,132 | 右侧动作容器 |
| 28 | `...toolbar.actionview.ad.a` | I | 0,0-0,0 | 广告动作（隐藏） |
| 28 | `com.bilibili.ship.theseus.ugc.toolbar.actionview.listen.a` | V | 0,18-95,113 | **耳机/收听动作**，子 `app:id/icon` V 0,0-95,95 |
| 28 | `...toolbar.actionview.miniplayer.a` → `app:id/float_window` | I | 0,0-0,0 | 小窗（隐藏） |
| 28 | `com.bilibili.ship.theseus.united.page.toolbar.actionview.projection.a` | V | 95,40-190,92 | **投屏动作**，子 `app:id/cast_screen_icon` V 0,0-95,52、`app:id/cast_screen_red_dot` I 0,0-0,0 |
| 26 | `app:id/toolbar_action_overflow` | V | 853,18-948,113 | **更多** |
| 26 | `app:id/toolbar_action_replay` | I | 0,0-0,0 | 重播（隐藏） |

- 另外在部分捕获中 D=28 有 `app:id/more` V 1002,38-1040,76 与 `toolbar_action_overflow` 同处顶栏区域；而稳定出现的 8 个 `app:id/more`（`TintImageView`，V，986,127-1080,217）属于页签/内容容器，不是 `nav_top_bar` 直接子节点，不能作为顶栏相邻控件锚点。
- 该栏即滚动后的「继续播放」折叠栏：`app:id/nav_top_bar` 与 `toolbar_action_play`/`title_play`、`listen.a`、`projection.a`、`cast_screen_icon`、`toolbar_action_overflow` 均保持 VISIBLE；`underplayer_container` V 0,0-1080,0，`appbar`/`collapsing_toolbar` V 0,0-1080,608。

### B. 视频框内播放器控制栏：`app:id/control_container`（`app:id/video_area` 下，V，0,0-1080,608）

- `app:id/video_area`（D=18）→ `app:id/control_container`（D=24，V，0,0-1080,608）→ D=28 一组原生播放器控件；另 `app:id/video_area_float_layer_container`（D=20，V，0,0-1080,608）为覆盖层。
- **未点击视频框中央时**：除 `gemini_halfscreen_progress_text` 为 V 但 0,0-0,0 外，其余控件均为 I 且 0,0-0,0。
- **点击视频框中央（540,304）后立刻捕获**：

| D | 资源 id / 类 | 可见性 | 局部边界 |
| --- | --- | --- | --- |
| 26 | 无 id 容器 | V | 0,0-1080,608 |
| 28 | `app:id/gemini_halfscreen_bottom_bg` | V | 0,457-1080,608 |
| 28 | `app:id/gemini_halfscreen_play`（`PlayerPlayPauseWidget`） | V | 0,504-109,608 |
| 28 | `app:id/gemini_halfscreen_seekbar`（`PlayerSeekWidget3`） | V | 118,528-680,585 |
| 28 | `app:id/gemini_halfscreen_progress_text`（`PlayerProgressTextWidget`） | V | 708,504-843,608 |
| 28 | `app:id/bbplayer_halfscreen_story`（`GeminiPlayerFullStoryWidget`） | V | 862,504-971,608 |
| 28 | `app:id/gemini_halfscreen_expand`（`GeminiPlayerFullscreenWidget`） | V | 971,504-1080,608 |
| 28 | `app:id/gemini_halfscreen_watch_point` | I | 0,0-0,0 |
| 28 | `app:id/right_bottom_widget_group` | V | 1080,495-1080,495 |
| 30 | `com.bilibili.app.gemini.ugc.feature.GeminiPlayerBgmWidget` | I | 0,0-0,0 |

- 关键结论：`control_container` 内的播放器控制栏**没有**投屏、耳机（`listen.a`）或更多（`toolbar_action_overflow`）控件；这些控件位于 `nav_top_bar` 的 `actions_container_right` 与其相邻的 `toolbar_action_overflow`。`GeminiPlayerBgmWidget` 在视频框内控制栏始终为 INVISIBLE。

## 2. 简介 / 评论页签对照

- 页签容器 `app:id/fl_tab_pager_container` V 0,0-1080,1752；存在两处 `app:id/comment_container` V 0,0-1080,1662，以及一处零尺寸 `app:id/nav_top_bar` V 0,0-0,0（非顶栏实例）。
- 切换页签前后，`nav_top_bar`（0,0-1080,132）下 `listen.a`、`projection.a`、`cast_screen_icon`、`toolbar_action_overflow` 的资源集合、可见性与局部边界完全一致；8 个内容区 `app:id/more` 也保持相同，未出现重复或消失。展开播放器控制栏与折叠「继续播放」栏的显隐按点击/滚动切换，与页签无关。

## 3. 限制与可复核性

- `dumpsys activity top` 的 View Hierarchy 局部边界不可直接当屏幕绝对坐标使用；`uiautomator` 在本轮若干时刻取到非宿主窗口，故以 View Hierarchy 为主证据、以重复捕获一致的可见性为准。
- 本次仅提供宿主原生层级事实供 R6 实现核对；未点击导出入口、未提交下载、未触发 SAF，未做画质或授权来源验收。
- 非敏感分类：`MODULE_HASH_5CD4`、`HOST_3_20_4`、`VIEW_HIERARCHY_HOST_READABLE`、`TWO_DISTINCT_CONTROL_BARS`、`CAST_HEADSET_MORE_IN_NAV_TOP_BAR`、`PLAYER_WIDGETS_IN_CONTROL_CONTAINER`、`TAB_SWITCH_NO_EFFECT_ON_NAV_BAR`、`NO_STATE_OR_ACCOUNT_CHANGE`。
