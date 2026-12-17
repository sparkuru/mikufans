见[本机接口验证](../12-16-server-mode/verification.md)及[接口使用说明](../12-16-server-mode/api.md)。

## Android 15 多 P 下载

在 xagapro 上打开 BV1MW411H79p，分集列表共 98 项。video 返回 P1 CID 30988039、P2 CID 30988040。手动从 P6 切换到 P2 后通过 export 唤起确认，选择下载当前分 P。系统文件选择器写入 Download/miku121602.mp4。export_status 从 preparing 过渡至 running 和 done，始终返回 direct、CID 30988040，page 为 null。文件大小 28042463 字节，ffprobe 显示 H.264 640×480 806.4674 秒、AAC 806.590952 秒，匹配播放器 13:27。

FFmpeg 默认输出时间基下出现重复 DTS 提示，使用 passthrough 和 1:90000 时间基完整解码，-xerror 返回 0，无错误输出。手机和本地测试副本已清理。已关闭 API 并移除转发。多 P 缓存选择仍未实测。

下载期间观察到进度从 100% 退至 65%。视频、音频下载以及合并输出分别使用了不同的总字节数。改为按阶段显示当前轨道进度。

修复后在同一 P2 经播放页导出按钮复验。前台弹窗依次显示下载视频轨道（0% 至 100%）、下载音频轨道（采样 16% 至 99%）和正在导出（采样 8% 至 28%）。输出文件同为 28042463 字节，已清理。通知使用相同阶段数据及文案，未独立核对通知栏。

## 多 P 缓存跨集选择

xagapro 国际版 3.20.4，BV1MW411H79p。宿主仅缓存 360P 的 P1（17:38）和 P2（13:27）。播放 P2 时调用 export，手机选择「导出已有缓存」，选择器正确列出两项，手动选 P1。保存至 Download/miku121604.mp4 后，export_status 先后返回 running 和 done，均为 source=cache、page=1、cid=30988039、error_code=null。

输出 29331988 字节，H.264 480×360 1057.599800 秒、AAC 1057.740159 秒，匹配 P1。FFmpeg 使用 passthrough 和 1:90000 时间基完整解码，-xerror 退出 0。删除本次两集缓存和两个 MP4 副本，关闭本机 API，移除临时转发。

## 目标不可用与时钟回拨

原先系统提供方打开失败时会跳过 ExportSession，状态查询可能返回上一次成功记录。改为先持久化任务再检查目标，目标不可用时不解析媒体，记录 FAILED / TARGET_UNAVAILABLE。首轮回归发现任务创建后时钟回拨会使状态停留在 PREPARING，已用任务更新时间初始化会话时间下限。保留回拨条件后 ExportSessionTest 19/19 通过。拒绝打开文件的路径以空描述符模拟，未修改真机存储权限。
