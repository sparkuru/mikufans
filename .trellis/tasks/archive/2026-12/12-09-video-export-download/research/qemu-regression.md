# Android QEMU 回归：Android 10 / 13 / 16

2026-12-11，在 `lab-aio` 的 Android QEMU 环境（Google Android Emulator + AOSP x86_64 userdebug 镜像，Magisk 31.1、Vector 2.2 / libxposed API 102，见本机 `06-dedsec/bsp/qemu/info.md`）上，用 v1.0.3-202 的 `app-debug.apk` 与 `app-debug-androidTest.apk` 运行 Android 回归套件：

```
am instrument -w im.majo.mikufans.test/im.majo.mikufans.feats.hook.ShareLinkPurifierTestRunner
```

| AVD | Android | API | 结果 |
| --- | --- | ---: | --- |
| 10 | Android 10 | 29 | 65/65 PASS |
| 13 | Android 13 | 33 | 65/65 PASS |
| 16 | Android 16 | 36 | 65/65 PASS |

## 说明与边界

- 模拟器是 x86_64；模块 APK 不含本地库，可正常安装和运行。
- 宿主 `com.bilibili.app.in` 只有 arm64-v8a 的原生库（`split_config.arm64_v8a.apk`），且该隔离网络命名空间没有外网，故视频导出的宿主内流程无法在此验证。本轮覆盖的是模块自身在 API 29–36 的兼容性：设置页与生命周期、配置备份恢复、分享链接净化、关系页布局、历史弹幕与赞助过滤等 65 个回归用例。
- API 26–28 不在该环境中（最低 Android 10）；实体设备和宿主版本差异仍以既有记录为准。
- 每个实例测试后已停止，远端临时目录 `/tmp/mikufans-qemu` 已清理。
