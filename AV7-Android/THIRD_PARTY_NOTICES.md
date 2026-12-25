# 第三方组件与构建范围

AV7 的原创部分采用 GPL-3.0-only。第三方项目保留各自的许可及版权声明。依赖版本以 [app/build.gradle](app/build.gradle) 为准。

| 组件 | 版本 | 许可与上游 |
| --- | --- | --- |
| Gradle Wrapper | 8.13 | [Gradle](https://github.com/gradle/gradle/tree/v8.13.0)，[许可](licenses/Gradle-LICENSE.txt) 与 [NOTICE](licenses/Gradle-NOTICE.txt) |
| AndroidX Core | 1.9.0 | [AndroidX](https://android.googlesource.com/platform/frameworks/support/)，Apache-2.0 |
| AndroidX Media3 ExoPlayer、Session | 1.9.4 | [AndroidX Media](https://github.com/androidx/media)，Apache-2.0 |
| youtubedl-android | 0.18.1 | [上游仓库](https://github.com/JunkFood02/youtubedl-android)，[library](https://central.sonatype.com/artifact/io.github.junkfood02.youtubedl-android/library/0.18.1) 与 [ffmpeg](https://central.sonatype.com/artifact/io.github.junkfood02.youtubedl-android/ffmpeg/0.18.1) 的发布元数据标明 GPL-3.0 |

本源码树附带 Gradle Wrapper。AndroidX 和 Android 运行库由 Gradle 获取。Android 依赖可能另外包含 FFmpeg、Python、QuickJS、yt-dlp 及其他原生库。请区分 Android 封装库的许可和各个内部组件的许可。

[yt-dlp](https://github.com/yt-dlp/yt-dlp) 的上游许可资料保留在 [assets/licenses](app/src/main/assets/licenses)。其中的第三方说明针对上游打包版本，不能据此判断 AV7 成品中的所有文件。源码树仅保留可选覆盖版本的校验信息，没有附带该二进制文件。

## 图标及演出封面

本目录包含 AVICII 标识图形及 Creamfields 2012 封面。项目对原创代码采用的 GPLv3 授权不涵盖这些第三方素材。素材的公开分发授权尚未核实。

## 分发二进制文件前

请对拟分发的具体构建核对原生组件、编译选项、补丁、构建脚本及素材授权。按各自许可提供版权和许可声明，以及适用的完整对应源码和获取方式。上表用于定位依赖，单独提供上游主页不能保证覆盖所分发的版本。

参考 [GPLv3 第 1、5、6 节](https://opensource.org/license/gpl-3.0) 和 [FFmpeg 许可说明](https://ffmpeg.org/legal.html)。
