import { describe, expect, it, vi } from 'vitest';
import { AUTHORING_LIMITS } from '@tpi/contracts';
import {
  readStarterBytes,
  readStarterFile,
  readStarterUpload,
  type StarterFiles,
} from './starter-file';

const bytes = (text: string): Uint8Array => new TextEncoder().encode(text);

function spied(content: Uint8Array, size = content.byteLength, isFile = true) {
  const stat = vi.fn(() => Promise.resolve({ size, isFile }));
  const readFile = vi.fn(() => Promise.resolve(content));
  const api: StarterFiles = { stat, readFile };
  return { api, stat, readFile };
}

const files = (...args: Parameters<typeof spied>): StarterFiles => spied(...args).api;

describe('readStarterFile', () => {
  it('reads a .java file and returns its name without directories', async () => {
    expect(await readStarterFile('C:\\work\\Main.java', files(bytes('class Main {}')))).toEqual({
      kind: 'picked',
      name: 'Main.java',
      content: 'class Main {}',
    });
    expect((await readStarterFile('/home/a/Main.JAVA', files(bytes('x')))).kind).toBe('picked');
  });

  it('refuses another extension without touching the disk', async () => {
    const f = spied(bytes('x'));
    expect(await readStarterFile('notes.txt', f.api)).toEqual({
      kind: 'invalid',
      reason: 'not-java',
    });
    expect(f.stat).not.toHaveBeenCalled();
  });

  it('refuses by size BEFORE reading', async () => {
    const f = spied(bytes('x'), AUTHORING_LIMITS.maxStarterBytes + 1);
    expect(await readStarterFile('Main.java', f.api)).toEqual({
      kind: 'too-large',
      maxBytes: AUTHORING_LIMITS.maxStarterBytes,
    });
    expect(f.readFile).not.toHaveBeenCalled();
  });

  it('checks the size again after reading', async () => {
    const big = new Uint8Array(AUTHORING_LIMITS.maxStarterBytes + 1).fill(97);
    expect(await readStarterFile('Main.java', files(big, 10))).toMatchObject({ kind: 'too-large' });
  });

  it('accepts a file of exactly the limit', async () => {
    const edge = new Uint8Array(AUTHORING_LIMITS.maxStarterBytes).fill(97);
    expect((await readStarterFile('Main.java', files(edge))).kind).toBe('picked');
  });

  it('refuses binary content and invalid UTF-8', async () => {
    expect(await readStarterFile('Main.java', files(Uint8Array.of(97, 0, 98)))).toEqual({
      kind: 'invalid',
      reason: 'not-text',
    });
    expect(await readStarterFile('Main.java', files(Uint8Array.of(0xff, 0xfe, 0x41)))).toEqual({
      kind: 'invalid',
      reason: 'not-text',
    });
  });

  it('refuses a directory and a failing read', async () => {
    expect(await readStarterFile('Main.java', files(bytes('x'), 1, false))).toEqual({
      kind: 'invalid',
      reason: 'unreadable',
    });
    const broken: StarterFiles = {
      stat: () => Promise.reject(new Error('EACCES')),
      readFile: () => Promise.resolve(bytes('x')),
    };
    expect(await readStarterFile('Main.java', broken)).toEqual({
      kind: 'invalid',
      reason: 'unreadable',
    });
  });
});

describe('readStarterBytes and readStarterUpload', () => {
  it('validates bytes exactly like the path version', () => {
    expect(readStarterBytes('Main.java', bytes('class Main {}'))).toEqual({
      kind: 'picked',
      name: 'Main.java',
      content: 'class Main {}',
    });
    expect(readStarterBytes('notes.txt', bytes('x'))).toEqual({
      kind: 'invalid',
      reason: 'not-java',
    });
    expect(readStarterBytes('Main.java', Uint8Array.of(97, 0, 98))).toEqual({
      kind: 'invalid',
      reason: 'not-text',
    });
    expect(
      readStarterBytes('Main.java', new Uint8Array(AUTHORING_LIMITS.maxStarterBytes + 1)),
    ).toEqual({
      kind: 'too-large',
      maxBytes: AUTHORING_LIMITS.maxStarterBytes,
    });
  });

  it('decodes an upload and maps each failure to the existing results', () => {
    const upload = (name: string, base64: string) => readStarterUpload({ name, base64 });
    const b64 = (text: string) => Buffer.from(text).toString('base64');
    expect(upload('Main.java', b64('class A {}'))).toEqual({
      kind: 'picked',
      name: 'Main.java',
      content: 'class A {}',
    });
    expect(upload('A.txt', b64('x'))).toEqual({ kind: 'invalid', reason: 'not-java' });
    expect(upload('../A.java', b64('x'))).toEqual({ kind: 'invalid', reason: 'unreadable' });
    expect(upload('A.java', 'not base64!')).toEqual({ kind: 'invalid', reason: 'unreadable' });
    expect(upload('A.java', 'A'.repeat(100_000))).toEqual({
      kind: 'too-large',
      maxBytes: AUTHORING_LIMITS.maxStarterBytes,
    });
    expect(readStarterUpload(undefined)).toEqual({ kind: 'invalid', reason: 'unreadable' });
  });
});
