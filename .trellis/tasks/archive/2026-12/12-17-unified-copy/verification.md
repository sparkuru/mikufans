# 验证记录

- 日期：2026-12-17
- 设备 / 宿主：Android 15 xagapro，国际版 3.20.4 / 8230800
- 安装形态：临时调试包（含临时验证日志）；验收后已移除日志等诊断代码
- Hook 入口：6 methods（comment3 两个 holder、video.intro、dynamic.desc、dynamic.opus.desc、dynamic.opus.text）

## 真机结果（首轮，临时调试包）

| 入口 | 全文 / 选区字符数 | 全文 exact | 选区 exact |
| --- | --- | --- | --- |
| video.intro | 24 / 7 | true | true |
| comment3 | 235 / 1 | true | true |
| dynamic.desc | 349 / 1 | true | true |

- 取消：三处均 unchanged=true（取消前后剪贴板一致）。
- 选区复制未再次弹窗，未递归。
- 剪贴板逐字核对仅在临时验证包中进行。

## 主控验收补充

- Android 回归：含诊断包初次运行因 Thanox `cleanUpOnTaskRemovalIfNeed` 强停导致进程退出；单独临时关闭该项后 79/79 通过，随后已恢复该项设置。
- 设置：UI 仅一行；旧值迁移结果为 true；显式关闭后重新进入设置仍为关；宿主冷启动后简介恢复直接复制、评论恢复原菜单；测试后已恢复开关。
- 清理诊断后：`hako assembleDebug assembleDebugAndroidTest testDebugUnitTest` 成功，`testDebugUnitTest` 319 项。
- 安装包 SHA-256：`56366ef80c4dde8d1df9bf55777f67b48e78903922c078736f67ee8f6539d0cc`，与本地产物一致。
- 三处复测：均弹出复制弹窗。

## 自动检查

- 首轮（含诊断）JVM：320 项通过。
- 清理诊断后 JVM：319 项通过。

## 收尾处理

临时 FreeCopyTrace、打开前与取消时的剪贴板读取逻辑及临时字段已移除；保留写入后的逐字比对。写入不匹配或异常时提示失败并保留弹窗以便重试。

## 补充真机结果（2026-12-17，清理诊断后）

- 长动态 971048060770582560：临时窗口 1080x1600，跨屏滚动到末行；随后恢复 1080x2460。
- 动态 1282307312812294146：网页与淘宝商品长按均确认复制并留在原页面；点网页进入店铺。
- xagapro 14:06：长按 BV1MW411H79p，系统剪贴板预览为完整 BV 号，无正文复制框。
- Android 11 rk3568_firefly_aioj：ShareLinkPurifierTestRunner 79/79 通过。

## 未验收，暂留待补

- 长文本跨屏滚动：971048060770582560 已测，其余入口待补。
- 现版链接实测：网页与淘宝商品已测，其余链接类型待补。
- 弹窗失败注入：14:12 临时包已注入 `BadTokenException` 验证回退；其余异常路径待补。
- 其余正文入口（comment3.next、dynamic.opus.desc、dynamic.opus.text）的真机逐项结果。
- 其他页面、系统版本与宿主版本的覆盖。
- 发布签名检查。

## 主控补充实测（2026-12-17）

- 新版 hako：JVM 324/324 通过；lintDebug 0 错误、21 警告。
- Android 回归 79/79 通过：临时关闭 Thanox Mikufans 任务清理后运行，随后已恢复该项设置。

## 14:12 补充验收（xagapro，失败注入临时包）

- 临时包 SHA-256：`d15a5906c2ad1de5dfe4771fe0cb8fec5a1edac873756ef7a85cc4bd66c327f9`。
- 确认「允许复制内容」开关为 true，Hook 入口 6 methods。
- 在 `dialog.show` 前注入 `BadTokenException`：视频简介、动态回退宿主直接复制；评论恢复宿主原菜单，可复制。
- 三处（评论、动态、视频简介）长按复制后，系统剪贴板预览均可见。
- 本轮未做剪贴板逐字比对（首轮临时验证包已完成 exact 比对）。
- 注入代码已移除，源码已恢复；`git diff app` 为空。
