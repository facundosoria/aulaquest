import { mkdir, mkdtemp, rm, symlink, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import { readTar } from './testing/tar-reader';
import { buildTar, readFixtureFiles, type TarEntry } from './fixture-tar';

const text = (value: string): Uint8Array => new TextEncoder().encode(value);

describe('buildTar', () => {
  it('writes a ustar archive another reader gets the same entries back from', () => {
    const entries: TarEntry[] = [
      { path: 'README.md', data: text('hello\n'), mode: 0o644 },
      { path: 'src/main/App.java', data: text('class App {}\n'), mode: 0o644 },
      { path: 'run.sh', data: text('#!/bin/sh\n'), mode: 0o755 },
    ];
    const tar = buildTar(entries);
    expect(tar.length % 512).toBe(0);
    expect(readTar(tar)).toEqual(
      entries.map((e) => ({ path: e.path, data: e.data, mode: e.mode })),
    );
  });

  it('is deterministic: same entries, same bytes', () => {
    const entries: TarEntry[] = [{ path: 'a.txt', data: text('a'), mode: 0o644 }];
    expect(buildTar(entries)).toEqual(buildTar(entries));
  });

  it('keeps long paths through the ustar prefix field', () => {
    const dir = 'a'.repeat(60) + '/' + 'b'.repeat(60) + '/' + 'c'.repeat(30);
    const path = `${dir}/file.txt`;
    expect(path.length).toBeGreaterThan(100);
    expect(readTar(buildTar([{ path, data: text('x'), mode: 0o644 }]))[0]?.path).toBe(path);
  });

  it('handles empty files and sizes that are not a multiple of 512', () => {
    const big = new Uint8Array(1300).fill(65);
    const out = readTar(
      buildTar([
        { path: 'empty', data: new Uint8Array(0), mode: 0o644 },
        { path: 'big', data: big, mode: 0o644 },
      ]),
    );
    expect(out[0]?.data.length).toBe(0);
    expect(out[1]?.data).toEqual(big);
  });

  it.each(['/abs.txt', '../escape.txt', 'a/../b.txt', 'a//b.txt', '', 'a\0b'])(
    'refuses the unsafe path %j',
    (path) => {
      expect(() => buildTar([{ path, data: text('x'), mode: 0o644 }])).toThrow(RangeError);
    },
  );

  it('refuses a path that cannot be split into ustar name and prefix', () => {
    expect(() => buildTar([{ path: 'x'.repeat(200), data: text('x'), mode: 0o644 }])).toThrow(
      RangeError,
    );
  });
});

describe('readFixtureFiles', () => {
  const created: string[] = [];
  afterEach(async () => {
    for (const dir of created.splice(0)) {
      await rm(dir, { recursive: true, force: true });
    }
  });

  async function fixtureDir(): Promise<string> {
    const dir = await mkdtemp(join(tmpdir(), 'tpiw8a-fixture-'));
    created.push(dir);
    return dir;
  }

  it('reads nested files sorted by path, as 0644', async () => {
    const dir = await fixtureDir();
    await mkdir(join(dir, 'src', 'main'), { recursive: true });
    await writeFile(join(dir, 'z.txt'), 'z');
    await writeFile(join(dir, 'src', 'main', 'A.java'), 'class A {}');
    await writeFile(join(dir, 'a.txt'), 'a');
    const files = await readFixtureFiles(dir);
    expect(files.map((f) => f.path)).toEqual(['a.txt', 'src/main/A.java', 'z.txt']);
    expect(files.every((f) => f.mode === 0o644)).toBe(true);
    expect(new TextDecoder().decode(files[1]?.data)).toBe('class A {}');
  });

  it('refuses a fixture that carries its own .git directory', async () => {
    const dir = await fixtureDir();
    await mkdir(join(dir, '.git'));
    await writeFile(join(dir, '.git', 'HEAD'), 'ref: refs/heads/main');
    await expect(readFixtureFiles(dir)).rejects.toThrow(/\.git/);
  });

  it('refuses an empty fixture and a missing directory', async () => {
    await expect(readFixtureFiles(await fixtureDir())).rejects.toThrow(/empty/i);
    await expect(readFixtureFiles(join(tmpdir(), 'tpiw8a-does-not-exist'))).rejects.toThrow();
  });

  it('refuses symbolic links', async () => {
    const dir = await fixtureDir();
    await writeFile(join(dir, 'real.txt'), 'x');
    try {
      await symlink(join(dir, 'real.txt'), join(dir, 'link.txt'));
    } catch {
      return; // symlinks need a privilege on some Windows setups: nothing to prove there
    }
    await expect(readFixtureFiles(dir)).rejects.toThrow(/link/i);
  });

  it('refuses a fixture over the size limit', async () => {
    const dir = await fixtureDir();
    await writeFile(join(dir, 'big.bin'), new Uint8Array(1024));
    await expect(readFixtureFiles(dir, { maxBytes: 512 })).rejects.toThrow(/too large/i);
  });
});
