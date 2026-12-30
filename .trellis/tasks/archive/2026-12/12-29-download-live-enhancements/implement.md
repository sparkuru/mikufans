# 集成顺序

- [ ] 获得最终计划批准后按画质、并行、直播顺序推进子任务，分别核对差异与证据。读取 research/references.md 和各自设计，避免依赖截断的规范。
- [ ] 子任务在仓库根目录按影响范围使用下列命令。下载相关运行定向 JVM 测试，构建和 Lint 使用对应改动后的结果，同一构建不重复验证。

```sh
./hako gradle --offline --no-daemon :app:testDebugUnitTest --tests 'im.majo.mikufans.feats.export.*'
./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon :app:assembleDebug :app:lintDebug
git diff --check
```

- [ ] 确认 Android 15 xagapro、国际版 3.20.4、签名和原设置，记录 APK 摘要。按父任务验收检查最终组合，保留未覆盖清单，恢复临时状态。
- [ ] 核对 README、会话查询时序规范及第三方声明。涉及登录态，提交或归档前需人工审阅，未经授权不发布。
