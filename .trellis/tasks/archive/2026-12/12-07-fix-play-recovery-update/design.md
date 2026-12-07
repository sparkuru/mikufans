# 设计：拦截恢复更新服务启动

## 已观察的入口

目标归档包含可选、按需的 `com_android_vending_recoveryUpdate_8659897471640954476` 分片；其 Provider `com.android.vending.recovery.RecoveryUpdateContentProvider` 的 `onCreate()` 异步调用私有、无参数、返回 `void` 的 `startUpdate()`，后者绑定 Google Play 恢复更新服务并发出恢复请求。具体类和签名来自只读反编译目标 APK；不能将其视为其他版本的稳定接口。

## 实现边界

- 在既有 `BlockUpdateHook` 和现有包名、主进程、版本校验内，独立尝试注册该 Provider 的 `startUpdate()` 前置 hook；不依赖普通更新方法均成功解析，也不让分片缺失影响普通更新 hook。
- 复用 `RestartScopedBooleanSetting` 与 `ModuleSettingsBridge.getBooleanFromAvailableSources()`；只在已明确读取为开启时阻止恢复服务调用，关闭或读取失败时交回原方法。验证方法为非静态、零参数且返回 `void`，未找到时安全跳过并保留可诊断日志。
- 不修改应用 Provider 的系统启用状态，不拦截 Google Play 或其他服务的通用调用，不引入新配置、网络请求或权限。只记录固定的 hook/命中信息，不记录账户、请求参数或偏好快照。
- 原普通更新路径及其异常隔离继续独立工作；已确认关闭的实例在重启前保持关闭。

## 验证与回退

在 `xagapro` 上先备份并核对当前模块 APK、设置和 Provider 状态，再将 Provider 恢复默认。使用同签名构建原位安装，不清除宿主或模块数据。以现有开关开启/关闭及宿主重启做对照：检查目标 hook 命中、前台是否进入 Play，并核对既有启动检查拦截。验证完成后保持开关开启、Provider 默认、无线调试开启；若新 hook 或宿主行为未通过，则保留/恢复原模块并重新停用该 Provider 作为设备临时处理。额外确认真实单 P 历史片段的彩色标记、手动提示和跳转，自动点赞保持关闭。

现有 Vector 2.2 框架对一个已启用的 API 100 模块报告跳过；本任务不替换或修改该模块。历史片段来源和原分 P 身份仍遵循现有空降助手契约。
