import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { GenericCopyButton } from './copy-button';

describe('GenericCopyButton', () => {
  let fixture: ComponentFixture<GenericCopyButton>;
  let component: GenericCopyButton;

  function useClipboard(clipboard: { writeText: (text: string) => Promise<void> } | undefined) {
    Object.defineProperty(navigator, 'clipboard', { value: clipboard, configurable: true });
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GenericCopyButton],
    }).compileComponents();

    fixture = TestBed.createComponent(GenericCopyButton);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('value', 'npm install @2026-p4-fe/ui');
    fixture.detectChanges();
  });

  afterEach(() => {
    Reflect.deleteProperty(navigator, 'clipboard');
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it('renders with idle state, copy icon, and accessible label', () => {
    const button = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    expect(button).toBeTruthy();
    expect(button.getAttribute('aria-label')).toBe('Copiar');
    expect(component.state()).toBe('idle');
  });

  it('applies every variant of GenericButton, not only the common ones', () => {
    fixture.componentRef.setInput('variant', 'gold');
    fixture.detectChanges();
    const button = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    expect(button.classList.contains('tpi-btn-gold')).toBe(true);
  });

  it('renders visible label text when iconOnly is false', () => {
    fixture.componentRef.setInput('iconOnly', false);
    fixture.detectChanges();
    const button = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    expect(button.textContent).toContain('Copiar');
  });

  it('copies text to clipboard and transitions to copied state with transient timer', async () => {
    vi.useFakeTimers();
    const writeText = vi.fn(() => Promise.resolve());
    useClipboard({ writeText });

    let emittedResult: boolean | undefined;
    component.copyResult.subscribe(res => (emittedResult = res));

    await component.copy();
    fixture.detectChanges();

    expect(writeText).toHaveBeenCalledWith('npm install @2026-p4-fe/ui');
    expect(component.state()).toBe('copied');
    expect(emittedResult).toBe(true);

    const button = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    expect(button.classList.contains('is-copied')).toBe(true);
    expect(button.getAttribute('aria-label')).toBe('Copiado');

    const liveRegion = fixture.nativeElement.querySelector('[role="status"]');
    expect(liveRegion?.textContent?.trim()).toBe('Copiado');

    // Advance beyond feedback duration
    vi.advanceTimersByTime(2000);
    fixture.detectChanges();

    expect(component.state()).toBe('idle');
    expect(button.classList.contains('is-copied')).toBe(false);
  });

  it('transitions to error state when clipboard write fails', async () => {
    vi.useFakeTimers();
    const writeText = vi.fn(() => Promise.reject(new Error('Permission denied')));
    useClipboard({ writeText });

    let emittedResult: boolean | undefined;
    component.copyResult.subscribe(res => (emittedResult = res));

    await component.copy();
    fixture.detectChanges();

    expect(component.state()).toBe('error');
    expect(emittedResult).toBe(false);

    const button = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    expect(button.classList.contains('is-error')).toBe(true);
    expect(button.getAttribute('aria-label')).toBe('Error al copiar');

    const liveRegion = fixture.nativeElement.querySelector('[role="status"]');
    expect(liveRegion?.textContent?.trim()).toBe('Error al copiar');

    vi.advanceTimersByTime(2000);
    fixture.detectChanges();
    expect(component.state()).toBe('idle');
  });

  it('does not trigger copy when disabled', async () => {
    const writeText = vi.fn(() => Promise.resolve());
    useClipboard({ writeText });

    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();

    const button = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    expect(button.disabled).toBe(true);

    await component.copy();
    expect(writeText).not.toHaveBeenCalled();
    expect(component.state()).toBe('idle');
  });
});
