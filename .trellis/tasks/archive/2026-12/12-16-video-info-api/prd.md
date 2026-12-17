# 提供视频信息查询API

## 需求

依据 [readme.md](../../../../../readme.md#features)，面向 com.bilibili.app.in 3.20.4。三类查询使用一致的视频标识，区分无数据、无权限和请求失败，结果与当前账号可见内容一致

## 验收标准

- [x] 三类查询使用一致的视频标识，区分无数据、无权限和请求失败，结果与当前账号可见内容一致。

## 子任务

- [获取视频简介和统计信息](../12-16-video-stats-api/prd.md)
- [获取视频评论区](../12-16-video-comments-api/prd.md)
- [获取视频转发信息](../12-16-video-reposts-api/prd.md)
