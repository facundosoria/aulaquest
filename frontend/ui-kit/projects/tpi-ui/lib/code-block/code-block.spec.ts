import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { GenericCodeBlock } from './code-block';

describe('GenericCodeBlock', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericCodeBlock);
    fixture.componentRef.setInput('code', 'ghcr.io/org/ms-sandbox-java21@sha256:0123456789abcdef');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const pre: HTMLPreElement = fixture.nativeElement.querySelector('pre');
    return { fixture, pre };
  }

  it('should render the code verbatim', () => {
    const { pre } = setup({ code: '<b>not html</b>' });
    expect(pre.querySelector('code')?.textContent).toBe('<b>not html</b>');
    expect(pre.querySelector('b')).toBeNull();
  });

  it('should make the scrollable snippet reachable with the keyboard', () => {
    const { pre } = setup();
    expect(pre.getAttribute('tabindex')).toBe('0');
    expect(pre.getAttribute('role')).toBe('region');
  });

  it('should name the snippet region after the filename, then the language', () => {
    expect(setup({ filename: 'main.ts', language: 'ts' }).pre.getAttribute('aria-label')).toBe(
      'Código main.ts',
    );
    expect(setup({ language: 'ts' }).pre.getAttribute('aria-label')).toBe('Código ts');
    expect(setup().pre.getAttribute('aria-label')).toBe('Código');
  });

  it('should hide the header when nothing would fill it', () => {
    const { fixture } = setup({ showCopyButton: false });
    expect(fixture.nativeElement.querySelector('.tpi-code-head')).toBeNull();
  });

  it('defaults to the regular block without the terminal class', () => {
    const { fixture } = setup();
    const host: HTMLElement = fixture.nativeElement;
    expect(host.hasAttribute('data-appearance')).toBe(false);
    expect(host.querySelector('.tpi-code-block')?.classList.contains('tpi-code-terminal')).toBe(
      false,
    );
  });

  it('applies the terminal class to the block for appearance="terminal"', () => {
    const { fixture } = setup({ appearance: 'terminal' });
    const host: HTMLElement = fixture.nativeElement;
    expect(host.hasAttribute('data-appearance')).toBe(false);
    expect(host.querySelector('.tpi-code-block')?.classList.contains('tpi-code-terminal')).toBe(
      true,
    );
  });

  describe('copy to the clipboard', () => {
    const CODE = 'docker run --rm ghcr.io/org/image';
    const DEFAULT_NOTICE =
      'No se pudo copiar el código al portapapeles. Revisá los permisos de tu navegador o copialo manualmente.';

    /** Gives the page a Clipboard API (jsdom has none), or none at all with `undefined`. */
    function useClipboard(clipboard: { writeText: (text: string) => Promise<void> } | undefined) {
      Object.defineProperty(navigator, 'clipboard', { value: clipboard, configurable: true });
    }

    function render(inputs: Record<string, unknown> = {}) {
      const { fixture } = setup({ code: CODE, ...inputs });
      const copied = vi.fn();
      const copyFailed = vi.fn();
      fixture.componentInstance.copied.subscribe(copied);
      fixture.componentInstance.copyFailed.subscribe(copyFailed);
      const host: HTMLElement = fixture.nativeElement;
      const copy = async (): Promise<void> => {
        await fixture.componentInstance.copy();
        fixture.detectChanges();
      };
      const notice = (): HTMLElement | null => host.querySelector('.tpi-code-error');
      const buttonText = (): string =>
        host.querySelector('.tpi-code-head button')?.textContent?.trim() ?? '';
      return { fixture, host, copied, copyFailed, copy, notice, buttonText };
    }

    afterEach(() => {
      Reflect.deleteProperty(navigator, 'clipboard');
      document.getSelection()?.removeAllRanges();
      vi.restoreAllMocks();
      vi.useRealTimers();
    });

    it('copies the snippet, says "Copiado" for a moment and emits copied', async () => {
      vi.useFakeTimers();
      const writeText = vi.fn(() => Promise.resolve());
      useClipboard({ writeText });
      const { copy, copied, copyFailed, notice, buttonText, fixture } = render();

      await copy();

      expect(writeText).toHaveBeenCalledWith(CODE);
      expect(copied).toHaveBeenCalledTimes(1);
      expect(copyFailed).not.toHaveBeenCalled();
      expect(buttonText()).toBe('Copiado');
      expect(notice()).toBeNull();

      vi.advanceTimersByTime(1500);
      fixture.detectChanges();
      expect(buttonText()).toBe('Copiar');
    });

    it('copies when the button is pressed', async () => {
      const writeText = vi.fn(() => Promise.resolve());
      useClipboard({ writeText });
      const { host } = render();

      host.querySelector<HTMLButtonElement>('.tpi-code-head button')?.click();
      await Promise.resolve();

      expect(writeText).toHaveBeenCalledWith(CODE);
    });

    it('says it could not copy, as an alert, when the browser refuses the clipboard', async () => {
      useClipboard({
        writeText: () => Promise.reject(new DOMException('Denied', 'NotAllowedError')),
      });
      const { copy, copied, copyFailed, notice, buttonText } = render();

      await copy();

      expect(notice()?.textContent?.trim()).toBe(DEFAULT_NOTICE);
      expect(notice()?.getAttribute('role')).toBe('alert');
      expect(copyFailed).toHaveBeenCalledTimes(1);
      expect(copied).not.toHaveBeenCalled();
      expect(buttonText()).toBe('Copiar');
    });

    it('says the same when the page has no Clipboard API (served over HTTP or an old browser)', async () => {
      useClipboard(undefined);
      const { copy, copyFailed, notice } = render();

      await copy();

      expect(notice()?.textContent?.trim()).toBe(DEFAULT_NOTICE);
      expect(copyFailed).toHaveBeenCalledTimes(1);
    });

    it('selects the snippet, so it can be copied by hand', async () => {
      useClipboard(undefined);
      const { copy } = render();

      await copy();

      expect(document.getSelection()?.toString()).toBe(CODE);
    });

    it('shows the copyFailedLabel the page gives', async () => {
      useClipboard(undefined);
      const { copy, notice } = render({ copyFailedLabel: 'Could not copy the code.' });

      await copy();

      expect(notice()?.textContent?.trim()).toBe('Could not copy the code.');
    });

    it('hides the notice after 6 seconds', async () => {
      vi.useFakeTimers();
      useClipboard(undefined);
      const { copy, notice, fixture } = render();
      await copy();

      vi.advanceTimersByTime(5999);
      fixture.detectChanges();
      expect(notice()).not.toBeNull();

      vi.advanceTimersByTime(1);
      fixture.detectChanges();
      expect(notice()).toBeNull();
    });

    it('hides the notice as soon as a later copy works', async () => {
      useClipboard(undefined);
      const { copy, notice, buttonText } = render();
      await copy();
      expect(notice()).not.toBeNull();

      useClipboard({ writeText: () => Promise.resolve() });
      await copy();

      expect(notice()).toBeNull();
      expect(buttonText()).toBe('Copiado');
    });

    it('drops the "Copiado" confirmation when a later copy fails', async () => {
      useClipboard({ writeText: () => Promise.resolve() });
      const { copy, notice, buttonText } = render();
      await copy();

      useClipboard(undefined);
      await copy();

      expect(buttonText()).toBe('Copiar');
      expect(notice()).not.toBeNull();
    });

    it('cancels the timer of the notice when it is destroyed', async () => {
      vi.useFakeTimers();
      useClipboard(undefined);
      const { copy, fixture } = render();
      const setTimer = vi.spyOn(globalThis, 'setTimeout');
      await copy();
      const noticeTimer = setTimer.mock.calls.findIndex(([, delay]) => delay === 6000);
      expect(noticeTimer).toBeGreaterThanOrEqual(0);
      const clearTimer = vi.spyOn(globalThis, 'clearTimeout');

      fixture.destroy();

      expect(clearTimer).toHaveBeenCalledWith(setTimer.mock.results[noticeTimer].value);
      setTimer.mockRestore();
      clearTimer.mockRestore();
    });
  });
});
