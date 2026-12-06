import { ComponentFixture, TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { EvidenceEntryDetailActionComponent } from './evidence-entry-detail-action.component';

/**
 * The detail affordance of #6437: the control is disabled only when the event
 * has no payload at all; an erased event stays enabled so its notice can be
 * opened, and the accessible name tells the professor which one they will see.
 */
describe('EvidenceEntryDetailActionComponent', () => {
  let fixture: ComponentFixture<EvidenceEntryDetailActionComponent>;
  let component: EvidenceEntryDetailActionComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EvidenceEntryDetailActionComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(EvidenceEntryDetailActionComponent);
    component = fixture.componentInstance;
  });

  const button = (): HTMLButtonElement =>
    (fixture.nativeElement as HTMLElement).querySelector('button')!;

  /** The kit host, where the tooltip title lives. */
  const host = (): HTMLElement =>
    (fixture.nativeElement as HTMLElement).querySelector('generic-button')!;

  it('disables the control when the event has no payload', () => {
    fixture.componentRef.setInput('state', 'unavailable');
    fixture.detectChanges();

    expect(button().disabled).toBe(true);
    expect(button().getAttribute('aria-label')).toBe('Detalle no disponible');
  });

  it('enables the control and names the details when a payload is available', () => {
    fixture.componentRef.setInput('state', 'available');
    fixture.detectChanges();

    expect(button().disabled).toBe(false);
    expect(button().getAttribute('aria-label')).toBe('Ver el detalle del hecho');
    expect(host().getAttribute('title')).toBe('Ver detalle');
  });

  it('enables the control and names the erasure notice for an erased event', () => {
    fixture.componentRef.setInput('state', 'erased');
    fixture.detectChanges();

    expect(button().disabled).toBe(false);
    expect(button().getAttribute('aria-label')).toBe('Ver el aviso de contenido retirado');
    expect(host().getAttribute('title')).toBe(
      'El contenido de este hecho fue retirado; podés ver el aviso',
    );
  });

  it('emits the intent when the detail is available', () => {
    fixture.componentRef.setInput('state', 'available');
    fixture.detectChanges();
    const emitted = vi.fn();
    component.detailRequested.subscribe(emitted);

    button().click();

    expect(emitted).toHaveBeenCalledTimes(1);
  });

  it('emits the intent for an erased event, whose notice is readable', () => {
    fixture.componentRef.setInput('state', 'erased');
    fixture.detectChanges();
    const emitted = vi.fn();
    component.detailRequested.subscribe(emitted);

    button().click();

    expect(emitted).toHaveBeenCalledTimes(1);
  });

  it('never emits when the event has no payload', () => {
    fixture.componentRef.setInput('state', 'unavailable');
    fixture.detectChanges();
    const emitted = vi.fn();
    component.detailRequested.subscribe(emitted);

    component.onClick();

    expect(emitted).not.toHaveBeenCalled();
  });
});
