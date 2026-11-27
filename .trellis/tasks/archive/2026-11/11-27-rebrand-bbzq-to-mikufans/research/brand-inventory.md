# 品牌及兼容性盘点

本记录根据 2026-11-27 的仓库源码静态检查整理；未据此声称所有功能已在设备上验证。

## 用户可见品牌

- `app/src/main/res/values/strings.xml:3` 定义应用名、设置标题、模块描述和介绍页文字；`app/src/main/java/im/majo/mikufans/IntroActivity.kt:42` 另有硬编码的旧名称。
- `app/src/main/java/im/majo/mikufans/feats/hook/SettingHook.kt:76` 向宿主设置页注入入口，其标题和摘要由同文件 `:138` 定义；`ModuleSettingsNavigator.kt:28` 有打开失败提示。
- `app/src/main/java/im/majo/mikufans/feats/hook/ShareHook.kt:243` 的 Unicode 转义字符串实际为“由 BBZQ 分享”。同文件 `:61` 和 `:193` 有多条分享处理路径；`:196` 用该文案判断是否已经附加，变更时须验证分享内容和重复追加判断。
- `readme.md:2` 描述上游来源和目标宿主，`readme.md:10` 说明当前包名已经改变；产品介绍应说明当前维护方向，不把未经验证的继承功能写成已验证事实。

## 标识、源码和构建

- `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml:1` 是蓝色播放、盾牌和星形元素组成的矢量图标；本次静态文件盘点未发现另一份已跟踪的产品图像素材。`AndroidManifest.xml:19` 的普通及圆形图标都引用它。当前资源仅见 `-v26`，而 `app/build.gradle.kts:80` 的最低版本为 API 24；新图标设计须检查 API 24–25 的资源可用性及较新系统的图标形状，不预断现有版本的运行结果。
- `app/src/main/java/im/majo/mikufans/BbzqApplication.kt:5` 被 `app/src/main/AndroidManifest.xml:15` 引用；`BbzqModule.kt:16` 被 `app/src/main/resources/META-INF/xposed/java_init.list:1` 及 `app/proguard-rules.pro:24` 引用，类名变更必须同步这些注册项。
- `settings.gradle.kts:17` 的 Gradle 根项目名和 `app/build.gradle.kts:67` 的 release 输出命名仍含旧品牌。release 签名与构建的实际可验证性依赖现有签名配置。
- 旧名称也见于日志 tag、线程名、代理描述及异常文案。更新这些诊断标识时需同步当前项目开发说明中的相关类名或日志检索说明，不改写已归档任务的历史证据。

## 兼容边界

- `app/build.gradle.kts:74` 和 `:79` 的 namespace、applicationId 已为 `im.majo.mikufans`；`app/src/main/AndroidManifest.xml:48` 的 provider authority 为 `im.majo.mikufans.settings`。保持这些已建立的标识。
- `app/src/main/java/im/majo/mikufans/ModuleSettings.kt:6` 的 `bbzq_settings` 同时用于本地偏好与 libxposed 远程偏好；`ModuleRemotePreferences.kt:65`、`ModuleSettingsBridge.kt:236` 等存在跨进程读写。直接更名可能丢失或分叉现有设置；默认保留该持久化名称，不以内部键名残留判定改名失败。
- `app/src/main/java/im/majo/mikufans/feats/hook/SettingHook.kt:137` 中同名 `ENTRY_KEY` 是宿主内防重复注入标识，该入口在 `:79` 设置为非持久化；它与偏好文件同名不代表是同一存储契约，变更前需单独评估。
- `app/src/main/java/im/majo/mikufans/feats/hook/ShareLinkPurifier.kt:127` 的符号名含 BBZQ，但网络参数值是 `2333`；可分别评估源码符号重命名和实际协议值，不能将两者混为一谈。
- `app/src/main/java/im/majo/mikufans/feats/BilibiliSponsorBlock.kt:46` 将旧名称作为外部请求的 origin 和 user-agent 的一部分；服务器是否依赖这些值尚未验证，不能以纯视觉替换的方式静默更改。
- APK 原位升级还取决于签名一致。设备验证应使用可控测试数据和可确认同签名的测试包，避免卸载应用或清除真实数据来制造通过结果。

## 交叉任务和历史资料

- [分享短链净化任务](../../../../11-27-fix-share-short-links/prd.md)也涉及 `ShareHook.kt` 和 `ShareLinkPurifier.kt`；本任务只处理已确认的品牌文案及其兼容，不接管短链净化修复。
- 盘点期间，Android Lint 任务已进入实施，涉及 manifest、模块入口、设置页面和字符串等重叠文件；该任务此后已[归档](../../11-27-fix-android-lint/prd.md)。实施以最新源码为准并保留其他工作。
- `v1.0.3-readme.md` 是上游旧版本说明，`third_party/index.md` 记录上游来源和许可；历史名称、出处和必要的第三方声明应准确保留。
