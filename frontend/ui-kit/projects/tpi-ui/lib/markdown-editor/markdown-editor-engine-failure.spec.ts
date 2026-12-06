import { ErrorHandler } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { beforeAll, describe, expect, it, vi } from 'vitest';
import { GenericMarkdownEditor } from './markdown-editor';
import { WYSIWYG_ENGINE_LOADER } from './wysiwyg-engine-loader';

type Loader = () => Promise<typeof import('./wysiwyg-engine')>;

describe('GenericMarkdownEditor when the wysiwyg engine cannot load', () => {
  // Pay the cold engine import once here (slow under the full parallel suite), so the retry test only measures the retry.
  beforeAll(() => import('./wysiwyg-engine'), 60000);

  function create(loader: Loader, options: { focusEarly?: boolean } = {}) {
    const handleError = vi.fn();
    TestBed.configureTestingModule({
      providers: [
        { provide: WYSIWYG_ENGINE_LOADER, useValue: loader },
        { provide: ErrorHandler, useValue: { handleError } },
      ],
    });
    const fixture = TestBed.createComponent(GenericMarkdownEditor);
    fixture.componentRef.setInput('label', 'Answer');
    fixture.componentRef.setInput('variant', 'wysiwyg');
    fixture.componentRef.setInput('value', '**kept**');
    if (options.focusEarly) fixture.componentInstance.focus();
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const fellBack = () =>
      vi.waitFor(() => {
        fixture.detectChanges();
        expect(el.querySelector('textarea')).toBeTruthy();
      });
    return { fixture, el, handleError, fellBack };
  }

  it('falls back to the tabs editor and keeps the Markdown value when the chunk fails', async () => {
    const { el, fellBack } = create(() => Promise.reject(new Error('chunk failed to load')));
    await fellBack();
    expect(el.querySelector('[role=tablist]')).toBeTruthy();
    expect(el.querySelector('textarea')!.value).toBe('**kept**');
    expect(el.querySelector('.ProseMirror')).toBeNull();
  });

  it('does not emit a value when it falls back', async () => {
    const { fixture, fellBack } = create(() => Promise.reject(new Error('offline')));
    const emitted: string[] = [];
    fixture.componentInstance.value.subscribe(v => emitted.push(v));
    await fellBack();
    expect(emitted).toEqual([]);
  });

  it('reports the error instead of swallowing it', async () => {
    const error = new Error('chunk failed to load');
    const { handleError, fellBack } = create(() => Promise.reject(error));
    await fellBack();
    expect(handleError).toHaveBeenCalledWith(error);
  });

  it('gives the fallback textarea the focus that focus() asked for during the load', async () => {
    const { el, fellBack } = create(() => Promise.reject(new Error('offline')), {
      focusEarly: true,
    });
    await fellBack();
    await vi.waitFor(() => expect(document.activeElement).toBe(el.querySelector('textarea')));
  });

  it('tries the engine again when the variant goes to tabs and back', async () => {
    let calls = 0;
    const { fixture, el, fellBack } = create(() =>
      calls++ === 0 ? Promise.reject(new Error('offline')) : import('./wysiwyg-engine'),
    );
    await fellBack();
    fixture.componentRef.setInput('variant', 'tabs');
    fixture.detectChanges();
    fixture.componentRef.setInput('variant', 'wysiwyg');
    fixture.detectChanges();
    await vi.waitFor(
      () => {
        fixture.detectChanges();
        expect(el.querySelector('.ProseMirror')).toBeTruthy();
      },
      { timeout: 4000 },
    );
    expect(calls).toBe(2);
    // The test timeout must outlast the waitFor above, or the cold load times out at the default 5s.
  }, 15000);
});
