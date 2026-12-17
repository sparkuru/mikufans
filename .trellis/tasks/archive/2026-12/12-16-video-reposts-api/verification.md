见[本机接口验证](../12-16-server-mode/verification.md)及[接口使用说明](../12-16-server-mode/api.md)。

xagapro 上 BV1MW411H79p 的宿主分享按钮、video.share 和 reposts.share 均为 87。零分享由受控 JSON 验证。

真机 video-api 受控响应进一步核对 0、4294967296、缺失、null、负数、格式异常和无权访问。缺失、null 和负数在 video 显示 null，在 reposts 返回 no_data。无权限返回 restricted，格式异常返回 invalid_response。真实可见样本分享数 87，未读取分享对象。
