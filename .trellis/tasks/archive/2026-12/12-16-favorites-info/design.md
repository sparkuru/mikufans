# 兼容收藏夹资源结构

Android 15，国际版 3.20.4。我的收藏中默认列表以及自建、订阅列表正常。自建收藏夹进入 MultiTypeListDetailActivity 后头部正常，资源区重试仍失败。PlaylistViewModel 的首批 ID 回调 f.j 收到 BiliApiParseException，原因为 ClassCastException。头部信息走另一条请求。

兼容范围限定为主进程中目标版本的收藏夹资源 ID 响应。保留宿主发起请求、账号权限、原有排序与分组、批量查详情和 UI。不得把网络错误和权限错误视为空收藏夹。诊断不输出资源标识、收藏内容和请求参数。

确认原始响应 code 为 0 且 data 是数组。根因在 BottomBarHook.dispatch，解包后将任意列表作为底栏过滤，返回该列表覆盖宿主 GeneralResponse。修复保留解析结果的对象身份，仅在国际版 MainResourceManager 的 TabResponse.tabData.bottom 上原位处理。资源管理器直接返回列表的路径单独处理。无需改写收藏夹请求或重新解析账号数据。
