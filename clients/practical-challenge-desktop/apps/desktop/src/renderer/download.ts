/** The only type a download is ever given: the diagnostics file is a zip, whatever the caller says. */
const ZIP_MIME = 'application/zip';
const FALLBACK_NAME = 'diagnostics.zip';
const MAX_NAME_LENGTH = 100;

/** What a download can use; every browser piece is injected so the order of steps runs under node. */
export interface DownloadDeps {
  /** `atob`: base64 to a binary string, throwing on invalid input. */
  readonly decode: (base64: string) => string;
  readonly createBlob: (bytes: Uint8Array, type: string) => unknown;
  readonly createObjectURL: (blob: unknown) => string;
  readonly revokeObjectURL: (url: string) => void;
  readonly makeAnchor: () => AnchorLike;
  readonly click: (anchor: AnchorLike) => void;
}

export interface AnchorLike {
  href: string;
  download: string;
  style?: Record<string, string>;
}

export interface DownloadRequest {
  readonly fileName: string;
  readonly base64: string;
  /** Accepted for call-site symmetry but ignored: the type is fixed. */
  readonly mime: string;
}

/** A safe base name: no path parts, no control characters, only `[A-Za-z0-9._ -]`, never empty. */
export function sanitizeDownloadName(name: string): string {
  const lastPart = name.split(/[/\\]/).pop() ?? '';
  const cleaned = lastPart
    .replace(/[^A-Za-z0-9._ -]/g, '')
    .replace(/^[. ]+/, '')
    .slice(0, MAX_NAME_LENGTH);
  return cleaned === '' ? FALLBACK_NAME : cleaned;
}

/** Saves bytes the server sent as base64 through a temporary link. Never throws. */
export function downloadBase64File(request: DownloadRequest, deps: DownloadDeps): boolean {
  let url: string | undefined;
  try {
    const binary = deps.decode(request.base64);
    const bytes = new Uint8Array(binary.length);
    for (let index = 0; index < binary.length; index += 1) {
      bytes[index] = binary.charCodeAt(index);
    }
    url = deps.createObjectURL(deps.createBlob(bytes, ZIP_MIME));
    const anchor = deps.makeAnchor();
    anchor.href = url;
    anchor.download = sanitizeDownloadName(request.fileName);
    deps.click(anchor);
    return true;
  } catch {
    return false;
  } finally {
    if (url !== undefined) {
      try {
        deps.revokeObjectURL(url);
      } catch {
        // Nothing left to release.
      }
    }
  }
}

interface WindowLike {
  readonly URL: {
    createObjectURL(blob: never): string;
    revokeObjectURL(url: string): void;
  };
  atob(data: string): string;
}

interface AnchorElementLike extends AnchorLike {
  readonly style: Record<string, string>;
  click(): void;
  remove(): void;
}

interface DocumentLike {
  readonly body: { appendChild(node: never): unknown };
  createElement(tag: 'a'): AnchorElementLike;
}

/** The real browser deps. The anchor is attached while it is clicked, for browsers that require it. */
export function browserDownloadDeps(win: WindowLike, doc: DocumentLike): DownloadDeps {
  return {
    decode: (base64) => win.atob(base64),
    createBlob: (bytes, type) => new Blob([bytes as BlobPart], { type }),
    createObjectURL: (blob) => win.URL.createObjectURL(blob as never),
    revokeObjectURL: (url) => {
      win.URL.revokeObjectURL(url);
    },
    makeAnchor: () => {
      const anchor = doc.createElement('a');
      anchor.style['display'] = 'none';
      return anchor;
    },
    click: (anchor) => {
      const element = anchor as AnchorElementLike;
      doc.body.appendChild(element as never);
      try {
        element.click();
      } finally {
        element.remove();
      }
    },
  };
}
