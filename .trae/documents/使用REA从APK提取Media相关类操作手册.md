# 使用 REA 从 APK 提取 Media 相关类操作手册

| 项目 | 内容 |
| --- | --- |
| 作者 | Shiro |
| 适用版本 | REA 7.0.0、jadx-headless-mcp 0.8.0、FongMi TV 5.9.0 |
| 实测环境 | Linux x86_64、Node.js 24.23.0、Temurin JDK 25.0.4、2 vCPU / 3 GiB 内存 |
| 实测结论 | `androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController` 确实存在于 5.9.0 编译产物中（源码仓库未公开） |

> 说明：本文所有命令均在沙箱内真实执行过，输出为实测摘录。示例工作目录为 `/tmp/rea-work`，路径可按需替换。

---

## 1. 背景与目标

### 1.1 为什么需要从 APK 提取

排查 `import androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController;` 时发现：

- `FongMi/media` 全部分支、全部历史提交、全部 PR 中都不存在该类；
- 全 GitHub 仅 `FongMi/TV` 有 4 处**引用**，没有任何仓库存在该类**定义**；
- `FongMi/TV` 通过 `.gitignore` 忽略的本地 `test.gradle` 注入私有 media3 依赖。

也就是说，**类只存在于编译后的 APK 中**。要还原它的接口与实现，必须对发布版 APK 做静态分析。

### 1.2 本文目标

使用 **REA（Reverse Engineer Anything）** 对 FongMi TV APK 做静态分析，完成：

1. 校验 APK 身份（包名、版本、SHA-256）；
2. 按包名子串检索 `androidx.media3.decoder.ffmpeg` 下的全部类；
3. 查看目标类的字段、方法与内部类；
4. 逐个方法反编译为 Java 伪代码；
5. 追踪该类的静态调用方；
6. 批量导出 media 相关类，形成可检索的本地资料。

### 1.3 实测结论速览

| 项目 | 实测值 |
| --- | --- |
| 包名 | `com.fongmi.android.tv` |
| versionName / versionCode | `5.9.0` / `590` |
| minSdk / targetSdk | 24 / 37 |
| 类数量 / 资源数量 | 9514 / 1319 |
| `androidx.media3.decoder.ffmpeg` 匹配类 | **27 个** |
| 目标类是否存在 | **存在** |
| 目标类方法 | 构造方法 + `a()`~`h()` 共 9 个（R8 混淆） |
| 目标类内部类 | `AnonymousClass1`、`FormatSupport`、`OutputState`、`Update` |

---

## 2. 工具与原理

### 2.1 REA 是什么

REA 是面向命令行与 AI Agent 的逆向工程工具面（CLI + MCP Server），Android 部分把 **headless JADX** 封装在其后：不安装 SDK、不启动模拟器、不执行 APK，纯静态解析 DEX 并输出反编译结果。

每次分析返回的都是**与 APK SHA-256 绑定的 Evidence（证据）**，而不是一堆松散的反编译文件，因此结果可追溯。

### 2.2 处理流程

```mermaid
flowchart TD
    A[安装 REA 与 JDK] --> B[下载并校验 JADX 引擎 JAR]
    B --> C[获取 APK 并校验 SHA-256]
    C --> D[rea inspect-android-package<br/>包体检: 包名/版本/类数量]
    D --> E[rea search-android-classes<br/>按包名子串定位 media 相关类]
    E --> F[rea inspect-android-class<br/>查看字段/方法/内部类]
    F --> G[rea inspect-android-method<br/>逐方法反编译]
    G --> H[rea trace-android-references<br/>追踪调用方]
    H --> I[脚本批量导出<br/>生成本地类资料库]
```

### 2.3 内部调用关系

```mermaid
sequenceDiagram
    participant U as 用户/Agent
    participant CLI as rea CLI
    participant BR as REA 元数据桥
    participant JX as jadx-headless-mcp 0.8.0
    participant APK as APK(DEX)
    U->>CLI: rea inspect-android-class app.apk 类名
    CLI->>CLI: 计算 APK SHA-256 并校验引擎版本
    CLI->>BR: 启动 Java 桥(源码模式)
    BR->>JX: 加载 APK 并解析类节点
    JX->>APK: 只读解析
    JX-->>BR: 类元数据/反编译文本
    BR-->>CLI: 结构化结果
    CLI-->>U: Evidence(含 coverage/limitations)
```

---

## 3. 环境准备

### 3.1 版本要求（实测踩坑）

| 组件 | 要求 | 实测可用 | 说明 |
| --- | --- | --- | --- |
| Node.js | 22.x ≥ 22.23.4 或 24.x ≥ 24.22.1 或 ≥ 26.12.1 | 24.23.0 | **24.1.0 会被直接拒绝** |
| JDK | 17 及以上（含编译器模块） | Temurin 25.0.4 | 需要完整 JDK，不是 JRE |
| jadx-headless-mcp | **0.8.0** | 0.8.0 | REA 7.0.0 强制校验 0.8.0 |
| REA | 7.0.0 | 7.0.0 | `npm install -g rea-agents` |
| Linux 附加 | 兼容 procps 的 `ps` | 已具备 | JADX 由 REA 托管进程启动 |
| 内存 | 建议 ≥ 2 GiB 可用 | 3 GiB 可跑 | JADX 堆上限 1024 MiB |

### 3.2 安装合规的 Node.js

若 `nvm ls-remote` 的镜像滞后（实测只到 24.1.0），直接从官方分发包安装：

```bash
curl -fsSL "https://nodejs.org/dist/index.json" -o /tmp/node-index.json
python3 - <<'PY'
import json
d = json.load(open('/tmp/node-index.json'))
print([x['version'] for x in d if x['version'].startswith('v24.')][0])
PY

curl -fsSL -o node24.tar.xz "https://nodejs.org/dist/v24.23.0/node-v24.23.0-linux-x64.tar.xz"
mkdir -p /opt/node24 && tar -xJf node24.tar.xz -C /opt/node24 --strip-components=1
export PATH="/opt/node24/bin:$PATH"
node -v   # v24.23.0
```

### 3.3 安装 REA

```bash
npm install --global rea-agents
rea --version        # rea@7.0.0
rea doctor           # 环境自检
```

### 3.4 下载 JADX 引擎并校验

版本与摘要以 REA 源码 `src/android/JadxRelease.ts` 为准（官方网页文档仍写 0.7.1，会与 7.0.0 不匹配）：

```bash
mkdir -p /tmp/rea-work/android && cd /tmp/rea-work/android
curl -fL -o jadx-headless-mcp-0.8.0-all.jar \
  https://github.com/1013503897/jadx-headless-mcp/releases/download/v0.8.0/jadx-headless-mcp-0.8.0-all.jar

echo '4b9a01c23845c123c217840182d2b5f2c26a7ca20dec3d08810b310fc80a2372  jadx-headless-mcp-0.8.0-all.jar' | sha256sum -c -
```

配置环境变量（每个新终端都要重新导出）：

```bash
export REA_JADX_MCP_JAR=/tmp/rea-work/android/jadx-headless-mcp-0.8.0-all.jar
export JAVA_HOME=/path/to/jdk-17-or-newer
export PATH="/opt/node24/bin:$PATH"
```

> 若 JAR 版本不符，REA 会报：
> `Expected engine 0.8.0; JAR reported 0.7.1.`（`capability_unavailable`）

### 3.5 获取并校验 APK

`FongMi/TV` 仓库没有任何 Release，APK 由 `FongMi/Release` 发布（实测 5.9.0）：

| 资产 | 大小 | SHA-256 |
| --- | --- | --- |
| `leanback-arm64_v8a.apk` | 55.1 MB | `accb6e04a2952ed67158b0fee587bc7fcf6a8f4d657b00810b5ddd024d9510c2` |
| `leanback-armeabi_v7a.apk` | 46.8 MB | `736d257a54496e52001ec8dc1b5b385e725914819fdb806697577feaa7b8efd9` |
| `mobile-arm64_v8a.apk` | 55.0 MB | `93a7924a5d1c58333e620e24d2925a92d36540f642392a6612e15ba631b53f40` |
| `mobile-armeabi_v7a.apk` | 46.7 MB | `431f234fb6d38b7505afbbe6f9b156f6dc5058bbfebbcedb34dcc8f3fed12778` |

```bash
mkdir -p /tmp/rea-work/apk && cd /tmp/rea-work/apk
curl -fL -o mobile-arm64_v8a-5.9.0.apk \
  https://github.com/FongMi/Release/releases/download/5.9.0/mobile-arm64_v8a.apk

echo '93a7924a5d1c58333e620e24d2925a92d36540f642392a6612e15ba631b53f40  mobile-arm64_v8a-5.9.0.apk' | sha256sum -c -
```

> 不同版本/不同 ABI 的 APK 类数量会有差异；建议固定版本号并记录 SHA-256，便于结论复现。

---

## 4. 操作流程

### 4.1 步骤一：包体检

```bash
cd /tmp/rea-work
rea inspect-android-package apk/mobile-arm64_v8a-5.9.0.apk --json > out-package.json
```

实测输出（摘录）：

```json
{
  "package_name": "com.fongmi.android.tv",
  "version_name": "5.9.0",
  "version_code": "590",
  "min_sdk": "24",
  "target_sdk": "37",
  "class_count": 9514,
  "resource_count": 1319,
  "engine": {
    "name": "jadx-headless-mcp",
    "version": "0.8.0",
    "heap_limit_mib": 1024
  }
}
```

说明：

- 输出超出 32768 字节预算时，CLI 自动投影为 **summary 视图**，完整证据保存在 `evidence_bundle` 中；
- 实测耗时约 **36 s**（含加载整包）；
- 此步骤同时确认包名与 APK 摘要，后续所有 Evidence 都会绑定同一 SHA-256。

### 4.2 步骤二：搜索 media 相关类

`search-android-classes` 的查询串是**大小写敏感的类名子串**；空串表示列出全部类。

```bash
rea search-android-classes apk/mobile-arm64_v8a-5.9.0.apk \
  "androidx.media3.decoder.ffmpeg" --limit 100 --json > out-search-ffmpeg.json
```

实测命中 **27 个**（`coverage: complete`，`duplicate_names: []`）：

```text
androidx.media3.decoder.ffmpeg.FfmpegAudioDecoder
androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
androidx.media3.decoder.ffmpeg.FfmpegDecoderException
androidx.media3.decoder.ffmpeg.FfmpegDolbyVisionP5MappingPolicy
androidx.media3.decoder.ffmpeg.FfmpegDolbyVisionP5Native
androidx.media3.decoder.ffmpeg.FfmpegDolbyVisionP5Renderer
androidx.media3.decoder.ffmpeg.FfmpegDolbyVisionP5VideoSink
androidx.media3.decoder.ffmpeg.FfmpegDolbyVisionP7Converter
androidx.media3.decoder.ffmpeg.FfmpegInitializationData
androidx.media3.decoder.ffmpeg.FfmpegLibrary
androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController   ← 目标类
androidx.media3.decoder.ffmpeg.FfmpegMotionRenderersFactory
androidx.media3.decoder.ffmpeg.FfmpegMotionVideoBackend
androidx.media3.decoder.ffmpeg.FfmpegMotionVideoRenderer
androidx.media3.decoder.ffmpeg.FfmpegMotionVideoSink
androidx.media3.decoder.ffmpeg.FfmpegVideoDecoder
androidx.media3.decoder.ffmpeg.FfmpegVideoRecoveryController
androidx.media3.decoder.ffmpeg.FfmpegVideoRenderer
androidx.media3.decoder.ffmpeg.R
androidx.media3.decoder.ffmpeg.c
androidx.media3.decoder.ffmpeg.d
androidx.media3.decoder.ffmpeg.f
androidx.media3.decoder.ffmpeg.g
androidx.media3.decoder.ffmpeg.h
androidx.media3.decoder.ffmpeg.k
androidx.media3.decoder.ffmpeg.m
androidx.media3.decoder.ffmpeg.p
androidx.media3.decoder.ffmpeg.package-info
```

要点：

- 单字母类（`c`、`d`、`f`、`g`、`h`、`k`、`m`、`p`）是 **R8 混淆后的内部实现类**；
- `FfmpegDolbyVisionP5*`、`FfmpegMotion*` 系列均为上游 media3 没有的私有扩展；
- 分页：`--limit` 默认 256，配合 `--offset` 翻页；结果中的 `coverage` 会说明是否为完整覆盖。

### 4.3 步骤三：查看类成员

```bash
rea inspect-android-class apk/mobile-arm64_v8a-5.9.0.apk \
  androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController --json > out-class.json
```

实测成员清单：

| 方法 | 签名 | dex descriptor |
| --- | --- | --- |
| `<init>` | `<init>(oy0): void` | `(Loy0;)V` |
| `a` | `a(): ...$FormatSupport` | `()Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;` |
| `b` | `b(): eg4` | `()Leg4;` |
| `c` | `c(): boolean` | `()Z` |
| `d` | `d(): void` | `()V` |
| `e` | `e(): void` | `()V` |
| `f` | `f(int): mv1` | `(I)Lmv1;` |
| `g` | `g(boolean): void` | `(Z)V` |
| `h` | `h(): void` | `()V` |

| 字段 | 类型 |
| --- | --- |
| `a` | `oy0`（混淆后的 ExoPlayer 相关接口） |
| `b` | `android.os.Handler` |
| `c` / `d` / `e` | `java.util.ArrayList` |
| `f` / `g` / `h` | `q5` / `p51` / `z13`（混淆类型） |
| `i` | `...FfmpegMotionInterpolationController$FormatSupport` |
| `j` / `m` | `int` |
| `k` / `l` / `n` | `boolean` |

内部类：

```text
FfmpegMotionInterpolationController.AnonymousClass1
FfmpegMotionInterpolationController.FormatSupport
FfmpegMotionInterpolationController.OutputState
FfmpegMotionInterpolationController.Update
```

> **关键提示**：Release 包的公开方法名已被 R8 混淆为 `a()`~`h()`，只有 `dex_descriptor` 是稳定标识。结合 `FongMi/TV` 源码调用签名可推断：`setTargetFps(int)` → `f(int): mv1`（`mv1` 即 `ListenableFuture`），`addListener/removeListener` → `d()/e()`，状态查询 → `c()`。若要精确还原，请配合 `--mapping-path` 传入 R8 `mapping.txt`。

### 4.4 步骤四：反编译单个方法

```bash
rea inspect-android-method apk/mobile-arm64_v8a-5.9.0.apk \
  androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController f --json > out-method-f.json
```

实测返回（`representation: java`、`body_status: available`、`fell_back: false`）：

```java
/* JADX WARN: Code duplicated, block: B:20:0x0046 */
public final mv1 f(int i) {
    boolean z;
    h();
    byte b = 0;
    in2.j(i >= 0 && i <= 240);
    if (!c()) {
        IllegalStateException illegalStateException =
            new IllegalStateException("Runtime motion cadence updates unavailable");
        ck1 ck1Var = new ck1();
        ck1Var.v(illegalStateException);
        return ck1Var;
    }
    oy0 oy0Var = this.a;
    if (i == 0) {
        eg4 eg4VarG = null;
        if (oy0Var != null) {
            oy0Var.G2();
            la3 la3VarV1 = oy0Var.V1(2);
            if (la3VarV1 instanceof dg4) {
                eg4VarG = ((FfmpegMotionVideoRenderer) ((dg4) la3VarV1)).g();
            }
        }
        z = eg4VarG != null;
    }
    final Update update = new Update(i, z);
    y13 y13Var = new y13() {
        @Override
        public final void handleMessage(int i2, Object obj) throws ix0 {
            FfmpegMotionInterpolationController ctrl = this.c;
            Update u = update;
            ctrl.getClass();
            synchronized (u) {
                if (u.c.isDone()) return;
                u.e = true;
                Iterator it = ctrl.c.iterator();
                while (it.hasNext()) {
                    ((FfmpegMotionVideoRenderer) it.next())
                        .handleMessage(FileTime.NANO100_TO_MILLI, Integer.valueOf(u.a));
                }
                ...
            }
        }
    };
    ...
}
```

要点：

- **同名重载**必须用 `--overload-index` 明确选择，REA 不会静默取第一个；
- 构造方法名用 `<init>`；无法生成 Java 体时会回退到 smali 并给出 `java_body_unavailable` 标记；
- 源码中出现的 `in2`、`oy0`、`mv1` 等是混淆后的类型名，属正常现象；
- 单次 CLI 调用是独立进程，每次都会重新加载 APK（约 25~35 s）。

### 4.5 步骤五：追踪调用方

```bash
# 类级引用（谁 import/使用了它）
rea trace-android-references apk/mobile-arm64_v8a-5.9.0.apk \
  androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController --json > out-refs.json

# 指定方法的引用
rea trace-android-references apk/mobile-arm64_v8a-5.9.0.apk \
  androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController \
  --method-name f --overload-index 0 --json > out-refs-f.json
```

要点：

- 结果统计的是 **JADX 使用节点（using_node）**，同一方法内多次调用只算一条；
- `direct_invokes` 会列出实际 DEX 调用指令及偏移，`null` 表示没有原始代码；
- 反射、动态加载、虚拟调用的运行时实现不在覆盖范围内。

### 4.6 步骤六：批量导出 media 相关类

CLI 每次调用都是新进程，批量场景建议先取类清单，再逐个导出并落盘：

```bash
#!/usr/bin/env bash
set -euo pipefail

APK=/tmp/rea-work/apk/mobile-arm64_v8a-5.9.0.apk
OUT=/tmp/rea-work/export
mkdir -p "$OUT"

# 1. 搜索目标包下的全部类，提取类名
rea search-android-classes "$APK" "androidx.media3.decoder.ffmpeg" --limit 200 --json \
  | python3 -c 'import sys,json,collections; d=json.load(sys.stdin); print("\n".join(sorted(set(d["normalized_result"]["matches"]))))' \
  > "$OUT/classes.txt"

# 2. 逐类导出成员清单与全部方法源码
while read -r cls; do
  dir="$OUT/${cls##*.}"
  mkdir -p "$dir"

  rea inspect-android-class "$APK" "$cls" --json > "$dir/_class.json"

  # 3. 遍历该类的方法，逐个反编译（同名重载用 overload_index 区分）
  python3 - "$dir/_class.json" <<'PY' > "$dir/methods.tsv"
import json,sys
d=json.load(open(sys.argv[1]))
for m in d["normalized_result"]["methods"]:
    print(f'{m["name"]}\t{m["overload_index"]}\t{m["dex_descriptor"]}')
PY

  while IFS=$'\t' read -r name idx desc; do
    safe=$(echo "${name}_${idx}" | tr -c 'A-Za-z0-9_.-' '_')
    rea inspect-android-method "$APK" "$cls" "$name" --overload-index "$idx" --json \
      > "$dir/${safe}.json"
  done < "$dir/methods.tsv"
done < "$OUT/classes.txt"
```

使用 Python 直接把反编译文本平铺成 `.java`：

```python
import json, pathlib

for f in pathlib.Path('/tmp/rea-work/export').rglob('*.json'):
    if f.name.startswith('_'):
        continue
    d = json.loads(f.read_text())
    nr = d.get('normalized_result', {})
    src = nr.get('source') or {}
    text = src.get('text')
    if text:
        f.with_suffix('.java').write_text(text, encoding='utf-8')
```

> 27 个类、每个约 9 个方法，按单次 25~35 s 估算批次耗时较长。追求效率时可改用 MCP 单会话（会话保留期间复用已加载的 JADX，空闲 60 s 后清理），而不是反复起 CLI 进程。

### 4.7 步骤七（可选）：接入 AI Agent

```bash
npx rea-agents setup     # 选择客户端，确认后写入 MCP 配置
```

MCP 工具名与 CLI 命令一一对应：

| CLI | MCP |
| --- | --- |
| `rea inspect-android-package` | `inspect_android_package` |
| `rea search-android-classes` | `search_android_classes` |
| `rea inspect-android-class` | `inspect_android_class` |
| `rea inspect-android-method` | `inspect_android_method` |
| `rea trace-android-references` | `trace_android_references` |
| `rea decode-android-resources` | `decode_android_resources` |

---

## 5. 输出结果解读

### 5.1 Evidence 主要字段

| 字段 | 含义 |
| --- | --- |
| `evidence_id` | 证据唯一 ID |
| `subject.identity.sha256` | 被分析 APK 的摘要，所有结论都绑定它 |
| `provider` / `normalized_result.engine` | 引擎身份与版本（本手册要求 0.8.0） |
| `normalized_result` | 真正的业务结果（类清单、成员、源码等） |
| `coverage` | `complete` / `complete-within-view` / `page`，说明是否完整 |
| `limitations` | 局限性声明，例如“静态反编译不代表运行时行为” |
| `raw_result` | 上游原始返回，便于复核 |

### 5.2 必须注意的边界

- 静态分析**不执行** APK，无法证明运行时行为；
- 反编译结果是**派生表示**，不是原始源码，变量名/控制流可能失真；
- Release 包方法名被 R8 混淆，需 `--mapping-path` 才能还原语义名；
- 不提供 split APK / `.aab` 的合并解析；`.aab` 是 ZIP，不是独立 APK；
- 不做签名有效性校验（仅能描述声明的签名方案与摘要）。

### 5.3 输出过大的处理

默认预算约 32768 字节。超出时：

- 自动投影为 `summary` 视图；完整证据在 `evidence_bundle`；
- 需要完整反编译文本时加 `--detail complete`；
- 需要另存证据时用 `--evidence_output`（不会覆盖已有文件）。

---

## 6. 实测结果汇总

| 验证项 | 结果 |
| --- | --- |
| APK 摘要校验 | 通过（与发布页一致） |
| 包信息 | `com.fongmi.android.tv` 5.9.0 (590) |
| media 相关类 | 27 个，覆盖完整 |
| 目标类 | 存在 |
| 构造方法 | `<init>(oy0): void` |
| 目标方法反编译 | `f(int): mv1` 成功，`body_status: available` |
| 内部类 | `FormatSupport`、`OutputState`、`Update`、`AnonymousClass1` |

对照 `FongMi/TV` 源码的调用点（`ExoPlayerSession` 中 `new FfmpegMotionInterpolationController(player)`、`MotionSettingPanel` 中 `setTargetFps` / `addListener` / `removeListener`），可以确认编译产物与源码调用一一对应，只是方法名被混淆。

> 该结论印证了前述判断：**类定义只存在于私有构建产物中**，公开的 `FongMi/media` 源码仓库无法获取，需要以 APK 反编译结果为准。

---

## 7. 常见问题

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| `Expected engine 0.8.0; JAR reported 0.7.1` | JAR 版本与 REA 7.0.0 不匹配 | 下载 0.8.0 并校验 SHA-256 |
| 启动即报 Node 版本错误 | Node 低于 24.22.1 | 安装 24.23.0+ 或 26.12.1+ |
| `SPAWN_ERROR` / 找不到 `ps` | Linux 缺少 procps | 安装 procps 后重试 |
| 输出只有 summary | 超过结果预算 | `--detail complete` 或 `--evidence_output` |
| 方法名是 `a`/`b`/`f` | R8 混淆 | 传 `--mapping-path mapping.txt`，按 `dex_descriptor` 定位 |
| 同名方法报歧义 | 存在重载 | `--overload-index` 明确指定 |
| 分析很慢（25~35 s/次） | 每次 CLI 都重新加载 APK | 批量时改用 MCP 单会话复用 |

---

## 8. 命令速查

```bash
# 环境
export PATH="/opt/node24/bin:$PATH"
export REA_JADX_MCP_JAR=/tmp/rea-work/android/jadx-headless-mcp-0.8.0-all.jar
export JAVA_HOME=/path/to/jdk17+

# 包体检
rea inspect-android-package app.apk --json

# 搜索类（子串，大小写敏感）
rea search-android-classes app.apk "androidx.media3.decoder.ffmpeg" --limit 200 --json

# 类成员
rea inspect-android-class app.apk androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController --json

# 方法反编译
rea inspect-android-method app.apk androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController f --json

# 引用追踪
rea trace-android-references app.apk androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController --json

# 资源/Manifest（需 Apktool）
rea decode-android-resources app.apk
```

---

## 9. 参考资料

- REA 官方站：<https://rea-reverse.com/zh/android-apk-analysis-rea/>
- REA 仓库：<https://github.com/morluto/rea>
- jadx-headless-mcp：<https://github.com/1013503897/jadx-headless-mcp>
- APK 发布页：<https://github.com/FongMi/Release/releases/tag/5.9.0>
- 调用方源码：<https://github.com/FongMi/TV/blob/fongmi/app/src/main/java/com/fongmi/android/tv/player/exo/ExoPlayerSession.java>
- 本地 media3 工程：[decoder_ffmpeg 模块](../../libraries/decoder_ffmpeg/src/main/java/androidx/media3/decoder/ffmpeg/package-info.java)
