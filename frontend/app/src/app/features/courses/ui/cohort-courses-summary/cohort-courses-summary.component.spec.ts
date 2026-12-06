import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { disclosureStates, disclosureToggle } from '../../../../testing/disclosure.testing';
import { CohortSummary } from '../../data-access/cohort-dashboard.models';
import { CohortCoursesSummaryComponent } from './cohort-courses-summary.component';

const summary = (overrides: Partial<CohortSummary> = {}): CohortSummary => ({
  cohortId: 'cohort-1',
  cohortStatus: 'ACTIVE',
  status: 'OK',
  enrollments: { total: 42, byStatus: { PENDING: 1, VALIDATED: 38, REJECTED: 3 }, withdrawn: 3 },
  invitations: {
    total: 45,
    counts: {},
    expiredCount: 1,
    registrationAlertDays: 7,
    unfinishedAfterAlertDays: 2,
  },
  groups: 3,
  professors: 2,
  attendance: { status: 'OK', classesGiven: 12, averagePercent: 81.5, flaggedStudents: 4 },
  generatedAt: '2026-10-22T23:00:00Z',
  period: null,
  ...overrides,
});

const PERIOD = { from: '2026-08-03', to: '2026-10-25' };

describe('CohortCoursesSummaryComponent', () => {
  let fixture: ComponentFixture<CohortCoursesSummaryComponent>;

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  /** Text of the stat whose label is `label`, whatever order the kit prints label and value. */
  const statNamed = (label: string): string =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('generic-stat'))
      .map(stat => (stat.textContent ?? '').replace(/\s+/g, ' ').trim())
      .find(content => content.includes(label)) ?? '';

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortCoursesSummaryComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(CohortCoursesSummaryComponent);
  });

  function show(inputs: {
    state: 'loading' | 'error' | 'ready';
    summary?: CohortSummary;
    forbidden?: boolean;
  }): void {
    fixture.componentRef.setInput('state', inputs.state);
    fixture.componentRef.setInput('summary', inputs.summary);
    fixture.componentRef.setInput('forbidden', inputs.forbidden ?? false);
    fixture.detectChanges();
  }

  /** Text of each section, in order: enrollment, then attendance. */
  const sectionTexts = (): string[] =>
    Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('app-cohort-summary-section'),
    ).map(section => (section.textContent ?? '').replace(/\s+/g, ' ').trim());

  /** The line under the title of each section, in order: enrollment, then attendance. */
  const summaryLines = (): string[] =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('.tpi-disc-sum')).map(line =>
      (line.textContent ?? '').trim(),
    );

  it('loading_keepsBothSectionsClosedWithSkeletonsAnAnnouncedStatusAndNoNumbers', () => {
    // GIVEN / WHEN
    show({ state: 'loading' });

    // THEN
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('generic-disclosure h2').length).toBe(2);
    expect(summaryLines()).toEqual(['Cargando…', 'Cargando…']);
    expect(el.querySelectorAll('generic-skeleton').length).toBeGreaterThan(0);
    expect(el.querySelector('[role="status"]')?.textContent).toContain('Cargando el resumen');
    expect(el.querySelector('generic-stat')).toBeNull();
  });

  it('ready_showsTwoClosedSectionsWhoseSummaryLineCarriesTheHeadlineNumbers', () => {
    // GIVEN / WHEN
    show({ state: 'ready', summary: summary() });

    // THEN
    const el = fixture.nativeElement as HTMLElement;
    const titles = Array.from(el.querySelectorAll('generic-disclosure h2')).map(h =>
      (h.querySelector('.title-text')?.textContent ?? '').trim(),
    );
    expect(titles).toEqual(['Matrícula', 'Asistencia']);
    expect(disclosureStates(el)).toEqual([false, false]);
    expect(summaryLines()).toEqual([
      'Validadas: 38 · Pendientes: 1 · Bajas: 3',
      'Promedio: 81,5% · Clases dadas: 12',
    ]);
  });

  it('ready_eachSectionOpensOnItsOwnWithoutClosingTheOther', async () => {
    // GIVEN
    show({ state: 'ready', summary: summary() });
    const el = fixture.nativeElement as HTMLElement;
    const toggles = Array.from(el.querySelectorAll<HTMLElement>('generic-disclosure'));

    // WHEN
    disclosureToggle(toggles[0])!.click();
    await fixture.whenStable();
    fixture.detectChanges();
    disclosureToggle(toggles[1])!.click();
    await fixture.whenStable();
    fixture.detectChanges();

    // THEN
    expect(disclosureStates(el)).toEqual([true, true]);
  });

  it('ready_hiddenAverage_neverWritesZeroInTheSummaryLine', () => {
    // GIVEN
    const hidden = summary({
      attendance: {
        status: 'INSUFFICIENT_SAMPLE',
        classesGiven: 12,
        averagePercent: null,
        flaggedStudents: 4,
      },
    });

    // WHEN
    show({ state: 'ready', summary: hidden });

    // THEN
    expect(summaryLines()[1]).toBe('Promedio: No disponible · Clases dadas: 12');
  });

  it('ready_showsEveryEnrollmentCountAndKeepsTheWithdrawalsApart', () => {
    // GIVEN / WHEN
    show({ state: 'ready', summary: summary() });

    // THEN
    expect(statNamed('Inscripciones validadas')).toContain('38');
    expect(statNamed('Pendientes')).toContain('1');
    expect(statNamed('Rechazadas')).toContain('3');
    expect(statNamed('Bajas')).toContain('3');
    expect(statNamed('Invitaciones sin completar fuera de plazo')).toContain('2');
    expect(statNamed('Personas del equipo asignadas')).toContain('2');
    expect(text()).toContain('Días de aviso del curso: 7');
  });

  it('ready_attendanceAverage_isShownAsAPercentOfTheBackendValue', () => {
    // GIVEN / WHEN
    show({ state: 'ready', summary: summary() });

    // THEN
    expect(text()).toContain('81,5');
    expect(text()).toContain('Clases dadas');
    expect(text()).toContain('Alumnos marcados por asistencia');
  });

  it('ready_insufficientSample_explainsTheHiddenAverageAndKeepsTheOtherNumbers', () => {
    // GIVEN
    const hidden = summary({
      attendance: {
        status: 'INSUFFICIENT_SAMPLE',
        classesGiven: 12,
        averagePercent: null,
        flaggedStudents: 4,
      },
    });

    // WHEN
    show({ state: 'ready', summary: hidden });

    // THEN
    expect(text()).toContain('No disponible');
    expect(text()).toContain('Promedio no disponible por la regla de muestra mínima.');
    expect(text()).not.toContain('0,0');
    expect(text()).toContain('Clases dadas');
    expect(text()).toContain('Inscripciones validadas');
  });

  it('ready_noClasses_saysSoInsteadOfShowingZeroPercent', () => {
    // GIVEN
    const noClasses = summary({
      attendance: { status: 'NO_DATA', classesGiven: 0, averagePercent: null, flaggedStudents: 0 },
    });

    // WHEN
    show({ state: 'ready', summary: noClasses });

    // THEN
    expect(text()).toContain('Todavía no se dieron clases.');
    expect(text()).not.toMatch(/0\s?%/);
  });

  it('ready_noClassesInThePeriod_saysSoInsteadOfNoClassesYet', () => {
    // GIVEN: Courses counted only the classes of the period and there were none
    const noClasses = summary({
      period: PERIOD,
      attendance: { status: 'NO_DATA', classesGiven: 0, averagePercent: null, flaggedStudents: 0 },
    });

    // WHEN
    show({ state: 'ready', summary: noClasses });

    // THEN
    expect(text()).toContain('No hubo clases en el período.');
    expect(text()).not.toContain('Todavía no se dieron clases.');
  });

  it('ready_emptyCohort_showsRealZerosWithAnExplanation', () => {
    // GIVEN
    const empty = summary({
      status: 'NO_DATA',
      enrollments: { total: 0, byStatus: { PENDING: 0, VALIDATED: 0, REJECTED: 0 }, withdrawn: 0 },
      invitations: {
        total: 0,
        counts: {},
        expiredCount: 0,
        registrationAlertDays: null,
        unfinishedAfterAlertDays: 0,
      },
    });

    // WHEN
    show({ state: 'ready', summary: empty });

    // THEN
    expect(text()).toContain('Todavía no hay inscripciones, bajas ni invitaciones en este curso.');
    expect(text()).toContain('Inscripciones validadas');
    expect(text()).toContain('El curso no tiene un plazo de aviso configurado.');
  });

  it('ready_withPeriod_attendanceSaysItOnlyCountsTheClassesOfThatPeriod', () => {
    // GIVEN / WHEN: Courses answered with the period it applied
    show({ state: 'ready', summary: summary({ period: PERIOD }) });

    // THEN
    const [, attendance] = sectionTexts();
    expect(attendance).toContain('Cuenta solo las clases del 03/08/2026 al 25/10/2026.');
    expect(attendance).not.toContain('Cuenta todas las clases');
  });

  it('ready_withoutPeriod_attendanceSaysItCountsEveryClass', () => {
    // GIVEN / WHEN: Courses answered the cumulative totals
    show({ state: 'ready', summary: summary({ period: null }) });

    // THEN: the screen tells what Courses applied, not what was asked
    const [, attendance] = sectionTexts();
    expect(attendance).toContain('Cuenta todas las clases del curso, sin período.');
    expect(attendance).not.toContain('Cuenta solo las clases del');
  });

  it('ready_enrollmentSaysItsFiguresAreCurrentWhateverThePeriod', () => {
    // GIVEN / WHEN
    show({ state: 'ready', summary: summary({ period: PERIOD }) });

    // THEN
    const [enrollment] = sectionTexts();
    expect(enrollment).toContain('Cifras del momento: no dependen del período.');
  });

  it('error_offersARetryThatAsksThePageToReadAgain', () => {
    // GIVEN
    show({ state: 'error' });
    let retries = 0;
    fixture.componentInstance.retry.subscribe(() => retries++);

    // WHEN
    const retry = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'app-error-state button',
    );
    retry?.click();

    // THEN: one error in the place of both sections, on screen and not behind a closed section
    expect(text()).toContain('No pudimos cargar el resumen');
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-disclosure')).toBeNull();
    expect(retries).toBe(1);
  });

  it('error_forbidden_saysItAndOffersNoRetry', () => {
    // GIVEN / WHEN
    show({ state: 'error', forbidden: true });

    // THEN
    expect(text()).toContain('No tenés acceso a este resumen');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-error-state button'),
    ).toBeNull();
  });
});
