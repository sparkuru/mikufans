# 目标宿主动态链接点击路径

## 受控观察

2026-12-02 在授权 Android 11 开发板的 `com.bilibili.app.in` 3.20.4（versionCode 8230800）主进程中，用同签名、临时 debug 模块观察公开动态点击。探针只输出节点类名、字段和方法签名、类型代码、链接类别及字段相等性；未输出实际链接、账号或剪贴板内容。

- 动态详情正文为 `com.bilibili.bplus.followinglist.widget.span.DescTextView`。点击下述样例时，正文中的可点击 span 为 `com.bilibili.bplus.followinglist.widget.span.e`，该类声明 `onClick(android.view.View): void`。
- 该 span 的字段 `b` 在观察中为 `com.bilibili.bplus.followinglist.model.Description`；此类的 `getType(): int` 返回节点类型，字段 `c: String` 在以下点击中包含对应的路由或网页地址。
- 商品链接的 span 还包含 `TouchableSpan$SpanClickListener`，监听器运行时类为 `com.bilibili.bplus.followinglist.module.item.desc.a`，其 `onSpanClick(Object)` 接收到的对象类型为 `kotlin.Pair`；没有分析 Pair 的内容或声称该回调的完整实现语义。

| 公开样例或节点 | 观察到的 `getType()` | `Description.c` 的脱敏分类 |
| --- | --- | --- |
| [淘宝商品动态](https://t.bilibili.com/721282703208480790) | 6 | 带查询参数的淘宝 HTTPS 链接 |
| [京东商品动态](https://t.bilibili.com/971048060770582560) | 6 | 带查询参数的京东 HTTPS 链接 |
| [普通第三方网页动态](https://t.bilibili.com/1055482599495958551) | 13 | 微信文章 HTTPS 链接 |
| [Bilibili 站内网页动态](https://t.bilibili.com/716751027361022055) | 13 | Bilibili 域名下的 HTTPS 链接 |
| 上述站内动态的话题 | 5 | `bilibili://` 路由 |
| 淘宝动态中提及的用户 | 2 | `bilibili://` 路由 |

淘宝样例中，`Description.c` 与嵌套 `Description.i` 对象的字段 `t.b` 在运行时逐字相等；比较结果仅记录为 `true`。京东两个字段均被分类为带查询参数的京东 HTTPS 链接，但未完成两者的逐字相等比较。第三方和站内网页均为类型 13，因此类型代码不能单独判定站内外。

以上是目标版本动态详情中的运行时观察，不等于目标 APK 反编译结果。动态列表、转发、其他类型、协议相对地址、自定义第三方协议、空字段及来源字段变化均需在实现测试中覆盖或明确记录限制。

## 目标 APK 的字段使用

随后从目标 base APK 只读提取 `classes14.dex`，用本机 JADX 1.5.3 对指定类做单类反编译，并用 Android SDK `dexdump` 核对原始字段名和类型。`Description.b` 是类型整数、`Description.c` 是一般 URI 字符串、`Description.i` 是可选 `model.t` 商品对象；`t.b` 是商品的 `jumpUrl` 字符串。反编译显示动态正文的描述点击处理在类型为 6 且商品对象非空时，将商品对象交给 `followingcard.helper.j0.J`，后者读取商品 `getJumpLink()` 并保存为 `jumpUrl`；该 helper 的网页路径和回退路径使用这个 URL，某些路径也会尝试独立的商品 scheme。其余节点则把 `Description` 的 URI 交给通用转发服务。

因此商品节点的完整推广链接应从 `t.b` 提取，而不能假定它始终等于 `Description.c`；当商品对象存在但链接无法读取或识别时应保留宿主原点击。淘宝样例的两个字段已通过运行时逐字比较相等；京东只比较过类别，不能推断两个字段相等。静态代码说明宿主如何选择候选数据，不证明所有实际动态都包含有效字段或已覆盖动态列表。

只读执行 `.devhome/android-sdk/build-tools/37.0.0/aapt dump xmltree archive/apks/bilibili-international-3.20.4/base.apk AndroidManifest.xml`，目标宿主的 VIEW/BROWSABLE 过滤器还声明了精确短链主机 `bili22.cn`、`bili23.cn`、`bili33.cn` 和 `abiliav:` 路由；`bilibili.cn`、`www.bilibili.cn`、`m.acg.tv`、`bilibili.kankanews.com`、`bilibili.smgbb.cn` 则声明了 `/video/` 路径。这是目标 APK 的路由声明，不证明每个域名当前的网络归属或跳转可用性。

同一 manifest 声明 `bilibili.oauth://main` 的 VIEW/DEFAULT 过滤器，但没有 BROWSABLE 类别；分类器将此精确 scheme 保留给宿主。manifest 还声明了 `bilibili://browser` 和 `bilibili://external` 路由，但尚未在动态 span 观察到这些路由，也未证实其内嵌目标的语义或编码。当前实现将它们作为 `bilibili:` 路由保留原行为，不能声称其中的第三方目标会被复制。

## 临时状态恢复

诊断前备份了设备已安装模块 APK；备份与诊断前本地 debug APK 的 SHA-256 均为 `8c7c28cc5df76d0006d7bc4fdca4195bb170374454b4c6f61b71d2fccabefa98`，签名证书 SHA-256 均为 `b619ce6b85a75e6626d550645c76722682b2748eb0d91b76e9463fc952645a6f`。诊断结束后通过同签名原位安装恢复该备份、停止宿主进程，设备 APK SHA-256 与备份相同，并将前台恢复到 Mikufans 设置。临时 Hook 源文件和运行时注册均已移除；未修改模块设置。
