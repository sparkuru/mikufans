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

## features

- 用于区分官方 bbzq, 应用包名由 `io.github.bbzq` 更改为 `im.majo.mikufans`
- 继承 BBZQ v1.0.3 的功能代码；各功能在当前宿主上的适配状态可能不同
- fix
  - [ ] 短链分享清理
  - [x] 去更新检测, 适配下发强制更新行为
- new
  - 功能
    - [ ] 支持导出、导入 mikufans 应用配置
    - [x] 账号内合法付费表情包适配支持
    - [ ] 提取动态消息中的完整链接: up 动态推广里的第三方链接比如 tb、jd 等站内的商品页, 一般会在跳转时强制登录账号, 这边的做法是点击链接后直接复制到剪贴板
    - [x] 粉丝列表信息修复
    - (延迟) 空降助手功能实现, `https://www.bsbsb.top/`
      - [ ] 实现基本的播放器操作行为
      - [ ] 接入 api, 实现跳过
    - [x] 视频直接下载, 缓存导出
    - [ ] 直播界面
        - [ ] 屏蔽新版直播界面上下滑
        - [ ] 屏蔽弹出互动
        - [ ] 屏蔽小黄车
  - 隐私
    - [ ] 去遥测
- api (server mode)
    - [ ] 允许通过 api 操作装了 mikufans 的国际版, 实现一些原生功能
        - [ ] 视频信息获取
            - [ ] 简介，点赞、播放、收藏等
            - [ ] 评论区
            - [ ] 转发信息
        - [ ] 视频下载, 导出

## refers

1. upstream, https://github.com/HSSkyBoy/BBZQ.git
2. 第三方 bilibili intl v3.20.4 fix, https://github.com/xiaojiuwo233/BiliFix.git
3. modern libxposed, https://github.com/JingMatrix/Vector.git

## license

- 项目使用木兰公共许可证，第 2 版（Mulan PubL v2）; 完整授权见 [license](https://license.coscl.org.cn/MulanPubL-2.0)
- Logo 以初音未来（Hatsune Miku）为主题，由 AI 生成并经矢量化；初音未来是 [Crypton Future Media, INC.](https://piapro.net/intl/en_character.html) 的角色；角色及素材的使用条件需依据 [官方创作者说明](https://piapro.net/intl/en_for_creators.html) 和实际用途另行核实
