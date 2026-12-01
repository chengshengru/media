---
name: "rea-apk-media-extract"
description: "Decompiles and restores media3/FFmpeg classes from Android APKs via REA (headless JADX). Invoke when media source is missing upstream, or when bulk-exporting/reconstructing media code from an APK."
---

# REA 从 APK 完整还原 Media 相关类

用于把**源码仓库中不存在、但已随 APK 发布**的 media 相关类（如 `FfmpegMotionInterpolationController`、`FfmpegMotionVideoRenderer`、`FfmpegVideoDecoder` 等）完整反编译并落盘，形成可检索、可核对的本地还原资料。

典型场景：`FongMi/TV` 依赖的私有 media3 扩展类只在编译产物里，`FongMi/media` 及任何 fork 都没有定义。

## 1. 触发条件

满足任一即启用：

- 用户要求“从 APK 还原/提取/反编译 media 相关类”；
- 编译报 `androidx.media3.*`（尤其 `decoder.ffmpeg`、`exoplayer`、`mpvplayer` 等）类找不到，且上游仓库确认无源码；
- 需要批量导出某个包下的全部类与方法，做代码补全或移植。

## 2. 前置检查（任一失败立即停下修复）

| 检查 | 要求 | 验证命令 |
| --- | --- | --- |
| Node.js | 22.x ≥ 22.23.4 或 24.x ≥ 24.22.1 或 ≥ 26.12.1 | `node -v`（24.1.0 会被拒） |
| JDK | 完整 JDK 17+（含编译器模块） | `java -version`、`javac -version` |
| REA | 7.0.0 | `rea --version` |
| JADX 引擎 | **jadx-headless-mcp 0.8.0**（REA 7.0.0 强制） | 见下方固定摘要 |
| Linux | 兼容 procps 的 `ps` | `ps --version` |

安装与配置：

```bash
npm install --global rea-agents

# 引擎版本与摘要以 REA 源码 src/android/JadxRelease.ts 为准（网页文档仍写 0.7.1，会报版本不匹配）
mkdir -p /tmp/rea-work/android && cd /tmp/rea-work/android
curl -fL -o jadx-headless-mcp-0.8.0-all.jar \
  https://github.com/1013503897/jadx-headless-mcp/releases/download/v0.8.0/jadx-headless-mcp-0.8.0-all.jar
echo '4b9a01c23845c123c217840182d2b5f2c26a7ca20dec3d08810b310fc80a2372  jadx-headless-mcp-0.8.0-all.jar' | sha256sum -c -

export REA_JADX_MCP_JAR=/tmp/rea-work/android/jadx-headless-mcp-0.8.0-all.jar
export JAVA_HOME=/path/to/jdk17-or-newer
rea doctor
```

若引擎不符会报 `Expected engine 0.8.0; JAR reported 0.7.1`（`capability_unavailable`）。

## 3. 获取并固定目标 APK

- `FongMi/TV` 无 Release，APK 由 `FongMi/Release` 发布；按版本 tag 下载，**记录版本号与 SHA-256**，后续所有 Evidence 都绑定该摘要。
- 下载后必须 `sha256sum -c` 校验，与发布页一致才能继续。
- 不用 `.aab`、不混用不同版本/ABI 的 APK。

```bash
mkdir -p /tmp/rea-work/apk && cd /tmp/rea-work/apk
curl -fL -o mobile-arm64_v8a-5.9.0.apk \
  https://github.com/FongMi/Release/releases/download/5.9.0/mobile-arm64_v8a.apk
echo '93a7924a5d1c58333e620e24d2925a92d36540f642392a6612e15ba631b53f40  mobile-arm64_v8a-5.9.0.apk' | sha256sum -c -
```

## 4. 标准分析流程（单个类）

```bash
cd /tmp/rea-work
APK=apk/mobile-arm64_v8a-5.9.0.apk

# 1) 包体检：确认包名/版本/类数量，建立 Evidence 基线
rea inspect-android-package "$APK" --json > out-package.json

# 2) 搜索目标包（类名子串，大小写敏感；空串列全部；--limit/--offset 分页）
rea search-android-classes "$APK" "androidx.media3.decoder.ffmpeg" --limit 200 --json > out-search.json

# 3) 类成员：字段、方法、内部类、DEX 描述符
rea inspect-android-class "$APK" androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController --json > out-class.json

# 4) 方法反编译：构造方法用 <init>；同名重载必须显式 --overload-index
rea inspect-android-method "$APK" androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController f --json > out-method.json

# 5) 引用追踪：确认谁在用、与上游调用签名对照
rea trace-android-references "$APK" androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController --json > out-refs.json
```

解读要点：`normalized_result` 是业务结果；`coverage` 说明完整性；`source.status=complete` 才代表该方法文本完整；`fell_back=true` 表示回退到 smali。

## 5. 批量完整还原（核心）

目标：把一个包（默认 `androidx.media3.decoder.ffmpeg`）下**所有类、所有方法（含每个重载）、内部类**全部导出，并生成混淆映射与还原报告。支持断点续跑。

### 5.1 输出目录约定

```text
<OUT>/
  classes.txt                     # 去重排序后的类清单
  mapping.tsv                     # 类/方法/字段 ↔ DEX 描述符（还原对照表）
  <类短名>/
    _class.json                   # 完整成员 Evidence
    methods.tsv                   # name \t overload_index \t dex_descriptor
    <方法>_<重载序号>.json        # 原始 Evidence
    <方法>_<重载序号>.java        # 平铺的反编译源码
  RESTORE_REPORT.md               # 数量、覆盖度、失败/回退清单
```

### 5.2 执行脚本

```bash
#!/usr/bin/env bash
set -euo pipefail

APK=${APK:-/tmp/rea-work/apk/mobile-arm64_v8a-5.9.0.apk}
PKG=${PKG:-androidx.media3.decoder.ffmpeg}
OUT=${OUT:-/tmp/rea-work/export}
mkdir -p "$OUT"

# 1. 全量类清单（必要时分页累加，直到 coverage 为 complete）
rea search-android-classes "$APK" "$PKG" --limit 500 --json \
 | python3 -c 'import sys,json;d=json.load(sys.stdin);print("\n".join(sorted(set(d["normalized_result"]["matches"]))))' \
 > "$OUT/classes.txt"

# 2. 逐类导出（已存在则跳过 = 断点续跑）
while read -r cls; do
  dir="$OUT/${cls##*.}"; mkdir -p "$dir"
  [ -s "$dir/_class.json" ] || rea inspect-android-class "$APK" "$cls" --json > "$dir/_class.json"

  # 3. 生成方法表（含全部重载与 DEX 描述符）
  python3 - "$dir/_class.json" > "$dir/methods.tsv" <<'PY'
import json,sys
d=json.load(open(sys.argv[1]))
for m in d["normalized_result"]["methods"]:
    print(f'{m["name"]}\t{m["overload_index"]}\t{m["dex_descriptor"]}')
PY

  # 4. 逐方法反编译（重载逐个取，禁止省略 overload_index）
  while IFS=$'\t' read -r name idx desc; do
    safe=$(printf '%s' "${name}_${idx}" | tr -c 'A-Za-z0-9_.-' '_')
    [ -s "$dir/${safe}.json" ] || \
      rea inspect-android-method "$APK" "$cls" "$name" --overload-index "$idx" --json \
        > "$dir/${safe}.json"
  done < "$dir/methods.tsv"
done < "$OUT/classes.txt"

# 5. 平铺 .java + 生成混淆映射表
python3 - "$OUT" <<'PY'
import json,pathlib
out=pathlib.Path(__import__('sys').argv[1])
rows=["class\tmethod\toverload_index\tdex_descriptor\trepresentation\tbody_status\tfell_back"]
for f in sorted(out.rglob('*.json')):
    if f.name=='_class.json':
        continue
    d=json.loads(f.read_text()); nr=d.get('normalized_result',{})
    src=nr.get('source') or {}
    if src.get('text'):
        f.with_suffix('.java').write_text(src['text'],encoding='utf-8')
    m=nr.get('method',{})
    rows.append('\t'.join(map(str,[nr.get('class_name'),m.get('name'),m.get('overload_index'),
        m.get('dex_descriptor'),nr.get('representation'),nr.get('body_status'),nr.get('fell_back')])))
(out/'mapping.tsv').write_text('\n'.join(rows),encoding='utf-8')
PY
```

### 5.3 还原报告与自检

完成后必须生成 `RESTORE_REPORT.md`，逐项核对：

- 类清单数 = `classes.txt` 行数；每个类都有 `_class.json`；
- 每个类的方法数 = `methods.tsv` 行数 = 该类 `.json/.java` 文件数（重载不得遗漏）；
- 统计 `fell_back=true`、`body_status!=available`、`source.status!=complete` 的条目并单列；
- `trace-android-references` 结果与已知调用方（如 `FongMi/TV` 的 `ExoPlayerSession`、`MotionSettingPanel`）签名一致；
- 报告顶部写明 APK 版本与 SHA-256。

## 6. 混淆处理（还原语义名的关键）

Release 包公开方法名常被 R8 混淆为 `a()`~`h()`，类型名也可能是 `oy0`、`mv1`、`q5` 等：

- **稳定标识用 `dex_descriptor`，不要用方法名**；同名重载靠 `overload_index` 区分。
- 结合上游调用点推断语义：如 `setTargetFps(int)` ↔ `f(int): mv1`（`mv1` = `ListenableFuture`）。
- 有 R8 `mapping.txt` 时，在 `inspect-android-class` / `inspect-android-method` 上加 `--mapping-path /abs/mapping.txt`（名称仅注解、不替换）。
- 单字母类（`c`、`d`、`f`…）多为混淆后的内部实现类，需单独导出，不要丢弃。

## 7. 性能与会话策略

- **每次 CLI 调用都是独立进程**，会重新加载 APK（实测约 25–35 s/次）；批量还原量大时优先改用 **MCP 单会话**复用已加载引擎（会话空闲约 60 s 后清理），而不是反复起 CLI。
- 结果超过约 32768 字节会自动投影为 summary：要完整文本用 `--detail complete`，要另存证据用 `--evidence_output`（不覆盖已有文件）。
- 实测 2 vCPU / 3 GiB 内存、JADX 堆 1024 MiB 可跑通 55 MB APK；批量时避免并发起多个 JADX 进程。
- 中断后直接重跑 5.2 脚本即可断点续跑（已存在的非空产物会跳过）。

## 8. 已知边界（必须在报告中声明）

- 纯静态分析，**不执行 APK**，不能证明运行时行为；
- 反编译是**派生表示**，不是原始源码，变量名/控制流可能失真；
- 不合并解析 split APK / `.aab`，不做签名有效性校验；
- 反射、动态加载、虚拟调用的运行时实现不在引用覆盖范围内；
- 该还原结果用于补齐缺失源码，**不能等同上游原始实现**，移植前需人工复核。

## 9. 参考

- 详细操作手册（含实测输出）：[使用REA从APK提取Media相关类操作手册](../../documents/使用REA从APK提取Media相关类操作手册.md)
- REA：<https://github.com/morluto/rea> · <https://rea-reverse.com/zh/android-apk-analysis-rea/>
- jadx-headless-mcp：<https://github.com/1013503897/jadx-headless-mcp>
- APK 发布：<https://github.com/FongMi/Release/releases>
