import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { t, type MessageKey } from './i18n';
import type { SetupStepRow } from './setup-status';
import { renderSetupSteps } from './setup-view';

class FakeNode {
  readonly children: FakeNode[] = [];
  readonly attributes = new Map<string, string>();
  className = '';
  textContent = '';

  constructor(readonly tag: string) {}

  append(...nodes: FakeNode[]): void {
    this.children.push(...nodes);
  }

  setAttribute(name: string, value: string): void {
    this.attributes.set(name, value);
  }
}

class FakeList extends FakeNode {
  replaceChildren(...nodes: FakeNode[]): void {
    this.children.splice(0, this.children.length, ...nodes);
  }
}

const STATUS_COPY: readonly [SetupStepRow['status'], string, MessageKey][] = [
  ['pending', 'pending', 'prepare.status.pending'],
  ['active', 'active', 'prepare.status.active'],
  ['done', 'pass', 'prepare.status.done'],
  ['failed', 'fail', 'prepare.status.failed'],
  ['skipped', 'skipped', 'prepare.status.skipped'],
];

let list: FakeList;

beforeEach(() => {
  list = new FakeList('ol');
  vi.stubGlobal('document', {
    createElement: (tag: string) => new FakeNode(tag),
  });
});

afterEach(() => {
  vi.unstubAllGlobals();
});

function render(steps: readonly SetupStepRow[]): void {
  renderSetupSteps(list as unknown as HTMLElement, steps);
}

describe('renderSetupSteps', () => {
  it.each(STATUS_COPY)('renders the %s status', (status, cssClass, messageKey) => {
    render([{ id: 'images', label: 'Images', status, detail: 'Downloading' }]);

    expect(list.children).toHaveLength(1);
    const item = list.children[0];
    expect(item?.tag).toBe('li');
    expect(item?.className).toBe(`check check--${cssClass}`);

    const [badge, body] = item?.children ?? [];
    expect(badge?.tag).toBe('span');
    expect(badge?.className).toBe('check__icon');
    expect(badge?.textContent).not.toBe('');
    expect(badge?.attributes.get('role')).toBe('img');
    expect(badge?.attributes.get('aria-label')).toBe(t(messageKey));

    expect(body?.tag).toBe('div');
    expect(body?.className).toBe('check__body');
    expect(body?.children[0]?.className).toBe('check__title');
    expect(body?.children[0]?.textContent).toBe('Images');
    expect(body?.children[1]?.className).toBe('check__detail');
    expect(body?.children[1]?.textContent).toBe('Downloading');
  });

  it('omits the detail line when the step has none', () => {
    render([{ id: 'images', label: 'Images', status: 'done' }]);

    const body = list.children[0]?.children[1];
    expect(body?.children).toHaveLength(1);
    expect(body?.children[0]?.textContent).toBe('Images');
  });

  it('replaces the previous rows on every render', () => {
    render([
      { id: 'images', label: 'Images', status: 'done' },
      { id: 'workspace', label: 'Workspace', status: 'active' },
    ]);
    expect(list.children).toHaveLength(2);

    render([{ id: 'editor', label: 'Editor', status: 'pending' }]);
    expect(list.children).toHaveLength(1);
    expect(list.children[0]?.children[1]?.children[0]?.textContent).toBe('Editor');
  });

  it('keeps labels as text and never builds markup from them', () => {
    render([{ id: 'images', label: '<b>Images</b>', status: 'pending' }]);

    const body = list.children[0]?.children[1];
    expect(body?.children[0]?.textContent).toBe('<b>Images</b>');
    expect(body?.children[0]?.children).toHaveLength(0);
  });
});
