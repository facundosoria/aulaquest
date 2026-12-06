import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { EnrollmentResponse, FinalAcademicStatusItem } from '../../data-access/enrollment.models';
import { CohortFinalStatusCardComponent } from './cohort-final-status-card.component';

function enrollment(id: string, extra: Partial<EnrollmentResponse> = {}): EnrollmentResponse {
  return {
    id,
    courseCohortId: 'cohort-1',
    studentId: `student-${id}`,
    studentNumber: `4${id}`,
    institutionalEmail: `${id}@frc.utn.edu.ar`,
    status: 'VALIDATED',
    enrollmentType: 'INVITATION',
    active: true,
    createdAt: '2026-03-01T00:00:00Z',
    ...extra,
  };
}

describe('CohortFinalStatusCardComponent', () => {
  let fixture: ComponentFixture<CohortFinalStatusCardComponent>;
  let component: CohortFinalStatusCardComponent;

  function render(
    inputs: {
      enrollments?: EnrollmentResponse[];
      loading?: boolean;
      loadError?: string;
      saving?: boolean;
      saveError?: string;
    } = {},
  ): void {
    fixture.componentRef.setInput('enrollments', inputs.enrollments ?? []);
    fixture.componentRef.setInput('loading', inputs.loading ?? false);
    fixture.componentRef.setInput('loadError', inputs.loadError ?? '');
    fixture.componentRef.setInput('saving', inputs.saving ?? false);
    fixture.componentRef.setInput('saveError', inputs.saveError ?? '');
    fixture.detectChanges();
  }

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(): string {
    return host().textContent ?? '';
  }

  function students(): HTMLElement[] {
    return [...host().querySelectorAll<HTMLElement>('.students .student')];
  }

  function nameOf(index: number): string | undefined {
    return students()[index].querySelector('.name')?.textContent?.trim();
  }

  function statusOf(index: number): string {
    return component.rows()[index].value;
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [CohortFinalStatusCardComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortFinalStatusCardComponent);
    component = fixture.componentInstance;
  });

  it('says it is loading while the students are read', () => {
    render({ loading: true });

    expect(text()).toContain('Cargando alumnos...');
    expect(students().length).toBe(0);
  });

  it('shows the load failure with a retry', () => {
    const retried: unknown[] = [];
    component.retry.subscribe(() => retried.push(true));
    render({ loadError: 'Revisá tu conexión y tocá Reintentar.' });

    expect(text()).toContain('No pudimos leer los alumnos del curso');
    const retry = [...host().querySelectorAll('button')].find(button =>
      button.textContent?.includes('Reintentar'),
    );
    retry?.click();
    expect(retried.length).toBe(1);
  });

  it('says when the course has no approved students', () => {
    render({ enrollments: [] });

    expect(text()).toContain('No hay alumnos con la inscripción aprobada en este curso.');
  });

  it('lists the students by email with the legajo under it and a status select each', () => {
    render({
      enrollments: [enrollment('a', { finalAcademicStatus: 'REGULAR' }), enrollment('b')],
    });

    expect(students().map((row, index) => nameOf(index))).toEqual([
      'usuario94@example.com',
      'usuario95@example.com',
    ]);
    expect(students()[0].querySelector('.detail')?.textContent?.trim()).toBe('Legajo 4a');
    expect(students().every(row => row.querySelector('generic-select.status'))).toBe(true);
    expect([statusOf(0), statusOf(1)]).toEqual(['REGULAR', '']);
    expect(text()).toContain('Falta 1 de 2 alumnos.');
  });

  it('names a student by legajo without email, and by position without either', () => {
    render({
      enrollments: [
        enrollment('a', { institutionalEmail: undefined }),
        enrollment('b', { studentNumber: undefined, institutionalEmail: '  ' }),
      ],
    });

    expect(nameOf(0)).toBe('4a');
    expect(students()[0].querySelector('.detail')).toBeNull();
    expect(nameOf(1)).toBe('Alumno 2');
  });

  it('labels the select of each row with the student, and offers the four statuses', () => {
    render({ enrollments: [enrollment('a', { finalAcademicStatus: 'PROMOTED' })] });

    expect(component.rows()[0].label).toBe('Situación final de usuario94@example.com');
    expect(component.statusOptions().map(option => option.label)).toEqual([
      'Promocionado',
      'Regular',
      'Libre',
      'Abandono',
    ]);
    expect(statusOf(0)).toBe('PROMOTED');
  });

  it('only offers the empty option until a student has a selected status', () => {
    render({ enrollments: [enrollment('a', { finalAcademicStatus: 'REGULAR' }), enrollment('b')] });

    const select = (index: number): HTMLSelectElement =>
      students()[index].querySelector<HTMLSelectElement>('generic-select.status select')!;

    expect(select(0).value).toBe('REGULAR');
    expect([...select(0).options].some(option => option.value === '')).toBe(false);
    expect([...select(1).options].some(option => option.value === '')).toBe(true);

    select(1).value = 'PROMOTED';
    select(1).dispatchEvent(new Event('change'));
    fixture.detectChanges();

    expect(select(1).value).toBe('PROMOTED');
    expect([...select(1).options].some(option => option.value === '')).toBe(false);
  });

  it('picking a status keeps it as an unsaved change of that student only', () => {
    render({ enrollments: [enrollment('a'), enrollment('b')] });

    component.choose('a', 'NOT_REGULAR');
    fixture.detectChanges();

    expect(statusOf(0)).toBe('NOT_REGULAR');
    expect(component.changes()).toEqual([
      { enrollmentId: 'a', finalAcademicStatus: 'NOT_REGULAR' },
    ]);
  });

  it('saves only the rows that changed', () => {
    const saved: FinalAcademicStatusItem[][] = [];
    component.save.subscribe(items => saved.push(items));
    render({
      enrollments: [enrollment('a', { finalAcademicStatus: 'REGULAR' }), enrollment('b')],
    });

    expect(component.saveDisabled()).toBe(true);

    component.choose('b', 'PROMOTED');
    fixture.detectChanges();
    expect(text()).toContain('Todos los alumnos tienen la situación final cargada.');
    expect(component.saveDisabled()).toBe(false);

    component.submit();
    expect(saved).toEqual([[{ enrollmentId: 'b', finalAcademicStatus: 'PROMOTED' }]]);
  });

  it('speaks in singular for a course with a single student', () => {
    render({ enrollments: [enrollment('a')] });
    expect(text()).toContain('Falta la situación final del único alumno.');

    component.choose('a', 'REGULAR');
    fixture.detectChanges();
    expect(text()).toContain('El único alumno tiene la situación final cargada.');
  });

  it('ignores a value outside the catalog', () => {
    render({ enrollments: [enrollment('a')] });

    component.choose('a', 'APPROVED');

    expect(component.draft()).toEqual({});
  });

  it('shows the bulk fill row, only for more than one missing student', () => {
    render({ enrollments: [enrollment('a'), enrollment('b')] });
    expect(host().querySelector('.bulk generic-select')).toBeTruthy();
    expect(host().querySelector('.bulk')?.textContent).toContain('Completar los que faltan con');

    render({ enrollments: [enrollment('a')] });
    expect(host().querySelector('.bulk')).toBeNull();
  });

  it('starts the bulk fill without a status, so one click cannot load the same one to the whole course', () => {
    render({ enrollments: [enrollment('a'), enrollment('b')] });

    expect(component.bulkStatus()).toBe('');
    expect(component.fillDisabled()).toBe(true);

    component.bulkStatus.set('REGULAR');
    expect(component.fillDisabled()).toBe(false);
  });

  it('discards the unsaved choices', () => {
    render({ enrollments: [enrollment('a'), enrollment('b')] });
    component.choose('a', 'REGULAR');

    component.discard();
    fixture.detectChanges();

    expect(component.draft()).toEqual({});
    expect(statusOf(0)).toBe('');
    expect(component.saveDisabled()).toBe(true);
  });

  it('fills only the students still without a status', () => {
    render({
      enrollments: [
        enrollment('a', { finalAcademicStatus: 'PROMOTED' }),
        enrollment('b'),
        enrollment('c'),
      ],
    });

    component.bulkStatus.set('DROPPED_OUT');
    component.fillMissing();
    fixture.detectChanges();

    expect(component.draft()).toEqual({ b: 'DROPPED_OUT', c: 'DROPPED_OUT' });
    expect([statusOf(0), statusOf(1), statusOf(2)]).toEqual([
      'PROMOTED',
      'DROPPED_OUT',
      'DROPPED_OUT',
    ]);
  });

  it('drops the unsaved choices when the page hands a fresh list', () => {
    render({ enrollments: [enrollment('a')] });
    component.choose('a', 'REGULAR');

    render({ enrollments: [enrollment('a', { finalAcademicStatus: 'REGULAR' })] });

    expect(component.draft()).toEqual({});
    expect(text()).toContain('El único alumno tiene la situación final cargada.');
  });

  it('locks the actions and shows the failure of the save', () => {
    render({
      enrollments: [enrollment('a')],
      saving: true,
      saveError: 'Esto solo se puede hacer mientras el curso está activo.',
    });

    expect(component.saveDisabled()).toBe(true);
    expect(text()).toContain('No se guardó la situación final');
    expect(text()).toContain('Esto solo se puede hacer mientras el curso está activo.');
  });
});
