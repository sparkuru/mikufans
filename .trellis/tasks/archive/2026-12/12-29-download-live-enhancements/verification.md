# 2026-12-29 集成验收

用户批准三个子任务，Catrice 按已保存默认配置执行。详见 [画质](../12-29-download-quality/verification.md)、[并行下载](../12-29-parallel-media-download/verification.md)、[直播](../12-29-live-reservation-qoe/verification.md)。

- 导出 JVM 261/261，直播预约 JVM 2/2。两次定向执行，分别核对 XML。未执行全量套件。
- ./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon :app:assembleDebug :app:lintDebug :app:testDebugUnitTest --tests 'im.majo.mikufans.feats.hook.LiveReservationPopupTest' 成功。Lint 0 错误、28 警告，其中 ExportFlow.kt 的当前分 P 文本有两条 SetTextI18n。
- app/build/outputs/apk/debug/app-debug.apk，SHA-256 46707b8403bd6e0859c47f3177b2b1b2c21e4a35c48930103e42b58fd08e7521。
- Android 15 xagapro 在画质验收后断开，最后安装的是 f4e1097eb1d9。设备 Download/122972012991.mp4 为本次新建测试文件，5964504 字节，断开前未清理。原包备份和本机样本在 /tmp/miku1229.i1VWKkRV/。Android 16 也已断开，开发板当前用户无目标宿主。未在其他设备覆盖安装。
- human-required。未实测最终包的并行输出、取消与后台通知、直播弹窗、缓存导出、本机 API 及开关对照。后续先恢复 xagapro 连接，核对设备和文件身份，再清理测试文件及覆盖验收。未提交、归档或发布。

## 2026-12-30 续验

Android 15 xagapro、国际版 3.20.4。已备份中间包，确认同签名后覆盖安装，读取设备端 APK 的 SHA-256 与上述 46707b8403bd… 完全一致。以下结果更新上一节的断开状态。

- 单 P BV1g1Ufz4EYQ，列表提供自动和四档手选。自动模式提示宿主会话 1080P。12254990 字节，H.264 1920×1080 31.066300 秒，AAC 31.068299 秒，ffmpeg -v error -xerror 完整解码退出 0。首次菜单点击被 Vector 通知遮挡，误点不喜欢，立即撤销并看到「取消不喜欢」且按钮恢复灰色。
- BV1MW411H79p 第 3 P，CID 30988041，手选 1080P 档。下载进度 4% 后切后台，返回显示合并 27%。48925856 字节，编码尺寸为 1024×768，画质档位不等于像素尺寸。视频 1440.6674 秒、音频 1440.781315 秒。默认 ffmpeg null 输出有重复 DTS 提示，ffprobe 对视频 43221 个包检查无倒退或重复 DTS，使用 -fps_mode passthrough -enc_time_base:v 1:90000 完整解码退出 0，错误日志为空。
- 合并时取消提示目标可能不完整，系统保存位置留下 8399061 字节文件。再试时同时观察到 mikufans-video 与 mikufans-audio，传输期间取消显示已取消，工作线程和模块临时目录文件数均归零，系统保存位置留零字节文件。设备端两次取消产物、两份完整样本和上次 720P 文件均已清理。国际版 POST_NOTIFICATIONS 为用户固定拒绝，保留原权限，未验证通知显示。
- 缓存入口显示没有可导出的缓存，未实测完整缓存导出。经临时 Unix 套接字验证 loaded_video、export_status、export 全部 ok，最后一项打开菜单。移除转发，关闭本机 API，核对套接字和转发均无残留。
- 直播见子任务记录。原直播互动弹窗开关已恢复开启，保留最终包。仍需人工审阅未覆盖范围，未提交、归档或发布。

## 最终审阅

human-required，已满足。用户于 2026-12-30 明确同意按上述范围提交和归档三个子任务及集成记录。工作提交 `1f8428b`。保留通知权限、无缓存样本、取消后目标文件、画质档位与实际尺寸差异、调查关闭对照未复现等限制。未推送或发布。
