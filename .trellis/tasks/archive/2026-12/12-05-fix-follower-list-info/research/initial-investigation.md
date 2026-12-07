# 粉丝列表空白：初步调查

## 用户反馈

- 用户说明问题出现在手机的“自己的粉丝列表”：页面直接空白，等待约两分钟后仍未显示。手机型号、Android 版本、当时模块状态和是否出现提示尚未核实。
- 2026-12-05 尝试连接用户此前授权的 Android 16 手机 ADB 地址 `192.168.10.9:42297`，系统返回 `No route to host`；尚未确认那台手机是否就是本次故障设备。

## Android 11 开发板对照

- 2026-12-05 使用 `rk3568_firefly_aioj`，Android 11，宿主 `com.bilibili.app.in` 3.20.4 / 8230800，已安装模块 `im.majo.mikufans` `v1.0.3-162`。系统中未发现其他名称包含 BiliFix 或 BBZQ 的已安装包。
- 在已登录测试账号的“我的 → 粉丝”打开页面，前台为 `tv.danmaku.bili.ui.webview.MWebActivity`。第一次无障碍树快照只有空 WebView；约 94 秒后再次检查，WebView 内已出现列表内容及“回关”等控件。中间实际加载耗时未知。
- 返回并再次打开同一入口后，首次无障碍树快照已显示列表控件。未修改关注关系、账号或模块设置，未记录账号身份、粉丝昵称或关系数据。此结果不能排除手机端、其他账号、网络条件或模块版本下的故障，也不能证明列表内容完整正确。

## 第三方线索

- [BiliFix White README](https://github.com/xiaojiuwo233/BiliFix/tree/cc5cf91d47ea6d111e55dee9408724085bb799ce#%E4%BF%AE%E5%A4%8D)声明支持同一宿主版本，并列出粉丝和关注列表显示未登录的兼容修复；尚未证实它与用户报告的持续空白是同一故障。
- 对应版本的 [CompatFeatureHooks.java](https://github.com/xiaojiuwo233/BiliFix/blob/cc5cf91d47ea6d111e55dee9408724085bb799ce/app/src/main/java/com/xjw/bilifix/in/feature/compat/CompatFeatureHooks.java)显示，该项目针对关系 H5 路径处理入口 URI，并在特定 WebView 路径处理客户端标识和宿主 Cookie 同步。这些只是候选调查方向，不是本设备已验证的根因。
- 上述仓库采用 AGPL-3.0；本任务目前仅记录事实线索，没有复制代码。若后续考虑直接使用第三方实现，须先核对许可证与必要声明。

## 2026-12-05 时记录的下一步

- 在用户实际出现故障的手机上确认宿主版本、模块状态、入口、等待后的 UI 状态，以及账号自身可访问的测试条件；只采集必要的脱敏诊断，不输出凭据、Cookie、用户标识或粉丝信息。
- 若设备可用，比较同一账号或同一设备的对照条件，判断空白是否与 WebView、加载失败、登录态、网络或模块有关；当前证据不足以选定原因。

## 2026-12-07：两台手机及进程对照

- 故障机是 Android 16 `PLR110`，宿主 3.20.4 / 8230800，模块 `v1.0.3-152`，Google WebView 143.0.7499.34；正常机是 Android 15 `xagapro`，相同宿主，模块 `v1.0.3-178`，系统 WebView 134.0.6998.95。两机展示的账号名称、动态、关注和粉丝计数一致，未保存具体值。
- 故障机的“我的 → 粉丝”进入 `tv.danmaku.bili.ui.webview.MWebActivity`，粉丝页标签存在但内容为空；切换到“关注”后能显示列表。正常机相同入口能显示粉丝列表。
- 将正常机同一关系页地址在故障机的 `MWebActivity` 中直接打开，仍为空白；只改为 `www.bilibili.com` 并添加公开的 `exp_symbol` / `oflAb` 标记，仍未显示。直接启动方式绕过了部分宿主路由，因此不能单独排除其他兼容措施。
- 在故障机上用完全相同的原始关系页地址启动宿主已有的 `MWebActivityInMainProcess`，粉丝列表出现。原始入口的 Activity 是宿主 `:web` 进程中的 `MWebActivity`；对照容器位于宿主主进程。此对照确定了有效的进程级绕行，但不确定更底层的差异。
- 两台设备的 `:web` WebView 存储中均观察到未过期的目标站点登录 Cookie 条目，仅检查存在性及属性，未记录 Cookie 值；这不证明服务端会话有效。直接提取 Cookie 并独立发送请求的诊断被自动审批拒绝，未执行。
- 正常机关系页的公开脚本表明粉丝列表初始化依赖新粉丝计数及列表数据；尚无故障机对应脚本状态，不能将其推定为本次根因。
- 本机执行单类 JADX 分析期间发生系统内存耗尽，系统无交换空间并杀掉一个 Java 进程；被杀进程所属终端组与当前会话不同，不能仅凭现有日志确定其身份。后续避免无资源上限的 JADX 或构建，采用有硬性 CPU、内存限制的工具。
- 初版路由在两台手机均恢复真实入口的粉丝列表，但关系页工具栏和内容之间新增灰色空白。Android 16 实测 `nav_top_bar` 下边界为 308、`content_frame` 上边界为 449，相差 141 像素；Android 15 也观察到额外空白。正常的原 `:web` 关系页没有该空白。两个原生视图是同一个内容容器的直接子项；具体 margin / inset 来源尚未证实。
- 系统窗口状态栏 inset 分别为 Android 16 的 141 像素和 Android 15 的 100 像素；Android 15 的工具栏下边界与内容上边界相差 100 像素。用 `aapt dump xmltree` 读取宿主 `res/layout/bili_app_activity_mweb.xml`，确认内容区域为 `FrameLayout`，宽高均为 `match_parent`，并使用 `navigationTopBarSize` 主题属性作为顶部 margin；实际父容器是 `ContentFrameLayout`。
