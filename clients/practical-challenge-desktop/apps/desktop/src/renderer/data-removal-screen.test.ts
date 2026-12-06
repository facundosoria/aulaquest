import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { DataRemovalInventoryView, DataRemovalResultView } from '../shared/ipc';
import { initDataRemovalScreen, type DataRemovalScreen } from './data-removal-screen';
import { setLocale, t } from './i18n';

class FakeNode {
  readonly children: (FakeNode | string)[] = [];
  readonly attributes = new Map<string, string>();
  readonly listeners = new Map<string, (() => void)[]>();
  className = '';
  textContent = '';
  id = '';
  type = '';
  value = '';
  checked = false;
  disabled = false;
  hidden = false;
  maxLength = 0;
  autocomplete = '';
  placeholder = '';

  constructor(readonly tag: string) {}

  append(...nodes: (FakeNode | string)[]): void {
    for (const node of nodes) {
      this.children.push(node);
      this.textContent += typeof node === 'string' ? node : node.textContent;
    }
  }

  replaceChildren(...nodes: (FakeNode | string)[]): void {
    this.children.splice(0, this.children.length, ...nodes);
    this.textContent = '';
    for (const node of nodes) {
      this.textContent += typeof node === 'string' ? node : node.textContent;
    }
  }

  setAttribute(name: string, value: string): void {
    this.attributes.set(name, value);
  }

  addEventListener(type: string, listener: () => void): void {
    const current = this.listeners.get(type) ?? [];
    current.push(listener);
    this.listeners.set(type, current);
  }

  dispatch(type: string): void {
    for (const listener of this.listeners.get(type) ?? []) listener();
  }
}

class FakeButton extends FakeNode {
  readonly kind = 'button';
}

class FakeDocument {
  createElement(tag: string): FakeNode {
    return tag === 'button' ? new FakeButton(tag) : new FakeNode(tag);
  }
}

const inventoryView = (
  overrides: Partial<DataRemovalInventoryView> = {},
): DataRemovalInventoryView => ({
  sessionActive: false,
  dockerAvailable: true,
  appData: ['logs'],
  pendingEvidence: 0,
  containers: 0,
  networks: 0,
  scratchVolumes: 0,
  workspaces: [],
  images: [],
  warning: null,
  notes: [],
  ...overrides,
});

const removed = (): DataRemovalResultView => ({
  kind: 'done',
  removed: 1,
  failures: [],
  keptWorkspaces: [],
  rejected: [],
});

const elements = new Map<string, FakeNode>();
let screen: DataRemovalScreen;
const hooks = { show: vi.fn(), leave: vi.fn() };
const inventoryApi = vi.fn<() => Promise<DataRemovalInventoryView>>();
const runApi = vi.fn<(request: unknown) => Promise<DataRemovalResultView>>();
const finishApi = vi.fn<() => Promise<void>>();

function element(id: string): FakeNode {
  const node = elements.get(id);
  if (node === undefined) throw new Error(`missing fake element ${id}`);
  return node;
}

function findAllByType(node: FakeNode, type: string): FakeNode[] {
  const found: FakeNode[] = [];
  const visit = (current: FakeNode): void => {
    if (current.type === type) found.push(current);
    for (const child of current.children) {
      if (typeof child !== 'string') visit(child);
    }
  };
  visit(node);
  return found;
}

function workspaceInputs() {
  const list = element('data-removal-workspace-list');
  const box = findAllByType(list, 'checkbox')[0];
  const typed = findAllByType(list, 'text')[0];
  if (box === undefined || typed === undefined) {
    throw new Error('the workspace inputs were not rendered');
  }
  return { box, typed };
}

beforeEach(() => {
  elements.clear();
  hooks.show.mockClear();
  hooks.leave.mockClear();
  inventoryApi.mockReset();
  runApi.mockReset();
  finishApi.mockReset();
  inventoryApi.mockResolvedValue(inventoryView());
  runApi.mockResolvedValue(removed());
  finishApi.mockResolvedValue(undefined);

  const document = new FakeDocument();
  for (const id of [
    'data-removal-refused',
    'data-removal-summary',
    'data-removal-workspaces',
    'data-removal-warning',
    'data-removal-workspace-list',
    'data-removal-result',
    'data-removal-open',
  ]) {
    elements.set(id, new FakeNode('div'));
  }
  for (const id of ['data-removal-run', 'data-removal-back', 'data-removal-finish']) {
    elements.set(id, new FakeButton('button'));
  }

  vi.stubGlobal('document', {
    createElement: (tag: string) => document.createElement(tag),
    getElementById: (id: string) => elements.get(id) ?? null,
  });
  vi.stubGlobal('HTMLButtonElement', FakeButton);
  vi.stubGlobal('window', {
    tpi: { dataRemoval: { inventory: inventoryApi, run: runApi, finish: finishApi } },
  });

  screen = initDataRemovalScreen(hooks);
});

afterEach(() => {
  vi.unstubAllGlobals();
  setLocale('es');
});

describe('initDataRemovalScreen', () => {
  it('loads the inventory when the screen opens', async () => {
    inventoryApi.mockResolvedValue(
      inventoryView({
        appData: ['logs', 'cache'],
        pendingEvidence: 2,
        warning: 'Unpushed work',
        workspaces: [{ name: 'workspace-1', keySuffix: 'abcd' }],
      }),
    );

    element('data-removal-open').dispatch('click');
    await vi.waitFor(() => {
      expect(inventoryApi).toHaveBeenCalledOnce();
      expect(element('data-removal-summary').textContent).toContain('logs');
      expect(element('data-removal-summary').textContent).toContain('cache');
    });

    expect(hooks.show).toHaveBeenCalledOnce();
    expect(element('data-removal-warning').textContent).toBe('Unpushed work');
    expect(element('data-removal-workspaces').hidden).toBe(false);
    expect(findAllByType(element('data-removal-workspace-list'), 'checkbox')).toHaveLength(1);
    expect(element('data-removal-result').hidden).toBe(true);
    expect(element('data-removal-finish').hidden).toBe(true);
  });

  it('refuses to run while a session is active', async () => {
    inventoryApi.mockResolvedValue(
      inventoryView({
        sessionActive: true,
        workspaces: [{ name: 'workspace-1', keySuffix: 'abcd' }],
      }),
    );

    element('data-removal-open').dispatch('click');
    await vi.waitFor(() => {
      expect(element('data-removal-refused').hidden).toBe(false);
    });

    expect(element('data-removal-refused').textContent).toBe(t('removal.sessionActive'));
    expect(element('data-removal-run').disabled).toBe(true);
  });

  it('hides the workspace section when there are no workspaces', async () => {
    inventoryApi.mockResolvedValue(inventoryView({ workspaces: [], warning: null }));

    element('data-removal-open').dispatch('click');
    await vi.waitFor(() => {
      expect(element('data-removal-workspaces').hidden).toBe(true);
    });

    expect(findAllByType(element('data-removal-workspace-list'), 'checkbox')).toHaveLength(0);
    expect(element('data-removal-run').disabled).toBe(false);
  });

  it('requires the matching suffix before running a checked workspace', async () => {
    inventoryApi.mockResolvedValue(
      inventoryView({ workspaces: [{ name: 'workspace-1', keySuffix: 'abcd' }] }),
    );

    element('data-removal-open').dispatch('click');
    await vi.waitFor(() => {
      expect(findAllByType(element('data-removal-workspace-list'), 'checkbox')).toHaveLength(1);
    });

    const { box, typed } = workspaceInputs();
    expect(typed.disabled).toBe(true);
    expect(element('data-removal-run').disabled).toBe(false);

    box.checked = true;
    box.dispatch('change');
    expect(typed.disabled).toBe(false);
    expect(element('data-removal-run').disabled).toBe(true);

    typed.value = 'wrong';
    typed.dispatch('input');
    expect(element('data-removal-run').disabled).toBe(true);

    typed.value = 'abcd';
    typed.dispatch('input');
    expect(element('data-removal-run').disabled).toBe(false);

    element('data-removal-run').dispatch('click');
    await vi.waitFor(() => {
      expect(runApi).toHaveBeenCalledWith({
        workspaceVolumes: [{ name: 'workspace-1', confirmation: 'abcd' }],
      });
      expect(element('data-removal-result').hidden).toBe(false);
    });

    expect(element('data-removal-finish').hidden).toBe(false);
  });

  it('shows the failure result and keeps finish hidden when the run rejects', async () => {
    runApi.mockRejectedValueOnce(new Error('boom'));

    element('data-removal-open').dispatch('click');
    await vi.waitFor(() => {
      expect(inventoryApi).toHaveBeenCalledOnce();
    });
    element('data-removal-run').dispatch('click');
    await vi.waitFor(() => {
      expect(element('data-removal-result').textContent).toBe(t('removal.failed'));
    });

    expect(element('data-removal-result').hidden).toBe(false);
    expect(element('data-removal-finish').hidden).toBe(true);
  });

  it('wires back and finish to their hooks', async () => {
    element('data-removal-open').dispatch('click');
    await vi.waitFor(() => {
      expect(inventoryApi).toHaveBeenCalledOnce();
    });

    element('data-removal-back').dispatch('click');
    element('data-removal-finish').dispatch('click');
    await vi.waitFor(() => {
      expect(finishApi).toHaveBeenCalledOnce();
    });

    expect(hooks.leave).toHaveBeenCalledOnce();
  });

  it('words the open screen again in another language, keeping the ticks and the typed text', async () => {
    inventoryApi.mockResolvedValue(
      inventoryView({ workspaces: [{ name: 'workspace-1', keySuffix: 'abcd' }] }),
    );
    runApi.mockResolvedValue({
      kind: 'done',
      removed: 1,
      failures: [],
      keptWorkspaces: [],
      rejected: [{ name: 'workspace-9', reason: 'not-in-inventory' }],
    });
    element('data-removal-open').dispatch('click');
    await vi.waitFor(() => {
      expect(findAllByType(element('data-removal-workspace-list'), 'checkbox')).toHaveLength(1);
    });
    element('data-removal-run').dispatch('click');
    await vi.waitFor(() => {
      expect(element('data-removal-result').hidden).toBe(false);
    });
    const { box, typed } = workspaceInputs();
    box.checked = true;
    box.dispatch('change');
    typed.value = 'ab';
    typed.dispatch('input');

    setLocale('en');
    await screen.relabel();

    expect(element('data-removal-result').textContent).toContain(t('removal.reason.notFound'));
    expect(t('removal.reason.notFound')).not.toBe(t('removal.reason.kept'));
    const after = workspaceInputs();
    expect(after.typed).toBe(typed);
    expect(after.typed.value).toBe('ab');
    expect(after.box.checked).toBe(true);
    expect(after.typed.placeholder).toBe(t('removal.confirm.placeholder'));
    expect(inventoryApi).toHaveBeenCalledTimes(2);
  });

  it('does nothing while the screen is closed', async () => {
    await screen.relabel();
    expect(inventoryApi).not.toHaveBeenCalled();
  });
});
