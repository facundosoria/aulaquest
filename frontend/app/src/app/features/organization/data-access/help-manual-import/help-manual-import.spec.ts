import { describe, expect, it, vi } from 'vitest';

import { crc32 } from './crc32';
import {
  HelpManualImportError,
  type HelpManualImportPackage,
  type WebpEncoder,
} from './help-manual-import.models';
import { importHelpManualZip } from './help-manual-import';
import { MANUAL_15_20_CANONICAL } from './manual-15-20.canonical.fixture';
import { manualTestAlumnoExportBytes } from './manual-test-alumno-export.fixture';
import { MAX_ZIP_BYTES, readZip } from './zip-reader';
import { writeZip } from './zip-writer';

/** Fake encoder: the test environment cannot encode WebP. Output depends on the input length. */
const fakeEncoder: WebpEncoder = source =>
  Promise.resolve({
    bytes: Uint8Array.of(0x52, 0x49, 0x46, 0x46, source.length & 0xff, (source.length >> 8) & 0xff),
    width: 100,
    height: 50,
  });

const realExport = (name = 'ManualTESTAlumno.zip'): File =>
  new File([manualTestAlumnoExportBytes()], name, { type: 'application/zip' });

async function packageOf(
  file: Blob,
  encoder: WebpEncoder = fakeEncoder,
): Promise<HelpManualImportPackage> {
  const result = await importHelpManualZip(file, { encoder });
  if (!result.ok) {
    throw new Error(`Import failed: ${result.error.code}`);
  }
  return result.package;
}

async function markdownOf(pack: HelpManualImportPackage): Promise<string> {
  const entries = await readZip(new Uint8Array(await pack.file.arrayBuffer()));
  const manual = entries.find(entry => entry.name === 'manual.md');
  return new TextDecoder().decode(manual?.data);
}

function section(markdown: string, start: string, next: string): string {
  const from = markdown.indexOf(start);
  const to = markdown.indexOf(next);
  return markdown.slice(from, to).trimEnd();
}

const text = (value: string): Uint8Array<ArrayBuffer> => new TextEncoder().encode(value);
const docsHtml = (body: string): Uint8Array<ArrayBuffer> =>
  text(`<html><body>${body}</body></html>`);
const zipOf = (...entries: [string, Uint8Array][]): File =>
  new File([writeZip(entries.map(([name, data]) => ({ name, data })))], 'in.zip');

describe('importHelpManualZip with the real Docs export', () => {
  it('measures 5 areas, 75 features (60 numbered) and 9 images', async () => {
    const { preview } = await packageOf(realExport());
    expect(preview.areas).toBe(5);
    expect(preview.features).toBe(75);
    expect(preview.featuresWithoutNumber).toBe(15);
    expect(preview.features - preview.featuresWithoutNumber).toBe(60);
    expect(preview.images).toBe(9);
  });

  it('lists the 15 unnumbered features as problems and nothing else', async () => {
    const { preview } = await packageOf(realExport());
    expect(preview.problems).toHaveLength(15);
    expect(new Set(preview.problems.map(problem => problem.code))).toEqual(
      new Set(['FEATURE_NUMBER_MISSING']),
    );
  });

  it('generates a section 15.20 identical to the expected fixture', async () => {
    const markdown = await markdownOf(await packageOf(realExport()));
    expect(section(markdown, '## 15.20 ', '## 15.21 ')).toBe(MANUAL_15_20_CANONICAL);
  });

  it('has the 2 location steps and the 7 numbered steps of 15.20, each with image and zones', async () => {
    const markdown = await markdownOf(await packageOf(realExport()));
    const block = section(markdown, '## 15.20 ', '## 15.21 ');
    const [location, procedure] = block.split('### 3. ');
    expect(location.match(/^!\[.*\]\(img\/00[12]\.webp "zona: .*"\)$/gm)).toHaveLength(2);
    expect(procedure.match(/^\d\. /gm)).toEqual(['1. ', '2. ', '3. ', '4. ', '5. ', '6. ', '7. ']);
    for (let step = 3; step <= 9; step++) {
      expect(procedure).toContain(`](img/00${step}.webp "zona: `);
    }
    expect(procedure).toContain('"zona: 76.3 50.6 12.5 6.2; 20.5 57.6 10.9 6.2")');
    expect(procedure).toContain('"zona: 19.3 65.7 38.5 29.2; 57.6 65.7 38.5 29.2")');
  });

  it('writes the package as a ZIP with the name of the chosen file', async () => {
    const pack = await packageOf(realExport('ManualTESTAlumno.zip'));
    expect(pack.file.name).toBe('ManualTESTAlumno.zip');
    expect(pack.file.type).toBe('application/zip');
    expect(pack.sizeBytes).toBe(pack.file.size);
  });

  it('keeps the original name only for Files; a Blob gets a default one', async () => {
    const pack = await packageOf(new Blob([manualTestAlumnoExportBytes()]));
    expect(pack.file.name).toBe('manual.zip');
  });

  it('reopens with manual.md and img/001.webp to img/009.webp, with correct CRC-32', async () => {
    const pack = await packageOf(realExport());
    const bytes = new Uint8Array(await pack.file.arrayBuffer());
    const entries = await readZip(bytes); // readZip verifies every CRC-32.
    expect(entries.map(entry => entry.name)).toEqual([
      'manual.md',
      ...Array.from({ length: 9 }, (_, index) => `img/${String(index + 1).padStart(3, '0')}.webp`),
    ]);
    const view = new DataView(bytes.buffer);
    const central = view.getUint32(bytes.length - 6, true);
    expect(view.getUint32(central + 16, true)).toBe(crc32(entries[0].data));
  });

  it('writes manual.md as UTF-8 without BOM, with LF line breaks', async () => {
    const entries = await readZip(
      new Uint8Array(await (await packageOf(realExport())).file.arrayBuffer()),
    );
    const manual = entries[0].data;
    expect(Array.from(manual.subarray(0, 3))).not.toEqual([0xef, 0xbb, 0xbf]);
    expect(new TextDecoder().decode(manual)).not.toContain('\r');
    expect(new TextDecoder().decode(manual).split('\n')[0]).toContain('MANUAL TEST ALUMNO');
  });

  it('puts the encoded WebP bytes in the package', async () => {
    const entries = await readZip(
      new Uint8Array(await (await packageOf(realExport())).file.arrayBuffer()),
    );
    expect(Array.from(entries[1].data.subarray(0, 4))).toEqual([0x52, 0x49, 0x46, 0x46]);
  });
});

describe('importHelpManualZip with errors', () => {
  it('refuses an oversized ZIP without reading it into memory', async () => {
    const file = new File([], 'huge.zip');
    Object.defineProperty(file, 'size', { value: MAX_ZIP_BYTES + 1 });
    const read = vi.spyOn(file, 'arrayBuffer');
    const result = await importHelpManualZip(file, { encoder: fakeEncoder });
    expect(result).toMatchObject({ ok: false, error: { code: 'ZIP_TOO_LARGE' } });
    expect(read).not.toHaveBeenCalled();
  });

  it('rejects bytes that are not a ZIP', async () => {
    const result = await importHelpManualZip(new Blob([text('hola, no soy un zip'.repeat(5))]), {
      encoder: fakeEncoder,
    });
    expect(result).toMatchObject({ ok: false, error: { code: 'ZIP_UNREADABLE' } });
  });

  it('rejects a ZIP without an .html, and makes no package', async () => {
    const result = await importHelpManualZip(zipOf(['images/image1.jpg', Uint8Array.of(1)]), {
      encoder: fakeEncoder,
    });
    expect(result).toEqual({
      ok: false,
      error: { code: 'EXPORT_WITHOUT_HTML', detail: undefined },
    });
    expect('package' in result).toBe(false);
  });

  it('rejects a ZIP without an images/ folder, and makes no package', async () => {
    const result = await importHelpManualZip(zipOf(['doc.html', docsHtml('<h1>1. A</h1>')]), {
      encoder: fakeEncoder,
    });
    expect(result).toMatchObject({ ok: false, error: { code: 'EXPORT_WITHOUT_IMAGES' } });
    expect('package' in result).toBe(false);
  });

  it('rejects a package that is already built (it has no .html)', async () => {
    const result = await importHelpManualZip(
      zipOf(['manual.md', text('# 1. A')], ['img/001.webp', Uint8Array.of(1)]),
      { encoder: fakeEncoder },
    );
    expect(result).toMatchObject({ ok: false, error: { code: 'EXPORT_WITHOUT_HTML' } });
  });

  it('returns WEBP_UNAVAILABLE when the encoder says the browser cannot encode WebP', async () => {
    const encoder: WebpEncoder = () =>
      Promise.reject(new HelpManualImportError('WEBP_UNAVAILABLE'));
    const result = await importHelpManualZip(realExport(), { encoder });
    expect(result).toMatchObject({ ok: false, error: { code: 'WEBP_UNAVAILABLE' } });
  });

  it('returns DECOMPRESSION_UNAVAILABLE when the browser cannot inflate', async () => {
    vi.stubGlobal('DecompressionStream', undefined);
    try {
      const result = await importHelpManualZip(realExport(), { encoder: fakeEncoder });
      expect(result).toMatchObject({ ok: false, error: { code: 'DECOMPRESSION_UNAVAILABLE' } });
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it('uses the canvas encoder by default, so a test environment reports WEBP_UNAVAILABLE', async () => {
    const result = await importHelpManualZip(realExport());
    expect(result).toMatchObject({ ok: false, error: { code: 'WEBP_UNAVAILABLE' } });
  });
});

describe('importHelpManualZip with synthetic exports', () => {
  const body = (src: string): string =>
    `<p>MANUAL DE AYUDA PARA ALUMNOS</p><h1>1. Área</h1><h2>1.1 Función</h2><p><img alt="Uno | zona: 1 2 3 4" src="${src}"></p>`;

  it('finds the images next to an HTML that sits inside a folder', async () => {
    const pack = await packageOf(
      zipOf(
        ['Manual/doc.html', docsHtml(body('images/image1.jpg'))],
        ['Manual/images/image1.jpg', Uint8Array.of(1)],
      ),
    );
    expect(pack.preview.problems).toEqual([]);
    expect(pack.preview.images).toBe(1);
  });

  it('reports an image that is not in the ZIP and still makes the package', async () => {
    const pack = await packageOf(
      zipOf(
        ['doc.html', docsHtml(body('images/missing.jpg'))],
        ['images/image1.jpg', Uint8Array.of(1)],
      ),
    );
    expect(pack.preview.problems).toEqual([
      { code: 'IMAGE_NOT_IN_ZIP', detail: 'images/missing.jpg' },
    ]);
    expect(pack.preview.images).toBe(0);
    const entries = await readZip(new Uint8Array(await pack.file.arrayBuffer()));
    expect(entries.map(entry => entry.name)).toEqual(['manual.md']);
  });

  it('leaves out an image that fails to convert, renumbers the rest and reports it', async () => {
    const html = docsHtml(
      '<h1>1. A</h1><p><img alt="Mala" src="images/bad.jpg"></p><p><img alt="Buena" src="images/good.jpg"></p>',
    );
    const encoder: WebpEncoder = (source, mime) =>
      source[0] === 0 ? Promise.reject(new Error('cannot decode')) : fakeEncoder(source, mime);
    const pack = await packageOf(
      zipOf(
        ['doc.html', html],
        ['images/bad.jpg', Uint8Array.of(0)],
        ['images/good.jpg', Uint8Array.of(1)],
      ),
      encoder,
    );
    expect(pack.preview.images).toBe(1);
    expect(pack.preview.problems).toEqual([
      { code: 'IMAGE_CONVERSION_FAILED', detail: 'images/bad.jpg' },
    ]);
    expect(await markdownOf(pack)).toBe('# 1. A\n\n![Buena](img/001.webp)\n');
    const entries = await readZip(new Uint8Array(await pack.file.arrayBuffer()));
    expect(entries.map(entry => entry.name)).toEqual(['manual.md', 'img/001.webp']);
  });

  it('passes the MIME type of the source image to the encoder', async () => {
    const encoder = vi.fn(fakeEncoder);
    await packageOf(
      zipOf(
        ['doc.html', docsHtml(body('images/image1.png'))],
        ['images/image1.png', Uint8Array.of(1)],
      ),
      encoder,
    );
    expect(encoder).toHaveBeenCalledWith(expect.any(Uint8Array), 'image/png');
  });

  it('encodes a source image used twice only once', async () => {
    const encoder = vi.fn(fakeEncoder);
    const html = docsHtml(
      `${body('images/a.jpg')}<p>Otra vez</p><p><img alt="Dos" src="images/a.jpg"></p>`,
    );
    const pack = await packageOf(
      zipOf(['doc.html', html], ['images/a.jpg', Uint8Array.of(1)]),
      encoder,
    );
    expect(encoder).toHaveBeenCalledTimes(1);
    expect(pack.preview.images).toBe(1);
  });
});
