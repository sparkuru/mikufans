# 宿主视频下载服务的静态生命周期

2026-12-09 对归档国际版 3.20.4 APK 做有界只读反汇编。以下是静态调用候选，不代表这些路径已在设备上命中，也不代表可以安全将独立导出作业挂入宿主服务。目标 APK SHA-256 为 `2e4726395b401fb3df72715aed1f13cb60b8674582b320b6ac6e7c5d2fc28aba`；`classes.dex`、`classes22.dex`、`classes28.dex` 分别为 `2f3da891ed9687bf11f57f9d9aa570de4819fe7b9bcb5bf8c645b5da9c094769`、`af8c147e72e898ec8cd2f1eed00894a5beea37f02a7b086ca8a4068e0ec4a39b`、`2ad821b3e4590b5beac28771485623ca787076e4113ba40579d7d78be02975d6`。下列偏移来自对应 DEX 的 `dexdump` 输出，不是 APK 文件绝对偏移。

- `classes22.dex` 的 `eu2/a.F(Context)` 在 `0x4810f2` 调用 `startService`；`eu2/a.b(Context)` 在 `0x4806b2` 绑定服务。`VideoDownloadService.onCreate` 位于 `0x424a18`，创建工作线程、Messenger 和下载管理器并检查初始化；`onBind` 位于 `0x42443c`，返回 Messenger binder；`onStartCommand` 位于 `0x424514`，处理 Intent 后返回 1。宿主仍受 Android 的后台服务启动限制。
- 条目状态回调通过 `vu2/f.q` 委托通知接口；`classes28.dex` 存在 `sl3/f.c` 到 `tv/danmaku/bili/services/videodownload/utils/o.n` 的实现链，后者使用宿主通知并调用 AndroidX 前台服务兼容层，通知类型为 `dataSync`。某些异常被捕获后返回，不能把包装器日志或服务内部标志当作系统前台提升成功的证明。关键指令包括 `0x42554e`、`0x4ca3cc`、`0x1c9a74`、`0x2ed8c8`；还需实测运行时实现、系统前台状态与通知。
- `VideoDownloadService.b0` 按宿主管理器与内部队列状态决定是否 `stopSelf()`；另起的模块线程未必计入这些条件。条目状态变化及 `onDestroy` 还可能停止前台状态、关闭宿主下载执行器、更新任务并清理 handler。关键偏移包括 `0x425238`、`0x424b1c`、`0x424b26`。不能为模块自己的任务随意停止宿主服务或覆盖其通知。
- `ServiceCustomizableAction.e` 可遍历和操作宿主管理的下载条目，还可能写入条目字段；名字中的 customizable 不证明它是隔离的通用导出队列。

下一步先以独立临时 libxposed 模块只读验证宿主内来源。若继续评估后台复用，只旁观公开测试缓存自然执行时的服务创建、绑定、实际前台状态、通知及结束；比较样本哈希，不向宿主服务发送自定义消息，也不主动停止它。此观察仍不能代替对并发、锁屏、取消及用户已有下载的验证。

## Android 11 受控缓存观察

2026-12-09，在 `rk3568_firefly_aioj`、宿主 3.20.4 上，先清理任务创建的 P1／P2 缓存并确认数据库回到 0 条，再通过宿主原界面缓存公开样本 P2（AID 18994029、CID 30988040）。以 `dumpsys activity services` 观察实际声明的 `com.bilibili.videodownloader.service.VideoDownloadService`：41 次采样均存在服务记录，其中 24 次含 `isForeground=true`，另外 17 次未输出该字段；服务进程 PID 为既存的 `:download` 进程 3960。P2 条目完成。采样前启动、完成与每次状态的精确事件顺序未逐项保存，字段省略不能单独证明 false；这证明该次宿主自身缓存过程中曾观察到前台服务，不证明模块自己的独立下载或导出线程可持续复用它。

首次观察误以静态工具类的包名拼接服务类名，导致 0 条有效服务样本；该次结果无效，不作为服务未进入前台的证据。随后以设备实际 `ServiceRecord` 确定上述组件名，并重新创建本任务 P2 样本进行本节观察。尚未验证通过用户文件选择器获得的授权、独立模块任务、进程销毁、并发或锁屏下的宿主服务行为，也未向该服务注入自定义消息。
