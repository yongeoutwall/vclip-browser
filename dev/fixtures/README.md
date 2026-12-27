# 手工测试页面

在电脑或手机本地起一个静态服务器（例如 `python3 -m http.server 8000`），
然后用 VClip 打开：

- `http://127.0.0.1:8000/direct-video.html`：直链 MP4，点菜单 →「复制视频链接」
  应直接复制 `sample.mp4` 的绝对地址。
- `http://127.0.0.1:8000/blob-player.html`：模拟 hls.js 播放器，`<video>` 的地址是
  `blob:`，但网络层能看到 `sample.m3u8`，应复制这个清单地址；若选择框有多个候选，
  应列出「页面 / 网络请求」来源标签。

`sample.mp4` 来自 MDN 的 CC0 示例视频（flower.mp4）。
