# HTTP Shortcuts for Android（定制增强版 / CN）

> 本仓库基于开源项目 [Waboodoo/HTTP-Shortcuts](https://github.com/Waboodoo/HTTP-Shortcuts) 进行二次开发，结合配套的 Windows 电脑端 **[Phone Voice Bridge](https://github.com/Lenkabv/phone-voice-bridge)**，把「跨 App 悬浮球控制 + 顶层弹窗看屏幕 + 内置语音上屏网页 + 局域网双向文件与消息互传 + 一键中英文切换」整合进同一个客户端中。

---

## ✨ 定制版新增功能

1. **系统级跨 App 悬浮球**（替代 MacroDroid 等额外工具）
   - 借助 `SYSTEM_ALERT_WINDOW` 与轻量前台保活服务，可在微信、浏览器等任意应用上层自由拖动、贴边吸附、通知栏快捷显隐。
   - 提供 **液态深色毛玻璃 / 流光渐变球 / 极简呼吸环** 三种视觉风格，支持实时预览、自定义文字/图标/颜色/大小/透明度，以及「多悬浮球独立常驻 / 单悬浮球折叠展开」双形态。
2. **后台静默触发悬浮球**
   - 绑定「一键回车」「撤回」等 HTTP 请求后，点击直接在后台静默执行并给出轻震动 / Toast 反馈，**不切走当前 App、不弹出输入法**。
3. **顶层全屏看电脑画面弹窗**
   - 直接在当前 App 上方以顶层浮窗显示电脑截图，支持 **双指捏合缩放、双击放大、一键刷新、底栏快捷触发按钮**，关闭即销毁，无后台轮询零耗电。
4. **内置「语音上屏 & 互传」网页（VoiceBridgeWebActivity）**
   - 主页顶栏与内置 `🎤 上屏` 悬浮球均可一键直达，免开外部浏览器；支持自定义手机保存目录（SAF / `Download/PhoneVoiceBridge`）、多文件上传及 **最新 APK 一键下载呼起安装**。
5. **顶部一键中英文切换（`EN / 中文`）**、**局域网 HTTPS 证书指纹校验（SHA-256 Pinning）** 与 **精简为真机 `arm64-v8a` 单包构建**。

---

## 🚀 完整配置与使用步骤

1. **下载安装手机端 APK**
   - 前往本仓库 [Releases 页面](https://github.com/Lenkabv/HTTP-Shortcuts-cn/releases) 下载 `HTTP-Shortcuts-cn-v1.1.0-arm64.apk`（已开启 R8 代码与资源压缩，包名为 `ch.rmy.android.http_shortcuts.cn`，可与原版共存）并安装（如系统提示“安装未知应用”，点击允许即可）。
2. **启动电脑端配套服务**
   - 请前往配套仓库 **[Lenkabv/phone-voice-bridge](https://github.com/Lenkabv/phone-voice-bridge)**，按其中的《一步步搭建完整环境》教程运行 Windows 电脑端（`pip install -r requirements.txt` 后双击 `start.bat`），获取形如 `http://<电脑IP>:8765/?token=<配对码>`（或开启 HTTPS 后带 `&pin=<SHA256>`）的连接地址。
3. **配置悬浮球与语音上屏**
   - 在本 App 顶部进入 **「悬浮球控制」**，授予 **显示在其他应用上层** 与 **通知权限**。
   - 填入电脑端的语音上屏链接（如果电脑端开启了 HTTPS，直接粘贴带 `&pin=...` 的链接即可自动提取并锁定证书指纹），开启 **「启用系统悬浮球」** 与 **「常驻「🎤 上屏」悬浮球」**。
   - 在主页用 `+` 创建 `回车`（`GET /api/quick/enter?token=...`）和 `看屏幕`（`GET /api/screen?scope=full&token=...`）快捷方式，长按添加到悬浮球，分别设置为 **「后台静默触发」** 和 **「顶层实时全屏看图弹窗」** 即可。

<details>
<summary>开发者：本地编译 arm64-v8a Debug / Release APK（Windows PowerShell）</summary>

```powershell
# 需准备 JDK 17 与 Android SDK（设置 JAVA_HOME 与 ANDROID_HOME）
cd HTTPShortcuts
# Debug 版：
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
# 产物：HTTPShortcuts\app\build\outputs\apk\debug\app-arm64-v8a-debug.apk

# Release 版（在 HTTPShortcuts/local.properties 或环境变量配置 release_store_file / password / alias 后）：
.\gradlew.bat :app:assembleRelease
# 产物：HTTPShortcuts\app\build\outputs\apk\release\app-arm64-v8a-release.apk
```

</details>

---

## Upstream Introduction / 原项目简介

<a href="https://http-shortcuts.rmy.ch/">
<img src="/assets/logo.png" style="margin-left: 1em; float: right" alt="HTTP Shortcuts"/>
</a>

[![GitHub release (latest SemVer)](https://img.shields.io/github/v/release/Waboodoo/HTTP-Shortcuts)](https://github.com/Waboodoo/HTTP-Shortcuts/releases)
[![F-Droid](https://img.shields.io/f-droid/v/ch.rmy.android.http_shortcuts)](https://f-droid.org/en/packages/ch.rmy.android.http_shortcuts/)
![Downloads](https://PlayBadges.pavi2410.me/badge/downloads?id=ch.rmy.android.http_shortcuts&pretty)
![Ratings](https://PlayBadges.pavi2410.me/badge/ratings?id=ch.rmy.android.http_shortcuts)
[![Crowdin](https://badges.crowdin.net/http-shortcuts/localized.svg)](https://crowdin.com/project/http-shortcuts)

An Android app that lets you to create shortcuts that can be placed on your home screen. Each shortcut, when clicked, triggers an HTTP request, with the possibility to process and display the response in various ways. Plus a whole lot of other (non-HTTP) stuff.

<a href="https://play.google.com/store/apps/details?id=ch.rmy.android.http_shortcuts"><img alt="Get it on Google Play" src="/assets/play_store.svg" height="80" /></a>
<a href="https://f-droid.org/en/packages/ch.rmy.android.http_shortcuts/"><img alt="Get it on F-Droid" src="/assets/f_droid.svg" height="80" /></a>
<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22ch.rmy.android.http_shortcuts%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FWaboodoo%2FHTTP-Shortcuts%22%2C%22author%22%3A%22Waboodoo%22%2C%22name%22%3A%22HTTP%20Shortcuts%22%7D%0A"><img alt="Get it on Obtainium" src="/assets/obtainium.png" height="80" /></a>


or [download the latest APK](https://github.com/Waboodoo/HTTP-Shortcuts/releases) directly.

Find more information and documentation on the [official website](https://http-shortcuts.rmy.ch/), or check out the (still very new and sparsely populated) [official subreddit](https://www.reddit.com/r/HTTP_Shortcuts/).

[Support this app](https://http-shortcuts.rmy.ch/support-me) by helping me [translate it](https://crowdin.com/project/http-shortcuts) or by becoming a [Beta Tester](https://play.google.com/apps/testing/ch.rmy.android.http_shortcuts)!

## Features
- No ads, no enshitification (I try) and completely free and open-source
- Supports HTTP and HTTPS, and methods GET, POST, PUT, DELETE, PATCH, HEAD, OPTIONS and TRACE
- Basic Authentication, Digest Authentication & Bearer Authentication
- Custom request headers
- Custom request body (text based, from static file, file picker, or camera)
- Upload files as form-data parameters
- Client Certificate Authentication
- Support for TLSv1.3
- Support for HTTP & SOCKS proxies
- Support for Self-Signed Certificates & Certificate Pinning
- Use a built-in icon or a custom image
- Display response as a toast, window or dialog, or run silently
- Display response as HTML-formatted text, as image or as web page
- [Grouping into tabs and section](https://http-shortcuts.rmy.ch/categories)
- Value injection through variables (e.g., text, numbers, passwords, selections, colors, dates, …)
- [Import & Export](https://http-shortcuts.rmy.ch/import-export) of data in JSON or cURL format, including automatic periodic importing or exporting
- Integration with 3rd party apps (e.g. Tasker, MacroDroid, Termux, Wireguard, or BinaryEye)
- Invoke from home screen widgets, quick settings tiles, or quick access device controls
- Dark Mode support
- Easy remote editing on a computer via the [web editor](https://http-shortcuts.rmy.ch/import-export#remote-edit)
- Event history to see details about recently executed HTTP requests & responses
- Run arbitrary [JavaScript](https://http-shortcuts.rmy.ch/scripting) before & after execution, which allows for lots of customization with features such as:
  - compute values such as timestamps, random numbers, UUIDs, hashes, HMACs, base64, etc.
  - parse JSON, HTML or XML and extract data from it
  - show toast message or message dialogs
  - vibrate or play notification sounds
  - trigger other shortcuts to chain multiple HTTP requests 
  - interact with other devices and services by sending TCP or UDP packets, SSH commands, MQTT messages or using Wake-on-LAN
- Support for non-HTTP use-cases:
  - [Browser Shortcuts](https://http-shortcuts.rmy.ch/shortcuts#browser-shortcut) allow opening a URL in a browser
  - [MQTT Shortcuts](https://http-shortcuts.rmy.ch/shortcuts#mqtt-shortcut) allow sending MQTT messages
  - [Wake-on-LAN Shortcuts](https://http-shortcuts.rmy.ch/shortcuts#wake-on-lan) allow waking up a device on the network
  - [Scripting Shortcuts](https://http-shortcuts.rmy.ch/shortcuts#scripting-shortcut) allow defining custom logic using JavaScript code

See also the [Changelog](CHANGELOG.md) for the latest additions and updates.

## Screenshots
![Main Screen](/assets/screenshots/01.png)
![Creation Menu](/assets/screenshots/02.png)
![Shortcut Editor](/assets/screenshots/03.png)
![Built-In Icons](/assets/screenshots/04.png)
![Authentication Settings](/assets/screenshots/05.png)
![Scripting](/assets/screenshots/06.png)
![Code Snippet Picker](/assets/screenshots/07.png)
![Categories](/assets/screenshots/08.png)
![Variables](/assets/screenshots/09.png)
![Variable Editor](/assets/screenshots/10.png)
![Settings](/assets/screenshots/11.png)
![Import / Export](/assets/screenshots/12.png)
![Display Response with Meta Data](/assets/screenshots/13.png)

