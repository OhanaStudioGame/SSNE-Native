#!/usr/bin/env python3
"""Compiles the C++ that ssne-recomp wrote from a main.dol into the "game file" the Android app loads.

The result holds code translated from the game: it is for the owner of that disc only, never for a repository.

  make-game-library.py <main.dol> <recompiled dir> <output .jeu> --work <dir> [--host]
"""
import argparse
import concurrent.futures
import hashlib
import os
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent.parent
DOLS = {'e213c0bfddafab8b2813e08f9cd8cd289ef4a4df': 'G3BP9G'}
EXPORTS = ['ssne_game_abi', 'g_ssne_funcs', 'g_ssne_func_count', 'g_ssne_entry']
ABI_HEADERS = ['ppc_context.h', 'recomp_hooks.h']


def run(*command):
    subprocess.run([str(c) for c in command], check=True)


def abi():
    digest = hashlib.sha256()
    for name in ABI_HEADERS:
        digest.update((ROOT / 'runtime/include/ssne' / name).read_bytes())
    return digest.hexdigest()[:16]


def game_context(text):
    """The engine's header, with guest memory accessed through functions the IR pass below can recognize."""
    text, count = re.subn(r'extern uint8_t\* g_ram;', 'extern uint8_t* const g_ram;', text)
    helpers = ''
    for bits in (16, 32, 64):
        helpers += (f'typedef uint{bits}_t una{bits} __attribute__((aligned(1)));\n'
                    f'inline uint{bits}_t guest_get{bits}(const uint8_t* p) {{ return *reinterpret_cast<const una{bits}*>(p); }}\n'
                    f'inline void guest_put{bits}(uint8_t* p, uint{bits}_t v) {{ *reinterpret_cast<una{bits}*>(p) = v; }}\n')
        text, n = re.subn(rf'uint{bits}_t v; memcpy\(&v, ssne::host_ptr\(a\), \d\); return SSNE_BSWAP{bits}\(v\);',
                          f'return SSNE_BSWAP{bits}(guest_get{bits}(ssne::host_ptr(a)));', text)
        text, m = re.subn(rf'v = SSNE_BSWAP{bits}\(v\); memcpy\(ssne::host_ptr\(a\), &v, \d\);',
                          f'guest_put{bits}(ssne::host_ptr(a), SSNE_BSWAP{bits}(v));', text)
        count += n + m
    text, n = re.subn(r'return \*ssne::host_ptr\(a\);', 'return guest_get8(ssne::host_ptr(a));', text)
    text, m = re.subn(r'\*ssne::host_ptr\(a\) = v;', 'guest_put8(ssne::host_ptr(a), v);', text)
    helpers += ('inline uint8_t guest_get8(const uint8_t* p) { return *p; }\n'
                'inline void guest_put8(uint8_t* p, uint8_t v) { *p = v; }\n')
    text, k = re.subn(r'inline uint8_t mem_read8\(', lambda found: helpers + found.group(0), text)
    text, q = re.subn(r'inline uint32_t cntlzw\(uint32_t v\) \{.*?\n\}', 'inline uint32_t cntlzw(uint32_t v) { return v ? uint32_t(__builtin_clz(v)) : 32; }',
                      text, flags=re.S)
    if count + n + m + k + q != 11:
        sys.exit('ppc_context.h changed: the game memory helpers were not recognized')
    return text


def separate_guest_memory(text):
    numbers = [int(n) for n in re.findall(r'^!(\d+) = ', text, re.M)]
    root = re.search(r'^!(\d+) = !{!"omnipotent char", ', text, re.M)
    if not root:
        return text
    guest, tag = max(numbers) + 1, max(numbers) + 2
    lines, inside = [], False
    for line in text.split('\n'):
        if line.startswith('define '):
            inside = bool(re.search(r'@_Z\d+guest_(get|put)\d+', line))
        elif line == '}':
            inside = False
        elif inside:
            access = re.search(r'^\s+(?:%\d+ = load i\d+, ptr (%\d+)|store i\d+ %\d+, ptr (%\d+))', line)
            pointer = access and (access.group(1) or access.group(2))
            if pointer and lines[-1].lstrip().startswith(f'{pointer} = load ptr') or \
                    pointer and any(previous.lstrip().startswith(f'{pointer} = load ptr') for previous in lines[-2:]):
                line = re.sub(r', !tbaa !\d+', '', line) + f', !tbaa !{tag}'
        lines.append(line)
    lines += [f'!{guest} = !{{!"guest memory", !{root.group(1)}, i64 0}}', f'!{tag} = !{{!{guest}, !{guest}, i64 0}}', '']
    return '\n'.join(lines)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('dol', type=pathlib.Path)
    parser.add_argument('recompiled', type=pathlib.Path)
    parser.add_argument('output', type=pathlib.Path)
    parser.add_argument('--work', type=pathlib.Path, required=True)
    parser.add_argument('--host', action='store_true')
    parser.add_argument('--clang', default='clang++')
    args = parser.parse_args()
    disc = DOLS.get(hashlib.sha1(args.dol.read_bytes()).hexdigest())
    if not disc:
        sys.exit('unsupported main.dol')
    objects = args.work / ('host' if args.host else 'android')
    include = args.work / 'include' / 'ssne'
    objects.mkdir(parents=True, exist_ok=True)
    include.mkdir(parents=True, exist_ok=True)
    original = ROOT / 'runtime/include/ssne'
    for name in ['ppc_context.h', 'recomp_hooks.h', 'scheduler.h']:
        text = (original / name).read_text()
        text = game_context(text) if name == 'ppc_context.h' else text
        if not (include / name).exists() or (include / name).read_text() != text:
            (include / name).write_text(text)
    stamp = args.work / 'abi.cpp'
    text = f'extern "C" __attribute__((used)) const char ssne_game_abi[] = "{disc}-{abi()}";\n'
    if not stamp.exists() or stamp.read_text() != text:
        stamp.write_text(text)
    target = ['-fPIC'] if args.host else ['--target=aarch64-linux-android29', '-fPIC', '-mcpu=cortex-a76', '-ffixed-x18']
    flags = target + ['-std=c++20', '-O2', '-w', '-fsigned-char', '-fwrapv', '-ffp-contract=off', '-fno-math-errno', '-fno-threadsafe-statics',
                      '-fno-rtti', '-funwind-tables', '-fno-stack-protector', '-fno-semantic-interposition']
    includes = ['-nostdinc++', '-isystem', ROOT / 'android/game-headers', '-I', args.work / 'include', '-I', args.recompiled]
    if not args.host:
        includes = ['-nostdlibinc'] + includes
    newest = max(f.stat().st_mtime for f in [*include.iterdir(), pathlib.Path(__file__)])
    sources = sorted(args.recompiled.glob('*.cpp')) + [stamp]

    def compile_one(source):
        result = objects / (source.stem + '.o')
        if not result.exists() or result.stat().st_mtime < max(newest, source.stat().st_mtime):
            plain = objects / (source.stem + '.ll')
            run(args.clang, *flags, *includes, '-S', '-emit-llvm', '-Xclang', '-disable-llvm-passes', source, '-o', plain)
            plain.write_text(separate_guest_memory(plain.read_text()))
            run(args.clang, *flags, '-c', plain, '-o', result)
            plain.unlink()
        return result

    with concurrent.futures.ThreadPoolExecutor(os.cpu_count()) as pool:
        files = list(pool.map(compile_one, sources))
    script = objects / 'exports.map'
    script.write_text('{ global: ' + ' '.join(f'{name};' for name in EXPORTS) + ' local: *; };\n')
    link = ['-shared', f'-Wl,--version-script={script}', '-Wl,-O2', '-Wl,-soname,libgame.so', '-s', '-fuse-ld=lld', '-nostdlib']
    if args.host:
        run(args.clang, *link, *files, '-o', args.output)
        return
    listing = subprocess.run(['llvm-nm', '-u', *map(str, files)], check=True, capture_output=True, text=True).stdout
    defined = subprocess.run(['llvm-nm', '--defined-only', '-g', *map(str, files)], check=True, capture_output=True, text=True).stdout
    missing = set(re.findall(r'\bU (\S+)', listing)) - set(re.findall(r' [A-Z] (\S+)', defined))
    system = {'libc.so': {'memcpy', 'memset', 'memmove'}, 'libm.so': {'sqrt'}}
    engine = missing - system['libc.so'] - system['libm.so']
    listed = (ROOT / 'android/tools/engine-symbols.txt')
    listed.write_text('\n'.join(sorted(engine)) + '\n')
    data = {'_ZN4ssne5g_ramE', '_ZN4ssne14g_locked_cacheE', '_ZN4ssne13g_irq_pendingE'}
    libraries = []
    for name, symbols in {**system, 'libmain.so': engine}.items():
        needed = sorted(symbols & missing)
        if not needed:
            continue
        source, stub = objects / (name + '.c'), objects / name
        source.write_text(''.join(f'char {s}[8];\n' if s in data else f'void {s}(void) {{}}\n' for s in needed))
        run('clang', '--target=aarch64-linux-android29', '-ffreestanding', '-fno-builtin', '-w', '-shared', '-fPIC', '-nostdlib',
            '-fuse-ld=lld', f'-Wl,-soname,{name}', source, '-o', stub)
        libraries.append(stub)
    run(args.clang, '--target=aarch64-linux-android29', *link, '-Wl,-z,max-page-size=16384', '-Wl,--no-undefined', '-Wl,--hash-style=gnu',
        *files, *libraries, '-o', args.output)
    with open(args.output, 'ab') as out:
        out.write(f'OHANA-SAM:{disc}-{abi()}\n'.encode())
    print('engine symbols:', ' '.join(sorted(engine)))
    print(args.output, args.output.stat().st_size)


if __name__ == '__main__':
    main()
