# AV7 Android 源码

AV7 是一款支持混音曲目时间线、同步歌词和本地音乐管理的 Android 播放器。手机操作步骤见[项目首页](https://github.com/SuperZ-7/AV7-Music)。

## 构建测试版

在 Android Studio 中打开 `AV7-Android` 目录。安装 Android SDK Platform 36 和 Build Tools 35.0.0。项目使用 Android Gradle Plugin 8.13.2、Gradle 8.13 和 Java 17 语言级别，已在 JDK 21 下编译。首次构建需要联网获取依赖。

在本目录打开 PowerShell，确保已配置 JDK 和 Android SDK，然后执行

```powershell
.\gradlew.bat assembleDebug lintDebug
```

macOS 和 Linux 可使用 `sh gradlew assembleDebug lintDebug`。生成的测试包位于 `app/build/outputs/apk/debug/app-debug.apk`，适用于 Android 8.0 及以上的 arm64-v8a 设备。

本地构建使用开发者自己的调试签名。若手机上已有不同签名的 AV7，请用独立测试设备或模拟器调试。卸载会丢失应用私有数据。

## 从哪里读起

Java 源码位于 [app/src/main/java/app/echo/local](app/src/main/java/app/echo/local)。

| 功能 | 主要文件 |
| --- | --- |
| 页面与交互 | MainActivity.java |
| 本地媒体导入、音乐库、备份 | MediaImporter.java、LibraryStore.java、BackupManager.java |
| 播放服务、进度记忆 | PlaybackService.java、PlaybackResume.java |
| 曲目表与进度条 | PastedTracklist.java、ChapterSeekBar.java |
| 文本歌词、LRC 时间解析 | LyricText.java、Lrc.java |
| 播放统计与分组 | ListeningDays.java、MusicCollections.java |

## 运行歌词检查

在本目录用 PowerShell 执行以下命令，无需连接手机。

```powershell
$src = 'app/src/main/java/app/echo/local'
javac -encoding UTF-8 -d build/checks "$src/Lrc.java" "$src/LyricText.java" checks/LrcChecks.java checks/LyricTextChecks.java
java -cp build/checks app.echo.local.LrcChecks
java -cp build/checks app.echo.local.LyricTextChecks
```

## 0.3.8 源码与测试说明

保留原启动图标、Creamfields 2012 封面和曲目预设。应用按文件摘要匹配本地录音，仓库不含该录音。界面测试保留样例歌曲编号，使用其他测试库时需自行选择对应条目。设备测试入口默认只检查曲目表，显式指定 `ui=true` 时才执行截图测试。请仅在不含个人数据的测试设备上运行。

保留原有的可选 `echoDebugStore` 调试签名配置。未指定该属性时使用本机的默认调试签名。仓库中没有原安装包的签名私钥。请勿把正式签名密钥或密码写入项目。

公开副本省略了单独打包的 yt-dlp 覆盖文件和登录凭据测试工具，默认使用 Android 依赖提供的工具版本。工具参考链接指向维护项目。详情见[第三方说明](THIRD_PARTY_NOTICES.md)。

此源码可用于构建独立测试包。原 0.3.8 APK 的资源和依赖组合有差异，两者不可视为相同构建。未通过此目录提供原 APK 内全部第三方原生组件的对应源码。

## 许可

Copyright (C) 2026 SuperZ-7

AV7 原创代码使用 [GNU 通用公共许可证第三版](../LICENSE)（SPDX 标识 `GPL-3.0-only`）。允许按该协议使用、修改和再发布，不提供任何担保。第三方作品保留各自的版权和许可。请勿提交私钥、登录文件、备份或本地配置。
