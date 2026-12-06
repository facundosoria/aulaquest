// Web mode: the professor has no system dialog, so the browser picks the file and the bytes travel to
// the main process as base64 inside the JSON call. The DOM piece is injected, so the order of steps
// (size check BEFORE reading, then encoding) runs under node.

/** The part of a browser `File` this module needs. */
export interface PickableFile {
  readonly name: string;
  readonly size: number;
  arrayBuffer(): Promise<ArrayBuffer>;
}

export interface FilePickDeps {
  /** Opens the browser's file chooser for `accept`; `undefined` when the user cancels. */
  readonly chooseFile: (accept: string) => Promise<PickableFile | undefined>;
}

export interface FilePickRules {
  /** Value of the input's `accept` attribute, for example `.zip`. */
  readonly accept: string;
  readonly maxBytes: number;
}

export type FilePickResult =
  | { readonly kind: 'file'; readonly name: string; readonly base64: string }
  | { readonly kind: 'canceled' }
  | { readonly kind: 'too-large' }
  | { readonly kind: 'unreadable' };

/** A multiple of three, so the base64 of each chunk joins the next one without padding. */
export const BASE64_CHUNK_BYTES = 3 * 8192;

/** Base64 of `bytes`, built chunk by chunk so no call receives millions of arguments. */
export function encodeBase64(bytes: Uint8Array): string {
  let encoded = '';
  for (let start = 0; start < bytes.length; start += BASE64_CHUNK_BYTES) {
    const chunk = bytes.subarray(start, start + BASE64_CHUNK_BYTES);
    encoded += btoa(String.fromCharCode(...chunk));
  }
  return encoded;
}

/**
 * Picks a file in the browser and returns its name and base64. A file over `maxBytes` is refused
 * before it is read; the main process checks the limits again, this only saves a useless upload.
 */
export async function pickFile(rules: FilePickRules, deps: FilePickDeps): Promise<FilePickResult> {
  try {
    const file = await deps.chooseFile(rules.accept);
    if (file === undefined) return { kind: 'canceled' };
    if (file.size > rules.maxBytes) return { kind: 'too-large' };
    const bytes = new Uint8Array(await file.arrayBuffer());
    // The file may have grown between the size check and the read.
    if (bytes.byteLength > rules.maxBytes) return { kind: 'too-large' };
    return { kind: 'file', name: file.name, base64: encodeBase64(bytes) };
  } catch {
    return { kind: 'unreadable' };
  }
}

interface InputLike {
  type: string;
  accept: string;
  hidden: boolean;
  readonly files: ArrayLike<PickableFile> | null;
  addEventListener(event: 'change' | 'cancel', listener: () => void): void;
  removeEventListener(event: 'change' | 'cancel', listener: () => void): void;
  click(): void;
  remove(): void;
}

interface DocumentLike {
  createElement(tag: 'input'): InputLike;
  readonly body: { appendChild(node: unknown): unknown };
}

/**
 * The real chooser: a hidden `<input type="file">` that resolves on `change` or `cancel`. The input
 * is attached to the body (some browsers ignore `click()` on a detached one) and removed once settled.
 * Limitation: a browser that never fires `cancel` leaves the promise pending; the next click starts a
 * new pick with a fresh input, so nothing is blocked.
 */
export function browserFileChooser(doc: DocumentLike): FilePickDeps['chooseFile'] {
  return (accept) =>
    new Promise((resolve) => {
      const input = doc.createElement('input');
      input.type = 'file';
      input.accept = accept;
      input.hidden = true;
      const settle = (file: PickableFile | undefined): void => {
        input.removeEventListener('change', onChange);
        input.removeEventListener('cancel', onCancel);
        input.remove();
        resolve(file);
      };
      const onChange = (): void => {
        settle(input.files?.[0]);
      };
      const onCancel = (): void => {
        settle(undefined);
      };
      input.addEventListener('change', onChange);
      input.addEventListener('cancel', onCancel);
      doc.body.appendChild(input);
      // Synchronous on purpose: the click must run inside the user's gesture.
      input.click();
    });
}
