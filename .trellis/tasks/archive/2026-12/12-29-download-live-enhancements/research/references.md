# 规划依据

[BBZQ e1ad310](https://github.com/HSSkyBoy/BBZQ/tree/e1ad310d62710248e81c8084dfe4290ead947a24/app/src/main/java/io/github/bbzq/feats) 的 VideoStatsOverlayController 展示画质，VideoDownloadManager 并行下载，LiveReservationHook 与 LiveRoomQoePopupHook 提供类名线索。沿用本项目会话、地址校验、存储和署名规则。国际版 base.apk 已静态核对类和方法，尚未确认调用方与自动弹窗的关系。

UI/UX Pro Max 检索 Android Views video download quality picker progress dialog live popup settings accessible minimal native。采用系统字体、清晰层次和主题强调色。网页首屏和 3D 动效不适合宿主弹窗。沿用 Android Views，交互热区至少 48dp，正文对比度目标 4.5:1，文字和选中状态可读，焦点顺序跟随界面。检查夜间、横屏、大字、返回键和重复点击。

android-conventions.md 超过自动注入长度。执行和复核时直接读取完整文件相关段落，特别是第 411–418 行的导出约束。

## 3.20.4 本地 APK 调用边界

2026-12-29 用 jadx --single-class 检查 archive/apks/bilibili-international-3.20.4/base.apk。LiveReservePopWindowManager.g 检查屏幕模式与 showReserveDetail，既更新已有窗口，也可调度展示。需继续区分主动请求和自动展示。i 调用 LiveReverseCalendarDelegate 处理日历，不拦截。LiveRoomUserResearchCardServiceImpl.ft 通过 room bridge 分发 Ee() 取得的调研数据，C4 负责调研回传，保留后者。以上为静态依据。
