# 遥测路径初步调查

## 范围与方法

- 用户于 2026-12-04 确认首批范围为行为统计、性能指标和崩溃报告，并保留登录、内容加载、播放进度等正常业务通信。
- 目标 `archive/apks/bilibili-international-3.20.4/base.apk` 的 SHA-256 为 `2e4726395b401fb3df72715aed1f13cb60b8674582b320b6ac6e7c5d2fc28aba`。APK 共含 29 个 `classes*.dex`；此处只检查了与候选名称匹配的部分 DEX，未分析 native 库、WebView 脚本或全部宿主进程。
- `unzip -p` 提取相关成员，使用项目已有 Android SDK build-tools 37.0.0 的 `dexdump -d` 在离线、只读、非 root、无额外 Linux capabilities 的临时 Docker 容器中查看字节码。工具 SHA-256 为 `860eac6a099ae2b3f0e39a1c7e43272f8bab48440c19a941e3fc87de099d7bd6`；临时容器基于本机 `debian:bookworm-slim` 的镜像 `sha256:43f84a0b210f98845ef003912981774c95efe439eaa4b1cb62cf803fd46fc82a`。静态材料不代表对应路径已经在设备执行。
- REA 会话 `dba6970d-688b-4679-8f61-cd3c79d8309d` 保存在 `/tmp/mikufans-telemetry-rea/`；其 Android DEX 语义适配器未验证且默认镜像不存在，因此以下字节码是另行隔离执行 SDK 工具后导入的材料，不是 REA 引擎反编译结果。`/tmp` 不是持久归档。
- Android 11 `rk3568_firefly_aioj` 开发板可通过 `192.168.9.14:5555` 访问；宿主为 `com.bilibili.app.in` 3.20.4，versionCode `8230800`，已安装 `im.majo.mikufans`。本轮只读取了包信息、进程状态和诊断日志标签计数；未修改宿主数据或设置，也未抓取网络负载。三个日志计数行中没有可确认的上报记录，不能证明上报发生或未发生。

## 静态证据

| 路径 | 观察 | 仍需确认 |
| --- | --- | --- |
| InfoEyes | `classes15.dex` SHA-256 `adb144738957588ef7b86cad0dd08666799d942011683b6afa7e7b9517fda5e5`。`ee1.c.b()` 将 `InfoEyesEvent` 整理成批次并用 `ee1.c.d()` 返回的 `https://data.bilibili.com/log/mobile?android` 初始化记录；`com.bilibili.lib.infoeyes.k.f(j)` 使用 `URL.openConnection()`、写入输出流并读取响应。REA 证据 `a7a70fdad8e8b242df3d`、`be19f8f9e5afa234036d`。 | 事件批次的具体用途及与业务请求的关系尚未逐项确认；不能仅凭域名封锁全部请求，也不能将任意返回值替换为 `null` 而假设调用方能够处理。 |
| Dataflow | 同一 DEX 的 `li1.a.a(int)` 有 `dataflow.biliapi.com/log/pbmobile/realtime?android` 和 `unrealtime?android` 两个候选地址，并允许配置覆盖。 | 调用方、事件类型、实际请求及业务影响尚未确认，不应假设它与 InfoEyes 或所有行为统计等价。 |
| APM | `classes17.dex` SHA-256 `78d340fecd97e4294d4d42e8eed4df1d277e710932d241bafda1268b7e40f378`。`APMRecorder.e(String)` 构造 `apm_na` 数据并调用 `g(byte[])`；后者通过 `HttpURLConnection` POST 到 `https://api.bilibili.com/open/monitor/apm/report`。`f()` 在发送函数返回后清空内存队列。REA 证据 `58dd6791221cfd88c016`。 | `g()` 读取响应，并在响应非空时调用 `m(String)`；该方法解析 `data`，更新和持久化 APM 配置。若跳过发送，配置可能不再刷新，应验证队列、内存和相关页面。此类只覆盖已识别的一个 APM 子系统。 |
| Bugly | `classes13.dex` SHA-256 `4b3be09bfec11cd1614e0e83e6dac668c4fff10789a97dc293548e2cc567bb47`。`b91.d.f(Context, b91.a)` 调用 `CrashReport.initCrashReport(...)`，随后在 `CrashModule.hasInitialized()` 为假时直接调用 `CrashModule.init(...)`；仅跳过前者会走到后者。其他类还调用 `postCatchedException`。REA 证据 `0a76e7c9c4d7fd1ffb15`。 | 初始化时机、其他进程和其他崩溃收集器尚未验证；需要验证关闭后的调用方安全性以及已有队列的处理方式。不得通过实际制造未授权的崩溃报告污染远程服务。 |
| Firebase Analytics | `classes20.dex` 定义 `FirebaseAnalytics`；`classes16.dex` 的 `zz0.r` 调用其 `getInstance` 和混淆后的 `a(String, Bundle)`。当前类定义中未看到公开的 `setAnalyticsCollectionEnabled`，不能直接套用文档中的 API 名称。 | 自动事件、初始化时机、其他调用入口以及不持久改变宿主设置的关闭方式尚未确认；仅禁用 `zz0.r` 不能证明自动收集已停止。 |

官方 [Firebase Android 数据收集说明](https://firebase.google.com/docs/analytics/android/configure-data-collection) 说明可通过配置或 API 控制 Analytics，但这些设置的持久性以及目标 APK 实际导出的接口必须分别核对。公开的 [AnyProxy 讨论](https://github.com/alibaba/anyproxy/issues/545) 曾展示类似 Dataflow 地址，但其样本为 iOS，不能作为 Android 3.20.4 运行行为的证明。

进一步检查发现，`zz0.r.a(String)` 写入 `FirebaseTracker` 事件日志后调用 Firebase 事件方法；`zz0.k.a(String)` 通过接口调用它。这支持其作为显式行为统计的候选，但不覆盖 Firebase 的自动事件。`CrashReport.postCatchedException(Throwable, Thread, boolean)` 在 `CrashModule.hasInitialized()` 为假时直接返回；这只是其中一个 API 的静态行为，不代表其他调用方都安全。

## 开发板动态基线

在 Android 11 开发板使用同签名、同 versionCode 162 的临时模块，注册六个只记录类别与前 3 次调用计数的探针；没有读取方法参数，也未改变结果。宿主冷启动后，InfoEyes 两种调度方法、`APMRecorder.g(byte[])`、`b91.d.e(Context, b91.a)`、`CrashModule.init(...)` 和 Firebase 事件方法均报告注册成功；启动期间观察到 Bugly 包装器和底层初始化各命中一次。首页及打开项目以前使用的公开视频样例时，其余探针未观察到命中；这不证明这些路径不会运行，且诊断日志有短暂缓冲区覆盖，部分场景使用持续过滤读取。

试验前备份的模块 APK SHA-256 为 `efcec4ed2caad407407931164e0959122fa9b72ddcb6b03b11f7302fe98664d7`，诊断后已原位恢复，并以设备上的 APK 哈希确认一致；同时停止了仍载有探针的宿主进程。账户与模块偏好未清除。临时探针源码已移除，未提交。

## 实现阶段追加证据

`b91.d.e(Context, b91.a)` 在调用内部 `f` 后保存应用上下文；因此实现拦截内部 `f` 并保留外层调用。设备上开启和关闭时外层上下文均存在，关闭时观察到 `CrashModule.init`，开启时当次未观察到该初始化。另以搜索触发 Firebase 显式事件，以自然刷新触发 APM 发送，并记录开关对照及队列状态。完整结果、边界和人工审阅项见 [验证记录](../verification.md)。
