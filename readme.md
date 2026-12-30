<p align="center">
  <img src="./mikufans-logo.svg" alt="mikufans logo" width="320">
</p>

# mikufans

基于 BBZQ (https://github.com/HSSkyBoy/BBZQ) v1.0.3（15ed308）；非官方维护分支

由于 [上游后续停止适配旧国际版](https://github.com/HSSkyBoy/BBZQ/commit/d3738c1), 本项目尝试继续维护对 `com.bilibili.app.in` 3.20.4 的支持, 并按需适配功能

原 v1.0.3 分支完整 readme 请阅读：[bbzq-v1.0.3-readme](./bbzq-v1.0.3-readme.md)

## requirements

- Android 8.1(API 27)+
- libxposed API 102+, like vector

## releases

- 发行编号与上游 BBZQ 版本无关。`releaseName` 为三段 `MAJOR.MINOR.PATCH`, 四位编号为主 1 位、次 2 位、修订 1 位: `versionCode = MAJOR * 1000 + MINOR * 10 + PATCH`。
- tag、versionName 与 APK 名统一为 `mikufans-v<releaseName>-<四位编号>`, 例如 `mikufans-v1.0.0-1000`。

## features

- 用于区分官方 bbzq, 应用包名由 `io.github.bbzq` 更改为 `im.majo.mikufans`
- 继承 BBZQ v1.0.3 的功能代码；各功能在当前宿主上的适配状态可能不同
- fix
    - [x] 短链分享清理 (受控响应覆盖 b23.tv、bili2233.cn 与分 P/时间定位; 真实分享菜单未逐一生成)
    - [x] 去更新检测, 适配下发强制更新行为
    - [x] 修复收藏夹信息丢失 (6 条与 161 条收藏夹真机正常; 线上空收藏夹未测)
    - [x] 粉丝列表信息修复
    - [ ] 修复复制失败问题 (商品与短链长按已核对; 未复现静默失败, 旧评论组件与系统静默拒绝未测)
    - [x] 修复分区 (回退目录十项均可进入; 青少年模式与服务端成功路径未测)
- new
  - 功能
    - [x] Hook 健康与诊断：从国际版「我的 → 设置 → 高级设置」或桌面进入 mikufans 设置，在「关于」中打开。
        - 主进程、网页进程和下载进程各保留最近 5 次运行。点开 Hook 可看注册结果和本次运行最近 5 条异常的时间、阶段、类别。回调次数只说明代码执行过，不能证明功能已生效。
        - 宿主启动后尝试保存，此后每 30 秒检查变化。手动刷新只请求存活进程。未响应时请看上次采集时间，异常退出前尚未保存的事件可能丢失。
        - 可复制各进程所选运行的摘要，或通过系统文件选择器导出全部历史为 JSON。报告不含原始异常文本或堆栈。清空诊断记录不影响模块设置、配置备份和已导出的文件。
    - [x] 支持导出、导入 mikufans 应用配置
        - 同步恢复: 后台启动被限制 (如 Thanox) 时, 设置页会提示本地已保存但未同步; 放行后台启动后, 完全退出并重新启动 mikufans (不是重新进入设置页), 再重启国际版
    - [ ] 支持站内互动批量转发 (多选用户视频转发) (选择、取消与受控回执已验证; 未发送真实消息)
    - [x] 视频分享多选站内好友: 多选、增删人数、确认名单、返回修改保留、取消重开清空与原面板无选中已验证 (Android 15 xagapro, 国际版 3.20.4)
      - [x] 真实多选转发成功 (旧版本用户实测)
      - [x] 新入口: 联系人横排“更多”右侧的独立双勾“多选”按钮, 圆与标签对齐完整; 横滑、返回正常, 更多打开通讯录, 点多选图标或文字均打开多选框, 取消正常 (Android 15 xagapro, 国际版 3.20.4)
      - [ ] 全成功后的原生成功回传与退出提示未实测 (JVM 退出策略已覆盖; 待下次正常分享确认)
      - [ ] 多选框内“更多”添加联系人、失败重试未真机验证
    - [x] 账号内合法付费表情包适配支持
    - [x] 提取动态消息中的完整链接: up 动态推广里的第三方链接比如 tb、jd 等站内的商品页, 一般会在跳转时强制登录账号, 这边的做法是点按外链正常打开, 长按复制链接
    - [x] 正文复制统一开关: 评论区、动态、视频简介共用一个开关和可选取文本的复制框 (其余正文入口待逐项实测)
    - (不做) 空降助手功能实现, `https://www.bsbsb.top/`
      - [ ] 实现基本的播放器操作行为
      - [ ] 接入 api, 实现跳过
    - [x] 视频直接下载, 缓存导出
        - 在简介或评论页轻触视频画面，点击投屏与更多之间的下载图标。播放控件隐藏或视频收起时，下载图标随之隐藏。
        - 点「下载当前分 P」后，模块会复用国际版登录态查询可用画质。选择自动或指定画质，再选保存位置。确认保存后才下载 H.264 视频和 AAC 音频。无需导出账号凭据。
        - 自动模式优先选择最高可用画质。登录态不可用时，依次尝试播放器地址、公开接口和同分 P 已完成缓存。手选模式只尝试相同画质，失效时会提示重新选择。系统文件选择器可能已创建空文件。
        - 同一个分 P 的音视频并行下载，完成后合并并保存。进度窗口和后台通知显示当前阶段。一次处理一个导出任务。
    - [ ] 直播界面
        - [x] 屏蔽新版直播界面上下滑
        - [ ] 屏蔽直播互动弹窗 (同一开关控制自动关注、互动、弹幕投票、自动预约和满意度调查。自动关注卡和预约已实测，调查有拦截记录，互动与投票缺样例)
        - [x] 屏蔽小黄车
  - 隐私
    - [ ] 去遥测 (入口拦截与类别诊断已观察; 未核查全部网络流量)
- api (server mode)
    - [x] 允许通过 api 操作装了 mikufans 的国际版, 实现一些原生功能 (仅设备 shell UID; 默认关闭, 未开 TCP 端口)
        - [x] 视频信息获取
            - [x] 简介，点赞、播放、收藏等
            - [x] 评论区 (公开评论可能不完整; 已加载评论按页读取)
            - [x] 转发信息 (仅分享数, 无转发人名单)
        - [x] 视频下载, 导出
        - 接口说明: [server mode API 文档](./.trellis/tasks/archive/2026-12/12-16-server-mode/api.md)

## refers

1. upstream, https://github.com/HSSkyBoy/BBZQ.git
2. 第三方 bilibili intl v3.20.4 fix, https://github.com/xiaojiuwo233/BiliFix.git
3. modern libxposed, https://github.com/JingMatrix/Vector.git

## license

- 项目使用木兰公共许可证，第 2 版（Mulan PubL v2）; 完整授权见 [license](https://license.coscl.org.cn/MulanPubL-2.0)
- Logo 以初音未来（Hatsune Miku）为主题，由 AI 生成并经矢量化；初音未来是 [Crypton Future Media, INC.](https://piapro.net/intl/en_character.html) 的角色；角色及素材的使用条件需依据 [官方创作者说明](https://piapro.net/intl/en_for_creators.html) 和实际用途另行核实
