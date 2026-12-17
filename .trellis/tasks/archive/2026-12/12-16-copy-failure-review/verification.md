# Android 15 复制复核

xagapro，国际版 3.20.4 / 8230800，调试版 222。临时在 copyLink 写入后将同一进程剪贴板首条文本与原 URL 逐字比较，仅输出布尔值。动态 1282307312812294146 的小店网页链接及奥利奥商品链接、BV1ZGUNzJE5N 置顶评论优惠券均为 true，显示已复制并停留原页面。已从源码删除核对代码。未复现复制失败，未测试旧评论组件和系统静默拒绝写入。异常抛出时不会进入成功提示。未据此扩大拦截。

Android 15 ShareLinkPurifierTestRunner 全部 66 项通过，包含商品相邻文本、折行和尾部空白。

## 复制后确认

对照 ae5365f 的动态与评论长按路径和 506c155 的商城、短链与长按提示调整。旧代码把 setPrimaryClip 正常返回当作成功，无法识别内容未更新。现在只在写入期间设置 OriginalCopyGuard，退出保护后读取单项文本，逐字匹配原链接才消费操作及显示模块成功提示。读取异常、文本为空、片段丢失或多出空格都不报成功。无剪贴板内容日志。

Android 15 xagapro 上长按动态 1282307312812294146 小店网页与商品，停留 ComposeActivity，看到成功提示及商品链接系统预览。长按 BV1ZGUNzJE5N 置顶评论折行的领券链接后出现成功提示并留在 UnitedBizDetailsActivity。真实系统静默拒绝未复现，未改设备权限。OriginalCopyGuardTest 5 项、DynamicLinkTargetTest 12 项、真机 goods 组 1 项通过。
