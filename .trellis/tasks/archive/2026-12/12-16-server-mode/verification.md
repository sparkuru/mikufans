# Android 15 本机接口验证

xagapro，国际版 3.20.4 / 8230800。调试包 222，启用本机 API 后重启宿主，ADB 从私有目录的 localfilesystem 转发至 localabstract，未打开手机或主机 TCP 端口。

- BV1GJ411x7h7 返回标题、简介以及播放、点赞、收藏、评论和分享值，reposts 与 video 的 share 同为 514476。未使用用户登录凭据。
- 评论第 1 页公开可读 3 条，分页元数据 size=20，第二页 unavailable。未验证关闭评论、无评论、末页、零分享、账号特有内容。未实现转发人记录。
- 无效方法、BV 号、页码分别返回 invalid_method、invalid_bvid、invalid_page。首页调用导出 not_ready，切换到视频详情后错误视频号返回 video_mismatch，正确 BV 号返回 confirmation_required，再次请求 busy。
- 缓存导出入口可达，本次提示没有可导出的缓存。直接下载经过确认和系统文件选择，输出 26309663 字节 MP4。ffprobe 确认 H.264 852×480 212.2003 秒及 AAC 212.309 秒。已清理两个测试副本。该视频没有本地缓存。
- 关闭开关重启宿主后相同客户端无响应，已移除临时转发。未在第三方应用 UID 上测试拒绝行为。仅支持设备 shell UID，调试电脑上谁能访问转发套接字由电脑端权限决定。

- 补测 BV1J8UKzoEa4 的 P1。宿主缓存 360P 后，经 API 唤起并手动确认导出，得到 1596164 字节 MP4。ffprobe 确认 HEVC 640×360 59.967 秒、AAC 60.010 秒。已清理手机和本地导出副本，以及本次新建的单条离线缓存。多 P 未验证。
- export_status 对缓存导出返回 source=cache、state=done，直接下载重启后仍可查到 done，其他 BV 号返回 no_data。未结束的请求行约 3.1 秒后断开。复核 adb forward --list 为空。

## 分 P 与评论补测

在 xagapro 上运行 video-api 测试组，6/6 通过。以受控 JSON 验证评论为空、已关闭、末页、受限、格式异常，以及双 P 的大整数 cid 精度、零分享与缺失统计。测试使用实际 Android JSON 解析器，未访问账号。未覆盖真实多 P 文件导出或线上关闭评论样本。

## 普通应用与 ADB 对照

xagapro Android 15，主包 a345311d，宿主前台 BV1MW411H79p。启用 API 后 shell 通过临时转发读取 export_status，调用 export 确认手机弹出菜单并返回退出。通过独立测试组 `am instrument -w -e group video-api-access im.majo.mikufans.test/im.majo.mikufans.feats.hook.ShareLinkPurifierTestRunner` 以模块应用 UID 10239 发起 video、export_status、export。三次均在 connect 阶段收到 EACCES，未收到数据，前台没有触发菜单。此结果验证该设备系统层的拒绝，不覆盖连接到达服务端后的 UID 检查。测试只在人工准备前台与监听器后单独执行，未加入默认回归。未启动、超时不作为拒绝通过。

测试前后 shell 均能使用服务。已卸载测试包，移除临时转发，关闭开关并重启宿主至 MainActivityV2。
