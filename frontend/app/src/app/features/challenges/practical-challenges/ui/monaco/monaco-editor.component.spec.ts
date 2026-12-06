import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, expect, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { MonacoEditorComponent } from './monaco-editor.component';
import { MONACO_LOADER } from './monaco-loader';
import monaco from './monaco-setup';

const loadMonacoMock = vi.fn<() => Promise<typeof monaco>>();

/** The editor is created once Monaco loaded: the component's own load resolves first. */
const monacoReady = (): Promise<unknown> => loadMonacoMock();

beforeEach(() => {
  loadMonacoMock.mockReset().mockResolvedValue(monaco);
  TestBed.configureTestingModule({
    providers: [provideSpanishI18n(), { provide: MONACO_LOADER, useValue: loadMonacoMock }],
  });
});

const mocked = { updateOptions: vi.fn(), setModelLanguage: vi.fn() };

/** Scroll and layout events every editor subscribes to, to keep the line mark tags in place. */
const layoutEvents = (): Record<string, () => { dispose: () => void }> => ({
  onDidScrollChange: vi.fn(() => ({ dispose: vi.fn() })),
  onDidLayoutChange: vi.fn(() => ({ dispose: vi.fn() })),
  onDidChangeConfiguration: vi.fn(() => ({ dispose: vi.fn() })),
});

describe('MonacoEditorComponent download failure', () => {
  it('shows the fallback message when Monaco cannot be downloaded', async () => {
    loadMonacoMock.mockRejectedValueOnce(new Error('download failed'));

    const fixture = TestBed.createComponent(MonacoEditorComponent);
    fixture.detectChanges();
    await vi.waitFor(() => {
      fixture.detectChanges();
      const fallback = (fixture.nativeElement as HTMLElement).querySelector('generic-empty-state');
      expect(fallback).not.toBeNull();
      expect(fallback?.textContent).toContain('No se pudo cargar el editor');
    });
  });
});

describe('MonacoEditorComponent reactive options', () => {
  beforeEach(() => {
    const model = {
      getValue: (): string => '',
      setValue: vi.fn(),
      onDidChangeContent: (): object => ({ dispose: vi.fn() }),
      dispose: vi.fn(),
    } as unknown as ReturnType<typeof monaco.editor.createModel>;
    const editor = {
      updateOptions: mocked.updateOptions,
      dispose: vi.fn(),
      ...layoutEvents(),
      onDidContentSizeChange: vi.fn(() => ({ dispose: vi.fn() })),
      layout: vi.fn(),
    } as unknown as ReturnType<typeof monaco.editor.create>;
    vi.spyOn(monaco.editor, 'createModel').mockReturnValue(model);
    vi.spyOn(monaco.editor, 'create').mockReturnValue(editor);
    vi.spyOn(monaco.editor, 'setModelLanguage').mockImplementation(mocked.setModelLanguage);
    vi.spyOn(monaco.editor, 'setModelMarkers').mockImplementation(() => undefined);
  });
  afterEach(() => vi.restoreAllMocks());
  it('keeps Tab indenting after Escape and toggles Tab focus only with Control+M', async () => {
    const fixture = TestBed.createComponent(MonacoEditorComponent);
    fixture.componentRef.setInput('tabFocusHint', 'Tab moves the focus');
    fixture.detectChanges();
    await monacoReady();
    const element = fixture.nativeElement as HTMLElement;
    const host = element.querySelector<HTMLElement>('.monaco-host')!;
    const status = (): string =>
      element.querySelector('.tab-focus-status')?.textContent?.trim() ?? '';
    const announcement = element.querySelector('.tab-focus-announcement');
    expect(announcement?.getAttribute('aria-live')).toBe('polite');
    expect(element.querySelector('.tab-focus-status')).toBeNull();
    mocked.updateOptions.mockClear();
    host.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    expect(mocked.updateOptions).not.toHaveBeenCalled();
    expect(fixture.componentInstance.tabFocusMode()).toBe(false);
    const toggle = new KeyboardEvent('keydown', {
      key: 'm',
      ctrlKey: true,
      bubbles: true,
      cancelable: true,
    });
    host.dispatchEvent(toggle);
    fixture.detectChanges();
    expect(toggle.defaultPrevented).toBe(true);
    expect(mocked.updateOptions).toHaveBeenLastCalledWith({ tabFocusMode: true });
    expect(status()).toBe('Tab moves the focus');
    expect(element.querySelector('.tab-focus-announcement')).toBe(announcement);
    host.dispatchEvent(new KeyboardEvent('keydown', { key: 'M', ctrlKey: true, bubbles: true }));
    fixture.detectChanges();
    expect(mocked.updateOptions).toHaveBeenLastCalledWith({ tabFocusMode: false });
    expect(status()).toBe('');
    expect(element.querySelector('.tab-focus-status')).toBeNull();
    expect(element.querySelector('.tab-focus-announcement')).toBe(announcement);
    fixture.destroy();
    mocked.updateOptions.mockClear();
    host.dispatchEvent(new KeyboardEvent('keydown', { key: 'm', ctrlKey: true, bubbles: true }));
    expect(mocked.updateOptions).not.toHaveBeenCalled();
  });
  it('unlocks the existing editor after a file is opened from the read-only empty state', async () => {
    const fixture = TestBed.createComponent(MonacoEditorComponent);
    fixture.componentRef.setInput('readOnly', true);
    fixture.detectChanges();
    await monacoReady();
    mocked.updateOptions.mockClear();
    fixture.componentRef.setInput('readOnly', false);
    fixture.detectChanges();
    expect(mocked.updateOptions).toHaveBeenCalledWith({ readOnly: false });
  });

  it('changes the model language after initialization when another file is selected', async () => {
    const fixture = TestBed.createComponent(MonacoEditorComponent);
    fixture.detectChanges();
    await monacoReady();
    mocked.setModelLanguage.mockClear();
    fixture.componentRef.setInput('language', 'java');
    fixture.detectChanges();
    expect(mocked.setModelLanguage).toHaveBeenCalled();
    expect(mocked.setModelLanguage.mock.calls.at(-1)?.[1]).toBe('java');
  });
});

describe('MonacoEditorComponent selection action', () => {
  const source = 'if (i < n) {}';
  let onSelection: (() => void) | undefined;
  let selected: { start: number; end: number } | null;
  const editor = {
    updateOptions: vi.fn(),
    dispose: vi.fn(),
    ...layoutEvents(),
    focus: vi.fn(),
    addContentWidget: vi.fn(),
    removeContentWidget: vi.fn(),
    layoutContentWidget: vi.fn(),
    executeEdits: vi.fn(),
    pushUndoStop: vi.fn(),
    addAction: vi.fn(() => ({ dispose: vi.fn() })),
    createDecorationsCollection: vi.fn(),
    onDidContentSizeChange: vi.fn(() => ({ dispose: vi.fn() })),
    layout: vi.fn(),
    onDidChangeCursorSelection: vi.fn((listener: () => void) => {
      onSelection = listener;
      return { dispose: vi.fn() };
    }),
    getSelection: vi.fn(() =>
      selected
        ? {
            isEmpty: (): boolean => false,
            getStartPosition: (): object => ({ offset: selected?.start }),
            getEndPosition: (): object => ({ offset: selected?.end }),
          }
        : null,
    ),
  };
  const decorations = { set: vi.fn() };

  beforeEach(() => {
    onSelection = undefined;
    selected = null;
    vi.clearAllMocks();
    editor.createDecorationsCollection.mockReturnValue(decorations);
    const model = {
      getValue: (): string => source,
      setValue: vi.fn(),
      onDidChangeContent: (): object => ({ dispose: vi.fn() }),
      dispose: vi.fn(),
      getValueInRange: (): string => source.slice(selected?.start, selected?.end),
      getOffsetAt: (position: { offset: number }): number => position.offset,
      getPositionAt: (offset: number): object => ({ lineNumber: 1, column: offset + 1 }),
    } as unknown as ReturnType<typeof monaco.editor.createModel>;
    vi.spyOn(monaco.editor, 'createModel').mockReturnValue(model);
    vi.spyOn(monaco.editor, 'create').mockReturnValue(
      editor as unknown as ReturnType<typeof monaco.editor.create>,
    );
    vi.spyOn(monaco.editor, 'setModelMarkers').mockImplementation(() => undefined);
  });
  afterEach(() => vi.restoreAllMocks());

  const create = async (
    canAct: (selection: { text: string }) => boolean = () => true,
  ): Promise<ComponentFixture<MonacoEditorComponent>> => {
    const fixture = TestBed.createComponent(MonacoEditorComponent);
    fixture.componentRef.setInput('value', source);
    fixture.componentRef.setInput('selectionActionLabel', 'Marcar como hueco');
    fixture.componentRef.setInput('canActOnSelection', canAct);
    fixture.detectChanges();
    await monacoReady();
    return fixture;
  };

  it('shows one button above an accepted selection and emits it when pressed', async () => {
    const fixture = await create();
    const emitted: unknown[] = [];
    fixture.componentInstance.selectionAction.subscribe(selection => emitted.push(selection));

    expect(editor.addContentWidget).toHaveBeenCalledTimes(1);
    expect(editor.addAction).toHaveBeenCalledWith(
      expect.objectContaining({
        label: 'Marcar como hueco',
        keybindings: [monaco.KeyMod.Alt | monaco.KeyCode.KeyM],
      }),
    );
    selected = { start: 4, end: 9 };
    onSelection?.();
    fixture.detectChanges();

    expect(fixture.componentInstance.actionSelection()).toEqual({
      text: 'i < n',
      start: 4,
      end: 9,
    });
    expect(editor.layoutContentWidget).toHaveBeenCalled();
    const button = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.selection-menu button',
    );
    expect(button?.textContent).toContain('Marcar como hueco');
    button?.click();

    expect(emitted).toEqual([{ text: 'i < n', start: 4, end: 9 }]);
    expect(fixture.componentInstance.actionSelection()).toBeNull();
  });

  it('keeps the menu hidden for a selection the parent rejects or an empty one', async () => {
    const fixture = await create(selection => selection.text !== 'i < n');

    selected = { start: 4, end: 9 };
    onSelection?.();
    expect(fixture.componentInstance.actionSelection()).toBeNull();
    selected = null;
    onSelection?.();
    expect(fixture.componentInstance.actionSelection()).toBeNull();
  });

  it('replaces a fragment through the editor so the change can be undone', async () => {
    const fixture = await create();

    fixture.componentInstance.replaceRange(4, 9, '/*@blank id=blank-1@*/');

    expect(editor.executeEdits).toHaveBeenCalledWith('app.selection-action', [
      expect.objectContaining({ text: '/*@blank id=blank-1@*/' }),
    ]);
    expect(editor.pushUndoStop).toHaveBeenCalledTimes(2);
  });

  it('highlights every fragment that matches the pattern', async () => {
    const fixture = TestBed.createComponent(MonacoEditorComponent);
    fixture.componentRef.setInput('value', source);
    fixture.componentRef.setInput('highlightPattern', /i/);
    fixture.detectChanges();
    await monacoReady();

    expect(editor.addContentWidget).not.toHaveBeenCalled();
    expect(decorations.set).toHaveBeenLastCalledWith([
      expect.objectContaining({ options: { inlineClassName: 'monaco-highlight' } }),
      expect.objectContaining({ options: { inlineClassName: 'monaco-highlight' } }),
    ]);
  });
});

describe('MonacoEditorComponent line marks', () => {
  let onMouseDown: ((event: unknown) => void) | undefined;
  let onContent: ((change: { isFlush: boolean }) => void) | undefined;
  const history = {
    undo: vi.fn(),
    redo: vi.fn(),
    canUndo: vi.fn(() => true),
    canRedo: vi.fn(() => false),
  };
  let tracked: { startLineNumber: number; endLineNumber: number }[];
  const ranges = { set: vi.fn(), getRanges: vi.fn(() => tracked) };
  const tags = { set: vi.fn(), getRanges: vi.fn(() => []) };
  const hover = { set: vi.fn(), clear: vi.fn() };
  let onMouseMove: ((event: unknown) => void) | undefined;
  let onMouseLeave: (() => void) | undefined;
  let onConfiguration: (() => void) | undefined;
  let onScroll: (() => void) | undefined;
  let scrollTop = 0;
  let font = { fontFamily: 'mono', fontSize: 14, lineHeight: 20 };
  const editor = {
    updateOptions: vi.fn(),
    dispose: vi.fn(),
    addOverlayWidget: vi.fn(),
    removeOverlayWidget: vi.fn(),
    layoutOverlayWidget: vi.fn(),
    getOption: vi.fn(() => font),
    getLayoutInfo: vi.fn(() => ({ width: 500, height: 300, verticalScrollbarWidth: 14 })),
    getTopForLineNumber: vi.fn((line: number) => (line - 1) * font.lineHeight),
    getScrollTop: vi.fn(() => scrollTop),
    onDidScrollChange: vi.fn((listener: () => void) => {
      onScroll = listener;
      return { dispose: vi.fn() };
    }),
    onDidLayoutChange: vi.fn(() => ({ dispose: vi.fn() })),
    onDidChangeConfiguration: vi.fn((listener: () => void) => {
      onConfiguration = listener;
      return { dispose: vi.fn() };
    }),
    createDecorationsCollection: vi.fn(),
    onMouseDown: vi.fn((listener: (event: unknown) => void) => {
      onMouseDown = listener;
      return { dispose: vi.fn() };
    }),
    onMouseMove: vi.fn((listener: (event: unknown) => void) => {
      onMouseMove = listener;
      return { dispose: vi.fn() };
    }),
    onMouseLeave: vi.fn((listener: () => void) => {
      onMouseLeave = listener;
      return { dispose: vi.fn() };
    }),
    onDidContentSizeChange: vi.fn(() => ({ dispose: vi.fn() })),
    layout: vi.fn(),
    focus: vi.fn(),
  };

  beforeEach(() => {
    vi.clearAllMocks();
    history.canRedo.mockReturnValue(false);
    onMouseDown = undefined;
    onMouseMove = undefined;
    onMouseLeave = undefined;
    onConfiguration = undefined;
    onScroll = undefined;
    scrollTop = 0;
    font = { fontFamily: 'mono', fontSize: 14, lineHeight: 20 };
    tracked = [{ startLineNumber: 2, endLineNumber: 3 }];
    // A test that creates fewer collections must not leave its queued ones to the next test.
    editor.createDecorationsCollection
      .mockReset()
      .mockReturnValueOnce(ranges)
      .mockReturnValueOnce(tags)
      .mockReturnValueOnce(hover);
    const model = {
      getValue: (): string => 'a\nb\nc\nd',
      setValue: vi.fn(),
      onDidChangeContent: (listener: (change: { isFlush: boolean }) => void): object => {
        onContent = listener;
        return { dispose: vi.fn() };
      },
      dispose: vi.fn(),
      getLineCount: (): number => 4,
      getLineMaxColumn: (): number => 2,
      ...history,
    } as unknown as ReturnType<typeof monaco.editor.createModel>;
    vi.spyOn(monaco.editor, 'createModel').mockReturnValue(model);
    vi.spyOn(monaco.editor, 'create').mockReturnValue(
      editor as unknown as ReturnType<typeof monaco.editor.create>,
    );
    vi.spyOn(monaco.editor, 'setModelMarkers').mockImplementation(() => undefined);
  });
  afterEach(() => vi.restoreAllMocks());

  const create = async (): Promise<ComponentFixture<MonacoEditorComponent>> => {
    const fixture = TestBed.createComponent(MonacoEditorComponent);
    fixture.componentRef.setInput('value', 'a\nb\nc\nd');
    fixture.componentRef.setInput('pickLineNumbers', true);
    fixture.componentRef.setInput('lineMarks', [{ from: 2, to: 3, label: 'Bug 1' }]);
    fixture.componentRef.setInput('pendingLine', 4);
    fixture.detectChanges();
    await monacoReady();
    return fixture;
  };

  it('draws the marked lines with their tag and the pending line', async () => {
    await create();

    const marked = ranges.set.mock.lastCall?.[0] as { options: { isWholeLine: boolean } }[];
    expect(marked).toHaveLength(1);
    expect(marked[0].options.isWholeLine).toBe(true);
    const pending = tags.set.mock.lastCall?.[0] as { options: Record<string, unknown> }[];
    expect(pending.map(decoration => decoration.options)).toEqual([
      { isWholeLine: true, className: 'monaco-line-pending' },
    ]);
    // The tag sits on the first marked line, at the right edge, with the editor font.
    const widget = editor.addOverlayWidget.mock.lastCall?.[0] as monaco.editor.IOverlayWidget;
    const tag = widget.getDomNode();
    expect(tag.textContent).toBe('Bug 1');
    expect(tag.style.top).toBe('20px');
    expect(tag.style.left).toBe('478px');
    expect(tag.style.fontSize).toBe('14px');
    expect(tag.style.lineHeight).toBe('20px');
    expect(widget.getPosition()).toEqual({ preference: { top: 20, left: 478 } });
  });

  it('keeps the tags on their line when the editor scrolls after the marks arrive late', async () => {
    const fixture = TestBed.createComponent(MonacoEditorComponent);
    fixture.componentRef.setInput('value', 'a\nb\nc\nd');
    fixture.detectChanges();
    await monacoReady();

    fixture.componentRef.setInput('lineMarks', [{ from: 2, to: 3, label: 'Bug 1' }]);
    fixture.detectChanges();
    const tag = (
      editor.addOverlayWidget.mock.lastCall?.[0] as monaco.editor.IOverlayWidget
    ).getDomNode();
    expect(tag.style.top).toBe('20px');

    scrollTop = 15;
    onScroll?.();

    expect(tag.style.top).toBe('5px');
  });

  it('colors a mark and its tag by its tone, warning when it has none', async () => {
    const fixture = await create();
    const classesOf = (): { className: string; linesDecorationsClassName: string }[] =>
      (
        ranges.set.mock.lastCall?.[0] as {
          options: { className: string; linesDecorationsClassName: string };
        }[]
      ).map(decoration => decoration.options);
    expect(classesOf()[0].className).toBe('monaco-line-mark tone-warning');

    fixture.componentRef.setInput('lineMarks', [
      { from: 1, to: 1, label: 'Pasa', tone: 'success' },
      { from: 2, to: 3, label: 'Falla', tone: 'danger' },
    ]);
    fixture.detectChanges();

    expect(classesOf().map(options => options.className)).toEqual([
      'monaco-line-mark tone-success',
      'monaco-line-mark tone-danger',
    ]);
    expect(classesOf()[1].linesDecorationsClassName).toBe('monaco-line-mark-gutter tone-danger');
    const tag = (
      editor.addOverlayWidget.mock.lastCall?.[0] as monaco.editor.IOverlayWidget
    ).getDomNode();
    expect(tag.className).toBe('monaco-line-mark-label tone-danger');
    expect(tag.textContent).toBe('Falla');
  });

  it('keeps every visible tag on its own tracked mark', async () => {
    const fixture = await create();
    editor.addOverlayWidget.mockClear();
    tracked = [
      { startLineNumber: 1, endLineNumber: 1 },
      { startLineNumber: 3, endLineNumber: 4 },
    ];

    fixture.componentRef.setInput('lineMarks', [
      { from: 1, to: 1, label: 'Pasa', tone: 'success' },
      { from: 3, to: 4, label: 'Bug 1' },
    ]);
    fixture.detectChanges();

    expect(editor.addOverlayWidget).toHaveBeenCalledTimes(2);
    const tag = (
      editor.addOverlayWidget.mock.lastCall?.[0] as monaco.editor.IOverlayWidget
    ).getDomNode();
    expect(tag.textContent).toBe('Bug 1');
    // It sits on line 3, the first line of its own tracked mark.
    expect(tag.style.top).toBe('40px');
  });

  it('zooms the tag with the code and points at the line numbers it picks', async () => {
    const fixture = await create();
    const tag = (
      editor.addOverlayWidget.mock.lastCall?.[0] as monaco.editor.IOverlayWidget
    ).getDomNode();

    font = { fontFamily: 'mono', fontSize: 20, lineHeight: 28 };
    onConfiguration?.();

    expect(tag.style.fontSize).toBe('20px');
    expect(tag.style.top).toBe('28px');
    expect((fixture.nativeElement as HTMLElement).classList).toContain('pick-lines');
  });

  it('keeps the tag while its line is partly visible and brings it back in place', async () => {
    await create();
    const tag = (
      editor.addOverlayWidget.mock.lastCall?.[0] as monaco.editor.IOverlayWidget
    ).getDomNode();

    // The marked line starts at 20px: scrolled 25px, half of it is still visible.
    scrollTop = 25;
    onScroll?.();
    expect(tag.style.display).toBe('');
    expect(tag.style.top).toBe('-5px');

    scrollTop = 40;
    onScroll?.();
    expect(tag.style.display).toBe('none');

    scrollTop = 0;
    onScroll?.();
    expect(tag.style.display).toBe('');
    expect(tag.style.top).toBe('20px');
    expect(tag.style.left).toBe('478px');
  });

  it('highlights the line whose number the pointer is over, and nothing over the text', async () => {
    await create();
    const hovered = (): unknown[] => hover.set.mock.lastCall?.[0] as unknown[];

    onMouseMove?.({
      target: {
        type: monaco.editor.MouseTargetType.GUTTER_LINE_NUMBERS,
        position: { lineNumber: 3 },
      },
    });
    expect(hovered()).toEqual([
      {
        range: new monaco.Range(3, 1, 3, 1),
        options: {
          isWholeLine: true,
          className: 'monaco-line-hover',
          linesDecorationsClassName: 'monaco-line-hover-gutter',
        },
      },
    ]);

    onMouseMove?.({
      target: { type: monaco.editor.MouseTargetType.CONTENT_TEXT, position: { lineNumber: 3 } },
    });
    expect(hovered()).toEqual([]);

    onMouseLeave?.();
    expect(hover.clear).toHaveBeenCalled();
  });

  it('emits a line number clicked in the gutter and nothing for a click in the text', async () => {
    const fixture = await create();
    const clicked: number[] = [];
    fixture.componentInstance.lineNumberClick.subscribe(line => clicked.push(line));

    onMouseDown?.({
      target: {
        type: monaco.editor.MouseTargetType.GUTTER_LINE_NUMBERS,
        position: { lineNumber: 3 },
      },
    });
    onMouseDown?.({
      target: { type: monaco.editor.MouseTargetType.CONTENT_TEXT, position: { lineNumber: 1 } },
    });

    expect(clicked).toEqual([3]);
  });

  it('tells where an edit moved the marks, but not on a whole new text', async () => {
    const fixture = await create();
    const moved: unknown[] = [];
    fixture.componentInstance.lineMarksChange.subscribe(spans => moved.push(spans));

    onContent?.({ isFlush: false });
    expect(moved).toEqual([]);
    tracked = [{ startLineNumber: 3, endLineNumber: 4 }];
    onContent?.({ isFlush: true });
    expect(moved).toEqual([]);
    onContent?.({ isFlush: false });

    expect(moved).toEqual([[{ from: 3, to: 4 }]]);
    const tag = (
      editor.addOverlayWidget.mock.lastCall?.[0] as monaco.editor.IOverlayWidget
    ).getDomNode();
    expect(tag.style.top).toBe('40px');
  });

  it('says after every edit whether it can undo and redo, and does both through the text model', async () => {
    const fixture = await create();
    const states: unknown[] = [];
    fixture.componentInstance.historyChange.subscribe(state => states.push(state));

    onContent?.({ isFlush: false });
    expect(states).toEqual([{ canUndo: true, canRedo: false }]);

    fixture.componentInstance.undo();
    expect(history.undo).toHaveBeenCalledTimes(1);
    fixture.componentInstance.redo();
    expect(history.redo).not.toHaveBeenCalled();
    history.canRedo.mockReturnValue(true);
    fixture.componentInstance.redo();
    expect(history.redo).toHaveBeenCalledTimes(1);
  });
});
