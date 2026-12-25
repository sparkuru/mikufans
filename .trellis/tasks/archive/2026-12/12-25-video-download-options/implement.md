# 方案 4 实施与验收

1. 审阅通过后启动任务。先读 android-conventions.md 第 405 行起的宿主 UI 和输出约束。核对 DirectMediaResolver、ExportEngine、ExportSession、ExportMessages 与已有 API 状态映射。
2. 用可替代的授权源覆盖来源优先级、未登录、超时、迟到回调、取消、错误分类、跨分 P 拒绝和实际选轨。复用既有测试夹具，覆盖已有缓存独立路径。
3. 实现任务级 WebView 适配及安全清理，再接入直接下载。保留现有会话和文件生命周期。核对配置、README、日志及 API 信息边界。不得将 research/prototype 作为产品依赖。
4. 按变更运行定向 JVM 检查、构建和 Lint。仅共享模块变更才扩展全套测试。

```sh
./hako gradle --no-daemon :app:testDebugUnitTest --tests 'im.majo.mikufans.feats.export.*'
./hako gradle --no-daemon :app:assembleDebug :app:lintDebug
git diff --check
```

5. 设备由执行端操作，主会话仅核对脱敏结果。Android 15 xagapro、国际版 3.20.4，先确认原包可恢复，遇安全确认停下。用 BV1g1Ufz4EYQ 同 CID 或等价普通短片做对照，不改账号与缓存。核对正常登录、匿名回退、取消、多 P、已有缓存，区分模拟与实测。每个新 MP4 单独运行下列命令，直接记录退出码，不接管道。

```sh
ffprobe -v error -show_entries stream=codec_name,width,height,duration "$file"
ffmpeg -v error -xerror -i "$file" -map 0:v:0 -map 0:a:0 -f null -
```

6. 清理仅由本次产生的文件，核对设备恢复状态。将实际结果和限制记入 verification.md。涉及登录态，提交或归档前按 review-and-archive.md 做人工审阅。

## 实施记录

- video-options-impl 完成授权来源、回退链和定向测试。第二轮修正网页请求重定向、本地文件写失败换源和开关读取时机。
- video-options-check 复核来源、限制标记和 DASH 解析，抽取共用解析器。最终导出 JVM 测试 232 项，无失败、错误或跳过。assembleDebug 成功，lintDebug 0 错误、31 警告，git diff --check 通过。
- 调试包 SHA-256 为 5cd4b444f2043c37f6f736e4d14ddfdb1b08f8c65ae17535d88dacd01efe1008。video-options-device 负责设备和匿名对照，见 [verification.md](verification.md)。提交及归档前需人工审阅登录态改动与设备证据。

## 播放器入口追加验收

video-options-player 与 video-options-device 依据用户截图和 [控件层级](research/player-controls.md) 完成 R6。第 14 轮修正控件延迟加载和重建后重新绑定问题。最终安装包 SHA-256 为 a65795e94e6a976d9079014d37a371709b962fd0731166c0d451068431eb1da4，导出 JVM 241/241，Lint 0 错误、30 警告。两页展开和菜单点击、收起和自动隐藏已在 Android 15 实测。按用户最新要求保留安装及旧版备份。

## 导出弹窗追加验收

video-options-dialog 实现首层圆角选择弹窗。video-options-player 第 16 轮安装 86861e084b089afe93439acee15dd2ae059d01f83973c210a43e0e0f837bd595，验证整行操作、返回和取消，详见 [实机截图](research/export-dialog.png) 与 [记录](verification.md)。定向测试 241/241，Lint 0 错误、30 警告。横屏、深色、大字号和小屏仍待实测。
