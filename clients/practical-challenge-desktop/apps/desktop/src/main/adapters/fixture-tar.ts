import { readdir, readFile, stat } from 'node:fs/promises';
import { join } from 'node:path';

/** One regular file of the archive. `path` is relative, POSIX, with no `.` or `..` segment. */
export interface TarEntry {
  readonly path: string;
  readonly data: Uint8Array;
  /** Permission bits, for example `0o644`. */
  readonly mode: number;
}

const BLOCK = 512;
const encoder = new TextEncoder();
/** 2026-01-01T00:00:00Z: a fixed time keeps the archive (and the commit built from it) reproducible. */
const FIXED_MTIME = 1_767_225_600;

function octal(value: number, digits: number): string {
  return `${value.toString(8).padStart(digits, '0')}\0`;
}

function assertSafePath(path: string): void {
  const segments = path.split('/');
  if (
    path === '' ||
    path.includes('\0') ||
    path.startsWith('/') ||
    segments.some((s) => s === '' || s === '.' || s === '..')
  ) {
    throw new RangeError(`unsafe archive path "${path}"`);
  }
}

/** Splits a path into the ustar `name` (at most 100 bytes) and `prefix` (at most 155 bytes). */
function splitPath(path: string): { name: string; prefix: string } {
  if (encoder.encode(path).length <= 100) return { name: path, prefix: '' };
  for (let i = path.indexOf('/'); i !== -1; i = path.indexOf('/', i + 1)) {
    const prefix = path.slice(0, i);
    const name = path.slice(i + 1);
    if (encoder.encode(name).length <= 100 && encoder.encode(prefix).length <= 155) {
      return { name, prefix };
    }
  }
  throw new RangeError(`archive path is too long for the ustar format: "${path}"`);
}

function put(block: Uint8Array, start: number, text: string, max: number): void {
  const bytes = encoder.encode(text);
  if (bytes.length > max) throw new RangeError('archive header field is too long');
  block.set(bytes, start);
}

function header(entry: TarEntry): Uint8Array {
  const block = new Uint8Array(BLOCK);
  const { name, prefix } = splitPath(entry.path);
  put(block, 0, name, 100);
  put(block, 100, octal(entry.mode & 0o7777, 7), 8);
  put(block, 108, octal(0, 7), 8); // uid: ignored by `tar -x --no-same-owner`
  put(block, 116, octal(0, 7), 8);
  put(block, 124, octal(entry.data.length, 11), 12);
  put(block, 136, octal(FIXED_MTIME, 11), 12);
  block.fill(0x20, 148, 156); // checksum counts as spaces while it is computed
  block[156] = 0x30; // regular file
  put(block, 257, 'ustar\0', 6);
  put(block, 263, '00', 2);
  put(block, 345, prefix, 155);
  const sum = block.reduce((total, byte) => total + byte, 0);
  put(block, 148, `${sum.toString(8).padStart(6, '0')}\0 `, 8);
  return block;
}

/** Builds an in-memory ustar archive of regular files (parent directories are implied). */
export function buildTar(entries: readonly TarEntry[]): Uint8Array {
  const parts: Uint8Array[] = [];
  for (const entry of entries) {
    assertSafePath(entry.path);
    parts.push(header(entry), entry.data);
    const padding = (BLOCK - (entry.data.length % BLOCK)) % BLOCK;
    if (padding > 0) parts.push(new Uint8Array(padding));
  }
  parts.push(new Uint8Array(BLOCK * 2)); // end of archive
  const out = new Uint8Array(parts.reduce((total, part) => total + part.length, 0));
  let offset = 0;
  for (const part of parts) {
    out.set(part, offset);
    offset += part.length;
  }
  return out;
}

export interface ReadFixtureOptions {
  /** Refuse a fixture bigger than this (default 8 MiB). */
  readonly maxBytes?: number;
  /** Refuse a fixture with more files than this (default 2000). */
  readonly maxFiles?: number;
}

/**
 * Reads a fixture directory into archive entries, sorted by path, all `0644` (the workspace
 * is for source files; the fixture carries no executables). A fixture is plain content: a `.git`
 * entry, a symbolic link or anything that is not a regular file or a directory is refused, so
 * what lands in the volume is exactly what the directory lists.
 */
export async function readFixtureFiles(
  dir: string,
  options: ReadFixtureOptions = {},
): Promise<TarEntry[]> {
  const maxBytes = options.maxBytes ?? 8 * 1024 * 1024;
  const maxFiles = options.maxFiles ?? 2000;
  const files: TarEntry[] = [];
  let total = 0;

  async function walk(absolute: string, relative: string): Promise<void> {
    for (const dirent of await readdir(absolute, { withFileTypes: true })) {
      const rel = relative === '' ? dirent.name : `${relative}/${dirent.name}`;
      if (dirent.name === '.git') {
        throw new Error(`the fixture must not contain a .git entry (${rel})`);
      }
      if (dirent.isSymbolicLink()) {
        throw new Error(`the fixture must not contain symbolic links (${rel})`);
      }
      const full = join(absolute, dirent.name);
      if (dirent.isDirectory()) {
        await walk(full, rel);
      } else if (dirent.isFile()) {
        total += (await stat(full)).size;
        if (total > maxBytes || files.length + 1 > maxFiles) {
          throw new Error('the fixture is too large');
        }
        files.push({ path: rel, data: await readFile(full), mode: 0o644 });
      } else {
        throw new Error(`the fixture must hold regular files only (${rel})`);
      }
    }
  }

  await walk(dir, '');
  if (files.length === 0) {
    throw new Error('the fixture directory is empty');
  }
  return files.sort((a, b) => (a.path < b.path ? -1 : a.path > b.path ? 1 : 0));
}
