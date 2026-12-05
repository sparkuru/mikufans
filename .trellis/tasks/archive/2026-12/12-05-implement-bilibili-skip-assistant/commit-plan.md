# 拟提交与归档计划

用户于 2026-12-05 授权按此计划提交并归档。均不推送远端、不修改历史提交。

1. `feat: implement Bilibili skip assistant for 3.20.4`
   - 应用实现：`SettingsContentFactory.kt`、`feats/BilibiliSponsorBlock.kt`、`feats/hook/SkipVideoAdHook.kt`、`SkipVideoAdProgressHook.kt`、`SkipVideoAdState.kt`、新增 `SkipVideoAdInternational3204.kt` 和 `res/values/strings.xml`。
   - 测试：`SponsorBlockRegressionCases.kt`、`ShareLinkPurifierTestRunner.kt`、`SkipVideoAdInternational3204Test.kt` 和 `app/src/test/java/com/`、`app/src/test/java/tv/` 中新建的三个宿主签名测试文件。
   - 规范与任务：`.trellis/spec/trellis-plus/index.md`、新增 `video-skip-assistant.md`，以及本任务 `.trellis/tasks/12-05-implement-bilibili-skip-assistant/`。
   - `.trellis/mainline.md` 仅暂存本任务对应的当前任务和空降助手记录；该文件中原有的粉丝列表任务改动继续保留在工作区，不能随本任务提交。
2. `chore(task): archive skip assistant`
   - 在工作提交成功后，通过 `task.py archive --no-commit` 归档本任务，更新 mainline 中的本任务记录并检查归档差异；归档提交包含且仅包含一条 `Co-authored-by: OpenAI Codex <codex@openai.com>` 尾注。
3. `chore: record skip assistant session`
   - 使用 `add_session.py --no-commit` 记录工作提交和测试结果，检查后仅提交本次日志及索引改动。

不属于本任务：原有未跟踪的 `.trellis/tasks/12-05-fix-follower-list-info/`，以及 `.trellis/mainline.md` 中对应粉丝列表任务的预存修改。上述内容不纳入任何提交，也不归档。
