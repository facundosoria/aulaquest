import { TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { MonacoDiffEditorComponent } from './monaco-diff-editor.component';
import { MONACO_LOADER } from './monaco-loader';
import monaco from './monaco-setup';

const loadMonacoMock = vi.fn<() => Promise<typeof monaco>>();

/** The comparison is created once Monaco loaded: the component's own load resolves first. */
const monacoReady = (): Promise<unknown> => loadMonacoMock();

const modelStub = {
  getValue: (): string => '',
  setValue: vi.fn(),
  dispose: vi.fn(),
};
const editorStub = { setModel: vi.fn(), dispose: vi.fn() };

describe('MonacoDiffEditorComponent', () => {
  beforeEach(() => {
    loadMonacoMock.mockReset().mockResolvedValue(monaco);
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), { provide: MONACO_LOADER, useValue: loadMonacoMock }],
    });
    modelStub.setValue.mockClear();
    modelStub.dispose.mockClear();
    editorStub.setModel.mockClear();
    editorStub.dispose.mockClear();
    vi.spyOn(monaco.editor, 'createModel').mockReturnValue(
      modelStub as unknown as ReturnType<typeof monaco.editor.createModel>,
    );
    vi.spyOn(monaco.editor, 'createDiffEditor').mockReturnValue(
      editorStub as unknown as ReturnType<typeof monaco.editor.createDiffEditor>,
    );
    vi.spyOn(monaco.editor, 'setModelLanguage').mockImplementation(() => undefined);
  });

  afterEach(() => {
    vi.restoreAllMocks();
    document.documentElement.removeAttribute('data-theme');
  });

  it('creates a read-only diff editor over the original and modified content', async () => {
    const fixture = TestBed.createComponent(MonacoDiffEditorComponent);
    fixture.componentRef.setInput('original', 'old');
    fixture.componentRef.setInput('modified', 'new');
    fixture.detectChanges();
    await monacoReady();

    expect(monaco.editor.createModel).toHaveBeenCalledTimes(2);
    expect(vi.mocked(monaco.editor.createModel).mock.calls[0]).toEqual(['old', 'plaintext']);
    expect(editorStub.setModel).toHaveBeenCalledTimes(1);

    const options = vi.mocked(monaco.editor.createDiffEditor).mock.calls[0]?.[1];
    expect(options?.readOnly).toBe(true);
    expect(options?.originalEditable).toBe(false);
  });

  it('pushes new content into the existing models', async () => {
    const fixture = TestBed.createComponent(MonacoDiffEditorComponent);
    fixture.detectChanges();
    await monacoReady();
    modelStub.setValue.mockClear();

    fixture.componentRef.setInput('original', 'a');
    fixture.componentRef.setInput('modified', 'b');
    fixture.detectChanges();

    expect(modelStub.setValue).toHaveBeenCalledWith('a');
    expect(modelStub.setValue).toHaveBeenCalledWith('b');
  });

  it('switches the model language when the language input changes', async () => {
    const fixture = TestBed.createComponent(MonacoDiffEditorComponent);
    fixture.detectChanges();
    await monacoReady();
    vi.mocked(monaco.editor.setModelLanguage).mockClear();

    fixture.componentRef.setInput('language', 'java');
    fixture.detectChanges();

    expect(monaco.editor.setModelLanguage).toHaveBeenCalled();
    expect(vi.mocked(monaco.editor.setModelLanguage).mock.calls.at(-1)?.[1]).toBe('java');
  });

  it('resolves the editor theme from the app data-theme attribute', async () => {
    document.documentElement.setAttribute('data-theme', 'dark');

    const fixture = TestBed.createComponent(MonacoDiffEditorComponent);
    fixture.detectChanges();
    await monacoReady();

    const options = vi.mocked(monaco.editor.createDiffEditor).mock.calls[0]?.[1];
    expect(options?.theme).toBe('vs-dark');
  });

  it('disposes the editor and both models on destroy', async () => {
    const fixture = TestBed.createComponent(MonacoDiffEditorComponent);
    fixture.detectChanges();
    await monacoReady();

    fixture.destroy();

    expect(editorStub.dispose).toHaveBeenCalledTimes(1);
    expect(modelStub.dispose).toHaveBeenCalledTimes(2);
  });

  it('creates nothing when it is destroyed before Monaco loaded (#2723)', async () => {
    const fixture = TestBed.createComponent(MonacoDiffEditorComponent);
    fixture.detectChanges();

    fixture.destroy();
    await monacoReady();

    expect(monaco.editor.createModel).not.toHaveBeenCalled();
    expect(monaco.editor.createDiffEditor).not.toHaveBeenCalled();
  });

  it('shows a fallback message when Monaco cannot initialize', async () => {
    vi.spyOn(monaco.editor, 'createDiffEditor').mockImplementation(() => {
      throw new Error('no monaco');
    });

    const fixture = TestBed.createComponent(MonacoDiffEditorComponent);
    fixture.detectChanges();
    await monacoReady();
    fixture.detectChanges();

    const fallback = (fixture.nativeElement as HTMLElement).querySelector('.monaco-diff-fallback');
    expect(fallback).not.toBeNull();
    expect(fallback?.textContent?.trim()).toBe('No se pudo cargar el comparador de cambios.');
  });

  it('shows a fallback message when downloading Monaco fails', async () => {
    loadMonacoMock.mockRejectedValueOnce(new Error('download failed'));

    const fixture = TestBed.createComponent(MonacoDiffEditorComponent);
    fixture.detectChanges();
    await vi.waitFor(() => {
      fixture.detectChanges();
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('.monaco-diff-fallback'),
      ).not.toBeNull();
    });
    expect(
      (fixture.nativeElement as HTMLElement)
        .querySelector('.monaco-diff-fallback')
        ?.textContent?.trim(),
    ).toBe('No se pudo cargar el comparador de cambios.');
  });

  describe('diff line colors', () => {
    /** The rows Monaco paints inside the diff editor, with the classes of the library. */
    function diffRows(host: HTMLElement): {
      inserted: HTMLElement;
      deleted: HTMLElement;
      insertedChar: HTMLElement;
      deletedChar: HTMLElement;
    } {
      const editor = host.ownerDocument.createElement('div');
      editor.className = 'monaco-diff-editor';
      const inserted = host.ownerDocument.createElement('div');
      inserted.className = 'line-insert';
      const insertedChar = host.ownerDocument.createElement('span');
      insertedChar.className = 'char-insert';
      inserted.append(insertedChar);
      const deleted = host.ownerDocument.createElement('div');
      deleted.className = 'line-delete';
      const deletedChar = host.ownerDocument.createElement('span');
      deletedChar.className = 'char-delete';
      deleted.append(deletedChar);
      editor.append(inserted, deleted);
      host.append(editor);
      return { inserted, deleted, insertedChar, deletedChar };
    }

    it('maps the diff colors to the ui kit tokens instead of literals', async () => {
      const fixture = TestBed.createComponent(MonacoDiffEditorComponent);
      fixture.detectChanges();
      await monacoReady();

      const host = fixture.nativeElement as HTMLElement;

      expect(getComputedStyle(host).getPropertyValue('--vpcr-diff-added').trim()).toBe(
        'var(--badge-success-bg)',
      );
      expect(getComputedStyle(host).getPropertyValue('--vpcr-diff-removed').trim()).toBe(
        'var(--badge-danger-bg)',
      );
    });

    it('paints the whole added and removed line, not only the gutter', async () => {
      const fixture = TestBed.createComponent(MonacoDiffEditorComponent);
      fixture.detectChanges();
      await monacoReady();

      const rows = diffRows(fixture.nativeElement as HTMLElement);

      expect(getComputedStyle(rows.inserted).backgroundColor).toContain('vpcr-diff-added');
      expect(getComputedStyle(rows.deleted).backgroundColor).toContain('vpcr-diff-removed');
    });

    it('shows the line tint on the characters instead of the Monaco background', async () => {
      const fixture = TestBed.createComponent(MonacoDiffEditorComponent);
      fixture.detectChanges();
      await monacoReady();

      const rows = diffRows(fixture.nativeElement as HTMLElement);

      expect(['transparent', 'rgba(0, 0, 0, 0)']).toContain(
        getComputedStyle(rows.insertedChar).backgroundColor,
      );
      expect(['transparent', 'rgba(0, 0, 0, 0)']).toContain(
        getComputedStyle(rows.deletedChar).backgroundColor,
      );
    });

    it('leaves the light theme to the kit token, without its own value', async () => {
      document.documentElement.setAttribute('data-theme', 'light');

      const fixture = TestBed.createComponent(MonacoDiffEditorComponent);
      fixture.detectChanges();
      await monacoReady();

      const host = fixture.nativeElement as HTMLElement;

      expect(getComputedStyle(host).getPropertyValue('--vpcr-diff-added').trim()).toBe(
        'var(--badge-success-bg)',
      );
      expect(getComputedStyle(host).getPropertyValue('--vpcr-diff-removed').trim()).toBe(
        'var(--badge-danger-bg)',
      );
    });
  });
});
