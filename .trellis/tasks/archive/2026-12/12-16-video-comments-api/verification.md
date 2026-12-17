见[本机接口验证](../12-16-server-mode/verification.md)及[接口使用说明](../12-16-server-mode/api.md)。

xagapro 上 BV1MW411H79p 详情显示评论 15。公开查询第 1 页返回 count=15、size=20、replies 长度 3、partial=true、has_more=false。确认末页与内容不完整可同时成立。

## 宿主已加载一级评论

新增 loaded_comments。xagapro 上 BV1MW411H79p 的公开接口返回 3 条，国际版实际加载 8 条一级评论并报告 host_end=true。错误 BV、超出已加载范围、退到后台后均返回 no_data。该对照使用初版，随后发现大列表会覆盖前一批，改为按视频、排序模式和回复 ID 合并。

修复版 BV1GJ411x7h7 初次加载 20 条，滚动后 loaded=100。依次读取第 1–5 页，每页 20 条，按 rpid 核对跨页无重复，第一页起始 ID 保持不变。第 6 页及退到后台后查询返回 no_data。未采集账号凭据，未保留评论正文文件。未实测 500 条上限及两分钟超时，关闭评论和空列表的错误区分沿用 comments 受控测试。loaded_comments 仅反映当前页面加载的一级评论，不含楼中楼。
