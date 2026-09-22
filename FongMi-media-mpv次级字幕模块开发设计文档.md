# FongMi/media —— mpv 引擎次级字幕（Secondary Subtitle）模块开发设计文档

> 目标仓库：`/Users/chengshengru/Workspace/media`，分支 `release-1.11.0-fongmi-libass`
> 消费方：`/Users/chengshengru/Workspace/TV`，分支 `fm/fongmi`
> 版本：v1.0

---

## 1. 背景

FongMi/TV 侧的提交 `b9455fb1b Integrate libass and advanced subtitle controls` 引入了"双字幕/次级字幕"
能力，并把它抽象为 `PlayerEngine` 的两个默认方法：

```java
// TV: app/src/main/java/com/fongmi/android/tv/player/engine/PlayerEngine.java
default SecondarySubtitleState getSecondarySubtitleState() { return SecondarySubtitleState.EMPTY; }
default void setSecondarySubtitleSelection(@Nullable TrackSelectionOverride selection) { }

record SecondarySubtitleState(
    @Nullable TrackSelectionOverride primarySelection,
    @Nullable TrackSelectionOverride explicitSelection,
    List<TrackSelectionOverride> secondaryCandidates,
    boolean secondaryPromotedToPrimary) { ... }
```

两个引擎各自实现该契约：

| 引擎 | 实现类 | 依赖的 media 模块 | 编译状态 |
|------|--------|------------------|----------|
| Exo | `ExoSubtitleController` → `LibassSubtitleController` | `lib-exoplayer-libass` | ✅ 通过 |
| mpv | `MpvPlayerEngine` → `MpvPlayer` | `lib-mpvplayer` | ❌ **10 个错误** |

`ExoSubtitleController` 调用的 `getPrimaryTextTrackSelectionOverride()` 等方法**真实存在于
`LibassSubtitleController`**（本仓库 `libraries/exoplayer_libass`），所以 Exo 侧编译通过。
而 mpv 侧把**同一套方法名原样写在了 `MpvPlayer` 上**，但 `mpvplayer` 模块从未提供这些 API ——
`git log --all -S "getSecondaryTextTrackSelectionOverride"` 全历史无记录，
反编译 `lib-mpvplayer-release.aar` 的 `classes.jar` 亦确认 `MpvPlayer` 方法表里没有。

**结论：这不是"漏同步 AAR"，而是 media 侧能力缺口。** 本设计文档即为补齐该缺口的实现方案。

---

## 2. 错误逐条定位（TV 侧 10 个错误）

### 2.1 方法借错宿主类（7 个）

| TV 调用的方法 | 真实宿主 | `MpvPlayer` 现状 |
|---|---|---|
| `getPrimaryTextTrackSelectionOverride()` | `LibassSubtitleController:96` | ✗ 无 |
| `getSecondaryTextTrackSelectionOverride()` | `LibassSubtitleController:107` | ✗ 无 |
| `getSecondaryTextTrackSelectionOverrides()` | `LibassSubtitleController:117` | ✗ 无 |
| `isSecondaryTextTrackSuppressed()` | `LibassSubtitleController:137` | ✗ 无 |
| `setSecondaryTextTrackSelectionOverride(TrackSelectionOverride)` | `LibassSubtitleController:146` | ✗ 无 |
| `setSecondaryTextTrackAutoSelectionEnabled(boolean)` | `LibassSubtitleController:161` | ✗ 无 |
| `resetSecondaryTextTrackSelection()` | **无任何宿主**（libass 侧亦无此名） | ✗ 无 |

### 2.2 Builder 形状不匹配（3 个）

TV 侧 `MpvUtil.buildSubtitleOptions()` 写的是**拆分式** setter：

```java
builder.setSecondarySubtitlePosition(SubtitleSetting.getSecondaryPosition()); // ✗
builder.setSecondaryAssStyleOverride(true);                                  // ✗
builder.setFontFamily(fontFamily).setFontsDirectory(dir);                    // ✗
```

而 `MpvSubtitleOptions.Builder` 实际是**合并式 + 无字体 API**：

```java
public Builder setSecondarySubtitle(int trackId, double position, boolean overrideAssStyles) // :197
```

### 2.3 语义缺陷（非编译错误，但会导致行为异常）

`SecondarySubtitleState` 第 4 个参数语义是 `secondaryPromotedToPrimary`（"次级提升为主字幕"），
TV 侧两个引擎都传了 `isSecondaryTextTrackSuppressed()`（"次级被抑制"）——**语义相反**。
本设计在 media 侧按"抑制"语义实现 `isSecondaryTextTrackSuppressed()`（与 libass 侧一致），
TV 侧第 4 个实参的正确性不在本次改动范围内，**需要 TV 侧单独确认**。

---

## 3. 目标与非目标

**目标**

1. `lib-mpvplayer` 提供与 `LibassSubtitleController` **同名同义**的次级字幕 API，使 TV 侧 `MpvPlayerEngine` 无需改动即可编译并通过。
2. `MpvSubtitleOptions.Builder` 提供 TV 侧需要的拆分式 setter（位置 / ASS 覆盖 / 字体族 / 字体目录）。
3. mpv 引擎的次级字幕后端使用 **mpv 原生 `secondary-sid`**，功能与 Exo 侧对等（自动 / 关闭 / 手动指定轨道）。

**非目标**

- 不修改 TV 侧任何代码。
- 不改动 media3 上游 `exoplayer` / `common` 源码（无 `third_party/patches` 新增）。
- 不复刻 libass 侧的 `SecondaryTextOutput` side-channel（那是 Exo 渲染管线专有机制，mpv 由 libmpv 自行渲染第二条字幕）。

---

## 4. 契约映射总表

| TV 期望（`MpvPlayer` 上） | 本设计实现 | mpv 后端落点 |
|---|---|---|
| `getPrimaryTextTrackSelectionOverride()` | 从 `TrackSelectionParameters.overrides` 取首个 TEXT override；否则取 `Tracks` 中首个 text group | 只读（`sid` 的媒体层视图） |
| `getSecondaryTextTrackSelectionOverride()` | 返回内部 `explicitOverride` | 只读 |
| `getSecondaryTextTrackSelectionOverrides()` | `Tracks` 中所有 text group 转 override，排除 primary group，按 group id 排序 | 只读 |
| `isSecondaryTextTrackSuppressed()` | `!autoSelectionEnabled && explicitOverride == null` | 只读 |
| `setSecondaryTextTrackSelectionOverride(override)` | 存 `explicitOverride` 并应用 | `secondary-sid = <mpv track id>` / `auto` / `no` |
| `resetSecondaryTextTrackSelection()` | 清 `explicitOverride`、`autoSelectionEnabled=false` | `secondary-sid = no` |
| `setSecondaryTextTrackAutoSelectionEnabled(enabled)` | 按 enabled + explicit 组合应用 | `secondary-sid = auto` / `no` / `<id>` |
| `MpvSubtitleOptions.Builder.setSecondarySubtitlePosition(double)` | 单设位置，置 `secondaryPositionSet` | `secondary-sub-pos` |
| `MpvSubtitleOptions.Builder.setSecondaryAssStyleOverride(boolean)` | 单设 ASS 覆盖，置 `secondaryAssOverrideSet` | `secondary-sub-ass-override` = `force`/`scale` |
| `MpvSubtitleOptions.Builder.setFontFamily(String)` | 新增字段 | `sub-font` |
| `MpvSubtitleOptions.Builder.setFontsDirectory(String)` | 新增字段 | `sub-fonts-dir` |

### 4.1 状态映射（模式 ↔ mpv option 值）

TV 侧 `SubtitleSetting` 与 mpv `secondary-sid` 的对应：

| TV 模式常量 | 值 | TV 调用 | mpv `secondary-sid` |
|---|---|---|---|
| `SECONDARY_MODE_DEFAULT` | -3 | `resetSecondaryTextTrackSelection()` | `no` |
| `SECONDARY_MODE_OFF` | -2 | `setSecondaryTextTrackAutoSelectionEnabled(false)` | `no` |
| `SECONDARY_MODE_AUTO` | -1 | `setSecondaryTextTrackAutoSelectionEnabled(true)` | `auto` |
| 手动选轨（UI） | — | `setSecondaryTextTrackSelectionOverride(ov)` | `<mpv track id>` |

与 `MpvSubtitleOptions` 既有常量对齐：`SECONDARY_TRACK_OFF = -2` → `no`，
`SECONDARY_TRACK_AUTO = -1` → `auto`，其余为 mpv track id。

### 4.2 轨道 ID 映射链路（关键复用点）

mpv 侧**每条轨道是独立的 `Tracks.Group`**（`MpvTrackMapper.addTrackGroup`），
且 `TrackGroup` 内 `Format.id` 就是 mpv 的 track id 字符串：

```
TrackSelectionOverride
  → override.mediaTrackGroup.getFormat(override.trackIndices.get(0)).id   // "3"
  → MpvTrackMapper.parseTrackId(format.id)                                // 3
  → properties.setStringOptionOrProperty("secondary-sid", "3")
```

该链路已由 `MpvTrackSelectionApplier.getExplicitTrackSelection()` 用于主轨道（`sid`），
本设计复用同一套，**不引入新的映射机制**。

---

## 5. 架构设计

### 5.1 与 libass 侧的架构差异（必须说明）

```
Exo 侧：
  ExoPlayer ── TrackSelector ── Renderer(TextRenderer + Observer 补丁)
                                  └─ SecondaryTextOutput ── AssSession ── libass 渲染第二条字幕
  LibassSubtitleController 负责：side-channel 握手 + primary 读回 + secondary override 施加

mpv 侧：
  libmpv 自行管理轨道与字幕渲染；secondary-sid option 让 libmpv 并列渲染第二条字幕
  MpvSecondarySubtitleController 负责：primary 读回 + secondary 状态机 → 写 secondary-sid
```

**因此 mpv 侧不存在也不需要 `SecondaryTextOutput`**，`isSecondaryTextTrackSuppressed()`
只作为"当前是否有次级字幕在渲染"的状态位供上层 UI 判断。

### 5.2 组件装配

```
MpvPlayerComponents (package-private 装配器)
  ├─ MpvPropertyAccessor properties            ← 既有
  ├─ MpvTrackController  trackController       ← 既有（提供 Tracks / TrackSelectionParameters）
  └─ MpvSecondarySubtitleController            ← 新增
         └─ MpvPlayer 暴露 7 个委托方法        ← 新增
```

写入一律走 `MpvPlayer.runOnPlayerLooper(...)`（与 `setSubtitleOptions` 一致），
读取走 controller 的缓存字段。

---

## 6. 文件级改动清单

| # | 文件 | 动作 | 说明 |
|---|------|------|------|
| 1 | `libraries/mpvplayer/src/main/java/androidx/media3/mpvplayer/trackselection/MpvSecondarySubtitleController.java` | **新增** | 次级字幕状态机 + `secondary-sid` 写入 |
| 2 | `libraries/mpvplayer/src/main/java/androidx/media3/mpvplayer/MpvPlayerComponents.java` | 修改 | 装配新 controller，暴露为字段 |
| 3 | `libraries/mpvplayer/src/main/java/androidx/media3/mpvplayer/MpvPlayer.java` | 修改 | 新增 7 个公开方法 + 1 个字段 |
| 4 | `libraries/mpvplayer/src/main/java/androidx/media3/mpvplayer/MpvSubtitleOptions.java` | 修改 | Builder 4 个新 setter + 3 个新字段 + getter |
| 5 | `libraries/mpvplayer/src/main/java/androidx/media3/mpvplayer/options/MpvSubtitleOptionDefaults.java` | 修改 | 条件写次级 option；新增 `sub-font` / `sub-fonts-dir` |
| 6 | `libraries/mpvplayer/src/test/java/androidx/media3/mpvplayer/trackselection/MpvSecondarySubtitleControllerTest.java` | **新增** | 状态机单测 |

> Java 语言级别 **1.8**（`build-logic/.../commonConfig.kt`）：禁止 `record` / `List.of` / `var` /
> switch 表达式；集合用 `ArrayList` + `Collections.unmodifiableList` 或 Guava `ImmutableList`。

---

## 7. 关键实现要点

### 7.1 `MpvSecondarySubtitleController`

- 依赖注入 `Host`（便于单测）：`getTracks()` / `getParameters()` / `setStringOptionOrProperty()`。
- 状态：`explicitOverride`（显式）、`autoSelectionEnabled`（默认 `true`）、`lastAppliedValue`（去重写入）。
- `applyOverride(override)`：
  - `override != null` → 解析 track id → 写 `<id>`；解析失败（`C.INDEX_UNSET`）→ 写 `no`。
  - `override == null` → `autoSelectionEnabled ? auto : no`。
- `setSecondaryTextTrackAutoSelectionEnabled(enabled)`：`explicitOverride != null` 时优先用它，否则按 `enabled` 写 `auto` / `no`。
- `resetSecondaryTextTrackSelection()`：`explicitOverride = null`、`autoSelectionEnabled = false`、写 `no`。
- 候选列表与 primary 推导严格对齐 `LibassSubtitleController` 的语义（含"排除 primary group"、
  按 group id 排序），使上层 UI 在两个引擎下看到同样的候选顺序。

### 7.2 `MpvSubtitleOptions.Builder` 兼容性

保留既有 `setSecondarySubtitle(int trackId, double position, boolean overrideAssStyles)` 行为不变
（同时置三个 `*Set` 标志）。新增三个独立标志：

- `secondaryPositionSet` → 决定是否写 `secondary-sub-pos`
- `secondaryAssOverrideSet` → 决定是否写 `secondary-sub-ass-override`
- `secondaryTrack` 只在"显式设置过 track"时才写 `secondary-sid`

**这是本次最关键的兼容性改动**：TV 侧只用拆分 setter，若沿用旧逻辑
（`track != SECONDARY_TRACK_OFF` 才写位置），`secondaryTrack` 会停留在默认 `OFF(-2)`，
导致每次 `applySubtitleStyle()` 都把运行时的 `secondary-sid` 覆盖成 `no`，手动选轨会被立刻清除。

### 7.3 运行时与静态配置的职责边界

| 谁负责 | 写什么 |
|---|---|
| `MpvSubtitleOptions`（静态/`setSubtitleOptions` 时） | `secondary-sub-pos`、`secondary-sub-ass-override`、`sub-font`、`sub-fonts-dir` |
| `MpvSecondarySubtitleController`（运行时） | `secondary-sid` |

二者**不再交叉写 `secondary-sid`**（除非显式调用 `setSecondarySubtitle(trackId, …)`），
避免 `MpvSubtitleController.applyOptions()` 的 restore 机制与运行时状态互相覆盖。

---

## 8. 风险与对策

| 级别 | 风险 | 对策 |
|---|---|---|
| 高 | `secondary-sid` 是否可在运行时以 property 设置 | 与 `sid` 同等对待，用 `setStringOptionOrProperty`；`MpvSubtitleOptionDefaults` 已把该 option 归入 subtitle option 组 |
| 高 | 静态 options 覆盖运行时 `secondary-sid`（见 7.2） | 引入 `secondaryTrackSet` 标志，拆分 setter 不写 track |
| 中 | `Tracks` 在 application 线程读取的可见性 | 与 `MpvPlayerInfo.createStateSnapshot(trackController.getParameters())` 相同的既有模式，不引入新风险 |
| 中 | `resetSecondaryTextTrackSelection()` 在 libass 侧无对应方法 | media 侧按 TV 侧语义实现（等价 OFF），文档标注 |
| 低 | 单测需要可注入的 tracks/parameters | controller 用 `Host` 接口，单测用 stub 实现 |
| 低 | AAR 需同步到 TV | `move.txt` 已含 `lib-mpvplayer`，用 `move.sh` 且以 `cmp -s` 判内容 |

---

## 9. 测试计划

1. **单元测试**（`MpvSecondarySubtitleControllerTest`，纯逻辑，不需要 native）：
   - 默认状态：`autoSelectionEnabled == true`，`explicitOverride == null`，`suppressed == false`
   - `setSecondaryTextTrackAutoSelectionEnabled(false)` → 写 `no` 且 `suppressed == true`
   - `setSecondaryTextTrackAutoSelectionEnabled(true)` → 写 `auto` 且 `suppressed == false`
   - `setSecondaryTextTrackSelectionOverride(ov)` → 写 `<id>`；重复同值不重复写（去重）
   - `resetSecondaryTextTrackSelection()` → 写 `no`、`explicitOverride == null`
   - 候选列表排除 primary group 且按 group id 排序
2. **编译门禁**：`./gradlew :lib-mpvplayer:assembleRelease`
3. **AAR 二进制校验**：`javap` 确认 7 个方法与 4 个 Builder 方法进入 `classes.jar`
4. **消费侧验收**：`~/Workspace/TV` 执行 `:app:compileLeanbackDebugJavaWithJavac`，10 个错误清零

---

## 10. 构建与同步步骤

```bash
# 1) 构建（必须 JDK 21）
export JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home
cd /Users/chengshengru/Workspace/media
./gradlew :lib-mpvplayer:assembleRelease --console=plain
# 产物：libraries/mpvplayer/buildout/outputs/aar/lib-mpvplayer-release.aar

# 2) AAR 内 API 校验
#    unzip classes.jar → javap androidx/media3/mpvplayer/MpvPlayer.class

# 3) 同步到 TV（cmp -s 比内容，不按 mtime）
./move.sh --dry-run
./move.sh

# 4) TV 侧验收
cd /Users/chengshengru/Workspace/TV
./gradlew :app:compileLeanbackDebugJavaWithJavac --console=plain
```

---

## 11. 验收标准

- [ ] `:lib-mpvplayer:assembleRelease` 通过，无新增 warning
- [ ] `MpvPlayer` 的 `classes.jar` 含 7 个新方法
- [ ] `MpvSubtitleOptions$Builder` 含 4 个新 setter
- [ ] `MpvSecondarySubtitleControllerTest` 全绿
- [ ] `~/Workspace/TV` 的 `compileLeanbackDebugJavaWithJavac` 报告 `0 errors`
- [ ] 运行时：mpv 引擎选择 AUTO 时 `secondary-sid=auto`；手动选轨后 `secondary-sid=<id>`
      且不被 `applySubtitleStyle()` 清除

---

## 12. 遗留事项（不在本次范围）

1. **TV 侧第 4 个实参语义**：`SecondarySubtitleState.secondaryPromotedToPrimary` 被传成
   `isSecondaryTextTrackSuppressed()`，两个引擎都如此。需 TV 侧确认是有意为之还是笔误。
2. `MpvUtil.getManagedOptionNames()` 中的 `secondary-*` 已列入 managed options，
   与运行时写入存在潜在交互，待实机验证后再决定是否收敛。
