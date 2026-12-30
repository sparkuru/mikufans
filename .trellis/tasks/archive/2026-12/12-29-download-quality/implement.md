# 实施与回退

- [ ] 确认会话时序变更和取消边界，先扩展 DashSelection、来源解析及定向测试，再接入 ExportFlow 与 SAF。异常时还原旧确认流程和自动选择。
- [ ] 按父任务 implement.md 运行导出 JVM、构建和 Lint。覆盖重复画质、无兼容流、同档换源、1080P 失效只剩 480P、切 P、返回及保存取消。
- [ ] 实机核对简介与评论入口、自动与手选、重新选择、缓存和 API。用 ffprobe 核对分辨率、双轨和时长，用 ffmpeg -v error -xerror -i "$sample" -f null - 记录退出码。区分真实来源和受控失效。
