# 验证记录

## 自动检查

- 对修复前构建在 hako 中运行 `./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest`，构建和 lint 通过。JVM 报告共 34 个测试，0 失败、0 错误；覆盖站内外判定、伪装域名、国际化域名、非 HTTP(S) URI、原始字符串保留、复制失败回退及嵌套复制保护。
- 对修复前构建，在确认设备原先未安装 `im.majo.mikufans.test` 后安装对应测试 APK，执行 `adb -s 192.168.9.14:5555 shell am instrument -w im.majo.mikufans.test/im.majo.mikufans.feats.hook.ShareLinkPurifierTestRunner`，结果为 `PASS: 20/20 share-link regression cases`。随后仅卸载本次安装的测试包，并核对已安装主 APK 哈希不变、模块设置恢复前台。

## Android 11 实机检查

- 设备为 `rk3568_firefly_aioj`，宿主为 `com.bilibili.app.in` 3.20.4 / 8230800。新开关首次显示为关闭；关闭时点击淘宝商品出现宿主原有的站外跳转确认。
- 使用同签名的临时校验构建，开启新开关并重启宿主。在[淘宝](https://t.bilibili.com/721282703208480790)、[京东](https://t.bilibili.com/971048060770582560)和[普通第三方网页](https://t.bilibili.com/1055482599495958551)三个详情中点击正文链接；每次在宿主进程内比较系统剪贴板与相应点击节点的 `Description.c`，结果均为 `true`，没有输出链接或剪贴板内容。该次比较只证明与一般 URI 字段相等，未对京东的商品字段进行逐字比较；商品字段及普通网页的后续验证见最终构建章节，网络重定向的最终地址不在本任务范围内。
- [Bilibili 站内网页](https://t.bilibili.com/716751027361022055)仍进入 `BiliComicDetailsActivity`；话题仍进入 `BiliMainSearchActivity`，正文 @ 用户仍进入 `AuthorSpaceActivity`。
- 同时启用“净化分享”“去除长按复制”“长按自由复制”后，京东链接剪贴板与节点字段的逐字比较仍为 `true`。长按普通正文出现“自由复制”对话框。
- 临时校验代码移除后重新构建、同签名安装修复前 APK；淘宝、京东和普通第三方网页详情点击均显示“已复制链接”，Bilibili 网页仍进入 `BiliComicDetailsActivity`。该包未包含剪贴板比较代码，因此其复验依据点击反馈和导航结果；逐字比较是使用临时校验构建完成的。
- 在修复前 APK 同时启用新开关和上述三个开关，使用公开视频分享“复制链接”，界面直接提示复制成功；粘贴后仅输出脱敏布尔，确认包含目标视频 ID 和 Bilibili 长链域名、不含 b23.tv。对合成文字触发自由复制对话框，在对话框内选中单词并复制后仍只有一个对话框；点击取消，再粘贴的结果与选区逐字相等。未重新注入模块资源故障检查失败路径。
- 列表入口未能验证：样例作者公开主页的动态列表显示为空，关注动态页要求登录；服务恢复后又检查了另一公开主页 `471990620` 的动态标签，仍显示空列表。未登录或修改账号及关注。非 HTTP(S) 地址、转发和其他宿主版本未做实机验证，分类器相关边界由 JVM 测试覆盖。

## 中间构建回归

- 对中间构建 `6937732c96d016e7b790ebe8e61e719e79600d297ca9135f46bc847a7830941f`，Android instrumentation 为 `PASS: 25/25 link regression cases`，命令退出码 0。关闭新开关时淘宝仍弹原有跳转确认；开启并重启宿主后，淘宝、京东和普通微信网页动态均显示“已复制链接”，且未弹站外确认；Bilibili 漫画链接进入 `BiliComicDetailsActivity`。再同时开启分享净化及两项长按复制设置并重启宿主，京东仍显示复制反馈，没有弹出自由复制对话框；话题仍进入 `BiliMainSearchActivity`。公开[站内视频动态](https://t.bilibili.com/716752002311258165)的正文视频链接进入 `UnitedBizDetailsActivity`。
- 该构建的三种外链结果依据界面反馈；尝试通过宿主搜索框作脱敏剪贴板检查时，输入状态下 `uiautomator` 未能返回可用层级，因此没有核对该构建的剪贴板内容。此前逐字比较只针对临时校验构建的 `Description.c`，不能代称上述构建的实际逐字比较。后续静态检查发现商品跳转另有 `goods.jumpUrl` 字段；此前仅淘宝比较过其与 `Description.c` 相等，京东未完成该字段间比较。
- 在 `6937732c…` 构建的设置页，`uiautomator` 显示新开关节点 `text` 和 `content-desc` 均为空；之后的 `3214e5f1a79f96d7962b0a615a58212342222bb46690d7cf17dba9be43831882` 构建中，节点 `content-desc` 为“复制动态中的外部链接”、可点击，边界为 84×84 px；设备密度 280 dpi，即 48×48 dp。
- `3214e5f1…` 构建的 Android instrumentation 为 `PASS: 25/25 link regression cases`，命令退出码 0。测试 APK SHA-256 为 `34f258e2b91c6a9c230579461b58a7aef32047a8b6d044f51776971b84315f67`，两次测试前均确认包不存在、测试后仅卸载本次安装的测试包。该构建的动态复验因发现商品字段边界而暂停，后续已在修复构建上重新检查。

## 商品字段修复后的最终构建

- 主 APK SHA-256 为 `b3205d5c18c1d2f9c8bfabd32e17c894dffe64a22a8dbc72bee1b181f0dca7a8`。最终构建的 JVM 报告共 41 项测试，0 失败、0 错误、0 跳过。设备原先不存在测试包，安装 SHA-256 为 `34f258e2b91c6a9c230579461b58a7aef32047a8b6d044f51776971b84315f67` 的测试 APK 后执行上述 instrumentation 命令，报告 `PASS: 25/25 link regression cases`，进程退出码 0；随后卸载本次安装的测试包。
- 最终源码通过 `./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest`；lint 报告 0 错误和 13 条警告，工作区差异通过 `git diff --check`。任务上下文清单各 14 项，`task.py validate` 通过。
- 为比较实际剪贴板，基于冻结的最终源码在 `/tmp` 独立快照构建同签名临时校验包，正式工作区源码未插入探针；快照内将缺少 Git 元数据导致的版本号修正为 158，避免降级安装。该临时包 SHA-256 为 `25e493a259b29e7aa17cc6459a23fe0922a249d498918b9c7bd70b030bd1cbcb`。仅开启动态复制时，淘宝与京东的商品 `t.b` 和系统剪贴板逐字比较均为 `true`，普通微信网页的 `Description.c` 与剪贴板逐字比较为 `true`。同时开启分享净化和两项长按复制并重启宿主后，京东商品 `t.b` 与剪贴板的比较仍为 `true`。日志仅记录布尔结果，未输出地址和剪贴板内容。
- 原位装回最终主 APK 并核对设备文件 SHA-256 后，四项开关同时开启、宿主重启时，淘宝、京东、普通微信网页点击均出现“已复制链接”，没有站外确认或自由复制对话框。该最终包未内置临时探针，其结果是界面反馈；上述逐字比较来自独立临时校验包。站内漫画、话题、@ 用户和动态视频分别进入 `BiliComicDetailsActivity`、`BiliMainSearchActivity`、`AuthorSpaceActivity` 和 `UnitedBizDetailsActivity`。
- 最终包的新开关无障碍节点名称为“复制动态中的外部链接”，节点可点击，边界为 84×84 px；设备密度 280 dpi，即 48×48 dp。系统字体缩放 1.3 时新设置标题、说明和开关可见，无明显截断；横屏下该设置行亦可见、可读。测试后恢复原字体和方向配置。

## 恢复状态

- 测试前“净化分享”“去除长按复制”“长按自由复制”均关闭，新功能开关默认关闭；结束后这四项均经设置界面核对为关闭。模块设置保持前台，宿主测试进程已停止，本次安装的测试包已卸载。字体缩放恢复为 `1.0`、`accelerometer_rotation` 恢复为 `1`、`user_rotation` 恢复为 `0`，与测试前读取值一致；窗口管理器显示 `ROTATION_0` 和自动旋转，但最后截图仍为横屏，显示方向存在延迟或设备传感器限制。
- 开发板原安装包已备份至 `/tmp/mikufans-before-final-20261202.apk`，SHA-256 为 `2e663f90e86ab6843f091f07b324249e345a372473e67db966dfaba24aa32e8e`。每次原位安装前核对签名证书 SHA-256 为 `b619ce6b85a75e6626d550645c76722682b2748eb0d91b76e9463fc952645a6f`；当前设备安装上述最终 APK。诊断前模块备份及初步点击路径见[宿主路径记录](research/host-click-path.md)。
- 测试复制改写了系统剪贴板；未读取、记录或恢复测试前剪贴板内容。

## 提交前审阅

结论为 `human-required`：可用公开主页的动态列表为空、关注动态要求登录，因而列表入口尚未实机验证；转发、真实非 HTTP(S) 地址、其他 Android 版本和其他宿主版本也未实测。宿主声明的 `bilibili://browser` 和 `bilibili://external` 路由目前保留原行为，尚无动态样本证明其内嵌目标的语义，不能声称这类包装中的第三方地址会被复制。无法判断或读取的地址保留宿主原点击。用户于 2026-12-02 明确接受上述限制，并同意按下列计划提交、单独归档和记录会话；这些场景仍视为未验证。

工作提交 `a8075c1`（`feat: copy complete dynamic external links`）的精确范围为以下文件：

- `.trellis/mainline.md` 和 `.trellis/spec/trellis-plus/android-conventions.md`。
- `app/src/main/java/im/majo/mikufans/ModuleSettings.kt`、`SettingsContentFactory.kt` 和 `feats/RoamingRuntime.kt`。
- `app/src/main/java/im/majo/mikufans/feats/hook/DynamicExternalLinkHook.kt`、`DynamicLinkTarget.kt`、`OriginalCopyGuard.kt`、`FreeCopyHook.kt`、`ShareHook.kt` 和 `ShareLinkPurifier.kt`。
- `app/src/main/res/values/strings.xml`。
- `app/src/test/java/im/majo/mikufans/feats/hook/DynamicLinkTargetTest.kt` 和 `OriginalCopyGuardTest.kt`。
- `app/src/androidTest/java/im/majo/mikufans/feats/hook/ShareLinkPurifierTestRunner.kt`。

经用户授权，归档提交使用 `chore(task): archive dynamic external links`，将本任务目录移入当月 archive，更新 `.trellis/mainline.md`、`.trellis/tasks/11-27-impl-bbzq-new-features/prd.md`、`.trellis/tasks/archive/2026-11/11-27-fix-share-short-links/prd.md` 及归档后本任务清单中的路径，并按规范添加一次 Codex attribution trailer；随后单独提交 `.trellis/workspace/kishidan/` 中的 session journal。归档前需重新确认实际路径、任务状态、Git 状态及 `--no-commit` 路径，不能宽泛暂存。

工作区中的 `readme.md` 为本任务之外的改动，不包含在上述提交中。
