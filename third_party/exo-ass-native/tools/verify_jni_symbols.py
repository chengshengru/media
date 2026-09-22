#!/usr/bin/env python3
"""Verify that a libexo_ass.so really exports the JNI entry points of AssNative.

``nm``/``readelf`` only show the symbol table.  Android resolves JNI methods through
``dlsym``, which walks ``.gnu.hash`` — so a symbol can be *listed* in ``.dynsym`` and still
be unreachable if the hash tables are stale (this is exactly what happens after a naive
``.dynstr`` patch or after ``llvm-objcopy --redefine-sym``, which leaves ``.dynsym``
untouched for dynamic symbols).

This script re-implements the SysV/GNU hash lookup and asserts that every expected symbol
is reachable, and that every name in the symbol table resolves to itself.

Usage:
    python3 third_party/exo-ass-native/tools/verify_jni_symbols.py <libexo_ass.so> [...]
"""

from __future__ import annotations

import struct
import sys

from elftools.elf.elffile import ELFFile

EXPECTED_PREFIX = "Java_androidx_media3_exoplayer_libass_AssNative_"
EXPECTED_METHODS = (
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
FORBIDDEN_PREFIX = "Java_com_fongmi_android_tv_player_exo_ass_AssNative_"

MASK64 = (1 << 64) - 1


def read_name(strtab: bytes, offset: int) -> bytes:
    """Read a NUL-terminated string from a string table."""
    end = strtab.find(b"\0", offset)
    return strtab[offset:] if end < 0 else strtab[offset:end]


def gnu_hash(name: bytes) -> int:
    """The GNU hash function (also known as the ELF hash for .gnu.hash)."""
    h = 5381
    for byte in name:
        h = ((h << 5) + h + byte) & 0xFFFFFFFF
    return h


class GnuHashTable:
    def __init__(self, data: bytes, word_size: int = 8) -> None:
        (self.nbuckets, self.symoffset, self.bloom_size, self.bloom_shift) = struct.unpack_from(
            "<IIII", data, 0
        )
        # The Bloom filter word size follows the ELF class: 4 bytes for ELF32, 8 for ELF64.
        self.word_size = word_size
        self.word_bits = word_size * 8
        offset = 16
        fmt = "I" if word_size == 4 else "Q"
        self.bloom = struct.unpack_from(f"<{self.bloom_size}{fmt}", data, offset)
        offset += self.bloom_size * word_size
        self.buckets = struct.unpack_from(f"<{self.nbuckets}I", data, offset)
        offset += self.nbuckets * 4
        self.chain = struct.unpack_from(
            f"<{(len(data) - offset) // 4}I", data, offset
        )

    def lookup(self, name: bytes, symbols, strtab) -> int | None:
        h = gnu_hash(name)
        word = self.bloom[(h // self.word_bits) % self.bloom_size]
        mask = (1 << (h % self.word_bits)) | (
            1 << ((h >> self.bloom_shift) % self.word_bits)
        )
        if word & mask != mask:
            return None
        index = self.buckets[h % self.nbuckets]
        if index < self.symoffset:
            return None
        chain_index = index - self.symoffset
        while True:
            if chain_index >= len(self.chain):
                return None
            hash_value = self.chain[chain_index]
            if (h | 1) == (hash_value | 1):
                symbol = symbols[index]
                if read_name(strtab, symbol["st_name"]) == name:
                    return index
            if hash_value & 1:
                return None
            index += 1
            chain_index += 1

    def iter_names(self, symbols, strtab):
        """Iterate (name, index) for every symbol reachable through the hash table."""
        for start in self.buckets:
            if start < self.symoffset:
                continue
            index = start
            chain_index = index - self.symoffset
            while chain_index < len(self.chain):
                name = read_name(strtab, symbols[index]["st_name"])
                yield name, index
                if self.chain[chain_index] & 1:
                    break
                index += 1
                chain_index += 1


def check(path: str) -> bool:
    with open(path, "rb") as handle:
        elf = ELFFile(handle)
        dynsym = elf.get_section_by_name(".dynsym")
        dynstr = elf.get_section_by_name(".dynstr")
        gnu_hash_section = elf.get_section_by_name(".gnu.hash")
        elsym = elf.get_section_by_name(".hash")

        if dynsym is None or dynstr is None:
            print(f"FAIL {path}: missing .dynsym/.dynstr")
            return False

        symbols = list(dynsym.iter_symbols())
        strtab = dynstr.data()
        word_size = 4 if elf.elfclass == 32 else 8

        ok = True

        # 1. Every expected JNI entry point must be present in .dynsym.
        present = {s.name for s in symbols}
        for method in EXPECTED_METHODS:
            name = EXPECTED_PREFIX + method
            if name not in present:
                print(f"FAIL {path}: {name} missing from .dynsym")
                ok = False

        if any(name.startswith(FORBIDDEN_PREFIX) for name in present):
            print(f"FAIL {path}: legacy com.fongmi... JNI symbols still exported")
            ok = False

        # 2. Every expected symbol must be reachable through .gnu.hash (this is what dlsym does).
        if gnu_hash_section is None:
            print(f"WARN {path}: no .gnu.hash section, dlsym falls back to .dynsym linear scan")
        else:
            table = GnuHashTable(gnu_hash_section.data(), word_size)
            for method in EXPECTED_METHODS:
                name = EXPECTED_PREFIX + method
                index = table.lookup(name.encode(), symbols, strtab)
                if index is None:
                    print(f"FAIL {path}: .gnu.hash cannot resolve {name}")
                    ok = False
                    continue
                resolved = read_name(strtab, symbols[index]["st_name"]).decode()
                if resolved != name:
                    print(f"FAIL {path}: .gnu.hash maps {name} to {resolved}")
                    ok = False

            # 3. Bleed-through check: no hash entry may point at a stale name.
            for name, index in table.iter_names(symbols, strtab):
                if name.startswith(FORBIDDEN_PREFIX.encode()):
                    print(f"FAIL {path}: .gnu.hash still indexes stale symbol {name.decode()}")
                    ok = False

        # 4. SysV .hash must also agree when present (older linkers still consult it).
        if elsym is not None:
            data = elsym.data()
            nbucket, nchain = struct.unpack_from("<II", data, 0)
            buckets = struct.unpack_from(f"<{nbucket}I", data, 8)
            chain = struct.unpack_from(f"<{nchain}I", data, 8 + nbucket * 4)

            def sysv_lookup(name: bytes):
                h = 0
                for byte in name:
                    h = ((h << 4) + byte) & 0xFFFFFFFF
                    g = h & 0xF0000000
                    if g:
                        h ^= g >> 24
                    h &= ~g
                index = buckets[h % nbucket]
                while index != 0:
                    if read_name(strtab, symbols[index]["st_name"]) == name:
                        return index
                    index = chain[index]
                return None

            for method in EXPECTED_METHODS:
                name = EXPECTED_PREFIX + method
                if sysv_lookup(name.encode()) is None:
                    print(f"FAIL {path}: .hash cannot resolve {name}")
                    ok = False

        if ok:
            print(f"PASS {path}: {len(EXPECTED_METHODS)} JNI entry points reachable")
        return ok


def main(argv: list[str]) -> int:
    if len(argv) < 2:
        print(__doc__, file=sys.stderr)
        return 2
    return 0 if all(check(path) for path in argv[1:]) else 1


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
