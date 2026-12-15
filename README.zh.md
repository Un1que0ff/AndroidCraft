<p align="center"><img src="docs/logo.svg" width="128" height="128" alt="AndroidCraft logo"></p>

<h1 align="center">AndroidCraft</h1>

<p align="center"><a href="https://www.buymeacoffee.com/Un1que0ff"><img src="https://cdn.buymeacoffee.com/buttons/v2/default-violet.png" alt="Buy me a coffee" height="50"></a></p>

<p align="center"><a href="README.md">English</a> · <a href="README.ru.md">Русский</a> · <a href="README.de.md">Deutsch</a> · <a href="README.es.md">Español</a> · <b>中文</b></p>

**一款小巧、快速、注重隐私的 Android 手机浏览器**——[BrowserCraft](https://github.com/Un1que0ff/BrowserCraft) 的手机版，内置强大的广告拦截器、标签页分组、书签、阅读模式、PDF 查看器，界面可完全自定义，支持五种语言。

使用 Kotlin 编写，基于 **Android System WebView**（Chrome 所用的 Chromium 引擎），因此网页显示效果与 Chrome 完全一致。界面与 Windows 和 Linux 版 BrowserCraft 使用相同的 HTML/CSS/JS，并为手指操作做了调整。

*原名 **Suppa for Android**：在 0.2 版中更名为 AndroidCraft。更新后一切保留——设置、标签页、书签和密码都在（应用包名 `com.suppa.browser` 没有改变）。*

---

## 截图

| | | |
|---|---|---|
| ![](docs/screenshots/page.png) | ![](docs/screenshots/tabs.png) | ![](docs/screenshots/menu.png) |
| **网页——占满整个屏幕；滚动时地址栏会隐藏** | **标签页界面——每个标签页都是带页面预览的卡片** | **≡ 菜单——使用浏览器的主题** |
| ![](docs/screenshots/reader.png) | ![](docs/screenshots/pdf.png) | ![](docs/screenshots/settings-privacy.png) |
| **阅读模式——只有文章，使用您的主题** | **PDF 文件直接在标签页中打开（PDF.js）** | **设置 → 隐私——过滤列表、YouTube 和 Spotify** |

---

## 亮点

### 广告拦截器（uBlock Origin 过滤语法）
- 使用 EasyList、EasyPrivacy、uBlock filters 和 Quick fixes 以及 Cookie 横幅列表进行**请求拦截**和**元素隐藏**，默认开启。
- **反广告脚本（scriptlet）**——列表中的 `##+js(...)` 规则会在网页自身脚本之前运行：让广告脚本和“请关闭广告拦截器”提示失效（`set-constant`、`abort-on-property-read`、`abort-current-script`、`json-prune`、`no-setTimeout-if`、`no-fetch-if`、`window.open-defuser` 等）。
- **程序化隐藏**——`:has-text()`、`:upward()`、`:remove()`、`:style()`、`:matches-css()`……对付巧妙隐藏广告的网站。
- **更多过滤列表**（设置 → 隐私 → 过滤列表）：uBlock Privacy 和 Unbreak、AdGuard Base、**AdGuard Mobile Ads**、AdGuard Tracking Protection、Peter Lowe 列表；干扰元素（Fanboy's Annoyance 和 Social、AdGuard Annoyances）；安全（uBlock Badware 和 Resource abuse、Malicious URL Blocklist）；地区列表（德语、俄语、西班牙语、中文）。
- **YouTube**——漏网的视频广告会被静音、跳到结尾，并像手指一样点按**跳过**按钮；可选**隐藏 YouTube Shorts**。
- **Spotify 网页播放器**——拦截广告请求，仍在播放的广告会被静音并跳过，隐藏“Upgrade”框。
- **≡ → 广告拦截器**：本页拦截了多少请求、允许某个网站显示广告、更新列表。自定义规则：`scripts/filters` 中的 `.txt` 文件。
- 使用 [ClearURLs](https://github.com/ClearURLs/Rules) 规则**清理链接**——在打开网页前移除地址中的跟踪部分，跟踪重定向（`google.com/url?q=...`、`l.facebook.com/l.php?u=...`）直接跳到目标。
- **自动处理 Cookie 弹窗**——默认**仅必要 Cookie**（“全部拒绝”），也可选“全部接受”。
- **Google：仅网页**——Google 结果页上的开关：每次搜索都只显示网页结果，没有 AI 概览和广告，直到您关闭它。

### 手机体验
- **网页占满整个屏幕**——一直延伸到底部边缘；**向下滚动时地址栏滑走**，向上滚动时回来。
- **下拉刷新**——在页面顶部下拉直到圆圈填满后松开。不会干扰自身使用滑动的列表、地图和游戏。
- **在地址栏上滑动**——左右切换上一个 / 下一个标签页，向下打开标签页界面。
- **标签页有自己的界面**——每个标签页都是**带页面预览的卡片**。点按 = 切换，× 或滑动 = 关闭，长按 = 菜单，拖到另一张卡片上并按住 = **标签页分组**。
- **可靠地打开其他应用中的链接**——包括使用“自定义标签页”的应用（邮件、聊天和社交应用）。返回键会回到链接来源的应用。
- **输入时的建议**——打开的标签页、书签、历史记录以及**您复制的链接**；全部在手机上查找。
- 全屏视频的**画中画**、在任意应用中**搜索选中的文字**、**添加到主屏幕**、**保存页面以供离线查看**、**在应用中打开**。

### 阅读和文件
- **阅读模式**——以您的主题显示干净的文章文本，可选衬线或无衬线、放大或缩小（Mozilla 的 [Readability](https://github.com/mozilla/readability)）。
- **PDF 查看器**——PDF 文件在标签页中打开，带页码、缩放、适合宽度和保存（Mozilla 的 [PDF.js](https://mozilla.github.io/pdf.js/)，Apache-2.0；已内置，无需下载）。
- **Flash 内容**——旧的 `.swf` 游戏和动画通过 [Ruffle](https://ruffle.rs/) 播放，仅在含有 Flash 的页面上加载。

### 隐私和安全
- **优先使用安全连接**——http:// 链接会先尝试 https://；没有安全版本的网站会先询问再打开。
- **记住网站权限**——摄像头、麦克风和位置每个网站只询问一次；网站自行打开的弹出窗口会被阻止。
- **已保存的密码**——使用从不离开手机的密钥加密；显示、复制和导出需要指纹、面部或屏幕锁验证。注册表单中提供**强密码**。**通过 Dropbox 或 Google 云端硬盘与电脑上的 BrowserCraft 同步**：密码、地址、银行卡和书签保存在一个用你的口令加密的文件中。
- **地址和付款** — 保存地址、银行卡和 PayPal 账户（设置 -> 地址和付款，或在提交表单后提示保存）。表单字段下方的 **填写** 按钮会填入它们；网站看不到列表，银行卡需要指纹、面部或屏幕锁验证，安全码 (CVV) 从不保存。
- **无痕标签页**拥有独立的 Cookie 存储，禁止截图。无需账户，没有遥测，没有统计分析。

### 您的外观
- **语言**：English、Русский、Deutsch、Español、中文（设置 → 外观；*自动* = 跟随手机）。
- OLED（纯黑）/ 更暗 / 深色 / 浅色 / 更亮主题、覆盖整个界面的色调、任意强调色、任意界面颜色、圆角或超椭圆角、五种图标样式、界面缩放。**应用图标会采用您的强调色。**
- 地址栏在顶部或底部。

此外还有：历史记录、下载、带文件夹的书签、页内查找、桌面版网站、文字大小、深色网站、任意网站缩放、备份和恢复、密码导入和导出、默认浏览器、从 GitHub 更新并显示**新功能**、您自己的用户脚本和界面文件（`Android/data/com.suppa.browser/files/scripts`）。

不支持：Chrome 扩展（Android 的 WebView 不支持扩展）。

## 安装

**要求：** Android 10 或更高版本，并安装最新的 Android System WebView。

从 [Releases](../../releases) 页面下载 `AndroidCraft-<版本>-android.apk` 并在手机上打开（Android 会询问一次是否允许从浏览器或文件管理器安装应用）。之后 AndroidCraft 会自动从 GitHub 更新。

## 自行构建

- **在 Windows 上：** 双击 **`build.bat`**。它会把缺少的工具安装到 `%LOCALAPPDATA%\SuppaAndroidTools`（Java 17、Android SDK、Gradle；无需管理员权限），在 `%LOCALAPPDATA%\SuppaBrowser-android` 中创建一次您自己的签名密钥（请妥善保存：只有使用相同密钥签名的更新，Android 才会覆盖安装 AndroidCraft），并构建 `dist\AndroidCraft-<版本>-android.apk`。
- **在 GitHub 上：** 每次推送都会构建 APK（Actions → *Release* → 该次运行 → Artifacts）。*Release* → **Run workflow**（或推送标签 `v<版本>`）会将其发布为 Release。请先把签名密钥放入仓库的 Secrets（`ANDROID_KEYSTORE_BASE64`、`ANDROID_KEY_PASSWORD`，见 `.github/workflows/release.yml` 开头）。*Screenshots* 会在 Android 模拟器上拍摄上面的截图。

代码结构和致谢：见[英文 README](README.md)。

## 许可证

[MIT](LICENSE)
