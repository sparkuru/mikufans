# 动态第三方链接调研

## 目标与现状

- 目标宿主为 `com.bilibili.app.in` 3.20.4（versionCode 8230800）。2026-12-02 在 Android 11 开发板上观察以下公开动态；操作结束后恢复到原先的 Mikufans 设置界面，没有修改设置或账号数据。
- [淘宝商品动态](https://t.bilibili.com/721282703208480790)：动态详情中商品富文本可见。点击出现“即将跳转前往淘宝”确认，确认后宿主 WebView 显示淘宝登录页。公共网页的链接指向 `s.click.taobao.com`，包含查询参数；本次未确认宿主实际持有的 URL 或该跳转最终商品页。
- [京东商品动态](https://t.bilibili.com/971048060770582560)：动态详情中商品富文本可见。点击出现“即将跳转前往京东”确认；本次取消提示，没有验证后续页面。公共网页的链接指向 `union-click.jd.com`，包含查询参数；本次未确认宿主实际持有的 URL 或该跳转最终商品页。
- [普通第三方网页动态](https://t.bilibili.com/1055482599495958551)：2026-12-02 公共网页中“网页链接”指向 `mp.weixin.qq.com` 文章，可作为非商品外链样例；实际宿主路径以设备观察为准。
- [Bilibili 站内网页动态](https://t.bilibili.com/716751027361022055)：2026-12-02 公共网页中“网页链接”指向 `manga.bilibili.com`，可作为站内链接的对照候选；实际宿主路径以设备观察为准。
- 上述网页链接属于推广跳转地址。可复制的完整动态链接与最终商品页面地址可能不同，且地址参数可能有用途；不应根据域名猜测可删参数或声称最终跳转已验证。

## 外部参考

- [富文本节点资料](https://github.com/Kaangnakamuyi/MisakaMikoto/blob/master/docs/opus/rich_text_nodes.md)描述网页动态的 `RICH_TEXT_NODE_TYPE_GOODS`、`jump_url` 和 `goods.jump_url`，并提供淘宝推广链接示例；这只能作为数据形状线索，不证明国际版 3.20.4 使用相同字段或点击实现。访问日期：2026-12-02。
- [BiliFix](https://github.com/xiaojiuwo233/BiliFix) 自述适配国际版 3.20.4；其公开 README 未列出本任务的动态外链复制功能。访问日期：2026-12-02。

## 现有项目边界

- `ShareHook` 和 `FreeCopyHook` 都会拦截 `ClipboardManager.setPrimaryClip`。普通第三方链接不属于自由复制的既有 Bilibili 分享放行范围；新功能直接写剪贴板可能被拦截或弹出自由复制对话框。实际 Hook 执行顺序尚未核实。
- `ShareLinkPurifier` 只展开 `b23.tv` 和 `bili2233.cn`，并不是通用第三方跳转解析器；对于 Bilibili 域名，它会清理大部分查询参数，因此不能在目标提取前假定净化是无损的。
- 目标宿主动态详情的视图树中，正文视图显示为 `com.bilibili.bplus.followinglist.widget.span.DescTextView`；视图所属 PID 与 `com.bilibili.app.in` 主进程一致。这没有证明商品点击方法或实际 URL 的传递路径。
- REA 将当前 base APK 识别为超过其目录配额或使用 ZIP64 的未分类 ZIP；其 APK/DEX/JADX 分析能力仍为 conditional，本次仅完成容器元数据识别，未声称反编译或语义分析成功。经沙箱外只读重试，Docker 可访问，但 `rea/java-kotlin:0.1.0` 镜像缺失；镜像存在也不能单独证明支持 DEX。APK SHA-256：`2e4726395b401fb3df72715aed1f13cb60b8674582b320b6ac6e7c5d2fc28aba`。

## 待决事项

- 用户于 2026-12-02 确认复制动态中已有的完整推广跳转地址，不要求将其解析为最终商品页。
- 实施前定位并验证宿主点击链路及商品链接的原始来源；无法可靠识别或复制时维持宿主原行为。
