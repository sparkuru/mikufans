# 跟踪国际版 3.20.4 README 未解决事项

## 需求

依据 [readme.md](../../../../../readme.md#features)，面向 com.bilibili.app.in 3.20.4。汇总修复、批量转发、直播、隐私及 Server Mode 的需求和验收结果，排除明确不做的空降助手。

## 验收标准

- [x] 逐项记录子任务验收结果和未验证范围，排除已勾选项及标注不做的空降助手。

## 子任务

- [复核短链分享清理](../12-16-share-cleanup-review/prd.md)
- [修复收藏夹信息丢失](../12-16-favorites-info/prd.md)
- [排查并修复复制失败](../12-16-copy-failure-review/prd.md)
- [修复分区](../12-16-repair-regions/prd.md)
- [站内多选用户视频批量转发](../12-16-batch-repost/prd.md)
- [直播界面干扰控制](../12-16-live-ui/prd.md)
- [复核去遥测覆盖范围](../12-16-telemetry-review/prd.md)
- [通过API调用国际版原生功能](../12-16-server-mode/prd.md)

[真机验收汇总](verification.md) · [本机 API 使用说明](../12-16-server-mode/api.md)

## 2026-12-17 进度快照

1 个主任务、8 个直接子任务和 8 个下级任务的 PRD 清单已勾选。以下为上轮实现和验证记录，Git 提交与 Trellis 归档待审查。后续优先级见[主线](../../../../mainline.md)。

- 真机已验证收藏夹列表、十个分区、短链与分 P 播放、复制样例、三项直播开关及组合、好友选择与返回、本机 API、直接下载和缓存导出。转发统计只提供分享数。API 测试结束后已关闭。
- 本机模拟覆盖空收藏夹和转发回执，未向好友发送消息。直播自动关注卡实测命中，互动通知、弹幕投票和购物浮卡独立回调缺少样例。
- 遥测对照采用 Android 11 历史开关记录及 Android 15 开启时的入口观测，未验证服务端收包。分阶段测试结果和最终 APK 哈希见[验收汇总](verification.md)。
- 放行后台启动后同步恢复仅是已观察现象。无需手动启动与后台限制的对照移交[独立 P0](../../../12-17-settings-cold-start/prd.md)。
