# 2026-12-10 宿主内探针日志摘录

来源：`rk3568_firefly_aioj`（Android 11）上 `/data/adb/modules/zygisk_vector/cli log cat` 的输出，标签 `VectorContext`，消息前缀 `MikufansG0Probe `。仅摘录与本任务证据相关的行，未包含地址、账号、标题或其他缓存内容。

```text
# 首次注入前，用宿主子进程确认通道可用（探针不作用于该进程）
2026-12-10T09:15:03  <pid 4224 :download>    MikufansG0Probe process_match=false
2026-12-10T09:19:31  <pid 5330 :pushservice> MikufansG0Probe process_match=false

# 主进程首次注入（PID 5462）
09:19:47  MikufansG0Probe process_match=true
          MikufansG0Probe attach_hook_installed
09:19:47  MikufansG0Probe target_package_loaded
09:19:51  MikufansG0Probe target_attach_received
09:19:51  MikufansG0Probe target_ready
09:19:51  MikufansG0Probe reply_hook_installed
09:19:56  MikufansG0Probe cache_verified part=1 tracks=2 bytes=29359894 digest_matches_twice=true   # 线程 5804
09:20:04  MikufansG0Probe reply part=1 aid=18994029 cid=30988039 category=BIZ_TYPE_UGC video_representations=4 dash=4 segment=0 other=0 dash_audio_representations=3 quality=32 video_codec_id=7 drm_proto=0 preview_proto=false
09:20:26  MikufansG0Probe reply part=2 aid=18994029 cid=30988040 category=BIZ_TYPE_UGC video_representations=4 dash=4 segment=0 other=0 dash_audio_representations=3 quality=32 video_codec_id=7 drm_proto=0 preview_proto=false

# 媒体事实修订版（APK f951286…7512）注入后（PID 6733）
09:25:59  MikufansG0Probe attach_hook_installed
09:26:03  MikufansG0Probe target_attach_received
09:26:03  MikufansG0Probe target_ready
09:26:03  MikufansG0Probe reply_hook_installed
09:26:09  MikufansG0Probe reply part=1 ... （同前结构）
09:26:09  MikufansG0Probe media part=1 video=4 video_ids=none video_base=4 video_https=0 video_host_ok=4 video_host_other=0 video_backup=8 video_fields_unavailable=0 audio=3 audio_ids=30216,30232,30280 audio_base=3 audio_host_ok=0 audio_host_other=0 audio_backup=6 audio_fields_unavailable=0
09:26:09  MikufansG0Probe cache_verified part=1 tracks=2 bytes=29359894 digest_matches_twice=true
09:26:23  MikufansG0Probe media part=2 video=4 video_ids=none video_base=4 video_https=0 video_host_ok=4 video_host_other=0 video_backup=8 video_fields_unavailable=0 audio=3 audio_ids=30216,30232,30280 audio_base=3 audio_host_ok=0 audio_host_other=0 audio_backup=6 audio_fields_unavailable=0

# 撤销作用域并禁用探针后重启主进程（PID 7469），只加载原模块
09:27:20  Loading module im.majo.mikufans
09:27:20  Loaded module im.majo.mikufans successfully.
```

## 解读与边界

- `cache_verified` 是宿主进程内真实读取结果：查询、路径检查、只读双次读取与摘要比对均成功；读取后设备侧复核源文件哈希未变。
- `reply`／`media` 进入的是播放器统一回复，两条分 P 结构一致；P2 当时无离线缓存目录，界面播放推进到 00:28／13:27。
- `video_ids=none` 只表示 `getId` 名称或取值不适用，摘要行仍有 `quality`／`video_codec_id`；`video_https=0`、`audio_host_ok=0` 表示地址 scheme 或域名不在探针的窄白名单内，实现必须做规范化与多域名校验。
- 该摘录不证明真实选择的表示、账号权益、非普通内容拒绝、文件输出或后台行为。
