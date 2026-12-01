# FfmpegMotionInterpolationController 还原报告

| 项目 | 内容 |
| --- | --- |
| 作者 | Shiro |
| 来源 APK | FongMi TV `mobile-arm64_v8a.apk` 5.9.0（versionCode 590，包名 `com.fongmi.android.tv`） |
| APK SHA-256 | `93a7924a5d1c58333e620e24d2925a92d36540f642392a6612e15ba631b53f40`（与发布页一致） |
| 分析工具 | REA 7.0.0 + jadx-headless-mcp 0.8.0（引擎摘要 `4b9a01c2…2372`） |
| 执行方式 | Skill `rea-apk-media-extract` 标准流程 |
| 还原范围 | 主类 + 4 个内部类，共 **19 个方法全部反编译成功** |

## 1. 产物清单

```text
media3-ffmpeg-5.9.0/
  RESTORE_REPORT.md
  mapping.tsv                 # 19 个方法的 DEX 描述符/表示形式/状态
  references.json             # 主类静态引用（8 个使用节点）
  Controller/                 # 主类：_class.json + 9 个方法源码
  AnonymousClass1/            # 播放器回调匿名类：3 个方法
  FormatSupport/              # 枚举：能力支持状态
  OutputState/                # 枚举：输出状态机
  Update/                     # 一次帧率切换的上下文
```

## 2. 完整性自检

- 19/19 方法 `source_status=complete`、`body_status=available`，无空结果、无失败 JSON；
- 每个类的方法数与 `methods.tsv`、`.java` 文件数一致（主类 9、AnonymousClass1 3、FormatSupport 3、OutputState 3、Update 1）；
- **4 个方法回退为 smali**（属正常现象，Java 体未生成，指令仍完整）：
  - `Controller.a()`、`AnonymousClass1.<init>`、`FormatSupport.<clinit>`、`OutputState.<clinit>`；
- 静态引用 `coverage: complete`，8 个使用节点（见第 6 节）。

## 3. 类结构还原

```java
public final class FfmpegMotionInterpolationController {
    // 字段（混淆名 → 推断含义）
    oy0 a;                       // ExoPlayer 实例（混淆接口）
    Handler b;                   // 播放器应用线程 Handler
    ArrayList c;                 // 支持插帧的 FfmpegMotionVideoRenderer 列表
    ArrayList d;                 // 进行中的 Update 列表
    ArrayList e;                 // 状态变更监听器（Runnable）
    q5 f;                        // Player.Listener 回调（匿名类 AnonymousClass1）
    p51 g;                       // 当前视频 Format（轨道）
    z13 h;                       // 进行中的能力查询任务（可取消）
    FormatSupport i;             // 当前支持状态
    int j;                       // 代次计数（用于丢弃过期回调）
    boolean k, l;                // 播放/输出状态标记
    int m;                       // 渲染器 cadence 配置（各渲染器必须一致）
    boolean n;                   // released 标记
}
```

构造器关键行为（`Controller/_init__0.java`）：

- 校验当前线程与播放器 Looper 一致，播放器未释放；
- 遍历播放器全部 renderer，收集 `L1` 为真的 `FfmpegMotionVideoRenderer`；
- 取首个渲染器的 cadence 配置，并断言其余渲染器一致（"Renderer cadence settings disagree"）；
- 注册 `Player.Listener`：播放状态/轨道变化时刷新支持状态并通知监听器，释放时回调 `e()`。

## 4. 语义映射（混淆名 ↔ 推断语义）

| 混淆签名 | DEX 描述符 | 推断语义 | 依据 |
| --- | --- | --- | --- |
| `<init>(oy0)` | `(Loy0;)V` | 构造器，绑定 ExoPlayer | TV 源码 `new FfmpegMotionInterpolationController(player)` |
| `a()` | `()L…$FormatSupport;` | 查询当前格式支持状态 | 返回 `FormatSupport`，不支持时返回 `UNSUPPORTED` |
| `b()` | `()Leg4;` | 取当前 motion backend/sink | 从视频 renderer 取 `g()` |
| `c()` | `()Z` | 是否可用（未释放、有渲染器、后端支持） | `FfmpegMotionVideoBackend.B()` 能力检查 |
| `d()` | `()V` | 通知全部监听器 | 遍历 `ArrayList e` 执行 `Runnable.run()` |
| `e()` | `()V` | release：取消任务、清理监听与 Update | 置 `n=true`，注销 Listener，取消全部 Update |
| `f(int)` | `(I)Lmv1;` | **setTargetFps**（0=关闭，上限 240），返回 `ListenableFuture` | TV 源码 `exo.setTargetFps(fps)` 返回 Future |
| `g(boolean)` | `(Z)V` | 轨道变化后异步重查支持状态 | 通过 `Player` 消息查询 renderer 支持度 |
| `h()` | `()V` | 断言处于应用 Looper 线程 | `Looper.myLooper()==b.getLooper()` |

### 枚举常量已从 smali 完整还原

`FormatSupport`（字段名混淆为 c/g/h）：

```java
enum FormatSupport { UNKNOWN, UNSUPPORTED, SUPPORTED }
```

`OutputState`（字段名混淆为 c/g/h/i）：

```java
enum OutputState { OFF, SWITCHING, ACTIVE, INACTIVE }
```

`Update`：一次切换的上下文，字段含目标 fps（`int a`）、后端可用标记（`boolean b`）、结果 Future（`c`）、关联任务（`d`）、已派发标记（`e`）。

## 5. 已知失真点（移植前必须人工复核）

- `Controller/f_0.java` 中 `handleMessage(FileTime.NANO100_TO_MILLI, …)` 为 JADX 常量误关联：DEX 里是 int 常量，被错误显示为 `java.io.FileTime` 字段，真实语义是**发给 renderer 的消息 what**（设置目标帧率）。
- 大量类型名为 R8 混淆名（`oy0`/`la3`/`eg4`/`mv1`/`z13` 等），需对照 media3 源码逐个还原为 `ExoPlayer`/`Renderer`/`ListenableFuture` 等。
- 匿名回调与 Lambda 被展开为 `androidx.media3.decoder.ffmpeg.a/b/c/d` 等合成类，未包含在本次范围内；如需完整行为，应继续用本 Skill 导出这些类。
- 反编译代码是派生表示，不等于上游原始源码。

## 6. 调用方（静态引用，8 个节点）

```text
androidx.media3.decoder.ffmpeg.c      # 包内：f() 的 Future 回调
androidx.media3.decoder.ffmpeg.d      # 包内：f() 的结果回投 Runnable
defpackage.ez0 / ji2 / k7 / mh2 / qg4 / rx0   # 混淆后的应用/框架类
```

应用侧调用类在 Release 包中同样被混淆，无法直接对回 `ExoPlayerSession` 等原始名；与 `FongMi/TV` 源码的对应关系需通过方法签名比对完成。

## 7. 使用建议

1. 直接阅读 `Controller/*.java` 理解控制流；smali 回退的 4 个方法语义已在第 3/4 节给出。
2. 若要把该类移植回 media3 源码，先按第 4 节映射重命名方法/字段，再处理第 5 节失真点。
3. 扩大还原范围时，对本包执行 Skill 的批量流程（`PKG=androidx.media3.decoder.ffmpeg`），并补导 `FfmpegMotionVideoRenderer`、`FfmpegMotionVideoBackend` 及合成类 `a/b/c/d`。
