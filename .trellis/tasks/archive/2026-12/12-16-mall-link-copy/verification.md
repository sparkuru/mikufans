# 2026-12-16 验证
- PLR110 Android 16，国际版 3.20.4 / 8230800，Vector。216 长按动态 1282307312812294146 小店网页链接进入 b23.tv 再进入商城。219 覆盖安装后打开设置、重启宿主并打开同一动态。长按小店链接及奥利奥商品均有新的 WRITE_CLIPBOARD 记录、TextToastRecord「已复制链接」，停留 ComposeActivity。设备与构建 APK SHA-256 一致，ef63b6a0bae8e5b52f6f20929dbc2f22fe2eac682c9e782eb876afd81276539c。
- ./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug 成功，JVM 304 项。RK3568 开发板 am instrument -w im.majo.mikufans.test/im.majo.mikufans.feats.hook.ShareLinkPurifierTestRunner 66/66，通过后卸载两份本次安装的测试产物。
- human-required。未逐字核对手机剪贴板，未在真实评论逐一复现两代控件、复制失败、设置开关与分享净化及自由复制组合。保留任务，未提交归档。

用户在获知上述验证范围后要求提交并归档当前进度。保留未验证项。实现提交 506c155。
