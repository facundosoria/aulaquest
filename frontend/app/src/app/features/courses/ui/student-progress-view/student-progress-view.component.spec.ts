import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { Zone } from '../../../ranking/data-access/ranking.models';
import { CourseGradeStatus } from '../../data-access/cohort-grades.models';
import { ProgressBlockState, StudentProgressView } from '../../data-access/student-progress.view';
import { StudentProgressViewComponent } from './student-progress-view.component';

const readyStates: StudentProgressView['states'] = {
  roadmap: 'ready',
  level: 'ready',
  account: 'ready',
  grade: 'ready',
  attendance: 'ready',
  ranking: 'ready',
};

function buildView(overrides: Partial<StudentProgressView> = {}): StudentProgressView {
  return {
    states: readyStates,
    roadmap: {
      xpTotal: 120,
      currentStreak: 3,
      maxStreak: 7,
      totalNodes: 4,
      completedNodes: 2,
      lockedNodes: 1,
      completionPercent: 50,
    },
    level: {
      level: 2,
      totalXp: 120,
      currentXp: 50,
      levelXp: 100,
      xpToNextLevel: 50,
      maxLevel: false,
      percent: 50,
    },
    account: { coins: 30, lives: 2, maxLives: 3 },
    grade: {
      finalScore: 75,
      status: 'APPROVED',
      approvalThreshold: 60,
      passed: 1,
      failed: 1,
      pending: 1,
      pendingCorrection: 1,
      challenges: [
        {
          challengeId: 'c1',
          title: 'Loops',
          mandatory: true,
          countedScore: 80,
          verdict: 'PASSED',
          status: 'COMPLETED',
          attemptsUsed: 1,
          attemptsLeft: 2,
          pendingCorrection: false,
        },
        {
          challengeId: 'c2',
          title: null,
          mandatory: false,
          countedScore: null,
          verdict: 'FAILED',
          status: 'FAILED',
          attemptsUsed: 1,
          attemptsLeft: 0,
          pendingCorrection: true,
        },
        {
          challengeId: 'c3',
          title: 'Recursion',
          mandatory: true,
          countedScore: 40,
          verdict: 'PENDING',
          status: 'IN_PROGRESS',
          attemptsUsed: 1,
          attemptsLeft: 1,
          pendingCorrection: false,
        },
        {
          challengeId: 'c4',
          title: 'Final',
          mandatory: true,
          countedScore: null,
          verdict: null,
          status: 'NOT_STARTED',
          attemptsUsed: 0,
          attemptsLeft: 3,
          pendingCorrection: false,
        },
      ],
    },
    attendance: {
      percent: 80,
      classesGiven: 10,
      absences: 2,
      flagged: true,
      observation: 'Llega puntual.',
    },
    ranking: {
      position: 2,
      percentile: 90,
      zone: 'p90',
      totalEnrolled: 20,
      xpTotal: 120,
      nodeLevel: 2,
    },
    ...overrides,
  };
}

describe('StudentProgressViewComponent', () => {
  let fixture: ComponentFixture<StudentProgressViewComponent>;

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(element: Element = root()): string {
    return (element.textContent ?? '').replace(/\s+/g, ' ').trim();
  }

  /** The three rows of the coursework card, in order: grade, attendance, ranking. */
  function standingRow(index: number): HTMLElement {
    return root().querySelectorAll<HTMLElement>('.standing > section.standing-row')[index];
  }

  /** Parts of the game card, in order: level, map for a student; level, account, map for staff. */
  function gameParts(): HTMLElement[] {
    return Array.from(root().querySelectorAll<HTMLElement>('.game > .game-part'));
  }

  function gamePart(index: number): HTMLElement {
    return gameParts()[index];
  }

  /** The label and value pairs of the first facts list inside `element`, in order. */
  function facts(element: Element): [string, string][] {
    const list = element.querySelector('dl.facts');
    if (!list) {
      return [];
    }
    return Array.from(list.querySelectorAll(':scope > div.fact')).map(fact => [
      text(fact.querySelector('dt')!),
      text(fact.querySelector('dd')!),
    ]);
  }

  /** The hints of the body of a row, in order. */
  function hints(element: Element): string[] {
    return Array.from(element.querySelectorAll('.row-body > p.hint')).map(hint => text(hint));
  }

  function links(): (string | null)[] {
    return Array.from(root().querySelectorAll('a')).map(link => link.getAttribute('href'));
  }

  function failures(element: Element = root()): NodeListOf<Element> {
    return element.querySelectorAll('generic-callout[tone="danger"]');
  }

  function allStates(state: ProgressBlockState): StudentProgressView['states'] {
    return {
      roadmap: state,
      level: state,
      account: state,
      grade: state,
      attendance: state,
      ranking: state,
    };
  }

  function create(
    view: StudentProgressView,
    options: {
      audience?: 'student' | 'staff';
      weekXp?: number | null;
      awaitingGroup?: boolean;
    } = {},
  ): void {
    fixture = TestBed.createComponent(StudentProgressViewComponent);
    fixture.componentRef.setInput('view', view);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    if (options.audience) {
      fixture.componentRef.setInput('audience', options.audience);
    }
    if (options.weekXp !== undefined) {
      fixture.componentRef.setInput('weekXp', options.weekXp);
    }
    if (options.awaitingGroup !== undefined) {
      fixture.componentRef.setInput('awaitingGroup', options.awaitingGroup);
    }
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [StudentProgressViewComponent],
      providers: [provideRouter([]), provideSpanishI18n()],
    }).compileComponents();
  });

  it('render_forAStudent_titlesThePageOnlyForScreenReaders', () => {
    create(buildView());

    const pageTitle = root().querySelector('#student-progress-heading');
    expect(pageTitle?.textContent).toContain('Mi progreso');
    expect(pageTitle?.classList).toContain('tpi-sr-only');
    expect(root().querySelector('section.student-progress')?.getAttribute('aria-labelledby')).toBe(
      'student-progress-heading',
    );
    // The activity only hosts the chart the page projects.
    const activity = root().querySelector('.activity');
    expect(activity).not.toBeNull();
    expect(activity?.children).toHaveLength(0);
    expect(root().querySelector('generic-stat')).toBeNull();
    expect(root().querySelector('generic-data-list')).toBeNull();
  });

  it('render_ordersTheBlocks_gameThenActivityThenCourseworkThenAgenda', () => {
    create(buildView());

    const blocks = Array.from(root().querySelector('.student-progress')!.children)
      .map(child => {
        if (child.classList.contains('activity')) {
          return 'activity';
        }
        if (child.tagName.toLowerCase() !== 'generic-section-card') {
          return 'other';
        }
        if (child.querySelector('.game')) {
          return 'game';
        }
        return child.querySelector('.standing') ? 'coursework' : 'agenda';
      })
      .filter(block => block !== 'other');
    expect(blocks).toEqual(['game', 'activity', 'coursework']);
  });

  it('render_whenEverySectionIsReady_showsTheGameCard', () => {
    create(buildView());

    const level = gamePart(0);
    expect(text(level)).toContain('Nivel y experiencia');
    expect(text(level)).toContain('Faltan 50 XP para el siguiente nivel.');

    const map = gamePart(1);
    expect(text(map)).toContain('Progreso en el mapa');
    expect(text(map)).toContain('2 de 4 nodos completados');
    expect(text(map)).toContain('1 nodos bloqueados');
    expect(map.querySelector('generic-progress')).not.toBeNull();
  });

  it('render_whenEverySectionIsReady_showsTheCourseworkCardWithOneRowPerSource', () => {
    create(buildView());

    const card = root().querySelector('generic-section-card:has(.standing)');
    expect(text(card!)).toContain('Tu cursada');
    expect(root().querySelectorAll('.standing > section.standing-row')).toHaveLength(3);
    for (const [index, title] of ['Calificación', 'Asistencia', 'Ranking'].entries()) {
      const head = standingRow(index).querySelector('.row-head')!;
      expect(text(head.querySelector('[role="heading"][aria-level="3"]')!)).toBe(title);
    }
  });

  it('gradeRow_whenReady_showsTheStatusAndTheFacts', () => {
    create(buildView());

    const grade = standingRow(0);
    expect(text(grade.querySelector('.row-head generic-badge')!)).toBe('Aprobado');
    expect(facts(grade)).toEqual([
      ['Nota actual', '75%'],
      ['Aprobados', '1'],
      ['Desaprobados', '1'],
      ['Pendientes', '1'],
      ['En corrección', '1'],
    ]);
    expect(hints(grade)).toEqual([]);
  });

  it('gradeRow_whenTheScoreHasDecimals_showsAtMostOneInTheActiveLanguage', () => {
    create(buildView({ grade: { ...buildView().grade!, finalScore: 87.54 } }));

    expect(facts(standingRow(0))[0]).toEqual(['Nota actual', '87,5%']);
  });

  it('gradeRow_whenTheGradeHasNoScoreYet_leavesTheCurrentGradeOut', () => {
    create(
      buildView({ grade: { ...buildView().grade!, finalScore: null, status: 'IN_PROGRESS' } }),
    );

    const grade = standingRow(0);
    expect(text(grade.querySelector('.row-head generic-badge')!)).toBe('En curso');
    expect(facts(grade).map(([label]) => label)).toEqual([
      'Aprobados',
      'Desaprobados',
      'Pendientes',
      'En corrección',
    ]);
    expect(text(grade)).not.toContain('Nota actual');
  });

  it('gradeRow_whenNothingIsPendingCorrection_leavesTheCorrectionOut', () => {
    create(buildView({ grade: { ...buildView().grade!, pendingCorrection: 0 } }));

    expect(facts(standingRow(0)).map(([label]) => label)).toEqual([
      'Nota actual',
      'Aprobados',
      'Desaprobados',
      'Pendientes',
    ]);
  });

  it('gradeRow_whenThereAreNoChallenges_saysSo', () => {
    create(
      buildView({
        grade: {
          finalScore: null,
          status: 'NOT_STARTED',
          approvalThreshold: 60,
          passed: 0,
          failed: 0,
          pending: 0,
          pendingCorrection: 0,
          challenges: [],
        },
      }),
      { audience: 'staff' },
    );

    const grade = standingRow(0);
    expect(text(grade.querySelector('.row-head generic-badge')!)).toBe('Sin empezar');
    expect(facts(grade)).toEqual([]);
    expect(hints(grade)).toEqual(['Todavía no hay desafíos calificados.']);
    expect(grade.querySelector('app-student-grade-challenges')).toBeNull();
  });

  it('attendanceRow_whenReady_showsTheShareTheAbsencesAndTheClasses', () => {
    create(buildView({ attendance: { ...buildView().attendance!, percent: 79.6 } }));

    const attendance = standingRow(1);
    expect(facts(attendance)).toEqual([
      ['Asistencia', '80%'],
      ['Faltas', '2'],
      ['Clases dadas', '10'],
    ]);
    expect(attendance.querySelector('generic-progress')).toBeNull();
    expect(text(attendance.querySelector('generic-callout[tone="warning"]')!)).toBe(
      'Alcanzaste el umbral de faltas del curso.',
    );
  });

  it('attendanceRow_whenThereIsNoPercent_leavesTheShareOut', () => {
    create(
      buildView({
        attendance: {
          percent: null,
          classesGiven: 0,
          absences: 0,
          flagged: false,
          observation: null,
        },
      }),
    );

    const attendance = standingRow(1);
    expect(facts(attendance)).toEqual([
      ['Faltas', '0'],
      ['Clases dadas', '0'],
    ]);
    expect(attendance.querySelector('generic-callout')).toBeNull();
  });

  it('rankingRow_forAStudent_showsOnlyThePlaceAndTheZone', () => {
    create(buildView());

    const ranking = standingRow(2);
    expect(text(ranking.querySelector('.row-head generic-badge')!)).toBe('Top 10%');
    expect(facts(ranking)).toEqual([['Puesto', '2 de 20']]);
    expect(hints(ranking)).toEqual([]);
    expect(text(ranking)).not.toContain('Percentil');
  });

  it.each([1, 5])('rankingRow_forAStudentInPosition%i_writesThePlaceOfTheTotal', position => {
    create(buildView({ ranking: { ...buildView().ranking!, position } }));

    expect(facts(standingRow(2))).toEqual([['Puesto', `${position} de 20`]]);
  });

  it('rankingRow_forStaff_addsThePercentile', () => {
    create(buildView({ ranking: { ...buildView().ranking!, position: 5 } }), {
      audience: 'staff',
    });

    const ranking = standingRow(2);
    expect(facts(ranking)).toEqual([
      ['Puesto', '5 de 20'],
      ['Percentil', '90'],
    ]);
    expect(hints(ranking)).toEqual([]);
  });

  it('rankingRow_whenThereIsNoZone_showsNoBadge', () => {
    create(buildView({ ranking: { ...buildView().ranking!, zone: 'none' } }));

    expect(standingRow(2).querySelector('generic-badge')).toBeNull();
    expect(text(standingRow(2))).not.toContain('Sin zona');
  });

  it('levelFacts_withWeekXp_listTotalWeekAndStreaksInOrder', () => {
    create(buildView(), { weekXp: 40 });

    expect(facts(gamePart(0))).toEqual([
      ['XP total', '120'],
      ['XP esta semana', '40'],
      ['Racha actual', '3 días'],
      ['Mejor racha', '7 días'],
    ]);
  });

  it('levelFacts_withoutWeekXp_leaveTheWeekOut', () => {
    create(buildView());

    expect(facts(gamePart(0))).toEqual([
      ['XP total', '120'],
      ['Racha actual', '3 días'],
      ['Mejor racha', '7 días'],
    ]);
  });

  it('levelFacts_whenWeekXpIsZero_stillListTheWeek', () => {
    create(buildView(), { weekXp: 0 });

    expect(facts(gamePart(0))[1]).toEqual(['XP esta semana', '0']);
  });

  it('levelFacts_whenTheStreakIsOneDay_useTheSingularUnit', () => {
    create(buildView({ roadmap: { ...buildView().roadmap!, currentStreak: 1, maxStreak: 1 } }));

    expect(facts(gamePart(0)).slice(1)).toEqual([
      ['Racha actual', '1 día'],
      ['Mejor racha', '1 día'],
    ]);
  });

  it('levelFacts_whileTheRoadmapIsLoading_leaveTheStreaksOut', () => {
    create(buildView({ states: { ...readyStates, roadmap: 'loading' } }), { weekXp: 40 });

    expect(facts(gamePart(0))).toEqual([
      ['XP total', '120'],
      ['XP esta semana', '40'],
    ]);
  });

  it('levelFacts_whenTheLevelFails_stillShowTheWeekAndTheStreaks', () => {
    create(buildView({ states: { ...readyStates, level: 'error' }, level: null }), { weekXp: 40 });

    const level = gamePart(0);
    expect(failures(level)).toHaveLength(1);
    expect(level.querySelector('generic-xp-bar')).toBeNull();
    expect(facts(level)).toEqual([
      ['XP esta semana', '40'],
      ['Racha actual', '3 días'],
      ['Mejor racha', '7 días'],
    ]);
  });

  it('levelFacts_whenNothingIsKnown_drawNoList', () => {
    create(buildView({ states: { ...readyStates, level: 'empty', roadmap: 'empty' } }));

    expect(gamePart(0).querySelector('dl.facts')).toBeNull();
  });

  it('render_whenEverySectionIsReady_showsTheXpBarWithItsAccessibleName', () => {
    create(buildView());

    const bar = gamePart(0).querySelector('generic-xp-bar');
    expect(bar).not.toBeNull();
    expect(bar?.querySelector('[role="progressbar"]')?.getAttribute('aria-label')).toBe(
      '50 de 100 XP para completar el nivel.',
    );
    expect(text(bar!)).toContain('Nivel 2');
  });

  it('render_forAStudent_linksEachBlockToItsTabInScreenOrder', () => {
    create(buildView());

    expect(links()).toEqual([
      '/roadmap/play/cohort-1',
      '/courses/cohort-1/progress/attempts',
      '/courses/cohort-1/progress/attendance',
      '/courses/cohort-1/progress/attendance/ranking',
    ]);
    for (const link of Array.from(root().querySelectorAll('a'))) {
      expect(link.classList).toContain('tpi-btn');
      expect(link.classList).toContain('tpi-btn-ghost');
      expect(link.classList).toContain('tpi-btn-sm');
      expect(link.classList).not.toContain('tpi-btn-link');
    }
    expect(gamePart(1).querySelector('a')?.textContent).toContain('Abrir el mapa');
    expect(standingRow(0).querySelector('.row-action a')?.textContent).toContain(
      'Ver mis intentos',
    );
    expect(standingRow(1).querySelector('.row-action a')?.textContent).toContain(
      'Ver mi asistencia',
    );
    expect(standingRow(2).querySelector('.row-action a')?.textContent).toContain('Ver ranking');
  });

  it('render_forAStudent_hidesTheAgendaUntilItExistsAndTheStaffOnlyDetails', () => {
    create(buildView());

    expect(text()).not.toContain('Próximos desafíos');
    expect(root().querySelector('div.agenda')).toBeNull();
    expect(gameParts()).toHaveLength(2);
    expect(root().querySelector('.game')?.classList).not.toContain('with-economy');
    expect(root().querySelector('generic-coin-counter')).toBeNull();
    expect(text()).not.toContain('Economía del curso');
    expect(text()).not.toContain('2 de 3 vidas');
    expect(root().querySelector('app-student-grade-challenges')).toBeNull();
    expect(text()).not.toContain('Corregidos (');
    expect(text()).not.toContain('Llega puntual.');
    expect(text()).not.toContain('Loops');
  });

  it('render_forStaff_hidesTheLinksAndTheTitle', () => {
    create(buildView(), { audience: 'staff' });

    expect(links()).toEqual([]);
    expect(root().querySelector('#student-progress-heading')).toBeNull();
    expect(root().querySelector('section.student-progress')?.hasAttribute('aria-labelledby')).toBe(
      false,
    );
    expect(text()).not.toContain('Próximos desafíos');
    expect(text(standingRow(1).querySelector('.row-action')!)).toBe('');
    expect(text(standingRow(2).querySelector('.row-action')!)).toBe('');
  });

  it('render_forStaff_showsTheCoinsAndLivesBetweenTheLevelAndTheMap', () => {
    create(buildView(), { audience: 'staff' });

    expect(gameParts()).toHaveLength(3);
    expect(root().querySelector('.game')?.classList).toContain('with-economy');
    expect(text(gamePart(0))).toContain('Nivel y experiencia');
    const account = gamePart(1);
    expect(text(account)).toContain('Economía del curso');
    expect(account.querySelector('generic-coin-counter')).not.toBeNull();
    expect(text(account)).toContain('2 de 3 vidas');
    expect(account.querySelector('[role="meter"]')?.getAttribute('aria-label')).toBe(
      '2 de 3 vidas',
    );
    expect(text(gamePart(2))).toContain('Progreso en el mapa');
  });

  it('render_forStaff_showsTheGradeChallengesTheObservationAndThirdPersonCopy', () => {
    create(buildView(), { audience: 'staff' });

    const action = standingRow(0).querySelector('.row-action')!;
    expect(action.querySelector('app-student-grade-challenges')).not.toBeNull();
    const buttons = Array.from(action.querySelectorAll('generic-button button')).map(button =>
      text(button),
    );
    expect(buttons).toContain('Corregidos (2)');
    expect(buttons).toContain('Sin corregir (2)');
    expect(text(standingRow(1))).toContain('Llega puntual.');
    expect(text(standingRow(1))).toContain('Alcanzó el umbral de faltas del curso.');
  });

  it('render_whenSectionsAreLoading_showsOneSkeletonPerBlock', () => {
    create(buildView({ states: allStates('loading') }));

    // A student has no economy part: 3 coursework rows + level + map.
    expect(root().querySelectorAll('generic-skeleton')).toHaveLength(5);
    for (const index of [0, 1, 2]) {
      expect(standingRow(index).querySelectorAll('.row-body generic-skeleton')).toHaveLength(1);
    }
    for (const index of [0, 1]) {
      expect(gamePart(index).querySelectorAll('generic-skeleton')).toHaveLength(1);
    }
    expect(root().querySelector('dl.facts')).toBeNull();
    expect(root().querySelector('.row-head generic-badge')).toBeNull();
    // The links to the tabs stay: they do not depend on the reads.
    expect(links()).toEqual([
      '/courses/cohort-1/progress/attempts',
      '/courses/cohort-1/progress/attendance',
      '/courses/cohort-1/progress/attendance/ranking',
    ]);
  });

  it('render_forStaffWhenSectionsAreLoading_alsoShowsTheEconomySkeleton', () => {
    create(buildView({ states: allStates('loading') }), { audience: 'staff' });

    expect(root().querySelectorAll('generic-skeleton')).toHaveLength(6);
    for (const index of [0, 1, 2]) {
      expect(gamePart(index).querySelectorAll('generic-skeleton')).toHaveLength(1);
    }
    expect(root().querySelector('app-student-grade-challenges')).toBeNull();
  });

  it('render_whenSectionsFail_showsOneErrorPerBlockAndEmitsRetry', () => {
    create(buildView({ states: allStates('error') }));
    const retry = vi.fn();
    fixture.componentInstance.retry.subscribe(retry);

    expect(failures()).toHaveLength(5);
    for (const index of [0, 1, 2]) {
      expect(failures(standingRow(index).querySelector('.row-body')!)).toHaveLength(1);
    }
    for (const index of [0, 1]) {
      expect(failures(gamePart(index))).toHaveLength(1);
    }
    expect(text(failures()[0])).toContain('No pudimos cargar esta sección');

    const buttons = root().querySelectorAll<HTMLButtonElement>('generic-button button');
    expect(buttons).toHaveLength(5);
    buttons[0].click();
    buttons[4].click();
    expect(retry).toHaveBeenCalledTimes(2);
  });

  it('render_forStaffWhenSectionsFail_alsoShowsTheEconomyError', () => {
    create(buildView({ states: allStates('error') }), { audience: 'staff' });
    const retry = vi.fn();
    fixture.componentInstance.retry.subscribe(retry);

    expect(failures()).toHaveLength(6);
    // The grade data is still there, but a failed read must not offer its challenges.
    expect(root().querySelector('app-student-grade-challenges')).toBeNull();
    gamePart(1).querySelector<HTMLButtonElement>('generic-button button')!.click();
    expect(retry).toHaveBeenCalledOnce();
  });

  it('render_whenASectionIsRefused_saysItAndOffersNoRetry', () => {
    create(buildView({ states: { ...readyStates, level: 'forbidden' }, level: null }));

    const level = gamePart(0);
    // A 403 is not a failure: it says the reader may not read it, and it offers no retry.
    expect(failures(level)).toHaveLength(0);
    expect(level.querySelector('app-error-state')).not.toBeNull();
    expect(text(level)).toContain('No tenés acceso a esta sección');
    expect(level.querySelector('app-error-state button')).toBeNull();
  });

  it('render_forStaffWhenASectionIsRefused_keepsTheOtherBlocks', () => {
    create(buildView({ states: { ...readyStates, roadmap: 'forbidden' } }), { audience: 'staff' });

    expect(text(gamePart(2))).toContain('No tenés acceso a esta sección');
    // The level still answers, so its bar is on screen.
    expect(gamePart(0).querySelector('generic-xp-bar')).not.toBeNull();
  });

  it('render_whenSectionsAreEmpty_saysSoInEachBlock', () => {
    create(buildView({ states: allStates('empty') }));

    expect(root().querySelector('generic-empty-state')).toBeNull();
    expect(hints(standingRow(0))).toEqual(['Todavía no hay una calificación para este curso.']);
    expect(hints(standingRow(1))).toEqual(['Todavía no hay asistencias registradas.']);
    expect(hints(standingRow(2))).toEqual(['El ranking todavía no está disponible.']);
    expect(text(gamePart(0).querySelector('p.hint')!)).toBe('El nivel todavía no está disponible.');
    expect(text(gamePart(1).querySelector('p.hint')!)).toBe('Todavía no hay progreso en el mapa.');
    expect(text()).not.toContain('La cuenta del curso todavía no está disponible.');
    expect(root().querySelector('dl.facts')).toBeNull();
  });

  it('render_forStaffWhenSectionsAreEmpty_alsoSaysTheAccountIsNotThere', () => {
    create(buildView({ states: allStates('empty') }), { audience: 'staff' });

    expect(text(gamePart(1))).toContain('La cuenta del curso todavía no está disponible.');
  });

  it('render_whenStaffMustPickAGroup_asksForTheGroupInTheMap', () => {
    create(buildView({ states: { ...readyStates, roadmap: 'empty' } }), {
      audience: 'staff',
      awaitingGroup: true,
    });

    expect(text(gamePart(2))).toContain('Elegí un grupo para ver el avance en el mapa.');
    expect(text(gamePart(2))).not.toContain('Todavía no hay progreso en el mapa.');
  });

  it('render_whenOneSectionFails_keepsTheOthers', () => {
    create(buildView({ states: { ...readyStates, account: 'error' }, account: null }), {
      audience: 'staff',
    });

    expect(failures()).toHaveLength(1);
    expect(failures(gamePart(1))).toHaveLength(1);
    expect(gamePart(1).querySelector('generic-coin-counter')).toBeNull();
    expect(gamePart(0).querySelector('generic-xp-bar')).not.toBeNull();
    expect(text(standingRow(2))).toContain('Top 10%');
  });

  it('render_forAStudentWhenOnlyTheAccountFails_showsNoErrorOnThisScreen', () => {
    create(buildView({ states: { ...readyStates, account: 'error' }, account: null }));

    expect(failures()).toHaveLength(0);
    expect(gameParts()).toHaveLength(2);
  });

  it('render_whenLevelIsMax_showsTheMaxBadgeTheTotalXpAndNoXpBar', () => {
    create(
      buildView({
        level: {
          level: 10,
          totalXp: 500,
          currentXp: 0,
          levelXp: 0,
          xpToNextLevel: null,
          maxLevel: true,
          percent: 100,
        },
      }),
    );

    const level = gamePart(0);
    expect(level.querySelector('generic-xp-bar')).toBeNull();
    expect(level.querySelector('generic-badge')?.textContent).toContain('Nivel máximo');
    expect(level.querySelector('.level-max-number')?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
      'Nivel 10',
    );
    expect(facts(level)[0]).toEqual(['XP total', '500']);
    expect(text()).not.toContain('Faltan');
  });

  it('render_whenLevelHasNoNextLevel_showsTheBarButNoHint', () => {
    create(
      buildView({
        level: {
          level: 2,
          totalXp: 120,
          currentXp: 50,
          levelXp: 100,
          xpToNextLevel: null,
          maxLevel: false,
          percent: 50,
        },
      }),
    );

    expect(gamePart(0).querySelector('generic-xp-bar')).not.toBeNull();
    expect(gamePart(0).querySelector('generic-badge')).toBeNull();
    expect(text()).not.toContain('Faltan');
    expect(text()).not.toContain('Nivel máximo');
  });

  it('render_whenRoadmapHasNoCompletion_showsTheCountWithoutAProgressBar', () => {
    create(
      buildView({
        roadmap: {
          xpTotal: 0,
          currentStreak: 0,
          maxStreak: 0,
          totalNodes: 0,
          completedNodes: 0,
          lockedNodes: 0,
          completionPercent: null,
        },
      }),
    );

    expect(gamePart(1).querySelector('generic-progress')).toBeNull();
    expect(text(gamePart(1))).toContain('0 de 0 nodos completados');
    expect(text()).not.toContain('bloqueados');
  });

  it('gradeStatusKey_whenStatusChanges_returnsTheMatchingKey', () => {
    create(buildView());
    const component = fixture.componentInstance as unknown as {
      gradeStatusKey(status: CourseGradeStatus): string;
    };
    expect(component.gradeStatusKey('APPROVED')).toBe(
      'dashboard.studentProgress.grade.statusApproved',
    );
    expect(component.gradeStatusKey('FAILED')).toBe('dashboard.studentProgress.grade.statusFailed');
    expect(component.gradeStatusKey('IN_PROGRESS')).toBe(
      'dashboard.studentProgress.grade.statusInProgress',
    );
    expect(component.gradeStatusKey('NOT_STARTED')).toBe(
      'dashboard.studentProgress.grade.statusNotStarted',
    );
  });

  it('zoneKey_whenZoneChanges_returnsTheMatchingKey', () => {
    create(buildView());
    const component = fixture.componentInstance as unknown as {
      zoneKey(zone: Zone): string;
    };
    expect(component.zoneKey('p90')).toBe('dashboard.studentProgress.ranking.zoneP90');
    expect(component.zoneKey('p10')).toBe('dashboard.studentProgress.ranking.zoneP10');
    expect(component.zoneKey('none')).toBe('dashboard.studentProgress.ranking.zoneNone');
  });
});
