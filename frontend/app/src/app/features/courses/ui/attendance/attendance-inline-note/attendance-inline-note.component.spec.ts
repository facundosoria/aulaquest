import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { MAX_ATTENDANCE_OBSERVATION_LENGTH } from '../../../data-access/attendance/attendance-marks';
import { AttendanceInlineNoteComponent } from './attendance-inline-note.component';

describe('AttendanceInlineNoteComponent', () => {
  let fixture: ComponentFixture<AttendanceInlineNoteComponent>;
  let saved: string[];

  function render(inputs: Record<string, unknown> = {}): void {
    fixture.componentRef.setInput('label', 'Observación sobre Ana Lopez');
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  }

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function button(): HTMLButtonElement {
    return host().querySelector<HTMLButtonElement>('.note-btn')!;
  }

  function field(): HTMLInputElement | null {
    return host().querySelector<HTMLInputElement>('.note-editor input');
  }

  function type(text: string): void {
    field()!.value = text;
    field()!.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  }

  function press(key: string): void {
    field()!.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AttendanceInlineNoteComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(AttendanceInlineNoteComponent);
    saved = [];
    fixture.componentInstance.saved.subscribe(text => saved.push(text));
  });

  it('shows the note as plain text, with no icon and no open field', () => {
    render({ value: 'Avisó que llega tarde', editable: true });

    expect(button().textContent?.trim()).toBe('Avisó que llega tarde');
    expect(host().querySelector('generic-icon')).toBeNull();
    expect(field()).toBeNull();
  });

  it('invites a professor to add a note when there is none, and shows a dash to anyone else', () => {
    render({ editable: true });
    expect(button().textContent?.trim()).toBe('Añadir observación…');

    fixture.componentRef.setInput('editable', false);
    fixture.detectChanges();
    expect(button().textContent?.trim()).toBe('–');
    expect(button().disabled).toBe(true);
  });

  it('turns into a field with the note when it is clicked', () => {
    render({ value: 'Nota previa', editable: true });

    button().click();
    fixture.detectChanges();

    expect(field()!.value).toBe('Nota previa');
  });

  it('saves the trimmed note with Enter and goes back to text', () => {
    render({ editable: true });
    button().click();
    fixture.detectChanges();

    type('  Se retiró a las 21  ');
    press('Enter');

    expect(saved).toEqual(['Se retiró a las 21']);
    expect(field()).toBeNull();
  });

  it('drops what was typed with Escape', () => {
    render({ editable: true });
    button().click();
    fixture.detectChanges();

    type('No va');
    press('Escape');

    expect(saved).toEqual([]);
    expect(field()).toBeNull();
  });

  it('shows the form error under the field past the limit and keeps the field open', () => {
    render({ editable: true });
    button().click();
    fixture.detectChanges();

    type('x'.repeat(MAX_ATTENDANCE_OBSERVATION_LENGTH + 1));
    press('Enter');

    expect(host().textContent).toContain(
      `La observación puede tener hasta ${MAX_ATTENDANCE_OBSERVATION_LENGTH} caracteres.`,
    );
    expect(saved).toEqual([]);
    expect(field()).not.toBeNull();
  });
});
