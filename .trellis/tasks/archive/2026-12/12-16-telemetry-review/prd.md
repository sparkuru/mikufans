# 复核去遥测覆盖范围

## 需求

依据 [readme.md](../../../../../readme.md#features)，面向 com.bilibili.app.in 3.20.4。对照4687ab4核验Firebase、APM和Bugly开关差异，列出仍可观察的上报，区分业务请求并检查播放和账号功能

## 验收标准

- [x] 对照4687ab4核验Firebase、APM和Bugly开关差异，列出仍可观察的上报，区分业务请求并检查播放和账号功能。
- [x] 记录复现条件和已有实现的覆盖范围。未复现时注明证据与局限，仅修复已确认的缺口。

[验收证据与未测范围](verification.md)

以 Android 11 真实开关对照、Android 15 开启时实测和本地关闭分支验证为依据。未验证服务端收包。 [验证记录](verification.md)
