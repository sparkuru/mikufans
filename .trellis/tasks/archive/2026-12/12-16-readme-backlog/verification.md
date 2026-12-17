# Android 15 验收汇总

2026-12-16，xagapro，国际版 com.bilibili.app.in 3.20.4 / 8230800。Mikufans 1.0.3-222 调试包已覆盖安装，设备与本地产物 SHA-256 一致，均为 `2f030c0bfc4c4672279604a053b50b3df7ff21518528bb7f052527374d94f255`。

下列测试按阶段执行，完整回归对应早期构建。hako 离线执行 assembleDebug、testDebugUnitTest、assembleDebugAndroidTest 和 lintDebug 成功。JVM 304 项通过，Lint 0 错误、19 警告。真机 ShareLinkPurifierTestRunner 66/66 通过，临时测试包已卸载。

| 范围 | 结果与限制 |
| --- | --- |
| [收藏夹](../12-16-favorites-info/verification.md) | 修复响应类型错误。6 条列表重进正常，161 条列表可滚动。本机模拟空响应保留页头，线上空收藏夹未测。 |
| [分区](../12-16-repair-regions/verification.md) | 加载失败时从宿主资源恢复 10 项，十项均可进入并加载内容，36 号已更名为知识。青少年模式和服务端成功路径未测。 |
| [批量转发](../12-16-batch-repost/verification.md) | 投稿页选三项后取消一项，预览两条，进入站内好友选择页后退出。合并为一条文字消息，需手动确认。未选人、未发送，模拟成功、冲突、过期与重复回执通过，未验证实际送达。 |
| [直播](../12-16-live-ui/verification.md) | [滑动](../12-16-live-swipe/verification.md)、[关注弹窗](../12-16-live-popups/verification.md)、[购物车](../12-16-live-cart/verification.md) 已验证。互动与投票未遇到样例，浮卡独立回调未证实。 |
| [本机 API](../12-16-server-mode/verification.md) | 公开信息、统计、分享数、评论、前台确认导出和状态查询。宿主已加载评论实测 5 页共 100 条，匿名评论后续页受限，无转发人名单。直接下载与缓存导出均验证音视频。开关已关闭，转发及样本已清理。 |
| [短链](../12-16-share-cleanup-review/verification.md)与[复制](../12-16-copy-failure-review/verification.md) | 分享和商品链接样例通过，未复现静默复制失败。旧评论覆盖有限。 |
| [遥测](../12-16-telemetry-review/verification.md) | 保留原有开启设置，观察到 Bugly、APM 和 Firebase 显式事件拦截。真机关停对照来自 Android 11，未核查全部网络流量。 |

本次仅在 xagapro 开启直播三项控制与批量转发。保留原始 README 工作区改动。真实发送前需另行征得用户确认。

## 各阶段记录（按时间先后排列）

分 P 和评论分页改动后，最新安装包 SHA-256 为 `e0b201af780bb488929e3da9b74614c9580c993235e8da300dfb5f4e491a0765`，已与 xagapro 核对。增量构建成功，Lint 0 错误、19 警告，[视频 API 受控测试](../12-16-server-mode/verification.md) 6/6 通过。移除测试包，重启国际版后确认进入 MainActivityV2。上文 304 项与 66 项结果来自此前版本。

[多 P 导出实测与进度修复](../12-16-video-export-api/verification.md) 后的安装包 SHA-256 为 `6885d17a16de1b6d1046cd3b3309a813b74e4c780285f19e5d90a3eb3b50d737`，与设备一致。导出相关 JVM 测试 200 项通过，Lint 0 错误、19 警告。

[多 P 缓存跨集导出](../12-16-video-export-api/verification.md) 通过。后续修复目标不可用和时钟回拨时的失败状态，ExportSessionTest 19/19，Lint 0 错误、19 警告。覆盖安装后设备与本地 SHA-256 均为 `a345311d9dab28227790bfff43d3dd478029f8acbb23b1302c65842696262aeb`，国际版启动到 MainActivityV2。

[本机 API 访问对照](../12-16-server-mode/verification.md) 中，模块普通应用 UID 三项请求均在连接阶段被系统拒绝，shell 可查询并唤起确认。已核对宿主统计值。评论总数 15 的样本只返回 3 条公开评论，partial 标志正确。此轮只更新测试和验收记录。

新增 [宿主已加载评论查询](../12-16-video-comments-api/verification.md)，Android 15 连续读取 5 页共 100 条一级评论。使用方式见 [API 文档](../12-16-server-mode/api.md)。构建通过，Lint 0 错误、19 警告。设备和本地 APK SHA-256 均为 `e4215afca75c44751d915bc8563bcb3f36e1a4e3b94f6fcb0ef04350514995ab`。关闭 API，移除临时转发并重启国际版。

[批量转发取消与结果反馈](../12-16-batch-repost/verification.md) 更新。真机连续两次返回均保留选择，未发送。两项结果判断测试通过，最终构建 Lint 0 错误、19 警告。设备和本地 APK SHA-256 均为 `4b7aaba0ffe231fc646dc72bd44754e382f8a3070495ca18e3a930a983919918`。

[分区补验](../12-16-repair-regions/verification.md) 已覆盖回退目录全部十项，修正 36 号旧名称。assembleDebug 成功，Lint 0 错误、19 警告。Android 15 与本地 APK SHA-256 均为 `b04067cf4a70da0c076ac2b4d241c192d0f6c667765d3fb0c333718d5ad2b6eb`。

[复制后确认](../12-16-copy-failure-review/verification.md) 已覆盖动态和评论，17 项 JVM 与真机 goods 组 1 项通过，Lint 0 错误、19 警告。覆盖安装后 Android 15 和本地 APK SHA-256 均为 `e177cbe8853f03d703925fc3aa00f46c913c01e99d0cc753397098c6da0c95ea`。

[分享时间定位修复](../12-16-share-cleanup-review/verification.md) 已在 Android 15 上核对 P3 与 37 秒定位。74/74 Android 回归通过，Lint 0 错误、19 警告，临时测试包已卸载。设备和本地 APK SHA-256 均为 `e3e2e3e69510749bda11092d3e9fd6224564732499b01a68cf6821fc61f7ddbd`。

[收藏夹空态对照](../12-16-favorites-info/verification.md) 已在 xagapro 完成。受控空响应显示「暂无内容」，恢复原包后同一收藏夹再次显示 6 条。设备 APK 哈希与测试前一致，未修改账号收藏。

[直播独立开关补验](../12-16-live-ui/verification.md) 完成防滑动和自动关注卡单开验证。结合此前购物单开和组合对照，三项均有独立样本。已恢复设备三项开启。未触发的卡片仍单独跟踪。

[Android 15 遥测类别诊断](../12-16-telemetry-review/verification.md) 观察到 Bugly、Firebase 显式事件和 APM 三处实际跳过，确认应用上下文、队列状态和播放进度。手机保持开启保护，关闭分支采用本地回调，未实际关闭保护对外上报。已恢复原包。

[视频信息与分享数边界](../12-16-video-info-api/verification.md) 已核对。Android video-api 组 10/10，Lint 0 错误、19 警告。设备和本地 APK SHA-256 均为 `42dad59c8c0a750f5a85515d00620678917c3f85ef8d4f3e4575d72b8ee3fe06`，移除临时转发和测试包，关闭 API 后重启宿主。

[前台视频查询](../12-16-video-info-api/verification.md) 已可独立读取宿主当前视频、分享数及一级评论，导出开关不影响查询。Android video-api 10/10，Lint 0 错误、19 警告，设备与本地 SHA-256 均为 `1aa724a18456f225967abf48c6193d9ea901f74cd2311ab400389fa1dac49e17`。已恢复视频导出开启与本机 API 关闭，移除转发和测试包。

[批量转发受控回执](../12-16-batch-repost/verification.md) 已在真机验证成功、冲突、过期与重复回执。未发送真实消息。恢复源码后重新安装并检查原生选择及返回路径。当前设备与本地 APK SHA-256 均为 `2f030c0bfc4c4672279604a053b50b3df7ff21518528bb7f052527374d94f255`。

## 2026-12-17 复测

xagapro 单次样本：

- 分区: 回退目录十项中点入知识区有内容。
- 收藏夹: 6 条收藏。
- 直播: 上滑留在原直播间。
- 复制分享: 未弹出正文框。
- 视频导出: BV1MW411H79p 导出 49064099 字节, H264 480x360, 视频 1440.6674 秒、音频 1440.781315 秒, FFmpeg -xerror 解码通过; 测试文件已从设备清理。
- 内存: 主进程 PSS 为分区 328112、直播 421303、导出后 525392、后台 466033 KiB; 单次样本不证明泄漏。

原 17 项按已有验收范围仍为 human-optional。真实发送、直播互动投票浮卡等未验证项保留。
