import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, ParamMap } from '@angular/router';

import { BehaviorSubject, of, throwError } from 'rxjs';
import { it, vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { RankingRow } from '../../data-access/ranking.models';
import { placeholderAvatar } from '../../data-access/placeholder-avatar';
import { BadgesDataPort } from '../../../roadmap/data-access/badges/badges-data.port';
import { StudentBadge, StudentBadges } from '../../../roadmap/data-access/badges/badges.models';
import { RankingDetailComponent, type StreakInput } from './ranking-detail.component';

interface RankingDetailInternals {
  earnedBadges: () => StudentBadge[];
}

interface BadgesDataPortMock {
  getCatalog: ReturnType<typeof vi.fn>;
  getStudentBadges: ReturnType<typeof vi.fn>;
  create: ReturnType<typeof vi.fn>;
}

interface MockUser {
  id: string;
  email: string;
  firstName: string;
  lastName: string;
  role: string;
}

describe('RankingDetailComponent', () => {
  let fixture: ComponentFixture<RankingDetailComponent>;
  let component: RankingDetailComponent;
  let badgesDataMock: BadgesDataPortMock;
  let currentUserSignal: WritableSignal<MockUser | null>;
  let paramMap$: BehaviorSubject<ParamMap>;

  const COHORT_ID = 'test-cohort-uuid';
  const MOCK_ROW: RankingRow = {
    studentId: 'student-1',
    name: 'Ana',
    lastName: 'García',
    fileNumber: '12345',
    position: 1,
    xpTotal: 1450,
    avatar: placeholderAvatar('student-1'),
    badges: 1,
    lives: 3,
    coins: 120,
    completedExercises: 10,
    lostLives: 0,
    percentile: 95,
    levelProgressPct: null,
    nodeLevel: 10,
    zone: 'none',
    mandatoryPassedPct: 100,
  };

  const MOCK_STUDENT_BADGES: StudentBadges = {
    earned: [
      {
        badgeId: 'b-1',
        code: 'GENERIC_STAR',
        name: 'Super Star',
        description: 'First star',
        type: 'CROSS_CUTTING',
        grantedIn: '2026-10-01',
      },
    ],
    pending: [],
  };

  beforeEach(async () => {
    currentUserSignal = signal<MockUser | null>({
      id: 'student-1',
      email: 'ana@example.com',
      firstName: 'Ana',
      lastName: 'García',
      role: 'STUDENT',
    });

    paramMap$ = new BehaviorSubject<ParamMap>(convertToParamMap({ courseId: COHORT_ID }));

    badgesDataMock = {
      getCatalog: vi.fn(() => of([])),
      getStudentBadges: vi.fn(() => of(MOCK_STUDENT_BADGES)),
      create: vi.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [RankingDetailComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideSpanishI18n(),
        { provide: BadgesDataPort, useValue: badgesDataMock },
        {
          provide: AuthService,
          useValue: {
            currentUser: currentUserSignal,
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            paramMap: paramMap$.asObservable(),
            queryParamMap: of(convertToParamMap({})),
            snapshot: {
              paramMap: convertToParamMap({ courseId: COHORT_ID }),
              queryParamMap: convertToParamMap({}),
            },
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(RankingDetailComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('row', MOCK_ROW);
    fixture.componentRef.setInput('total', 30);
    fixture.detectChanges();
  });

  it('uses the course level progress and omits the bar when unavailable', () => {
    const el = fixture.nativeElement as HTMLElement;
    for (const pct of [20, 0, null]) {
      fixture.componentRef.setInput('row', { ...MOCK_ROW, levelProgressPct: pct });
      fixture.detectChanges();
      const progress = el.querySelector('.rk-detail-xp generic-progress');
      if (pct === null) {
        expect(progress).toBeNull();
      } else {
        expect(progress).not.toBeNull();
        expect(el.textContent).toContain(pct + '%');
      }
    }
  });

  it('shows a cinematic character sheet without initials or unknown resource boxes', () => {
    fixture.componentRef.setInput('cinematic', true);
    fixture.componentRef.setInput('row', { ...MOCK_ROW, lives: null });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.champion-sheet')).not.toBeNull();
    expect(el.querySelector('generic-avatar')).toBeNull();
    expect(el.querySelector('.rk-detail-metrics')).toBeNull();
    expect(el.querySelector('.champion-resources')).toBeNull();
    expect(el.textContent).toContain('Ana García');
    expect(el.querySelector('generic-badge-showcase')).not.toBeNull();
  });

  it.each([16, 21])('shows the official tie for staff at table position %i', displayPosition => {
    currentUserSignal.set({ ...currentUserSignal()!, role: 'teacher' });
    fixture.componentRef.setInput('row', {
      ...MOCK_ROW,
      position: 16,
      displayPosition,
      tiebreak: 'shared',
    });
    fixture.componentRef.setInput('total', 23);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const labels = Array.from(el.querySelectorAll('.rk-detail-position'), p =>
      p.textContent.trim(),
    );
    expect(labels[0].replace(/\s+/g, ' ')).toContain(
      'Posición en la tabla ' + displayPosition + ' / 23',
    );
    expect(labels[1]).toMatch(/Puesto oficial compartido\s+16/);
  });

  it('never fetches another student badge collection in the cinematic sheet', () => {
    badgesDataMock.getStudentBadges.mockClear();
    const { studentId, name, lastName, fileNumber, ...stats } = MOCK_ROW;
    void [studentId, name, lastName, fileNumber];
    fixture.componentRef.setInput('row', { ...stats, pseudonym: 'Alias público', lives: null });
    fixture.componentRef.setInput('cinematic', true);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Alias público');
    expect(el.querySelector('.champion-private')).not.toBeNull();
    expect(el.querySelector('generic-badge-showcase')).toBeNull();
    expect(badgesDataMock.getStudentBadges).not.toHaveBeenCalled();
  });

  it('renders student detail HUD and fetches badges for the logged-in student using courseCohortId and real studentId', () => {
    expect(badgesDataMock.getStudentBadges).toHaveBeenCalledWith(COHORT_ID, 'student-1');

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.textContent).toContain('Ana García');
    expect(compiled.textContent).toContain('Legajo 12345');
    const comp = component as unknown as RankingDetailInternals;
    expect(comp.earnedBadges().length).toBe(1);
    expect(comp.earnedBadges()[0].badgeId).toBe('b-1');
  });

  it('describes incomplete mandatory challenges as progress, not as failed coursework or final status', () => {
    fixture.componentRef.setInput('total', 12);
    fixture.componentRef.setInput('row', {
      ...MOCK_ROW,
      zone: 'none',
      lostLives: 10,
      mandatoryPassed: 8,
      mandatoryTotal: 114,
      mandatoryPassedPct: 7,
    });
    fixture.detectChanges();

    const closing = (fixture.nativeElement as HTMLElement).querySelector('.rk-detail-closing');
    expect(closing?.textContent).toContain('Promoción al cierre');
    expect(closing?.textContent).toContain('No es candidato');
    expect(closing?.textContent).toContain('El puesto general no habilita P90');
    expect(closing?.textContent).not.toContain('Estar en el 10 % superior');
    const conditionCount: number = closing?.querySelectorAll('.rk-detail-checklist li').length ?? 0;
    expect(conditionCount).toBe(2);
    expect(closing?.textContent).toContain('8 de 114 desafíos obligatorios superados (7\u00a0%)');
    expect(closing?.textContent).toContain('pueden estar sin intentar');
    expect(closing?.textContent).toContain('Por completar');
  });

  it('distinguishes meeting the requirements from occupying a P90 place', () => {
    const closing = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector('.rk-detail-closing');
    expect(closing()?.textContent).toContain('fuera del cupo P90');

    fixture.componentRef.setInput('row', { ...MOCK_ROW, zone: 'p90' });
    fixture.detectChanges();
    expect(closing()?.textContent).toContain('ocupa un puesto P90');
    expect(closing()?.textContent).toContain('Candidato a promoción');
  });

  it('marks both configured thresholds as met at their exact limits', () => {
    fixture.componentRef.setInput('rules', { maxLostLives: 1, promotionPct: 50, riskPct: 20 });
    fixture.componentRef.setInput('row', {
      ...MOCK_ROW,
      zone: 'p90',
      rankingState: 'candidate',
      lostLives: 1,
      mandatoryPassed: 1,
      mandatoryTotal: 2,
      mandatoryPassedPct: 50,
    });
    fixture.detectChanges();

    const closing = (fixture.nativeElement as HTMLElement).querySelector('.rk-detail-closing');
    expect(closing?.textContent).toContain('ocupa un puesto P90');
    expect(closing?.textContent).toContain('máximo 1');
    expect(closing?.textContent).toContain('mínimo\u00a050\u00a0%');
    expect(
      [...(closing?.querySelectorAll('.rk-detail-checklist generic-badge') ?? [])].map(badge =>
        badge.textContent?.trim(),
      ),
    ).toEqual(['Cumplido', 'Cumplido']);
  });

  it('renders the streak HUD with the current and best streak handed down by the page, on the own row', () => {
    const ownFixture = TestBed.createComponent(RankingDetailComponent);
    ownFixture.componentRef.setInput('row', MOCK_ROW);
    ownFixture.componentRef.setInput('total', 30);
    ownFixture.componentRef.setInput('streak', {
      loading: false,
      error: false,
      data: { current: 4, max: 9 },
    } satisfies StreakInput);
    ownFixture.detectChanges();

    const compiled = ownFixture.nativeElement as HTMLElement;
    const streak = compiled.querySelector('app-streak generic-streak-flame');

    expect(streak).toBeTruthy();
    expect(streak?.getAttribute('aria-label')).toBe('4 días de racha. Racha máxima: 9 días');
  });

  it('does not render the streak block on another student row: the streak is the student’s own (HU-73)', () => {
    const otherFixture = TestBed.createComponent(RankingDetailComponent);
    otherFixture.componentRef.setInput('row', { ...MOCK_ROW, studentId: 'stu-99' });
    otherFixture.componentRef.setInput('total', 30);
    otherFixture.componentRef.setInput('streak', {
      loading: false,
      error: false,
      data: { current: 4, max: 9 },
    } satisfies StreakInput);
    otherFixture.detectChanges();

    const compiled = otherFixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('.rk-detail-streak')).toBeNull();
    expect(compiled.querySelector('app-streak')).toBeNull();
    expect(compiled.textContent).not.toContain('Racha no disponible');
  });

  it('does not render the streak block for staff, even with a value, since the streak is private to the student', () => {
    currentUserSignal.set({ ...currentUserSignal()!, id: 'prof-1', role: 'teacher' });

    const staffFixture = TestBed.createComponent(RankingDetailComponent);
    staffFixture.componentRef.setInput('row', { ...MOCK_ROW, studentId: 'stu-07' });
    staffFixture.componentRef.setInput('total', 30);
    staffFixture.componentRef.setInput('streak', {
      loading: false,
      error: false,
      data: { current: 4, max: 9 },
    } satisfies StreakInput);
    staffFixture.detectChanges();

    const compiled = staffFixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('.rk-detail-streak')).toBeNull();
    expect(compiled.querySelector('app-streak')).toBeNull();
  });

  it('does not render the streak block on an anonymous row', () => {
    const anonFixture = TestBed.createComponent(RankingDetailComponent);
    anonFixture.componentRef.setInput('row', {
      pseudonym: 'Águila Veloz',
      position: 5,
      xpTotal: 500,
      avatar: null,
      badges: 2,
      lives: null,
      coins: null,
      completedExercises: 4,
      lostLives: null,
      percentile: null,
      nodeLevel: 3,
      zone: 'none',
      mandatoryPassedPct: 50,
    });
    anonFixture.componentRef.setInput('total', 30);
    anonFixture.componentRef.setInput('streak', {
      loading: false,
      error: false,
      data: { current: 4, max: 9 },
    } satisfies StreakInput);
    anonFixture.detectChanges();

    expect(
      (anonFixture.nativeElement as HTMLElement).querySelector('.rk-detail-streak'),
    ).toBeNull();
  });

  it('shows "streak unavailable" on the own row when the page could not read it, instead of a false no-streak', () => {
    const failingFixture = TestBed.createComponent(RankingDetailComponent);
    failingFixture.componentRef.setInput('row', MOCK_ROW);
    failingFixture.componentRef.setInput('total', 30);
    failingFixture.componentRef.setInput('streak', {
      loading: false,
      error: true,
      data: null,
    } satisfies StreakInput);
    failingFixture.detectChanges();

    const compiled = failingFixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('app-streak generic-streak-flame')).toBeNull();
    expect(compiled.textContent).toContain('Racha no disponible');
  });

  it('shows the loading state on the own row while the streak is in flight, before the flame appears', () => {
    const loadingFixture = TestBed.createComponent(RankingDetailComponent);
    loadingFixture.componentRef.setInput('row', MOCK_ROW);
    loadingFixture.componentRef.setInput('total', 30);
    loadingFixture.componentRef.setInput('streak', {
      loading: true,
      error: false,
      data: null,
    } satisfies StreakInput);
    loadingFixture.detectChanges();

    const compiled = loadingFixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('app-streak generic-streak-flame')).toBeNull();
    expect(compiled.textContent).toContain('Cargando racha');

    loadingFixture.componentRef.setInput('streak', {
      loading: false,
      error: false,
      data: { current: 6, max: 10 },
    } satisfies StreakInput);
    loadingFixture.detectChanges();

    expect(compiled.querySelector('app-streak generic-streak-flame')).toBeTruthy();
    expect(compiled.textContent).not.toContain('Cargando racha');
  });

  it('hands the real current streak to the institutional flame, lit and with its days', () => {
    const ownFixture = TestBed.createComponent(RankingDetailComponent);
    ownFixture.componentRef.setInput('row', MOCK_ROW);
    ownFixture.componentRef.setInput('total', 30);
    ownFixture.componentRef.setInput('streak', {
      loading: false,
      error: false,
      data: { current: 4, max: 9 },
    } satisfies StreakInput);
    ownFixture.detectChanges();

    const flame = (ownFixture.nativeElement as HTMLElement).querySelector('generic-streak-flame');

    expect(flame).toBeTruthy();
    expect(flame?.classList.contains('inactive')).toBe(false);
    expect(flame?.textContent).toContain('4');
    expect(flame?.textContent).toContain('días');
  });

  it('shows the best streak as a counter next to the flame, and hides it when there is none', () => {
    const ownFixture = TestBed.createComponent(RankingDetailComponent);
    ownFixture.componentRef.setInput('row', MOCK_ROW);
    ownFixture.componentRef.setInput('total', 30);
    ownFixture.componentRef.setInput('streak', {
      loading: false,
      error: false,
      data: { current: 4, max: 9 },
    } satisfies StreakInput);
    ownFixture.detectChanges();

    // Labelled, so it does not read as the same streak repeated next to the flame.
    expect(
      (ownFixture.nativeElement as HTMLElement)
        .querySelector('app-streak .streak-max')
        ?.textContent?.trim(),
    ).toBe('máx. 9');

    // Own row whose best streak is zero: the flame shows but the counter is omitted.
    const zeroFixture = TestBed.createComponent(RankingDetailComponent);
    zeroFixture.componentRef.setInput('row', MOCK_ROW);
    zeroFixture.componentRef.setInput('total', 30);
    zeroFixture.componentRef.setInput('streak', {
      loading: false,
      error: false,
      data: { current: 0, max: 0 },
    } satisfies StreakInput);
    zeroFixture.detectChanges();

    expect(
      (zeroFixture.nativeElement as HTMLElement).querySelector('app-streak .streak-max'),
    ).toBeNull();
  });

  it('identifies the logged-in student and fetches their badges, and not those of the row of another student (T-14.3)', () => {
    currentUserSignal.set({ ...currentUserSignal()!, id: 'student-logged-in', role: 'student' });
    badgesDataMock.getStudentBadges.mockClear();

    const otherRow: RankingRow = {
      ...MOCK_ROW,
      studentId: 'another-student',
    };

    const newFixture = TestBed.createComponent(RankingDetailComponent);
    newFixture.componentRef.setInput('row', otherRow);
    newFixture.componentRef.setInput('total', 30);
    newFixture.detectChanges();

    expect(badgesDataMock.getStudentBadges).not.toHaveBeenCalled();

    const loggedInRow: RankingRow = {
      ...MOCK_ROW,
      studentId: 'student-logged-in',
    };
    newFixture.componentRef.setInput('row', loggedInRow);
    newFixture.detectChanges();

    expect(badgesDataMock.getStudentBadges).toHaveBeenCalledWith(COHORT_ID, 'student-logged-in');
  });

  it('fetches the badges of the student a teacher opens, by the id of that row', () => {
    currentUserSignal.set({ ...currentUserSignal()!, id: 'prof-1', role: 'teacher' });
    badgesDataMock.getStudentBadges.mockClear();

    const newFixture = TestBed.createComponent(RankingDetailComponent);
    newFixture.componentRef.setInput('row', { ...MOCK_ROW, studentId: 'stu-07' });
    newFixture.componentRef.setInput('total', 30);
    newFixture.detectChanges();

    expect(badgesDataMock.getStudentBadges).toHaveBeenCalledWith(COHORT_ID, 'stu-07');
    expect((newFixture.nativeElement as HTMLElement).textContent).toContain('Insignias obtenidas');
  });

  it('does NOT fetch the badges of another student for a student session (e.g. stu-07)', () => {
    badgesDataMock.getStudentBadges.mockClear();

    const otherRow: RankingRow = {
      ...MOCK_ROW,
      studentId: 'stu-07',
      name: 'Carlos',
      lastName: 'Pérez',
    };

    const newFixture = TestBed.createComponent(RankingDetailComponent);
    newFixture.componentRef.setInput('row', otherRow);
    newFixture.componentRef.setInput('total', 30);
    newFixture.detectChanges();

    expect(badgesDataMock.getStudentBadges).not.toHaveBeenCalled();

    const compiled = newFixture.nativeElement as HTMLElement;
    expect(compiled.textContent).toContain('Carlos Pérez');
    expect(compiled.textContent).toContain(
      'Las insignias de otros alumnos todavía no están disponibles',
    );
    // Audit grid should display '—' instead of asserting 0 badges
    expect(compiled.textContent).toContain('—');
  });

  it('an earned badge says why it was earned, not only when', () => {
    badgesDataMock.getStudentBadges.mockReturnValue(
      of({
        earned: [
          {
            ...MOCK_STUDENT_BADGES.earned[0],
            criterion: 'SECTION_NO_LIVES_LOST',
            grantedIn: '2026-10-12T15:00:00Z',
          },
        ],
        pending: [],
      }),
    );
    fixture.componentRef.setInput('row', { ...fixture.componentInstance.row() });
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Sección completada sin perder vidas · Obtenida el 12/10/2026',
    );
  });

  it('displays GenericEmptyState with retry button when getStudentBadges fails (e.g. 403 or 500)', () => {
    badgesDataMock.getStudentBadges = vi.fn(() =>
      throwError(() => new Error('500 Internal Server Error')),
    );

    const newFixture = TestBed.createComponent(RankingDetailComponent);
    newFixture.componentRef.setInput('row', MOCK_ROW);
    newFixture.componentRef.setInput('total', 30);
    newFixture.detectChanges();

    const compiled = newFixture.nativeElement as HTMLElement;
    expect(compiled.textContent).toContain('Ana García');
    // Error state title rendered in GenericEmptyState
    expect(compiled.textContent).toContain('No se pudieron cargar las insignias');
    expect(compiled.querySelector('generic-empty-state')).toBeTruthy();

    const newComp = newFixture.componentInstance as unknown as RankingDetailInternals;
    expect(newComp.earnedBadges()).toEqual([]);

    // Clicking retry attempts to fetch again
    badgesDataMock.getStudentBadges = vi.fn(() => of(MOCK_STUDENT_BADGES));
    const retryBtn = compiled.querySelector<HTMLButtonElement>('generic-empty-state button');
    expect(retryBtn).toBeTruthy();
    retryBtn?.click();
    newFixture.detectChanges();

    expect(badgesDataMock.getStudentBadges).toHaveBeenCalledWith(COHORT_ID, 'student-1');
  });

  it('displays GenericEmptyState when student has no earned badges', () => {
    badgesDataMock.getStudentBadges = vi.fn(() => of({ earned: [], pending: [] }));

    const newFixture = TestBed.createComponent(RankingDetailComponent);
    newFixture.componentRef.setInput('row', MOCK_ROW);
    newFixture.componentRef.setInput('total', 30);
    newFixture.detectChanges();

    const compiled = newFixture.nativeElement as HTMLElement;
    expect(compiled.textContent).toContain('Todavía no hay insignias obtenidas en este curso');
    expect(compiled.querySelector('generic-empty-state')).toBeTruthy();
  });

  it('displays pending badges as locked in the UI kit showcase, with their criterion', () => {
    badgesDataMock.getStudentBadges = vi.fn(() =>
      of({
        earned: [],
        pending: [
          {
            badgeId: 'p-1',
            code: 'GENERIC_STAR',
            name: 'Hito de XP',
            description: 'Primer hito',
            type: 'CROSS_CUTTING',
            criterion: 'MIN_XP',
            valueCriterion: 500,
          },
        ],
      }),
    );

    const newFixture = TestBed.createComponent(RankingDetailComponent);
    newFixture.componentRef.setInput('row', MOCK_ROW);
    newFixture.componentRef.setInput('total', 30);
    newFixture.detectChanges();

    const compiled = newFixture.nativeElement as HTMLElement;
    expect(compiled.textContent).toContain('Hito de XP');
    expect(compiled.textContent).toContain('XP mínimo acumulado: 500');
    expect(compiled.textContent).toContain('Insignias pendientes');
    // The showcase greys out locked badges and adds a text chip, so it is not conveyed by colour alone.
    expect(compiled.querySelector('generic-badge-showcase .locked')).toBeTruthy();
    expect(compiled.textContent).toContain('Bloqueada');
  });

  it('displays earned badges with their name and translated award date', () => {
    badgesDataMock.getStudentBadges = vi.fn(() =>
      of({
        earned: [
          {
            badgeId: 'e-1',
            code: 'GENERIC_STAR',
            name: 'Super Estrella',
            description: 'Desc',
            type: 'CROSS_CUTTING',
            grantedIn: '2026-10-01T12:00:00Z',
          },
        ],
        pending: [],
      }),
    );

    const newFixture = TestBed.createComponent(RankingDetailComponent);
    newFixture.componentRef.setInput('row', MOCK_ROW);
    newFixture.componentRef.setInput('total', 30);
    newFixture.detectChanges();

    const compiled = newFixture.nativeElement as HTMLElement;
    expect(compiled.textContent).toContain('Super Estrella');
    expect(compiled.textContent).toContain('Obtenida el 01/10/2026');
    expect(compiled.querySelector('generic-badge-showcase .locked')).toBeNull();
  });

  it('reactively updates courseCohortId when route param changes', () => {
    badgesDataMock.getStudentBadges.mockClear();

    paramMap$.next(convertToParamMap({ courseId: 'cohort-next-456' }));
    fixture.detectChanges();

    expect(badgesDataMock.getStudentBadges).toHaveBeenCalledWith('cohort-next-456', 'student-1');
  });

  it('loads badges for the course passed by a ranking nested under the course route', () => {
    badgesDataMock.getStudentBadges.mockClear();
    paramMap$.next(convertToParamMap({}));
    fixture.componentRef.setInput('courseId', 'parent-course-123');
    fixture.detectChanges();

    expect(badgesDataMock.getStudentBadges).toHaveBeenCalledWith('parent-course-123', 'student-1');
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
      'Abrí el ranking desde uno de tus cursos',
    );
  });

  it('does not request badges nor claim "no badges" when the route has no course', () => {
    badgesDataMock.getStudentBadges.mockClear();

    paramMap$.next(convertToParamMap({}));
    fixture.detectChanges();

    expect(badgesDataMock.getStudentBadges).not.toHaveBeenCalled();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Abrí el ranking desde uno de tus cursos');
    expect(text).not.toContain('No se pudieron cargar las insignias');
    expect(text).not.toContain('Todavía no hay insignias obtenidas en este curso');
  });

  it('treats an empty courseId like a missing course', () => {
    badgesDataMock.getStudentBadges.mockClear();

    paramMap$.next(convertToParamMap({ courseId: '' }));
    fixture.detectChanges();

    expect(badgesDataMock.getStudentBadges).not.toHaveBeenCalled();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Abrí el ranking desde uno de tus cursos',
    );
  });

  describe('in SCORE mode (T-45.11)', () => {
    it('shows the average score when it is available', () => {
      fixture.componentRef.setInput('order', 'SCORE');
      fixture.componentRef.setInput('row', { ...MOCK_ROW, avgScore: 92.5 });
      fixture.detectChanges();

      const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
      expect(text).toContain('Promedio de notas');
      expect(text).toContain('92.5');
    });

    it('shows "Sin nota" placeholder when avgScore is null', () => {
      fixture.componentRef.setInput('order', 'SCORE');
      fixture.componentRef.setInput('row', { ...MOCK_ROW, avgScore: null });
      fixture.detectChanges();

      const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
      expect(text).toContain('Promedio de notas');
      expect(text).toContain('Sin nota');
    });

    it('displays score gap in SCORE mode', () => {
      fixture.componentRef.setInput('order', 'SCORE');
      fixture.componentRef.setInput('gap', { kind: 'behind', position: 1, score: 3.5 });
      fixture.detectChanges();

      const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
      expect(text).toContain('3.5 puntos de nota');
    });
  });
});

// Register the locale used by the real regional formatter.
beforeEach(() => registerLocaleData(localeEsAr, 'es-AR'));
