# 验证记录：Play 恢复更新路径

## 实现和构建

- 修复提交：`b5ec5585b37439429bcdfd4fe00cf720069ec3c5`。
- 在国际版 3.20.4 主进程中，独立解析可选恢复分片的 `RecoveryUpdateContentProvider.startUpdate(): void`，只在现有更新拦截开关明确开启时阻止调用。普通更新 hook 仍独立注册；开关不可读取时放行。
- 候选 APK 为 `v1.0.3-178`，SHA-256 `3eed25be83e67dcefde0522639ad49d1873aa3d77f3688d0d7bad1e6b9fc1d30`。已核对手机上安装 APK 的散列与之相同。
- `./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest` 成功；64 个 JVM 测试通过，Lint 0 错误、14 个已有警告。
- Android 回归 runner 在手机上 42/42 通过；临时测试包已卸载。任务上下文清单验证通过；`git diff --check` 通过。
- 独立代码审阅未发现阻塞问题。反射签名与开关不可读取、关闭的策略有单测；没有以这些单测冒充真实 hook 命中。

## 手机：Android 15 `xagapro`

- 同签名原位更新 Mikufans，保留宿主和模块数据。将先前为定位问题临时禁用的恢复 Provider 还原为默认状态。
- 更新拦截开启、冷启动宿主后，日志同时记录 `BlockUpdate intercepted Play recovery update` 和 `BlockUpdate intercepted START_UP`；观察超过 8 秒，前台保持 B 站国际版，没有自动进入 Google Play。
- 新 APK 打开公开视频 `BV14741127BN` 后，日志记录空降助手加载 8 个历史片段。旧 APK 与相同框架条件下此前已在该视频实测彩色标记、手动提示和点击跳至约 30 秒；历史来源对应的原始 CID 仍未核验。
- 无线调试仍为开启；Google Play 与手机其他应用的设置未被修改。更新拦截保持开启，恢复 Provider 保持默认状态，自动点赞保持关闭。

## 关闭 / 开启对照：Android 11 开发板

- 开发板安装同一国际版和真实恢复分片。使用临时同签名测试工具经模块的正式接口分别写入开关；每次停止宿主后在后台触发真实 Provider，未改变正在使用的前台应用。
- 开关关闭时，恢复方法继续运行并报告无法连接 Play Store；板上没有 Play Store，因此不能据此声称打开过商店。重新开启并重启宿主后，日志记录恢复更新 hook 命中，原方法不再产生该连接错误。
- 开发板 Mikufans 已恢复测试前的 175 版，APK 散列与备份一致；更新拦截恢复开启、空降助手恢复关闭，本地和远端空降开关均已核对；临时测试包已卸载。

## 未覆盖与设备限制

- 手机中 Vector 偶发未向 Mikufans 设置进程送达服务，系统日志出现 `process is bad`。在这种状态下，关闭更新拦截的同步无法确认，开关回到开启；因此本次**没有在手机上完成关闭开关后实际进入 Google Play 的对照**，关闭路径由开发板上的真实分片验证。
- 本次没有在缺少恢复分片的真实安装上运行，也没有在设备上重新触发手动更新和不可读取设置的情形。独立注册和失败放行经代码审阅，目标签名和不可读取设置经单测覆盖，但这不是设备级验证。其他宿主版本、其他进程、真实服务端更新响应亦未验证。
- 手机原有 LSPosed 已按用户授权备份并停用，现使用 Vector 2.2；框架报告跳过一个原先启用的 API 100 模块 `io.github.lsposed.disableflagsecure`，其配置保留，但功能不可声称仍有效。框架与配置备份保存在手机 root 专用目录和本机 `/tmp/mikufans-framework-20261207-N2WShLyd/`，临时目录可能被系统清理。
- 提交前人工审核结论：`human-required`。2026-12-07 用户在获悉上述未覆盖情形和手机设置服务暂无法完成关闭开关对照的限制后，接受当前验证范围并同意按提交计划提交、归档。未完成的设备验证仍按本记录列示，不视为已通过。
