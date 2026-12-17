# Android 15 分享复核

国际版 3.20.4，分享净化和普通链接分享开启。BV1GJ411x7h7 的分享菜单选择复制链接，粘贴到本机系统设置搜索框，核对为 https://www.bilibili.com/video/av80433022?p=1&unique_k=2333 。AV 号与分 P 正确，unique_k 为项目固定常量，未带原用户分享标识。已清空输入框，未发送。

Android 15 ShareLinkPurifierTestRunner 66/66，包含 b23.tv、bili2233.cn、分 P 和时间定位、重定向异常及原始商品链接保护。两种域名和带时间参数的组合来自受控响应，未在真实分享菜单逐一生成。本次未复现额外缺陷。

## 国际版时间定位补验

对照 7a7a4dd，原实现保留 t，能从 start_progress 推算秒数，但没有在仅有秒数时补毫秒参数。xagapro 上冷启动 BV1MW411H79p?p=3&t=37&unique_k=2333，播放器命中 P3，截图时为 00:04。相同 BV 与 P3 增加 start_progress=37000 后约为 00:38。另测 P4 t=83 与 start_progress=83000 定位至 01:23。

净化普通 AV/BV 视频 URL 时，仅在所选时间来源没有 start_progress 且 t 是可转换的非负整数秒时补上毫秒，限制在有符号 32 位毫秒范围内。已有精确毫秒、非视频路径和无效值不做补全。短链显式时间仍优先于重定向。

真机 Android 回归 74/74 通过，包括 b23.tv 和 bili2233.cn 受控重定向、旧时间剔除及 AV 转换。将测试断言中的 https://www.bilibili.com/video/av18994029?p=3&t=37&start_progress=37000&unique_k=2333 交给国际版冷启动，选中 P3，截图时 00:39 / 24:01。没有对外发送分享。
