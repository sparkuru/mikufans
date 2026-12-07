# 提交计划：修复 Play 恢复更新跳转

前置决定：手机上已验证开启拦截时命中并阻止自动跳转；关闭对照在没有 Play Store 的开发板完成。手机设置服务暂未能完成关闭同步；缺分片、手动更新和不可读取设置未在本轮做设备级对照。2026-12-07 用户接受这些验证限制，并同意按本计划提交和归档。

1. `fix: block Play recovery update on startup`
   - `app/src/main/java/im/majo/mikufans/feats/hook/BlockUpdateHook.kt`
   - `app/src/test/java/im/majo/mikufans/feats/hook/UpdateBlockingPreferenceTest.kt`
   - `.trellis/spec/trellis-plus/android-conventions.md`
   - 本任务的计划、上下文、研究和验证记录，现位于 `.trellis/tasks/archive/2026-12/12-07-fix-play-recovery-update/`。
2. `chore(task): archive Play recovery update fix`
   - 仅归档本任务并记录实际验证与限制，按项目规则添加一个 Codex attribution trailer。
   - 在 `.trellis/mainline.md` 添加本任务记录；只暂存此次新增的任务记录，保留其中已有的粉丝列表未提交修改。
   - 本任务未建立或使用 PR，任务分支和基础分支都为 `magical-mirai`；按脚本说明对这一非 PR 任务使用 `--skip-branch-validation` 和 `--no-commit`，审阅结果后再创建归档提交。
3. `chore: record Play recovery update session`
   - 按项目要求记录本次会话，只暂存本次新增的 journal/index 内容。

保留且不纳入上述提交：`readme.md`、`.trellis/tasks/12-05-fix-follower-list-info/` 和 `.trellis/mainline.md` 中原有的粉丝列表更改。不推送远端，不改写已有提交。
