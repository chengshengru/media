#!/usr/bin/env python3
"""Apply / verify the Media3 TextRenderer observer patch used by the libass module.

In this repository every ``media3-*`` artifact is built from source by Gradle, so the
observer side-channel is delivered as a source patch rather than as a repacked AAR:

* source of truth   -> ``third_party/patches/media3-exo-ass-observer.patch``
* patched file      -> ``libraries/exoplayer/src/main/java/androidx/media3/exoplayer/text/TextRenderer.java``
* consuming modules  -> ``:lib-exoplayer-libass`` (Observer API), ``:lib-ui-libass``

The patch only *adds* API (``TextRenderer.Observer``, ``TextRenderer.Stream``) and guarded
call sites; it never replaces the compatible Cue output path.

Usage:
    python3 scripts/build_media3_ass_observer.py --check
    python3 scripts/build_media3_ass_observer.py --apply
    python3 scripts/build_media3_ass_observer.py --revert
    python3 scripts/build_media3_ass_observer.py --verify-aar libraries/exoplayer/buildout/outputs/aar/lib-exoplayer-release.aar
"""

from __future__ import annotations

import argparse
import io
import subprocess
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PATCH = Path("third_party/patches/media3-exo-ass-observer.patch")
TARGET = Path("libraries/exoplayer/src/main/java/androidx/media3/exoplayer/text/TextRenderer.java")

# Class entries that must exist once the patch has been compiled.
REQUIRED_CLASSES = (
    "androidx/media3/exoplayer/text/TextRenderer$Observer.class",
    "androidx/media3/exoplayer/text/TextRenderer$Stream.class",
    "androidx/media3/exoplayer/text/TextRenderer.class",
)

# Anchors proving the patch is present in the Java source.
SOURCE_ANCHORS = (
    "public interface Observer {",
    "public static final class Stream {",
    "public void setObserver(@Nullable Observer observer)",
    "observer.onSample(",
    "observer.onCues(",
)


def run(args: list[str]) -> int:
    print("+", " ".join(args), flush=True)
    return subprocess.run(args, cwd=ROOT).returncode


def check_source() -> bool:
    path = ROOT / TARGET
    if not path.is_file():
        print(f"FAIL {TARGET}: missing")
        return False
    text = path.read_text()
    missing = [anchor for anchor in SOURCE_ANCHORS if anchor not in text]
    if missing:
        print(f"FAIL {TARGET}: observer patch not applied (missing {len(missing)} anchor(s))")
        for anchor in missing:
            print(f"    - {anchor}")
        return False
    print(f"PASS {TARGET}: observer patch present ({len(SOURCE_ANCHORS)} anchors)")
    return True


def check_patch_file() -> bool:
    patch = ROOT / PATCH
    if not patch.is_file():
        print(f"FAIL {PATCH}: missing")
        return False
    # The patch must reverse-apply to the current tree, i.e. it is already in place.
    result = subprocess.run(
        ["patch", "-p1", "--dry-run", "--reverse", "-i", str(patch)],
        cwd=ROOT,
        capture_output=True,
        text=True,
    )
    if result.returncode != 0:
        print(f"FAIL {PATCH}: does not reverse-apply to the working tree")
        print(result.stdout, result.stderr)
        return False
    print(f"PASS {PATCH}: matches the working tree and can be reverted")
    return True


def verify_aar(path: Path) -> bool:
    if not path.is_file():
        print(f"FAIL {path}: missing")
        return False
    with zipfile.ZipFile(path) as aar:
        if "classes.jar" not in aar.namelist():
            print(f"FAIL {path}: no classes.jar")
            return False
        with zipfile.ZipFile(io.BytesIO(aar.read("classes.jar"))) as classes:
            names = set(classes.namelist())
    missing = [name for name in REQUIRED_CLASSES if name not in names]
    if missing:
        print(f"FAIL {path}: observer classes absent")
        for name in missing:
            print(f"    - {name}")
        return False
    print(f"PASS {path}: TextRenderer$Observer / TextRenderer$Stream present")
    return True


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--check", action="store_true", help="report whether the patch is applied")
    group.add_argument("--apply", action="store_true", help="apply the patch to the source tree")
    group.add_argument("--revert", action="store_true", help="remove the patch from the source tree")
    parser.add_argument(
        "--verify-aar",
        type=Path,
        nargs="+",
        metavar="AAR",
        help="assert that built AAR(s) contain the Observer API classes",
    )
    args = parser.parse_args()

    if not PATCH.is_file():
        print(f"missing patch file: {ROOT / PATCH}", file=sys.stderr)
        return 2

    if args.apply:
        if check_source():
            print("already applied; nothing to do")
        elif run(["patch", "-p1", "-i", str(PATCH)]) != 0:
            return 1
    elif args.revert:
        if not check_source():
            print("not applied; nothing to do")
        elif run(["patch", "-p1", "--reverse", "-i", str(PATCH)]) != 0:
            return 1

    ok = True
    if args.verify_aar:
        ok = all(verify_aar(ROOT / p if not p.is_absolute() else p) for p in args.verify_aar) and ok
    elif not args.apply and not args.revert:
        ok = check_source() and check_patch_file()

    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
