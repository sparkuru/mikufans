见[本机接口验证](../12-16-server-mode/verification.md)及[接口使用说明](../12-16-server-mode/api.md)。

## 统计边界及跨方法对照

最新 APK 的 video-api 组在 xagapro 上通过 10/10。受控响应验证 video、comments、loaded_comments 和 reposts 均按相同 BV 号请求并核对响应身份。空数据、受限、未找到、网络失败、返回其他 BV 号均得到不同结果，错误响应不带成功数据。

国际版 3.20.4 的 BV1MW411H79p 真机详情页显示播放 2.3 万、点赞 96、收藏 789、评论 15、分享 87。video 对应返回 22947、96、789、15、87，reposts 返回 87。comments 标记 partial=true，公开返回 3 条，loaded_comments 返回 8 条一级评论且 host_end=true。账号专属或无法通过公开接口核验的内容仍无法查询，不能保证匿名评论等于登录后全部内容。

## 前台页面查询

新增 loaded_video、loaded_reposts，loaded_comments 改由同一前台详情页核对 BV 和 aid，三个方法均不再依赖公开查询。通过菜单服务读取普通视频的 ViewReply，校验焦点、活动页、BV、当前播放器与稿件编号。简介取 UgcIntroduction.getDescList 的文字，统计取 Arc.getStat。普通 video、reposts、comments 保留公开接口，错误分类由 video-api 组验证。

xagapro 上关闭视频导出、单开本机 API。BV1MW411H79p 前台返回简介长度 24、播放 22947、点赞 96、收藏 789、评论 15、分享 87，loaded_reposts 同为 87，loaded_comments 8 条一级评论，导出返回 disabled。三个方法在错误 BV 和退到后台时均返回 no_data。恢复视频导出后最终包上数据保持一致，导出能唤起确认菜单，弹窗遮挡时三项查询均返回 no_data。未确认导出，未读取登录凭据。受限视频实际样本未测，宿主只提供页面最近加载的数据。
