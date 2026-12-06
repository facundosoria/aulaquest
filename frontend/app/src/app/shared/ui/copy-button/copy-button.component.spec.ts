import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { ToastService } from '../../../core/services/toast.service';
import { CopyButtonComponent } from './copy-button.component';

describe('CopyButtonComponent', () => {
  const setup = (
    writeText: (text: string) => Promise<void>,
  ): { fixture: ComponentFixture<CopyButtonComponent>; toast: ToastService } => {
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(CopyButtonComponent);
    fixture.componentRef.setInput('text', 'ABC-123');
    fixture.detectChanges();
    const toast = TestBed.inject(ToastService);
    vi.spyOn(toast, 'success');
    vi.spyOn(toast, 'error');
    return { fixture, toast };
  };

  it('copies the text and confirms with a toast', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    const { fixture, toast } = setup(writeText);
    await fixture.componentInstance.copy();
    expect(writeText).toHaveBeenCalledWith('ABC-123');
    expect(toast.success).toHaveBeenCalledWith('Copiado');
  });

  it('shows an error toast when the clipboard refuses', async () => {
    const { fixture, toast } = setup(vi.fn().mockRejectedValue(new Error('denied')));
    await fixture.componentInstance.copy();
    expect(toast.error).toHaveBeenCalledWith(
      'No pudimos copiar al portapapeles. Revisá los permisos de tu navegador o copiá el texto manualmente.',
    );
    expect(toast.success).not.toHaveBeenCalled();
  });

  it('names the button after ariaLabel, falling back to the label', () => {
    const { fixture } = setup(vi.fn());
    const button = (fixture.nativeElement as HTMLElement).querySelector('button');
    expect(button?.getAttribute('aria-label')).toBe('Copiar');
    fixture.componentRef.setInput('ariaLabel', 'Copiar código de invitación');
    fixture.detectChanges();
    expect(button?.getAttribute('aria-label')).toBe('Copiar código de invitación');
  });
});
