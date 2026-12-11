# 2026-12-11 实机反馈：后台、文件名、评论区入口、按钮原生对齐

用户在使用后提出四项调整，并经问答确认：

1. 进度对话框是模态的，下载期间无法进行其他操作；希望「做成后台」。用户选择：对话框增加「后台运行」，收起后任务继续，系统允许时显示进度通知，可再点入口回看。
2. 建议文件名加用户名称前缀。用户确认「用户名称」指 **UP 主昵称**，格式为 `【UP主昵称】原建议名.mp4`。
3. 查看评论区时工具栏导出按钮仍在，显得突兀，应在评论区显示时隐藏。
4. 入口按钮应与宿主原生按钮风格一致、位置对齐。用户确认「原生」指 **Bilibili 原生**。

## 静态证据：原生工具栏动作区

`aapt2 dump xmltree res/layout/theseus_united_video_details.xml`（base.apk 3.20.4）：

- `TintToolbar` 高 56dp，内部水平 `LinearLayout`：
  - 左侧动作容器（id `0x7f0900a9`，gravity start|center_vertical）；
  - 中间标题区（include id `toolbar_action_play`，weight=1）；
  - 右侧动作容器（id `0x7f0900aa`，gravity end|center_vertical）。
- 右侧容器内的「更多操作」是 **ImageView**，`layout_width=40dp`、`layout_height=40dp`、`scaleType=5 (CENTER)`、`background=?0x0101030e`（`selectableItemBackgroundBorderless`）、`contentDescription=更多操作按钮`。
- 现实现把入口插在「更多操作」之后（最右侧），并使用独立的 padding／尺寸推导，因此与原生按钮的位置和视觉不一致。

## 运行时证据：评论区容器

在 `rk3568_firefly_aioj`（Android 11）、宿主 3.20.4 上，用 `uiautomator dump` 观察详情页：

- 「简介」页签选中时：层级中没有 `comment_container`。
- 点选「评论」页签后：`comment_container`（FrameLayout）可见，bounds `[0,717][1080,1892]`；`collapsing_toolbar` 仍在上方可见。
- 因此「评论区是否显示」可由宿主 id `comment_container`（必要时再加 `comment_bottom_sheet`）的 `isShown` 判定，不需要 hook 宿主的页签或评论 Fragment。

## 静态证据：UP 主昵称来源

`jadx` 反编译 base.apk：

- `com.bilibili.ship.theseus.united.page.view.a` 的字节码字段 `b` 即 Kotlin 元数据中的 `viewReply`（类型 `com.bapis.bilibili.app.viewunite.v1.ViewReply`）。
- `ViewReply.getOwner(): com.bapis.bilibili.app.viewunite.common.Owner`。
- `com.bilibili.ship.theseus.united.page.view.AuthorRepository.c(Owner)` 明确执行 `owner.getTitle()` 并存入 `Author.name`，证明 `Owner.title` 就是页面上显示的 UP 主昵称（而非视频标题）。

## 现有后台结构

`ExportJobRunner` 已把任务与对话框分离：任务在后台线程运行，`ExportJobMonitor` 持有最新进度，`attach(activity)` 能在页面恢复／重建后重新显示对话框，`detach(activity)` 只关闭对话框、不取消任务。因此「后台运行」只需增加一个收起动作，并补通知与完成反馈；不需要改任务线程或持久化结构。

## 2026-12-11 实机验证（xagapro，Android 15）

环境：`product:xagapro`（Android 15, root），宿主 `com.bilibili.app.in` 3.20.4 / 8230800，模块 debug 构建（versionCode 206）经 Vector 2.2 加载。宿主窗口无法被 `screencap` 捕获（截图为空白），以下结论来自 `uiautomator` 无障碍树、`mikufans` 日志与 `dumpsys notification`。测试前设备设置 `video_export_enabled=false`，为使入口出现临时改为 true，结束后已恢复。

- **入口对齐**：工具栏显示后，无障碍树中入口 `content-desc="导出视频"` 的 bounds 为 `[890,118][985,213]`，宿主「更多操作」为 `[985,118][1080,213]`；入口紧邻其左，宽度、高度和垂直位置与更多按钮一致，`actions_container_right` 相应左移。背景（含按压态）、`imageTintList`、`scaleType`、padding 与 `LayoutParams` 的复制无法从无障碍树核对，只确认了代码路径与实际可见性。
- **评论区隐藏**：实测 `comment_container` 在「简介」页签下仍然 attached 且 `isShown=true`（ViewPager 预加载页），仅靠 `isShown` 会一直隐藏入口，因此改用 `getGlobalVisibleRect` 判断实际在屏。另外，切回已缓存的 pager 页只发生滚动、不触发布局，单独的 `OnGlobalLayoutListener` 收不到回调；追加 `OnScrollChangedListener` 后，日志显示在「评论」页签 `GONE`、回「简介」`VISIBLE`，来回两次均正确。监听器随 Activity 销毁移除。
- **文件名前缀**：直接下载走到系统文档选择器，建议文件名为 `【你猜我在线不】gamut已更新！.mp4`，UP 主昵称来自实际页面，未写入文件即取消。
- **后台运行与通知**：宿主默认未授予 `POST_NOTIFICATIONS`。临时授予后，在进度对话框上按返回键（与 neutral「后台运行」共用收起路径）收起对话框，任务继续并写出 8,026,140 字节 MP4；完成后在低重要性渠道 `mikufans-video-export`（名称「视频导出」）发布「视频导出」结果通知，小图标为 56x56 Bitmap。未直接观察到 ongoing 进度通知、重新 attach 时撤销通知、neutral 按钮点击本身与取消按钮（uiautomator 在任务运行期间多次返回陈旧层级）；无通知权限时应静默降级，本次未单独复测。
- **端到端导出**：两次直接下载均经匿名公开源完成（宿主回复地址不可用），输出均为 8,026,140 字节；本次未解码检查可播放性，测试文件已删除。
- **清理**：恢复 `video_export_enabled=false`、撤销 `POST_NOTIFICATIONS`、删除临时 verifier 设置、清除通知与测试视频文件。
