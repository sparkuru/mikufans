# 本机视频 API

在 mikufans 设置的「隐私」开启「本机视频 API（ADB）」，重启国际版 3.20.4。关闭开关后也需重启。该选项默认关闭，不参与配置导入导出。只在宿主主进程存活时可用。

本机抽象套接字名为 `im.majo.mikufans.video.v1`。只接受 Android shell UID 2000 的连接。电脑端使用受限目录内的 Unix 套接字做临时转发。仅在信任的调试设备上使用，使用完移除转发。不要把转发暴露到局域网。

每个连接发送一个 UTF-8 JSON 对象，以换行结束，正文最多 511 字节。一次调用返回一行 JSON 后关闭。成功含 `ok=true` 和 `data`，失败含 `ok=false` 和 `error`。

| 方法 | 请求 | 范围 |
| --- | --- | --- |
| 视频信息 | `{"method":"video","bvid":"BV1GJ411x7h7"}` | 公开简介及统计 |
| 评论 | `{"method":"comments","bvid":"BV1GJ411x7h7","page":1}` | 公开评论，页码从 1 开始 |
| 转发信息 | `{"method":"reposts","bvid":"BV1GJ411x7h7"}` | 公开视频分享计数，不列出转发人 |
| 前台视频 | `{"method":"loaded_video","bvid":"BV1GJ411x7h7"}` | 当前页面的标题、简介、播放、点赞、收藏、评论和分享数 |
| 前台分享数 | `{"method":"loaded_reposts","bvid":"BV1GJ411x7h7"}` | 当前页面的分享计数 |
| 已加载评论 | `{"method":"loaded_comments","bvid":"BV1GJ411x7h7","page":1}` | 前台视频已加载的一级评论 |
| 导出 | `{"method":"export","bvid":"BV1GJ411x7h7"}` | 已启用导出、宿主前台详情页与 BV 号一致时打开导出菜单 |

查询不携带账号凭据。受限视频或接口风控可能导致未返回数据。导出返回 `confirmation_required` 表示已显示菜单，文件仍需用户在手机上选择直接下载或缓存导出、确认内容及目标。最终状态见手机进度提示。

## 调用示例

在安装了 adb、Python 3 的 Linux 电脑上选择已授权设备。以下示例使用私有临时目录，不开放 TCP 端口。

```sh
export ANDROID_SERIAL=你的设备序列号
work=$(mktemp -d)
adb forward --no-rebind "localfilesystem:$work/api" localabstract:im.majo.mikufans.video.v1
python3 - "$work/api" <<'PY'
import json, socket, sys
with socket.socket(socket.AF_UNIX) as client:
    client.settimeout(20)
    client.connect(sys.argv[1])
    request = {"method": "video", "bvid": "BV1GJ411x7h7"}
    client.sendall(json.dumps(request).encode() + b"\n")
    print(json.loads(client.makefile("rb").readline()))
PY
adb forward --remove "localfilesystem:$work/api"
```

未收到响应时检查设备、前台宿主、开关及授权。评论的 count 和 size 属于上游分页信息，实际可读条数以 replies 为准。匿名访问后续页可能返回 unavailable。分享统计不等同于动态转发清单。未知字段和错误页码会被拒绝。

`{"method":"export_status","bvid":"BV1GJ411x7h7"}` 查询该视频匹配的进行中任务或最近一次持久化结果。响应包含 source、state、created_at、updated_at（毫秒）和 error_code。无匹配记录时为 no_data。选择菜单或取消选择并不会创建新任务，需结合 created_at 判断，不能将旧结果当作本次完成。

当上游提供分 P 数据时，video 返回 parts 数组，每项包含 page、title 和字符串 cid。export_status 也返回字符串 cid 和 page。直接下载没有可靠序号时 page 为 null，可按 cid 关联 parts。相同 BV 号仍只保留当前任务或最近一次结果，不能按分 P 查询历史。缓存导出由用户在手机上选择分 P。

comments 返回 partial，表示本页实际返回条数少于按 count 和 size 推算的条数。has_more 仅表示还有后续页码，不保证匿名请求可以读取。空评论区成功返回空数组，关闭时返回 comments_closed，响应缺少 replies 或类型非法时返回 invalid_response。

确认保存后，如果系统文件提供方无法打开所选目标，export_status 返回 state=failed、error_code=TARGET_UNAVAILABLE。取消系统文件选择没有提交任务，仍可能查到上一次结果。

## 当前视频与公开查询

三个 loaded_ 方法读取国际版当前普通视频详情页的内存数据，响应标记 source=host。必须在前台、窗口有焦点且 BV 号匹配。离开页面、宿主没有相应数据或 BV 不匹配时返回 no_data。不会发起额外网络请求，也不会自动切换到公开查询。视频导出开关与这三种查询独立。统计是宿主最近一次加载的值，可能与公开接口的刷新时间不同。简介只拼接文字片段，不包含富文本样式。

## 查询国际版已加载的一级评论

`{"method":"loaded_comments","bvid":"BV1GJ411x7h7","page":1}`

打开对应视频的普通详情页和评论区，按需向下滚动。此方法从当前详情页核对 BV 与 aid，再读取宿主评论列表已加载的一级评论。不会代替用户滚动或使用账号凭据发起评论请求。只返回评论 ID 与正文，未含楼中楼、独立置顶卡片和用户资料。

每页最多 20 条，按首次加载顺序去重。loaded 是本次在内存中保留的条数，has_more 表示能否读取下一页已加载内容，host_end 表示宿主分页游标是否到末尾。已加载条数与详情页包含楼中楼的总数可能不同。离开详情页、暂停页面或最后一批加载超过两分钟后需重新加载。最多保留 500 条，不写入文件。未加载、页码超出已加载内容或切换视频后查询旧 BV 时返回 no_data。普通 comments 方法仍只查询公开评论。

## 统计与错误

video 的 like、view、favorite、reply、share 保留非负整数，包括零。字段缺失、null 或负数时该项返回 null。reposts 取相同的 share 计数，缺失时返回 no_data。非整数类型视为 invalid_response。reposts 无法提供转发人、转发目标或动态列表。

| 错误 | 含义 |
| --- | --- |
| no_data | 请求成功但无可返回的数据，或指定的内容尚未加载 |
| restricted | 上游拒绝访问，可能与登录、权限或接口访问限制有关 |
| not_found | 未找到视频 |
| unavailable | 网络错误或上游暂时无法提供有效结果 |
| invalid_response | BV 不匹配或返回格式异常 |
| response_too_large | 上游响应超过 2 MiB |
