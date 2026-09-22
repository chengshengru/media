#!/usr/bin/env bash
#
# move.sh —— 把 media 工程打包产出的 AAR 同步到 FongMi/TV 的 app/libs 目录
#
# 与 Windows 版 move.bat 语义一致：
#   1. 逐行读取 move.txt（空行忽略，# 开头为注释）
#   2. 扫描 libraries/*/buildout/outputs/aar/ 下的 lib-*-release.aar
#   3. 文件名精确命中清单的，复制到目标 app/libs
#
# 用法：
#   ./move.sh                       # 同步（默认路径 ./libraries -> ../TV/app/libs）
#   ./move.sh --dry-run             # 只预览，不落盘
#   ./move.sh --src DIR --dst DIR   # 指定源/目标目录
#   ./move.sh --strict              # 清单项缺产物时以非零码退出（便于 CI/脚本串联）
#   ./move.sh --prune               # 额外删除目标目录中未列入清单的 lib-*.aar（谨慎！先 dry-run）
#   ./move.sh -h                    # 帮助
#
# 环境变量（可选，命令行参数优先）：SRC_DIR / DST_DIR / LIST_FILE
#
set -uo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

SRC_DIR="${SRC_DIR:-$SCRIPT_DIR/libraries}"
LIST_FILE="${LIST_FILE:-$SCRIPT_DIR/move.txt}"
DST_DIR="${DST_DIR:-$SCRIPT_DIR/../TV/app/libs}"

DRY_RUN=0
STRICT=0
PRUNE=0

usage() {
  sed -n '3,20p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
  exit "${1:-0}"
}

# 真实文件大小（非磁盘块占用），跨 macOS/Linux
human_size() {
  local b
  b="$(stat -f%z "$1" 2>/dev/null || stat -c%s "$1" 2>/dev/null || echo 0)"
  if   [ "$b" -ge 1048576 ]; then awk -v n="$b" 'BEGIN{printf "%.1fM", n/1048576}'
  elif [ "$b" -ge 1024 ];    then awk -v n="$b" 'BEGIN{printf "%.1fK", n/1024}'
  else printf '%dB' "$b"; fi
}

# ---------- 解析参数 ----------
while [ $# -gt 0 ]; do
  case "$1" in
    --src)     SRC_DIR="${2:-}";    shift 2 ;;
    --dst)     DST_DIR="${2:-}";    shift 2 ;;
    --list)    LIST_FILE="${2:-}";  shift 2 ;;
    -n|--dry-run) DRY_RUN=1; shift ;;
    --strict)  STRICT=1; shift ;;
    --prune)   PRUNE=1; shift ;;
    -h|--help) usage 0 ;;
    *) echo "未知参数: $1" >&2; usage 1 ;;
  esac
done

# ---------- 路径规整 + 前置校验 ----------
# 转成绝对路径（目标目录可能尚不存在，故用 -m 逻辑解析）
SRC_DIR="$(cd "$SRC_DIR" 2>/dev/null && pwd || echo "$SRC_DIR")"
DEST_PARENT="$(dirname "$DST_DIR")"
DEST_PARENT="$(cd "$DEST_PARENT" 2>/dev/null && pwd || echo "$DEST_PARENT")"
DST_DIR="$DEST_PARENT/$(basename "$DST_DIR")"

fail=0
[ -d "$SRC_DIR" ]   || { echo "✗ 源目录不存在: $SRC_DIR"   >&2; fail=1; }
[ -f "$LIST_FILE" ] || { echo "✗ 清单文件不存在: $LIST_FILE" >&2; fail=1; }
if [ ! -d "$DEST_PARENT" ]; then
  echo "✗ 目标父目录不存在: $DEST_PARENT" >&2
  echo "  请用 --dst 指定 FongMi/TV 的 app/libs 路径。" >&2
  fail=1
fi
[ "$fail" -eq 0 ] || exit 1

if [ ! -d "$DST_DIR" ]; then
  if [ "$DRY_RUN" -eq 1 ]; then
    echo "! 目标目录尚不存在（dry-run 不创建）: $DST_DIR"
  else
    mkdir -p "$DST_DIR" || { echo "✗ 无法创建目标目录: $DST_DIR" >&2; exit 1; }
    echo "· 已创建目标目录: $DST_DIR"
  fi
fi

# ---------- 归一化清单（去 BOM / CRLF / 首尾空白，跳过空行与注释） ----------
NORM_LIST="$(mktemp -t move_list.XXXXXX)"
trap 'rm -f "$NORM_LIST"' EXIT

while IFS= read -r line || [ -n "$line" ]; do
  line="${line%$'\r'}"                                  # 去 CRLF
  line="${line#"${line%%[![:space:]]*}"}"               # 左裁剪
  line="${line%"${line##*[![:space:]]}"}"               # 右裁剪
  [ -z "$line" ] && continue
  case "$line" in \#*) continue ;; esac
  printf '%s\n' "$line" >> "$NORM_LIST"
done < "$LIST_FILE"

LIST_TOTAL="$(wc -l < "$NORM_LIST" | tr -d ' ')"

echo "──────────────────────────────────────────────"
echo " 源目录 : $SRC_DIR"
echo " 目标   : $DST_DIR"
echo " 清单   : $LIST_FILE  ($LIST_TOTAL 项)"
[ "$DRY_RUN" -eq 1 ] && echo " 模式   : DRY-RUN（不写入）"
echo "──────────────────────────────────────────────"

# ---------- 扫描产物并复制 ----------
copied=0; skipped=0; stale=0
found_list="$(mktemp -t move_found.XXXXXX)"
trap 'rm -f "$NORM_LIST" "$found_list"' EXIT

# 固定层级 glob：libraries/<mod>/buildout/outputs/aar/ —— 避免递归遍历巨型 build 目录
for aar in "$SRC_DIR"/*/buildout/outputs/aar/lib-*-release.aar; do
  [ -f "$aar" ] || continue
  name="$(basename "$aar")"
  grep -Fxq -- "$name" "$NORM_LIST" || continue

  printf '%s\n' "$name" >> "$found_list"
  dst="$DST_DIR/$name"

  if [ -f "$dst" ] && cmp -s "$aar" "$dst"; then
    skipped=$((skipped + 1))
    printf '  = %-45s 内容一致，跳过\n' "$name"
    continue
  fi

  if [ -f "$dst" ]; then
    stale=$((stale + 1))
    printf '  ~ %-45s 覆盖更新 (%s)\n' "$name" "$(human_size "$aar")"
  else
    printf '  + %-45s 新增 (%s)\n' "$name" "$(human_size "$aar")"
  fi

  if [ "$DRY_RUN" -eq 0 ]; then
    cp -f "$aar" "$dst" || { echo "✗ 复制失败: $name" >&2; exit 1; }
  fi
  copied=$((copied + 1))
done

# ---------- 清单中找不到产物的项 ----------
missing_count=0
while IFS= read -r name; do
  [ -z "$name" ] && continue
  grep -Fxq -- "$name" "$found_list" && continue
  missing_count=$((missing_count + 1))
  printf '  ! %-45s 未找到产物（未打包？）\n' "$name"
done < "$NORM_LIST"

# ---------- 可选：清理目标目录里未列入清单的 lib-*.aar ----------
pruned=0
if [ "$PRUNE" -eq 1 ]; then
  echo "── prune: 目标目录中未列入清单的 lib-*.aar ──"
  shopt -s nullglob
  for dst in "$DST_DIR"/lib-*-release.aar; do
    name="$(basename "$dst")"
    grep -Fxq -- "$name" "$NORM_LIST" && continue
    printf '  - %-45s 删除\n' "$name"
    [ "$DRY_RUN" -eq 0 ] && rm -f "$dst"
    pruned=$((pruned + 1))
  done
  shopt -u nullglob
fi

# ---------- 汇总 ----------
echo "──────────────────────────────────────────────"
printf ' 复制 %d 项 | 内容一致跳过 %d 项 | 覆盖 %d 项 | 缺产物 %d 项' \
       "$copied" "$skipped" "$stale" "$missing_count"
[ "$PRUNE" -eq 1 ] && printf ' | 清理 %d 项' "$pruned"
echo
[ "$DRY_RUN" -eq 1 ] && echo "（dry-run：以上均为预览，未真正写入）"
echo "──────────────────────────────────────────────"

if [ "$STRICT" -eq 1 ] && [ "$missing_count" -gt 0 ]; then
  echo "✗ --strict：有 $missing_count 项清单条目缺少产物" >&2
  exit 1
fi
exit 0
