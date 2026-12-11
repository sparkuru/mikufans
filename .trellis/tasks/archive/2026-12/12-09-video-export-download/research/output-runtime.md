# Android 11 输出与文件授权：宿主内实测

2026-12-10，在 `rk3568_firefly_aioj`（Android 11）、宿主 `com.bilibili.app.in` 3.20.4 / 8230800 上，用一次性宿主内探针验证输出门槛。探针包 `im.majo.mikufans.g0probe`、APK SHA-256 `0ccf7af265d97ff495338da52f0c3f743ae4993489e4554a43ffadf4a06453d0`，仅声明宿主作用域；取证后已撤销作用域、禁用并卸载，原模块未改动。

## 做了什么

1. 通过宿主原界面重建公开样本 `BV1MW411H79p` P1 缓存（CID 30988039、`is_completed=true`、29,359,894 字节）。
2. 探针 hook 宿主 `Activity.onResume`，只在 `com.bilibili.ship.theseus.detail.UnitedBizDetailsActivity` 首次恢复且已校验缓存时，以该 Activity 身份 `startActivityForResult(ACTION_CREATE_DOCUMENT, type=video/mp4)`；再 hook `Activity.onActivityResult` 取结果。
3. 人工在系统文件选择器选择「下载」目录、保留建议名 `mikufans-g0-output.mp4` 并保存。
4. 探针在工作线程中打开该文档 URI 的 `rw` 描述符，用 `MediaExtractor` 读取两条缓存 `.m4s`，`MediaMuxer(FileDescriptor, MUXER_OUTPUT_MPEG_4)` 直接写入文档，随后关闭描述符。

## 结果

- `saf_picker_requested` → `saf_result_ok`：宿主自己的 Activity 能取得系统文档授权，返回 `content` URI 且可 `rw` 打开。
- `mux_done video_samples=31729 audio_samples=45555 last_pts_ms=1057716 bytes_bucket=lt40m`，紧接 `output_direct_done`：**未触发**临时文件回退（`mux_fd_unsupported` 未出现），说明该文件提供程序的描述符可直接被 `MediaMuxer` 写入。
- 设备文件 29,331,744 字节；主机 `ffprobe` 显示 H.264 480×360 视频 1057.60 s、AAC 44.1 kHz 双声道音频 1057.74 s，容器总时长 00:17:37.74，与缓存条目 `total_time_milli=1057739` 一致。
- 包级顺序号：31,729 个视频包 DTS 严格递增、PTS 正常重排（B 帧），无 DTS 回退；解码抽出 60 s 帧画面正常。
- 音频 `volumedetect`：平均 −30.7 dB、峰值 −6.0 dB，与先前主机 FFmpeg 无转码封装的同一缓存样本读数一致，说明音轨内容未被破坏。
- 探针宿主机目录中未留下临时文件（直接写路径成功）。

## 边界与未验证

- 只覆盖一个公开普通样本、一个 Android 11 设备、一个文件提供程序（DocumentsUI「下载」）。未覆盖：取消选择、同一名称已存在、提供程序不支持随机访问或 `rw` 描述符不可 seek、空间不足、写入中途失败、Android 13+ 的通知权限。
- 未验证后台：探针任务只在宿主前台/可见期间运行；离开页面或锁屏后模块独立线程能否继续、是否需要前台服务或唤醒锁、宿主进程被系统回收后的表现，均未测试。
- 未验证：真实“下载当前分 P”的来源选择（哪条表示、鉴权与防盗链）、非普通或未知类别拒绝、受限账号、进度展示与取消。
- 本次验证使用了宿主 Activity 自己的授权，不涉及跨 UID 传递，也未使用模块应用 Provider。
- 现场清理：删除本任务创建的输出文件与测试缓存（下载目录为空、缓存表 0 条），卸载临时包并核对原模块启用状态与作用域未变，恢复原前台应用、锁屏与休眠。
