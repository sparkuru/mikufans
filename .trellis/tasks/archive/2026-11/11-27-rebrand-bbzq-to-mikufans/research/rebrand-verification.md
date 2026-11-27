# Rebrand 实施与验证记录

## 实现与兼容边界

- 应用名、介绍、设置页、宿主入口摘要、分享署名、问题模板和当前开发规范已改为 `mikufans`；原 BBZQ 作为上游来源保留。确认后的 127-path VectorDrawable 已接入普通和圆形图标，README 保留已确认的 SVG。角色归属与实际用途条件的待核实状态记在 `readme.md` 和 `third_party/index.md`。
- 应用 ID 仍为 `im.majo.mikufans`，Provider authority 仍为 `im.majo.mikufans.settings`，持久化偏好名仍为 `bbzq_settings`。`SettingHook` 中同名的非持久入口键用于避免重复注入；`bbzq_skip_video_ad_manual_prompt` 是已有宿主 View 标签，保留以兼容热重载前的对象。SponsorBlock 外部请求 origin 和 user-agent 沿用 `BBZQ`，因为尚未验证服务端兼容性。
- 分享处理仅将以“已观看”开头的内容末尾独立旧署名替换为新署名；已有新署名不会重复追加，标题中的同名短语不会被改写。此行为有 JVM 测试，尚未完成实际微信／QQ 分享链路的端到端验证。
- 两个应用入口类已更名，Manifest、`META-INF/xposed/java_init.list`、ProGuard 与当前开发说明同步。发布复制路径配置为 `mikufans_v<version>-<code>.apk`。

## 构建与静态验证

- 最终执行 `./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon lintDebug testDebugUnitTest assembleDebug`：成功，22 项 JVM 测试通过。Lint 为 0 错误、13 警告；12 条是先前记录的反射、动态资源、导出 Provider 和 ABI 警告，新增 1 条 `VectorPath` 指向图标中 11,505 字符的路径。该矢量可构建和显示，渲染性能未定量测量。
- Debug APK 为 `app/build/outputs/apk/debug/app-debug.apk`，SHA-256 为 `9661644990a55842a6a26424c28a575acf336bd7e1c35cfd7a8c9410103a27e8`；包名、`minSdk=26` 和 `java_init.list` 指向的 `im.majo.mikufans.MikufansModule` 已检查。测试包与设备旧测试包的签名证书一致。
- 离线 `assembleRelease` 成功，实际生成 `app/release/mikufans_v1.0.3-152.apk`，包名、最低系统版本和应用名已检查。本次没有配置 release 签名，构建回退使用调试签名；这验证了命名和打包，不是正式发布签名验证。
- 应用、测试与项目规范的工作提交为 `385cb547dbcf26320a5e8a5a1d3e14c13574108d`。
- 归档前执行 `python3 .trellis/scripts/task.py validate .trellis/tasks/11-27-rebrand-bbzq-to-mikufans` 与 `git diff --check` 均通过。旧品牌的剩余源码命中已按上述兼容与上游边界分类。
- 归档后以新路径验证两个上下文清单，并检查 18 个任务内本地链接，均通过。

## 设备验证

- Android 11 / API 30 `rk3568_firefly_aioj`：目标宿主是国际版 3.20.4 / 8230800。旧测试模块同签名原位更新成功；首次升级后立即比较的偏好文件 SHA-256 与升级前相同，可见开关状态一致。之后从宿主打开设置时会记录运行环境快照，不再以文件字节完全相同作为后续判据。最终 APK 安装后重启宿主，设置页出现“高级设置 / mikufans 设置”，点击后打开模块 `SettingsActivity`。
- 同一开发板的应用列表与 Vector 管理器均显示新名称和图标；应用列表图标中的字标较小，需结合实际桌面尺寸作视觉判断。将屏幕临时设为约 360dp 宽、字体缩放 1.3、系统设为深色模式后，介绍页和设置页可换行与滚动；介绍页的设置入口可见。修复后分别在系统浅色与深色模式下实测导航栏，手势条均可见。测试后分辨率、字体缩放和系统主题已恢复。
- Android 16 / API 36 `PLR110`：最终测试包同签名原位安装成功，升级前后设置文件校验值相同。介绍页与设置页状态栏内容可见；从介绍页可打开设置页。桌面应用列表显示人物及前景字标。横屏时系统报告左侧摄像头安全区为 141px，最终设置页内容已避开该区域；测试后方向恢复为原值。
- Android 15 / API 35 `xagapro`：最终测试包同签名原位安装成功。最初自动审批以锁屏可能保护设备内容为由拒绝解除锁屏；用户随后明确授权，正常解锁后复测了介绍页、从介绍页打开 `SettingsActivity`、状态栏和应用列表中的图标，均可见且入口可操作。测试后设备已恢复锁屏和休眠。
- 系统主题、字号和尺寸测试使用开发板的受控临时设置；没有卸载应用或清空数据。已在 `/tmp` 保留本次旧测试 APK、设备截图和调试证据；这些临时路径并非长期归档。

## 未完成的验证和审阅

- Android API 26–29 实机／兼容框架、实际微信／QQ 分享、所有厂商图标蒙版及正式发布签名尚未验证。开发板宿主仍可观察到此前记录的 Provider 解析失败；本任务没有改变 Provider 或证实所有跨进程设置路径。
- 图标路径的渲染性能没有定量测量；本次只实测了手势导航，未切换至三键导航。开发板应用列表中的字标较小，实测截图已提供用户。
- 根据 `.trellis/spec/trellis-plus/review-and-archive.md`，审阅结论为 `human-required`。2026-11-27 已向用户说明小尺寸图标、未覆盖场景及提交／归档计划；用户回复“授权”，接受按已记录的验证范围继续。该决定不把未验证场景视为通过。
