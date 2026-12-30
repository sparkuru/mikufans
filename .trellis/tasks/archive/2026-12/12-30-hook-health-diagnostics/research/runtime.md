# 诊断数据来源

- RoamingRuntime.kt:65–131 区分主进程、web 与 download。启动循环捕获异常，最终输出的是工厂列表长度。LiveRoomHook.kt:15–29 会按版本、开关跳过，且单项失败可被内部捕获。不能按 startHook 正常返回统计安装成功。
- Api102Hook.kt:36–87 集中封装 before、after、replace。统计框架回调可覆盖常见路径，但需区分进入回调和实际执行功能，避免在热路径做文件或跨进程调用。
- SettingHook.kt:89–109 从宿主设置入口生成运行环境快照，SettingsActivity.kt:76 接收，SettingsContentFactory.kt:1287 展示环境信息。桌面入口没有本次宿主快照。未收到数据不能视为模块失效。
- [BBZQ e1ad310](https://github.com/HSSkyBoy/BBZQ/tree/e1ad310d62710248e81c8084dfe4290ead947a24/app/src/main/java/io/github/bbzq/feats) 的 HookHealthTracker、Api102Hook、RoamingRuntime、hook/system/SettingHook 提供按标签统计及打开设置时传递快照的参考。仅借鉴诊断机制，排除账号字段。

## 2026-12-30 实机预检

xagapro Android 15，宿主 3.20.4，已安装模块 46707b8403bd。模块和 Provider 已在运行，打开视频后主进程与 :download 均启动。主进程 getAll 仍报 IllegalArgumentException: Unknown authority im.majo.mikufans.settings。单看 Provider 已注册不能证明可达。实施必须验证宿主到模块的可达性，若不可达需使用有调用方验证的等效通道并复测，不得开放任意写入或暴露历史。
