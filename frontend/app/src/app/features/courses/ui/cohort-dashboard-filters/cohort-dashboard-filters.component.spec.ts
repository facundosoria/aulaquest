import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { RegionalFormatService } from '../../../../core/format';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  CohortDashboardFilters,
  defaultDashboardFilters,
} from '../../data-access/cohort-dashboard-filters';
import { studentProgressLink } from '../../data-access/student-progress-link';
import { CohortDashboardFiltersComponent } from './cohort-dashboard-filters.component';

const TODAY = '2026-10-27';
const DEFAULTS = defaultDashboardFilters(TODAY);
const STUDENTS = [
  { id: 'student-1', name: 'Ada Lovelace' },
  { id: 'student-2', name: 'Alan Turing' },
];

describe('CohortDashboardFiltersComponent', () => {
  let fixture: ComponentFixture<CohortDashboardFiltersComponent>;
  let emitted: CohortDashboardFilters[];
  let retried: number;

  const el = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => el().textContent ?? '';
  const select = (): HTMLSelectElement => el().querySelector('generic-select select')!;

  function render(filters: CohortDashboardFilters = DEFAULTS): void {
    fixture.componentRef.setInput('filters', filters);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortDashboardFiltersComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortDashboardFiltersComponent);
    fixture.componentRef.setInput('today', TODAY);
    fixture.componentRef.setInput('applied', { from: DEFAULTS.from, to: DEFAULTS.to });
    fixture.componentRef.setInput('students', STUDENTS);
    emitted = [];
    retried = 0;
    fixture.componentInstance.filtersChange.subscribe(next => emitted.push(next));
    fixture.componentInstance.retryStudents.subscribe(() => retried++);
  });

  it('filters_defaults_offerTheWholeCohortAndTheStudentsByName', () => {
    // GIVEN / WHEN
    render();

    // THEN
    const options = Array.from(select().options).map(option => option.textContent?.trim());
    expect(options).toEqual(['Todo el curso', 'Ada Lovelace', 'Alan Turing']);
    expect(select().value).toBe('');
    expect(text()).toContain('Desde');
    expect(text()).toContain('Hasta');
    expect(el().querySelector('generic-callout')).toBeNull();
  });

  it('filters_studentPicked_emitsTheFiltersWithTheStudent', () => {
    // GIVEN
    render();

    // WHEN
    select().value = 'student-2';
    select().dispatchEvent(new Event('change'));

    // THEN
    expect(emitted).toEqual([{ ...DEFAULTS, studentId: 'student-2' }]);
  });

  it('filters_invertedPeriod_saysSoOnTheEndFieldAndWarnsTheDataIsNotUpdated', () => {
    // GIVEN / WHEN
    render({ studentId: '', from: '2026-10-20', to: '2026-10-10' });

    // THEN: the message is tied to the field and the stale data are announced
    const message = 'La fecha de inicio tiene que ser anterior o igual a la de fin.';
    expect(text()).toContain(message);
    const callout = el().querySelector('generic-callout');
    expect(callout?.textContent).toContain('No actualizamos el resumen');
    expect(callout?.textContent).toContain('sigue siendo del');
    const invalid = el().querySelector('[aria-invalid="true"]');
    expect(invalid).not.toBeNull();
    const describedBy = invalid?.getAttribute('aria-describedby') ?? '';
    const description = describedBy
      .split(' ')
      .map(id => el().querySelector(`#${id}`)?.textContent ?? '')
      .join(' ');
    expect(description).toContain(message);
  });

  it('filters_periodLongerThan366Days_isRefusedWithItsReason', () => {
    // GIVEN / WHEN
    // 367 days counting both ends: one more than the AI usage answers
    render({ studentId: '', from: '2025-10-26', to: '2026-10-27' });

    // THEN
    expect(text()).toContain(
      'El período puede abarcar hasta 366 días, contando el de inicio y el de fin.',
    );
  });

  it('filters_dateBeingTyped_waitsUntilTheFieldIsLeftToWarn', () => {
    // GIVEN: the kit field leaves the value empty while the date is half written
    render({ studentId: '', from: '', to: TODAY });

    // THEN: nothing is said at every key
    expect(el().querySelector('generic-callout')).toBeNull();

    // WHEN: the person leaves the field
    el()
      .querySelector('generic-date-field input')
      ?.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    fixture.detectChanges();

    // THEN
    expect(el().querySelector('generic-callout')?.textContent).toContain(
      'Revisá las dos fechas: tienen que estar completas y no pasar de hoy.',
    );
  });

  it('filters_dateCompletedAgain_dropsTheWarning', () => {
    // GIVEN: a date was left half written
    render({ studentId: '', from: '', to: TODAY });
    el()
      .querySelector('generic-date-field input')
      ?.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    fixture.detectChanges();

    // WHEN
    render(DEFAULTS);

    // THEN
    expect(el().querySelector('generic-callout')).toBeNull();
  });

  it('filters_studentOfTheLinkNotInTheCohort_saysSoQuietly', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('studentNotFound', true);
    render();

    // THEN
    const callout = el().querySelector('generic-callout');
    expect(callout?.textContent).toContain('El alumno del enlace no está en este curso');
    expect(
      callout?.getAttribute('role') ?? callout?.querySelector('[role]')?.getAttribute('role'),
    ).not.toBe('alert');
  });

  it('filters_cohortNotStartedYet_saysWhenItStartsQuietly', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('upcomingStart', '2026-11-10');
    render();

    // THEN
    const callout = el().querySelector('generic-callout.upcoming-start');
    const date = TestBed.inject(RegionalFormatService).date('2026-11-10', 'UTC');
    expect(callout?.textContent).toContain(`El curso empieza el ${date}.`);
    expect(callout?.textContent).toContain('la matrícula y el equipo ya se ven');
    expect(
      callout?.getAttribute('role') ?? callout?.querySelector('[role]')?.getAttribute('role'),
    ).not.toBe('alert');
  });

  it('filters_cohortAlreadyStarted_saysNothingAboutItsStart', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('upcomingStart', null);
    render();

    // THEN
    expect(el().querySelector('generic-callout')).toBeNull();
    expect(text()).not.toContain('El curso empieza');
  });

  it('filters_reset_emitsTheDefaultsAndIsOffWhileTheyAreShown', () => {
    // GIVEN
    render({ studentId: 'student-1', from: '2026-09-01', to: '2026-09-30' });
    const reset = (): HTMLButtonElement =>
      el().querySelector<HTMLButtonElement>('generic-button.reset button')!;

    // WHEN
    reset().click();

    // THEN
    expect(emitted).toEqual([DEFAULTS]);
    render(DEFAULTS);
    expect(reset().disabled).toBe(true);
  });

  it('filters_resetWithTheDefaultOfTheCohort_emitsItAndIsOffWhileItIsShown', () => {
    // GIVEN: the page gives the default of a cohort that ended in July
    const cohortDefaults = { studentId: '', from: '2026-03-01', to: '2026-07-15' };
    fixture.componentRef.setInput('defaults', cohortDefaults);
    render({ studentId: '', from: '2026-09-01', to: '2026-09-30' });
    const reset = (): HTMLButtonElement =>
      el().querySelector<HTMLButtonElement>('generic-button.reset button')!;

    // WHEN
    reset().click();

    // THEN: the twelve weeks are no longer the default, the period of the cohort is
    expect(emitted).toEqual([cohortDefaults]);
    render(DEFAULTS);
    expect(reset().disabled).toBe(false);
    render(cohortDefaults);
    expect(reset().disabled).toBe(true);
  });

  it('filters_studentChosen_linksToTheirWholeProgress', () => {
    // GIVEN
    fixture.componentRef.setInput(
      'progressLink',
      studentProgressLink('cohort-1', 'student-1', '/courses/cohort-1/dashboard'),
    );

    // WHEN
    render({ ...DEFAULTS, studentId: 'student-1' });

    // THEN
    const link = el().querySelector<HTMLAnchorElement>('a.progress-link');
    expect(link?.textContent).toContain('Ver progreso completo');
    expect(link?.getAttribute('href')).toBe(
      '/courses/cohort-1/students/student-1/progress?returnTo=%2Fcourses%2Fcohort-1%2Fdashboard',
    );
  });

  it('filters_rosterLoading_disablesTheStudentPicker', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('studentsState', 'loading');
    render();

    // THEN
    expect(select().disabled).toBe(true);
    expect(text()).toContain('Cargando alumnos');
  });

  it('filters_rosterFailed_offersARetryAndKeepsTheCohortUsable', () => {
    // GIVEN
    fixture.componentRef.setInput('studentsState', 'error');
    render();

    // WHEN
    el().querySelector<HTMLButtonElement>('generic-callout generic-button button')?.click();

    // THEN
    expect(text()).toContain('No pudimos cargar los alumnos');
    expect(retried).toBe(1);
  });

  it('filters_rosterForbidden_explainsWithoutRetry', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('studentsState', 'error');
    fixture.componentRef.setInput('studentsForbidden', true);
    render();

    // THEN
    expect(text()).toContain('No tenés acceso a la lista de alumnos');
    expect(el().querySelector('generic-callout generic-button')).toBeNull();
  });

  it('filters_applied_isAnnouncedPolitely', () => {
    // GIVEN
    fixture.componentRef.setInput('appliedStudentName', 'Ada Lovelace');
    fixture.componentRef.setInput('applied', { from: '2026-09-01', to: '2026-09-30' });

    // WHEN
    render({ studentId: 'student-1', from: '2026-09-01', to: '2026-09-30' });

    // THEN
    const live = el().querySelector('p.applied-status[aria-live="polite"]');
    expect(live?.textContent).toContain('Ada Lovelace');
    expect(live?.textContent).toContain(
      TestBed.inject(RegionalFormatService).date('2026-09-01', 'UTC'),
    );
  });
});
