import { convertDocsHtmlToMarkdown } from './docs-html-to-markdown';
import {
  HelpManualImportError,
  type HelpManualImportProblem,
  type HelpManualImportResult,
  type WebpEncoder,
  type WebpImage,
} from './help-manual-import.models';
import { convertImageToWebp } from './image-to-webp';
import { MAX_ZIP_BYTES, readZip, type ZipEntry } from './zip-reader';
import { writeZip } from './zip-writer';

/** Options of `importHelpManualZip`. */
export interface HelpManualImportOptions {
  /** Encodes the images to WebP. The browser's canvas encoder by default; specs inject a fake. */
  readonly encoder?: WebpEncoder;
}

const DEFAULT_PACKAGE_NAME = 'manual.zip';
const IMAGE_FOLDER = 'images/';
const MIME_BY_EXTENSION: Readonly<Record<string, string>> = {
  jpg: 'image/jpeg',
  jpeg: 'image/jpeg',
  png: 'image/png',
  gif: 'image/gif',
  webp: 'image/webp',
};

function mimeTypeOf(name: string): string {
  const extension = name.slice(name.lastIndexOf('.') + 1).toLowerCase();
  return MIME_BY_EXTENSION[extension] ?? 'image/jpeg';
}

/** The HTML document of the export: the `.html` closest to the root of the ZIP. */
function findHtml(entries: readonly ZipEntry[]): ZipEntry | undefined {
  return entries
    .filter(entry => entry.name.toLowerCase().endsWith('.html'))
    .sort((a, b) => a.name.split('/').length - b.name.split('/').length)[0];
}

/**
 * Turns the Google Docs "Web page (.zip)" export into the package the backend accepts: a ZIP
 * (no compression, CRC-32 per entry) with the canonical `manual.md` and `img/<id>.webp`.
 * It also returns the data of the preview the admin sees before uploading.
 *
 * It never throws for a bad input: a ZIP that is unreadable, is not a Docs export, or needs a
 * browser feature that is missing gives `{ ok: false, error }` and no package.
 *
 * @param file The ZIP the admin chose. The package keeps its name.
 */
export async function importHelpManualZip(
  file: Blob,
  options: HelpManualImportOptions = {},
): Promise<HelpManualImportResult> {
  try {
    return await buildPackage(file, options.encoder ?? convertImageToWebp);
  } catch (error) {
    if (error instanceof HelpManualImportError) {
      return { ok: false, error: { code: error.code, detail: error.detail } };
    }
    throw error;
  }
}

async function buildPackage(file: Blob, encode: WebpEncoder): Promise<HelpManualImportResult> {
  // Refuse an oversized ZIP before copying it into memory: readZip would only see it once read.
  if (file.size > MAX_ZIP_BYTES) {
    throw new HelpManualImportError('ZIP_TOO_LARGE', 'archive');
  }
  const entries = await readZip(new Uint8Array(await file.arrayBuffer()));

  const htmlEntry = findHtml(entries);
  if (!htmlEntry) {
    throw new HelpManualImportError('EXPORT_WITHOUT_HTML');
  }
  // The `src` of the images is relative to the HTML, which may sit inside a folder when the
  // export was unzipped and zipped again (`Manual/Manual.html`, `Manual/images/...`).
  const base = htmlEntry.name.slice(0, htmlEntry.name.lastIndexOf('/') + 1);
  const sources = new Map(
    entries
      .filter(entry => entry.name.startsWith(base + IMAGE_FOLDER))
      .map(entry => [entry.name.slice(base.length), entry]),
  );
  if (sources.size === 0) {
    throw new HelpManualImportError('EXPORT_WITHOUT_IMAGES');
  }
  const html = new TextDecoder('utf-8').decode(htmlEntry.data);
  const available = new Set(sources.keys());

  // Image ids depend on which images reach the Markdown, so an image that fails to convert is
  // left out and the document is converted again with it excluded.
  const converted = new Map<string, WebpImage>();
  const failed = new Set<string>();
  const failures: HelpManualImportProblem[] = [];
  let conversion = convertDocsHtmlToMarkdown(html, { availableImages: available });
  for (;;) {
    const pending = conversion.images.filter(image => !converted.has(image.source));
    let failedNow = false;
    for (const image of pending) {
      const entry = sources.get(image.source)!;
      try {
        converted.set(image.source, await encode(entry.data, mimeTypeOf(entry.name)));
      } catch (error) {
        if (error instanceof HelpManualImportError && error.code === 'WEBP_UNAVAILABLE') {
          throw error;
        }
        failed.add(image.source);
        failures.push({ code: 'IMAGE_CONVERSION_FAILED', detail: image.source });
        failedNow = true;
      }
    }
    if (!failedNow) {
      break;
    }
    conversion = convertDocsHtmlToMarkdown(html, {
      availableImages: available,
      skippedImages: failed,
    });
  }

  const packageEntries: ZipEntry[] = [
    { name: 'manual.md', data: new TextEncoder().encode(conversion.markdown) },
    ...conversion.images.map(image => ({
      name: `img/${image.id}.webp`,
      data: converted.get(image.source)!.bytes,
    })),
  ];
  const bytes = writeZip(packageEntries);
  const name = file instanceof File ? file.name : DEFAULT_PACKAGE_NAME;
  const packageFile = new File([bytes], name, { type: 'application/zip' });

  return {
    ok: true,
    package: {
      file: packageFile,
      sizeBytes: packageFile.size,
      preview: {
        areas: conversion.areas,
        features: conversion.features,
        featuresWithoutNumber: conversion.featuresWithoutNumber,
        images: conversion.images.length,
        problems: [...conversion.problems, ...failures],
      },
    },
  };
}
