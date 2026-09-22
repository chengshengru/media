#!/usr/bin/env python3
"""Rewrite the JNI export symbols of a prebuilt libexo_ass.so.

The reference implementation (webhtv) ships libexo_ass.so whose JNI entry points are
bound to ``com.fongmi.android.tv.player.exo.ass.AssNative``.  This repository exposes the
same bridge as ``androidx.media3.exoplayer.libass.AssNative`` (see
``libraries/exoplayer_libass/src/main/java/androidx/media3/exoplayer/libass/AssNative.java``),
so the exported symbols must be rewritten to match the new declaring class.

``llvm-objcopy --redefine-sym`` does NOT touch ``.dynsym`` for this ELF, therefore the
rename is performed through LIEF, which also rebuilds ``.gnu.hash`` / ``.hash`` so that
the Android dynamic linker still resolves the new names.

Usage:
    python3 third_party/exo-ass-native/tools/redefine_jni_symbols.py \
        --input  <libexo_ass.so> \
        --output <libexo_ass.renamed.so>

The script is idempotent: symbols that no longer carry the old prefix are reported and
left alone.
"""

from __future__ import annotations

import argparse
import sys

OLD_PREFIX = "Java_com_fongmi_android_tv_player_exo_ass_AssNative_"
NEW_PREFIX = "Java_androidx_media3_exoplayer_libass_AssNative_"

# Exported JNI entry points (see design doc 4.4.2 and AssNative.java).
JNI_METHODS = (
    "create",
    "load",
    "loadHeader",
    "chunk",
    "setSurface",
    "render",
    "destroy",
    "testSurface",
    "createTestFonts",
    "readPixels",
)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", required=True, help="source .so")
    parser.add_argument("--output", required=True, help="destination .so")
    parser.add_argument(
        "--old-prefix", default=OLD_PREFIX, help="JNI symbol prefix to replace"
    )
    parser.add_argument("--new-prefix", default=NEW_PREFIX, help="replacement prefix")
    args = parser.parse_args()

    try:
        import lief
    except ImportError:  # pragma: no cover - environment guard
        print("lief is required: pip install lief", file=sys.stderr)
        return 2

    binary = lief.ELF.parse(args.input)
    if binary is None:
        print(f"not an ELF file: {args.input}", file=sys.stderr)
        return 2

    wanted = {args.old_prefix + method: args.new_prefix + method for method in JNI_METHODS}
    renamed: list[tuple[str, str]] = []
    missing: list[str] = []

    for symbol in binary.dynamic_symbols:
        target = wanted.get(symbol.name)
        if target is None:
            continue
        renamed.append((symbol.name, target))
        symbol.name = target

    for old in wanted:
        if not any(old == src for src, _ in renamed):
            missing.append(old)

    if not renamed:
        print("no matching JNI symbols found; nothing to do", file=sys.stderr)
        return 1

    binary.write(args.output)

    for src, dst in sorted(renamed):
        print(f"redefine {src} -> {dst}")
    if missing:
        print("warning: expected symbols not present:", file=sys.stderr)
        for name in missing:
            print(f"  {name}", file=sys.stderr)
    print(f"wrote {args.output} ({len(renamed)} symbols renamed)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
