# 屏蔽直播预约与满意度调查弹窗

## 范围与依据

按父任务顺序在下载增强后推进，可独立验证。BBZQ e1ad310 的 LiveReservationHook 和 LiveRoomQoePopupHook 提供参考。国际版 3.20.4 的 base.apk 中存在 LiveReservePopWindowManager.g、i 和 LiveRoomUserResearchCardServiceImpl.ft，静态匹配尚不能证明触发场景。现有 LiveRoomHook.kt:37 处理关注、互动、弹幕投票卡。

## 要求与验收

- [x] 开启后阻止自动弹出的直播预约与满意度调查，关闭时保留宿主行为。分别记录两类弹窗的开关对照和实际命中。
- [x] 不影响用户主动预约、正常播放、评论互动和现有直播净化功能。某一类入口失配时其余功能仍可用。
- [x] 未触发的真实场景单列，不能仅凭安装日志认定屏蔽成功。
- [x] 沿用「屏蔽直播互动弹窗」并更新说明，保留原设置值和默认关闭行为。原先开启的用户升级后同时屏蔽这两类自动弹窗，不新增开关。

## 归档结论

2026-12-30 用户批准按[集成验收记录](../12-29-download-live-enhancements/verification.md)所列范围归档。勾选表示已按该范围接受，未覆盖项及文件清理限制仍保留。工作提交 `1f8428b`。
