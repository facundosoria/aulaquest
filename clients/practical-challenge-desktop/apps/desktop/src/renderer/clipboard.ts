/** What a copy can use; both parts are optional so the order of attempts runs under node tests. */
export interface ClipboardDeps {
  readonly clipboard?: { writeText(text: string): Promise<void> };
  readonly execCommandCopy?: (text: string) => boolean;
}

/**
 * Copies text for the browser UI: the async clipboard first (secure contexts only), then the legacy
 * `execCommand('copy')` that also works over plain HTTP. Resolves `false` when nothing worked.
 */
export async function copyText(text: string, deps: ClipboardDeps): Promise<boolean> {
  if (deps.clipboard !== undefined) {
    try {
      await deps.clipboard.writeText(text);
      return true;
    } catch {
      // Denied or unavailable: try the legacy path.
    }
  }
  if (deps.execCommandCopy !== undefined) {
    try {
      return deps.execCommandCopy(text);
    } catch {
      return false;
    }
  }
  return false;
}

interface TextareaLike {
  value: string;
  readonly style: Record<string, string>;
  setAttribute(name: string, value: string): void;
  select(): void;
  remove(): void;
}

interface WindowLike {
  readonly isSecureContext: boolean;
  readonly navigator: { readonly clipboard?: { writeText(text: string): Promise<void> } };
}

interface DocumentLike {
  readonly body: { appendChild(node: never): unknown };
  createElement(tag: 'textarea'): TextareaLike;
  execCommand(command: 'copy'): boolean;
}

/** The real browser deps; `navigator.clipboard` only counts in a secure context. */
export function browserClipboardDeps(win: WindowLike, doc: DocumentLike): ClipboardDeps {
  const clipboard = win.isSecureContext ? win.navigator.clipboard : undefined;
  return {
    ...(clipboard === undefined ? {} : { clipboard }),
    execCommandCopy: (text) => {
      const area = doc.createElement('textarea');
      area.value = text;
      area.setAttribute('readonly', '');
      area.style['position'] = 'fixed';
      area.style['left'] = '-9999px';
      area.style['top'] = '0';
      doc.body.appendChild(area as never);
      try {
        area.select();
        return doc.execCommand('copy');
      } finally {
        area.remove();
      }
    },
  };
}
