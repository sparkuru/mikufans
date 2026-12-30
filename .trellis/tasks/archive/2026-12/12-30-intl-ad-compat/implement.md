# 验收顺序

1. 首页 h.e 返回列表与 b 卡片接口，验证未知项、空列表、幂等、切换关闭和日志脱敏。
2. 详情 DetailRelateService.K/S 和可隔离的普通横幅，验证空值、商城隔离、正常卡片与返回。
3. Chronos RemoteServiceHandler.g，验证混合、未知、空列表和非浮层。其他通道保持原状。
4. hako 离线定向 JVM、assembleDebug、lintDebug 及 git diff --check。仅共享模块变更时全量 JVM。xagapro 分项对照，遇到异常优先回退对应分支，保留原配置、证据和未测范围。
