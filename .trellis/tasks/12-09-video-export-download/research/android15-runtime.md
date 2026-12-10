# Android 15 实机验证：回归、直接下载、SAF 取消与重名、锁屏继续

2026-12-10，在 `xagapro`（Android 15 / SDK 35，Magisk root）、宿主 `com.bilibili.app.in` 3.20.4 / 8230800 上，用本仓库 `cabfa8a` 构建的 Mikufans v1.0.3-199（debug 签名）验证。该机使用 LSPosed 1.9.2（zygisk）且装有 Thanox；模块在 LSPosed 中启用、仅作用于宿主用户 0。测试后已恢复原模块 v1.0.3-185，宿主主进程已终止，屏幕休眠。

## 构建与自动测试

- `./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon lintDebug assembleDebug assembleDebugAndroidTest`：BUILD SUCCESSFUL。
- `./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon testDebugUnitTest`：278 项 JVM 单测通过（0 失败 0 跳过）。
- 设备 instrumentation（`im.majo.mikufans.test/im.majo.mikufans.feats.hook.ShareLinkPurifierTestRunner`）：62 项 Android 回归全部 PASS。两次运行都在最后一个生命周期用例结束后报 `INSTRUMENTATION_RESULT: shortMsg=Process crashed.`。logcat 证据（两次一致）：`SettingsBackupLifecycleRegressionCases` 的最后用例调用 `finishAndRemoveTask()`，本机的 Thanox 随即执行 `cleanUpOnTaskRemovalIfNeed ... will force stop: im.majo.mikufans`、`Force stopping im.majo.mikufans ... finished inst`。即崩溃由设备上的第三方任务清理器强停模块进程造成，不是用例失败；该机环境下无法得到干净的 instrumentation 退出码。

## 入口与直接下载（Android 15）

- 重新安装模块后，模块处于 stopped 状态，宿主读取设置 Provider 失败（`Failed to find provider info for im.majo.mikufans.settings`、`process is bad`）。启动一次模块界面（`im.majo.mikufans/.SettingsActivity`）后恢复；这不是代码缺陷，但换装模块后需先打开一次模块应用。
- 宿主普通播放页工具栏出现 `content-desc=导出视频` 按钮；点击弹出「下载当前分 P／导出已有缓存／取消」菜单。
- 「下载当前分 P」→ 确认框（不再承诺档位）→ SAF → 保存 → 进度 → 完成：
  - 产物 37,283,359 字节，`ffprobe`：H.264 480×360 + AAC 44.1 kHz 双声道，时长 1057.74 s（与源 00:17:37 一致）；`ffmpeg -f null -` 完整解码退出码 0（null muxer 对源 DASH 时间戳的重复 DTS 有告警，无解码错误）。
  - 持久化状态 `mikufans_export.xml`：`source=DIRECT bvid=BV1MW411H79p aid=18994029 cid=30988039 status=DONE`。

## SAF 取消（此前未验证项）

- 在文件选择器中按返回：弹出 Toast「已取消。」，`dumpsys notification` 捕获到 `TextToastRecord ... text=已取消。`；未生成任何文件，页面保持原样。截屏取证时 Toast 可能已消失，应以 Toast Queue 或更快的截屏确认。

## 重名／已有目标（此前未验证项）

- 受控预存 8 字节同名文件（`Download/小甲鱼—《零基础入门学习Python》.mp4`，sha256 `962f85a2…`），再用同名导出。
- Android 15 的 DocumentsUI 自动把新文件改名为 `… (1).mp4`，原文件大小与内容不变；模块向返回的新 URI 写入 37,283,359 字节。
- 结论：在本机 DocumentsUI 上重名不会覆盖原文件。但 `SafResultClassifier` 只校验 result code、`content` scheme 与写权限，并不自行识别「已有目标」；若某个第三方提供程序在 `ACTION_CREATE_DOCUMENT` 中返回已有文档 URI，模块将直接 `openFileDescriptor(uri, "rw")` 写入。该风险仍未验证。
- 文件选择器里的建议名来自 `EXTRA_TITLE`，不代表磁盘上已有同名文件。

## 锁屏继续（Android 15 对照）

- 保存后立即按电源键，`mWakefulness=Dozing`；100 秒后设备仍 Dozing，产物已完整（37,283,359 字节），宿主进程存活。
- 覆盖约 1 分钟量级任务；30 分钟唤醒锁上限后的行为仍未验证。

## 本轮仍未覆盖

- 旋转期间进行中的任务（Android 11 已实测；本机未测）、锁屏中取消、进程被系统回收后的中断提示与重试（Android 11 已实测）。
- 提供程序拒绝 `rw`、写入中途失败、空间不足、非 DocumentsUI 提供程序。
- 非普通／未知类别／DRM／预览／受限账号内容的拒绝样本。
- 分 P 切换后的身份同步（`archiveRepository.d()` 与缓存列表）与分屏多页面隔离。
- API 26–29、其他宿主版本、通知权限（本实现不发通知，未使用前台服务）。

## 清理

- 删除 Download 中的测试视频与同名占位文件，删除 `/sdcard` 的 UI dump 与截图。
- 卸载测试 APK；以备份 APK 降级覆盖安装回 v1.0.3-185；未改动 LSPosed 配置。模块偏好文件 `bbzq_settings.xml` 修改时间仍为 2026-12-09 10:56，未被测试改写。
- 终止宿主主进程、关闭屏幕。播放历史与宿主自身日志无法完全回滚。

## 第二轮尝试：互动视频样本限制

再次安装同一构建后，P1 的入口与导出仍可用（又完成一次直接下载，产物 37,283,359 字节）。尝试在页内切到 P2 后，宿主进入互动播放器：整个顶部工具栏（返回、听视频、投屏、更多及模块注入的导出按钮）消失，只余弹幕输入与播放区。切回 P1、重新打开深链、甚至强杀宿主进程后重开，该样本仍停留在无工具栏状态。因此：

- 「分 P 切换后的身份同步」在 Android 15 上未能完成验证，样本本身在非 P1 分 P 上不提供工具栏入口；
- 「进程被终止后的中断提示与重试」本轮也无法重新发起任务（入口不可达），以 Android 11 的既有实测为准；
- 这是宿主行为（原生按钮同样消失），不是模块入口注入的回归。现场已恢复 v1.0.3-185、移除测试 APK、清理产物并休眠。

## 修复后的设备复验（2026-12-10 20:2x，v1.0.3-202）

在同一 `xagapro` 设备上安装含四项修复的构建后逐项复验：

- **#1 设置同步降级**：切换「减少遥测上报」→ 提示「已保存，修改后重启哔哩哔哩生效。」，开关保持新状态、不回弹。
- **#2 直接下载回退链**：`BV1mqkezPECV` / cid 44113265053 以前报 `TRACK_UNSUPPORTED`；现在进入确认框并成功导出，产物 8,026,140 字节，H.264 852×480 + AAC 48 kHz 双声道，219.38 s，持久化状态 `status=DONE`。公开源对该视频确实提供 H.264/AAC。
- **#3 能力开关**：设置页「下载功能」分组下可见「视频导出」开关（位于首屏下方，需要滚动）。
- **#4 入口按钮**：入口尺寸取相邻「更多操作」按钮的实测值（32dp 兜底），与宿主图标等高、不再被屏幕边缘裁切；尺寸换算由新增单测覆盖。
- 设备保留该测试构建（v1.0.3-202）供用户继续试用；Download 中的测试产物已删除。
