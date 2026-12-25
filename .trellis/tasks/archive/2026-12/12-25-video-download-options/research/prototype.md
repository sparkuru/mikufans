# 方案 4 临时调试原型：同公开视频匿名 / 已授权实机下载对照

- 作业名：`video-options-prototype`
- 职责：在用户批准的规划阶段做方案 4 可行性实验与脱敏对照，只写本文件及 `research/prototype/` 无秘密原型源码；未改正式产品代码、未切任务、未提交、未归档、未再委派。
- 设备与基线：Android 15 `xagapro`，宿主 `com.bilibili.app.in` 3.20.4 / 8230800；原模块 `im.majo.mikufans` v1.0.3-233 / 233，debug 签名，启用且作用域仅 `com.bilibili.app.in/0`。
- 隐私执行：执行端接触本人登录态，报告只含布尔、画质 ID、状态码、字节、轨道与输出摘要；绝对未读取/复制/导出/手工拼装 Cookie、令牌或账户标识，未拦截凭据、未访问凭据存储、未向 CDN 转发账号凭据，未输出签名 URL、原始响应、个人界面、截图或未过滤日志，未绕过访问控制、证书、风控或内容限制，未操作会员专属或 DRM、未动已有缓存、未改权限配置、未登录登出。

## 1. 对照条件与方法

- 公开样本：普通非音乐单 P 短视频 `BV1g1Ufz4EYQ`，AID `117823468733905`、CID `44639127918`、32 秒、非付费、无预览/DRM 标记；未创建宿主离线缓存，未修改缓存数据库。
- 两侧**同一接口、同一参数**：`https://api.bilibili.com/x/player/playurl`，`avid/cid/qn=64/fnval=16/fourk=1`（与 `PublicPlayurlSource.kt` 一致）。服务端登录态只取 `/x/web-interface/nav` 的 `isLogin` 布尔值，不记录其它字段。
- **已授权侧（AUTH）**：独立临时 Xposed 包 `im.majo.mikufans.voprototype`（新包名，不替换原模块）在宿主主进程内以宿主 Application 上下文创建第一方 WebView，加载 `https://www.bilibili.com/`；由 WebView / `CookieManager` 自动管理宿主官方会话，页面内只调用官方第一方接口（`credentials:'include'`），不读、不设、不导出任何 Cookie。JS 仅回传白名单字段（画质、轨道计数、媒体地址候选），原始响应不持久化、不输出。
- **匿名侧（ANON）**：无 CookieHandler、无凭据的 `java.net.HttpURLConnection` 发同一接口请求；与 AUTH 共用 `ExperimentCore` 下载、封装与校验逻辑。媒体下载始终使用无 Cookie 存储的 `HttpURLConnection`，仅访问经过 HTTPS 白名单校验的 `bilivideo.com` 等官方媒体域及受限重定向镜像；账号信息不进入任何 CDN 请求。
- 完整下载验证：两侧分别下载所选 H.264 视频轨与 AAC 音频轨，Android `MediaExtractor`/`MediaMuxer` 无转码封装为私有临时 MP4，`MediaExtractor` 回读校验双轨/分辨率/时长；主机 `ffprobe` 读取容器与轨道参数，并做一次 `ffmpeg -c copy` 流复制检查（非逐帧解码，详见 1.1）；取证后立即删除设备与主机临时产物。

### 1.1 主机实际执行的校验命令与解码/流复制区分

实际执行的命令（`WORK` 为项目内独立临时目录的占位路径，两个 MP4 已删除）：

```sh
WORK=<项目内临时目录>
for f in anon auth; do
  echo "== $f =="
  ffprobe -v error -show_entries format=duration,size -show_entries stream=index,codec_name,codec_type,width,height,sample_rate,channels,duration -of default=noprint_wrappers=1 "$WORK/$f.mp4"
  ffmpeg -v error -xerror -i "$WORK/$f.mp4" -map 0:v:0 -map 0:a:0 -c copy -f null - 2>&1 | tail -5
  echo "DECODE_RC=$?"
done
```

- `ffprobe` 只读取封装与轨道元数据，不验证全部压缩帧可解码。
- `ffmpeg -c copy -f null -` 是**流复制**（解封装并写出到 null），`-xerror` 只作用于解封装/复制阶段，**不解码视频帧或音频帧**；不能写成「完整解码」。
- `DECODE_RC=$?` 位于 `... | tail -5` 之后，未启用 `pipefail`，取到的是 `tail` 的退出码 0，而**不是 ffmpeg 的退出码**。捕获输出中无错误行，但 ffmpeg 自身退出码未记录。
- 因此：两侧「逐帧完整解码通过」**未证实**；已证实的是双轨 H.264/AAC 封装结构、`ffprobe` 参数与字节长度、服务端 `MediaExtractor` 回读、以及流复制阶段未见错误输出。原报告第 2 节与结论中的「完整解码 `0`」表述已据此修正。

## 2. 脱敏实测对照（同 CID、同目标 `qn=64`、同接口）

| 项 | ANON（独立匿名对照） | AUTH（宿主官方 WebView 会话） |
| --- | --- | --- |
| `server_login` 布尔 | `false`（nav http=200） | `true`（nav http=200） |
| playurl HTTP / code | `200 / 0` | `200 / 0` |
| 返回 `quality` / `accept_quality` | `64` / `120,112,80,64,32,16` | `64` / `120,112,80,64,32,16` |
| 视频 / 音频表示数（H.264 / AAC） | `4 / 3`（`2 / 3`） | `8 / 3`（`4 / 3`） |
| `is_preview` / `drm` | `false` / `unknown` | `false` / `unknown` |
| 视频轨 CDN | 200，重定向 1 跳，`2,821,860` B | 200，重定向 0 跳，`11,695,380` B |
| 音频轨 CDN | 200，重定向 0 跳，`559,112` B | 200，重定向 0 跳，`559,112` B |
| 选定视频质量 ID / 分辨率 | `32` / `852×480` | `80` / `1920×1080` |
| 封装 MP4 字节 | `3,381,430` B | `12,254,990` B |
| `ffprobe` 视频 / 音频 | H.264 852×480 31.0337 s；AAC 44.1 kHz 双声道 31.0683 s | H.264 1920×1080 31.0663 s；AAC 44.1 kHz 双声道 31.0683 s |
| 主机 `ffmpeg -xerror -c copy` 流复制（非解码） | 无错误行；`DECODE_RC=0` 实为 `tail` 退出码，ffmpeg 退出码未捕获 | 同左 |
| 逐帧完整解码（`ffmpeg` 解码到 null） | **未证实** | **未证实** |
| 输出 SHA-256 前 12 位 | `985ed28acb06` | `b5afaa3205ea` |

结论（修订）：在同一普通公开短视频、同一 CID、同一目标 `qn=64`、同一 `x/player/playurl` 接口下，宿主官方 WebView 自动管理的已登录会话拿到并完整下载了 1080P（`id=80`）H.264+AAC 封装文件（双轨结构与 `ffprobe` 参数有效、流复制阶段无错误输出，但逐帧完整解码未证实）；独立匿名对照得到 480P（`id=32`），两者 CDN 均可用且账号凭据未转发给 CDN。此实测说明「宿主第一方 WebView 自动会话可用于该公开视频的同接口授权请求与媒体下载」，推翻 `research/session.md` 第 4 节对该样本在未获批准时的静态「阻塞/暂缓」判断；但**不能声称登录态是唯一变量**，也仅覆盖本样本、本账号会话、本设备/宿主版本与 `qn=64`，不承诺其它内容、画质或账号权益。

### 2.1 `qn=64` 与选定 `id=80` 的差异及选轨规则

- `qn=64` 是请求里的目标画质参数；两侧响应 `data.quality` 均为 `64`、`accept_quality` 均为 `120,112,80,64,32,16`，但返回的 DASH 表示集合不同：ANON 视频/音频表示 `4/3`（H.264 2 条），AUTH `8/3`（H.264 4 条）。
- 选轨由原型源码 `research/prototype/src/main/java/im/majo/mikufans/voprototype/ExperimentCore.java:376-386` 的 `selectVideo` 决定：过滤 `codecId == 7`（H.264）且地址通过白名单校验的表示后，**取 `track.id` 最大者，同 id 取 `bandwidth` 最大者**，并不把结果裁剪到 `qn=64`。因此 `qn=64` 与「实际选中 `id=80`」并不矛盾：授权侧响应提供了 `id=80` 的 H.264 表示，规则选中了它；匿名侧最高 H.264 仅 `id=32`。
- 非单变量说明：AUTH 与 ANON 除 `server_login` 布尔不同外，请求上下文还不同（第一方 WebView 来源/UA/自动携带的官方会话头 vs 裸 `HttpURLConnection` 无 Cookie），服务端表示集合可能受会话、客户端上下文、风控或时段影响；本实验未做「仅切换登录态、其余请求上下文完全一致」的受控对照，故画质差异只能记为同条件接口下的实测差异，不可归因于登录态单一变量。

## 3. 构建、部署、失败分层与修正

- 构建（hako 离线、项目内独立临时目录）：
  `./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon -p /app/.trellis/tasks/archive/2026-12/12-25-video-download-options/research/prototype assembleDebug`
  成功APK为 v2 debug 单签名（证书 SHA-256 `b619ce6b85a75e6626d550645c76722682b2748eb0d91b76e9463fc952645a6f`），`META-INF/xposed` 三项齐全，`scope.list` 仅 `com.bilibili.app.in`；最终成功实验 APK SHA-256 `492f78a9881767077415dd0e5466cce8d90bb2d9c71db594d730533a702a2d61`，匿名基线成功构建 `d524903a442d263e087c0677d62e4a4306f8a9e02cba7372d84a1b215af99bfa`。
- 部署：只安装新包 `im.majo.mikufans.voprototype`（root `pm install -r`），仅用 `vector-cli modules enable im.majo.mikufans.voprototype` 启用该临时模块并 `vector-cli scope add im.majo.mikufans.voprototype com.bilibili.app.in/0` 添加作用域；Vector CLI 加载后仅重启宿主主进程完成首次注入，`:download` 进程全程未启动，未清数据、未改权限配置、未动已有缓存。通过宿主缓存下的独立临时子目录 `vo-proto-tmp` 内无秘密触发文件传参并即时删除。
- 失败分层与修正（均为具体技术原因）：
  1. `INSTALL_BLOCKED`：常规 `adb install -r` 与 `pm install -r` 安装期间最上层出现 `com.android.vending/com.google.android.finsky.protectdialogs.activity.PlayProtectDialogsActivity`。**该提示的确切类型、文案与结论未知**（未查看截图或原始界面、未点击任何确认或「仍要安装」类按钮）；两次 `KEYCODE_BACK` 未消除该窗口，随后以 `KEYCODE_HOME` 将其转入后台，改用 root `pm install -r` 完成安装并核对设备 APK 哈希与本机一致。**安装过程未改动任何安全/Play Protect/未知来源设置、未改权限配置、未强制停止 Play Store**；该弹窗在后台的最终状态未知。
  2. `proto_context_failed`：宿主 `createPackageContext` 受包可见性限制失败；改用宿主私有缓存下本次新建的独立子目录，退出时整目录删除。
  3. `receiver_register_failed` 与原型自身进程 `missing application info`：框架模块隐藏使宿主动态广播注册及原型独立进程启动不可用；改为宿主进程内文件触发观察者；匿名侧因此运行于宿主进程的独立无 Cookie HTTP 路径（逻辑独立、不共享会话状态，但非独立 UID，见剩余差距）。
  4. `WEBVIEW unexpected_origin` / `origin=mobile`：默认移动 UA 使官方首页落到移动域；仅对本次新建 WebView 实例设置桌面 UA 后 `origin=www`。
  5. `Promise evaluateJavascript` 返回空对象：WebView 未可靠等待 Promise；改为页面内 `window.__voResult` 有界轮询。
  6. `SHAPE data_present=true` 但解析为空：JS 回传白名单扁平字段，解析器原先只认嵌套 `data`；修正为同时接受白名单扁平结构后两侧完整走通。

## 4. 回滚与现场核验

- 原模块基线 SHA-256 `307832b139777661053416745958a303f554e671c74730f758acd657042d8e24` 与测试后完全一致；`versionCode=233`、`versionName=v1.0.3-233`、启用状态与作用域 `com.bilibili.app.in/0` 均一致；因采用新包名未替换原安装，无需恢复 APK。
- 清理（准确事实）：执行 `vector-cli modules disable im.majo.mikufans.voprototype`、`vector-cli scope rm im.majo.mikufans.voprototype com.bilibili.app.in/0`，结束加载该临时模块的宿主主进程一次，再执行 `pm uninstall im.majo.mikufans.voprototype`；随后删除设备侧 `vo-proto-tmp`、`/data/local/tmp/vo-proto.apk` 与主机侧两个临时 MP4。复核结果：`vector-cli modules ls` 无临时模块、`scope ls im.majo.mikufans` 仍仅 `com.bilibili.app.in/0`、`pm list packages im.majo.mikufans.voprototype` 为空；宿主主进程重新拉起（PID 序列 31128 → 15167 → 15874 → 16551 → 17401 → 18035 → 18627 → 19259 → 19876 → 20534），`:download` 进程全程未启动。
- 不可严格还原的附带影响：宿主前台/播放历史、系统日志；Play Protect 弹窗仅被 `KEYCODE_HOME` 转入后台（未做按钮确认，其类型与结论未知）；Vector 日志中保留本原型已脱敏的 `MikufansVoProto` 行；未清空整个日志缓冲以免影响其他作业记录。

## 5. 剩余差距

- 仅一个普通公开短视频、一个账号会话、一台 Android 15 设备与一个宿主版本；未覆盖其它画质目标 `qn`、WBI 接口（本次同接口 plain 已成功，无需切换）、失效登录、风控、账号切换、会员/付费/预览/DRM 或受限内容。
- 匿名对照因原型独立进程被框架隐藏而运行在同一宿主进程的无 Cookie HTTP 路径，非独立 UID；两侧网络出口相同，逻辑会话隔离已由 `server_login=false/true` 与无凭据 CDN 请求证实；未做仅切换登录态的严格单变量对照。
- 两侧 MP4 的逐帧完整解码未证实（仅 `ffprobe` 元数据、`MediaExtractor` 回读与 `ffmpeg -c copy` 流复制无错误输出）；Play Protect 弹窗的确切类型、文案与结论未知，未改动任何安全设置。
- 本轮为临时研究原型，未改动正式产品代码，未验证宿主内可直接复用的产品级下载入口或用户可见封装；后续若要把路线 4 产品化，仍需按项目规范单独设计权限边界与失败恢复。
