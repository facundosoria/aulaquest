import { describe, it, expect, afterEach, vi } from 'vitest';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import {
  resolveTokenTheme,
  buildTokenColorRules,
  buildWorkbenchColorMap,
  getToken,
  withAlpha,
} from './theme';
import { setupLocalWorkers, HeadlessStubWorker } from './workers';
import { observeWorkbenchLayout } from './workbench-layout';
import { clearPersistedWorkbenchState } from './persisted-state';

describe('B1 VS Code Workbench Bootstrap', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  describe('container layout', () => {
    it('lays out immediately and whenever the sized container changes', () => {
      const layout = vi.fn();
      const observe = vi.fn();
      const disconnect = vi.fn();
      class FakeResizeObserver {
        static instance: FakeResizeObserver | undefined;
        constructor(readonly callback: ResizeObserverCallback) {
          FakeResizeObserver.instance = this;
        }
        observe = observe;
        disconnect = disconnect;
      }
      vi.stubGlobal('ResizeObserver', FakeResizeObserver);
      const container = {} as HTMLElement;

      const dispose = observeWorkbenchLayout(container, layout);

      expect(layout).toHaveBeenCalledOnce();
      expect(observe).toHaveBeenCalledWith(container);
      // Triggering the callback models a real post-mount resize from hidden to visible.
      const observer = FakeResizeObserver.instance;
      observer?.callback([], observer as unknown as ResizeObserver);
      expect(layout).toHaveBeenCalledTimes(2);

      dispose();
      expect(disconnect).toHaveBeenCalledOnce();
    });
  });

  describe('Theme from UI tokens (WBK-006)', () => {
    it('keeps packaged language extensions enabled while closing installation surfaces', () => {
      const source = readFileSync(
        fileURLToPath(new URL('./workbench-bootstrap.ts', import.meta.url)),
        'utf8',
      );

      expect(source).toContain('additionalBuiltinExtensions: []');
      expect(source).not.toContain('disabledExtensions: true');
      expect(source).toContain('PROHIBITED_SERVICES_CONFIG_DEFAULTS');
    });

    it('resolves fallback tokens when document is absent or tokens unset', () => {
      const theme = resolveTokenTheme();
      expect(theme.surface).toBe('#1e1f21');
      expect(theme.accent).toBe('#c47a68');
      expect(theme.fg).toBe('#e4e2dc');
      expect(theme.muted).toBe('#8f918e');
      expect(theme.divider).toBe('#3a3b3e');
    });

    it('formats alpha correctly on 6-character hex colors', () => {
      expect(withAlpha('#112233', '80')).toBe('#11223380');
      expect(withAlpha('var(--accent)', '80')).toBe('var(--accent)');
    });

    it('builds workbench color map from resolved tokens', () => {
      const theme = resolveTokenTheme();
      const map = buildWorkbenchColorMap(theme);
      expect(map['editor.background']).toBe(theme.surface);
      expect(map['editor.foreground']).toBe(theme.fg);
      expect(map['sideBar.background']).toBe(theme.surface);
      expect(map['activityBar.background']).toBe(theme.surface);
      expect(map['statusBar.background']).toBe(theme.surface);
      expect(map['titleBar.activeBackground']).toBe(theme.surface);
      expect(map['focusBorder']).toBe(theme.accent);
    });

    it('builds token-derived TextMate rules for every bundled language', () => {
      const theme = resolveTokenTheme();
      const scopes = buildTokenColorRules(theme).flatMap((rule) => rule.scope);

      expect(scopes).toEqual(
        expect.arrayContaining([
          'markup.heading.markdown',
          'storage.type.java',
          'keyword.control.python',
          'support.type.property-name.json',
          'entity.name.tag.xml',
          'entity.name.tag.yaml',
          'keyword.control.ts',
          'keyword.control.js',
          'keyword.control.css',
          'storage.type.ts',
          'storage.type.js',
          'entity.name.tag.html',
          'entity.name.tag.css',
        ]),
      );
    });

    it('extracts live computed style tokens when documentElement is available', () => {
      const originalDoc = globalThis.document;
      const getComputedStyleMock = vi.fn().mockReturnValue({
        getPropertyValue: (name: string) => {
          if (name === '--surface') return '#001122';
          if (name === '--accent') return '#ff5500';
          return '';
        },
      });

      vi.stubGlobal('getComputedStyle', getComputedStyleMock);
      vi.stubGlobal('document', {
        documentElement: {
          dataset: { theme: 'light' },
        },
      });

      try {
        expect(getToken('--surface', '#default')).toBe('#001122');
        expect(getToken('--accent', '#default')).toBe('#ff5500');
        expect(getToken('--missing', '#default')).toBe('#default');

        const liveTheme = resolveTokenTheme();
        expect(liveTheme.isLight).toBe(true);
        expect(liveTheme.surface).toBe('#001122');
        expect(liveTheme.accent).toBe('#ff5500');
      } finally {
        vi.unstubAllGlobals();
        globalThis.document = originalDoc;
      }
    });
  });

  describe('Local Workers (no remote URLs)', () => {
    it('configures MonacoEnvironment with local getWorker returning Worker', async () => {
      setupLocalWorkers();
      expect(globalThis.MonacoEnvironment).toBeDefined();
      const environment = globalThis.MonacoEnvironment;
      expect(typeof environment?.getWorker).toBe('function');
      if (!environment?.getWorker) throw new Error('MonacoEnvironment worker factory missing');

      const worker = await Promise.resolve(
        environment.getWorker('testModule', 'editorWorkerService'),
      );
      expect(worker).toBeDefined();
      expect(typeof worker.postMessage).toBe('function');
      expect(typeof worker.terminate).toBe('function');
    });

    it('HeadlessStubWorker satisfies Worker interface', () => {
      const stub = new HeadlessStubWorker();
      expect(stub.dispatchEvent()).toBe(true);
      expect(() => {
        stub.postMessage();
      }).not.toThrow();
      expect(() => {
        stub.terminate();
      }).not.toThrow();
    });
  });

  describe('persisted workbench state', () => {
    it('drops only the VS Code state databases, so tabs of a previous attempt do not come back', async () => {
      const deleted: string[] = [];
      const idb = {
        databases: () =>
          Promise.resolve([
            { name: 'vscode-web-state-db-global' },
            { name: 'vscode-web-state-db--484474a9' },
            { name: 'unrelated-db' },
          ]),
        deleteDatabase: (name: string) => {
          deleted.push(name);
          const request: { onsuccess?: () => void } = {};
          queueMicrotask(() => request.onsuccess?.());
          return request as unknown as IDBOpenDBRequest;
        },
      };

      await clearPersistedWorkbenchState(idb);

      expect(deleted).toEqual(['vscode-web-state-db-global', 'vscode-web-state-db--484474a9']);
    });

    it('never blocks the editor when the browser cannot list databases', async () => {
      await expect(clearPersistedWorkbenchState(undefined)).resolves.toBeUndefined();
      await expect(
        clearPersistedWorkbenchState({
          databases: () => Promise.reject(new Error('denied')),
          deleteDatabase: () => ({}) as unknown as IDBOpenDBRequest,
        }),
      ).resolves.toBeUndefined();
    });
  });

  describe('Bundle safety', () => {
    it('registers TypeScript, HTML and CSS default extensions alongside existing languages (F6)', () => {
      const source = readFileSync(
        fileURLToPath(new URL('./workbench-bootstrap.ts', import.meta.url)),
        'utf8',
      );

      expect(source).toContain('@codingame/monaco-vscode-typescript-basics-default-extension');
      expect(source).toContain(
        '@codingame/monaco-vscode-typescript-language-features-default-extension',
      );
      expect(source).toContain('@codingame/monaco-vscode-html-default-extension');
      expect(source).toContain('@codingame/monaco-vscode-css-default-extension');
      expect(source).toContain('@codingame/monaco-vscode-java-default-extension');
      expect(source).toContain('@codingame/monaco-vscode-python-default-extension');
      expect(source).toContain('@codingame/monaco-vscode-json-default-extension');
      expect(source).toContain('@codingame/monaco-vscode-xml-default-extension');
      expect(source).toContain('@codingame/monaco-vscode-yaml-default-extension');
    });

    it('contains no remote URL literals in the bootstrap source', () => {
      const source = readFileSync(
        fileURLToPath(new URL('./workbench-bootstrap.ts', import.meta.url)),
        'utf8',
      );
      expect(source).not.toMatch(/https?:\/\//i);
      expect(source).not.toMatch(/wss?:\/\//i);
    });

    it('uses the full workbench override without standalone editor or views overrides', () => {
      const source = readFileSync(
        fileURLToPath(new URL('./workbench-bootstrap.ts', import.meta.url)),
        'utf8',
      );

      expect(source).toContain('@codingame/monaco-vscode-workbench-service-override');
      expect(source).not.toContain('@codingame/monaco-vscode-editor-service-override');
      expect(source).not.toContain('@codingame/monaco-vscode-views-service-override');
      expect(source).not.toContain('getEditorServiceOverride');
      expect(source).not.toContain('getViewsServiceOverride');
    });
  });
});
