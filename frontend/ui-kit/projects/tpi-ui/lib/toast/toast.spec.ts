import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericToast } from './toast';
import { ToastService } from './toast.service';

describe('GenericToast', () => {
  it('should render the tone class and the shared status icon', () => {
    const fixture = TestBed.createComponent(GenericToast);
    TestBed.inject(ToastService).show('La cursada termina en 7 días.', {
      tone: 'warning',
      duration: 0,
    });
    fixture.detectChanges();

    const toast: HTMLElement = fixture.nativeElement.querySelector('.tpi-toast');
    expect(toast.classList).toContain('tpi-toast-warning');
    expect(toast.querySelector('generic-status-icon')?.classList).toContain('tone-warning');
  });

  it('should omit the icon for neutral toasts', () => {
    const fixture = TestBed.createComponent(GenericToast);
    TestBed.inject(ToastService).show('Hola', { duration: 0 });
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('generic-status-icon')).toBeNull();
  });

  it('should announce through the region once, and errors assertively', () => {
    const fixture = TestBed.createComponent(GenericToast);
    const service = TestBed.inject(ToastService);
    service.show('Guardado', { tone: 'success', duration: 0 });
    service.show('No se pudo guardar', { tone: 'danger', duration: 0 });
    fixture.detectChanges();

    const [success, danger] = fixture.nativeElement.querySelectorAll('.tpi-toast');
    expect(success.getAttribute('role')).toBeNull();
    expect(danger.getAttribute('role')).toBe('alert');
  });

  it('should pause the countdowns while the pointer is over the toasts', () => {
    const fixture = TestBed.createComponent(GenericToast);
    const service = TestBed.inject(ToastService);
    const pause = vi.spyOn(service, 'pause');
    const resume = vi.spyOn(service, 'resume');
    fixture.detectChanges();
    const container: HTMLElement = fixture.nativeElement.querySelector('.tpi-toast-container');

    container.dispatchEvent(new MouseEvent('mouseenter'));
    expect(pause).toHaveBeenCalled();
    container.dispatchEvent(new MouseEvent('mouseleave'));
    expect(resume).toHaveBeenCalled();
  });

  it('should render the title and omit the action button by default', () => {
    const fixture = TestBed.createComponent(GenericToast);
    const service = TestBed.inject(ToastService);
    service.show('Plain', { duration: 0 });
    service.show('Body', { title: 'Heading', duration: 0 });
    fixture.detectChanges();
    const toasts = fixture.nativeElement.querySelectorAll('.tpi-toast') as NodeListOf<HTMLElement>;
    expect(toasts[0].querySelector('.title')).toBeNull();
    expect(toasts[0].querySelector('.action')).toBeNull();
    expect(toasts[1].querySelector('.title')?.textContent).toBe('Heading');
  });

  it('should run the action handler and dismiss the toast', () => {
    const fixture = TestBed.createComponent(GenericToast);
    const service = TestBed.inject(ToastService);
    const handler = vi.fn();
    service.show('Deleted', { duration: 0, action: { label: 'Undo', handler } });
    fixture.detectChanges();
    const button = fixture.nativeElement.querySelector('.action') as HTMLButtonElement;
    expect(button.textContent).toBe('Undo');
    button.click();
    fixture.detectChanges();
    expect(handler).toHaveBeenCalledTimes(1);
    expect(service.toasts()).toHaveLength(0);
    expect(fixture.nativeElement.querySelector('.tpi-toast')).toBeNull();
  });
});
