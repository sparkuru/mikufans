# 三项零注册的上游与宿主对照

2026-12-30。以[回归证据](../../12-30-android15-hook-regression/verification.md)中的国际版 3.20.4（8230800）及 base.apk 为准。GitHub 最新提交与本地 BBZQ 参考仓库均为 [e1ad310](https://github.com/HSSkyBoy/BBZQ/commit/e1ad310d62710248e81c8084dfe4290ead947a24)。逐项核对源码、DEX 定义和调用点。静态匹配仍需真机证明执行及效果。新版本上游已停止对旧国际版的适配，不能根据新版本的类名认定本地功能可用。

## 首页推荐

- [上游扫描](https://github.com/HSSkyBoy/BBZQ/blob/e1ad310d62710248e81c8084dfe4290ead947a24/app/src/main/java/io/github/bbzq/feats/symbol/HomeSymbolScanner.kt#L152-L193) 查找 getItems 并限制字段元素类型，Wrapper 不回写。[字段守卫测试](https://github.com/HSSkyBoy/BBZQ/blob/e1ad310d62710248e81c8084dfe4290ead947a24/app/src/test/java/io/github/bbzq/feats/symbol/HomeRecommendFeedFieldGuardTest.kt) 排除了无类型列表与补充组列表。可借用这些判断。
- 本地 HomeRecommendAdHook.kt:35–86、611–615 依赖原名。classes11.dex 的真实类型为 com.bilibili.pegasus.data.base.h，实例 e() 返回 java.util.List，读取字段 a。classes10.dex 中 PegasusGsonParser.l 解析后取此列表交给 DataInfoFactory.c。classes17.dex 的 PegasusHolderData 仍有 getHolderType、getBizType、getHolderStyle。不要把反编译器还原出的 PegasusResponse 名称直接传给 Class.forName。
- 仅在包名、版本和精确签名符合时使用此入口。优先处理返回值，若必须同步缓存，先验证元素类型、字段唯一性及对象身份。保留顺序和普通内容，重复调用不重复改写。HomeComponentHideHook.kt:166–194 也有关联入口，需防止两条路径重复过滤。独立的 VerticalVideoHook 已有实测，验证打开详情页及返回位置。
- 挂载前处理 HomeRecommendAdHook.kt:113 起的逐条调试输出，只保留固定分类和数量。验证各开关互不串用，尤其是只开竖屏详情时不得额外删除推荐。检查刷新、翻页、列表不为空和未知类型原样返回。
- classes11.dex 的 com.bilibili.pegasus.data.base.b 继承 PegasusHolderData，提供 getAdInfo、getCardType、getCardGoto、getUri，没有确认 getGoTo。classes7.dex 的 AdPegasusData.getBizType() 返回 BizType.AD，现有 HomeRecommendAdHook.kt:362–370 已有对应判断。建议第一轮不扩展 HomeComponentHide 的组件规则。

## 详情页

[上游 AdSymbolScanner](https://github.com/HSSkyBoy/BBZQ/blob/e1ad310d62710248e81c8084dfe4290ead947a24/app/src/main/java/io/github/bbzq/feats/symbol/AdSymbolScanner.kt#L449-L474) 从组件反查父类并验证方法。本地 VideoDetailBannerAdHook.kt:93–107、338–350 假设的 relate.game.g 在 3.20.4 是点击监听器。国际版父类包名和方法已改变。[上游直连分支](https://github.com/HSSkyBoy/BBZQ/blob/e1ad310d62710248e81c8084dfe4290ead947a24/app/src/main/java/io/github/bbzq/feats/hook/ad/VideoDetailBannerAdHook.kt#L57-L175) 也不能整段移植，例如 AdMerchandisePanelKt 没有对应的 getAdMerchandisePanelView。

classes19.dex 中 com.bilibili.ship.theseus.united.page.intro.module.relate 下有以下两个独立组件，不能将它们当成播放器下横幅的证明。

- game.RelateGameComponent 继承 com.bilibili.app.gemini.base.ui.h。y(Context,LayoutInflater,ViewGroup) 返回 c92.c1，q(c92.c1,kotlin.coroutines.c) 返回 Object，绑定对象有 getRoot()。
- ad.RelateCMComponent 的 g(Context,ViewGroup) 返回 relate.ad.a，e(relate.ad.a,kotlin.coroutines.c) 返回 Object。

优先验证具体组件的创建和绑定，保留原返回契约。不得将 UI 基类全局替换、将非空 View 置空或误隐藏普通推荐。验证滚动复用、旋转和切换视频后的恢复。

首选更靠前的分发点。classes19.dex 的同包 DetailRelateService 中，私有实例方法 K(relate.t) 只创建 CM，S(relate.t) 只创建游戏卡，均返回 com.bilibili.app.gemini.base.ui.RunningUIComponent。D 根据卡种分派，E 对空结果明确跳过。K/S 自身也允许空。只在声明类、版本、名称、参数、返回值及卡片类型全部匹配时跳过对应卡片。E 先加入标题，须检查全过滤情形。不能匹配所有相同签名的方法，例如 I 同签名但处理其他卡种。

播放器下方横幅走另一条链路。DEX 显示 com.bilibili.ship.theseus.ugc.ad.DetailAdService.Q(underplayerfeature.a$a,kotlin.coroutines.c) 调用 nb.e.a/c/d，对应 com.bilibili.ad.router.AdUIServiceImpl.N/P/H。N(ViewGroup,List,nb.c,nb.d,List,List) 返回 nb.i，普通和轮播横幅在无源列表时原生可返回空。商城的 DetailAdService.Q 也调用同一服务，必须先验证 UGC 调用范围及空结果处理，无法隔离时保持不变。P、H 处理 HD 和嵌套广告，不能推定可返回空。

## 播放器 Chronos

[上游扫描](https://github.com/HSSkyBoy/BBZQ/blob/e1ad310d62710248e81c8084dfe4290ead947a24/app/src/main/java/io/github/bbzq/feats/symbol/ChronosSymbolScanner.kt#L86-L130) 和本地 ChronosPromotionHook.kt:406–545 依赖原方法名。上游另有 [Kotlin Moss 回复路径](https://github.com/HSSkyBoy/BBZQ/blob/e1ad310d62710248e81c8084dfe4290ead947a24/app/src/main/java/io/github/bbzq/feats/hook/ad/ChronosPromotionHook.kt#L74-L97)，不作为国际版已验证入口。

classes27.dex 中 tv.danmaku.biliplayerv2.service.interact.biz.chronos.chronosrpc.remote.RemoteServiceHandler 的公开实例方法均返回 void，按具体声明类、精确名字、参数和返回类型唯一匹配。下表为静态证据，尚未在运行时挂载。

| 现有查找名 | 3.20.4 | 风险与范围 |
| --- | --- | --- |
| adDanmakuExposureRequest | g(List,long,long) | 入口构造 AddCustomDanmaku 请求，首批只移除明确匹配浮层的 AdDanmakuBean，保留未知和混合列表其余元素。 |
| addDanmaku | V1(String,int,Object,Map) | 共用通道，需要可复核的分类样本。 |
| setCommandDanmakus | z(List) | 涉及普通指令，不能直接整批丢弃。 |
| configChronos | I(ViewProgressDetail,long,long) | 内部还调同签名私有 f0，避免重复拦截或修改共享对象。 |
| onVideoDetailStateChanged | U5(VideoDetailStateChange$Request) | 吞掉整个状态可能连带其他播放器功能，首批暂缓。 |

已核对 g 的实现构造 AddCustomDanmaku 请求并送入播放器，AdDanmakuBean 的 isFloatView、isFloatViewActivities、isFloatViewPermanent 均有无参 boolean 签名。不能根据列表非空或类型 101 整批拦截。上游 KViewMoss 和 KDMMoss 候选在该宿主中未找到。暂不修改本地 RPC 回调、URL 跳转和共享进度回复。

## 建议的独立修复任务

1. 先做首页，再做详情相关推荐与已证明可隔离的 UGC 横幅，最后做 Chronos 浮层。保持原开关和默认值，改动限定于国际版 3.20.4（8230800）。分步交付，每项可单独撤回。其他版本、商城、共享 RPC 和新增设置不在首批范围。
2. 每项先做命中和误命中对照。覆盖名称与签名不符、关闭、混合内容、空列表、未知类型、重复处理及异常放行。按实际改动用 hako 执行定向 JVM 测试、assembleDebug 与 lintDebug。共享模块改变时再运行全量 JVM。
3. 在 xagapro 上按开关做对照并恢复原设置。分别记录成功注册、实际回调和效果。缺少真实广告时只记录可验证部分，不能仅凭页面没广告或非零计数判断拦截成功。确认普通推荐、播放、普通弹幕、评论和返回不受影响。不得操作账号、记录推荐正文或输出原始响应。

## 实施期补证：普通横幅的调用方

国际版 classes19.dex 的 com.bilibili.ship.theseus.ugc.ad.DetailAdService 实现 nb.c。对其 Q 方法按 JADX --comments-level debug 检查指令。普通横幅分支把当前实例作为第 3 个参数传入 nb.e.a，返回后在 L22f 检查结果，空结果跳到 L2c9 返回 Unit，未解引用。classes8.dex 的 nb.e.a 将同一 bridge 传给 AdUIServiceImpl.N，服务缺失时也返回空。N 在源列表为空时允许返回空。仅对这个专属 UGC 实例识别普通横幅，不把结论推广到商城、P 或 H。

## 实施期补证：首页的实际界面

首版 55a79c49 在 xagapro PID 1351 中注册 h.e 成功，冷启动、下拉刷新、翻页、竖屏返回后计数仍为零。dumpsys activity top 确认 HomeFragmentV2 内为 com.bilibili.pegasus.promo.index.IndexFeedFragmentV2。对 classes10.dex 定向检查发现另一路 PegasusFeedResponse.items。CB 将列表传给 lC(List)，随后加入展示列表并 notifyDataSetChanged。DB(List) 在分页时按最大条数裁剪，再追加和 notifyItemRangeInserted。classes17.dex 的 com.bilibili.pegasus.api.model.BasicIndexItem 提供 cardType、cardGoto、goTo、adInfo 字段和 isNatualAdCard()。验收须涵盖刷新与翻页，不能仅据 h.e 注册成功判断过滤有效。
