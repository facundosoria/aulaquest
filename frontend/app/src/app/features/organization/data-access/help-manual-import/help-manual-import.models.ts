/**
 * Models of the help-manual importer: it turns the Google Docs "Web page (.zip)" export into the
 * package the backend accepts (`manual.md` + `img/<id>.webp`). Contract: `help-manual-package.md`.
 *
 * Nothing here carries screen text: every code is translated by the screen that shows it.
 */

/** Codes of the errors that stop the import. No package is produced when one happens. */
export type HelpManualImportErrorCode =
  /** The file is not a readable ZIP (bad signature, truncated, no central directory). */
  | 'ZIP_UNREADABLE'
  /** The ZIP uses something the reader does not support (encryption, ZIP64, an unknown method). */
  | 'ZIP_UNSUPPORTED'
  /** The ZIP, its number of entries or its uncompressed content passes the reader's limits. */
  | 'ZIP_TOO_LARGE'
  /** An entry does not match its checksum, or its offsets point outside the file. */
  | 'ZIP_CORRUPT'
  /** The browser has no `DecompressionStream('deflate-raw')`. */
  | 'DECOMPRESSION_UNAVAILABLE'
  /** The browser cannot encode WebP through a canvas. */
  | 'WEBP_UNAVAILABLE'
  /** The ZIP has no `.html` document: it is not a Google Docs web-page export. */
  | 'EXPORT_WITHOUT_HTML'
  /** The ZIP has no `images/` folder: it is not a Google Docs web-page export. */
  | 'EXPORT_WITHOUT_IMAGES';

/** Typed error thrown by the low-level pieces and returned by `importHelpManualZip`. */
export class HelpManualImportError extends Error {
  constructor(
    readonly code: HelpManualImportErrorCode,
    readonly detail?: string,
  ) {
    super(detail ? `${code}: ${detail}` : code);
    this.name = 'HelpManualImportError';
  }
}

/** Kinds of conversion problem the preview lists (one code per kind). */
export type HelpManualImportProblemCode =
  /** An element the canonical Markdown has no form for (a table, for example) was dropped. */
  | 'ELEMENT_DISCARDED'
  /** The HTML references an image that is not in the ZIP. The image is left out. */
  | 'IMAGE_NOT_IN_ZIP'
  /** An image of the ZIP could not be converted to WebP. The image is left out. */
  | 'IMAGE_CONVERSION_FAILED'
  /** A feature title (`##`) does not start with an `N.M` number. The backend skips it. */
  | 'FEATURE_NUMBER_MISSING';

/** A conversion problem. `detail` names the element, image or feature involved. */
export interface HelpManualImportProblem {
  readonly code: HelpManualImportProblemCode;
  readonly detail?: string;
}

/** What the admin sees before uploading (FR-005). */
export interface HelpManualImportPreview {
  /** Areas (`#`). */
  readonly areas: number;
  /** Features (`##`), numbered or not. */
  readonly features: number;
  /** Features whose title has no `N.M` number. `features - featuresWithoutNumber` have one. */
  readonly featuresWithoutNumber: number;
  /** Images in the package (one per distinct source image that made it to the Markdown). */
  readonly images: number;
  /** Conversion problems, in document order. Empty when the document converted cleanly. */
  readonly problems: readonly HelpManualImportProblem[];
}

/** The package built from the export, ready to be sent as the `file` part of the upload. */
export interface HelpManualImportPackage {
  /** ZIP (`application/zip`) with `manual.md` and `img/<id>.webp`. */
  readonly file: File;
  /** Size of the package in bytes (same as `file.size`). */
  readonly sizeBytes: number;
  readonly preview: HelpManualImportPreview;
}

/** Result of an import: a package, or a typed error and no package. */
export type HelpManualImportResult =
  | { readonly ok: true; readonly package: HelpManualImportPackage }
  | {
      readonly ok: false;
      readonly error: { readonly code: HelpManualImportErrorCode; readonly detail?: string };
    };

/** An image converted to WebP. */
export interface WebpImage {
  readonly bytes: Uint8Array;
  readonly width: number;
  readonly height: number;
}

/**
 * Encoder that turns a source image (JPEG or PNG bytes) into WebP. Injected into the importer so
 * specs can use a fake one: the test environment cannot encode WebP.
 * It throws `HelpManualImportError('WEBP_UNAVAILABLE')` when the environment cannot encode WebP at
 * all (this stops the import) and any other error when one image cannot be converted (that image
 * is reported as a problem and left out).
 */
export type WebpEncoder = (source: Uint8Array, mimeType: string) => Promise<WebpImage>;
