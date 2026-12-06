import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import type * as CardViewModule from './card-view';
import type { CardModel } from './card-model';

class FakeNode {
  readonly children: FakeNode[] = [];
  readonly attributes = new Map<string, string>();
  readonly listeners = new Map<string, ((event: FakeEvent) => void)[]>();
  readonly dataset: Record<string, string> = {};
  readonly style: Record<string, string> = {};
  className = '';
  textContent = '';
  id = '';
  value = '';
  type = '';
  checked = false;
  disabled = false;
  hidden = false;
  open = false;
  focused = false;
  href = '';
  target = '';
  rel = '';
  title = '';
  tabIndex = 0;
  htmlFor = '';
  maxLength = 0;
  autocomplete = '';
  autocapitalize = '';
  spellcheck = false;
  placeholder = '';

  constructor(readonly tag: string) {}

  append(...nodes: FakeNode[]): void {
    for (const node of nodes) {
      this.children.push(node);
      this.textContent += node.textContent;
    }
  }

  replaceChildren(...nodes: FakeNode[]): void {
    this.children.splice(0, this.children.length, ...nodes);
    this.textContent = '';
    for (const node of nodes) {
      this.textContent += node.textContent;
    }
  }

  setAttribute(name: string, value: string): void {
    this.attributes.set(name, value);
    if (name === 'id') this.id = value;
    if (name === 'class') this.className = value;
  }

  removeAttribute(name: string): void {
    this.attributes.delete(name);
  }

  addEventListener(type: string, listener: (event: FakeEvent) => void): void {
    const current = this.listeners.get(type) ?? [];
    current.push(listener);
    this.listeners.set(type, current);
  }

  dispatch(type: string, event: FakeEvent = { preventDefault: vi.fn() }): FakeEvent {
    for (const listener of this.listeners.get(type) ?? []) listener(event);
    return event;
  }

  focus(): void {
    this.focused = true;
  }

  querySelector(selector: string): FakeNode | null {
    const className = selector.startsWith('.') ? selector.slice(1) : selector;
    if (this.className.split(/\s+/).includes(className)) return this;
    for (const child of this.children) {
      const found = child.querySelector(selector);
      if (found !== null) return found;
    }
    return null;
  }
}

class FakeForm extends FakeNode {
  noValidate = false;
}

interface FakeEvent {
  preventDefault(): void;
}

class FakeDocument {
  createElement(tag: string): FakeNode {
    return tag === 'form' ? new FakeForm(tag) : new FakeNode(tag);
  }

  createTextNode(text: string): FakeNode {
    const node = new FakeNode('#text');
    node.textContent = text;
    return node;
  }
}

function findAllByTag(node: FakeNode, tag: string): FakeNode[] {
  const found: FakeNode[] = [];
  const visit = (current: FakeNode): void => {
    if (current.tag === tag) found.push(current);
    for (const child of current.children) visit(child);
  };
  visit(node);
  return found;
}

function findByTag(node: FakeNode, tag: string): FakeNode | undefined {
  return findAllByTag(node, tag)[0];
}

function findByAttribute(node: FakeNode, name: string, value: string): FakeNode | undefined {
  if (node.attributes.get(name) === value) return node;
  for (const child of node.children) {
    const found = findByAttribute(child, name, value);
    if (found !== undefined) return found;
  }
  return undefined;
}

function findByDataset(node: FakeNode, key: string, value: string): FakeNode | undefined {
  if (node.dataset[key] === value) return node;
  for (const child of node.children) {
    const found = findByDataset(child, key, value);
    if (found !== undefined) return found;
  }
  return undefined;
}

let view: typeof CardViewModule;
let root: FakeNode;
const onAction = vi.fn();
const deps = { onAction };

const card = (overrides: Partial<CardModel> = {}): CardModel => ({
  step: 2,
  variant: 'pairing-v1',
  title: 'Pair your attempt',
  lead: 'Use the code from the web',
  panels: [],
  ...overrides,
});

const panel = (
  overrides: Partial<CardModel['panels'][number]> = {},
): CardModel['panels'][number] => ({
  blocks: [],
  actions: {},
  ...overrides,
});

beforeAll(async () => {
  vi.stubGlobal('document', new FakeDocument());
  vi.stubGlobal('HTMLFormElement', FakeForm);
  view = await import('./card-view');
});

afterAll(() => {
  vi.unstubAllGlobals();
});

beforeEach(() => {
  root = new FakeNode('main');
  onAction.mockClear();
  view.clearCode();
  view.resetDisclosures();
});

describe('renderCard', () => {
  it('renders the title, lead, step and variant', () => {
    const title = view.renderCard(
      root as unknown as HTMLElement,
      card(),
      deps,
    ) as unknown as FakeNode;

    expect(title.id).toBe('step-title');
    expect(title.tabIndex).toBe(-1);
    expect(title.textContent).toBe('Pair your attempt');
    expect(findByDataset(root, 'step', '2')?.dataset['variant']).toBe('pairing-v1');
    expect(root.textContent).toContain('Use the code from the web');
  });

  it('keeps text as text and renders no action for an empty row', () => {
    view.renderCard(
      root as unknown as HTMLElement,
      card({ panels: [panel({ blocks: [{ kind: 'text', text: '<b>Hello</b>' }] })] }),
      deps,
    );

    expect(findByTag(root, 'b')).toBeUndefined();
    expect(root.textContent).toContain('<b>Hello</b>');
    expect(findAllByTag(root, 'button')).toHaveLength(0);
  });

  it('wires primary, secondary and link actions', () => {
    view.renderCard(
      root as unknown as HTMLElement,
      card({
        panels: [
          panel({
            actions: {
              primary: { id: 'pair-submit', label: 'Continue' },
              secondary: [{ id: 'logout', label: 'Log out', hint: 'End the session' }],
              links: [{ id: 'open-web', label: 'Open web', href: 'https://example.test' }],
            },
          }),
        ],
      }),
      deps,
    );

    const primary = findByDataset(root, 'action', 'pair-submit');
    const secondary = findByDataset(root, 'action', 'logout');
    const link = findByDataset(root, 'action', 'open-web');

    expect(primary?.type).toBe('button');
    primary?.dispatch('click');
    expect(onAction).toHaveBeenCalledWith('pair-submit', undefined);

    expect(secondary?.title).toBe('End the session');
    expect(secondary?.attributes.get('aria-description')).toBe('End the session');
    secondary?.dispatch('click');
    expect(onAction).toHaveBeenCalledWith('logout', undefined);

    expect(link?.tag).toBe('a');
    expect(link?.href).toBe('https://example.test');
    expect(link?.target).toBe('_blank');
    expect(link?.rel).toBe('noopener');
  });

  it('turns a code field into a form that submits the pairing action', () => {
    view.renderCard(
      root as unknown as HTMLElement,
      card({
        panels: [
          panel({
            blocks: [
              {
                kind: 'code-field',
                label: 'Code',
                hint: 'Eight characters',
                placeholder: 'ABCD-EFGH',
                invalid: true,
              },
            ],
            actions: { primary: { id: 'pair-submit', label: 'Continue' } },
          }),
        ],
      }),
      deps,
    );

    const form = findByTag(root, 'form') as FakeForm;
    expect(form.noValidate).toBe(true);

    const input = view.codeInputElement() as unknown as FakeNode;
    expect(input.placeholder).toBe('ABCD-EFGH');
    expect(input.attributes.get('aria-describedby')).toBe('code-hint');
    expect(input.attributes.get('aria-invalid')).toBe('true');

    const submit = findByDataset(root, 'action', 'pair-submit');
    expect(submit?.type).toBe('submit');
    const preventDefault = vi.fn();
    form.dispatch('submit', { preventDefault });
    expect(preventDefault).toHaveBeenCalledOnce();
    expect(onAction).toHaveBeenCalledWith('pair-submit');
  });

  it('accepts a pasted code instead of blocking it', () => {
    view.renderCard(root as unknown as HTMLElement, card(), deps);
    const input = view.codeInputElement() as unknown as FakeNode;
    const preventDefault = vi.fn();
    input.dispatch('paste', { preventDefault });
    expect(preventDefault).not.toHaveBeenCalled();
    expect(input.listeners.get('paste') ?? []).toHaveLength(0);
  });

  it('keeps the pairing code across renders and exposes its helpers', () => {
    view.renderCard(root as unknown as HTMLElement, card(), deps);
    const input = view.codeInputElement() as unknown as FakeNode;
    const listener = vi.fn();
    view.onCodeInput(listener);

    input.value = 'ABCD';
    input.dispatch('input');
    expect(listener).toHaveBeenCalledOnce();
    expect(view.codeValue()).toBe('ABCD');

    view.renderCard(root as unknown as HTMLElement, card({ variant: 'pairing-v2' }), deps);
    expect(view.codeValue()).toBe('ABCD');

    view.clearCode();
    expect(view.codeValue()).toBe('');
    view.focusCode();
    expect(input.focused).toBe(true);
  });

  it('marks the banner as live and renders its content', () => {
    view.renderCard(
      root as unknown as HTMLElement,
      card({
        panels: [
          panel({
            blocks: [
              {
                kind: 'banner',
                tone: 'warn',
                title: 'Careful',
                text: 'Read this',
                code: 'W-1',
                live: 'alert',
                busy: true,
              },
            ],
          }),
        ],
      }),
      deps,
    );

    const banner = findByAttribute(root, 'role', 'alert');
    expect(banner).toBeDefined();
    expect(banner?.textContent).toContain('Careful');
    expect(banner?.textContent).toContain('Read this');
    expect(banner?.textContent).toContain('W-1');
  });

  it('keeps a disclosure state across renders and resets it explicitly', () => {
    const cardWithDisclosure = card({
      panels: [
        panel({
          blocks: [
            {
              kind: 'disclosure',
              summary: 'More',
              aside: 'Details',
              body: [{ kind: 'text', text: 'Inside' }],
            },
          ],
        }),
      ],
    });

    view.renderCard(root as unknown as HTMLElement, cardWithDisclosure, deps);
    const details = findByTag(root, 'details');
    expect(details?.open).toBe(false);
    if (details === undefined) throw new Error('the disclosure was not rendered');
    details.open = true;
    details.dispatch('toggle');

    root = new FakeNode('main');
    view.renderCard(root as unknown as HTMLElement, cardWithDisclosure, deps);
    expect(findByTag(root, 'details')?.open).toBe(true);

    view.resetDisclosures();
    root = new FakeNode('main');
    view.renderCard(root as unknown as HTMLElement, cardWithDisclosure, deps);
    expect(findByTag(root, 'details')?.open).toBe(false);
  });

  it('renders progress semantics', () => {
    view.renderCard(
      root as unknown as HTMLElement,
      card({
        panels: [
          panel({
            blocks: [
              {
                kind: 'progress',
                label: 'Preparing',
                valueText: '2 of 4',
                percent: 50,
                ariaLabel: 'Preparation progress',
              },
            ],
          }),
        ],
      }),
      deps,
    );

    const bar = findByAttribute(root, 'role', 'progressbar');
    expect(bar?.attributes.get('aria-valuenow')).toBe('50');
    expect(bar?.attributes.get('aria-valuetext')).toBe('Preparing, 2 of 4');
    expect(root.textContent).toContain('Preparing');
    expect(root.textContent).toContain('2 of 4');
  });
});
