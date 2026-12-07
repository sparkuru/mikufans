# 验证记录：粉丝列表

## 实现与构建

- 修复和回归测试提交：`91afc48`（`fix: restore follower list in international app`）。构建及设备验证发生于此提交前，使用的源码改动相同；提交后 Git 计数变化会影响重新构建时的版本号。
- 在 International 3.20.4 / 8230800 主进程中，只有明确指向 `space.bilibili.com/h5/follow` 的宿主原 `MWebActivity` Intent 会被复制并改为宿主已有的 `MWebActivityInMainProcess`；保留原始地址、附加数据及其他 Intent 字段。关系页内容使用真实宿主和服务端数据，代码未主动复制或重写 Cookie，也未修改账号关系。
- 主进程关系页曾出现状态栏高度的额外顶部空白；最终实现只在真实关系 WebView、父视图、边距和 inset 均符合观察时修正，并在条件变化时只恢复自己持有的边距。
- 最终 debug APK 为 `v1.0.3-181`，SHA-256 `f34dd47682321d0fcdd04182375a54736d63c1e168274a57083dd0efd49bd191`；两台设备安装包散列均一致。
- 使用 `hako` 相同缓存镜像及挂载，以 Docker `--network none --memory 2048m --memory-swap 2048m --cpus 1 --pids-limit 256`、Gradle 单 worker 和受限 JVM 离线运行 `testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest`，最终构建成功。67 个 JVM 测试通过；Lint 0 错误、16 个警告，其中 2 个新增 `DiscouragedApi` 是按宿主包名动态查找其资源 ID 所必需的，原有基线为 14。
- Android 16 设备回归 runner 54/54 通过，包括 Intent 内容保留、目标不可用、布局幂等与恢复、视图替换、多 WebView 及遍历上限。临时测试包已卸载；任务上下文清单及 `git diff --check` 通过。

## 真实设备

- Android 16 `PLR110`：从宿主“我的 → 粉丝”进入，前台为主进程 `MWebActivityInMainProcess`，列表出现；工具栏底部和内容顶部均为 308 像素。切换关注、再切回粉丝，打开一项原生资料页并返回后，列表和顶部布局仍正常。简单上下滚动前后，宿主累计卡顿帧计数均为 16；这不是有对照组的性能基准。
- Android 15 `xagapro`：相同账号展示条件下，从原有粉丝入口进入后列表出现；工具栏底部和内容顶部均为 232 像素。主进程路由有命中日志。
- Android 16 的普通客服帮助页仍打开独立 `:web` 进程中的 `MWebActivity` 并加载。两台设备均以同签名原位更新，未清除模块或宿主数据；更新前 APK 分别保存在 `/tmp/mikufans-plr110-before.apk` 和 `/tmp/mikufans-xagapro-before.apk`。

## 限制与审查

- 尚未在 Android 8–14、其他宿主版本、其他账号及隐私受限的关系页上实测；也未在真实设备上覆盖同一个 WebView 内跳转到非关系页，或目标 Activity 预检成功后实际启动失败的竞态。代码对前者检查当前 URL 并恢复自己持有的边距；后者传播原异常而不盲目重复启动。
- 本机曾在一次未设资源上限的 JADX 反编译期间发生全局内存耗尽，系统无交换空间；被杀的 Java 进程属于另一个终端进程组，不能仅凭现有日志断定身份。后续构建使用上述硬性资源上限。
- 调查早期一次工具日志输出意外包含设备推送令牌片段；未将该片段写入任务或仓库，后续日志仅输出筛选汇总。
- 提交前人工审核结论：`human-required`。关系页从独立进程切到主进程会改变其 WebView 登录上下文；用户于 2026-12-07 确认 Android 16 粉丝列表和顶部显示正常，接受目标 Activity 在预检后立即失效这一未实测限制，并同意提交、归档。上述其他未覆盖条件仍按事实记录。
