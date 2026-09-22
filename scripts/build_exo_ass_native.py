#!/usr/bin/env python3
"""Build the standalone API-24 libexo_ass.so JNI bridge from the pinned source graph.

The normal Gradle build never invokes this: the repository already ships a prebuilt
``libexo_ass.so`` (see ``third_party/exo-ass-native/build-provenance.json``). Run this
script only when the bridge, the font stack, or the NDK needs to change.

Pipeline:

1. read ``third_party/exo-ass-lock.json`` for the pinned commits / archive checksums
2. cross-compile freetype2, fribidi, harfbuzz, libxml2, fontconfig and libass as static
   archives with Meson against the pinned Android NDK
3. build ``third_party/exo-ass-native`` with CMake and link the archives into
   ``libexo_ass.so`` (JNI entry points bound to ``androidx.media3.exoplayer.libass.AssNative``)
4. with ``--install``, copy the stripped library into
   ``libraries/exoplayer_libass/src/main/jniLibs/<abi>/`` and merge that ABI's record into
   ``MANIFEST.sha256`` / ``build-provenance.json``

The ABI list comes from ``third_party/exo-ass-lock.json`` (``android.abis``). Run the script
once per ABI: ``--install`` merges into the existing records instead of overwriting them, so the
derived ``arm64-v8a`` artifact is preserved while ``armeabi-v7a`` is built from source.

No MPV or FFmpeg objects or prefixes are used.
"""

import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import platform
import shutil
import subprocess
import tarfile

ROOT = Path(__file__).resolve().parents[1]
NATIVE = ROOT / "third_party/exo-ass-native"
JNI_LIBS = ROOT / "libraries/exoplayer_libass/src/main/jniLibs"
LOCK_PATH = ROOT / "third_party/exo-ass-lock.json"
ABIS = tuple(json.loads(LOCK_PATH.read_text())["android"]["abis"])
ABI_TARGETS = {
    "arm64-v8a": {
        "triple": "aarch64-linux-android",
        "cpu_family": "aarch64",
        "cpu": "aarch64",
    },
    "armeabi-v7a": {
        "triple": "armv7a-linux-androideabi",
        "cpu_family": "arm",
        "cpu": "armv7a",
    },
}


def run(args, **kwargs):
    print("+", " ".join(map(str, args)), flush=True)
    subprocess.run(list(map(str, args)), check=True, **kwargs)


def extract(archive, target):
    # Source archives are pinned, but reject escaping paths and links as well.
    target.mkdir(parents=True, exist_ok=True)
    with tarfile.open(fileobj=io.BytesIO(archive)) as tar:
        for member in tar.getmembers():
            path = Path(member.name)
            if path.is_absolute() or ".." in path.parts:
                raise ValueError("unsafe source archive path")
            if member.issym() or member.islnk():
                link = Path(member.linkname)
                if link.is_absolute() or ".." in link.parts:
                    raise ValueError("unsafe source archive link")
        tar.extractall(target)


def sdk_root():
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk:
        for line in (ROOT / "local.properties").read_text().splitlines():
            if line.startswith("sdk.dir="):
                sdk = line.split("=", 1)[1]
    if not sdk:
        raise ValueError("Set ANDROID_HOME to the installed Android SDK")
    return Path(sdk)


def sha_file(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def abi_of_artifact(rel_path):
    parent = Path(rel_path).parent.name
    return parent if parent in ABIS else None


def record_manifest(abi, artifact_rel, digest):
    """Merges one ABI into MANIFEST.sha256 while keeping every other ABI's line."""
    entries = {}
    manifest = NATIVE / "MANIFEST.sha256"
    if manifest.is_file():
        for line in manifest.read_text().splitlines():
            if not line.strip():
                continue
            old_digest, old_rel = line.split(None, 1)
            old_rel = old_rel.strip()
            old_abi = abi_of_artifact(old_rel)
            if old_abi is not None:
                entries[old_abi] = (old_digest, old_rel)
    entries[abi] = (digest, artifact_rel)
    manifest.write_text("".join(
        entries[name][0] + "  " + entries[name][1] + "\n" for name in sorted(entries)))


def record_provenance(abi, artifact_rel, digest, size, prefix, lock, toolchain, jobs):
    """Merges one ABI into build-provenance.json, migrating the legacy single-artifact layout."""
    path = NATIVE / "build-provenance.json"
    data = json.loads(path.read_text()) if path.is_file() else {}
    artifacts = data.get("artifacts")
    if not isinstance(artifacts, dict):
        artifacts = {}
        legacy = data.pop("artifact", None)
        if legacy:
            legacy["build"] = "derived-from-reference"
            if "derivation" in data:
                legacy["derivation"] = data.pop("derivation")
            for moved in ("static_archives", "compiler", "tools", "rebuild"):
                if moved in data:
                    legacy[moved] = data.pop(moved)
            legacy_abi = abi_of_artifact(legacy["path"])
            if legacy_abi is not None:
                artifacts[legacy_abi] = legacy
    artifacts[abi] = {
        "path": artifact_rel,
        "sha256": digest,
        "bytes": size,
        "build": "from-source",
        "static_archives": {entry.name: sha_file(entry)
                            for entry in sorted((prefix / "lib").glob("*.a"))},
        "compiler": subprocess.check_output([str(toolchain / "bin/clang"), "--version"],
                                            text=True).strip(),
        "tools": {name: subprocess.check_output([name, "--version"], text=True).splitlines()[0]
                  for name in ["cmake", "meson", "ninja"]},
        "rebuild": "python3 scripts/build_exo_ass_native.py --abi " + abi + " --jobs " + str(jobs)
                   + " --install",
    }
    inputs = [LOCK_PATH, Path(__file__).resolve(), NATIVE / "CMakeLists.txt",
              NATIVE / "exo_ass.cpp", NATIVE / "mask_copy.h"]
    merged = {
        "schema": 2,
        "android": lock["android"],
        "jni_contract": data.get("jni_contract",
                                 "Java_androidx_media3_exoplayer_libass_AssNative_*"),
        "artifacts": {name: artifacts[name] for name in sorted(artifacts)},
        "inputs": {str(entry.relative_to(ROOT)): sha_file(entry) for entry in inputs},
        "sources": {name: source.get("commit") or source["sha256"]
                    for name, source in lock["sources"].items()},
        "licenses": {str(entry.relative_to(NATIVE)): sha_file(entry)
                     for entry in sorted((NATIVE / "licenses").rglob("*")) if entry.is_file()},
        "cache_note": data.get(
            "cache_note",
            "Source caches supply fixed Git objects only; all static archives belong to this"
            " independent build."),
    }
    for leftover, value in data.items():
        merged.setdefault(leftover, value)
    path.write_text(json.dumps(merged, indent=2) + "\n")


def main():
    parser = argparse.ArgumentParser(description=__doc__,
                                     formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--work-dir", type=Path, default=ROOT / "build/exo-ass-native")
    parser.add_argument("--source-cache", type=Path)
    parser.add_argument("--download-cache", type=Path)
    parser.add_argument("--jobs", type=int, default=min(os.cpu_count() or 4, 8))
    parser.add_argument("--abi", choices=ABIS, default="arm64-v8a")
    parser.add_argument("--only",
                        help="Comma-separated subset of third_party/exo-ass-lock.json sources to "
                             "build; the default is every source. Build one library per invocation "
                             "when the environment caps the number of file deletions per turn.")
    parser.add_argument("--install", action="store_true")
    parser.add_argument("--dependencies-only", action="store_true")
    parser.add_argument("--jni-only", action="store_true",
                        help="Reuse this independent build's verified source stamps and static archives")
    args = parser.parse_args()

    lock = json.loads(LOCK_PATH.read_text())
    if args.abi not in lock["android"]["abis"]:
        raise ValueError("ABI not covered by third_party/exo-ass-lock.json: " + args.abi)

    selected = None
    if args.only:
        selected = {name.strip() for name in args.only.split(",") if name.strip()}
        unknown = sorted(selected - set(lock["sources"]))
        if unknown:
            raise ValueError("Unknown source in --only: " + ", ".join(unknown))

    work = args.work_dir.resolve()
    work.mkdir(parents=True, exist_ok=True)

    ndk = sdk_root() / "ndk" / lock["android"]["ndk"]
    if lock["android"]["ndk"] not in (ndk / "source.properties").read_text():
        raise ValueError("NDK identity mismatch")
    host = "darwin-x86_64" if platform.system() == "Darwin" else "linux-x86_64"
    toolchain = ndk / "toolchains/llvm/prebuilt" / host

    api = str(lock["android"]["api"])
    target = ABI_TARGETS[args.abi]

    prefix = work / args.abi / "prefix"
    prefix.mkdir(parents=True, exist_ok=True)
    cross = work / (args.abi + ".ini")
    cross.write_text("\n".join([
        "[binaries]",
        "c = '" + str(toolchain / "bin" / (target["triple"] + api + "-clang")) + "'",
        "cpp = '" + str(toolchain / "bin" / (target["triple"] + api + "-clang++")) + "'",
        "ar = '" + str(toolchain / "bin/llvm-ar") + "'",
        "strip = '" + str(toolchain / "bin/llvm-strip") + "'",
        "pkg-config = 'pkg-config'",
        "[host_machine]", "system = 'android'", "cpu_family = '" + target["cpu_family"] + "'",
        "cpu = '" + target["cpu"] + "'", "endian = 'little'",
        "[properties]", "needs_exe_wrapper = true",
        "pkg_config_libdir = ['" + str(prefix / "lib/pkgconfig") + "']",
        "[built-in options]", "default_library = 'static'", "b_staticpic = true",
        "buildtype = 'release'", "wrap_mode = 'nodownload'",
        "c_args = ['-fvisibility=hidden', '-ffunction-sections', '-fdata-sections']",
        "cpp_args = ['-fvisibility=hidden', '-ffunction-sections', '-fdata-sections']",
        "",
    ]))

    env = os.environ.copy()
    env.pop("CC", None)
    env.pop("CXX", None)
    env["PKG_CONFIG_LIBDIR"] = str(prefix / "lib/pkgconfig")
    env["PKG_CONFIG_PATH"] = ""

    sources = {}
    for name, source in lock["sources"].items():
        if selected is not None and name not in selected:
            continue
        dest = work / "sources" / name
        stamp = work / "sources" / (name + ".identity")
        identity = source.get("commit") or source["sha256"]
        if not stamp.exists() or stamp.read_text() != identity:
            if dest.exists():
                raise ValueError("Refusing to overwrite an unverified source directory: " + str(dest))
            if "commit" in source:
                cache = args.source_cache / name if args.source_cache else None
                if cache and cache.is_dir():
                    actual = subprocess.check_output([
                        "git", "-C", str(cache), "rev-parse", source["commit"] + "^{commit}"
                    ], text=True).strip()
                    if actual != source["commit"]:
                        raise ValueError("Source cache identity mismatch")
                else:
                    cache = work / "git" / name
                    if not cache.exists():
                        run(["git", "clone", "--no-checkout", source["repo"], cache])
                    run(["git", "-C", cache, "cat-file", "-e", source["commit"] + "^{commit}"])
                archive = subprocess.check_output([
                    "git", "-C", str(cache), "archive", "--format=tar", source["commit"]
                ])
                extract(archive, dest)
            else:
                archive_path = args.download_cache / source["filename"] if args.download_cache else None
                if not archive_path or not archive_path.exists():
                    archive_path = work / source["filename"]
                    if not archive_path.exists():
                        run(["curl", "-L", "--fail", "--retry", "2", source["url"], "-o", archive_path])
                archive = archive_path.read_bytes()
                if hashlib.sha256(archive).hexdigest() != source["sha256"]:
                    raise ValueError("Source archive checksum mismatch: " + name)
                unpacked = work / "sources" / (name + "-unpack")
                extract(archive, unpacked)
                roots = list(unpacked.iterdir())
                if len(roots) != 1 or not roots[0].is_dir():
                    raise ValueError("Unexpected source archive layout")
                roots[0].rename(dest)
            stamp.write_text(identity)
        sources[name] = dest
        if args.jni_only:
            archive_name = "lib" + {"freetype2": "freetype"}.get(name, name).removeprefix("lib") + ".a"
            if not (prefix / "lib" / archive_name).is_file():
                raise ValueError("Missing independently built static archive: " + name)
            continue
        if name == "libass":
            # The exported source has no .git. Meson's vcs_tag would otherwise describe the
            # enclosing worktree instead of the pinned libass commit.
            meson_file = dest / "meson.build"
            content = meson_file.read_text()
            original_stamp = "conf.set('CONFIG_SOURCEVERSION', '\"meson, commit: @VCS_TAG@\"')"
            locked_stamp = "conf.set('CONFIG_SOURCEVERSION', '\"meson, locked commit: " + identity + "\"')"
            if original_stamp in content:
                meson_file.write_text(content.replace(original_stamp, locked_stamp, 1))
            elif locked_stamp not in content:
                raise ValueError("Unexpected libass source-version configuration")
        build = work / args.abi / name
        command = ["meson", "setup", build, dest, "--cross-file", cross,
                   "--prefix", prefix, "--libdir", "lib"] + source["meson_options"]
        if (build / "build.ninja").exists():
            command.append("--reconfigure")
        run(command, env=env)
        run(["ninja", "-C", build, "-j", args.jobs], env=env)
        run(["ninja", "-C", build, "install"], env=env)

    if args.dependencies_only:
        return

    build = work / args.abi / "jni"
    run(["cmake", "-S", NATIVE, "-B", build, "-G", "Ninja",
         "-DCMAKE_TOOLCHAIN_FILE=" + str(ndk / "build/cmake/android.toolchain.cmake"),
         "-DANDROID_ABI=" + args.abi, "-DANDROID_PLATFORM=android-" + api,
         "-DANDROID_STL=" + lock["android"]["stl"], "-DCMAKE_BUILD_TYPE=Release",
         "-DASS_PREFIX=" + str(prefix)])
    run(["cmake", "--build", build, "-j", args.jobs])

    lib = build / "libexo_ass.so"
    run([toolchain / "bin/llvm-strip", "--strip-unneeded", lib])
    digest = hashlib.sha256(lib.read_bytes()).hexdigest()
    print(args.abi + " libexo_ass.so SHA-256 " + digest)

    if not args.install:
        return

    output = JNI_LIBS / args.abi
    output.mkdir(parents=True, exist_ok=True)
    shutil.copy2(lib, output / lib.name)
    for name, source in lock["sources"].items():
        source_dir = sources.get(name, work / "sources" / name)
        if not source_dir.is_dir():
            print("SKIP licenses for a source that is not part of this invocation: " + name)
            continue
        for license_path in source["licenses"]:
            target = NATIVE / "licenses" / name / license_path
            target.parent.mkdir(parents=True, exist_ok=True)
            # Preserve notice text while making generated copies pass repository whitespace
            # checks. Hash the installed form below so source/build provenance stays coherent.
            notice = (source_dir / license_path).read_bytes()
            notice = b"\n".join(line.rstrip(b" \t\r") for line in notice.split(b"\n"))
            target.write_bytes(notice.rstrip(b"\n") + b"\n")

    artifact_rel = str((output / lib.name).relative_to(ROOT))
    record_manifest(args.abi, artifact_rel, digest)
    record_provenance(args.abi, artifact_rel, digest, lib.stat().st_size, prefix, lock, toolchain,
                      args.jobs)


if __name__ == "__main__":
    main()
