# 拟提交与归档计划

用户于 2026-12-05 授权按此计划提交并归档；不推送远端、不修改历史提交。

1. `feat: integrate historical skip suggestions`
   - 应用实现：`app/src/main/java/im/majo/mikufans/feats/BilibiliSponsorBlock.kt`、`HistoricalSponsorSegments.kt`、`feats/hook/SkipVideoAdHook.kt`、`SkipVideoAdProgressHook.kt`、`SkipVideoAdState.kt`、`SkipVideoAdPolicy.kt` 和 `app/src/main/res/values/strings.xml`。
   - 测试：`app/src/androidTest/java/im/majo/mikufans/feats/HistoricalSponsorRegressionCases.kt`、`feats/hook/ShareLinkPurifierTestRunner.kt`、`app/src/test/java/im/majo/mikufans/feats/hook/SkipVideoAdPolicyTest.kt`。
   - 任务与规范：本任务（现归档于 `.trellis/tasks/archive/2026-12/12-05-integrate-skip-history-data/`）、`.trellis/spec/trellis-plus/video-skip-assistant.md`，以及此前任务的 `verification.md` 中本次添加的数据源纠正。
   - `.trellis/mainline.md` 只暂存本任务的当前任务指针、任务记录和此前空降助手记录的数据源纠正。文件中预存的粉丝列表任务修改继续保留在工作区。
2. `chore(task): archive historical skip integration`
   - 工作提交完成后，以 `task.py archive --no-commit --skip-branch-validation` 归档这个非 PR 任务，核对目录移动与本任务 mainline 更新，再单独提交。归档提交恰好包含一条 `Co-authored-by: OpenAI Codex <codex@openai.com>` 尾注。
3. `chore: record historical skip session`
   - 使用 `add_session.py --no-commit` 记录工作提交和实际检查结果，检查后只提交本次开发者日志及索引改动。

不属于本任务：已有未跟踪的 `.trellis/tasks/12-05-fix-follower-list-info/`，及 `.trellis/mainline.md` 中对应的粉丝列表任务修改。上述内容不纳入提交，也不归档。
