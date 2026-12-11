# Research: libxposed 宿主进程内的下载与导出路径

- Query: 用户指出 libxposed 可直接在目标应用中操作下载资源；核查本项目运行时是否支持这一方向、何时需要跨 UID，以及该方向的后台约束。
- Scope: mixed（仓库源码、既有受控设备观察、目标 APK 清单的只读元数据、Android 官方文档）
- Date: 2026-12-09

## Findings

### 执行身份：用户的判断是正确的

1. [`MikufansModule.kt:31`](../../../../app/src/main/java/im/majo/mikufans/MikufansModule.kt#L31) 识别目标包及进程；[`49–61`](../../../../app/src/main/java/im/majo/mikufans/MikufansModule.kt#L49) 在目标 `Application.attach` 后取得宿主 `Application`，再由 [`127–138`](../../../../app/src/main/java/im/majo/mikufans/MikufansModule.kt#L127) 启动 hook 运行时。[`RoamingRuntime.kt:49–54`](../../../../app/src/main/java/im/majo/mikufans/feats/RoamingRuntime.kt#L49) 将这个应用上下文及宿主 classloader 放入 `RoamingEnv`。被注入的代码在相应宿主进程里运行，遵循该进程的 UID、SELinux 域及应用已有权限；它不是以模块独立应用的 UID 去读取宿主资源。Android 官方的[应用沙盒说明](https://source.android.com/docs/security/app-sandbox)明确以 UID 和进程为隔离基础。
2. [`RoamingRuntime.kt:72–75`](../../../../app/src/main/java/im/majo/mikufans/feats/RoamingRuntime.kt#L72) 已为 `:download` 安装 `DownloadThreadHook`，[`77–105`](../../../../app/src/main/java/im/majo/mikufans/feats/RoamingRuntime.kt#L77) 为主进程安装播放器和其他 hook，[`118–125`](../../../../app/src/main/java/im/majo/mikufans/feats/RoamingRuntime.kt#L118) 明确区分进程。当前 `DownloadThreadHook` 只调整线程相关设置，不是导出器；这并不限制新增 hook 在宿主内只读已授权缓存或观察宿主媒体解析。
3. 先前设置 Provider 不可见及同 UID 只读模拟结果，仅说明那种**宿主调用模块 Provider** 的备选接口存在可见性问题；它没有证明 libxposed 无法读取宿主自己的媒体。普通进程内源读取不需先穿过模块 Provider。主进程与 `:download` 仍是两个独立的内存空间，即使通常共享宿主 UID；若把作业跨这两个进程移动，仍需考虑进程间交接和生命周期。

### 现有入口及宿主前台组件

| 本地文件 | 发现与用途 | 限制 |
| --- | --- | --- |
| [`FreeCopyHook.kt:44`](../../../../app/src/main/java/im/majo/mikufans/feats/hook/FreeCopyHook.kt#L44) | 宿主 `Application` 已注册 Activity 生命周期回调并追踪当前 Activity。 | 现有跟踪为复制功能实现，不能默认覆盖所有播放页。 |
| [`SkipVideoAdHook.kt:156`](../../../../app/src/main/java/im/majo/mikufans/feats/hook/SkipVideoAdHook.kt#L156)、[`:624`](../../../../app/src/main/java/im/majo/mikufans/feats/hook/SkipVideoAdHook.kt#L624) | 在宿主当前 Activity 的主线程添加原生 View 与点击入口已有实现模式。 | 空降助手本身受开关控制；新功能不能依赖该开关，真实目标页和可访问性还需验证。 |
| [`SkipVideoAdInternational3204.kt:21`](../../../../app/src/main/java/im/majo/mikufans/feats/hook/SkipVideoAdInternational3204.kt#L21) | 从宿主播放器对象读取 AID／CID 的适配已经存在；[设备记录](direct-runtime.md)观察到 P1/P2 的 UGC 与对应 CID。 | 需绑定用户点击时的当前分 P，对未知或非普通类别拒绝，不能因 BV/CID 存在即判定类别。 |
| [`SettingsActivity.kt:196`](../../../../app/src/main/java/im/majo/mikufans/SettingsActivity.kt#L196) | 模块应用已有 `ACTION_CREATE_DOCUMENT` 和结果处理交互参考。 | 它在模块自己的 Activity／UID，不能直接当作宿主 Activity 已接收结果或解决跨 UID 的证据。 |
| [`RelationWebHook.kt:20`](../../../../app/src/main/java/im/majo/mikufans/feats/hook/RelationWebHook.kt#L20) | 现有代码可在宿主内 hook Activity 的 `startActivityForResult` 方法。 | 尚无针对目标播放 Activity 的文件选择结果接收实现；请求码冲突、Activity 重建、Fragment 路由及回调仍待核验。 |

本次用 SDK Build Tools 37.0.0 的 `aapt dump permissions`、`aapt dump xmltree` 对归档的 `archive/apks/bilibili-international-3.20.4/base.apk` 做只读、CPU／地址空间／时间受限的清单检查，原 APK SHA-256 核对为 `2e4726395b401fb3df72715aed1f13cb60b8674582b320b6ac6e7c5d2fc28aba`。该宿主声明 `INTERNET`、`WAKE_LOCK`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_DATA_SYNC` 和 `POST_NOTIFICATIONS`；声明不等于运行时权限已经授予。清单中 `com.bilibili.videodownloader.service.VideoDownloadService` 为 `exported=false`、`android:process=":download"`、`foregroundServiceType=0x1`，该节点未声明 `isolatedProcess`。官方 [`ServiceInfo` 文档](https://developer.android.com/reference/android/content/pm/ServiceInfo#FOREGROUND_SERVICE_TYPE_DATA_SYNC)将值 1 定义为 `dataSync`；[Service 清单文档](https://developer.android.com/guide/topics/manifest/service-element)说明冒号进程为应用私有进程。

这些是**现有宿主可用组件的有力候选**，不证明可以把模块任意任务安全塞入该服务：必须先检查服务创建／启动／前台提升／停止及其现有缓存作业、通知和异常分支，验证宿主任务不被打断。不能因 `exported=false` 推断同一宿主应用自身的组件无法访问，也不能因权限和组件已声明就声称生命周期已经验证。

### 按宿主身份完成数据和保存的候选路线

1. **来源**：在宿主主进程用独立于空降助手开关的 hook，固定目标视频、分 P、类别及来源。直接下载可优先观察宿主已经按当前账号权限取得的播放器／解析结果；`direct-source.md` 的 `PlayViewUniteReply → VodInfo → MediaResource` 是静态候选，尚未实机命中。缓存导出则在宿主 UID 下只读选定缓存的已有记录及文件，不改写原数据。[缓存样本](cache-runtime.md)已由匹配宿主 UID、安全域及附加组且无有效 root 能力的独立进程读取、并校验原文件不变；真实 hook 内读取与身份绑定仍需验证。
2. **目标**：在宿主已有的、明确处于前台的 Activity 中触发系统 `ACTION_CREATE_DOCUMENT`；系统将结果授权交给发起的宿主应用，再由宿主 `ContentResolver` 写出。Android [存储访问框架文档](https://developer.android.com/training/data-storage/shared/documents-files)支持该流程，必要时可按返回的授权标志请求持久访问；用户选择器和 DocumentsProvider 当然仍涉及系统 IPC，但不必因此引入一个模块应用 Provider。必须单独核验回调归属、授权失效和批准计划中的不覆盖约束。
3. **封装／后台**：先评估在宿主已有 `VideoDownloadService` 及其 `:download` 进程中使用受控作业；若不可安全复用，再评估明确授权的模块侧前台服务与受限 Binder／FD 交接。实际 Android 11 的两应用模拟已验证一组 P2 H.264/AAC、系统 Downloads、锁屏封装和 PCM／逐帧比对，但那不是宿主真实路径，并有输出 DTS 差异，见 [output-ipc-runtime.md](output-ipc-runtime.md)。不可以以纯线程或一次模拟成功承诺长期后台存活。
4. **中断状态**：若在宿主 UID 建立专用的任务状态，需用宿主上下文的可确认持久化机制并固定来源与 BV/CID，不接触宿主既有缓存及偏好；跨进程一致性仍需设计。现有 [`ModuleSettingsBridge.kt:333`](../../../../app/src/main/java/im/majo/mikufans/ModuleSettingsBridge.kt#L333) 的 `commit()` 实际调用 `apply()` 后直接返回 true，不能作为任务状态确已落盘的证明。

纯宿主侧来源、SAF 和封装是有依据的优先候选，不要求默认使用跨 UID 的模块 Provider。跨 UID 只有在确实选用模块自身的 Activity／前台服务来持有作业或输出时才需要；此前两个测试包的 Provider 方案只是这种备选的模拟。不同进程即便同 UID 也不共享对象引用。

## 最小下一步验证

1. 在不泄露账号和签名地址、保护原有缓存的前提下，建立可回滚的宿主内 libxposed 测试构建；直接验证当前公开 P2 的统一播放响应能否按 AID/CID 关联并读取已获授权的音视频结构，同时对唯一 P1 测试缓存从宿主身份打开只读 FD 并比对原文件哈希。
2. 单独验证宿主 Activity 能启动系统文件选择并安全接收目标授权；再以已存在的宿主前台服务为候选，验证页面退出／锁屏期间的受控任务、通知、并发及原有下载不受影响。该验证须评估之前异常退出、模块启动可能同步偏好和临时构建恢复问题，不能重复未隔离的附加或终止未知作业。
3. 若宿主前台组件不能可靠承载任务，只在证据支持后转向模块服务及显式授权交接；保持两种产品来源、后台行为和进程终止后手动重试范围。

## Related specs

- `.trellis/spec/trellis-plus/android-conventions.md`：libxposed 入口、目标版本、hook fail-open、宿主进程及偏好边界。
- `.trellis/spec/trellis-plus/development.md`：`hako`、设备验证和保护现有数据。
- `.trellis/spec/trellis-plus/settings-backup.md`：系统文档选择与结果恢复经验；其小文件流程不等于视频后台方案。
- `.trellis/tasks/12-09-video-export-download/prd.md`、`design.md`、`implement.md`：用户批准的双来源、不可覆盖、后台与事实门槛。

## Caveats / Not Found

- 本次未修改产品代码、登录账号、操作设备、附加进程或读取任何用户缓存。清单权限是声明，不是已授权状态；APK 静态声明不证明 Service 的可复用语义。
- 实机尚未证明宿主内 `PlayViewUniteReply` 的对应分 P 实际命中，也尚未证明宿主内缓存 FD、SAF 结果以及所选后台组件组合能端到端满足验收。此前宿主异常退出的原因未知；无需把该现象归因于 libxposed，但应在下一次测试前处理回滚风险。
- 权限不变、当前账号可访问、非加密且来源可核验是处理前提；无法确定时明确失败。请勿将匿名公开样本的成功推广到需登录／会员、其他格式、其他宿主版本或所有 Android 版本。
