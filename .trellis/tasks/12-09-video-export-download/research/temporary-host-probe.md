# Research: 独立临时 libxposed 宿主探针的边界

- Query: 在不替换 `im.majo.mikufans`、不修改宿主或其模块偏好的条件下，确认 Vector 能否以独立临时模块观察宿主的 `PlayViewUniteReply` 并只读验证缓存；核对作用域、热重载、清理和设备影响。
- Scope: mixed（既有设备记录、仓库源码、Vector 对应提交及公开文档）；本次没有操作设备，也没有更改框架配置或产品代码。
- Date: 2026-12-09

## Findings

### 证据与设备对应关系

- 本任务 [PRD](../prd.md#L5)、[设计](../design.md#L11) 和[实施计划](../implement.md#L3) 要求同时保留直接下载与缓存导出；在两个实际来源、身份、输出及后台等事实门槛成立以前，不修改产品代码。
- 父任务本轮只读报告：开发板的 `zygisk_vector/module.prop` 标识为 `Vector v2.2 (3111-efb82883-JingMatrix-Vector)`；自带 `cli`、`manager.apk` 与 `action.sh`，且 `/data/local/tmp/daemon.apk` 临时覆盖文件不存在。这些是父任务的设备观察，不是本研究自行执行或二进制哈希验证。[历史记录](../../archive/2026-11/11-27-handle-forced-update/research/update-investigation.md#L34) 已报告同一开发板上的 Vector 3111 / API 102 和宿主作用域；[另一次设备记录](../../archive/2026-11/11-27-fix-android-lint/research/lint-verification.md#L31)记录过重启宿主后实际 hook 命中。设备版本标识中的 `efb82883` 与[上游提交](https://github.com/JingMatrix/Vector/commit/efb82883071643ca16128ecd588be7c40c1e45e6)相符，但设备二进制是否与该提交完全一致未知。
- [该提交的 README](https://github.com/JingMatrix/Vector/blob/efb82883071643ca16128ecd588be7c40c1e45e6/README.md) 明确 Vector 是以 Zygisk 模块分发的 Xposed/ART hook **框架**，并支持现代 libxposed；不是仅有 Zygisk 注入、缺少 Xposed 的证明。[Vector 2.2 发布说明](https://github.com/JingMatrix/Vector/releases/tag/v2.2)列出 API 102 与热重载；其正式发布包是 3080，不应把测试板 3111 等同为正式发布包字节。
- 现有项目的 [`java_init.list`](../../../../app/src/main/resources/META-INF/xposed/java_init.list)、[`module.prop`](../../../../app/src/main/resources/META-INF/xposed/module.prop) 和 [`scope.list`](../../../../app/src/main/resources/META-INF/xposed/scope.list) 展示了一个 API 102 模块的入口、静态作用域和目标包；[`MikufansModule.kt`](../../../../app/src/main/java/im/majo/mikufans/MikufansModule.kt#L31) 显示宿主 `Application` 和类加载器的获取方式。另一个不同 application ID 的独立 APK 可作为有依据的探针候选，不需覆盖现有 APK 或复用其设置；这不是已在此设备验证同时加载成功的结论。[libxposed 文档](https://libxposed.github.io/api/io/github/libxposed/api/package-summary.html#scope-heading)说明包作用域覆盖包的常规进程，探针必须按包名和进程名再过滤，不能只凭静态作用域假定仅在主进程加载。

### 启停、作用域、热重载及清理

1. 在对应提交中，Vector [CLI 前端](https://github.com/JingMatrix/Vector/blob/efb82883071643ca16128ecd588be7c40c1e45e6/daemon/src/main/kotlin/org/matrix/vector/daemon/Cli.kt#L218)要求 root，提供按包名的 `modules ls/enable/disable` 和按模块包名的 `scope ls/add/rm`，作用域目标可指定 `包名/Android用户ID`。其[处理代码](https://github.com/JingMatrix/Vector/blob/efb82883071643ca16128ecd588be7c40c1e45e6/daemon/src/main/kotlin/org/matrix/vector/daemon/ipc/CliHandler.kt#L103)把缺失或不能解析的用户 ID 回退到 0；执行前必须先确认目标实际用户，并使用准确的临时模块包名和用户 ID。CLI 的安装在设备上已由父任务只读观察，**本研究没有执行它**。
2. `scope add` 看似追加，但处理代码会先读取该模块的整个作用域、加上指定条目，再调用 `setModuleScope`；[数据库实现](https://github.com/JingMatrix/Vector/blob/efb82883071643ca16128ecd588be7c40c1e45e6/daemon/src/main/kotlin/org/matrix/vector/daemon/data/ModuleDatabase.kt#L276)先启用该模块，然后重写该模块的作用域行并请求缓存更新。若有并发修改，读取和重写之间仍可能丢失同一模块的新变更；只能针对专属临时模块进行受控验证。`scope set` 明确覆盖目标模块的**全部**作用域，不能对既有模块使用。前端的追加成功文本未检查 `setModuleScope` 的布尔返回值；`rm` 所用数据库方法即使没有删中行也返回 true，因此应以独立只读查询确认最终状态，而非仅信 CLI 提示。
3. CLI 能减少打开管理器的需要，但启用、增加和移除作用域都是真实的框架配置写入并触发配置缓存更新；**不能描述为完全不改变框架状态**。此外，上游[作用域页初始化](https://github.com/JingMatrix/Vector/blob/efb82883071643ca16128ecd588be7c40c1e45e6/manager/src/main/kotlin/org/matrix/vector/manager/ui/screens/modules/ScopeViewModel.kt#L202)会收集并写回管理器筛选与排序偏好，所以打开该页也不能保证无写入。若约束是执行期间框架配置必须完全不变，则首次启用这个独立模块并不可行，需继续停留在只读研究。
4. [上游对应源码](https://github.com/JingMatrix/Vector/blob/efb82883071643ca16128ecd588be7c40c1e45e6/manager/src/main/kotlin/org/matrix/vector/manager/ui/screens/modules/ScopeViewModel.kt#L850)明确普通应用在**下一次进程启动**取得新作用域，不会因为保存配置自动重启；[上游讨论](https://github.com/JingMatrix/Vector/discussions/906#discussioncomment-18656162)说明 API 102 热重载替换的是**已加载**模块的代码，不会首次注入新模块或自动移除运行中的模块。对此普通宿主目标，首次验证要安排相关宿主进程自然退出后重启；撤销已加载探针后，也须使已加载它的进程结束才能确认内存中的代码不再运行，不必因此重启系统或框架。
5. API 102 的热重载仅在模块恰有一个 Java 入口且框架、模块同意等条件下可用，具体以[官方 API 文档](https://libxposed.github.io/api/io/github/libxposed/api/package-summary.html#module-lifecycle-callbacks-heading)为准；本机当前源码实现了回调，但设备现有模块和临时模块的热重载行为均未单独验证。它既不解决首次加载，也不能作为清理已注入代码的依据。
6. [上游 daemon 说明](https://github.com/JingMatrix/Vector/blob/efb82883071643ca16128ecd588be7c40c1e45e6/daemon/README.md#scope-configuration)区分目标应用与模块自身：卸载被作用的目标不会删除作用域行；当一个**模块包**在所有 Android 用户中均已卸载时，其模块记录、作用域和该模块自己的偏好会级联清除。该行为仍需在设备核对；它不授权触碰既有 `im.majo.mikufans`、宿主、其他用户或其他模块数据。

主会话随后在确认 CLI 不会优先加载 `/data/local/tmp/daemon.apk` 后，执行了框架只读 JSON 查询：现有 `im.majo.mikufans` 为已启用，作用域共 1 项，为 `com.bilibili.app.in`／用户 0。该结果是本次测试前基线，不是对其他模块配置的修改或长期保证。

对应提交提供的只读查询语法如下，需在 root 环境执行；`probe_module_pkg` 代表事先确认的临时包名。本研究未执行这些命令：

```sh
/data/adb/modules/zygisk_vector/cli --json modules ls --enabled
/data/adb/modules/zygisk_vector/cli --json scope ls im.majo.mikufans
/data/adb/modules/zygisk_vector/cli --json scope ls "$probe_module_pkg"
```

第一条列出全部已启用模块，可核对现有模块是否在其中；后两条分别列出对应模块全部作用域中的 `APP_PACKAGE` 和 `USER_ID`，再核对目标 `com.bilibili.app.in` 及实际用户。新模块尚未在框架登记时可能返回 `Module not found`，该结果不能单独证明 APK 未安装。不要将 `scope add/set/rm` 或 `modules enable/disable` 误认为查询。是否记录模块包名与作用域属于现场最小必要信息，应避免输出无关模块或偏好内容。

### 最小可回滚验证候选（尚未执行）

1. 仅在此前已批准的开发板与公开样本上，先记录设备、目标包/版本、实际 Android 用户、进程、活跃下载、前台状态，以及原有模块启用/作用域摘要；不读取偏好值或私人缓存列表。确认拟用的临时包名在所有相关用户均不存在，校验产物签名和目标只含 `com.bilibili.app.in`；不得复用现有模块包名、开关或远端偏好。只读 CLI 查询是候选核对手段，其系统日志/访问痕迹不能保证字节级零变化。
2. 安装独立临时测试包，只对它启用目标宿主的正确用户作用域，复查作用域和启用状态；不得为 `system` 或其他应用授权。静态作用域仍可能让框架向该包的多个常规进程注入；探针内部应将实际观察限制在必要的主进程或明确选定的 `:download`，不要启动已有模块的设置 Activity 或触碰其偏好。目标进程正在工作时不强制停止；确认空闲并有可恢复步骤后再让必要进程退出并重新启动。单进程关闭及重新打开仍可能中断播放、网络或触发宿主自身后台行为；`force-stop` 会波及该包的其他进程及作业，不能把它当作无副作用的窄操作。
3. 探针只观察宿主自身播放的目标样本：候选为 [`TheseusPlayableKt.o/r` 收到 `PlayViewUniteReply`](direct-source.md#L24)，核对普通类别与所选 AID/CID，并仅输出命中、结构计数、编码／画质和明确可见的授权状态；原函数只执行一次，保持返回值和异常语义，观察失败不影响播放。不要记录账号、完整签名 URL、返回对象字符串或私人媒体信息。该方法尚无真实命中，观察结构也不能单独证明完整媒体可下载或所有账号权益成立。
4. 缓存只访问与该任务公开样本严格匹配、确认为已完成的条目和文件；在真实宿主 UID/安全上下文内只读打开，比较处理前后长度及哈希，不修改原缓存。最新 [cache-runtime.md](cache-runtime.md#L24) 记录父任务已重建唯一 P1 测试项，且匹配宿主 UID、附加组与 SELinux 域的独立进程已成功读出，但这尚不是 libxposed 宿主进程内实测。实验前仍需以实时现场核对，不能凭历史快照推定该条目仍在或唯一；SQLite/文件读取也可能触及访问时间或系统日志，不能保证字节级零副作用。
5. 完成后只禁用独立临时模块并移除其作用域，核对实际配置；妥善安排已加载探针的目标进程结束，卸载仅本任务创建的临时包，并核对包及模块记录是否消失、原模块的启用/作用域摘要是否与基线一致。原有测试缓存仅在确认归属后从宿主界面删除并复核；恢复前台、锁屏等状态并记录无法严格回滚的播放历史、系统日志、框架数据库写入及网络行为。不得通过恢复整库或删除未知文件来追求字节级回滚。

即使探针本身不调用原模块，宿主进程重启也会重新初始化已经启用的既有 hook；现有代码读取设置时会尝试访问模块 Provider（[`ModuleSettingsBridge.kt:34`](../../../../app/src/main/java/im/majo/mikufans/ModuleSettingsBridge.kt#L34)）。如果该访问或其他原因启动原模块应用并完成服务绑定，[`MikufansApplication.kt:8`](../../../../app/src/main/java/im/majo/mikufans/MikufansApplication.kt#L8) 和 [`ModuleRemotePreferences.kt:29`](../../../../app/src/main/java/im/majo/mikufans/ModuleRemotePreferences.kt#L29)表明可能将本地偏好快照清空并重写到框架远端；这只是有代码依据的风险，不能断言本次宿主重启必然触发。独立探针避免了替换原模块，但**本身不能保证原模块偏好绝无间接变化**；目标板上该 Provider 曾不可见的观察亦不足以排除所有条件下的同步。

### 停止条件

包名或用户不确定、发现目标已有活跃下载/未知作业、无法确认探针只读取任务样本、原模块状态无法核对、框架变更不被允许、宿主崩溃/重启、观察结果与身份不符，或权限/加密状态无法判断时停止相关实验并保留证据。已有一次 Frida 观察前后宿主进程退出的[记录](direct-runtime.md#L25)原因不明，不能归因于 Vector，但也不能假定新探针没有崩溃风险。

## Related specs

- `.trellis/spec/trellis-plus/android-conventions.md`：作用域、进程、宿主 hook 和隐私边界。
- `.trellis/spec/trellis-plus/development.md`：授权设备及宿主行为验证。
- `.trellis/tasks/12-09-video-export-download/prd.md`、`design.md`、`implement.md`：已批准范围及事实门槛。

## Caveats / Not Found

- 未操作设备、运行 CLI、安装探针、启动管理器或改变框架配置；父任务现场只读结果与源代码对应关系有赖设备二进制真实性，仍需在后续执行时独立复核。
- 尚未验证两个独立模块在该设备并存、`PlayViewUniteReply` 实际命中或真实 hook 内的缓存读取；也未验证宿主 SAF、后台生命周期、所有支持的媒体或 G0 全部门槛。现有设计是可验证候选，不能宣称用户功能已实现。
