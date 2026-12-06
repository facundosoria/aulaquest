import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { disclosureToggle, isDisclosureOpen } from '../../../../testing/disclosure.testing';
import { CohortCommunityStats } from '../../data-access/cohort-community-stats.models';
import { CohortCommunitySummaryComponent } from './cohort-community-summary.component';

const stats = (overrides: Partial<CohortCommunityStats> = {}): CohortCommunityStats => ({
  cohortId: 'cohort-1',
  status: 'OK',
  generatedAt: '2026-10-26T12:00:00Z',
  posts: 42,
  questionsUnanswered: 5,
  answersValidatedByTeacher: 12,
  openReports: 1,
  activeParticipants7d: 17,
  medianFirstResponseSeconds: 5400,
  questionsResolvedPct: 62.5,
  ...overrides,
});

const NO_DATA = stats({
  status: 'NO_DATA',
  posts: null,
  questionsUnanswered: null,
  answersValidatedByTeacher: null,
  openReports: null,
  activeParticipants7d: null,
  medianFirstResponseSeconds: null,
  questionsResolvedPct: null,
});

describe('CohortCommunitySummaryComponent', () => {
  let fixture: ComponentFixture<CohortCommunitySummaryComponent>;

  const el = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => el().textContent ?? '';

  /** Text of the stat whose label is `label`, whatever order the kit prints label and value. */
  const statNamed = (label: string): string =>
    Array.from(el().querySelectorAll('generic-stat'))
      .map(stat => (stat.textContent ?? '').replace(/\s+/g, ' ').trim())
      .find(content => content.includes(label)) ?? '';

  /** The line under the title of the section while it is closed. */
  const summaryLine = (): string => (el().querySelector('.tpi-disc-sum')?.textContent ?? '').trim();

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortCommunitySummaryComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }).compileComponents();

    fixture = TestBed.createComponent(CohortCommunitySummaryComponent);
  });

  function show(inputs: {
    state: 'loading' | 'error' | 'ready';
    stats?: CohortCommunityStats;
    forbidden?: boolean;
    notProvisioned?: boolean;
  }): void {
    fixture.componentRef.setInput('state', inputs.state);
    fixture.componentRef.setInput('stats', inputs.stats);
    fixture.componentRef.setInput('forbidden', inputs.forbidden ?? false);
    fixture.componentRef.setInput('notProvisioned', inputs.notProvisioned ?? false);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();
  }

  it('loading_keepsTheTitleShowsSkeletonsAndAnnouncesTheState', () => {
    // GIVEN / WHEN
    show({ state: 'loading' });

    // THEN
    expect(el().querySelector('h2 .title-text')?.textContent).toContain('Comunidad');
    expect(el().querySelector('generic-disclosure generic-icon')).not.toBeNull();
    expect(summaryLine()).toBe('Cargando…');
    expect(el().querySelectorAll('generic-skeleton').length).toBe(7);
    expect(el().querySelector('[role="status"]')?.textContent).toContain(
      'Cargando la actividad de la comunidad',
    );
    expect(el().querySelector('generic-stat')).toBeNull();
  });

  it('ready_startsClosedWithPostsAndUnansweredInItsSummaryLine', async () => {
    // GIVEN
    show({ state: 'ready', stats: stats() });
    expect(isDisclosureOpen(el())).toBe(false);
    expect(summaryLine()).toBe('Publicaciones: 42 · Preguntas sin responder: 5');

    // WHEN
    disclosureToggle(el())!.click();
    await fixture.whenStable();
    fixture.detectChanges();

    // THEN
    expect(isDisclosureOpen(el())).toBe(true);
  });

  it('ready_ok_showsEveryNumberAsCommunitySentItAndTheMedianAsADuration', () => {
    // GIVEN / WHEN
    show({ state: 'ready', stats: stats() });

    // THEN
    expect(statNamed('Publicaciones')).toContain('42');
    expect(statNamed('Preguntas sin responder')).toContain('5');
    expect(statNamed('Respuestas validadas por docentes')).toContain('12');
    expect(statNamed('Reportes abiertos')).toContain('1');
    expect(statNamed('Participantes activos (7 días)')).toContain('17');
    expect(statNamed('Primera respuesta (mediana)')).toContain('2 h');
    expect(statNamed('Preguntas resueltas')).toContain('62,5');
    expect(statNamed('Preguntas resueltas')).toContain('Con una respuesta aceptada.');
    expect(text()).toContain('Datos de Comunidad al');
    expect(text()).not.toContain('No disponible');
  });

  it('ready_resolvedRateNextToTheUnansweredQuestions', () => {
    // GIVEN / WHEN
    show({ state: 'ready', stats: stats() });

    // THEN
    const labels = Array.from(el().querySelectorAll('generic-stat')).map(stat =>
      (stat.textContent ?? '').replace(/\s+/g, ' ').trim(),
    );
    const unanswered = labels.findIndex(label => label.includes('Preguntas sin responder'));
    expect(labels[unanswered + 1]).toContain('Preguntas resueltas');
  });

  it('ready_noQuestionsYet_saysTheRateIsNotAvailableAndWhy', () => {
    // GIVEN / WHEN: Community sends null when the cohort has no question
    show({ state: 'ready', stats: stats({ questionsResolvedPct: null }) });

    // THEN: never 0 %
    expect(statNamed('Preguntas resueltas')).toContain('No disponible');
    expect(statNamed('Preguntas resueltas')).toContain('Todavía no hay preguntas.');
    expect(statNamed('Preguntas resueltas')).not.toMatch(/\b0\b/);
  });

  it('ready_rateNotReported_saysTheServiceDidNotReportIt', () => {
    // GIVEN / WHEN: a Community before #238 does not send it
    show({ state: 'ready', stats: stats({ questionsResolvedPct: undefined }) });

    // THEN
    expect(statNamed('Preguntas resueltas')).toContain('No disponible');
    expect(statNamed('Preguntas resueltas')).toContain('El servicio no informó este dato.');
  });

  it('ready_realZeroRate_isDrawnAsZero', () => {
    // GIVEN / WHEN: there are questions and none has an accepted answer
    show({ state: 'ready', stats: stats({ questionsResolvedPct: 0 }) });

    // THEN
    expect(statNamed('Preguntas resueltas')).toMatch(/\b0\s?%/);
    expect(statNamed('Preguntas resueltas')).not.toContain('No disponible');
  });

  it('ready_insufficientSample_keepsTheRateWhileTheMedianIsHidden', () => {
    // GIVEN / WHEN
    show({
      state: 'ready',
      stats: stats({ status: 'INSUFFICIENT_SAMPLE', medianFirstResponseSeconds: null }),
    });

    // THEN
    expect(statNamed('Preguntas resueltas')).toContain('62,5');
    expect(statNamed('Primera respuesta (mediana)')).toContain('No disponible');
  });

  it('ready_noData_doesNotSayTheFiguresAreCurrentWhenThereAreNone', () => {
    // GIVEN / WHEN
    show({ state: 'ready', stats: NO_DATA });

    // THEN
    expect(text()).toContain('Todavía no hay publicaciones en la comunidad.');
    expect(text()).not.toContain('Cifras del momento');
  });

  it('ready_saysItsFiguresDoNotDependOnThePeriod', () => {
    // GIVEN / WHEN
    show({ state: 'ready', stats: stats() });

    // THEN
    expect(text()).toContain('Cifras del momento: no dependen del período.');
  });

  it('ready_ok_linksToTheCommunityOfTheCohort', () => {
    // GIVEN / WHEN
    show({ state: 'ready', stats: stats() });

    // THEN
    const link = el().querySelector<HTMLAnchorElement>('a[href]');
    expect(link?.getAttribute('href')).toBe('/courses/cohort-1/community');
    expect(link?.textContent).toContain('Ir a la comunidad');
  });

  it('ready_insideAnOrganization_linksToTheCommunityWithinTheSameOrganization', async () => {
    // GIVEN
    const router = TestBed.inject(Router);
    router.resetConfig([{ path: '**', children: [] }]);
    await router.navigateByUrl('/o/acme/courses/cohort-1/dashboard');

    // WHEN
    show({ state: 'ready', stats: stats() });

    // THEN
    const link = el().querySelector<HTMLAnchorElement>('a[href]');
    expect(link?.getAttribute('href')).toBe('/o/acme/courses/cohort-1/community');
  });

  it('ready_realZeros_areDrawnAsZeroNotAsMissing', () => {
    // GIVEN / WHEN
    show({
      state: 'ready',
      stats: stats({ questionsUnanswered: 0, openReports: 0, medianFirstResponseSeconds: 0 }),
    });

    // THEN
    expect(statNamed('Preguntas sin responder')).toMatch(/\b0\b/);
    expect(statNamed('Reportes abiertos')).toMatch(/\b0\b/);
    expect(statNamed('Primera respuesta (mediana)')).toContain('0 s');
    expect(text()).not.toContain('No disponible');
  });

  it('ready_noData_saysThereAreNoPostsAndDrawsNoZero', () => {
    // GIVEN / WHEN
    show({ state: 'ready', stats: NO_DATA });

    // THEN
    expect(summaryLine()).toBe('Todavía no hay publicaciones');
    expect(text()).toContain('Todavía no hay publicaciones en la comunidad.');
    expect(el().querySelector('generic-stat')).toBeNull();
    expect(text()).not.toMatch(/\b0\b/);
  });

  it('ready_insufficientSample_showsTheCountsAndExplainsTheHiddenMedian', () => {
    // GIVEN / WHEN
    show({
      state: 'ready',
      stats: stats({ status: 'INSUFFICIENT_SAMPLE', medianFirstResponseSeconds: null }),
    });

    // THEN
    expect(statNamed('Publicaciones')).toContain('42');
    expect(statNamed('Primera respuesta (mediana)')).toContain('No disponible');
    expect(statNamed('Primera respuesta (mediana)')).toContain(
      'Se oculta porque todavía hay pocas respuestas.',
    );
  });

  it('ready_okWithoutMedian_saysNoQuestionWasAnsweredYet', () => {
    // GIVEN / WHEN: there are posts, but no question has an answer yet
    show({ state: 'ready', stats: stats({ medianFirstResponseSeconds: null }) });

    // THEN
    expect(statNamed('Primera respuesta (mediana)')).toContain('No disponible');
    expect(statNamed('Primera respuesta (mediana)')).toContain(
      'Todavía no hay preguntas respondidas.',
    );
    expect(statNamed('Primera respuesta (mediana)')).not.toContain('El servicio no informó');
    expect(statNamed('Publicaciones')).toContain('42');
  });

  it('ready_okButOneNumberMissing_saysNotAvailableNeverZero', () => {
    // GIVEN / WHEN
    show({ state: 'ready', stats: stats({ openReports: null }) });

    // THEN
    expect(statNamed('Reportes abiertos')).toContain('No disponible');
    expect(statNamed('Reportes abiertos')).toContain('El servicio no informó este dato.');
    expect(statNamed('Reportes abiertos')).not.toMatch(/\b0\b/);
  });

  it('error_offersARetryThatAsksThePageToReadAgain', () => {
    // GIVEN
    show({ state: 'error' });
    let retries = 0;
    fixture.componentInstance.retry.subscribe(() => retries++);

    // WHEN
    el().querySelector<HTMLButtonElement>('app-error-state button')?.click();

    // THEN
    expect(text()).toContain('No pudimos cargar la actividad de la comunidad');
    expect(el().querySelector('generic-disclosure')).toBeNull();
    expect(retries).toBe(1);
  });

  it('error_forbidden_saysItAndOffersNoRetry', () => {
    // GIVEN / WHEN
    show({ state: 'error', forbidden: true });

    // THEN
    expect(text()).toContain('No tenés acceso a la actividad de la comunidad');
    expect(el().querySelector('app-error-state button')).toBeNull();
  });

  it('notProvisioned_isANeutralNoticeNotAnErrorAndOffersNoRetry', () => {
    // GIVEN / WHEN
    show({ state: 'error', notProvisioned: true });

    // THEN
    expect(el().querySelector('app-error-state')).toBeNull();
    expect(el().querySelector('[role="alert"]')).toBeNull();
    expect(summaryLine()).toBe('Todavía no está activa');
    expect(el().querySelector('generic-callout')?.textContent).toContain(
      'La comunidad de este curso todavía no está activa',
    );
    expect(el().querySelector('generic-stat')).toBeNull();
    expect(el().querySelector('a[href]')).toBeNull();
  });
});
