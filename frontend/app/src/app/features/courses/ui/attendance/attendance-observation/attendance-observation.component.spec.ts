import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { MAX_ATTENDANCE_OBSERVATION_LENGTH } from '../../../data-access/attendance/attendance-marks';
import { AttendanceObservationComponent } from './attendance-observation.component';

describe('AttendanceObservationComponent', () => {
  let fixture: ComponentFixture<AttendanceObservationComponent>;
  let saved: string[];

  function render(inputs: Record<string, unknown> = {}): void {
    fixture.componentRef.setInput('label', 'Observación sobre Ana Lopez');
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  }

  function trigger(): HTMLButtonElement {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'generic-popover button',
    )!;
  }

  async function open(): Promise<void> {
    trigger().click();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function overlay(): HTMLElement {
    return document.querySelector<HTMLElement>('.cdk-overlay-container')!;
  }

  function field(): HTMLTextAreaElement {
    return overlay().querySelector<HTMLTextAreaElement>('textarea')!;
  }

  function type(text: string): void {
    field().value = text;
    field().dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  }

  function button(label: string): HTMLButtonElement | undefined {
    return Array.from(overlay().querySelectorAll<HTMLButtonElement>('button')).find(candidate =>
      candidate.textContent?.includes(label),
    );
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AttendanceObservationComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(AttendanceObservationComponent);
    saved = [];
    fixture.componentInstance.saved.subscribe(text => saved.push(text));
  });

  afterEach(() => {
    overlay()?.replaceChildren();
  });

  it('invites a professor to add a note when there is none', () => {
    render({ editable: true });

    expect(trigger().textContent).toContain('Agregar observación');
  });

  it('shows the start of the note next to the icon, and the whole note to the screen reader', () => {
    render({ value: 'Salió a las 21 porque tenía otra clase en el centro', editable: true });

    expect(trigger().textContent).toContain('Salió a las 21 porque tenía…');
    expect(trigger().getAttribute('aria-label')).toBe(
      'Observación sobre Ana Lopez: Salió a las 21 porque tenía otra clase en el centro',
    );
  });

  it('shows only the icon when it is compact', () => {
    render({ value: 'Nota', compact: true });

    expect(trigger().textContent?.trim()).toBe('');
  });

  it('opens a window with the note, read only for a student', async () => {
    render({ value: 'Avisó que llegaba tarde' });

    await open();

    expect(overlay().textContent).toContain('Avisó que llegaba tarde');
    expect(overlay().querySelector('textarea')).toBeNull();
  });

  it('lets the professor write the note and save it trimmed', async () => {
    render({ editable: true });
    await open();

    type('  Se retiró a las 21  ');
    button('Guardar')!.click();
    fixture.detectChanges();

    expect(saved).toEqual(['Se retiró a las 21']);
  });

  it('shows Cancelar as a ghost button, before the primary Guardar', async () => {
    render({ value: 'Nota', editable: true });
    await open();

    const cancel = button('Cancelar')!;
    expect(cancel.classList.contains('tpi-btn-ghost')).toBe(true);
    expect(cancel.classList.contains('tpi-btn-secondary')).toBe(false);
    const actions = Array.from(overlay().querySelectorAll<HTMLButtonElement>('.actions button'));
    expect(actions.map(item => item.textContent?.trim())).toEqual(['Cancelar', 'Guardar']);
  });

  it('does not save anything when the window is cancelled', async () => {
    render({ value: 'Nota', editable: true });
    await open();

    type('Otra nota');
    button('Cancelar')!.click();
    fixture.detectChanges();

    expect(saved).toEqual([]);
  });

  it('keeps the save button off until the note changes', async () => {
    render({ value: 'Nota', editable: true });
    await open();

    expect(button('Guardar')!.disabled).toBe(true);
    type('Nota nueva');
    expect(button('Guardar')!.disabled).toBe(false);
  });

  it('shows the form error under the field and blocks the save when the note is too long', async () => {
    render({ editable: true });
    await open();

    type('x'.repeat(MAX_ATTENDANCE_OBSERVATION_LENGTH + 1));

    expect(overlay().textContent).toContain(
      `La observación puede tener hasta ${MAX_ATTENDANCE_OBSERVATION_LENGTH} caracteres.`,
    );
    expect(field().getAttribute('aria-invalid')).toBe('true');
    expect(button('Guardar')!.disabled).toBe(true);
    button('Guardar')!.click();
    expect(saved).toEqual([]);
  });

  it('has a close button for the student, who reads the note', async () => {
    render({ value: 'Avisó que llegaba tarde' });
    await open();

    button('Cerrar')!.click();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(overlay().textContent).not.toContain('Avisó que llegaba tarde');
    expect(saved).toEqual([]);
  });

  it('uses the limit it is given', async () => {
    render({ editable: true, maxLength: 200 });
    await open();

    type('x'.repeat(201));

    expect(overlay().textContent).toContain('La observación puede tener hasta 200 caracteres.');
    expect(button('Guardar')!.disabled).toBe(true);
  });

  it('accepts a note of exactly the limit', async () => {
    render({ editable: true });
    await open();

    type('x'.repeat(MAX_ATTENDANCE_OBSERVATION_LENGTH));
    button('Guardar')!.click();

    expect(saved).toEqual(['x'.repeat(MAX_ATTENDANCE_OBSERVATION_LENGTH)]);
  });
});
