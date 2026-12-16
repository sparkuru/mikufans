# 验证与审查
Android 15 xagapro，国际版 3.20.4 / 8230800。用户开启 Thanox 的 mikufans 后台启动后，Vector 已发送模块 binder，远端原开关出现，切换时确认 01 → 00 → 01。无框架数据库写入，未变更设置传输代码。原 APK 仍记录 HomeRecommendAd missing response=[]，首页进入 StoryVideoActivity。
- ./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon :app:assembleDebug :app:testDebugUnitTest --tests '*VerticalVideo*' 通过。因主进程注册改动，另跑 :app:testDebugUnitTest，303/303 通过。
- 同签名 adb install -r，设备 APK 与本地 SHA-256 一致 9c8c24b4c24d4fb8016c6be41afe088e688cc1a2ef78bf72c4bfd2e52fdfa408。
- 首页 BV1qkHq6REui 开启时进入 UnitedBizDetailsActivity，评论可见，返回保留推荐位置。关闭后同一卡片进入 StoryVideoActivity，再开启后恢复详情页。手动全屏进入 StoryTransparentActivity，返回仍在详情页。横屏 GTA 视频进入普通详情页。
- 恢复开启，冷启动 bilibili://story/117379292011150，重定向日志命中，显示同一视频的详情页。
- human-optional。未逐一实测所有入口、直播或其他系统。未修复旧首页广告过滤独立的类名适配问题。用户已有 readme.md 修改未纳入。
工作提交 0efc8a4。用户确认提交并归档当前进度。
