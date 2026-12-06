import { describe, expect, it } from 'vitest';
import { browserClipboardDeps, copyText } from './clipboard';

describe('copyText', () => {
  it('uses the async clipboard when it works, passing the text untouched', async () => {
    const written: string[] = [];
    const fallback: string[] = [];
    const ok = await copyText('  https://tpi.example/a?b=1 \n', {
      clipboard: {
        writeText: (t) => {
          written.push(t);
          return Promise.resolve();
        },
      },
      execCommandCopy: (t) => {
        fallback.push(t);
        return true;
      },
    });
    expect(ok).toBe(true);
    expect(written).toEqual(['  https://tpi.example/a?b=1 \n']);
    expect(fallback).toEqual([]);
  });

  it('falls back to execCommand when the async clipboard rejects', async () => {
    const fallback: string[] = [];
    const ok = await copyText('x', {
      clipboard: { writeText: () => Promise.reject(new Error('denied')) },
      execCommandCopy: (t) => {
        fallback.push(t);
        return true;
      },
    });
    expect(ok).toBe(true);
    expect(fallback).toEqual(['x']);
  });

  it('falls back to execCommand when there is no async clipboard', async () => {
    expect(await copyText('x', { execCommandCopy: () => true })).toBe(true);
  });

  it('resolves false when nothing succeeded', async () => {
    expect(await copyText('x', {})).toBe(false);
    expect(
      await copyText('x', {
        clipboard: { writeText: () => Promise.reject(new Error('denied')) },
        execCommandCopy: () => false,
      }),
    ).toBe(false);
  });

  it('resolves false, never throws, when the fallback throws', async () => {
    const ok = await copyText('x', {
      execCommandCopy: () => {
        throw new Error('boom');
      },
    });
    expect(ok).toBe(false);
  });

  it('resolves false when the async clipboard throws synchronously', async () => {
    const ok = await copyText('x', {
      clipboard: {
        writeText: () => {
          throw new Error('boom');
        },
      },
    });
    expect(ok).toBe(false);
  });
});

describe('browserClipboardDeps', () => {
  const fakeDocument = (copyResult: boolean | Error) => {
    const log: string[] = [];
    const textarea = {
      value: '',
      style: {} as Record<string, string>,
      setAttribute: (k: string, v: string) => log.push(`attr:${k}=${v}`),
      select: () => log.push('select'),
      remove: () => log.push('remove'),
    };
    const doc = {
      body: { appendChild: () => log.push('append') },
      createElement: () => textarea,
      execCommand: (cmd: string) => {
        log.push(`exec:${cmd}`);
        if (copyResult instanceof Error) throw copyResult;
        return copyResult;
      },
    };
    return { doc, textarea, log };
  };

  it('exposes the async clipboard only in a secure context', () => {
    const clipboard = { writeText: () => Promise.resolve() };
    const { doc } = fakeDocument(true);
    expect(
      browserClipboardDeps({ isSecureContext: true, navigator: { clipboard } }, doc).clipboard,
    ).toBe(clipboard);
    expect(
      browserClipboardDeps({ isSecureContext: false, navigator: { clipboard } }, doc).clipboard,
    ).toBeUndefined();
    expect(
      browserClipboardDeps({ isSecureContext: true, navigator: {} }, doc).clipboard,
    ).toBeUndefined();
  });

  it('copies through a readonly off-screen textarea that is always removed', () => {
    const { doc, textarea, log } = fakeDocument(true);
    const deps = browserClipboardDeps({ isSecureContext: false, navigator: {} }, doc);
    expect(deps.execCommandCopy?.('hello')).toBe(true);
    expect(textarea.value).toBe('hello');
    expect(log).toContain('attr:readonly=');
    expect(log.indexOf('select')).toBeLessThan(log.indexOf('exec:copy'));
    expect(log.at(-1)).toBe('remove');
  });

  it('reports a refused copy and still removes the textarea when execCommand throws', () => {
    const refused = fakeDocument(false);
    const deps = browserClipboardDeps({ isSecureContext: false, navigator: {} }, refused.doc);
    expect(deps.execCommandCopy?.('x')).toBe(false);
    expect(refused.log.at(-1)).toBe('remove');

    const thrown = fakeDocument(new Error('boom'));
    const deps2 = browserClipboardDeps({ isSecureContext: false, navigator: {} }, thrown.doc);
    expect(() => deps2.execCommandCopy?.('x')).toThrow('boom');
    expect(thrown.log.at(-1)).toBe('remove');
  });
});
