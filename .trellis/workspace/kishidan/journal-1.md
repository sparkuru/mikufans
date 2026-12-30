# Journal - kishidan (Part 1)

> AI development session journal
> Started: 2026-11-27

---



## Session 1: 实现并归档国际版更新拦截
<!-- trellis-session: v=2 fp=ee252632f66ea0c6 -->

**Date**: 2026-11-27
**Task**: 实现并归档国际版更新拦截
**Branch**: `master`

### Summary

实现默认开启且可关闭的更新拦截，在 Android 11 上验证自动、手动及受控强制更新，并记录设置同步与未覆盖路径。用户已知悉限制并授权归档。

### Main Changes

- 新增目标版本更新 hook、设置同步处理与聚焦回归测试。

### Git Commits

| Hash | Message |
|------|---------|
| `ea4e37c` | feat: block updates for Bilibili International 3.20.4 |

### Testing

- [OK] debug 构建和 17 项 JVM 单元测试通过；设备对照通过；既有 lintDebug 基线为 79 错误、48 警告。

### Status

[OK] **Completed**

### Next Steps

- 创建并规划既有 Android Lint 问题修复任务。


## Session 2: Fix Android Lint backlog
<!-- trellis-session: v=2 fp=6e64e937afdb2d7c -->

**Date**: 2026-11-27
**Task**: Fix Android Lint backlog
**Branch**: `master`

### Summary

Resolved lint errors, aligned minSdk 26 and recorded accepted device coverage limits.

### Main Changes

- Aligned Android 8.0 and libxposed API 102 minimums; fixed navigation and compatibility paths.

### Git Commits

| Hash | Message |
|------|---------|
| `91247d872d60fde7300f913c2deafb02d1a55d51` | fix: resolve Android lint compatibility issues |

### Testing

- [OK] lintDebug: 0 errors, 12 documented warnings; testDebugUnitTest: 18 passed; assembleDebug passed.
- [OK] Android 11 final APK smoke test; Android 16 earlier build back navigation and host entry.

### Status

[OK] **Completed**

### Next Steps

- Validate API 26–29 and an Android 8.0 framework when devices become available.


## Session 3: 完成 mikufans rebrand
<!-- trellis-session: v=2 fp=f28dd5f938a32842 -->

**Date**: 2026-11-27
**Task**: 完成 mikufans rebrand
**Branch**: `magical-mirai`

### Summary

完成品牌、图标、入口和构建命名更新；用户接受已记录的验证限制并授权归档。

### Main Changes

- 保留应用 ID、偏好和上游归属；修复不同系统主题及横屏安全区域。

### Git Commits

| Hash | Message |
|------|---------|
| `385cb547dbcf26320a5e8a5a1d3e14c13574108d` | feat: rebrand module as mikufans |

### Testing

- [OK] 离线 debug 构建、22 项单元测试和 Lint 通过；release 命名使用调试签名验证。
- [OK] Android 11、15、16 完成原位升级与界面检查，Android 11 验证宿主设置入口。

### Status

[OK] **Completed**

### Next Steps

- 保留 API 26–29、实际分享目标、正式发布签名和图标性能的未验证限制。


## Session 4: 修复分享短链净化
<!-- trellis-session: v=2 fp=21fdf82bdc36c0be -->

**Date**: 2026-11-30
**Task**: 修复分享短链净化
**Branch**: `magical-mirai`

### Summary

完成短链定位参数保留及自由复制兼容修复；用户接受覆盖限制并授权归档。

### Main Changes

- 修复 b23.tv 和 bili2233.cn 的定位参数合并及解析失败回退。
- 修复自由复制资源不可见、分享文本和对话框复制兼容问题。

### Git Commits

| Hash | Message |
|------|---------|
| `7a7a4dd` | fix: preserve Bilibili short-link locators |

### Testing

- [OK] Debug 构建通过；28 个 JVM 测试和 20 个 Android 用例通过；Lint 0 错误、13 条既有警告。
- [OK] Android 11 国际版 3.20.4 验证实际视频分享、两种实链及自由复制；其他设备、自动生成时间分享和慢网络仍未覆盖。

### Status

[OK] **Completed**

### Next Steps

- 按 guided 模式等待用户选择其余 11-27 子任务。


## Session 5: 复制动态中的第三方完整链接
<!-- trellis-session: v=2 fp=4200dd23fe1ae417 -->

**Date**: 2026-12-02
**Task**: 复制动态中的第三方完整链接
**Branch**: `magical-mirai`

### Summary

为国际版 3.20.4 动态正文增加默认关闭的第三方完整链接复制，保留 Bilibili 站内跳转。

### Main Changes

- 商品节点读取宿主 goods.jumpUrl，其他节点读取正文 URI；复制过程兼容分享净化和自由复制。
- 用户接受动态列表、转发、特定 URI 包装与其他 Android 版本尚未实测的限制，任务已单独归档。

### Git Commits

| Hash | Message |
|------|---------|
| `a8075c1` | feat: copy complete dynamic external links |

### Testing

- [OK] 41 项 JVM 测试及 25 项 Android instrumentation 通过；lint 0 错误、13 警告；Android 11 实机验证淘宝、京东、微信网页及站内跳转。

### Status

[OK] **Completed**

### Next Steps

- 等待用户选择后续任务；现有 readme.md 改动不属于本次提交。


## Session 6: Support purchased emoticon panels
<!-- trellis-session: v=2 fp=5327326c294feddd -->

**Date**: 2026-12-02
**Task**: Support purchased emoticon panels
**Branch**: `magical-mirai`

### Summary

Add scoped compatibility for the International 3.20.4 comment emoticon panel; the user confirmed sending an owned emoticon and accepted the documented limits.

### Main Changes

- Add a default-off synchronized switch and limit identity adjustments to the verified panel request.

### Git Commits

| Hash | Message |
|------|---------|
| `0999eae` | feat: support account emoticon panels |

### Testing

- [OK] 48 JVM tests, lintDebug and debug APK builds passed; Android 11 regression runner passed 29/29.
- [OK] Android 11 on/off and Android 16 supplementary checks passed; the user reported a successful owned-emoticon send.

### Status

[OK] **Completed**

### Next Steps

- Telemetry remains in planning; unowned-entitlement rejection and other host or Android versions remain unverified.


## Session 7: Reduce selected telemetry
<!-- trellis-session: v=2 fp=4d21dd9ffcd250f2 -->

**Date**: 2026-12-04
**Task**: Reduce selected telemetry
**Branch**: `magical-mirai`

### Summary

Implemented and archived default-off telemetry reduction for International 3.20.4; the user accepted the recorded coverage and APM limitations.

### Main Changes

- Narrow Firebase explicit events, APM reporting and Bugly initialization with version, process and settings guards.

### Git Commits

| Hash | Message |
|------|---------|
| `4687ab4` | feat: reduce selected telemetry on international app |

### Testing

- [OK] 54 JVM tests, 29 Android regression cases, lint and debug builds; Android 11 on/off, settings and playback checks.

### Status

[OK] **Completed**

### Next Steps

- The parent BBZQ feature task retains separate integration acceptance.


## Session 8: Five-feature integration acceptance
<!-- trellis-session: v=2 fp=0c1ceba58a2a5372 -->

**Date**: 2026-12-05
**Task**: Five-feature integration acceptance
**Branch**: `magical-mirai`

### Summary

Completed parent integration acceptance and archived the five-feature task after the user accepted documented coverage limits.

### Main Changes

- Recorded combined device evidence, preserved child task limits, and restored the original module and settings.

### Git Commits

| Hash | Message |
|------|---------|
| `d2dff32` | chore: record five-feature integration review |

### Testing

- [OK] 54 JVM tests, 29 Android regression cases, lintDebug with 0 errors and 13 warnings, and debug APK builds passed.
- [OK] Android 11 combination checks covered public video playback, purified sharing, dynamic copy feedback, in-app navigation, and the purchased emoticon panel.

### Status

[OK] **Completed**

### Next Steps

- Later README proposals remain unplanned; choose and scope any subsequent work separately.


## Session 9: 实现 Bilibili 空降助手
<!-- trellis-session: v=2 fp=abd1d8e85dc2c4a1 -->

**Date**: 2026-12-05
**Task**: 实现 Bilibili 空降助手
**Branch**: `magical-mirai`

### Summary

完成国际版 3.20.4 播放器适配和原社区接口兼容；上游停服期间以受控数据验证。

### Git Commits

| Hash | Message |
|------|---------|
| `59e7598e8dfaee017d9284fd96210aeda6366821` | feat: implement Bilibili skip assistant for 3.20.4 |

### Testing

- [OK] 58 JVM tests; 34 Android regression cases; lint 0 errors; Android 11 automatic/manual/markers/disabled/multipart fixture checks.

### Status

[OK] **Completed**

### Next Steps

- 若兼容服务恢复，补测真实社区数据。


## Session 10: Integrate historical skip data
<!-- trellis-session: v=2 fp=1498cadb836ddda2 -->

**Date**: 2026-12-05
**Task**: Integrate historical skip data
**Branch**: `magical-mirai`

### Summary

Add single-part, manual-only historical skip suggestions with source provenance and live Android 11 verification.

### Main Changes

- Prioritize the original API and verify BV, current CID, and single-part metadata before reading BSB Browser history.
- Bound and validate historical data, preserve category settings, and protect stale playback actions.

### Git Commits

| Hash | Message |
|------|---------|
| `6ead5a187c53e8cf16dd0dfdfbca9460cd72ee5d` | feat: integrate historical skip suggestions |

### Testing

- [OK] 62 JVM tests, 42 Android regression cases, debug builds, and lint passed; Android 11 real-data, multipart, disabled, and stale-prompt checks were recorded.

### Status

[OK] **Completed**

### Next Steps

- No additional work requested; historical original CID and future website availability remain unverified.


## Session 11: Fix Play recovery update redirect
<!-- trellis-session: v=2 fp=d517bbf544f349c9 -->

**Date**: 2026-12-07
**Task**: Fix Play recovery update redirect
**Branch**: `magical-mirai`

### Summary

Block the 3.20.4 Play recovery update startup path and record device verification limits accepted by the user.

### Main Changes

- Reuse the existing restart-scoped update setting for the optional recovery split.

### Git Commits

| Hash | Message |
|------|---------|
| `b5ec5585b37439429bcdfd4fe00cf720069ec3c5` | fix: block Play recovery update on startup |

### Testing

- [OK] 64 JVM tests, 42 Android regression cases, lint and debug builds passed; Android 15 startup and Android 11 setting comparison verified.

### Status

[OK] **Completed**

### Next Steps

- Phone setting-service synchronization and untested host paths remain documented in the archived task.


## Session 12: Fix follower list compatibility
<!-- trellis-session: v=2 fp=c13f8ace173f938a -->

**Date**: 2026-12-07
**Task**: Fix follower list compatibility
**Branch**: `magical-mirai`

### Summary

Restore the follower and following page with scoped main-process routing and a guarded top-inset correction.

### Main Changes

- Preserve relationship-page Intent data while routing the supported host version to its existing main-process WebView.

### Git Commits

| Hash | Message |
|------|---------|
| `91afc480d8c4a97be03738b9931e5919d0628f46` | fix: restore follower list in international app |

### Testing

- [OK] 67 JVM tests, 54 Android regression cases, lint and debug builds passed; Android 16 and 15 device checks passed.

### Status

[OK] **Completed**

### Next Steps

- The user accepted the recorded post-preflight launch-race limitation; other untested conditions remain in the archived verification record.


## Session 13: 配置导入导出与中断恢复
<!-- trellis-session: v=2 fp=93b1f40fb6dfe090 -->

**Date**: 2026-12-09
**Task**: 配置导入导出与中断恢复
**Branch**: `magical-mirai`

### Summary

实现设置备份、校验与中断后的本机快照同步，完成 Android 11 实机验证并按用户确认归档。

### Main Changes

- 加入系统文件选择器导入导出、白名单和中断恢复提示。

### Git Commits

| Hash | Message |
|------|---------|
| `8c68e7b1472404bb9b3dad4ac0add67801020893` | feat: add settings backup and recovery |

### Testing

- [OK] 96 项 JVM 测试、65 项 Android 回归，Lint 0 错误、16 条已有警告；宿主两态及进程中断恢复实测通过。

### Status

[OK] **Completed**

### Next Steps

- 按需继续维护，注意远端写入非原子且真实云文件和其他 Android 版本尚未实测。


## Session 14: 视频导出：后台运行、文件名前缀、评论区隐藏、原生入口
<!-- trellis-session: v=2 fp=fd7d0bfd1e70f5a2 -->

**Date**: 2026-12-11
**Task**: 视频导出：后台运行、文件名前缀、评论区隐藏、原生入口
**Branch**: `magical-mirai`

### Summary

按 2026-12-11 实机反馈完成四项修订：进度对话框可后台运行（返回键同样只收起，取消仅显式触发），系统允许时提供进度/结果通知；建议文件名加【UP主昵称】前缀并在读取失败时回退；评论区显示时隐藏工具栏入口；入口移到“更多操作”左侧并完整复制原生按钮的尺寸、边距、背景、tint 与缩放。survey 证据见 research/ui-feedback-2026-12-11.md。验证：lintDebug assembleDebug testDebugUnitTest 通过（300 项单测 0 失败）；xagapro (Android 15) 实测入口对齐、评论区切换、文件名前缀、后台继续写出 8 MB MP4 及结果通知。未直接覆盖：ongoing 进度通知、attach 后撤销、通知深链点击、产物解码。

### Git Commits

| Hash | Message |
|------|---------|
| `51cfea4` | feat: match the native toolbar and keep exports running in the background |
| `58cab68` | docs(spec): capture host UI injection and background export lessons |
| `0edef16` | chore: record the 2026-12-11 export feedback and refresh the roadmap |

### Status

[OK] **Completed**


## Session 15: 发布 v1.0.3-211
<!-- trellis-session: v=2 fp=3e2453ea3c62dc7f -->

**Date**: 2026-12-11
**Task**: 发布 v1.0.3-211
**Branch**: `magical-mirai`

### Summary

按 release-this-dist 流程从 66c46e2 构建并发布正式版 v1.0.3-211：先 draft 核对资产，再经授权公开为 latest。确认发布脚本为特意删除，后续仅由 agent 加 skill 执行发布。

### Main Changes

- 纳入 v1.0.3-185 之后的视频导出/直接下载、设置备份恢复等改动；升级提示把最低版本改为 Android 8.1 (API 27)。
- 本地 annotated tag v1.0.3-211 指向构建提交，仅推送该 tag；远端 release 先建 draft，上传 APK/SHA256SUMS/LICENSE.txt 并逐项比对 digest 后才公开。
- 在开发规范中记录仅由 agent 发布的流程，明确不恢复 release.sh，并同步 mainline 的当前任务状态。

### Git Commits

| Hash | Message |
|------|---------|
| `fd3801503e91e782b9eb5a7b616b73eec398d1ac` | docs(spec): record the agent-only release process |

### Testing

- [OK] testDebugUnitTest 300 项通过；aapt 与 apksigner 校验包名、versionCode 211、versionName、minSdk 27、单一 v2 签名者与证书指纹。
- [OK] SHA256SUMS 本机校验通过；远端三个资产 digest 与重新下载的字节哈希一致，发布后匿名访问返回 200。

### Status

[OK] **Completed**

### Next Steps

- 视频导出的取消、锁屏、进程终止后状态与受限样本仍未验证，发布说明已声明。
- 后续发布前复用开发规范中的发布检查，发布脚本保持删除状态。


## Session 16: 动态与评论长按复制外链和商品链接
<!-- trellis-session: v=2 fp=1a9dd2c4d735889b -->

**Date**: 2026-12-16
**Task**: 动态与评论长按复制外链和商品链接
**Branch**: `magical-mirai`

### Summary

Android 15 验证动态商品、网页和视频置顶推广评论。11 项 JVM 测试和 1 项 Android 定向测试通过。普通评论外链和 comment2 尚未实测。

### Git Commits

| Hash | Message |
|------|---------|
| `ae5365f` | fix: copy external and product links on long press in feeds and comments |

### Status

[OK] **Completed**


## Session 17: 恢复竖屏视频默认进入详情页
<!-- trellis-session: v=2 fp=9228f67459e9e443 -->

**Date**: 2026-12-16
**Task**: 恢复竖屏视频默认进入详情页
**Branch**: `magical-mirai`

### Summary

在国际版 3.20.4 路由层恢复原开关。用户放行后台启动后设置同步恢复。303 项 JVM 测试通过，Android 15 验证首页开关对照、深链、评论、返回、横屏和手动全屏。直播与其他系统未实测。

### Git Commits

| Hash | Message |
|------|---------|
| `0efc8a4` | fix: honor the detail page preference for vertical video routes |

### Status

[OK] **Completed**


## Session 18: Long-press mall and short links
<!-- trellis-session: v=2 fp=cc5efadd7e4f2944 -->

**Date**: 2026-12-16
**Task**: Long-press mall and short links
**Branch**: `magical-mirai`

### Summary

Verified clipboard writes and success Toast on PLR110. Archived with outstanding comment and clipboard equality checks.

### Git Commits

| Hash | Message |
|------|---------|
| `506c155` | fix: copy mall and short links on long press and confirm clipboard writes |

### Status

[OK] **Completed**


## Session 19: Android 15 统一复制、冷启动同步与 README backlog 验收
<!-- trellis-session: v=2 fp=6bd8d3171ec504d5 -->

**Date**: 2026-12-17
**Task**: Android 15 统一复制、冷启动同步与 README backlog 验收
**Branch**: `magical-mirai`

### Summary

xagapro 国际版 3.20.4 三处正文复制、失败回退、模块进程退出、已有配置重启读取和 Thanox 阻止同步后的恢复均已核对。19 个任务按原范围归档。

### Git Commits

| Hash | Message |
|------|---------|
| `9b04381` | fix: surface unsynced local settings until a full remote write succeeds |
| `d1f27a4` | fix: unify selectable body copy and preserve link and share behavior |
| `13260c5` | fix: keep favorites responses out of bottom tab filtering |
| `df53299` | fix: track export stages and handle cancellation and target failures |
| `da73bb2` | feat: add shell-only local video queries and foreground export confirmation |
| `0d70cd0` | feat: prepare a single user-confirmed message for selected videos |
| `f99d386` | feat: restore regions and connect live controls, forwarding and local API settings |

### Testing

- [OK] JVM 324，Android 15 和 11 各 79 项，Lint 0 错误 21 警告。Android 11 仅设置端。

### Status

[OK] **Completed**

### Next Steps

- 真实发送须另行授权。待补首次 Vector 同步、直播互动与投票、其他手机适配。


## Session 20: 宿主登录态下载、播放器入口和导出弹窗
<!-- trellis-session: v=2 fp=d65b85fb98d8bbf1 -->

**Date**: 2026-12-25
**Task**: 宿主登录态下载、播放器入口和导出弹窗
**Branch**: `magical-mirai`

### Summary

在国际版 3.20.4 复用已有登录态下载当前分 P，保留匿名回退与只读缓存导出。播放器入口随控件显隐，更新首层弹窗。用户同意按已验证范围归档。

### Git Commits

| Hash | Message |
|------|---------|
| `afd06bb` | feat: prefer host-session video downloads and refresh player export controls |

### Testing

- [OK] 导出 JVM 241/241，assembleDebug 通过，Lint 0 错误、30 警告。Android 15 单 P 授权 1080P 与匿名 480P 完整解码通过，最终包验证了弹窗分支。

### Status

[OK] **Completed**

### Next Steps

- 多 P、下载中取消、登录失效、已有缓存完整导出及深色、横屏和大字号未在本轮实机复测。


## Session 21: 下载画质选择、并行传输和直播弹窗净化
<!-- trellis-session: v=2 fp=588625c019f2ecf6 -->

**Date**: 2026-12-30
**Task**: 下载画质选择、并行传输和直播弹窗净化
**Branch**: `magical-mirai`

### Summary

三项功能均已在国际版 3.20.4 实施，用户同意按记录范围归档。

### Git Commits

| Hash | Message |
|------|---------|
| `1f8428b` | feat: select video quality, download tracks in parallel and filter live popups |

### Testing

- [OK] 导出 JVM 261/261、直播预约 2/2，构建通过，Lint 0 错误、28 警告。Android 15 两份视频完整解码，验证取消、后台返回、直播预约和调查事件。

### Status

[OK] **Completed**

### Next Steps

- 保留通知、完整缓存及调查关闭对照缺口。取消可能留下目标文件，画质档位与编码尺寸可能不同。


## Session 22: Hook 健康与诊断
<!-- trellis-session: v=2 fp=f8fb92878122c204 -->

**Date**: 2026-12-30
**Task**: Hook 健康与诊断
**Branch**: `magical-mirai`

### Summary

三进程独立保存与手动刷新，脱敏导出和清空。Android 15 验证 Binder 通道、离线历史及清空后新回调。JVM 406 项通过，Lint 0 错误、29 警告。用户已确认验收范围。

### Git Commits

| Hash | Message |
|------|---------|
| `7faac57` | feat: track per-process hook health and export sanitized diagnostics |

### Status

[OK] **Completed**


## Session 23: Android 15 回归与国际版三项广告适配
<!-- trellis-session: v=2 fp=8bc0b7bf3c6b0b05 -->

**Date**: 2026-12-30
**Task**: Android 15 回归与国际版三项广告适配
**Branch**: `magical-mirai`

### Summary

完成 7 项回归，恢复首页、详情、Chronos 注册。定向 JVM 32 项和真机受控断言 46 项通过，真实投放未命中。临时探针已撤回，原包与设置已恢复。

### Git Commits

| Hash | Message |
|------|---------|
| `5b10ad5` | fix: restore international 3.20.4 feed, detail and Chronos ad filters |

### Status

[OK] **Completed**
