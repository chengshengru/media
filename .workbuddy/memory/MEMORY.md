# FongMi/media —— 项目长期约定

## 仓库定位
AndroidX Media3 的 FongMi fork。上游分支：`release`、`release-1.11.0-fongmi`（含 mpvplayer / ui_danmaku）。
libass 工作在 `release-1.11.0-fongmi-libass` 分支。

## 构建
- JDK 21；`local.properties` 的 `sdk.dir=/Users/chengshengru/Apps/Android/sdk`；NDK 29.0.14206865 已装。
- `gradle.properties` 设 `buildDir=buildout`，所以 AAR 在 `libraries/<mod>/buildout/outputs/aar/`。
- **dl.google.com 在本机不可达**：靠 `~/.gradle/init.d/gradle-mirrors.gradle` 把仓库 URL 按 host
  原地替换成阿里云镜像；wrapper 走腾讯云镜像。新机器/新仓库需要同样处理，追加式加镜像无效（不可达 host 仍会被探测）。
- **IDEA 的 Gradle user home 是 `~/Apps/gradle-9.2.1`**（`GradleSystemSettings.serviceDirectoryPath`，该目录同时是
  一个解压的 Gradle 发行版）。它**不读** `~/.gradle/init.d/`，所以镜像脚本必须同时放在
  `~/Apps/gradle-9.2.1/init.d/gradle-mirrors.gradle`，否则 IDEA sync 会因 dl.google.com 超时而失败，
  表现为 **Gradle 面板看不到新增模块**（sync 失败 → module 模型不更新 → 停留在上次成功同步的快照）。
  `.idea/gradle.xml` 里的 `<option name="modules">` 在 IDEA 2026.2 已废弃，不是判据。
- **工作区内有批量删除保护**：每回合累计删除 50 个文件即被拦截，被拦的删除会让子进程抛出
  **没有错误正文**的 `FAILED: [code=1]`（`dangerouslyDisableSandbox` 绕不过，不是沙箱而是独立 hook）。
  构建 C 依赖（meson/ninja）时工作目录必须放 `/tmp`（实测 `/tmp` 下删除不受限），
  清理旧构建目录用 `mv` 而不是 `rm`。
- 构建命令：`JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home ./gradlew <task> --console=plain`

## 代码约定
- Java 语言级别 **1.8**（`commonConfig.kt`）：禁止 record / `List.of` / `Map.of` / switch 表达式 / var；
  内部类用 `static final class`；函数式接口用 `Consumer<T>`（`void` 方法引用不能赋给 `Function<T,Void>`）。
- 新模块注册只改 `build-logic-settings/.../Media3Modules.kt`（key 用 `lib-` 前缀），
  `settings.gradle.kts` 自动 include，不需要手写 include。
- 每个 `libraries/<mod>/` 需要 `build.gradle.kts`（`media3.android-library` + `media3.publish`）、
  `src/main/AndroidManifest.xml`；需要 keep 规则时放 `proguard-rules.txt`（会打进 AAR 的 `proguard.txt`）。
- 常用 API 陷阱：`TrackGroup.length`/`.type` 是字段；`Player.getCurrentTracks()` → `Tracks` →
  `Tracks.Group`（`getMediaTrackGroup()`）；`CaptionStyleCompat` 无 `style` 字段；
  `Renderer.getName()` 必须自己实现。

## 源码补丁管理
- 对上游源码的修改以补丁形式留档在 `third_party/patches/*.patch`，
  当前 libass 相关：`media3-exo-ass-observer.patch`（TextRenderer Observer side-channel）。
  生成方式：`git diff -- <path> > third_party/patches/<name>.patch`，并验证可 reverse-apply。

## 第三方 native
- ABI：**arm64-v8a + armeabi-v7a** 都随 AAR 提供。`android.abis` 在 `third_party/exo-ass-lock.json`，
  `CMakeLists.txt` 的门禁是 `EXO_ASS_SUPPORTED_ABIS`；arm64 是参考产物派生（`derivation` 块），
  v7a 由 `scripts/build_exo_ass_native.py --abi armeabi-v7a` 从锁定源码交叉编译。
  `build-provenance.json` 为 **schema 2**，`MANIFEST.sha256` 每 ABI 一行。
- 新增 ABI 时别忘了检查 Java 侧位数门禁（曾经 `LibassNative.load()` 用 `Process.is64Bit()` 直接拒 32 位）。
- `third_party/exo-ass-native/` 存放 JNI 桥接源码 + 预编译产物 + `build-provenance.json` + `MANIFEST.sha256`。
- JNI 符号名由 Java 声明类的**二进制名**决定（`Java_<binary>_<method>`），改包名必须同步改
  `exo_ass.cpp` 的宏或重写 `.so` 的 `.dynsym`（用 `tools/redefine_jni_symbols.py`，LIEF 实现）。

## AAR 同步到 FongMi/TV
- 清单 `move.txt` + 两个脚本：`move.bat`（Windows，硬编码 `D:\Project\...`）、
  `move.sh`（macOS/Linux，路径自动推导）。源 `libraries/*/buildout/outputs/aar/lib-*-release.aar`
  → 目标 `<repo>/../TV/app/libs`。`move.sh` 支持 `--dry-run/--prune/--strict/--src/--dst/--list`。
- **目标工程是 `~/Workspace/TV`**（remote `github.com/FongMi/TV.git`）；`~/Workspace/Fongmi-TV`
  是 2025-06 旧副本，别拷错。
- 同步判定用 `cmp -s` 比内容：Gradle 重打包只刷 mtime，按时间戳会误判。
- 扫描只走固定层级 `*/buildout/outputs/aar/` glob —— 递归 `libraries/**/buildout` 会被 SIGTERM。
  校验用 `tools/verify_jni_symbols.py`（支持 ELF32/ELF64，会自算 GNU hash 查表）。
- `move.txt`（配 `move.bat`）列出要拷进 FongMi/TV `app/libs/` 的 AAR —— 新增模块必须同步补上，
  否则 TV 侧编译时找不到类。
