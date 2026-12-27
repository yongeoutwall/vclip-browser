# VClip Browser

一个基于 [Fulguris](https://github.com/Slion/Fulguris) 改造的开源 Android 浏览器。
保留了 Fulguris 完整的上网体验，并补上了一个 Via 没有的小功能：

> **播放视频时，点开浏览器菜单即可「复制视频链接」——复制的是视频本身的真实直链，而不是当前网页的地址。**

> 上游：Fulguris `v2.1.3`（commit `4bd2882`）· 许可证：CPAL-1.0 / MPL-2.0（详见下文）

---

## 为什么

很多网站（尤其是 HLS 播放的站点）在浏览器里播放视频时，`<video>` 的 `currentSrc`
往往是一个 `blob:` 地址，或者被网站自己的脚本包了一层。普通浏览器菜单里的
「复制链接」只能拿到网页 URL，拿不到真正的 `.m3u8` / `.mp4` 视频地址。

VClip 在保留原版浏览器全部功能的基础上，新增了视频直链收集与复制。

## 功能

### 复制视频链接（本仓库的新增功能）

- 浏览器菜单里的 **「复制视频链接」** 按可信度分层收集视频地址，只用最高一层的非空结果：
  1. **站点播放器配置里的清单**：内联脚本 / 页面里的 `var hlsUrl = '…'`、`m3u8_url`、
     `playlist_url`、`manifest_url` 等变量指向的 `.m3u8` / `.mpd`；
  2. **正在播放的主 `<video>` 自身地址**：`currentSrc` / `src` / `<source>` / 该元素的 `data-*`
     （按是否在播放、有无 controls、尺寸挑出主视频，同源 iframe 递归并忽略隐藏的广告/预览视频）；
  3. **清单**：WebView 网络层（`shouldInterceptRequest`）和页面资源
     （`performance.getEntriesByType('resource')`、HTML/脚本正则）里的 `.m3u8` / `.mpd`；
  4. **其他媒体文件**：网络层和页面资源里的 `.mp4` / `.webm` / `.mkv` / …。
- 最高层只有 1 个候选时**直接复制**，不弹选择框；这一层有多个（例如同一视频的 master 与
    子清单）时才弹出选择框，并标注来源（页面 / 网络请求）。
- 对 `blob:` / `data:` 地址不会原样复制（它们离开当前页面就失效）；
  使用 MSE 的播放器会通过第 2、4 条找到真正的清单地址。
- 找不到可用地址时提示「未发现视频链接，请先播放视频」，**不会**用网页 URL 冒充。
- 自动过滤噪音：`.ts` / `.m4s` 分片、`videos_screenshots` / `screenshot` / `vidthumb`
  缩略图视频、`*.bkcdn.net/library/...` 相关推荐预览视频等都不会进入候选。
- 以 jable.tv 这类站点为例：`var hlsUrl` 指向的 m3u8 位于第 1 层，页面里大量相关推荐预览
  mp4 和广告视频不会干扰，点「复制视频链接」即可直接复制真正的清单地址。
- 新增菜单项支持 Fulguris 原有的「菜单自定义」，可移动到主菜单或页面菜单。

### 继承自 Fulguris 的能力

多标签页、书签、历史、下载、无痕模式、广告拦截、阅读模式、深色模式、桌面模式、
用户脚本、查找页内文字、画中画、打印、添加到主屏幕、自定义菜单排序、语言切换等。

## 安装

从 [Releases](https://github.com/yongeoutwall/vclip-browser/releases) 下载 APK
（Android 5.0+，通用 APK，不含原生库）安装即可。

首次使用：打开任意视频页面 → 开始播放 → 点右下角 `⋮` 菜单 →
**复制视频链接** → 粘贴到下载工具或播放器。

## 构建

环境：

- JDK 17（需要带 `javac` 的 JDK；仅 JRE 会报 `does not provide JAVA_COMPILER`）
- Android SDK：平台 36、build-tools 35/36（Gradle 会自动下载缺失组件，前提是已接受 SDK 许可）
- 首次构建需要联网拉取 Gradle 与依赖
- 上游 Fulguris 的子模块（Preference、AppIntro 等）已作为普通源码直接收录在 `subs/` 中，
  克隆后不需要再初始化子模块

```bash
export ANDROID_HOME=/path/to/android-sdk
export JAVA_HOME=/path/to/jdk-17

# 调试版（无需签名配置）
./gradlew :app:assembleSlionsFullFdroidDebug
# 发布版（release 签名，需要先配好 keystore.properties，见下）
./gradlew :app:assembleSlionsFullFdroidRelease
```

构建产物在 `app/build/outputs/apk/slionsFullFdroid/{debug,release}/`。
`fdroid` 渠道不包含 Firebase 统计；需要 Google Play 渠道时把任务名里的
`Fdroid` 换成 `Playstore`（会启用 Firebase）。

### ARM64 Linux 主机（例如在手机上构建）

Google 只发布 x86_64 的 `aapt2`，ARM64 主机会报
`aapt2: Syntax error: word unexpected` 或 `Failed to load include path`。
请使用 ARM64 版 `aapt2`（例如
[ReVanced/aapt2](https://github.com/ReVanced/aapt2/releases) 的 `arm64-v8a`
构建），并确保保存后的文件名恰好是 `aapt2`（AGP 会检查路径以 `aapt2` 结尾），
然后通过 Gradle 属性覆盖：

```bash
./gradlew :app:assembleSlionsFullFdroidDebug \
  -Pandroid.aapt2FromMavenOverride=/absolute/path/to/aapt2
```

单元测试（视频链接收集逻辑的纯 Kotlin 测试，共 7 个用例）：

```bash
./gradlew :app:testSlionsFullFdroidDebugUnitTest \
  --tests "fulguris.browser.VideoLinkCollectorTest"
```

### 手工验证

`dev/fixtures/` 里有两个测试页（直链 MP4 与模拟 hls.js 的 `blob:` 播放器）。
在该目录执行 `python3 -m http.server 8000`，用构建出的 APK 访问
`http://127.0.0.1:8000/direct-video.html` 或 `blob-player.html`，
播放后打开菜单点「复制视频链接」即可验证。详见 `dev/fixtures/README.md`。

### 发布签名

仓库**不包含**任何签名密钥。把 `keystore.properties.example` 复制为
`keystore.properties`（已被 `.gitignore` 忽略），填上自己的 keystore 与密码后，
release 构建会自动签名：

```properties
storeFile=/absolute/path/to/vclip-release.p12
storePassword=...
keyAlias=vclip
keyPassword=...
```

没有 `keystore.properties` 时 release 变体保持未签名，不影响其他变体。

## 实现索引

新增/修改的主要位置：

| 文件 | 内容 |
|---|---|
| `app/src/main/java/fulguris/browser/VideoLinkCollector.kt` | 新增。视频地址识别与噪音过滤、JS 探测脚本 `PROBE_JS`、`evaluateJavascript` 返回值解析、分层候选与 `bestCandidates` |
| `app/src/main/java/fulguris/view/WebPageClient.kt` | 在 `shouldInterceptRequest` 中分别记录清单与媒体文件请求，页面切换时清理 |
| `app/src/main/java/fulguris/activity/WebBrowserActivity.kt` | `action_copy_video_link` 动作：注入 JS → 取最高优先级候选 → 唯一则直接复制，否则弹选择框 |
| `app/src/main/java/fulguris/browser/MenuItemId.kt`、`MenuItems.kt`、`MenuPopupWindow.kt` | 新菜单项「复制视频链接」（默认在主菜单） |
| `app/src/main/res/layout/menu_custom.xml`、`res/values*/strings.xml`、`res/values/ids.xml` | 菜单布局、中英文/繁体中文文案、动作 ID |
| `app/src/test/java/fulguris/browser/VideoLinkCollectorTest.kt` | 新增单元测试 |
| `app/build.gradle`、`gradle/libs.versions.toml` | 应用 ID `com.yongeoutwall.vclip`、名称、版本 `2.1.3-vclip.1`、可选 release 签名 |

`PROBE_JS` 只读取 DOM 与 `performance` 数据，不修改页面；不向任何服务器发送数据。

## 已知限制

- 跨域 `<iframe>` 内的视频无法用 DOM 读取，只能靠网络层记录或页面源码扫描兜底。
- DRM（Widevine 等）保护的流只能拿到清单地址，无法解密内容。
- 播放器通过 WebSocket 或 Service Worker 下发的私有清单可能看不到真实分片地址。
- 只收集 `http(s)` 链接；`blob:` 地址不会被复制。
- 同一页面先看过别的视频时，网络请求候选里可能同时列出多个历史地址，选择时按来源标签与 URL 区分。

## 许可证与来源

本项目是 Fulguris 的修改版（fork）：

- 原有代码：Copyright © Stéphane Lenclud 等，以 **CPAL-1.0** 为主（部分文件为 MPL-2.0），
  详见 `LICENSE`、`LICENSE-CPAL-1.0`、`LICENSE-MPL-2.0` 与源文件头部声明。
- 新增与修改：The Original Code 仍为 Fulguris，本项目仅做上述修改；修改内容同样以
  CPAL-1.0 发布。
- 上游项目：<https://github.com/Slion/Fulguris>（`README.upstream.md` 为上游原始 README）。

按 CPAL-1.0 的要求，在此明确署名：**Original Code: Fulguris by Stéphane Lenclud**；
本仓库为其修改版，源码公开于本仓库。若需要再分发，请保留版权、许可证与本说明。
