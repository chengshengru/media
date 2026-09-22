---
title: FongMi/media libass 模块开发设计文档
author: Shiro
date: 2026-09-22
---

# FongMi/media libass 模块开发设计文档

## 1. 背景与目标

### 1.1 问题描述

FongMi/TV 项目（`fongmi` 分支）在 ExoPlayer 引擎中深度集成了 libass 字幕渲染能力，引用了以下包中的类：

- `androidx.media3.exoplayer.libass.*` — libass 播放会话、字幕控制器、配置等
- `androidx.media3.ui.libass.*` — libass 播放器视图控制器
- `androidx.media3.exoplayer.text.SecondaryTextOutput` — 副字幕输出接口
- `androidx.media3.exoplayer.trackselection.SecondaryTextTrackSelector` — 副字幕轨道选择器

这些类在 `FongMi/media` 的 `release-1.11.0-fongmi` 分支中**不存在**，导致 TV 项目无法编译。FongMi 在 Issue #729 中未提供解决方案。

### 1.2 目标

在 `FongMi/media` 仓库中新增一个分支（基于 `release-1.11.0-fongmi`），添加完整的 libass 模块，使 FongMi/TV 项目能够直接编译通过并获得完整的 libass 字幕功能。

### 1.3 参考实现

[fish2018/webhtv](https://github.com/fish2018/webhtv) 项目已经实现了完整的 libass 集成方案，但采用了不同的包名（`com.fongmi.android.tv.player.exo.ass.*`）和架构（独立 JNI 库 `libexo_ass.so` + TextRenderer Observer 补丁）。本方案将参考 webhtv 的核心实现，但适配为 TV 项目期望的 `androidx.media3.exoplayer.libass.*` 包名和 API 接口。

---

## 2. 整体架构设计

### 2.1 架构概览

```mermaid
graph TB
    subgraph "FongMi/TV 调用层"
        TV1["ExoPlayerSession"]
        TV2["ExoSubtitleController"]
        TV3["ExoMediaSourceFactory"]
        TV4["ExoUtil"]
        TV5["ExternalFont"]
    end

    subgraph "media 项目新增模块"
        subgraph "exoplayer_libass 模块"
            LC["LibassConfiguration"]
            LPS["LibassPlaybackSession"]
            LSC["LibassSubtitleController"]
            LFF["LibassFontFile"]
            STO["SecondaryTextOutput"]
            STTS["SecondaryTextTrackSelector"]
        end
        subgraph "ui_libass 模块"
            LPVC["LibassPlayerViewController"]
        end
        subgraph "exoplayer 模块补丁"
            TR["TextRenderer + Observer"]
        end
    end

    subgraph "Native 层"
        JNI["AssNative (JNI)"]
        SO["libexo_ass.so"]
        LIBASS["libass / freetype / harfbuzz / fribidi / fontconfig / libxml2"]
    end

    TV1 --> LC
    TV1 --> LPS
    TV1 --> LSC
    TV1 --> STO
    TV1 --> STTS
    TV2 --> LPS
    TV2 --> LSC
    TV2 --> LPVC
    TV3 --> LPS
    TV4 --> LPS
    TV5 --> LFF

    LPS --> TR
    LPS --> JNI
    LSC --> TR
    JNI --> SO
    SO --> LIBASS

    style TV1 fill:#e1f5fe
    style TV2 fill:#e1f5fe
    style TV3 fill:#e1f5fe
    style TV4 fill:#e1f5fe
    style TV5 fill:#e1f5fe
    style LPS fill:#fff3e0
    style LSC fill:#fff3e0
    style LPVC fill:#e8f5e9
    style TR fill:#fce4ec
    style SO fill:#f3e5f5
```

### 2.2 模块划分

| 新增模块 | Gradle 名称 | artifactId | namespace | 说明 |
|---------|------------|------------|-----------|------|
| ExoPlayer libass 扩展 | `:lib-exoplayer-libass` | `media3-exoplayer-libass` | `androidx.media3.exoplayer.libass` | libass 播放会话、字幕控制器、配置、字体、副字幕支持 |
| UI libass 扩展 | `:lib-ui-libass` | `media3-ui-libass` | `androidx.media3.ui.libass` | libass 播放器视图控制器 |
| exoplayer 补丁 | — | — | — | 在 `TextRenderer.java` 中注入 `Observer` 接口 |

### 2.3 依赖关系

```mermaid
graph LR
    EL["lib-exoplayer-libass"] -->|api| EXO[":lib-exoplayer"]
    EL -->|api| COMMON[":lib-common"]
    EL -->|api| EXT[":lib-extractor"]
    EL -->|implementation| UI[":lib-ui"]
    EL -->|implementation| OKHTTP[":lib-datasource-okhttp"]
    UL["lib-ui-libass"] -->|api| EL
    UL -->|api| UI

    style EL fill:#fff3e0
    style UL fill:#e8f5e9
```

---

## 3. 分支策略

### 3.1 新分支

- **起始分支**：`release-1.11.0-fongmi`
- **新分支名称**：`release-1.11.0-fongmi-libass`
- **创建方式**：

```bash
git clone https://github.com/FongMi/media.git
cd media
git checkout release-1.11.0-fongmi
git checkout -b release-1.11.0-fongmi-libass
```

### 3.2 分支定位

| 分支 | 定位 |
|------|------|
| `release` | 与上游 androidx/media 同步 |
| `release-1.11.0-fongmi` | FongMi 定制（mpvplayer + ui_danmaku） |
| `release-1.11.0-fongmi-libass`（新增） | 在 fongmi 基础上增加 libass 支持 |

---

## 4. 详细设计

### 4.1 TextRenderer Observer 补丁

#### 4.1.1 补丁目标

在 `libraries/exoplayer/src/main/java/androidx/media3/exoplayer/text/TextRenderer.java` 中注入 `Observer` 接口和 `Stream` 内部类，使外部 libass 渲染器可以接收字幕流事件。

#### 4.1.2 补丁内容

参考 webhtv 的 `media3-exo-ass-observer.patch`，新增以下内容：

**新增 `Observer` 接口**：

```java
/**
 * 可选的字幕侧通道观察者，用于独立字幕渲染器（如 libass）。
 *
 * <p>所有回调在回放线程上执行，必须快速返回，不得等待原生调用或 I/O。
 * Sample 视图仅在回调期间有效，消费者必须在返回前拷贝所需数据。
 * Cue 输出和渲染器调度不会被替代。
 */
public interface Observer {
    void onStream(Stream stream, long generation);
    void onReset(Stream stream, long generation, long positionUs);
    void onSample(Stream stream, long generation, Format format,
                  ByteBuffer data, long timeUs);
    void onClock(Stream readingStream, @Nullable Stream displayingStream,
                 long generation, long positionUs, long textOffsetUs,
                 boolean started, boolean ended);
    void onCues(@Nullable Stream displayingStream, long generation, CueGroup cues);
    void onDisabled(long generation);
}
```

**新增 `Stream` 内部类**：

```java
/** 已选 SampleStream 的不可变身份标识，与 seek generation 不同。 */
public static final class Stream {
    public final long sequence;
    public final Format format;
    public final MediaSource.MediaPeriodId mediaPeriodId;
    public final long startPositionUs;
    public final long offsetUs;

    private Stream(long sequence, Format format,
                   MediaSource.MediaPeriodId mediaPeriodId,
                   long startPositionUs, long offsetUs) {
        this.sequence = sequence;
        this.format = format;
        this.mediaPeriodId = mediaPeriodId;
        this.startPositionUs = startPositionUs;
        this.offsetUs = offsetUs;
    }
}
```

**新增 `setObserver()` 方法**：

```java
/** 安装观察者，必须在 Renderer 处于 STATE_DISABLED 时调用。 */
public void setObserver(@Nullable Observer observer) {
    checkState(getState() == STATE_DISABLED);
    this.observer = observer;
}
```

**在关键回调点插入通知**：

| 回调点 | 通知方法 |
|--------|---------|
| `startStream()` | `observer.onStream(...)` |
| `onPositionReset()` | `observer.onReset(...)` |
| `onSample()` 处理字幕数据时 | `observer.onSample(...)` |
| `onDisabled()` | `observer.onDisabled(...)` |
| `updateOutput()` | `observer.onCues(...)` |
| `onStarted()` / `onStopped()` / 时钟路径 | `observer.onClock(...)` |

#### 4.1.3 补丁文件

创建补丁文件：`third_party/patches/media3-exo-ass-observer.patch`

补丁应用方式：

```bash
git -C libraries/exoplayer apply --unidiff-zero \
    third_party/patches/media3-exo-ass-observer.patch
```

### 4.2 exoplayer_libass 模块

#### 4.2.1 模块结构

```
libraries/exoplayer_libass/
├── build.gradle.kts
├── src/
│   └── main/
│       ├── java/
│       │   └── androidx/media3/exoplayer/libass/
│       │       ├── LibassConfiguration.java
│       │       ├── LibassPlaybackSession.java
│       │       ├── LibassSubtitleController.java
│       │       ├── LibassFontFile.java
│       │       ├── LibassNative.java
│       │       ├── LibassFrame.java
│       │       ├── LibassImage.java
│       │       ├── AssNative.java          # JNI 桥接（参考 webhtv）
│       │       ├── AssSession.java         # 核心会话（参考 webhtv ExoAssSession）
│       │       ├── AssVideoPolicy.java     # 视频色彩策略
│       │       ├── AssInput.java           # ASS 输入处理
│       │       ├── AssFontSet.java         # 字体集合管理
│       │       ├── AssFonts.java           # 系统字体配置
│       │       ├── AssPacketInput.java     # Matroska SSA 包处理
│       │       └── AssFontMatroskaExtractor.java  # Matroska 字体提取
│       ├── jniLibs/
│       │   ├── arm64-v8a/
│       │   │   └── libexo_ass.so           # JNI 桥接库（参考产物派生）
│       │   └── armeabi-v7a/
│       │       └── libexo_ass.so           # JNI 桥接库（源码构建）
│       └── AndroidManifest.xml
```

#### 4.2.2 build.gradle.kts

```kotlin
// 模块配置
plugins {
    id("media3.library")
}

media3Library {
    moduleName = "exoplayer-libass"
    artifactId = "media3-exoplayer-libass"
}

android {
    namespace = "androidx.media3.exoplayer.libass"
    buildFeatures {
        buildConfig = false
    }
}

dependencies {
    api(project(":lib-common"))
    api(project(":lib-exoplayer"))
    api(project(":lib-extractor"))
    implementation(project(":lib-ui"))
    implementation(project(":lib-datasource-okhttp"))
    implementation(libs.androidx.annotation)
    implementation(libs.juniversalchardet)
}
```

#### 4.2.3 核心类设计

##### LibassConfiguration

```java
/**
 * libass 渲染器配置。
 *
 * <p>通过 {@link Builder} 构建，包含字体配置、渲染像素限制、字形数量限制等。
 */
public final class LibassConfiguration {

    /** 构建器。 */
    public static final class Builder {
        public Builder setFontConfig(@Nullable String fontConfig);
        public Builder setFontsDirectory(@Nullable String fontsDirectory);
        public Builder setDefaultFontFamily(@Nullable String defaultFontFamily);
        public Builder setMaximumRenderPixels(int maximumRenderPixels);
        public Builder setMaximumGlyphCount(int maximumGlyphCount);
        public Builder setMaximumBitmapCacheSizeMb(int maximumBitmapCacheSizeMb);
        public LibassConfiguration build();
    }

    @Nullable public String fontConfig();
    @Nullable public String fontsDirectory();
    @Nullable public String defaultFontFamily();
    public int maximumRenderPixels();
    public int maximumGlyphCount();
    public int maximumBitmapCacheSizeMb();
}
```

##### LibassPlaybackSession

```java
/**
 * libass 播放会话，管理 libass 渲染器的完整生命周期。
 *
 * <p>核心职责：
 * <ul>
 *   <li>管理 libass 原生渲染器的初始化和销毁</li>
 *   <li>提供 MediaSource 工厂组件（ExtractorsFactory + SubtitleParserFactory）</li>
 *   <li>创建时钟渲染器</li>
 *   <li>管理预加载 MediaItem</li>
 *   <li>控制字幕位置和缩放</li>
 * </ul>
 *
 * <p>内部持有 {@link AssSession}，通过 {@link TextRenderer.Observer} 接口
 * 接收字幕流事件。
 */
public final class LibassPlaybackSession {

    /**
     * MediaSource 创建所需的组件。
     */
    public static final class MediaComponents {
        public final ExtractorsFactory extractorsFactory;
        public final SubtitleParserFactory subtitleParserFactory;
    }

    public LibassPlaybackSession(LibassConfiguration configuration, boolean enabled);

    /** 返回 libass 是否可用。 */
    public boolean isAvailable();

    /** 设置预加载的 MediaItem。 */
    public void setPreloadMediaItem(@Nullable MediaItem mediaItem);

    /** 创建时钟渲染器。 */
    public Renderer createClockRenderer();

    /**
     * 创建 MediaSource 组件。
     *
     * <p>返回的 {@link MediaComponents} 包含自定义的 ExtractorsFactory
     * （支持 Matroska 内嵌字体提取）和 SubtitleParserFactory。
     */
    public MediaComponents createMediaComponents(
            MediaItem mediaItem, ExtractorsFactory defaultExtractorsFactory);

    /** 设置字幕底部位置比例。 */
    public void setBottomPositionFraction(float fraction);

    /** 设置副字幕底部位置比例。 */
    public void setSecondaryBottomPositionFraction(float fraction);

    /** 设置字体缩放比例。 */
    public void setFontScale(float scale, boolean apply);

    /** 释放资源。 */
    public void close();
}
```

##### LibassSubtitleController

```java
/**
 * libass 字幕控制器，管理主/副字幕轨道选择和显示。
 *
 * <p>职责：
 * <ul>
 *   <li>管理主字幕轨道选择覆盖</li>
 *   <li>管理副字幕轨道选择覆盖</li>
 *   <li>控制副字幕轨道抑制</li>
 *   <li>控制副字幕自动选择开关</li>
 * </ul>
 */
public final class LibassSubtitleController {

    public LibassSubtitleController(
            Player player,
            LibassPlaybackSession playbackSession,
            SecondaryTextTrackSelector.Factory trackSelectorFactory,
            @Nullable SecondaryTextOutput secondaryTextOutput);

    @Nullable
    public TrackSelectionOverride getPrimaryTextTrackSelectionOverride();

    @Nullable
    public TrackSelectionOverride getSecondaryTextTrackSelectionOverride();

    public List<TrackSelectionOverride> getSecondaryTextTrackSelectionOverrides();

    public boolean isSecondaryTextTrackSuppressed();

    public void setSecondaryTextTrackSelectionOverride(
            @Nullable TrackSelectionOverride override);

    public void setSecondaryTextTrackAutoSelectionEnabled(boolean enabled);

    public void close();
}
```

##### LibassFontFile

```java
/**
 * libass 字体文件工具类。
 *
 * <p>提供从字体文件中读取字体族名的能力。
 */
public final class LibassFontFile {

    /**
     * 获取字体文件的字体族名。
     *
     * @param file 字体文件
     * @return 字体族名，如果无法读取则返回空字符串
     */
    public static String getFamilyName(File file);

    private LibassFontFile() {}
}
```

##### SecondaryTextOutput

```java
/**
 * 副字幕输出接口。
 *
 * <p>用于接收副字幕轨道的 Cue 输出。
 */
public final class SecondaryTextOutput {

    public SecondaryTextOutput();

    // 内部实现 TextRenderer.Output 接口，
    // 将副字幕 Cue 转发给注册的回调
}
```

##### SecondaryTextTrackSelector

```java
/**
 * 副字幕轨道选择器。
 *
 * <p>包装现有的 {@link TrackSelector.Factory}，增加副字幕轨道选择能力。
 */
public final class SecondaryTextTrackSelector {

    /**
     * 工厂类，包装现有的 TrackSelector.Factory。
     */
    public static final class Factory implements TrackSelector.Factory {

        public Factory(TrackSelector.Factory delegate);

        @Override
        public TrackSelector createTrackSelector();
    }
}
```

##### Native 层类

```java
/**
 * libass JNI 桥接类。
 *
 * <p>加载 libexo_ass.so 并提供原生方法调用。
 * 参考 webhtv 的 AssNative 实现。
 */
final class AssNative {
    static final int COLOR_SPACE_SDR_RGB = 0;

    static synchronized void ensureLoaded();

    static native long create(String fontConfig, String[] fontNames, byte[][] fonts);
    static native boolean load(long handle, byte[] utf8);
    static native boolean loadHeader(long handle, byte[] utf8);
    static native boolean chunk(long handle, byte[] utf8, long startMs, long durationMs);
    static native boolean setSurface(long handle, Surface surface);
    static native int render(long handle, long timeMs, int width, int height,
                             int storageWidth, int storageHeight, double pixelAspect,
                             int colorSpace, int colorRange, boolean force, long[] stats);
    static native void destroy(long handle);
}
```

### 4.3 ui_libass 模块

#### 4.3.1 模块结构

```
libraries/ui_libass/
├── build.gradle.kts
├── src/
│   └── main/
│       ├── java/
│       │   └── androidx/media3/ui/libass/
│       │       └── LibassPlayerViewController.java
│       └── AndroidManifest.xml
```

#### 4.3.2 build.gradle.kts

```kotlin
plugins {
    id("media3.library")
}

media3Library {
    moduleName = "ui-libass"
    artifactId = "media3-ui-libass"
}

android {
    namespace = "androidx.media3.ui.libass"
    buildFeatures {
        buildConfig = false
    }
}

dependencies {
    api(project(":lib-exoplayer-libass"))
    api(project(":lib-ui"))
    implementation(libs.androidx.annotation)
}
```

#### 4.3.3 LibassPlayerViewController

```java
/**
 * libass 播放器视图控制器。
 *
 * <p>负责将 libass 字幕渲染绑定到 {@link PlayerView}，
 * 支持自定义样式、字体族和副字幕视图配置。
 *
 * <p>内部创建 overlay {@link SurfaceView} 用于 libass 渲染，
 * 并在 libass 活跃时隐藏原始 {@link SubtitleView}。
 */
public final class LibassPlayerViewController {

    public LibassPlayerViewController(
            Player player,
            LibassPlaybackSession playbackSession,
            LibassSubtitleController subtitleController);

    /** 绑定到 PlayerView。 */
    public void bind(PlayerView playerView);

    /**
     * 设置样式覆盖。
     *
     * @param styleOverride 字幕样式，null 使用默认
     * @param fontFamily 字体族名，null 使用默认
     */
    public void setStyleOverride(
            @Nullable CaptionStyleCompat styleOverride,
            @Nullable String fontFamily);

    /**
     * 设置副字幕视图配置器。
     *
     * @param configurator 配置回调
     */
    public void setSecondarySubtitleViewConfigurator(
            @Nullable Function<SubtitleView, Void> configurator);

    /** 释放资源。 */
    public void close();
}
```

### 4.4 Native 层设计

#### 4.4.1 libexo_ass.so 构建

参考 webhtv 的 `third_party/exo-ass-native/` 实现，构建独立的 JNI 桥接库。

**依赖版本锁定**（`exo-ass-lock.json`）：

| 依赖 | 版本 | 来源 |
|------|------|------|
| libass | git-89cc0f4e | github.com/libass/libass |
| freetype2 | 2.14.3 | gitlab.freedesktop.org/freetype/freetype |
| fribidi | 1.0.16 | github.com/fribidi/fribidi |
| harfbuzz | 14.2.1 | github.com/harfbuzz/harfbuzz |
| fontconfig | 2.18.2 | gitlab.freedesktop.org/fontconfig/fontconfig |
| libxml2 | 2.15.3 | gitlab.gnome.org/GNOME/libxml2 |

**构建目标**：

| 参数 | 值 |
|------|-----|
| NDK | 29.0.14206865（r29） |
| API | 24 |
| ABI | arm64-v8a、armeabi-v7a |
| STL | c++_static |
| page size | 16384 |

**链接方式**：

```cmake
target_link_libraries(exo_ass PRIVATE
    -Wl,--start-group
    "${ASS_PREFIX}/lib/libass.a"
    "${ASS_PREFIX}/lib/libharfbuzz.a"
    "${ASS_PREFIX}/lib/libfribidi.a"
    "${ASS_PREFIX}/lib/libfontconfig.a"
    "${ASS_PREFIX}/lib/libfreetype.a"
    "${ASS_PREFIX}/lib/libxml2.a"
    -Wl,--end-group
    android log EGL GLESv2 m)
```

#### 4.4.2 JNI 导出函数

| 函数 | 说明 |
|------|------|
| `create` | 初始化 libass，加载字体，创建 ASS_Library/ASS_Renderer |
| `load` | 加载完整 ASS 脚本 |
| `loadHeader` | 加载 ASS 头（packetized/SSA 模式） |
| `chunk` | 推送 SSA 数据包 |
| `setSurface` | 绑定 EGL/OpenGL ES2 渲染 surface |
| `render` | 渲染字幕帧（含 GL 纹理上传） |
| `destroy` | 清理资源 |

#### 4.4.3 预编译产物放置

```
libraries/exoplayer_libass/src/main/jniLibs/
├── arm64-v8a/
│   └── libexo_ass.so
└── armeabi-v7a/
    └── libexo_ass.so
```

---

## 5. 模块注册

### 5.1 Media3Modules.kt 更新

在 `build-logic-settings/src/main/kotlin/androidx/media3/buildlogic/Media3Modules.kt` 中注册新模块：

```kotlin
// 新增模块注册
"exoplayer-libass" to "media3-exoplayer-libass",
"ui-libass" to "media3-ui-libass",
```

### 5.2 settings.gradle.kts 更新

在 `settings.gradle.kts` 中添加模块包含：

```kotlin
include(":lib-exoplayer-libass")
project(":lib-exoplayer-libass").projectDir = file("libraries/exoplayer_libass")

include(":lib-ui-libass")
project(":lib-ui-libass").projectDir = file("libraries/ui_libass")
```

### 5.3 ui 模块依赖更新

在 `libraries/ui/build.gradle.kts` 中添加：

```kotlin
dependencies {
    // 现有依赖...
    api(project(":lib-ui-libass"))
}
```

---

## 6. 构建脚本

### 6.1 Native 构建脚本

创建 `scripts/build_exo_ass_native.py`，参考 webhtv 的同名脚本：

```python
#!/usr/bin/env python3
"""
从锁定的源码构建 libexo_ass.so。

流程：
1. 读取 exo-ass-lock.json 获取源码 commit/sha256
2. 用 Meson 编译各依赖为静态库
3. 用 CMake 编译 exo_ass.cpp → libexo_ass.so
4. 生成 build-provenance.json 和 MANIFEST.sha256
"""
```

### 6.2 Media3 Observer 补丁脚本

创建 `scripts/build_media3_ass_observer.py`，参考 webhtv 的同名脚本：

```python
#!/usr/bin/env python3
"""
仅重新编译 TextRenderer 相关类，保持其他类字节不变。

流程：
1. 从已提交的 Media3 AAR 中提取 TextRenderer.java
2. 应用 media3-exo-ass-observer.patch
3. 仅重新编译 TextRenderer.java
4. 更新 AAR、sources.jar、module 和 checksums
"""
```

### 6.3 完整构建流程

```bash
# 1. 构建 native 库
python3 scripts/build_exo_ass_native.py --install

# 2. 构建 Media3（含 Observer 补丁）
scripts/build_media_deps.sh

# 3. 或者仅更新 Observer 补丁到已有 AAR
python3 scripts/build_media3_ass_observer.py --install

# 4. 构建所有模块的 Release AAR
./gradlew assembleRelease
```

---

## 7. API 合同完整性

### 7.1 TV 项目调用方式与模块实现对照

| TV 调用 | 实现类 | 实现位置 |
|---------|-------|---------|
| `new LibassConfiguration.Builder().setFontConfig(...).build()` | `LibassConfiguration.Builder` | exoplayer_libass |
| `new LibassPlaybackSession(config, enabled)` | `LibassPlaybackSession` | exoplayer_libass |
| `libassPlaybackSession.isAvailable()` | `LibassPlaybackSession.isAvailable()` | exoplayer_libass |
| `libassPlaybackSession.setPreloadMediaItem(item)` | `LibassPlaybackSession.setPreloadMediaItem()` | exoplayer_libass |
| `libassPlaybackSession.createClockRenderer()` | `LibassPlaybackSession.createClockRenderer()` | exoplayer_libass |
| `libassPlaybackSession.createMediaComponents(item, factory)` | `LibassPlaybackSession.createMediaComponents()` | exoplayer_libass |
| `libassPlaybackSession.setBottomPositionFraction(f)` | `LibassPlaybackSession.setBottomPositionFraction()` | exoplayer_libass |
| `libassPlaybackSession.setSecondaryBottomPositionFraction(f)` | `LibassPlaybackSession.setSecondaryBottomPositionFraction()` | exoplayer_libass |
| `libassPlaybackSession.setFontScale(f, b)` | `LibassPlaybackSession.setFontScale()` | exoplayer_libass |
| `libassPlaybackSession.close()` | `LibassPlaybackSession.close()` | exoplayer_libass |
| `components.extractorsFactory` | `MediaComponents.extractorsFactory` | exoplayer_libass |
| `components.subtitleParserFactory` | `MediaComponents.subtitleParserFactory` | exoplayer_libass |
| `new LibassSubtitleController(player, session, factory, output)` | `LibassSubtitleController` | exoplayer_libass |
| `controller.getPrimaryTextTrackSelectionOverride()` | `LibassSubtitleController` | exoplayer_libass |
| `controller.getSecondaryTextTrackSelectionOverride()` | `LibassSubtitleController` | exoplayer_libass |
| `controller.getSecondaryTextTrackSelectionOverrides()` | `LibassSubtitleController` | exoplayer_libass |
| `controller.isSecondaryTextTrackSuppressed()` | `LibassSubtitleController` | exoplayer_libass |
| `controller.setSecondaryTextTrackSelectionOverride(override)` | `LibassSubtitleController` | exoplayer_libass |
| `controller.setSecondaryTextTrackAutoSelectionEnabled(b)` | `LibassSubtitleController` | exoplayer_libass |
| `controller.close()` | `LibassSubtitleController.close()` | exoplayer_libass |
| `new LibassPlayerViewController(player, session, controller)` | `LibassPlayerViewController` | ui_libass |
| `viewController.bind(playerView)` | `LibassPlayerViewController.bind()` | ui_libass |
| `viewController.setStyleOverride(style, font)` | `LibassPlayerViewController.setStyleOverride()` | ui_libass |
| `viewController.setSecondarySubtitleViewConfigurator(fn)` | `LibassPlayerViewController` | ui_libass |
| `viewController.close()` | `LibassPlayerViewController.close()` | ui_libass |
| `new SecondaryTextOutput()` | `SecondaryTextOutput` | exoplayer_libass |
| `new SecondaryTextTrackSelector.Factory(delegate)` | `SecondaryTextTrackSelector.Factory` | exoplayer_libass |
| `LibassFontFile.getFamilyName(file)` | `LibassFontFile.getFamilyName()` | exoplayer_libass |
| `LibassNative` (proguard) | `LibassNative` | exoplayer_libass |
| `LibassFrame` (proguard) | `LibassFrame` | exoplayer_libass |
| `LibassImage` (proguard) | `LibassImage` | exoplayer_libass |

### 7.2 总计

| 统计项 | 数量 |
|--------|------|
| 需实现的类 | 13 个 |
| 需实现的接口 | 2 个（TextRenderer.Observer, TrackSelector.Factory） |
| 需实现的公开方法 | 约 30 个 |
| 需实现的内部类 | 3 个（MediaComponents, Builder, Stream） |
| Native JNI 函数 | 7 个 |

---

## 8. 文件清单

### 8.1 新增文件

| 文件路径 | 说明 |
|---------|------|
| `libraries/exoplayer_libass/build.gradle.kts` | 模块构建配置 |
| `libraries/exoplayer_libass/src/main/AndroidManifest.xml` | 模块清单 |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/libass/LibassConfiguration.java` | 配置类 |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/libass/LibassPlaybackSession.java` | 播放会话 |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/libass/LibassSubtitleController.java` | 字幕控制器 |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/libass/LibassFontFile.java` | 字体文件工具 |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/libass/LibassNative.java` | Native 封装（proguard 兼容） |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/libass/LibassFrame.java` | 帧数据（proguard 兼容） |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/libass/LibassImage.java` | 图像数据（proguard 兼容） |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/libass/AssNative.java` | JNI 桥接声明 |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/libass/AssSession.java` | 核心 ASS 会话 |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/libass/AssVideoPolicy.java` | 视频色彩策略 |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/libass/AssInput.java` | ASS 输入处理 |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/libass/AssFontSet.java` | 字体集合管理 |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/libass/AssFonts.java` | 系统字体配置 |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/libass/AssPacketInput.java` | Matroska SSA 包处理 |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/libass/AssFontMatroskaExtractor.java` | Matroska 字体提取 |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/text/SecondaryTextOutput.java` | 副字幕输出 |
| `libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/trackselection/SecondaryTextTrackSelector.java` | 副字幕轨道选择器 |
| `libraries/exoplayer_libass/src/main/jniLibs/arm64-v8a/libexo_ass.so` | JNI 库（参考产物派生） |
| `libraries/exoplayer_libass/src/main/jniLibs/armeabi-v7a/libexo_ass.so` | JNI 库（源码交叉编译） |
| `libraries/ui_libass/build.gradle.kts` | UI 模块构建配置 |
| `libraries/ui_libass/src/main/AndroidManifest.xml` | UI 模块清单 |
| `libraries/ui_libass/src/main/java/androidx/media3/ui/libass/LibassPlayerViewController.java` | 视图控制器 |
| `third_party/exo-ass-native/CMakeLists.txt` | CMake 构建脚本 |
| `third_party/exo-ass-native/exo_ass.cpp` | JNI 桥接实现 |
| `third_party/exo-ass-native/mask_copy.h` | mask 拷贝辅助 |
| `third_party/exo-ass-lock.json` | Native 依赖版本锁定 |
| `third_party/patches/media3-exo-ass-observer.patch` | TextRenderer Observer 补丁 |
| `scripts/build_exo_ass_native.py` | Native 构建脚本 |
| `scripts/build_media3_ass_observer.py` | Observer 补丁应用脚本 |

### 8.2 修改文件

| 文件路径 | 修改内容 |
|---------|---------|
| `build-logic-settings/.../Media3Modules.kt` | 注册 `exoplayer-libass` 和 `ui-libass` 模块 |
| `settings.gradle.kts` | 添加 `include` 语句 |
| `libraries/ui/build.gradle.kts` | 添加 `api(project(":lib-ui-libass"))` 依赖 |
| `libraries/exoplayer/src/main/java/.../TextRenderer.java` | 应用 Observer 补丁 |

---

## 9. 构建与验证

### 9.1 环境要求

| 工具 | 版本 | 说明 |
|------|------|------|
| JDK | 21 | 编译 Media3 |
| Android SDK | compileSdk 37 | API 37 平台 |
| Android NDK | 29.0.14206865 | Native 构建 |
| CMake | 3.22.1+ | JNI 库构建 |
| Meson | 最新 | 依赖库构建 |
| Ninja | 最新 | 构建系统 |
| Python | 3.10+ | 构建脚本 |

### 9.2 构建步骤

```bash
# 1. 克隆并切换分支
git clone https://github.com/FongMi/media.git
cd media
git checkout release-1.11.0-fongmi-libass

# 2. 构建 native 库（可选，仓库已包含预编译产物）
python3 scripts/build_exo_ass_native.py --install

# 3. 构建所有模块
./gradlew assembleRelease

# 4. 收集 AAR
# 产物在 libraries/*/buildout/outputs/aar/ 下
```

### 9.3 验证清单

| 验证项 | 验证方法 | 预期结果 |
|--------|---------|---------|
| 模块编译 | `./gradlew :lib-exoplayer-libass:assembleRelease` | 编译成功 |
| UI 模块编译 | `./gradlew :lib-ui-libass:assembleRelease` | 编译成功 |
| AAR 产物 | 检查 `buildout/outputs/aar/` | 包含 `lib-exoplayer-libass-release.aar` 和 `lib-ui-libass-release.aar` |
| Native 库 | 检查 AAR 中的 `jniLibs/` | 包含 `arm64-v8a/libexo_ass.so` 与 `armeabi-v7a/libexo_ass.so` |
| Observer 补丁 | 反编译 `media3-exoplayer` AAR | `TextRenderer$Observer.class` 和 `TextRenderer$Stream.class` 存在 |
| TV 项目编译 | 将 AAR 放入 TV 的 `app/libs/` 后编译 | 65 个 libass 相关错误全部消除 |

---

## 10. 风险与注意事项

### 10.1 技术风险

| 风险 | 影响 | 缓解措施 |
|------|------|---------|
| TextRenderer 补丁与上游冲突 | 升级 Media3 版本时需要重新适配补丁 | 补丁仅添加新接口，不修改现有行为 |
| ~~Native 库仅支持 arm64-v8a~~ | 已解决：`armeabi-v7a` 已随 AAR 提供 | 32 位设备走同一渲染路径；`LibassNative` 只按加载结果判定，不再按位数门禁 |
| libass 渲染性能 | 低端设备可能出现渲染延迟 | 参考 webhtv 的性能监控和自动降级机制 |
| ProGuard 混淆 | libass 相关类被混淆导致运行时错误 | 在 TV 项目的 proguard-rules 中保留相关类 |

### 10.2 兼容性

| 项目 | 兼容性 |
|------|--------|
| ExoPlayer 引擎 | 完整支持（libass 字幕渲染） |
| MPV 引擎 | 不受影响（MPV 自带 libass） |
| 普通字幕 | 不受影响（Observer 为可选 side-channel） |
| Android 版本 | minSdk 24（API 24） |
| ABI | arm64-v8a、armeabi-v7a |

### 10.3 许可证

| 依赖 | 许可证 |
|------|--------|
| libass | ISC License |
| freetype2 | FTL / GPL v2 |
| fribidi | LGPL v2.1+ |
| harfbuzz | MIT |
| fontconfig | MIT |
| libxml2 | MIT |

所有依赖许可证均兼容 Android 应用分发。
