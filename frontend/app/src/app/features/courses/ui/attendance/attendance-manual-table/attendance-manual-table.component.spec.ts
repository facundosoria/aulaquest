import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AttendanceMark } from '../../../data-access/attendance/attendance-marks';
import {
  AttendanceRosterStudent,
  AttendanceStatus,
} from '../../../data-access/attendance/attendance.models';
import {
  AttendanceManualTableComponent,
  AttendanceMarkChange,
} from './attendance-manual-table.component';

function status(
  id: string,
  letter: string,
  name: string,
  systemDefined: boolean,
): AttendanceStatus {
  return {
    id,
    code: name.toUpperCase(),
    name,
    letter,
    color: 'GREEN',
    value: 1,
    systemDefined,
    active: true,
    sortOrder: 0,
  };
}

function mark(overrides: Partial<AttendanceMark> = {}): AttendanceMark {
  return { present: false, tagIds: [], observation: '', ...overrides };
}

describe('AttendanceManualTableComponent', () => {
  let fixture: ComponentFixture<AttendanceManualTableComponent>;
  let changes: AttendanceMarkChange[];

  const students: AttendanceRosterStudent[] = [
    { studentId: 's1', fullName: 'Ana Lopez' },
    { studentId: 's2', fullName: 'Bruno Diaz' },
    { studentId: 's3', fullName: 'Carla Perez' },
  ];
  const present = status('present', 'P', 'Presente', true);
  const absent = status('absent', 'A', 'Ausente', true);
  const late = status('late', 'T', 'Llegó tarde', false);

  function render(inputs: Record<string, unknown> = {}): void {
    fixture.componentRef.setInput('students', students);
    fixture.componentRef.setInput('present', present);
    fixture.componentRef.setInput('absent', absent);
    fixture.componentRef.setInput('tags', [late]);
    for (const [name, value] of Object.entries(inputs)) {
      if (name !== 'unarmed') fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    // The keyboard belongs to the list once the professor has focused or clicked inside it.
    if (inputs['entryMode'] === 'KEYS' && !inputs['unarmed']) {
      zone().dispatchEvent(new Event('focusin', { bubbles: true }));
      fixture.detectChanges();
    }
  }

  function zone(): HTMLElement {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.focus-zone')!;
  }

  function press(key: string, modifiers: KeyboardEventInit = {}): KeyboardEvent {
    const event = new KeyboardEvent('keydown', {
      key,
      bubbles: true,
      cancelable: true,
      ...modifiers,
    });
    zone().dispatchEvent(event);
    fixture.detectChanges();
    return event;
  }

  function selectedName(): string {
    return (
      (fixture.nativeElement as HTMLElement)
        .querySelector('.cell.name.selected')
        ?.textContent?.trim() ?? ''
    );
  }

  function announcement(): string {
    return (
      (fixture.nativeElement as HTMLElement).querySelector('[aria-live="polite"]')?.textContent ??
      ''
    );
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AttendanceManualTableComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(AttendanceManualTableComponent);
    changes = [];
    fixture.componentInstance.markChange.subscribe(change => changes.push(change));
  });

  describe('keyboard mode', () => {
    const keys = { entryMode: 'KEYS' };

    function statusButtons(): HTMLButtonElement[] {
      return Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('.status-btn'),
      );
    }

    function pressOn(target: HTMLElement, key: string): KeyboardEvent {
      const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
      target.dispatchEvent(event);
      fixture.detectChanges();
      return event;
    }

    it('makes the table container focusable and starts on the first student', () => {
      render(keys);

      expect(zone().getAttribute('tabindex')).toBe('0');
      expect(selectedName()).toBe('Ana Lopez');
    });

    it('marks the selected student as present with the letter and moves to the next one', () => {
      render(keys);

      const event = press('p');

      expect(event.defaultPrevented).toBe(true);
      expect(changes).toEqual([{ studentId: 's1', mark: mark({ present: true }) }]);
      expect(selectedName()).toBe('Bruno Diaz');
      expect(announcement()).toContain('Ana Lopez: Presente');
    });

    it('accepts the letter of absent in upper case too', () => {
      render({ ...keys, marks: { s1: mark({ present: true }) } });

      press('A');

      expect(changes).toEqual([{ studentId: 's1', mark: mark({ present: false }) }]);
    });

    it('toggles a tag with its letter and stays on the student', () => {
      render({ ...keys, marks: { s1: mark({ present: true }) } });

      press('t');

      expect(changes).toEqual([
        { studentId: 's1', mark: mark({ present: true, tagIds: ['late'] }) },
      ]);
      expect(selectedName()).toBe('Ana Lopez');
      expect(announcement()).toBe('Ana Lopez: Presente, Llegó tarde');
    });

    it('removes a tag the student already has when its letter is pressed again', () => {
      render({ ...keys, marks: { s1: mark({ present: true, tagIds: ['late'] }) } });

      press('t');

      expect(changes).toEqual([{ studentId: 's1', mark: mark({ present: true }) }]);
    });

    it('keeps the note of the student when it marks them', () => {
      render({ ...keys, marks: { s1: mark({ observation: 'Salió antes' }) } });

      press('p');

      expect(changes).toEqual([
        { studentId: 's1', mark: mark({ present: true, observation: 'Salió antes' }) },
      ]);
    });

    it('ignores letters that belong to no status', () => {
      render(keys);

      const event = press('x');

      expect(changes).toEqual([]);
      expect(event.defaultPrevented).toBe(false);
      expect(selectedName()).toBe('Ana Lopez');
    });

    it('moves to the next student with ArrowDown without marking', () => {
      render(keys);

      press('ArrowDown');

      expect(changes).toEqual([]);
      expect(selectedName()).toBe('Bruno Diaz');
    });

    it('moves to the next student with the configured key', () => {
      render({ ...keys, nextStudentKey: 'Enter' });

      press('Enter');

      expect(changes).toEqual([]);
      expect(selectedName()).toBe('Bruno Diaz');
    });

    it('moves back with ArrowUp and with Backspace, and Backspace never changes a mark', () => {
      render({ ...keys, marks: { s1: mark({ present: true }) } });
      press('ArrowDown');
      press('ArrowDown');
      expect(selectedName()).toBe('Carla Perez');

      press('Backspace');
      expect(selectedName()).toBe('Bruno Diaz');
      press('ArrowUp');
      expect(selectedName()).toBe('Ana Lopez');

      expect(changes).toEqual([]);
    });

    it('stays on the first student when moving back from the top', () => {
      render(keys);

      press('ArrowUp');

      expect(selectedName()).toBe('Ana Lopez');
    });

    it('puts the student back to absent without tags with Delete, keeping the note', () => {
      render({
        ...keys,
        marks: { s1: mark({ present: true, tagIds: ['late'], observation: 'Nota' }) },
      });

      press('Delete');

      expect(changes).toEqual([{ studentId: 's1', mark: mark({ observation: 'Nota' }) }]);
      expect(selectedName()).toBe('Ana Lopez');
    });

    it('stays on the last student and announces the end of the list', () => {
      render(keys);
      press('ArrowDown');
      press('ArrowDown');
      expect(selectedName()).toBe('Carla Perez');

      press('p');

      expect(changes).toEqual([{ studentId: 's3', mark: mark({ present: true }) }]);
      expect(selectedName()).toBe('Carla Perez');
      expect(announcement()).toContain('Llegaste al final de la lista.');
    });

    it('announces the end of the list when trying to move past the last student', () => {
      render(keys);
      press('ArrowDown');
      press('ArrowDown');

      press('ArrowDown');

      expect(selectedName()).toBe('Carla Perez');
      expect(announcement()).toBe('Llegaste al final de la lista.');
    });

    it('leaves keys with Ctrl, Meta or Alt to the browser', () => {
      render(keys);

      const event = press('p', { ctrlKey: true });
      press('a', { metaKey: true });
      press('t', { altKey: true });

      expect(event.defaultPrevented).toBe(false);
      expect(changes).toEqual([]);
      expect(selectedName()).toBe('Ana Lopez');
    });

    it('selects the clicked row and continues marking from there', () => {
      render(keys);
      const rows = (fixture.nativeElement as HTMLElement).querySelectorAll('tbody tr');

      (rows[2] as HTMLElement).click();
      fixture.detectChanges();
      press('p');

      expect(changes).toEqual([{ studentId: 's3', mark: mark({ present: true }) }]);
    });

    it('ignores the letters until the professor clicks inside the list', () => {
      render({ ...keys, unarmed: true });

      press('p');

      expect(changes).toEqual([]);
      expect(selectedName()).toBe('');
    });

    it('releases the keyboard with a click outside the list or with Escape', () => {
      render(keys);
      document.body.click();
      fixture.detectChanges();
      press('p');
      expect(changes).toEqual([]);

      statusButtons()[0].click();
      fixture.detectChanges();
      press('Escape');
      press('p');
      expect(changes).toEqual([]);
    });

    it('leaves the letters typed in a field of the page alone', () => {
      render(keys);
      const field = document.createElement('input');
      document.body.appendChild(field);

      const event = new KeyboardEvent('keydown', { key: 'p', bubbles: true, cancelable: true });
      field.dispatchEvent(event);
      field.remove();

      expect(changes).toEqual([]);
      expect(event.defaultPrevented).toBe(false);
    });

    it('frames the state that was clicked, so the professor sees what the keys will change', () => {
      render({ ...keys, unarmed: true });

      expect(statusButtons()[0].classList.contains('selected')).toBe(false);
      statusButtons()[2].click();
      fixture.detectChanges();

      expect(statusButtons()[2].classList.contains('selected')).toBe(true);
      expect(statusButtons()[2].getAttribute('aria-pressed')).toBe('true');
      expect(statusButtons()[0].classList.contains('selected')).toBe(false);
    });

    it('changes the clicked student with the letter and moves to the next one', () => {
      render(keys);
      statusButtons()[1].click();
      fixture.detectChanges();

      const event = pressOn(statusButtons()[1], 'p');

      expect(event.defaultPrevented).toBe(true);
      expect(changes).toEqual([{ studentId: 's2', mark: mark({ present: true }) }]);
      expect(selectedName()).toBe('Carla Perez');
    });

    it('does not let the buttons of a read only list be selected', () => {
      render({ ...keys, readOnly: true });

      expect(statusButtons().every(button => button.disabled)).toBe(true);
    });

    it('adds an alerts column with the alerts of each student', () => {
      render({
        ...keys,
        alertsByStudent: {
          s2: [
            {
              id: 'a1',
              type: 'EXTERNAL_NETWORK',
              level: 'LOW',
              networkZone: 'EXTERNAL',
              studentId: 's2',
              createdDatetime: '2026-10-15T10:00:00Z',
            },
          ],
        },
      });
      const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

      expect(text).toContain('Alertas');
      expect(text).toContain('Red externa');
    });

    it('does nothing when it is read only', () => {
      render({ ...keys, readOnly: true });

      press('p');

      expect(zone().getAttribute('tabindex')).toBeNull();
      expect(changes).toEqual([]);
    });

    it('announces how a student is marked when the selection moves onto them', () => {
      render({ ...keys, marks: { s2: mark({ present: true, tagIds: ['late'] }) } });

      press('ArrowDown');

      expect(announcement()).toBe('Bruno Diaz: Presente, Llegó tarde');
    });

    it('shows the letter of present, or of absent for the students nobody marked', () => {
      render({ ...keys, marks: { s1: mark({ present: true }) } });
      const letters = statusButtons().map(button => button.textContent?.trim());

      expect(letters[0]).toBe('P');
      expect(letters[1]).toBe('A');
      expect(letters[2]).toBe('A');
    });
  });

  describe('checkbox mode', () => {
    function checkboxes(): HTMLInputElement[] {
      return Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
          'generic-checkbox input[type="checkbox"]',
        ),
      );
    }

    it('renders present, absent and tag boxes for each student', () => {
      render({ entryMode: 'CHECKS' });
      const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

      expect(checkboxes().length).toBe(students.length * 3);
      expect(text).toContain('Presente');
      expect(text).toContain('Llegó tarde');
      expect(text).toContain('Ausente');
      expect(zone().getAttribute('tabindex')).toBeNull();
    });

    it('is the default way to mark', () => {
      render();

      expect(checkboxes().length).toBe(students.length * 3);
    });

    it('does not react to letters', () => {
      render({ entryMode: 'CHECKS' });

      press('p');

      expect(changes).toEqual([]);
    });

    it('reports a student ticked as present', () => {
      render({ entryMode: 'CHECKS' });

      checkboxes()[0].click();

      expect(changes).toEqual([{ studentId: 's1', mark: mark({ present: true }) }]);
    });

    it('reports a student unticked, who is absent from then on', () => {
      render({ entryMode: 'CHECKS', marks: { s1: mark({ present: true }) } });
      expect(checkboxes()[0].checked).toBe(true);

      checkboxes()[0].click();

      expect(changes).toEqual([{ studentId: 's1', mark: mark({ present: false }) }]);
    });

    it('adds a tag to the mark without touching present', () => {
      render({ entryMode: 'CHECKS', marks: { s1: mark({ present: true }) } });

      checkboxes()[2].click();

      expect(changes).toEqual([
        { studentId: 's1', mark: mark({ present: true, tagIds: ['late'] }) },
      ]);
    });

    it('ignores changes when it is read only', () => {
      render({ entryMode: 'CHECKS', readOnly: true });

      checkboxes()[0].click();

      expect(changes).toEqual([]);
    });
  });

  it('shows the name of each student without a number before it', () => {
    render({ entryMode: 'CHECKS' });
    const first = (fixture.nativeElement as HTMLElement).querySelector('tbody tr td:nth-child(2)')!;

    expect(first.textContent?.trim()).toBe('Ana Lopez');
    expect(first.querySelector('.num')).toBeNull();
  });

  describe('order', () => {
    function names(): string[] {
      return Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('tbody tr .cell.name'),
      ).map(cell => cell.textContent?.trim() ?? '');
    }

    function header(): HTMLElement {
      return Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('thead th button'),
      ).find(button => button.textContent?.includes('Alumno'))!;
    }

    it('sorts the students alphabetically from the header of the name column', () => {
      render({ entryMode: 'CHECKS' });

      header().click();
      fixture.detectChanges();
      expect(names()).toEqual(['Ana Lopez', 'Bruno Diaz', 'Carla Perez']);

      header().click();
      fixture.detectChanges();
      expect(names()).toEqual(['Carla Perez', 'Bruno Diaz', 'Ana Lopez']);
    });

    it('moves the keys down the list as it is shown after sorting', () => {
      render({ entryMode: 'KEYS' });
      header().click();
      fixture.detectChanges();
      header().click();
      fixture.detectChanges();

      press('p');

      // Sorted from Z to A the first one is Carla, so she is the one marked.
      expect(changes).toEqual([{ studentId: 's3', mark: mark({ present: true }) }]);
    });
  });

  describe('observations', () => {
    function noteButtons(): HTMLButtonElement[] {
      return Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('.note-btn'),
      );
    }

    function noteField(): HTMLInputElement | null {
      return (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
        '.note-editor input',
      );
    }

    function type(text: string): void {
      noteField()!.value = text;
      noteField()!.dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();
    }

    function openNote(index: number): void {
      noteButtons()[index].click();
      fixture.detectChanges();
    }

    it('has a column that shows each note as plain text, without an icon or an open field', () => {
      render({
        entryMode: 'CHECKS',
        marks: { s2: mark({ observation: 'Avisó que llega tarde' }) },
      });
      const host = fixture.nativeElement as HTMLElement;

      expect(host.textContent).toContain('Observaciones');
      expect(noteButtons().length).toBe(students.length);
      expect(noteButtons()[1].textContent?.trim()).toBe('Avisó que llega tarde');
      expect(noteButtons()[0].textContent?.trim()).toBe('Añadir observación…');
      expect(noteField()).toBeNull();
      expect(host.querySelector('.note-btn generic-icon')).toBeNull();
    });

    it('turns the clicked note into a field that already has the note', () => {
      render({ entryMode: 'CHECKS', marks: { s2: mark({ observation: 'Nota previa' }) } });

      openNote(1);

      expect(noteField()!.value).toBe('Nota previa');
      expect(noteButtons().length).toBe(students.length - 1);
    });

    it('saves the note with Enter and goes back to text', () => {
      render({ entryMode: 'CHECKS', marks: { s1: mark({ present: true }) } });
      openNote(0);

      type('Se retiró a las 21');
      noteField()!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
      fixture.detectChanges();

      expect(changes).toEqual([
        { studentId: 's1', mark: mark({ present: true, observation: 'Se retiró a las 21' }) },
      ]);
      expect(noteField()).toBeNull();
    });

    it('saves the note when the professor leaves the field', () => {
      render({ entryMode: 'CHECKS' });
      openNote(0);

      type('Llegó con certificado');
      noteField()!.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
      fixture.detectChanges();

      expect(changes).toEqual([
        { studentId: 's1', mark: mark({ observation: 'Llegó con certificado' }) },
      ]);
    });

    it('drops what was typed with Escape', () => {
      render({ entryMode: 'CHECKS' });
      openNote(0);

      type('No va');
      noteField()!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();

      expect(changes).toEqual([]);
      expect(noteField()).toBeNull();
    });

    it('reports nothing when the note did not change', () => {
      render({ entryMode: 'CHECKS', marks: { s1: mark({ observation: 'Igual' }) } });
      openNote(0);

      noteField()!.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));

      expect(changes).toEqual([]);
    });

    it('shows the form error under the field when the note passes 200 characters, and keeps it open', () => {
      render({ entryMode: 'CHECKS' });
      openNote(0);

      type('x'.repeat(201));
      noteField()!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
      fixture.detectChanges();

      expect((fixture.nativeElement as HTMLElement).textContent).toContain(
        'La observación puede tener hasta 200 caracteres.',
      );
      expect(noteField()!.getAttribute('aria-invalid')).toBe('true');
      expect(changes).toEqual([]);
    });

    it('accepts a note of exactly 200 characters', () => {
      render({ entryMode: 'CHECKS' });
      openNote(0);

      type('x'.repeat(200));
      noteField()!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));

      expect(changes).toEqual([{ studentId: 's1', mark: mark({ observation: 'x'.repeat(200) }) }]);
    });

    it('keeps the notes in keyboard mode too', () => {
      render({ entryMode: 'KEYS' });

      expect(noteButtons().length).toBe(students.length);
    });

    it('does not let a read only list open the notes', () => {
      render({ entryMode: 'CHECKS', readOnly: true });

      expect(noteButtons().every(button => button.disabled)).toBe(true);
    });
  });
});
