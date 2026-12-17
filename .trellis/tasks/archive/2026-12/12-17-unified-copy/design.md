# 诊断与设计

2026-12-17 只读核对 xagapro 本地偏好，disable_long_press_copy_enabled 为 true，enhance_long_press_copy_enabled 缺失（默认 false），copy_dynamic_external_link_enabled 为 true。尚未证实宿主当时读到同一组合。

FreeCopyHook.kt:25–36 在仅第一项开启时跳过弹窗并阻止写入。15ed308 已有该分支，7a7a4dd 改进弹窗失败处理，506c155 未直接修改 FreeCopyHook。不能据此定位设置变化时间或判定引入回归的提交。

正文统一使用一个布尔值，优先显式新值，缺失时兼容两个旧正文开关。去掉设置页联动清除逻辑，核对导入、导出与远端同步。原入口拦截的是剪贴板写入，不保证三个页面长按都能走到该入口，需逐页确认。若宿主未发起复制，仅为缺失的正文入口补充定向处理。保留复制原文保护，避免递归。
