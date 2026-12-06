// A tiny, safe renderer for the consent text (headings, paragraphs, bullet lists and **bold**).
// It builds DOM nodes with textContent only, so a text can never inject markup (the CSP forbids
// inline scripts anyway). The text shown is exactly the text that is hashed and sent.

export interface InlinePart {
  readonly text: string;
  readonly bold: boolean;
}

export type ConsentBlock =
  | { readonly kind: 'heading'; readonly level: 1 | 2; readonly parts: readonly InlinePart[] }
  | { readonly kind: 'paragraph'; readonly parts: readonly InlinePart[] }
  | { readonly kind: 'list'; readonly items: readonly (readonly InlinePart[])[] };

export function parseInline(text: string): InlinePart[] {
  return text
    .split('**')
    .map((chunk, index) => ({ text: chunk, bold: index % 2 === 1 }))
    .filter((part) => part.text !== '');
}

export function parseConsent(markdown: string): ConsentBlock[] {
  const blocks: ConsentBlock[] = [];
  let paragraph: string[] = [];
  let list: (readonly InlinePart[])[] = [];

  const flush = (): void => {
    if (paragraph.length > 0) {
      blocks.push({ kind: 'paragraph', parts: parseInline(paragraph.join(' ')) });
      paragraph = [];
    }
    if (list.length > 0) {
      blocks.push({ kind: 'list', items: list });
      list = [];
    }
  };

  for (const raw of markdown.split('\n')) {
    const line = raw.trimEnd();
    const heading = /^(#{1,2}) (.+)$/.exec(line);
    const bullet = /^- (.+)$/.exec(line);
    const continuation = /^ {2,}(\S.*)$/.exec(line);
    if (heading?.[1] !== undefined && heading[2] !== undefined) {
      flush();
      blocks.push({
        kind: 'heading',
        level: heading[1].length === 1 ? 1 : 2,
        parts: parseInline(heading[2]),
      });
    } else if (bullet?.[1] !== undefined) {
      if (paragraph.length > 0) {
        flush();
      }
      list.push(parseInline(bullet[1]));
    } else if (continuation?.[1] !== undefined && list.length > 0) {
      const last = list.pop();
      list.push([...(last ?? []), ...parseInline(` ${continuation[1]}`)]);
    } else if (line.trim() === '') {
      flush();
    } else {
      if (list.length > 0) {
        flush();
      }
      paragraph.push(line.trim());
    }
  }
  flush();
  return blocks;
}

function fill(node: HTMLElement, parts: readonly InlinePart[]): HTMLElement {
  for (const part of parts) {
    if (part.bold) {
      const strong = document.createElement('strong');
      strong.textContent = part.text;
      node.append(strong);
    } else {
      node.append(document.createTextNode(part.text));
    }
  }
  return node;
}

/** Replaces the children of `target` with the rendered consent text. */
export function renderConsent(target: HTMLElement, markdown: string): void {
  target.replaceChildren();
  for (const block of parseConsent(markdown)) {
    if (block.kind === 'heading') {
      target.append(fill(document.createElement(block.level === 1 ? 'h3' : 'h4'), block.parts));
    } else if (block.kind === 'paragraph') {
      target.append(fill(document.createElement('p'), block.parts));
    } else {
      const ul = document.createElement('ul');
      for (const item of block.items) {
        ul.append(fill(document.createElement('li'), item));
      }
      target.append(ul);
    }
  }
}
