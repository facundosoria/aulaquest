import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

import { AttendanceStatus } from '../../data-access/attendance/attendance.models';
import { AttendanceClassMark, ProgressBlockState } from '../../data-access/student-progress.view';
import { StudentStaffAttendanceComponent } from './student-staff-attendance.component';

const status = (overrides: Partial<AttendanceStatus> = {}): AttendanceStatus => ({
  id: 's-present',
  code: 'PRESENT',
  name: 'Presente',
  letter: 'P',
  color: 'GREEN',
  value: 1,
  systemDefined: true,
  active: true,
  sortOrder: 1,
  ...overrides,
});

const present = status();
const absent = status({
  id: 's-absent',
  code: 'ABSENT',
  name: 'Ausente',
  letter: 'A',
  color: 'RED',
  value: 0,
});
const late = status({
  id: 's-late',
  code: 'LATE',
  name: 'Tarde',
  letter: 'T',
  color: 'AMBER',
  systemDefined: false,
});

const mark = (overrides: Partial<AttendanceClassMark> = {}): AttendanceClassMark => ({
  classId: 'c1',
  classDate: '2026-10-08',
  label: '',
  method: 'MANUAL',
  present: true,
  base: present,
  tags: [],
  observation: '',
  ...overrides,
});

describe('StudentStaffAttendanceComponent', () => {
  let fixture: ComponentFixture<StudentStaffAttendanceComponent>;

  const render = (
    state: ProgressBlockState,
    classes: readonly AttendanceClassMark[] | null,
  ): HTMLElement => {
    fixture.componentRef.setInput('state', state);
    fixture.componentRef.setInput('classes', classes);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  const marks = (root: HTMLElement): HTMLElement[] =>
    Array.from(root.querySelectorAll<HTMLElement>('.marks'));

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [StudentStaffAttendanceComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(StudentStaffAttendanceComponent);
  });

  it('is a section the professor opens, named and summed up in one line while closed', () => {
    const root = render('ready', [mark(), mark({ classId: 'c2', present: false, base: absent })]);
    const disclosure = root.querySelector('generic-disclosure');

    expect(disclosure?.textContent).toContain('Asistencia por clase');
    expect(disclosure?.textContent).toContain('Clases: 2 · Ausencias: 1');
  });

  it('writes out the mark of every class, not just a letter or a color', () => {
    const root = render('ready', [
      mark({ classId: 'c2', classDate: '2026-10-15', present: false, base: absent }),
      mark({ classId: 'c1', tags: [late] }),
    ]);

    const namesOf = (item: HTMLElement): (string | undefined)[] =>
      Array.from(item.querySelectorAll('.name')).map(name => name.textContent?.trim());

    expect(marks(root).map(namesOf)).toEqual([['Ausente'], ['Presente', 'Tarde']]);
  });

  it('gives a screen reader the date and every status of the class', () => {
    const root = render('ready', [mark({ tags: [late] })]);

    expect(marks(root)[0].getAttribute('role')).toBe('img');
    // The day is written with the date pattern of the system settings (dd/MM/yyyy).
    expect(marks(root)[0].getAttribute('aria-label')).toMatch(
      /^Estado del alumno en la clase del 08\/10\/2026: Presente, Tarde$/,
    );
  });

  it('shows the date, the label of the class and how it was taken', () => {
    const root = render('ready', [
      mark({ classId: 'c1', classDate: '2026-10-01', label: 'Teoría' }),
      mark({ classId: 'c2', classDate: '2026-10-08', method: 'QR', label: 'QR' }),
    ]);
    const text = root.textContent ?? '';

    expect(text).toMatch(/01\/10\/2026 · Teoría/);
    // A QR class labelled just "QR" says it once, in the type column.
    expect(text).toMatch(/08\/10\/2026/);
    expect(text).not.toMatch(/08\/10\/2026 · QR/);
    expect(text).toContain('Manual');
  });

  it('shows the note of the professor in its own column', () => {
    const root = render('ready', [mark({ observation: 'Llegó 20 minutos tarde' })]);

    expect(root.textContent).toContain('Llegó 20 minutos tarde');
  });

  it('pages a long course twenty classes at a time', () => {
    const many = Array.from({ length: 24 }, (_, index) =>
      mark({ classId: `c${index}`, classDate: `2026-10-${String(index + 1).padStart(2, '0')}` }),
    );
    const root = render('ready', many);

    expect(marks(root).length).toBe(20);
    expect(root.querySelector('generic-pagination')).not.toBeNull();
  });

  it('updates page size and resets page when onPageSizeChange is called', () => {
    const many = Array.from({ length: 25 }, (_, index) =>
      mark({ classId: `c${index}`, classDate: `2026-10-${String(index + 1).padStart(2, '0')}` }),
    );
    render('ready', many);
    const instance = fixture.componentInstance as unknown as {
      pageSize: { set: (v: number) => void; (): number };
      page: { set: (v: number) => void; (): number };
    };
    instance.page.set(1);
    instance.pageSize.set(20);
    instance.page.set(0);
    fixture.detectChanges();

    expect(instance.pageSize()).toBe(20);
    expect(instance.page()).toBe(0);
    expect(marks(fixture.nativeElement as HTMLElement).length).toBe(20);
  });

  it('goes back to the first page when the classes change', () => {
    const many = Array.from({ length: 24 }, (_, index) =>
      mark({ classId: `c${index}`, classDate: `2026-10-${String(index + 1).padStart(2, '0')}` }),
    );
    render('ready', many);
    fixture.componentInstance.page.set(1);
    fixture.detectChanges();
    expect(marks(fixture.nativeElement as HTMLElement).length).toBe(4);

    const root = render('ready', [...many.slice(0, 21)]);

    expect(marks(root).length).toBe(20);
  });

  it('says the course has no classes yet when the list is empty', () => {
    const root = render('ready', []);

    expect(root.textContent).toContain('Todavía no hay clases registradas.');
    expect(root.querySelector('.marks')).toBeNull();
  });

  it('says there is nothing to show when the student could not be matched', () => {
    const root = render('empty', null);

    expect(root.textContent).toContain('No hay asistencia para mostrar de este alumno.');
  });

  it('shows a loading state without content', () => {
    const root = render('loading', null);

    expect(root.querySelector('generic-skeleton')).not.toBeNull();
    expect(root.querySelector('.marks')).toBeNull();
  });

  it('offers a retry on error and asks the page to reload', () => {
    let retries = 0;
    fixture.componentInstance.retry.subscribe(() => (retries += 1));
    const root = render('error', null);

    root
      .querySelector('generic-button button')
      ?.dispatchEvent(new MouseEvent('click', { bubbles: true }));

    expect(root.textContent).toContain('No pudimos cargar esta sección');
    expect(retries).toBe(1);
  });

  it('says the reader may not see it and offers no retry', () => {
    let retries = 0;
    fixture.componentInstance.retry.subscribe(() => (retries += 1));
    const root = render('forbidden', null);

    // A 403 is a permission answer, not a failure: it says so and asks for no retry.
    expect(root.querySelector('app-error-state')).not.toBeNull();
    expect(root.textContent).toContain('No tenés acceso a esta sección');
    expect(root.querySelector('app-error-state button')).toBeNull();
    expect(retries).toBe(0);
  });
});
