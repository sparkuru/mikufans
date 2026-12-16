# 路由与设置
Android 15 实机进入 StoryVideoActivity，本地 home_recommend_vertical_av_detail_enabled 为 true，远端未见此键。旧 HomeRecommendAdHook 仅重写推荐卡片，开关读取失败默认 false。两者对当前入口的实际影响尚待分别验证。
先核对 ModuleRemotePreferences 写入和 ModuleSettingsBridge 读取，区分服务绑定、可见性、缓存及路由未覆盖。优先修复已有路径，保持 Provider 调用方限制，不直接写框架数据库。基于 3.20.4 实际入口查找普通视频路由，保留视频标识与有效参数，避免重复跳转。关闭开关保留原行为。

## 已验证的实现边界
用户为 mikufans 开放 Thanox 后台启动后，Vector 绑定并同步成功，保留现有设置通道。旧版首页过滤器在 3.20.4 找不到 PegasusResponse，故增加独立的主进程 VerticalVideoHook。classes13.dex 中 BLRouter c.h 的 OPEN 请求通过 G0 读取目标，在原请求 I0 副本上用 c0 设置 video authority，再用 l 构建。仅接受单段正整数 aid，不改写 INTENT、ROUTE 和无有效编号的入口。原控件布局不变，摘要明确手动全屏可用。
