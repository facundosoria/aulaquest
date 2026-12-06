export class MockElement {
  tagName: string;
  className = '';
  id = '';
  textContent = '';
  hidden = false;
  tabIndex = 0;
  type = 'button';
  value = '';
  placeholder = '';
  title = '';
  dataset: Record<string, string> = {};
  style: Record<string, string> = {};
  parent?: MockElement | undefined;
  children: MockElement[] = [];
  attributes = new Map<string, string>();
  listeners = new Map<string, ((ev?: unknown) => void)[]>();

  readonly classList = {
    add: (...classes: string[]) => {
      const current = new Set(this.className.split(/\s+/).filter(Boolean));
      classes.forEach((value) => current.add(value));
      this.className = [...current].join(' ');
    },
    remove: (...classes: string[]) => {
      const current = new Set(this.className.split(/\s+/).filter(Boolean));
      classes.forEach((value) => current.delete(value));
      this.className = [...current].join(' ');
    },
    toggle: (value: string, force?: boolean) => {
      const present = this.className.split(/\s+/).includes(value);
      const next = force ?? !present;
      if (next) this.classList.add(value);
      else this.classList.remove(value);
      return next;
    },
    contains: (value: string) => this.className.split(/\s+/).includes(value),
  };

  constructor(tagName: string) {
    this.tagName = tagName.toUpperCase();
  }

  setAttribute(k: string, v: string) {
    this.attributes.set(k, v);
  }

  getAttribute(k: string) {
    return this.attributes.get(k);
  }

  hasAttribute(k: string) {
    return this.attributes.has(k);
  }

  removeAttribute(k: string) {
    this.attributes.delete(k);
  }

  addEventListener(event: string, handler: (ev?: unknown) => void) {
    const list = this.listeners.get(event) ?? [];
    list.push(handler);
    this.listeners.set(event, list);
  }

  removeEventListener(event: string, handler: (ev?: unknown) => void) {
    const list = this.listeners.get(event) ?? [];
    this.listeners.set(
      event,
      list.filter((h) => h !== handler),
    );
  }

  dispatchEvent(event: { type: string; preventDefault?: () => void }) {
    const ev = { preventDefault: () => undefined, ...event };
    const list = this.listeners.get(ev.type) ?? [];
    for (const h of list) h(ev);
  }

  click() {
    this.dispatchEvent({ type: 'click' });
  }

  append(...items: (MockElement | string | undefined)[]) {
    for (const item of items) {
      if (item instanceof MockElement) {
        item.parent = this;
        this.children.push(item);
      } else if (typeof item === 'string') {
        const textNode = new MockElement('TEXT');
        textNode.parent = this;
        textNode.textContent = item;
        this.children.push(textNode);
      }
    }
  }

  appendChild(item: MockElement) {
    this.append(item);
    return item;
  }

  replaceChildren(...items: (MockElement | string)[]) {
    for (const child of this.children) {
      child.parent = undefined;
    }
    this.children = [];
    this.append(...items);
  }

  remove() {
    if (this.parent) {
      this.parent.children = this.parent.children.filter((c) => c !== this);
      this.parent = undefined;
    }
  }

  replaceWith(replacement: MockElement) {
    if (!this.parent) return;
    const index = this.parent.children.indexOf(this);
    replacement.parent = this.parent;
    this.parent.children[index] = replacement;
    this.parent = undefined;
  }

  querySelector(selector: string): MockElement | null {
    const results = this.querySelectorAll(selector);
    return results[0] ?? null;
  }

  querySelectorAll(selector: string): MockElement[] {
    const matches: MockElement[] = [];
    const check = (el: MockElement) => {
      let isMatch = false;
      if (selector.startsWith('.')) {
        const cls = selector.slice(1).split('.')[0] ?? '';
        if (el.className.split(/\s+/).includes(cls)) isMatch = true;
      } else if (selector.startsWith('#')) {
        if (el.id === selector.slice(1)) isMatch = true;
      } else if (selector.startsWith('[') && selector.endsWith(']')) {
        const attrExpr = selector.slice(1, -1);
        if (attrExpr.includes('=')) {
          const [rawKey, rawVal] = attrExpr.split('=');
          const key = rawKey?.trim() ?? '';
          const val = rawVal?.trim().replace(/^["']|["']$/g, '') ?? '';
          if (key.startsWith('data-')) {
            const datasetKey = key.slice(5).replace(/-([a-z])/g, (_, c: string) => c.toUpperCase());
            if (el.dataset[datasetKey] === val) isMatch = true;
          } else if (el.getAttribute(key) === val) {
            isMatch = true;
          }
        } else {
          if (el.hasAttribute(attrExpr)) isMatch = true;
        }
      } else if (el.tagName.toLowerCase() === selector.toLowerCase()) {
        isMatch = true;
      }
      if (isMatch) matches.push(el);
      for (const child of el.children) check(child);
    };
    for (const child of this.children) check(child);
    return matches;
  }

  getAllText(): string {
    let text = this.textContent;
    for (const child of this.children) {
      text += ' ' + child.getAllText();
    }
    return text.trim();
  }
}

export function setupTestDom(): () => void {
  const originalDocument = (globalThis as unknown as { document: unknown }).document;
  (globalThis as unknown as { document: unknown }).document = {
    createElement(tag: string) {
      return new MockElement(tag);
    },
  };
  return () => {
    (globalThis as unknown as { document: unknown }).document = originalDocument;
  };
}
