# 验证记录
- Android 15 xagapro，国际版 3.20.4 / 8230800，原模块 206。Vector 已加载模块。开关在本地为 true，宿主读取为 false，日志显示设置 Provider 不可用。经用户确认，长按独立生效，未改动共享设置服务或原短按逻辑。
- 3.20.4 APK 的 classes.dex、classes14.dex、classes8.dex、classes9.dex 和实际控件比对。动态在松手时调用点击，comment3 使用 RichTextView.performLongClick。comment2 仅静态核对。
- 临时校验包只在复制后比对目标字段和剪贴板，不输出内容。淘宝动态 721282703208480790、京东动态 971048060770582560 第三行、TrWAtGy 的小店评论均相等。滑动可滚动，普通评论长按显示原菜单，短按淘宝仍显示确认框。
- ./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest --tests '*DynamicLink*' 成功，10 项 JVM 测试通过。am instrument -w -e group goods im.majo.mikufans.test/im.majo.mikufans.feats.hook.ShareLinkPurifierTestRunner 通过 1/1。已卸载本次安装的测试包。
- 原位安装无探针 213 版，设备和本地产物 SHA-256 均为 4f24db8851877118356d69dc6d886a4f2b9bfd5fa6e66a2ca89cd9b545164130。TrWAtGy 正文淘宝商品和评论小店长按均出现对应系统地址预览，未跳转。逐字核对来自临时包。
- human-required：未拿到原「【淘】」样例，尚未实测 comment2、第三方商品评论、其他系统或复制失败。保留任务供核对，不提交或归档。

## 用户扩展至普通外链后
- 同一设备上，用户指定 BV1ZGUNzJE5N 置顶评论，蓝色优惠券链接为 gaoneng.bilibili.com 推广页。新包长按第二行「领券购买」出现该地址的剪贴板预览，仍停留在评论页。动态 1055482599495958551 的「网页链接」预览为 mp.weixin.qq.com。未联网展开中转地址。
- 重建同版本，复跑上面的定向检查，JVM 11/11，Android 1/1。设备 APK 与本地 SHA-256 一致，均为 dba15402bdf969db2a95ffd606287660369f3870431b74c9bd06c9785b1c1538。测试包已卸载。
- 普通非商品评论外链仍缺实机样例，comment2 仅静态核对。保留任务，未提交。

## 归档审查
human-optional。用户在了解验证范围后明确要求提交归档。指定视频置顶推广链接、普通动态外链及商品动态均已验证。未覆盖的普通评论外链和旧版评论控件作为后续实测项。竖屏路由和设置同步另行规划。
工作提交 ae5365f
