# 设备调查记录

2026-12-07：`xagapro` 上国际版 3.20.4 安装了归档中的六个 split。初始 LSPosed 1.9.2 在 Android 15 的宿主进程记录了 `Failed to init lsplant`；按用户授权备份后切换到官方 Vector 2.2 / API 102。Vector 配置前后模块与作用域摘要一致，Mikufans 在宿主实际加载。

模块设置首次因服务未送达而未同步；重启 Mikufans 设置进程后观察到 service binder 送达，空降开关同步。真实视频 `BV14741127BN` 加载八个历史片段，显示标记和“历史片段 · 片头 / 原分 P 身份未核验”，点击后日志记录跳转至 30515 ms，画面约为 31 秒；自动点赞保持关闭。

在设置同步后冷启动宿主，`BlockUpdate intercepted START_UP` 与 Google Play `STORE_ARCHIVE` / `UnhibernateActivity` 启动同时出现。真实 split 的 Provider 会在启动时调用 Play 恢复更新服务；按用户范围临时将该 Provider 设为 `disabled` 后再次冷启动，B 站在 10 秒后及稍后复查仍在前台，普通启动检查仍有拦截日志。这是有力线索，最终因果验证需在 Provider 恢复默认后用代码开关做对照。

原框架和数据库已分别备份在手机 root 专用目录和本机权限受限临时目录；不得卸载旧框架以免其脚本删除共享配置。Vector 日志显示原有一个 API 100 模块不受支持并被跳过，其配置仍保留。用户要求无线调试保持开启。
