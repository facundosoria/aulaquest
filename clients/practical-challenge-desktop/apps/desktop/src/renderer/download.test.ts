import { describe, expect, it, vi } from 'vitest';
import { downloadBase64File, sanitizeDownloadName, type DownloadDeps } from './download';

class FakeBlob {
  constructor(
    readonly parts: readonly Uint8Array[],
    readonly options: { type: string },
  ) {}
}

function makeDeps(overrides: { clickFails?: boolean } = {}) {
  const anchor: { href: string; download: string; style?: Record<string, string> } = {
    href: '',
    download: '',
  };
  const revoked: string[] = [];
  const blobs: FakeBlob[] = [];
  const deps: { -readonly [K in keyof DownloadDeps]: DownloadDeps[K] } = {
    decode: (value) => Buffer.from(value, 'base64').toString('binary'),
    createBlob: (bytes, type) => {
      const blob = new FakeBlob([bytes], { type });
      blobs.push(blob);
      return blob;
    },
    createObjectURL: () => 'blob:fake-url',
    revokeObjectURL: (url) => {
      revoked.push(url);
    },
    makeAnchor: () => anchor,
    click: () => {
      if (overrides.clickFails === true) throw new Error('blocked');
    },
  };
  return { deps, anchor, revoked, blobs };
}

const ZIP_BASE64 = Buffer.from([80, 75, 3, 4, 255, 0]).toString('base64');

describe('downloadBase64File', () => {
  it('decodes the bytes into a zip blob, clicks an anchor and revokes the URL', () => {
    const { deps, anchor, revoked, blobs } = makeDeps();
    expect(
      downloadBase64File({ fileName: 'report.zip', base64: ZIP_BASE64, mime: 'text/html' }, deps),
    ).toBe(true);
    expect(anchor.href).toBe('blob:fake-url');
    expect(anchor.download).toBe('report.zip');
    expect(blobs[0]?.options.type).toBe('application/zip');
    expect([...(blobs[0]?.parts[0] ?? [])]).toEqual([80, 75, 3, 4, 255, 0]);
    expect(revoked).toEqual(['blob:fake-url']);
  });

  it('ignores any caller-supplied mime and always uses application/zip', () => {
    const { deps, blobs } = makeDeps();
    downloadBase64File({ fileName: 'a.zip', base64: ZIP_BASE64, mime: 'text/html' }, deps);
    expect(blobs[0]?.options.type).toBe('application/zip');
  });

  it('answers false without throwing on invalid base64, and creates nothing', () => {
    const { deps, revoked, blobs } = makeDeps();
    deps.decode = () => {
      throw new Error('InvalidCharacterError');
    };
    expect(downloadBase64File({ fileName: 'a.zip', base64: '%%%', mime: '' }, deps)).toBe(false);
    expect(blobs).toEqual([]);
    expect(revoked).toEqual([]);
  });

  it('revokes the URL and answers false when the click throws', () => {
    const { deps, revoked } = makeDeps({ clickFails: true });
    expect(downloadBase64File({ fileName: 'a.zip', base64: ZIP_BASE64, mime: '' }, deps)).toBe(
      false,
    );
    expect(revoked).toEqual(['blob:fake-url']);
  });

  it('answers false when the object URL cannot be created', () => {
    const { deps } = makeDeps();
    const revokeObjectURL = vi.fn();
    deps.createObjectURL = () => {
      throw new Error('no');
    };
    deps.revokeObjectURL = revokeObjectURL;
    expect(downloadBase64File({ fileName: 'a.zip', base64: ZIP_BASE64, mime: '' }, deps)).toBe(
      false,
    );
    expect(revokeObjectURL).not.toHaveBeenCalled();
  });
});

describe('sanitizeDownloadName', () => {
  it.each([
    ['tpi-diagnostics-20261006-123005.zip', 'tpi-diagnostics-20261006-123005.zip'],
    ['../../etc/passwd', 'passwd'],
    ['a/b\\c.zip', 'c.zip'],
    ['we ird\u0000na\u001fme<>:"|?*.zip', 'we irdname.zip'],
    ['', 'diagnostics.zip'],
    ['///', 'diagnostics.zip'],
    ['..', 'diagnostics.zip'],
    ['???', 'diagnostics.zip'],
  ])('maps %j to %j', (input, expected) => {
    expect(sanitizeDownloadName(input)).toBe(expected);
  });

  it('caps a long name at 100 characters and keeps it non-empty', () => {
    const name = sanitizeDownloadName(`${'x'.repeat(500)}.zip`);
    expect(name.length).toBeLessThanOrEqual(100);
    expect(name.length).toBeGreaterThan(0);
  });
});
