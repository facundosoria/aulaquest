import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import {
  ApplicationRef,
  ChangeDetectionStrategy,
  Component,
  type Provider,
  signal,
  type WritableSignal,
} from '@angular/core';
import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { By } from '@angular/platform-browser';
import {
  ActivatedRoute,
  convertToParamMap,
  type Navigation,
  provideRouter,
  Router,
  RouterOutlet,
} from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { BehaviorSubject, Observable, of, ReplaySubject, Subject, throwError } from 'rxjs';
import { GenericPagination } from '@2026-p4-fe/ui';
import { afterEach, beforeEach, describe, expect, it, type Mock, vi } from 'vitest';

import { SystemSettingsService } from '../../../../core/config/system-settings';
import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { AuthService } from '../../../../core/auth/auth.service';
import { HttpGenericService, SKIP_ERROR_TOAST } from '../../../../core/http';
import { I18nPort, type I18nParams } from '../../../../core/i18n';
import {
  FakeI18nPort,
  provideSpanishI18n,
  spanishSubset,
} from '../../../../core/i18n/i18n-testing';
import { BadgesDataPort } from '../../../roadmap/data-access/badges/badges-data.port';
import { EVENT_BURST_MS } from '../../../roadmap/data-access/recovery/event-burst';
import {
  RecoveryEventsService,
  type RecoveryStreamEvent,
} from '../../../roadmap/data-access/recovery/recovery-events.service';
import { RoadmapDataPort } from '../../../roadmap/data-access/roadmap/roadmap-data.port';
import { fakeHttpResource } from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { RankingDataPort, RankingLoadError } from '../../data-access/ranking-data.port';
import { ARCHIPELAGO_RANKING_NAVIGATION } from '../../data-access/ranking-view-preference';
import type {
  RankingAnonRow,
  RankingGroupMembers,
  RankingRow,
  StaffRankingView,
  StudentRankingView,
} from '../../data-access/ranking.models';
import { anonymousAlias } from '../../domain/anonymous-alias';
import { ExportService } from '../../../../core/services/export.service';
import { exportFileName, RankingPageComponent } from './ranking-page.component';
import { RankingPodium3dComponent } from '../../ui/ranking-podium-3d/ranking-podium-3d.component';

@Component({
  imports: [RouterOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (courseLoaded()) {
      <router-outlet />
    }
  `,
})
class DelayedCourseLayout {
  readonly courseLoaded = signal(false);
}

const QUIET_MY_COURSES = {
  provide: HttpGenericService,
  useValue: {
    // Throws on value() while in error, like the real httpResource; the capabilities service reads
    // status().
    resource: (): object => ({ ...fakeHttpResource(undefined), status: signal('idle') }),
  },
};

/** A no-op progress read: the page injects `RoadmapDataPort` for the streak (T-73.3). */
const ROADMAP_DATA_STUB = {
  provide: RoadmapDataPort,
  useValue: {
    getProgress: (): Observable<{ currentStreak: number; maxStreak: number }> =>
      of({ currentStreak: 0, maxStreak: 0 }),
  },
};

/** The ranking of one course, as `/courses/:cohortId/ranking` opens it. */
const IN_COURSE = [
  {
    provide: ActivatedRoute,
    useValue: {
      parent: { paramMap: of(convertToParamMap({ cohortId: 'c-1' })) },
      queryParamMap: of(convertToParamMap({})),
    },
  },
  QUIET_MY_COURSES,
  ROADMAP_DATA_STUB,
];

/** Visible label of a column header, without the decorative sort icon of its sort button. */
function headerLabel(th: Element): string {
  const copy = th.cloneNode(true) as Element;
  copy.querySelectorAll('.sort-icon').forEach(icon => icon.remove());
  return copy.textContent?.trim() ?? '';
}

function row(position: number, over: Partial<RankingRow> = {}): RankingRow {
  return {
    studentId: `s${position}`,
    position,
    name: 'Ana',
    lastName: `N${position}`,
    fileNumber: '1',
    avatar: {} as RankingRow['avatar'],
    xpTotal: 1000 - position,
    levelProgressPct: null,
    nodeLevel: 2,
    percentile: 50,
    zone: 'none',
    badges: 0,
    lives: 3,
    coins: 0,
    lostLives: 0,
    completedExercises: 0,
    mandatoryPassedPct: 100,
    ...over,
  };
}

/** Role of the signed-in user: the 3D scene is only for students. */
let signedInRole: string | null = null;

/** The fixture of the last student view built by `student()`, to reach the kit pager. */
let studentFixture: ComponentFixture<RankingPageComponent>;

/** The kit pager of a fixture. Its page-size picker is a generic-select since kit 0.19. */
function pagerOf(fixture: ComponentFixture<RankingPageComponent>): {
  pager: GenericPagination;
  pick(size: number): void;
} {
  const debug = fixture.debugElement.query(By.directive(GenericPagination));
  return {
    pager: debug.componentInstance as GenericPagination,
    pick: size => (debug.componentInstance as GenericPagination).pickPageSize(String(size)),
  };
}
beforeEach(() => (signedInRole = null));
const signedIn = (): Provider[] => {
  return signedInRole
    ? [
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 'u', role: signedInRole, name: 'A', lastName: 'B' }),
          },
        },
      ]
    : [];
};

function mockArchipelagoNavigation(): void {
  vi.spyOn(TestBed.inject(Router), 'currentNavigation').mockReturnValue({
    extras: { info: ARCHIPELAGO_RANKING_NAVIGATION },
  } as Navigation);
}

function create(view: StaffRankingView | null, fromArchipelago = false): HTMLElement {
  TestBed.configureTestingModule({
    imports: [RankingPageComponent],
    providers: [
      provideSystemSettingsTesting(),
      provideRouter([]),
      provideSpanishI18n(),
      IN_COURSE,
      ...signedIn(),
      {
        provide: RankingDataPort,
        useValue: { getRanking: (): Observable<StaffRankingView | null> => of(view) },
      },
    ],
  });
  if (fromArchipelago) mockArchipelagoNavigation();
  const fixture = TestBed.createComponent(RankingPageComponent);
  fixture.detectChanges();
  return fixture.nativeElement as HTMLElement;
}

function staffOf(n: number): StaffRankingView {
  return {
    role: 'TEACHER',
    rows: Array.from({ length: n }, (_, i) => row(i + 1)),
    cutoffs: null,
    totalEnrolled: n,
  };
}

/** Real Spanish texts tagged with the active language, to see a text translated again. */
class TaggedI18n extends FakeI18nPort {
  constructor() {
    super(spanishSubset('ranking'));
  }

  override t(key: string, params?: I18nParams): string {
    return `[${this.lang()}] ${super.t(key, params)}`;
  }
}

/** The page after the ranking request failed with `error`. */
function fail(error: unknown): HTMLElement {
  TestBed.configureTestingModule({
    imports: [RankingPageComponent],
    providers: [
      provideSystemSettingsTesting(),
      provideRouter([]),
      provideSpanishI18n(),
      IN_COURSE,
      {
        provide: RankingDataPort,
        useValue: { getRanking: (): Observable<never> => throwError(() => error) },
      },
    ],
  });
  const fixture = TestBed.createComponent(RankingPageComponent);
  fixture.detectChanges();
  return fixture.nativeElement as HTMLElement;
}

/** Protected members the specs need to drive. */
function internals(c: RankingPageComponent): {
  page: WritableSignal<number>;
  retry(): void;
  goToMe(): void;
  selectedGroup(): string;
  selectOptions(): { value: string; label: string }[];
  onGroupChange(value: string): void;
  onSearchChange(q: string): void;
  loading(): boolean;
  view(): StaffRankingView | null | undefined;
  groupOptions(): { id: string; name: string }[];
  podiumRows: RankingPageComponent['podiumRows'];
  podiumCutoffs: RankingPageComponent['podiumCutoffs'];
  studentRows: RankingPageComponent['studentRows'];
  cutPlaces: RankingPageComponent['cutPlaces'];
  lines: RankingPageComponent['lines'];
} {
  return c as unknown as ReturnType<typeof internals>;
}

/** Column labels of the table, without the icon that shows the sort state. */
function headerLabels(el: HTMLElement): string[] {
  return [...el.querySelectorAll('thead th')].map(headerLabel);
}

/** Data rows of the table: neither a cutoff mark nor the rule of the places a list skips. */
const DATA_ROWS = 'tbody tr:not(.tpi-table-separator-row)';

/**
 * Text of a cell without the hidden marker the kit table puts before a toned row ("Vos: "). For
 * the place column it is the bare number: the ordinal ("1.º") and the shared/tiebreak marks are
 * covered by their own tests.
 */
function cellText(cell: Element | null | undefined): string {
  const copy = cell?.cloneNode(true) as Element | undefined;
  copy?.querySelectorAll('.tpi-sr-only, .place-slot').forEach(marker => marker.remove());
  const text = copy?.textContent?.trim() ?? '';
  return copy?.querySelector('.place-number') ? text.replace(/\.º$/, '') : text;
}

/** Whether a row of the student table is the student's own: it carries the "Vos" badge. */
function isOwnRow(tr: Element | null | undefined): boolean {
  return [...(tr?.querySelectorAll('generic-badge') ?? [])].some(
    badge => badge.textContent?.trim() === 'Vos',
  );
}

describe('RankingPageComponent', () => {
  describe('3D podium modes', () => {
    function render(
      list: RankingRow[],
      me: RankingRow | null,
      visibility: 'FULL' | 'COMPACT' = 'COMPACT',
    ) {
      signedInRole = 'STUDENT';
      const views = new BehaviorSubject<StudentRankingView>({
        role: 'STUDENT',
        visibility,
        me,
        list,
        top3: [],
        bottom3: [],
        cutoffs: null,
        totalEnrolled: 100,
      });
      TestBed.configureTestingModule({
        imports: [RankingPageComponent],
        providers: [
          provideSystemSettingsTesting(),
          provideRouter([]),
          provideSpanishI18n(),
          IN_COURSE,
          ...signedIn(),
          {
            provide: RankingDataPort,
            useValue: {
              getRanking: () => views,
              getCurrentLives: () => of(3),
              getAccount: () => of(null),
            },
          },
          {
            provide: BadgesDataPort,
            useValue: { getStudentBadges: () => of({ earned: [], pending: [] }) },
          },
        ],
      });
      mockArchipelagoNavigation();
      const fixture = TestBed.createComponent(RankingPageComponent);
      fixture.detectChanges();
      const stage = fixture.debugElement.query(By.directive(RankingPodium3dComponent))
        .componentInstance as RankingPodium3dComponent;
      const positions = () =>
        ['silver', 'gold', 'bronze'].map(
          tier => stage.steps().find(step => step.tier === tier)?.position ?? null,
        );
      return { fixture, stage, positions, views };
    }

    it.each([
      { places: [14, 15, 16], own: 1, expected: [15, 14, 16] },
      { places: [1, 2, 3], own: 0, expected: [2, 1, 3] },
      { places: [1, 2, 3], own: 1, expected: [2, 1, 3] },
      { places: [98, 99, 100], own: 1, expected: [99, 98, 100] },
      { places: [98, 99, 100], own: 2, expected: [99, 98, 100] },
      { places: [1], own: 0, expected: [null, 1, null] },
      { places: [1, 2], own: 0, expected: [2, 1, null] },
      { places: [1, 2], own: 1, expected: [2, 1, null] },
      { places: [85, 87, 87, 90], own: 2, expected: [87, 87, 90] },
    ])(
      'places $places around student $own without changing global ranks',
      ({ places, own, expected }) => {
        const list = places.map((place, i) =>
          row(place, { studentId: `student-${i}`, lastName: `Student ${i}` }),
        );
        const { stage, positions } = render(list, list[own]);
        expect(positions()).toEqual(expected);
        expect(stage.steps().filter(step => step.isMe)).toEqual([
          expect.objectContaining({ position: places[own] }),
        ]);
        expect(stage.steps().every(step => step.variant === 'nearby')).toBe(true);
        expect(
          new Set(
            stage
              .steps()
              .filter(step => step.label)
              .map(step => step.avatarSeed ?? step.label),
          ).size,
        ).toBe(stage.steps().filter(step => step.label).length);
        for (const step of stage.steps().filter(step => step.label && !step.isMe)) {
          expect(step).toMatchObject({ label: 'Alumno oculto', labelBlurred: true });
        }
      },
    );

    it('keeps the real top three in the full view, even when the student is far below', () => {
      const list = Array.from({ length: 100 }, (_, i) => row(i + 1));
      const { fixture, stage, positions } = render(list, list[86], 'FULL');
      expect(positions()).toEqual([2, 1, 3]);
      expect(stage.steps().every(step => step.variant === 'podium')).toBe(true);
      expect(stage.steps().find(step => step.position === 1)).toMatchObject({
        label: 'Ana N1',
        labelBlurred: false,
      });
      expect(internals(fixture.componentInstance).podiumRows()[0]).toMatchObject({
        label: 'Ana N1',
        blurredFields: [],
      });
      const page = fixture.componentInstance as unknown as {
        podium(): { position: number | null }[];
        selected(): { position: number } | null;
      };
      expect(page.podium().map(step => step.position)).toEqual([1, 2, 3]);
      stage.stepOpened.emit('silver');
      fixture.detectChanges();
      expect(page.selected()?.position).toBe(list[1].position);
    });

    it('opens a nearby classmate in the compact view', () => {
      const list = [row(86), row(87), row(88)];
      const { fixture, stage, positions } = render(list, list[1]);
      expect(positions()).toEqual([87, 86, 88]);
      expect((fixture.nativeElement as HTMLElement).querySelector('app-confetti')).toBeNull();
      stage.stepOpened.emit('gold');
      fixture.detectChanges();
      const page = fixture.componentInstance as unknown as {
        selected(): { position: number } | null;
      };
      expect(page.selected()?.position).toBe(list[0].position);
    });

    it('uses the same display numbers on the compact plaques and board for tied rows', () => {
      const me = row(3, { studentId: 'own', displayPosition: 4, tiebreak: 'shared' });
      const peer = row(3, { studentId: 'peer', displayPosition: 3, tiebreak: 'shared' });
      const { fixture, positions } = render([row(2), peer, me], me);
      expect(positions()).toEqual([3, 2, 4]);
      const board = internals(fixture.componentInstance)
        .podiumRows()
        .filter(row => !row.hidden);
      expect(board.map(row => [row.position, row.sharedPosition])).toEqual([
        [2, null],
        [3, 3],
        [4, 3],
      ]);
    });

    it('replaces occupants and score values when the ranking reloads', () => {
      const list = [row(86), row(87), row(88)];
      const { fixture, stage, positions, views } = render(list, list[1], 'COMPACT');
      const next = [row(4, { avgScore: 90 }), row(5, { avgScore: 80 })];
      views.next({ ...views.value, list: next, me: next[1], rankingOrder: 'SCORE' });
      fixture.detectChanges();
      expect(positions()).toEqual([5, 4, null]);
      expect(stage.steps().find(step => step.isMe)).toMatchObject({ value: 80, metric: 'score' });
    });

    it('falls back to the general podium when the own row is absent', () => {
      const { positions } = render([row(1), row(2), row(3)], null);
      expect(positions()).toEqual([2, 1, 3]);
    });
  });

  it('shows staff names, the cutoff marks and the status of each row', () => {
    const rows = Array.from({ length: 10 }, (_, i) =>
      row(
        i + 1,
        i === 0
          ? { zone: 'p90', percentile: 100 }
          : i === 9
            ? { zone: 'p10', mandatoryPassedPct: 50 }
            : {},
      ),
    );
    const el = create({ role: 'TEACHER', rows, cutoffs: { p90: 1, p10: 10 }, totalEnrolled: 10 });
    const states = [
      ...el.querySelectorAll('tbody tr:not(.cut):not(:has(.cut-rule)) td:last-child'),
    ].map(td => td.textContent?.trim());

    expect(el.textContent).toContain('Ana N1');
    expect(headerLabels(el)).toContain('Estado');
    expect(el.querySelector('.standing-summary')).toBeNull();
    // No zone headers: the state is in its column, and a mark sits on each cutoff (RF-RNK-04).
    expect(el.querySelector('tr.zone')).toBeNull();
    expect(states[0]).toContain('Candidato');
    expect(states[1]).toContain('No candidato');
    expect(states[9]).toContain('En riesgo');
    expect(
      [...el.querySelectorAll('tr:has(.cut-rule)')].map(tr =>
        tr.textContent?.replace(/\s+/g, ' ').trim(),
      ),
    ).toEqual([
      'P90 · candidatos a promoción hasta el puesto 1 de 10',
      'P10 · primer alumno en riesgo · puesto 10 de 10',
    ]);
  });

  it('does not show a P10 cutoff when tied rows remain outside the risk zone', () => {
    const rows = Array.from({ length: 15 }, (_, index) => row(index + 1));
    const tiedRows = rows.map((entry, index) => (index >= 7 ? { ...entry, position: 8 } : entry));
    const el = create({
      role: 'TEACHER',
      rows: tiedRows,
      cutoffs: { p90: 0, p10: 14 },
      totalEnrolled: 15,
    });

    expect(el.textContent).not.toContain('P10 · inicio del 10 % inferior');
    expect(el.textContent).not.toContain('P90 · candidatos a promoción');
  });

  it('places an eligible student above an ineligible student with more XP', () => {
    const rows = [
      row(2, { position: 1, zone: 'p90', percentile: 100 }),
      ...Array.from({ length: 8 }, (_, i) => row(i + 3, { position: i + 2 })),
      row(1, { position: 10, zone: 'p10', mandatoryPassedPct: 7, lostLives: 10 }),
    ];
    const el = create({ role: 'TEACHER', rows, cutoffs: { p90: 1, p10: 10 }, totalEnrolled: 10 });
    const first = el.querySelector(
      'generic-table.staff-table tbody tr:not(.tpi-table-separator-row)',
    );

    expect(first?.textContent).toContain('Ana N2');
    expect(first?.querySelector('generic-badge')?.textContent?.trim()).toBe('Candidato');
    expect(el.textContent).toContain('Ana N1');
    expect(first?.querySelector('.p90-unmet')).toBeNull();
    expect(el.querySelectorAll('generic-table.staff-table tbody button.who-open')).toHaveLength(10);
  });

  it('keeps the backend shared positions and zones without inventing a P10 student', () => {
    const rows = Array.from({ length: 14 }, (_, i) =>
      row(i === 0 ? 1 : 2, {
        xpTotal: i === 0 ? 50 : 0,
        mandatoryPassedPct: i === 0 ? 100 : 0,
        zone: i === 0 ? 'p90' : 'none',
        percentile: i === 0 ? 100 : 93,
        tiebreak: i === 0 ? null : 'shared',
      }),
    );
    const view: StaffRankingView = { role: 'TEACHER', rows, cutoffs: null, totalEnrolled: 14 };
    const fixture = TestBed.configureTestingModule({
      imports: [RankingPageComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        IN_COURSE,
        {
          provide: RankingDataPort,
          useValue: { getRanking: (): Observable<StaffRankingView> => of(view) },
        },
      ],
    }).createComponent(RankingPageComponent);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const cells = (column: string): string[] =>
      [...el.querySelectorAll(`tbody tr:not(.cut):not(:has(.cut-rule)) td:${column}`)].map(
        td => td.textContent?.trim() ?? '',
      );

    expect(cells('last-child')[0]).toContain('Candidato');
    // The percentile of the 1st of 14: (14 - 1 + 1) / 14.
    expect(cells('nth-last-child(2)')[0]).toBe('100');

    (
      fixture.componentInstance as unknown as { pressStanding(v: string, pressed: boolean): void }
    ).pressStanding('risk', true);
    fixture.detectChanges();
    // All the remaining students share second place, so none has a P10 zone.
    expect(cells('first-child')).toHaveLength(0);
  });

  it('reads the ranking again, once, after a burst of staff or student stream events', async () => {
    try {
      let emit: (type: RecoveryStreamEvent) => void = () => undefined;
      const unsubscribe = vi.fn<() => void>();
      const initial = new ReplaySubject<StaffRankingView>(1);
      const refreshed = new Subject<StaffRankingView>();
      const getRanking = vi.fn((): Observable<StaffRankingView> =>
        getRanking.mock.calls.length === 1 ? initial : refreshed,
      );
      TestBed.configureTestingModule({
        imports: [RankingPageComponent],
        providers: [
          provideSystemSettingsTesting(),
          provideRouter([]),
          provideSpanishI18n(),
          IN_COURSE,
          { provide: RankingDataPort, useValue: { getRanking } },
          {
            provide: RecoveryEventsService,
            useValue: {
              subscribe: (
                _courseId: string,
                listener: (type: RecoveryStreamEvent) => void,
              ): (() => void) => {
                emit = listener;
                return unsubscribe;
              },
            },
          },
        ],
      });
      const fixture = TestBed.createComponent(RankingPageComponent);
      const element = fixture.nativeElement as HTMLElement;
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
      expect(getRanking).toHaveBeenCalledTimes(1);
      initial.next(staffOf(3));
      await fixture.whenStable();
      fixture.detectChanges();
      expect(internals(fixture.componentInstance).view()).toEqual(staffOf(3));
      expect(internals(fixture.componentInstance).lines()).toHaveLength(3);
      const previousContent = element.textContent;
      vi.useFakeTimers();
      const initialReads = getRanking.mock.calls.length;

      // Staff hear `progress_changed`, students `ranking_changed`; any other event is not about the ranking.
      emit('progress_changed');
      emit('ranking_changed');
      emit('badges_changed');
      emit('progress_changed');
      await vi.advanceTimersByTimeAsync(EVENT_BURST_MS - 1);
      fixture.detectChanges();
      expect(getRanking).toHaveBeenCalledTimes(initialReads);

      await vi.advanceTimersByTimeAsync(1);
      fixture.detectChanges();
      await fixture.whenStable();
      expect(getRanking).toHaveBeenCalledTimes(initialReads + 1);
      expect(element.querySelector('.page-loading')).toBeNull();
      expect(element.textContent).toBe(previousContent);
      refreshed.error(new RankingLoadError('unavailable'));
      fixture.detectChanges();
      expect(element.querySelector('.page-loading')).toBeNull();
      expect(element.textContent).toBe(previousContent);
      expect(element.querySelector('generic-empty-state')).toBeNull();

      fixture.destroy();
      expect(unsubscribe).toHaveBeenCalled();
    } finally {
      vi.useRealTimers();
    }
  });

  it('never draws the ranking of another query while the new one loads, and shows its failure', async () => {
    const first = new ReplaySubject<StaffRankingView>(1);
    const second = new Subject<StaffRankingView>();
    const getRanking = vi.fn((): Observable<StaffRankingView> =>
      getRanking.mock.calls.length === 1 ? first : second,
    );
    TestBed.configureTestingModule({
      imports: [RankingPageComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        IN_COURSE,
        { provide: RankingDataPort, useValue: { getRanking } },
        {
          provide: RecoveryEventsService,
          useValue: { subscribe: (): (() => void) => (): void => undefined },
        },
      ],
    });
    const fixture = TestBed.createComponent(RankingPageComponent);
    const page = internals(fixture.componentInstance);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(page.view()).toBeUndefined();
    first.next(staffOf(3));
    await fixture.whenStable();
    expect(page.view()).toEqual(staffOf(3));

    page.page.set(1);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(getRanking.mock.calls.length).toBeGreaterThan(1);
    expect(page.view()).toBeUndefined();
    second.error(new RankingLoadError('unavailable'));
    fixture.detectChanges();
    expect(page.view()).toBeNull();
  });

  it('draws a profile photo only once it loads, and the initials for a broken one', async () => {
    // Fake image loader: urls with "ok" load, the rest fail (an expired presigned url).
    class FakeImage {
      onload: (() => void) | null = null;
      onerror: (() => void) | null = null;
      set src(url: string) {
        queueMicrotask(() => (url.includes('ok') ? this.onload?.() : this.onerror?.()));
      }
    }
    vi.stubGlobal('Image', FakeImage);
    const rows = [
      row(1, { photoUrl: 'https://cdn.test/ok.png' }),
      row(2, { photoUrl: 'https://cdn.test/expired.png' }),
    ];
    const el = create({ role: 'TEACHER', rows, cutoffs: null, totalEnrolled: 30 });
    await Promise.resolve();
    TestBed.inject(ApplicationRef).tick();

    const avatars = [
      ...el.querySelectorAll('tbody tr:not(.cut):not(:has(.cut-rule)) generic-avatar'),
    ];
    expect(avatars[0].querySelector('img')?.getAttribute('src')).toBe('https://cdn.test/ok.png');
    expect(avatars[1].querySelector('img')).toBeNull();
    expect(avatars[1].querySelector('.tpi-initials')).toBeTruthy();
    vi.unstubAllGlobals();
  });

  it('shows the staff columns (file number, mandatory, lost lives) and the percentile', () => {
    const el = create({
      role: 'TEACHER',
      rows: [
        row(1, {
          fileNumber: '4321',
          mandatoryPassedPct: 75,
          lostLives: 2,
          percentile: 89,
          zone: 'none',
        }),
      ],
      cutoffs: null,
      totalEnrolled: 30,
    });
    const headers = headerLabels(el);

    expect(headers).toEqual([
      '#',
      'Legajo',
      'Alumno',
      'Nivel',
      'XP',
      'Insignias',
      'Obligatorios',
      'Vidas perdidas',
      'Percentil',
      'Estado',
    ]);
    const cells = [...el.querySelectorAll('tbody tr:not(.cut):not(:has(.cut-rule)) td')].map(td =>
      td.textContent?.trim(),
    );
    expect(cells).toContain('4321');
    expect(cells).toContain('75 %');
    expect(cells).toContain('2');
    // The row lacks promotion requirements, so its displayed percentile stays below P90.
    expect(cells).toContain('89');
    // The column header names each cell: no native tooltip on them.
    expect(el.querySelector('tbody td[title]')).toBeNull();
  });

  it('shows the student the badges column and the XP missing to the position above', () => {
    const anon = (i: number, over: Partial<RankingRow> = {}): RankingAnonRow => {
      const { studentId, name, lastName, fileNumber, ...rest } = row(i, over);
      void [studentId, name, lastName, fileNumber];
      return { ...rest, pseudonym: `Estudiante #0${i}` };
    };
    const me = row(2, { xpTotal: 700, badges: 4 });
    const view: StudentRankingView = {
      role: 'STUDENT',
      me,
      top3: [],
      bottom3: [],
      cutoffs: null,
      list: [anon(1, { xpTotal: 900 }), me],
      totalEnrolled: 30,
    };
    TestBed.configureTestingModule({
      imports: [RankingPageComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        IN_COURSE,
        {
          provide: RankingDataPort,
          useValue: { getRanking: (): Observable<StudentRankingView> => of(view) },
        },
      ],
    });
    const fixture = TestBed.createComponent(RankingPageComponent);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const headers = headerLabels(el);

    expect(headers).toEqual(['#', 'Estudiante', 'Nivel', 'XP', 'Insignias', 'Percentil', 'Estado']);
    // No promotion card for a student: its rules are in the help next to the title. There is no
    // own-position card either: the own row of the list carries that information.
    expect(el.querySelector('.promo-overview-card')).toBeNull();
    expect(el.querySelector('.page-header .title-row app-help-hint')).not.toBeNull();
    expect(el.querySelector('.me-callout')).toBeNull();
  });

  describe('student view: the others are anonymous (RF-RNK-03)', () => {
    const anon = (i: number, over: Partial<RankingRow> = {}): RankingAnonRow => {
      const { studentId, name, lastName, fileNumber, ...rest } = row(i, over);
      void [studentId, name, lastName, fileNumber];
      return { ...rest, pseudonym: `Estudiante #${String(i).padStart(2, '0')}` };
    };

    function student(
      view: Partial<StudentRankingView> & { me: RankingRow },
      load?: () => Observable<StudentRankingView>,
    ): HTMLElement {
      const full: StudentRankingView = {
        role: 'STUDENT',
        top3: [],
        bottom3: [],
        cutoffs: null,
        list: [],
        totalEnrolled: 30,
        ...view,
      };
      TestBed.configureTestingModule({
        imports: [RankingPageComponent],
        providers: [
          provideSystemSettingsTesting(),
          provideRouter([]),
          provideSpanishI18n(),
          IN_COURSE,
          ...signedIn(),
          {
            provide: RankingDataPort,
            useValue: { getRanking: load ?? (() => of(full)) },
          },
        ],
      });
      const fixture = TestBed.createComponent(RankingPageComponent);
      studentFixture = fixture;
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    }

    it.each([
      [7, [1, 2, 3, 7, 11, 12, 13]],
      [13, [1, 2, 3, 11, 12, 13]],
    ] as const)(
      'shows the ends and the student at position %i on the 3D board',
      (position, places) => {
        const me = row(position);
        student({
          me,
          visibility: 'FULL',
          totalEnrolled: 13,
          list: Array.from({ length: 13 }, (_, i) => (i + 1 === position ? me : anon(i + 1))),
        });
        expect(
          internals(studentFixture.componentInstance)
            .podiumRows()
            .map(item => item.position),
        ).toEqual(places);
      },
    );

    it.each([
      ['COMPACT', [1]],
      ['COMPACT', [1, 1]],
      ['COMPACT', [1, 2]],
      ['FULL', [1]],
      ['FULL', [1, 1]],
      ['FULL', [1, 2]],
    ] as const)('preserves the actual %s positions %j in a small cohort', (visibility, places) => {
      const me = row(1);
      student({
        me,
        visibility,
        totalEnrolled: places.length,
        list: places.map((position, index) => (index === 0 ? me : anon(position))),
      });
      const component = internals(studentFixture.componentInstance);
      expect(component.studentRows().map(item => item['pos'])).toEqual(places);
      expect(component.podiumRows().map(item => item.position)).toEqual(places);
      expect(component.cutPlaces()).toBeNull();
    });

    it.each([
      ['COMPACT', [1, 49, 50, 51, 100], 1, 4],
      ['FULL', [1, 2, 3, 50, 98, 99, 100], 3, 4],
    ] as const)(
      'keeps both official 3D cutoffs in %s when the boundary rows are omitted',
      (visibility, positions, p90Index, p10Index) => {
        signedInRole = 'STUDENT';
        const me = row(50);
        const p90 = anon(10, { zone: 'p90', rankingState: 'candidate' });
        const p10 = anon(91, { zone: 'p10', rankingState: 'risk' });
        const el = student({
          me,
          visibility,
          totalEnrolled: 100,
          list:
            visibility === 'COMPACT'
              ? [anon(49), me, anon(51)]
              : Array.from({ length: 100 }, (_, index) => {
                  const position = index + 1;
                  if (position === 50) return me;
                  if (position === 10) return p90;
                  if (position === 91) return p10;
                  return anon(position);
                }),
          cutoffs: { p90, p10 },
        });
        const page = internals(studentFixture.componentInstance);
        const p90Label = 'P90 · candidatos a promoción hasta el puesto 10 de 100';
        const p10Label = 'P10 · primer alumno en riesgo · puesto 91 de 100';

        expect(page.podiumRows().map(item => item.position)).toEqual(positions);
        expect(page.podiumCutoffs()).toEqual([
          { zone: 'p90', beforeRow: p90Index, label: p90Label },
          { zone: 'p10', beforeRow: p10Index, label: p10Label },
        ]);
        el.querySelector<HTMLButtonElement>('.scene-btn button')!.click();
        TestBed.inject(ApplicationRef).tick();
        const board = el.querySelector('app-ranking-podium-3d ol[aria-label]');
        const labels = [...(board?.querySelectorAll('li') ?? [])].map(item =>
          item.textContent?.trim(),
        );
        expect(labels[p90Index]).toBe(p90Label);
        expect(labels[p10Index + 1]).toBe(p10Label);
      },
    );

    it('uses the table numbers on the 3D board and keeps the P10 cut before the first risk row', () => {
      const me = row(16, { displayPosition: 17, tiebreak: 'shared', percentile: 29 });
      const firstRisk = anon(20, { displayPosition: 20, zone: 'p10', rankingState: 'risk' });
      const list = Array.from({ length: 21 }, (_, index) => {
        const displayPosition = index + 1;
        if (displayPosition === 17) return me;
        if (displayPosition === 20) return firstRisk;
        if (displayPosition >= 16 && displayPosition <= 19) {
          return anon(16, { displayPosition, tiebreak: 'shared', percentile: 29 });
        }
        return anon(displayPosition);
      });
      student({
        me,
        visibility: 'FULL',
        totalEnrolled: list.length,
        list,
        cutoffs: { p90: null, p10: firstRisk },
      });

      const page = internals(studentFixture.componentInstance);
      const rows = page.podiumRows();
      expect(rows.map(item => item.position)).toEqual([1, 2, 3, 17, 19, 20, 21]);
      expect(rows[3]).toMatchObject({ isMe: true, sharedPosition: 16, percentile: 29 });
      expect(rows[4]).toMatchObject({ sharedPosition: 16, standing: 'regular' });
      expect(rows[5]).toMatchObject({ standing: 'risk', gapBefore: false });
      expect(page.podiumCutoffs()).toEqual([
        {
          zone: 'p10',
          beforeRow: 5,
          label: 'P10 · primer alumno en riesgo · puesto 20 de 21',
        },
      ]);
    });

    it('updates the open student ranking when the tab becomes visible again', async () => {
      let me = row(13, { percentile: 8, zone: 'p10', mandatoryPassedPct: 0, rankingState: 'risk' });
      const load = vi.fn(() =>
        of<StudentRankingView>({
          role: 'STUDENT',
          me,
          list: [me],
          top3: [],
          bottom3: [],
          cutoffs: null,
          totalEnrolled: 13,
        }),
      );
      const visibility = vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('visible');
      try {
        const el = student({ me }, load);
        expect(el.textContent).toContain('En riesgo');
        expect(
          internals(studentFixture.componentInstance)
            .podiumRows()
            .find(row => row.isMe),
        ).toMatchObject({ position: 13, percentile: 8, standing: 'risk' });
        me = { ...me, percentile: 11, zone: 'none', rankingState: 'none' };
        document.dispatchEvent(new Event('visibilitychange'));
        await studentFixture.whenStable();
        studentFixture.detectChanges();
        expect(load).toHaveBeenCalledTimes(2);
        expect(el.textContent).not.toContain('En riesgo');
        expect(el.textContent).toContain('11');
        expect(
          internals(studentFixture.componentInstance)
            .podiumRows()
            .find(row => row.isMe),
        ).toMatchObject({ position: 13, percentile: 11, standing: 'regular' });
        expect(internals(studentFixture.componentInstance).podiumCutoffs()).toEqual([]);
      } finally {
        visibility.mockRestore();
      }
    });

    it('preserves the bottom positions and P10 risk in a partial course response', () => {
      const me = row(2);
      const el = student({
        me,
        totalEnrolled: 30,
        list: [
          anon(1),
          me,
          anon(3),
          anon(4),
          anon(28, { zone: 'p10', mandatoryPassedPct: 70 }),
          anon(29),
          anon(30),
        ],
      });
      const places = [...el.querySelectorAll(`${DATA_ROWS} td:first-child`)].map(cellText);
      expect(places).toContain('28');
      expect(places).toContain('30');
      expect(el.querySelector('tr:has(td:first-child)')?.parentElement?.textContent).toContain(
        'En riesgo',
      );
    });

    it('shows no filter box to a student', () => {
      const me = row(2);
      const el = student({ me, list: [anon(1), me, anon(3)] });

      expect(el.querySelector('.ranking-toolbar')?.classList.contains('bare')).toBe(true);
      expect(el.querySelector('.ranking-toolbar generic-view-toggle')).toBeNull();
    });

    it('offers no search, no state filter and no column sort', () => {
      const me = row(2);
      const el = student({ me, list: [anon(1), me, anon(3)] });

      expect(el.querySelector('.ranking-toolbar generic-search-field')).toBeNull();
      expect(el.querySelector('.ranking-toolbar .filter-select:not(.group-select)')).toBeNull();
      expect(el.querySelector('.ranking-toolbar')?.getAttribute('role')).toBeNull();
      const studentHeader = [...el.querySelectorAll('thead th')][1];
      expect(studentHeader.textContent?.trim()).toBe('Estudiante');
      expect(studentHeader.querySelector('button')).toBeNull();
      // Their ranking only goes by XP: no column sorts it another way. The only button in the
      // headers is the help of the percentile.
      expect(el.querySelectorAll('thead [aria-sort], thead .tpi-sortable-th')).toHaveLength(0);
      const headerButtons = [...el.querySelectorAll('thead button')];
      expect(
        headerButtons.every(button => button.closest('th')?.textContent?.includes('Percentil')),
      ).toBe(true);
    });

    it('hides classmates’ aliases and profile avatars in the table', () => {
      const me = row(5);
      const list = Array.from({ length: 10 }, (_, i) => (i === 4 ? me : anon(i + 1)));
      const el = student({ me, list });
      // Shown: the first three and the last three (1, 2, 3, 8, 9, 10) besides the own row.
      const aliases = list
        .filter(r => r !== me && (r.position <= 3 || r.position > 7))
        .map(r => anonymousAlias('c-1', r.position, 'es')!);

      expect(el.textContent).not.toContain('Estudiante #');
      for (const alias of aliases) expect(el.textContent).not.toContain(alias);
      expect(el.querySelectorAll('tbody generic-avatar')).toHaveLength(1);
    });

    it('shows classmates’ names and avatars in the full table', () => {
      const me = row(2);
      const el = student({
        me,
        visibility: 'FULL',
        totalEnrolled: 2,
        list: [row(1), me],
      });

      expect(el.querySelector('tbody tr .who-open')?.textContent).toContain('Ana N1');
      expect(el.querySelector('tbody tr generic-avatar')).not.toBeNull();
      expect(el.querySelector('tbody tr .who .blurred')).toBeNull();
    });

    it('keeps each shared position anonymized', () => {
      const me = row(1, { xpTotal: 400 });
      // Three rows tied on position 3, as the backend sends a shared position.
      const tied = (): RankingAnonRow => anon(3, { xpTotal: 0, tiebreak: 'shared' });
      const el = student({ me, list: [me, anon(2, { xpTotal: 300 }), tied(), tied(), tied()] });
      const others = [...el.querySelectorAll(DATA_ROWS)].filter(tr => !isOwnRow(tr));

      expect(others).toHaveLength(4);
      others.forEach(row => expect(row.textContent).toContain('Alumno oculto'));
    });

    it('renders each of two tied rows past the first places as itself in a partial list', () => {
      const me = row(2);
      // A partial list: two rows tied on place 28, which the course order gives the same place.
      const tied = (): RankingAnonRow => anon(28, { xpTotal: 0, tiebreak: 'shared' });
      const el = student({
        me,
        totalEnrolled: 30,
        list: [anon(1), me, anon(3), tied(), tied(), anon(30)],
      });
      const rows = [...el.querySelectorAll(DATA_ROWS)];
      const texts = internals(studentFixture.componentInstance)
        .lines()
        .map(line => line.label);

      expect(rows).toHaveLength(6);
      // Each row shows its own line, not the last one sharing its place twice.
      expect(new Set(texts).size).toBe(6);
    });

    it('draws the list in the kit table, named by a caption, with no pager of its own', () => {
      const me = row(2);
      const el = student({ me, list: [anon(1), me, anon(3)] });
      const table = el.querySelector('generic-table.student-table');

      expect(table?.querySelector('caption')?.textContent?.trim()).toBe('Ranking');
      expect(el.querySelectorAll('table')).toHaveLength(1);
      // The page's own pager does the paging, so the table never shows a second one.
      expect(table?.querySelector('generic-pagination')).toBeNull();
      expect(table?.querySelectorAll(DATA_ROWS)).toHaveLength(3);
    });

    it('shows the page-size selector in the complete view even with fewer than twenty students', () => {
      const me = row(2);
      const el = student({
        me,
        visibility: 'FULL',
        totalEnrolled: 3,
        list: [anon(1), me, anon(3)],
      });
      const pager = el.querySelector('generic-pagination');

      expect(pager).not.toBeNull();
      expect(pager?.querySelector('generic-select')).not.toBeNull();
      expect(
        pagerOf(studentFixture)
          .pager.sizeOptions()
          .map(option => option.value),
      ).toEqual(['20', '50', '100', 'custom']);
      expect(pagerOf(studentFixture).pager.pageSize()).toBe(20);
    });

    it('shows a single fixed pager below the compact student view', () => {
      const me = row(4);
      const el = student({
        me,
        visibility: 'COMPACT',
        totalEnrolled: 12,
        list: [anon(3), me, anon(5)],
      });
      const pager = el.querySelector('.pagination generic-pagination');

      expect(pager).not.toBeNull();
      expect(pager?.querySelector('select.tpi-pager-size')).toBeNull();
      expect(pager?.querySelectorAll('button')).toHaveLength(3);
      expect(pager?.querySelectorAll('button:not(:disabled)')).toHaveLength(1);
    });

    it('masks distant places on the compact 3D board', () => {
      signedInRole = 'STUDENT';
      const me = row(4);
      const el = student({
        me,
        visibility: 'COMPACT',
        totalEnrolled: 12,
        list: [anon(3), me, anon(5)],
      });
      el.querySelector<HTMLButtonElement>('.scene-btn button')!.click();
      TestBed.inject(ApplicationRef).tick();
      const board = el.querySelector('app-ranking-podium-3d ol[aria-label]');
      const positions = [...(board?.querySelectorAll('li') ?? [])].map(li =>
        li.textContent?.replace(/\s+/g, ' ').trim(),
      );

      expect(positions).toHaveLength(5);
      expect(positions[0]).toBe('1. Datos de este puesto ocultos');
      expect(positions[1]).toContain('3.');
      expect(positions[2]).toContain('4.');
      expect(positions[3]).toContain('5.');
      expect(positions[4]).toBe('Datos de este puesto ocultos');
    });

    it('blurs every hidden compact table value instead of showing dashes', () => {
      const me = row(4);
      const el = student({
        me,
        visibility: 'COMPACT',
        totalEnrolled: 12,
        list: [anon(3), me, anon(5)],
      });
      const distant = [...el.querySelectorAll('generic-table.student-table tbody tr')].filter(tr =>
        tr.querySelector('.hidden-metric'),
      );

      expect(distant).toHaveLength(2);
      expect(cellText(distant[1].querySelector('td'))).toBe('');
      for (const row of distant) {
        expect(row.querySelectorAll('.hidden-metric')).toHaveLength(5);
        expect(row.textContent).not.toContain('—');
      }
    });

    it('shows more classmates when the student selects a larger page size', () => {
      const me = row(4);
      const list = Array.from({ length: 25 }, (_, i) => (i === 3 ? me : anon(i + 1)));
      const el = student({ me, visibility: 'FULL', totalEnrolled: 25, list });
      const visibleRows = (): number =>
        el.querySelectorAll(`generic-table.student-table ${DATA_ROWS}`).length;

      expect(visibleRows()).toBe(20);
      pagerOf(studentFixture).pick(50);
      TestBed.inject(ApplicationRef).tick();
      expect(visibleRows()).toBe(25);
    });

    it('tones the candidates, the rows at risk and the own row, with a hidden word for each', () => {
      const me = row(15);
      const el = student({
        me,
        totalEnrolled: 30,
        list: [
          anon(1, { zone: 'p90', percentile: 100 }),
          me,
          anon(28, { zone: 'p10', mandatoryPassedPct: 70 }),
        ],
      });
      const rows = [...el.querySelectorAll(DATA_ROWS)];
      const marker = (tr: Element): string =>
        tr.querySelector('td:first-child .tpi-sr-only')?.textContent?.trim() ?? '';

      expect(rows.map(tr => tr.getAttribute('data-row-tone'))).toEqual([
        'success',
        'primary',
        'danger',
      ]);
      // The tint is never the only signal: the first cell names it for screen readers.
      expect(rows.map(marker)).toEqual(['Candidato:', 'Vos:', 'En riesgo:']);
      expect(rows.map(tr => cellText(tr.querySelector('td')))).toEqual(['1', '15', '28']);
    });

    it('leaves a row in no zone untoned, and marks the places skipped with a dashed rule', () => {
      const me = row(2);
      const el = student({ me, totalEnrolled: 30, list: [anon(1), me, anon(15)] });
      const rows = [...el.querySelectorAll(DATA_ROWS)];

      expect(rows[2].hasAttribute('data-row-tone')).toBe(false);
      expect(rows[2].querySelector('.tpi-sr-only')).toBeNull();
      // Between the 2nd and the 15th the list skips places: a rule, drawn only for the eye.
      const rule = el.querySelector('tbody tr.tpi-table-separator-row .rank-gap');
      expect(rule?.getAttribute('aria-hidden')).toBe('true');
    });

    it('keeps the full student table continuous after a shared position', () => {
      const places = [1, 2, 3, 4, 5, 6, 7, 8, 9, 9, 9, 9, 9, 9, 15];
      const list = places.map((position, index) =>
        row(index + 1, { position, tiebreak: position === 9 ? 'shared' : null }),
      );
      const el = student({ me: list[0], visibility: 'FULL', totalEnrolled: list.length, list });

      const shown = [...el.querySelectorAll(`${DATA_ROWS} td:first-child`)].map(td =>
        Number(cellText(td)),
      );
      expect(shown).toEqual(places);
      expect(el.querySelector('.rank-gap')).toBeNull();
      expect(el.querySelectorAll('.place-mark')).toHaveLength(6);
    });

    it('puts the P10 line before 20 after four students tied at 16', () => {
      const me = row(16, { displayPosition: 16, tiebreak: 'shared', percentile: 29 });
      const peers = [17, 18, 19].map(displayPosition =>
        anon(16, { displayPosition, tiebreak: 'shared', percentile: 29 }),
      );
      const firstRisk = anon(20, { displayPosition: 20, zone: 'p10', rankingState: 'risk' });
      const last = anon(21, { displayPosition: 21, zone: 'p10', rankingState: 'risk' });
      const el = student({
        me,
        visibility: 'FULL',
        totalEnrolled: 21,
        list: [me, ...peers, firstRisk, last],
        cutoffs: { p90: null, p10: firstRisk },
      });

      const rows = [...el.querySelectorAll(DATA_ROWS)];
      expect(rows.map(tr => cellText(tr.querySelector('td')))).toEqual([
        '16',
        '17',
        '18',
        '19',
        '20',
        '21',
      ]);
      expect(rows[3].querySelector('.place-mark')?.textContent).toContain('Empate en el puesto 16');
      expect(rows[3].getAttribute('data-row-tone')).toBeNull();
      expect(rows[4].getAttribute('data-row-tone')).toBe('danger');
      expect(rows[5].getAttribute('data-row-tone')).toBe('danger');
      const cut = el.querySelector('.cut-p10');
      expect(cut?.textContent).toContain('puesto 20 de 21');
      expect(cut?.closest('tr')?.nextElementSibling).toBe(rows[4]);
    });

    it('lets a student open any detail, the others anonymous (RF-RNK-07)', () => {
      const me = row(2);
      const el = student({ me, list: [anon(1), me, anon(3)] });
      const cells = [
        ...el.querySelectorAll('tbody tr:not(.cut):not(:has(.cut-rule)) td:nth-child(2)'),
      ];

      expect(cells[0].querySelector('button.who-open')?.textContent).toContain('Alumno oculto');
      expect(cells[1].querySelector('button.who-open')).not.toBeNull();
    });

    it('adds the rows on the P90 and P10 cutoffs to the list of a student', () => {
      const list: (RankingRow | RankingAnonRow)[] = Array.from({ length: 100 }, (_, i) =>
        anon(i + 1),
      );
      const me = row(50);
      list[49] = me;
      list[9] = anon(10, { zone: 'p90' });
      list[90] = anon(91, { zone: 'p10' });
      const el = student({
        me,
        list,
        totalEnrolled: 100,
        cutoffs: { p90: list[9], p10: list[90] },
      });
      const places = [...el.querySelectorAll(`${DATA_ROWS} td:first-child`)].map(td =>
        Number(cellText(td)),
      );

      // 1, 2, 3, the P90 cutoff (10th), the own place, the P10 cutoff (91st) and the last three.
      expect(places).toEqual([1, 2, 3, 10, 50, 91, 98, 99, 100]);
    });

    it('does not show an XP cutoff as P90 when its student fails the promotion requirements', () => {
      const me = row(1, { lostLives: 10, mandatoryPassedPct: 7, xpTotal: 11766 });
      // The API can give the last tied row position 10 even though it occupies slot 12.
      const p10 = anon(12, { zone: 'p10', xpTotal: 0 });
      const el = student({
        me,
        visibility: 'COMPACT',
        totalEnrolled: 12,
        list: [me, anon(2), anon(3), p10],
        cutoffs: { p90: null, p10 },
      });

      expect(el.querySelector('.cut-p90')).toBeNull();
      expect(el.querySelector('.cut-p10')?.textContent).toContain('puesto 12 de 12');
      expect(el.querySelector('.cut-p10')?.textContent).not.toContain('XP');
    });

    it('shows the last eligible P90 student without presenting their XP as a threshold', () => {
      const cutoff = anon(1, { zone: 'p90', xpTotal: 900 });
      const me = row(2, { xpTotal: 1100, lostLives: 2 });
      const el = student({
        me,
        visibility: 'COMPACT',
        totalEnrolled: 12,
        list: [cutoff, me, anon(3), anon(12, { zone: 'p10' })],
        cutoffs: { p90: cutoff, p10: anon(12, { zone: 'p10' }) },
      });

      expect(el.querySelector('.cut-p90')?.textContent).toContain(
        'candidatos a promoción hasta el puesto 1 de 12',
      );
      expect(el.querySelector('.cut-p90')?.textContent).not.toContain('XP');
    });

    it('says nothing about the zone to a student already inside it', () => {
      const inside = row(1, { xpTotal: 990, zone: 'p90' });
      const cutoff = anon(3, { xpTotal: 900, zone: 'p90' });
      const el = student({
        me: inside,
        list: [inside, cutoff],
        cutoffs: { p90: cutoff, p10: cutoff },
      });
      expect(el.textContent).not.toContain('para entrar a la zona de promoción');
    });
  });

  it('crowns the real first place on the podium, even outside the promotion zone', () => {
    signedInRole = 'STUDENT';
    // The 1st lost a life, so the 2nd is the only promotion candidate and its zone goes first.
    const rows = [row(1, { zone: 'p90', lostLives: 1 }), row(2, { zone: 'p90' }), row(3)];
    const el = create({ role: 'TEACHER', rows, cutoffs: null, totalEnrolled: 30 }, true);
    const names = [...el.querySelectorAll('.podium3d-card .podium3d-name')].map(n =>
      n.textContent?.trim(),
    );

    expect(names).toEqual(['Ana N1', 'Ana N2', 'Ana N3']);
    expect(el.querySelectorAll('.podium3d-card')).toHaveLength(3);
    expect(
      [...el.querySelectorAll('.podium3d-card')].every(card => card.tagName === 'BUTTON'),
    ).toBe(true);
  });

  describe('staff tools: export and clear filters', () => {
    // 30 enrolled, so the zones are on: one candidate, one regular, two at risk.
    const zoned = (): StaffRankingView => ({
      role: 'TEACHER',
      rows: [
        row(1, {
          zone: 'p90',
          name: 'Íñigo',
          lastName: 'Núñez',
          fileNumber: '501',
          avgScore: 66.7,
        }),
        row(2),
        row(3, { zone: 'p10', mandatoryPassedPct: 50 }),
        row(4, { zone: 'p10', mandatoryPassedPct: 20, lostLives: 2 }),
      ],
      cutoffs: null,
      totalEnrolled: 30,
    });

    it('exports the ranking by position, readable by a Spanish Excel (; and 66,7)', async () => {
      const view = zoned();
      view.rows[2] = { ...view.rows[2], position: 2, displayPosition: 3, tiebreak: 'shared' };
      const el = create(view);
      const save = vi
        .spyOn(TestBed.inject(ExportService), 'saveBlob')
        .mockImplementation(() => undefined);

      el.querySelector<HTMLElement>('.export-btn button, .export-btn')!.click();

      expect(save).toHaveBeenCalledTimes(1);
      const [blob, fileName] = save.mock.calls[0];
      expect(fileName).toMatch(/^ranking-\d{4}-\d{2}-\d{2}\.csv$/);
      // Blob.text() drops the BOM when it decodes: the first bytes show it is there.
      const bytes = [...new Uint8Array(await blob.arrayBuffer()).slice(0, 3)];
      expect(bytes).toEqual([0xef, 0xbb, 0xbf]);
      const lines = (await blob.text()).split('\r\n');
      expect(lines[0]).toBe(
        '"Posición en la tabla";"Puesto oficial";"Legajo";"Apellido";"Nombre";"Nivel";"XP";"Nota";"Insignias";"Obligatorios";"Vidas perdidas";"Estado"',
      );
      expect(lines[1]).toBe(
        '"1";"1";"501";"Núñez";"Íñigo";"2";"999";"66,7";"0";"100";"0";"Candidato"',
      );
      expect(lines[3]).toMatch(/^"3";"2";/);
      expect(lines).toHaveLength(5);
    });

    it('exports the course order even with a stale saved grade preference', async () => {
      localStorage.setItem('tpi.view.ranking.order', 'SCORE');
      try {
        const view = zoned();
        view.rows[1] = { ...view.rows[1], avgScore: 95 };
        const el = create(view);
        const save = vi
          .spyOn(TestBed.inject(ExportService), 'saveBlob')
          .mockImplementation(() => undefined);

        el.querySelector<HTMLElement>('.export-btn button, .export-btn')!.click();

        const lines = (await save.mock.calls[0][0].text()).split('\r\n');
        // A saved local order preference no longer changes course positions.
        expect(lines[1]).toMatch(/^"1";"1";"501";"Núñez";"Íñigo";/);
        expect(lines[1]).toMatch(/"Candidato"$/);
        expect(lines[2]).toMatch(/^"2";/);
      } finally {
        localStorage.removeItem('tpi.view.ranking.order');
      }
    });

    it('ranks the groups of the course by the average of their members', () => {
      const withGroups: StaffRankingView = {
        ...zoned(),
        groupMembers: [
          // s1 and s2 (999 and 998 XP) against s3 and s4 (997 and 996 XP).
          { id: 'g2', name: 'Equipo B', memberIds: ['s3', 's4'] },
          { id: 'g1', name: 'Equipo A', memberIds: ['s1', 's2'] },
        ],
      };
      const fixture = TestBed.configureTestingModule({
        imports: [RankingPageComponent],
        providers: [
          provideSystemSettingsTesting(),
          provideRouter([]),
          provideSpanishI18n(),
          IN_COURSE,
          {
            provide: RankingDataPort,
            useValue: { getRanking: (): Observable<StaffRankingView> => of(withGroups) },
          },
        ],
      }).createComponent(RankingPageComponent);
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;

      expect(el.querySelector('.ranking-toolbar generic-segmented')).not.toBeNull();
      expect(el.querySelector('app-ranking-groups')).toBeNull();

      (fixture.componentInstance as unknown as { onGroupsMode(v: string): void }).onGroupsMode(
        'groups',
      );
      fixture.detectChanges();
      const names = [...el.querySelectorAll('app-ranking-groups .group-name')].map(n =>
        n.textContent?.trim(),
      );

      expect(names).toEqual(['Equipo A', 'Equipo B']);
      // The student filters and the view toggle do not apply to groups.
      expect(el.querySelector('generic-view-toggle')).toBeNull();
      expect(el.querySelector('tbody')).toBeNull();
    });

    it('keeps shared backend positions in the group detail', () => {
      // The backend shares the 1st place between s1 and s2.
      const shared: StaffRankingView = {
        ...zoned(),
        rows: zoned().rows.map(r => (r.studentId === 's2' ? { ...r, position: 1 } : r)),
        groupMembers: [{ id: 'g1', name: 'Equipo A', memberIds: ['s1', 's2'] }],
      };
      const fixture = TestBed.configureTestingModule({
        imports: [RankingPageComponent],
        providers: [
          provideSystemSettingsTesting(),
          provideRouter([]),
          provideSpanishI18n(),
          IN_COURSE,
          {
            provide: RankingDataPort,
            useValue: { getRanking: (): Observable<StaffRankingView> => of(shared) },
          },
        ],
      }).createComponent(RankingPageComponent);
      fixture.detectChanges();
      const groups = (
        fixture.componentInstance as unknown as {
          rankedGroups(): { members: RankingRow[] }[];
        }
      ).rankedGroups();

      expect(groups[0].members.map(m => m.position)).toEqual([1, 1]);
    });

    it('goes back to the students when the next course has no groups', () => {
      const params = new BehaviorSubject(convertToParamMap({ cohortId: 'with' }));
      const withGroups: StaffRankingView = {
        ...zoned(),
        groupMembers: [{ id: 'g1', name: 'Equipo A', memberIds: ['s1', 's2'] }],
      };
      const fixture = TestBed.configureTestingModule({
        imports: [RankingPageComponent],
        providers: [
          provideSystemSettingsTesting(),
          provideRouter([]),
          provideSpanishI18n(),
          QUIET_MY_COURSES,
          ROADMAP_DATA_STUB,
          {
            provide: ActivatedRoute,
            useValue: { parent: { paramMap: params }, queryParamMap: of(convertToParamMap({})) },
          },
          {
            provide: RankingDataPort,
            useValue: {
              getRanking: (id: string): Observable<StaffRankingView> =>
                of(id === 'with' ? withGroups : { ...zoned(), groupMembers: [] }),
            },
          },
        ],
      }).createComponent(RankingPageComponent);
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;
      (fixture.componentInstance as unknown as { onGroupsMode(v: string): void }).onGroupsMode(
        'groups',
      );
      fixture.detectChanges();
      expect(el.querySelector('app-ranking-groups')).not.toBeNull();

      params.next(convertToParamMap({ cohortId: 'without' }));
      fixture.detectChanges();

      // No groups and no switch: the students ranking is back, not an empty view of groups.
      expect(el.querySelector('app-ranking-groups')).toBeNull();
      expect(el.querySelector('.ranking-toolbar generic-segmented')).toBeNull();
      expect(el.querySelectorAll('tbody tr:not(.cut):not(:has(.cut-rule))').length).toBeGreaterThan(
        0,
      );
    });

    it('offers no ranking of groups when the course has no groups', () => {
      const el = create(zoned());

      expect(el.querySelector('.ranking-toolbar generic-segmented')).toBeNull();
    });

    it('clears the filters from the bar, enabled only once something is filtered', () => {
      const fixture = TestBed.configureTestingModule({
        imports: [RankingPageComponent],
        providers: [
          provideSystemSettingsTesting(),
          provideRouter([]),
          provideSpanishI18n(),
          IN_COURSE,
          {
            provide: RankingDataPort,
            useValue: { getRanking: (): Observable<StaffRankingView> => of(zoned()) },
          },
        ],
      }).createComponent(RankingPageComponent);
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;
      const clear = (): HTMLButtonElement =>
        el.querySelector<HTMLButtonElement>('.ranking-toolbar .clear-filters button')!;
      const bodyRows = (): number =>
        el.querySelectorAll('tbody tr:not(.cut):not(:has(.cut-rule))').length;

      expect(clear().disabled).toBe(true);
      const page = fixture.componentInstance as unknown as {
        pressStanding(v: string, pressed: boolean): void;
      };
      page.pressStanding('promo', true);
      fixture.detectChanges();
      // What the stat counts: the two official candidates, not the third of the P90 zone, regular
      // because of its pending mandatory items.
      expect(bodyRows()).toBe(1);
      expect(clear().disabled).toBe(false);

      clear().click();
      fixture.detectChanges();
      expect(bodyRows()).toBe(4);
      expect(clear().disabled).toBe(true);
    });

    it('offers neither to a student', () => {
      const me = row(1, { zone: 'p90' });
      const view: StudentRankingView = {
        role: 'STUDENT',
        me,
        top3: [],
        bottom3: [],
        cutoffs: null,
        list: [me],
        totalEnrolled: 30,
      };
      const fixture = TestBed.configureTestingModule({
        imports: [RankingPageComponent],
        providers: [
          provideSystemSettingsTesting(),
          provideRouter([]),
          provideSpanishI18n(),
          IN_COURSE,
          {
            provide: RankingDataPort,
            useValue: { getRanking: (): Observable<StudentRankingView> => of(view) },
          },
        ],
      }).createComponent(RankingPageComponent);
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;

      expect(el.querySelector('.export-btn')).toBeNull();
      expect(el.querySelector('.clear-filters')).toBeNull();
    });
  });

  it('names the export after the course and the day, without accents or symbols', () => {
    expect(exportFileName('Programación IV — 2026', new Date(2026, 9, 21))).toBe(
      'ranking-programacion-iv-2026-2026-10-21',
    );
    expect(exportFileName(null, new Date(2026, 0, 5))).toBe('ranking-2026-01-05');
  });

  it('throws confetti over the podium for three seconds when the ranking opens', () => {
    signedInRole = 'STUDENT';
    vi.useFakeTimers();
    try {
      const el = create(staffOf(3), true);
      const fixture = TestBed.inject(ApplicationRef);

      expect(el.querySelector('app-confetti')).not.toBeNull();
      // The medals are emoji: the kit hides its decorative medal icon in the sober appearance.
      expect([...el.querySelectorAll('.podium3d-medal')].map(m => m.textContent?.trim())).toEqual([
        '🥇',
        '🥈',
        '🥉',
      ]);
      // The name, the XP and the detail are on the step.
      expect(el.querySelectorAll('.podium3d-name')).toHaveLength(3);
      expect(el.querySelectorAll('.podium3d-card')).toHaveLength(3);
      expect(el.querySelector('app-avatar-sprite')).toBeNull();
      // No mascot beside the podium.
      expect(el.querySelector('generic-mascot')).toBeNull();
      vi.advanceTimersByTime(3000);
      fixture.tick();
      expect(el.querySelector('app-confetti')).toBeNull();
    } finally {
      vi.useRealTimers();
    }
  });

  it('keeps staff on the table with the cutoffs in it', () => {
    const view = staffOf(10);
    view.rows[0] = { ...view.rows[0], zone: 'p90' };
    view.rows[9] = { ...view.rows[9], zone: 'p10' };
    view.cutoffs = { p90: 1, p10: 10 };
    const el = create(view);

    expect(el.querySelector('.rank-card')).toBeNull();
    expect(el.querySelector('generic-view-toggle')).toBeNull();
    expect(
      [...el.querySelectorAll('tr:has(.cut-rule)')].map(tr => tr.textContent?.trim()),
    ).toHaveLength(2);
  });

  it('shows the podium above the table too', () => {
    signedInRole = 'STUDENT';
    const el = create(staffOf(3), true);

    expect(el.querySelector('.staff-table')).not.toBeNull();
    expect(el.querySelectorAll('.podium3d-card')).toHaveLength(3);
  });

  describe('the tab as a 3D scene', () => {
    const toggle = (el: HTMLElement): HTMLButtonElement =>
      el.querySelector<HTMLButtonElement>('#ranking-panel-toggle')!;
    const panel = (el: HTMLElement): HTMLElement =>
      el.querySelector<HTMLElement>('#ranking-panel')!;

    it('takes the whole viewport while the course has a podium, with the list in a closed panel', () => {
      signedInRole = 'STUDENT';
      const el = create(staffOf(3), true);

      expect(el.classList).toContain('immersive');
      expect(el.getAttribute('data-shell-mode')).toBe('fullbleed');
      expect(el.querySelector('app-ranking-podium-3d')).not.toBeNull();
      // Closed, the panel can neither be reached with the keyboard nor read.
      expect(panel(el).hasAttribute('inert')).toBe(true);
      expect(toggle(el).getAttribute('aria-expanded')).toBe('false');
      expect(toggle(el).textContent).toContain('Ver ranking completo');
    });

    it('opens the panel from its button and closes it with Escape', () => {
      signedInRole = 'STUDENT';
      const el = create(staffOf(3), true);
      const app = TestBed.inject(ApplicationRef);

      toggle(el).click();
      app.tick();
      expect(toggle(el).getAttribute('aria-expanded')).toBe('true');
      expect(toggle(el).textContent).toContain('Cerrar ranking');
      expect(panel(el).hasAttribute('inert')).toBe(false);
      expect(panel(el).classList).toContain('open');

      panel(el).dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      app.tick();
      expect(toggle(el).getAttribute('aria-expanded')).toBe('false');
      expect(panel(el).hasAttribute('inert')).toBe(true);
    });

    it.each(['teacher', 'gestor', 'admin', null])(
      'keeps the 2D page when the archipelago link is used with role %s',
      role => {
        signedInRole = role;
        const el = create(staffOf(3), true);

        expect(el.classList).not.toContain('immersive');
        expect(el.hasAttribute('data-shell-mode')).toBe(false);
        expect(el.querySelector('app-ranking-podium-3d')).toBeNull();
        expect(toggle(el)).toBeNull();
        expect(el.querySelector('.scene-btn')).toBeNull();
        expect(panel(el).hasAttribute('inert')).toBe(false);
        expect(el.querySelectorAll('.rank-card-item, tbody tr').length).toBeGreaterThan(0);
      },
    );

    it('opens 3D from the archipelago after the course layout finishes loading', async () => {
      signedInRole = 'student';
      TestBed.configureTestingModule({
        providers: [
          provideSystemSettingsTesting(),
          provideSpanishI18n(),
          QUIET_MY_COURSES,
          ROADMAP_DATA_STUB,
          ...signedIn(),
          provideRouter([
            { path: 'trophy', redirectTo: 'courses/first/ranking' },
            {
              path: 'courses/:cohortId',
              component: DelayedCourseLayout,
              children: [{ path: 'ranking', component: RankingPageComponent }],
            },
          ]),
          {
            provide: RankingDataPort,
            useValue: { getRanking: (): Observable<StaffRankingView> => of(staffOf(3)) },
          },
        ],
      });
      const harness = await RouterTestingHarness.create();
      const router = TestBed.inject(Router);

      await router.navigateByUrl('/trophy', { info: ARCHIPELAGO_RANKING_NAVIGATION });
      expect(router.currentNavigation()).toBeNull();
      expect(harness.routeNativeElement?.querySelector('app-ranking-podium-3d')).toBeNull();
      const layout = harness.routeDebugElement?.componentInstance as DelayedCourseLayout;
      layout.courseLoaded.set(true);
      harness.detectChanges();
      expect(harness.routeNativeElement?.querySelector('app-ranking-podium-3d')).not.toBeNull();

      await harness.navigateByUrl('/courses/second/ranking', DelayedCourseLayout);
      expect(harness.routeNativeElement?.querySelector('app-ranking-podium-3d')).toBeNull();
      expect(harness.routeNativeElement?.querySelector('.scene-btn button')).not.toBeNull();
    });

    it('starts in 2D even if the browser still has a legacy 3D preference', () => {
      signedInRole = 'student';
      localStorage.setItem('tpi.view.ranking.scene', 'true');
      sessionStorage.setItem('tpi.ranking.openScene', '1');
      try {
        const el = create(staffOf(3));
        expect(el.querySelector('app-ranking-podium-3d')).toBeNull();
        expect(el.querySelector('.scene-btn button')).not.toBeNull();
      } finally {
        localStorage.removeItem('tpi.view.ranking.scene');
        sessionStorage.removeItem('tpi.ranking.openScene');
      }
    });

    it('gives a student the plain page with a way to the scene, and back', () => {
      signedInRole = 'student';
      const el = create(staffOf(3));
      const app = TestBed.inject(ApplicationRef);

      expect(el.classList).not.toContain('immersive');
      el.querySelector<HTMLButtonElement>('.scene-btn button')!.click();
      app.tick();
      expect(el.classList).toContain('immersive');

      el.querySelector<HTMLButtonElement>('.podium3d-back')!.click();
      app.tick();
      expect(el.classList).not.toContain('immersive');
      expect(localStorage.getItem('tpi.view.ranking.scene')).toBeNull();
    });

    it('keeps the classic page when nobody is ranked yet', () => {
      const el = create(staffOf(0));

      expect(el.classList).not.toContain('immersive');
      expect(el.hasAttribute('data-shell-mode')).toBe(false);
      expect(el.querySelector('app-ranking-podium-3d')).toBeNull();
    });
  });

  it('keeps the search and the state filter for staff', () => {
    const el = create(staffOf(3));

    expect(el.querySelector('.ranking-toolbar generic-search-field')).not.toBeNull();
    expect(el.querySelector('.ranking-toolbar')?.getAttribute('role')).toBe('search');
    expect([...el.querySelectorAll('thead th')][1].querySelector('button')).not.toBeNull();
  });

  it('marks with an icon which criterion settled each XP tie (HU-25)', () => {
    const rows = [
      row(1, { xpTotal: 900, tiebreak: 'badges' }),
      row(2, { xpTotal: 900, tiebreak: 'badges' }),
      row(3, { xpTotal: 700, tiebreak: 'lostLives' }),
      row(4, { xpTotal: 700, tiebreak: 'lostLives' }),
      row(5, { xpTotal: 500, tiebreak: 'completedExercises' }),
      row(6, { xpTotal: 500, tiebreak: 'completedExercises' }),
    ];
    const el = create({ role: 'TEACHER', rows, cutoffs: null, totalEnrolled: 6 });
    const notes = [...el.querySelectorAll('tbody .place-mark')].map(note =>
      note.textContent?.trim(),
    );

    expect(notes).toEqual([
      'Desempate por insignias',
      'Desempate por insignias',
      'Desempate por vidas perdidas',
      'Desempate por vidas perdidas',
      'Desempate por ejercicios',
      'Desempate por ejercicios',
    ]);
  });

  it('shows no tiebreak mark on rows that are not tied on XP', () => {
    const rows = [row(1, { tiebreak: null }), row(2), row(3, { tiebreak: 'badges' })];
    const el = create({ role: 'TEACHER', rows, cutoffs: null, totalEnrolled: 3 });
    const bodyRows = [...el.querySelectorAll('tbody tr:not(.cut):not(:has(.cut-rule))')];

    expect(bodyRows[0].querySelector('.place-mark')).toBeNull();
    expect(bodyRows[1].querySelector('.place-mark')).toBeNull();
    expect(bodyRows[2].querySelector('.place-mark')?.textContent).toContain(
      'Desempate por insignias',
    );
  });

  it('writes every place as an ordinal with the mark slot always reserved', () => {
    const rows = [
      row(1, { xpTotal: 900, tiebreak: 'lostLives' }),
      row(2, { xpTotal: 900, tiebreak: 'shared' }),
      row(12),
    ];
    const el = create({ role: 'TEACHER', rows, cutoffs: null, totalEnrolled: 12 });
    const places = [...el.querySelectorAll('tbody app-ranking-place')];

    expect(places.map(p => p.querySelector('.place-number')?.textContent?.trim())).toEqual([
      '1.º',
      '2.º',
      '12.º',
    ]);
    // The slot exists on every row, with or without a mark, so no number moves.
    for (const place of places) expect(place.querySelectorAll('.place-slot')).toHaveLength(1);
    expect(places[0].querySelector('.place-mark')?.textContent).toContain(
      'Desempate por vidas perdidas',
    );
    expect(places[1].querySelector('.place-mark')?.textContent).toContain('Puesto compartido');
    expect(places[2].querySelectorAll('.place-mark')).toHaveLength(0);
  });

  it('keeps a shared backend position and marks it with an icon beside the place', () => {
    const rows = [
      row(1, { studentId: 'a', lastName: 'Uno', xpTotal: 900, tiebreak: 'shared' }),
      row(1, { studentId: 'b', lastName: 'Dos', xpTotal: 900, tiebreak: 'shared' }),
      row(3),
    ];
    const el = create({ role: 'TEACHER', rows, cutoffs: null, totalEnrolled: 3 });
    const bodyRows = [...el.querySelectorAll('tbody tr:not(.cut):not(:has(.cut-rule))')];

    expect(bodyRows).toHaveLength(3);
    expect(bodyRows[0].textContent).toContain('Ana Uno');
    expect(bodyRows[1].textContent).toContain('Ana Dos');
    expect(bodyRows.map(r => r.querySelector('td')?.textContent?.match(/\d+/)?.[0])).toEqual([
      '1',
      '1',
      '3',
    ]);
    // The shared place is marked beside the number, not as a text chip under the name.
    expect(el.querySelector('tbody')?.textContent).not.toContain('Desempate');
    expect(bodyRows[0].querySelector('td .place-mark')?.textContent).toContain('Puesto compartido');
    expect(bodyRows[1].querySelector('td .place-mark')).not.toBeNull();
    expect(bodyRows[2].querySelector('.place-mark')).toBeNull();
  });

  it('uses the server row number for a tied student on a staff page', () => {
    const tied = row(16, { displayPosition: 21, tiebreak: 'shared', percentile: 32 });
    const el = create({
      ...staffOf(0),
      rows: [tied],
      totalEnrolled: 22,
      page: { page: 1, size: 20, totalElements: 22, totalPages: 2 },
    });
    const place = el.querySelector('tbody app-ranking-place');

    expect(place?.querySelector('.place-number')?.textContent?.trim()).toBe('21.º');
    expect(place?.querySelector('.place-mark')?.textContent).toContain('Empate en el puesto 16');
  });

  it('shows the tiebreak mark on the anonymous rows and on the own row of the student view', () => {
    const anon = (i: number, over: Partial<RankingRow> = {}): RankingAnonRow => {
      const { studentId, name, lastName, fileNumber, ...rest } = row(i, over);
      void [studentId, name, lastName, fileNumber];
      return { ...rest, pseudonym: `Estudiante #0${i}` };
    };
    const me = row(2, { xpTotal: 900, tiebreak: 'completedExercises' });
    const view: StudentRankingView = {
      role: 'STUDENT',
      me,
      top3: [],
      bottom3: [],
      cutoffs: null,
      list: [anon(1, { xpTotal: 900, tiebreak: 'completedExercises' }), me, anon(3)],
      totalEnrolled: 3,
    };
    TestBed.configureTestingModule({
      imports: [RankingPageComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        IN_COURSE,
        {
          provide: RankingDataPort,
          useValue: { getRanking: (): Observable<StudentRankingView> => of(view) },
        },
      ],
    });
    const fixture = TestBed.createComponent(RankingPageComponent);
    fixture.detectChanges();
    const bodyRows = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll(
        'tbody tr:not(.cut):not(:has(.cut-rule))',
      ),
    ];

    expect(bodyRows[0].textContent).toContain('Alumno oculto');
    expect(bodyRows[0].textContent).not.toContain('Estudiante #01');
    expect(bodyRows[0].querySelector('.place-mark')?.textContent).toContain(
      'Desempate por ejercicios',
    );
    expect(isOwnRow(bodyRows[1])).toBe(true);
    expect(bodyRows[1].querySelector('.place-mark')?.textContent).toContain(
      'Desempate por ejercicios',
    );
    expect(bodyRows[2].querySelector('.place-mark')).toBeNull();
  });

  it('explains promotion and the tiebreak order to staff too, in the help of the title', () => {
    const el = create({ role: 'TEACHER', rows: [row(1)], cutoffs: null, totalEnrolled: 30 });

    // No promotion card for anyone: the help next to the title has the rules and the tiebreak.
    expect(el.querySelector('.promo-overview-card')).toBeNull();
    expect(el.querySelector('.page-header .title-row app-help-hint')).not.toBeNull();
    // The old notes below the table repeated the help: they are gone.
    expect(el.querySelector('p.foot')).toBeNull();
  });

  it('shows no zones, no state column and says why, with fewer than 10 enrolled', () => {
    const rows = [row(1), row(2), row(3)];
    const el = create({ role: 'TEACHER', rows, cutoffs: null, totalEnrolled: 6 });
    const headers = headerLabels(el);

    expect(el.querySelectorAll('tr:has(.cut-rule)').length).toBe(0);
    expect(headers).not.toContain('Estado');
    // Neither the columns nor the rows of the compact table carry zone/state data (RF-RNK-09).
    expect(el.querySelector('.staff-table')?.textContent).not.toContain('Regulares');
    expect(el.querySelector('.zones-off')?.textContent).toContain('menos de 10 inscriptos');
  });

  it('paginates by 20 rows', () => {
    const rows = Array.from({ length: 25 }, (_, i) => row(i + 1));
    const el = create({ role: 'TEACHER', rows, cutoffs: null, totalEnrolled: 25 });

    expect(el.querySelectorAll('tbody tr:not(.cut):not(:has(.cut-rule))').length).toBe(20);
  });

  it('shows one spinner, announced once, while the ranking loads', async () => {
    signedInRole = 'STUDENT';
    const ranking = new Subject<StaffRankingView>();
    TestBed.configureTestingModule({
      imports: [RankingPageComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        IN_COURSE,
        ...signedIn(),
        {
          provide: RankingDataPort,
          useValue: { getRanking: (): Observable<StaffRankingView> => ranking },
        },
      ],
    });
    mockArchipelagoNavigation();
    const fixture = TestBed.createComponent(RankingPageComponent);
    const el = fixture.nativeElement as HTMLElement;
    // The loader brings three.js with it and its block is deferred: the first import of that code
    // in a process takes longer than the wait below when many files run at once. Importing it here,
    // under the timeout of the whole test, leaves the block's own import answered from the cache.
    await import('../../../roadmap/ui/avatar-run-loader/avatar-run-loader.component');
    fixture.detectChanges();
    // The loader is a deferred block: its code arrives after the first pass.
    await vi.waitFor(() => {
      fixture.detectChanges();
      expect(el.querySelectorAll('app-avatar-run-loader')).toHaveLength(1);
    });
    expect(el.querySelector('table')).toBeNull();
    expect(el.querySelector('app-avatar-run-loader p[role="status"]')?.textContent?.trim()).toBe(
      'Cargando el ranking...',
    );

    ranking.next({
      role: 'TEACHER',
      rows: [row(1), row(2), row(3)],
      cutoffs: null,
      totalEnrolled: 3,
    });
    fixture.detectChanges();

    // The spinner stays, now over the page, until the podium has its scene and figures.
    expect(el.querySelector('.page-loading:not(.page-loading-cover)')).toBeNull();
    expect(el.querySelectorAll('generic-spinner')).toHaveLength(1);
    expect(el.querySelectorAll('tbody tr:not(.cut):not(:has(.cut-rule))')).toHaveLength(3);
  });

  it.each([
    ['forbidden', 'No tenés acceso a este ranking', 'Solo pueden verlo', false],
    ['notFound', 'No encontramos este curso', 'Revisá el enlace', false],
    [
      'unavailable',
      'El ranking no está disponible ahora',
      'Uno de los servicios no responde',
      true,
    ],
    ['network', 'No pudimos traer el ranking', 'Revisá tu conexión', true],
    ['unknown', 'No pudimos traer el ranking', 'Algo salió mal', true],
  ] as const)('explains a %s failure and offers a way out (T-45.7)', (kind, title, body, retry) => {
    const state = fail(new RankingLoadError(kind)).querySelector('generic-empty-state');

    expect(state?.textContent).toContain(title);
    expect(state?.textContent).toContain(body);
    expect(state?.querySelector('generic-button') !== null).toBe(retry);
    // Without a retry, the way out is the course picker.
    expect(state?.querySelector('a[href="/ranking"]') !== null).toBe(!retry);
  });

  it('shows an error that is not a ranking failure as unknown', () => {
    expect(fail(new Error('boom')).textContent).toContain('Algo salió mal');
  });

  describe('incomplete identities of the staff view', () => {
    it('warns that names, file numbers or groups are missing, without hiding the table', () => {
      const el = create({ ...staffOf(1), identityIncomplete: true });

      expect(el.querySelector('generic-callout.identity-notice')?.textContent).toContain(
        'No pudimos leer los nombres',
      );
    });

    it('says nothing when the identities were read', () => {
      const el = create({ ...staffOf(1), identityIncomplete: false });

      expect(el.querySelector('generic-callout.identity-notice')).toBeNull();
    });
  });

  describe('data notice (T-45.7)', () => {
    // A fixed instant: the configured zone defines today.
    const NOW = new Date('2026-10-16T15:00:00Z');

    function notice(el: HTMLElement): string {
      return el.querySelector('generic-callout.data-notice')?.textContent ?? '';
    }

    beforeEach(() => {
      vi.useFakeTimers({ toFake: ['Date'] });
      vi.setSystemTime(NOW);
    });
    afterEach(() => vi.useRealTimers());

    it('shows none for a fresh ranking', () => {
      const el = create({ ...staffOf(1), dataStatus: 'FRESH', generatedAt: NOW.toISOString() });

      expect(el.querySelector('generic-callout.data-notice')).toBeNull();
    });

    it('warns that some data is missing when the ranking is degraded', () => {
      expect(notice(create({ ...staffOf(1), dataStatus: 'DEGRADED' }))).toContain(
        'Faltan algunos datos',
      );
    });

    it('translates the degraded notice again when the language changes', async () => {
      const i18n = new TaggedI18n();
      TestBed.configureTestingModule({
        imports: [RankingPageComponent],
        providers: [
          provideSystemSettingsTesting(),
          provideRouter([]),
          { provide: I18nPort, useValue: i18n },
          IN_COURSE,
          {
            provide: RankingDataPort,
            useValue: {
              getRanking: (): Observable<StaffRankingView> =>
                of({ ...staffOf(1), dataStatus: 'DEGRADED' }),
            },
          },
        ],
      });
      const fixture = TestBed.createComponent(RankingPageComponent);
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;
      expect(notice(el)).toContain('[es] Faltan algunos datos');

      await i18n.setLang('en');
      fixture.detectChanges();

      expect(notice(el)).toContain('[en]');
    });

    it('tells the time of a stale ranking saved today', () => {
      const generatedAt = '2026-10-16T04:15:00Z';

      expect(notice(create({ ...staffOf(1), dataStatus: 'STALE', generatedAt }))).toContain(
        'Datos guardados: 01:15.',
      );
    });

    it('uses the configured day to decide today and updates to a 12-hour clock', () => {
      vi.setSystemTime(new Date('2026-10-17T01:00:00Z'));
      const el = create({
        ...staffOf(1),
        dataStatus: 'STALE',
        generatedAt: '2026-10-16T23:30:00Z',
      });
      expect(notice(el)).toContain('Datos guardados: 20:30.');
      TestBed.inject(SystemSettingsService).update('SYS-03', 'yyyy-MM-dd hh:mm a').subscribe();
      TestBed.inject(ApplicationRef).tick();
      expect(notice(el)).toContain('Datos guardados: 08:30');
      expect(notice(el)).not.toContain('20:30');
    });

    it('tells the date and time of a stale ranking saved another day', () => {
      const generatedAt = '2026-10-14T23:05:00Z';

      expect(notice(create({ ...staffOf(1), dataStatus: 'STALE', generatedAt }))).toContain(
        'Datos guardados: 14/10/2026 20:05.',
      );
    });

    it.each([undefined, 'not-a-date'])(
      'still warns about a stale ranking whose time is %s',
      generatedAt => {
        expect(notice(create({ ...staffOf(1), dataStatus: 'STALE', generatedAt }))).toContain(
          'Se muestran datos guardados',
        );
      },
    );
  });

  it('keeps the rows in their places, with no zone pulled ahead', () => {
    // The 1st lost a life: it stays 1st, a regular above the candidate 2nd.
    const rows = [
      row(1, { lostLives: 1 }),
      row(2),
      ...Array.from({ length: 8 }, (_, i) => row(i + 3)),
    ];
    const el = create({ role: 'TEACHER', rows, cutoffs: null, totalEnrolled: 20 });
    // The first cell also carries the hidden name of the tone of the row.
    const places = [...el.querySelectorAll('tbody tr:not(:has(.cut-rule)) td:first-child')].map(
      td => cellText(td),
    );

    expect(places.slice(0, 3)).toEqual(['1', '2', '3']);
    expect(el.querySelectorAll('tr:has(.cut-rule)')).toHaveLength(0);
  });

  it('refetches from the first page when :courseId changes', () => {
    const params = new BehaviorSubject(convertToParamMap({ cohortId: 'a' }));
    const staff = (n: number): StaffRankingView => ({
      role: 'TEACHER',
      rows: Array.from({ length: n }, (_, i) => row(i + 1)),
      cutoffs: null,
      totalEnrolled: n,
    });
    const getRanking = vi.fn((id: string, _group?: string | null) =>
      of(id === 'a' ? staff(25) : staff(3)),
    );
    TestBed.configureTestingModule({
      imports: [RankingPageComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        QUIET_MY_COURSES,
        ROADMAP_DATA_STUB,
        {
          provide: ActivatedRoute,
          useValue: { parent: { paramMap: params }, queryParamMap: of(convertToParamMap({})) },
        },
        { provide: RankingDataPort, useValue: { getRanking } },
      ],
    });
    const fixture = TestBed.createComponent(RankingPageComponent);
    const page = internals(fixture.componentInstance);
    fixture.detectChanges();
    page.page.set(2);

    params.next(convertToParamMap({ cohortId: 'b' }));
    fixture.detectChanges();

    expect(getRanking).toHaveBeenCalledWith(
      'b',
      null,
      expect.objectContaining({ page: 0, size: 20, sort: 'pos,asc' }),
    );
    expect(page.page()).toBe(0);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('tbody tr:not(.cut):not(:has(.cut-rule))').length).toBe(3);
  });

  it('retries the fetch from the error state', () => {
    const ok: StaffRankingView = {
      role: 'TEACHER',
      rows: [row(1)],
      cutoffs: null,
      totalEnrolled: 1,
    };
    const getRanking = vi
      .fn()
      .mockReturnValueOnce(throwError(() => new Error('boom')))
      .mockReturnValue(of(ok));
    TestBed.configureTestingModule({
      imports: [RankingPageComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        IN_COURSE,
        { provide: RankingDataPort, useValue: { getRanking } },
      ],
    });
    const fixture = TestBed.createComponent(RankingPageComponent);
    const el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    expect(el.textContent).toContain('No pudimos traer el ranking');

    internals(fixture.componentInstance).retry();
    fixture.detectChanges();

    expect(getRanking).toHaveBeenCalledTimes(2);
    expect(el.textContent).toContain('Ana N1');
  });

  it('shows a student the first three, their own place and the last three, with the gaps', () => {
    const anon = (i: number): RankingAnonRow => {
      const { studentId, name, lastName, fileNumber, ...rest } = row(i);
      void [studentId, name, lastName, fileNumber];
      return { ...rest, pseudonym: `P${i}` };
    };
    const list = Array.from({ length: 15 }, (_, i) => (i === 7 ? row(i + 1) : anon(i + 1)));
    const view: StudentRankingView = {
      role: 'STUDENT',
      me: row(8),
      top3: [],
      bottom3: [],
      cutoffs: null,
      list,
      totalEnrolled: 15,
    };
    TestBed.configureTestingModule({
      imports: [RankingPageComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        IN_COURSE,
        {
          provide: RankingDataPort,
          useValue: { getRanking: (): Observable<StudentRankingView> => of(view) },
        },
      ],
    });
    const fixture = TestBed.createComponent(RankingPageComponent);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const shown = [...el.querySelectorAll('tbody tr:not(:has(.cut-rule))')].map(tr =>
      tr.querySelector('.rank-gap') ? '…' : cellText(tr.querySelector('td')),
    );

    expect(shown).toEqual(['1', '2', '3', '…', '8', '…', '13', '14', '15']);
    expect(el.querySelector('generic-pagination')).toBeNull();
    expect(el.textContent).not.toContain('Cerca de mí');
    expect(el.textContent).not.toContain('Ir a mi posición');
  });
});

describe('RankingPageComponent without a course (sidebar entry)', () => {
  const getRanking = vi.fn();
  const course = (id: string, courseBaseName: string): object => ({ id, courseBaseName });

  async function open(
    courses: object[] | 'fail',
  ): Promise<{ el: HTMLElement; navigate: unknown; quiet: boolean }> {
    getRanking.mockReset();
    getRanking.mockReturnValue(
      of({
        role: 'TEACHER',
        rows: [],
        cutoffs: null,
        totalEnrolled: 0,
        availableGroups: [],
        rankingOrder: 'XP',
        roadmapId: null,
        dataStatus: 'OK',
        generatedAt: '',
      }),
    );
    TestBed.configureTestingModule({
      imports: [RankingPageComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        provideHttpClient(),
        provideHttpClientTesting(),
        ROADMAP_DATA_STUB,
        {
          provide: ActivatedRoute,
          useValue: {
            parent: { paramMap: of(convertToParamMap({})) },
            queryParamMap: of(convertToParamMap({})),
          },
        },
        { provide: RankingDataPort, useValue: { getRanking } },
      ],
    });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(RankingPageComponent);
    fixture.detectChanges();
    TestBed.tick();
    const request = TestBed.inject(HttpTestingController).expectOne(req =>
      req.url.endsWith('/course/course-cohorts/me?page=0&size=100'),
    );
    const quiet = request.request.context.get(SKIP_ERROR_TOAST);
    if (courses === 'fail') {
      request.flush({}, { status: 503, statusText: 'Service Unavailable' });
    } else {
      request.flush({ content: courses });
    }
    await fixture.whenStable();
    fixture.detectChanges();
    return { el: fixture.nativeElement as HTMLElement, navigate, quiet };
  }

  it('asks for the courses quietly and shows its own error, with a retry, when they fail', async () => {
    const { el, quiet } = await open('fail');

    expect(quiet).toBe(true);
    const error = el.querySelector('app-error-state');
    expect(error?.querySelector('[role="alert"]')).not.toBeNull();
    expect(error?.textContent).toContain('No pudimos traer tus cursos');
    expect(error?.textContent).toContain('Reintentar');
  });

  it('lists the courses of the user to pick one and reads their zone counts', async () => {
    const { el } = await open([
      course('c-1', 'Programación IV'),
      course('c-2', 'Programación III'),
    ]);

    // Each course is a card: the whole card links to the ranking. Same year (none here), so
    // they come by name.
    const links = [...el.querySelectorAll<HTMLAnchorElement>('app-ranking-course-picker a.course')];
    expect(links.map(a => a.getAttribute('href'))).toEqual([
      '/courses/c-2/ranking',
      '/courses/c-1/ranking',
    ]);
    const titles = [...el.querySelectorAll('app-ranking-course-picker .course-title')].map(t =>
      t.textContent?.trim(),
    );
    expect(titles).toEqual(['Programación III', 'Programación IV']);
    expect(getRanking).toHaveBeenCalledTimes(2);
  });

  it('opens the ranking of the only course straight away', async () => {
    const { navigate } = await open([course('c-9', 'Programación IV')]);

    expect(navigate).toHaveBeenCalledWith(['/courses', 'c-9', 'ranking'], { replaceUrl: true });
  });

  it('explains that the ranking needs a course when the user has none', async () => {
    const { el, navigate } = await open([]);

    expect(el.textContent).toContain('Todavía no estás en ningún curso');
    expect(navigate).not.toHaveBeenCalled();
  });
});

describe('RankingPageComponent — row detail (RF-RNK-07)', () => {
  function createWithDetail(
    view: StaffRankingView,
    maxLives: number | null = 5,
  ): {
    el: HTMLElement;
    detectChanges: () => void;
  } {
    TestBed.configureTestingModule({
      imports: [RankingPageComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        IN_COURSE,
        {
          provide: RankingDataPort,
          useValue: {
            getRanking: (): Observable<StaffRankingView> => of(view),
            getCurrentLives: (): Observable<number> => of(2),
            getAccount: (): Observable<{ maxLives: number | null; coins: number | null }> =>
              of({ maxLives: maxLives, coins: 40 }),
          },
        },
        {
          provide: AuthService,
          useValue: { currentUser: signal({ id: 'teacher', role: 'professor', name: 'Profe' }) },
        },
        {
          provide: BadgesDataPort,
          useValue: {
            getStudentBadges: (): Observable<{ earned: never[]; pending: never[] }> =>
              of({ earned: [], pending: [] }),
          },
        },
        {
          provide: RoadmapDataPort,
          useValue: {
            getProgress: (): Observable<{ currentStreak: number; maxStreak: number }> =>
              of({ currentStreak: 0, maxStreak: 0 }),
          },
        },
      ],
    });
    const fixture = TestBed.createComponent(RankingPageComponent);
    fixture.detectChanges();
    return {
      el: fixture.nativeElement as HTMLElement,
      detectChanges: () => fixture.detectChanges(),
    };
  }

  it('opens the detail of a row in a side drawer from its name, and closes it', () => {
    const rows = [row(1, { fileNumber: '4321', completedExercises: 7 }), row(2)];
    const { el, detectChanges } = createWithDetail({
      role: 'TEACHER',
      rows,
      cutoffs: null,
      totalEnrolled: 2,
    });
    expect(el.querySelector('app-ranking-detail')).toBeNull();

    const open = el.querySelector<HTMLButtonElement>('tbody .who-open');
    expect(open?.getAttribute('aria-label')).toBe('Ver detalle de Ana N1');
    open!.click();
    detectChanges();

    const drawer = el.querySelector('generic-drawer [role="dialog"]');
    expect(drawer?.getAttribute('aria-label')).toBe('Detalle del ranking');
    const detail = el.querySelector('app-ranking-detail');
    expect(detail?.textContent).toContain('Ana N1');
    expect(detail?.textContent).toContain('Legajo 4321');
    expect(detail?.textContent).toContain('Promoción al cierre');
    expect(detail?.querySelector('.rk-detail-closing generic-card')).not.toBeNull();
    expect(detail?.querySelector('.rk-detail-metrics generic-data-list')).not.toBeNull();
    expect(detail?.textContent).toContain('Nivel');
    expect(detail?.textContent).toMatch(/Posición en la tabla\s+01\s*\/\s*2/);
    expect(detail?.textContent).not.toContain('Puesto oficial compartido');
    // Lives come from the student's progress, out of the course's PAR-12 (5 here, not a fixed 3).
    const lives = detail?.querySelector('generic-data-list');
    expect(lives?.textContent).toContain('Vidas');
    // The hearts of the kit, as on the course card, and "2/5" next to them.
    expect(lives?.querySelector('.rk-detail-hearts generic-progress')).not.toBeNull();
    expect(lives?.querySelector('.rk-detail-hearts')?.textContent?.trim()).toBe('2/5');
    // The coins come from the same account (RF-RNK-07).
    expect(lives?.textContent).toContain('Monedas');
    expect(lives?.querySelector('generic-coin-counter')?.textContent).toContain('40');
    // The promotion conditions replace the percentile: each one says if it is met.
    expect(detail?.textContent).toContain('Condiciones para habilitar P90');
    expect(detail?.textContent).toContain('Desafíos obligatorios superados');
    expect(detail?.querySelectorAll('.rk-detail-checklist li').length).toBe(2);
    expect(detail?.textContent).not.toContain('Percentil');

    el.querySelector<HTMLButtonElement>('button[aria-label="Cerrar detalle"]')!.click();
    detectChanges();
    expect(el.querySelector('app-ranking-detail')).toBeNull();
  });

  it('shows the lives alone when the course maximum is not known, never a made-up one', () => {
    const { el, detectChanges } = createWithDetail(
      { role: 'TEACHER', rows: [row(1)], cutoffs: null, totalEnrolled: 1 },
      null,
    );
    el.querySelector<HTMLButtonElement>('tbody .who-open')!.click();
    detectChanges();

    const lives = el.querySelector('app-ranking-detail generic-data-list');
    expect(lives?.textContent).toContain('Vidas');
    expect(lives?.textContent).toContain('2');
    // No hearts out of a made-up maximum.
    expect(lives?.querySelector('.rk-detail-hearts')).toBeNull();
  });
});

describe('RankingPageComponent — streak fetch for the open row (HU-73, T-73.3)', () => {
  /**
   * The page (a smart component) owns the streak read; the presentational detail only renders it,
   * and only on the student's own row. Mounts the page with a spied `getProgress` and the given
   * session, opens the first row and returns the spy.
   */
  function openFirstRow(
    view: StaffRankingView | StudentRankingView,
    currentUserId: string | null,
    role: string,
  ): ReturnType<typeof vi.fn> {
    const getProgress = vi.fn((): Observable<{ currentStreak: number; maxStreak: number }> =>
      of({ currentStreak: 4, maxStreak: 9 }),
    );
    TestBed.configureTestingModule({
      imports: [RankingPageComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        IN_COURSE,
        ROADMAP_DATA_STUB,
        {
          provide: RankingDataPort,
          useValue: {
            getRanking: (): Observable<StaffRankingView | StudentRankingView> => of(view),
            getCurrentLives: (): Observable<number> => of(2),
            getAccount: (): Observable<{ maxLives: number | null; coins: number | null }> =>
              of({ maxLives: 5, coins: 40 }),
          },
        },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal(
              currentUserId ? { id: currentUserId, role, name: 'Ana', lastName: 'N1' } : null,
            ),
          },
        },
        {
          provide: BadgesDataPort,
          useValue: {
            getStudentBadges: (): Observable<{ earned: unknown[]; pending: unknown[] }> =>
              of({ earned: [], pending: [] }),
          },
        },
        { provide: RoadmapDataPort, useValue: { getProgress } },
      ],
    });
    const fixture = TestBed.createComponent(RankingPageComponent);
    fixture.detectChanges();
    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('tbody .who-open')!
      .click();
    fixture.detectChanges();
    return getProgress;
  }

  it('takes the lives of the own row from its progress, asked with a group of the student', () => {
    // A student in more than one group gets 400 without one: lives and streak came empty.
    const getProgress = vi.fn(
      (): Observable<{ currentStreak: number; maxStreak: number; currentLives: number }> =>
        of({ currentStreak: 4, maxStreak: 9, currentLives: 1 }),
    );
    const getCurrentLives = vi.fn((): Observable<number> => of(3));
    const view: StudentRankingView = {
      role: 'STUDENT',
      me: row(1),
      top3: [],
      bottom3: [],
      cutoffs: null,
      list: [row(1)],
      totalEnrolled: 1,
      availableGroups: [
        { id: 'g-1', name: 'Comisión 1' },
        { id: 'g-2', name: 'Comisión 2' },
      ],
    };
    TestBed.configureTestingModule({
      imports: [RankingPageComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        IN_COURSE,
        {
          provide: RankingDataPort,
          useValue: {
            getRanking: (): Observable<StudentRankingView> => of(view),
            getCurrentLives,
            getAccount: (): Observable<{ maxLives: number | null; coins: number | null }> =>
              of({ maxLives: 5, coins: 40 }),
          },
        },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 's1', role: 'student', name: 'Ana', lastName: 'N1' }),
          },
        },
        {
          provide: BadgesDataPort,
          useValue: {
            getStudentBadges: (): Observable<{ earned: unknown[]; pending: unknown[] }> =>
              of({ earned: [], pending: [] }),
          },
        },
        { provide: RoadmapDataPort, useValue: { getProgress } },
      ],
    });
    const fixture = TestBed.createComponent(RankingPageComponent);
    fixture.detectChanges();
    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('tbody .who-open')!
      .click();
    fixture.detectChanges();
    const page = fixture.componentInstance as unknown as {
      selectedRow(): { lives: number | null } | null;
    };

    expect(getProgress).toHaveBeenCalledWith('s1', 'c-1', 'g-1');
    expect(getCurrentLives).not.toHaveBeenCalled();
    expect(page.selectedRow()?.lives).toBe(1);
  });

  it('reads the progress only for the student’s own row, and hands the streak to the detail', () => {
    const view: StudentRankingView = {
      role: 'STUDENT',
      me: row(1),
      top3: [],
      bottom3: [],
      cutoffs: null,
      list: [row(1)],
      totalEnrolled: 1,
    };

    const getProgress = openFirstRow(view, 's1', 'student');

    expect(getProgress).toHaveBeenCalledWith('s1', 'c-1', undefined);
  });

  it('does not read the progress of another row a student opens: the streak is the student’s own', () => {
    const view: StudentRankingView = {
      role: 'STUDENT',
      me: row(1),
      top3: [],
      bottom3: [],
      cutoffs: null,
      list: [row(2)],
      totalEnrolled: 2,
    };

    const getProgress = openFirstRow(view, 's1', 'student');

    expect(getProgress).not.toHaveBeenCalled();
  });
});

describe('RankingPageComponent — group filter (T-45.9)', () => {
  const GROUPS = [
    { id: 'g-1', name: 'Comisión 1K1' },
    { id: 'g-2', name: 'Comisión 1K2' },
  ];

  /** The groups of the course as Courses brings them: g-1 has s1..s3, g-2 has s4..s25. */
  function membersOf(groups: { id: string; name: string }[]): RankingGroupMembers[] {
    return groups.map(group => ({
      ...group,
      memberIds:
        group.id === 'g-1' ? ['s1', 's2', 's3'] : Array.from({ length: 22 }, (_, i) => `s${i + 4}`),
    }));
  }

  function createWithFilter(options: {
    groups?: { id: string; name: string }[];
    queryGroup?: string | null;
    ranking$?: Observable<StaffRankingView>;
  }): {
    fixture: import('@angular/core/testing').ComponentFixture<RankingPageComponent>;
    el: HTMLElement;
    router: Router;
    route: ActivatedRoute;
    getRanking: Mock<RankingDataPort['getRanking']>;
    queryParamSubject: BehaviorSubject<import('@angular/router').ParamMap>;
  } {
    const params: Record<string, string> = {};
    if (options.queryGroup) {
      params['group'] = options.queryGroup;
    }
    const queryParamSubject = new BehaviorSubject(convertToParamMap(params));
    const getRanking = vi.fn<RankingDataPort['getRanking']>((_id, group) => {
      const view = staffOf(group === 'g-1' ? 3 : group === 'g-2' ? 22 : 25);
      const official =
        group === 'g-2'
          ? {
              ...view,
              cutoffs: { p90: 2, p10: 0 },
              rows: view.rows.map((item, index) =>
                index < 2
                  ? {
                      ...item,
                      percentile: index === 0 ? 100 : 95,
                      zone: 'p90' as const,
                      rankingState: 'candidate' as const,
                    }
                  : item,
              ),
            }
          : view;
      return options.ranking$ ?? of({ ...official, groupMembers: membersOf(options.groups ?? []) });
    });
    TestBed.configureTestingModule({
      imports: [RankingPageComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        QUIET_MY_COURSES,
        ROADMAP_DATA_STUB,
        {
          provide: ActivatedRoute,
          useValue: {
            parent: { paramMap: of(convertToParamMap({ cohortId: 'c-1' })) },
            queryParamMap: queryParamSubject.asObservable(),
          },
        },
        {
          provide: RankingDataPort,
          useValue: { getRanking },
        },
      ],
    });
    const router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const route = TestBed.inject(ActivatedRoute);
    const fixture = TestBed.createComponent(RankingPageComponent);
    fixture.detectChanges();
    return {
      fixture,
      el: fixture.nativeElement as HTMLElement,
      router,
      route,
      getRanking,
      queryParamSubject,
    };
  }

  it('does not display the group selector when there are no available groups', () => {
    const { el } = createWithFilter({ groups: [] });
    expect(el.querySelector('generic-select.group-select')).toBeNull();
  });

  it('displays the group selector with "Todo el curso" selected by default when groups are available', () => {
    const { fixture, el } = createWithFilter({ groups: GROUPS });
    const select = el.querySelector('generic-select.group-select');
    expect(select).not.toBeNull();

    const comp = internals(fixture.componentInstance);
    expect(comp.selectedGroup()).toBe('');
    expect(comp.selectOptions()).toEqual([
      { value: '', label: 'Todo el curso' },
      { value: 'g-1', label: 'Comisión 1K1' },
      { value: 'g-2', label: 'Comisión 1K2' },
    ]);
  });

  it('keeps the table and search focus while loading, then finds partial file numbers across pages', async () => {
    const full = staffOf(25);
    full.rows[22] = row(23, { name: 'José', lastName: 'Pérez', fileNumber: '421234' });
    full.rows[23] = row(24, { name: 'Camila', lastName: 'Díaz', fileNumber: '004255' });
    const firstPage: StaffRankingView = {
      ...full,
      rows: full.rows.slice(0, 20),
      page: { page: 0, size: 20, totalElements: 25, totalPages: 2 },
    };
    const pending = new Subject<StaffRankingView>();
    const { fixture, el, getRanking } = createWithFilter({ ranking$: of(firstPage) });
    await fixture.whenStable();
    getRanking.mockClear();
    getRanking.mockImplementation((_id, _group, query) => (query ? of(firstPage) : pending));

    const search = el.querySelector<HTMLInputElement>('generic-search-field input')!;
    const table = el.querySelector('.staff-table');
    const type = async (value: string): Promise<void> => {
      search.value = value;
      search.dispatchEvent(new Event('input', { bubbles: true }));
      await fixture.whenStable();
    };
    search.focus();
    await type('4');
    expect(el.querySelector('.staff-table')).toBe(table);
    expect(table?.getAttribute('aria-busy')).toBe('true');
    expect(el.querySelector('.page-loading')).toBeNull();
    expect(document.activeElement).toBe(search);

    await type('42');
    expect(getRanking.mock.calls).toEqual([['c-1', null, undefined]]);
    pending.next(full);
    pending.complete();
    await fixture.whenStable();
    expect(el.querySelector('.staff-table')).toBe(table);
    expect(table?.getAttribute('aria-busy')).toBeNull();
    expect([...el.querySelectorAll(DATA_ROWS)].map(item => item.textContent)).toEqual([
      expect.stringContaining('421234'),
      expect.stringContaining('004255'),
    ]);

    await type('perez 42');
    expect(el.querySelectorAll(DATA_ROWS)).toHaveLength(1);
    expect(el.querySelector(DATA_ROWS)?.textContent).toContain('421234');
    expect(getRanking).toHaveBeenCalledTimes(1);

    await type('');
    expect(getRanking).toHaveBeenLastCalledWith(
      'c-1',
      null,
      expect.objectContaining({ page: 0, size: 20 }),
    );
    expect(el.querySelectorAll(DATA_ROWS)).toHaveLength(20);
  });

  it('loads the official group ranking from Roadmap', () => {
    // The table view, to read the places.
    const { fixture, el, router, route, queryParamSubject, getRanking } = createWithFilter({
      groups: GROUPS,
    });
    internals(fixture.componentInstance).onGroupChange('g-1');

    expect(router.navigate).toHaveBeenCalledWith([], {
      relativeTo: route,
      queryParams: { group: 'g-1' },
      queryParamsHandling: 'merge',
    });

    queryParamSubject.next(convertToParamMap({ group: 'g-1' }));
    fixture.detectChanges();
    expect(getRanking).toHaveBeenCalledWith(
      'c-1',
      'g-1',
      expect.objectContaining({ page: 0, size: 20, sort: 'pos,asc' }),
    );
    // Only the three members, numbered among themselves, out of three.
    const places = [
      ...el.querySelectorAll('tbody tr:not(.cut):not(:has(.cut-rule)) td:first-child'),
    ].map(td => cellText(td));
    expect(places).toEqual(['1', '2', '3']);
  });

  it('uses the same P90 boundary and candidate percentile in the table and 3D for a commission', () => {
    const { fixture, el } = createWithFilter({ groups: GROUPS, queryGroup: 'g-2' });
    expect(el.textContent).toContain('Candidato');
    expect(el.querySelector('.cut-rule')?.textContent).toContain('P90');
    const page = internals(fixture.componentInstance);
    const board = page.podiumRows();
    expect(board[0]).toMatchObject({ position: 1, percentile: 100, standing: 'promo' });
    const cut = page.podiumCutoffs().find(item => item.zone === 'p90');
    expect(board[cut?.beforeRow ?? -1]?.position).toBe(3);
  });

  it('combines the group with the state filter and clears both together', () => {
    // The table view, to read the places.
    const { fixture, el, router, route, queryParamSubject } = createWithFilter({
      groups: GROUPS,
      queryGroup: 'g-2',
    });
    const page = fixture.componentInstance as unknown as {
      pressStanding(v: string, pressed: boolean): void;
      clearFilters(): void;
    };
    const bodyRows = (): number =>
      el.querySelectorAll('tbody tr:not(.cut):not(:has(.cut-rule))').length;
    // 22 members, so zones apply within the group: the first two are its P90.
    page.pressStanding('promo', true);
    fixture.detectChanges();
    expect(bodyRows()).toBe(2);
    expect(
      el.querySelector<HTMLButtonElement>('.ranking-toolbar .clear-filters button')?.disabled,
    ).toBe(false);

    page.clearFilters();
    queryParamSubject.next(convertToParamMap({}));
    fixture.detectChanges();
    expect(router.navigate).toHaveBeenCalledWith([], {
      relativeTo: route,
      queryParams: { group: null },
      queryParamsHandling: 'merge',
    });
    expect(bodyRows()).toBe(20);
  });

  it('ignores a group that is not of the course and shows the whole course', () => {
    const { el, fixture } = createWithFilter({ groups: GROUPS, queryGroup: 'other-course' });
    expect(
      internals(fixture.componentInstance)
        .selectOptions()
        .map(o => o.value),
    ).toEqual(['', 'g-1', 'g-2']);
    expect(el.querySelector('generic-pagination')).not.toBeNull();
  });

  it('pages the staff table with one full-width pagination and selectable size', () => {
    const { fixture, el } = createWithFilter({ groups: GROUPS });
    const rows = (): Element[] => [
      ...el.querySelectorAll(`generic-table.staff-table ${DATA_ROWS}`),
    ];

    expect(rows()).toHaveLength(20);
    expect(cellText(rows()[0].querySelector('td'))).toBe('1');
    expect(el.querySelector('generic-table.staff-table generic-pagination')).toBeNull();
    expect(
      pagerOf(fixture)
        .pager.sizeOptions()
        .map(option => option.value),
    ).toEqual(['20', '50', '100', 'custom']);

    internals(fixture.componentInstance).page.set(1);
    fixture.detectChanges();
    expect(rows()).toHaveLength(5);
    expect(cellText(rows()[0].querySelector('td'))).toBe('21');

    pagerOf(fixture).pick(50);
    fixture.detectChanges();
    expect(rows()).toHaveLength(25);
    expect(internals(fixture.componentInstance).page()).toBe(0);
  });

  it('keeps the staff pager visible with fewer than twenty students', () => {
    const el = create(staffOf(3));
    expect(el.querySelector('generic-table.staff-table generic-pagination')).toBeNull();
    expect(el.querySelector('.pagination generic-pagination')).not.toBeNull();
    expect(el.querySelector('.pagination generic-pagination generic-select')).not.toBeNull();
  });

  it('removes query param group when switching back to "Todo el curso"', () => {
    const { fixture, router, route } = createWithFilter({
      groups: GROUPS,
      queryGroup: 'g-1',
    });
    internals(fixture.componentInstance).onGroupChange('');

    expect(router.navigate).toHaveBeenCalledWith([], {
      relativeTo: route,
      queryParams: { group: null },
      queryParamsHandling: 'merge',
    });
  });

  it('resets page to 0 when changing group', () => {
    const { fixture, queryParamSubject } = createWithFilter({ groups: GROUPS });
    internals(fixture.componentInstance).page.set(2);
    expect(internals(fixture.componentInstance).page()).toBe(2);

    queryParamSubject.next(convertToParamMap({ group: 'g-2' }));
    fixture.detectChanges();
    expect(internals(fixture.componentInstance).page()).toBe(0);
  });

  it('keeps selector visible while loading and on error', () => {
    const ranking$ = new Subject<StaffRankingView>();
    const { fixture, el } = createWithFilter({ ranking$ });

    // 1. Initial response brings groups
    ranking$.next({ ...staffOf(10), groupMembers: membersOf(GROUPS) });
    fixture.detectChanges();
    expect(el.querySelector('.ranking-toolbar generic-select.group-select')).not.toBeNull();

    // 2. Retry triggers loading state
    internals(fixture.componentInstance).retry();
    fixture.detectChanges();
    expect(internals(fixture.componentInstance).loading()).toBe(true);
    expect(el.querySelector('.ranking-toolbar generic-select.group-select')).not.toBeNull();

    // 3. Error arrives
    ranking$.error(new RankingLoadError('unavailable'));
    fixture.detectChanges();
    expect(el.querySelector('generic-empty-state')).not.toBeNull();
    expect(el.querySelector('.ranking-toolbar generic-select.group-select')).not.toBeNull();
  });
});

describe('RankingPageComponent — header course and group labels (T-45.9)', () => {
  const COURSES = [
    { id: 'c-1', courseBaseName: 'Programación IV' },
    { id: 'c-2', courseBaseName: 'Arquitectura de Software' },
  ];
  const GROUPS = [
    { id: 'g-1', name: 'Comisión 1K1' },
    { id: 'g-2', name: 'Comisión 1K2' },
  ];

  async function setupHeaderTest(options: {
    courseId?: string | null;
    groupId?: string | null;
    courses?: object[];
    groups?: { id: string; name: string }[];
  }): Promise<{ el: HTMLElement }> {
    const queryParams: Record<string, string> = {};
    if (options.groupId) queryParams['group'] = options.groupId;

    TestBed.configureTestingModule({
      imports: [RankingPageComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        provideHttpClient(),
        provideHttpClientTesting(),
        ROADMAP_DATA_STUB,
        {
          provide: ActivatedRoute,
          useValue: {
            parent: {
              paramMap: of(
                convertToParamMap(options.courseId ? { cohortId: options.courseId } : {}),
              ),
            },
            queryParamMap: of(convertToParamMap(queryParams)),
          },
        },
        {
          provide: RankingDataPort,
          useValue: {
            getRanking: (): Observable<StaffRankingView> =>
              of({
                ...staffOf(5),
                availableGroups: options.groups ?? GROUPS,
              }),
          },
        },
      ],
    });
    const fixture = TestBed.createComponent(RankingPageComponent);
    fixture.detectChanges();
    TestBed.tick();
    const req = TestBed.inject(HttpTestingController).match(r =>
      r.url.endsWith('/course/course-cohorts/me?page=0&size=100'),
    );
    if (req.length > 0) {
      req[0].flush({ content: options.courses ?? COURSES });
    }
    for (const roadmapRequest of TestBed.inject(HttpTestingController).match(
      r => r.url.includes('/roadmap/courses/') && r.url.endsWith('/roadmaps'),
    )) {
      roadmapRequest.flush({ data: [] });
    }
    await fixture.whenStable();
    fixture.detectChanges();
    return { el: fixture.nativeElement as HTMLElement };
  }

  it('leaves the course to the course header: no picker beside the title (NAV-10)', async () => {
    const { el } = await setupHeaderTest({ courseId: 'c-1' });
    expect(el.querySelector('app-course-switcher')).toBeNull();
    // The subtitle describes the ranking; the order lives in the promotion card.
    expect(el.querySelector('.page-header .subtitle')?.textContent).not.toContain('Orden');
  });

  it('keeps the group name in the group filter, not in the subtitle', async () => {
    const { el } = await setupHeaderTest({ courseId: 'c-1', groupId: 'g-1' });
    expect(el.querySelector('.page-header .subtitle')?.textContent).not.toContain('Comisión 1K1');
  });

  it('does not show course name when course is not in myCourses', async () => {
    const { el } = await setupHeaderTest({ courseId: 'c-unknown' });
    expect(el.querySelector('app-course-switcher')).toBeNull();
  });

  it('does not redirect when courseId is provided, even if only one course exists', async () => {
    const navigate = vi.fn();
    TestBed.configureTestingModule({
      imports: [RankingPageComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        provideHttpClient(),
        provideHttpClientTesting(),
        ROADMAP_DATA_STUB,
        {
          provide: ActivatedRoute,
          useValue: {
            parent: { paramMap: of(convertToParamMap({ cohortId: 'c-1' })) },
            queryParamMap: of(convertToParamMap({})),
          },
        },
        {
          provide: RankingDataPort,
          useValue: { getRanking: (): Observable<StaffRankingView> => of(staffOf(5)) },
        },
      ],
    });
    vi.spyOn(TestBed.inject(Router), 'navigate').mockImplementation(navigate);
    const fixture = TestBed.createComponent(RankingPageComponent);
    fixture.detectChanges();
    TestBed.tick();
    const req = TestBed.inject(HttpTestingController).match(r =>
      r.url.endsWith('/course/course-cohorts/me?page=0&size=100'),
    );
    if (req.length > 0) {
      req[0].flush({ content: [{ id: 'c-1', courseBaseName: 'Programación IV' }] });
    }
    for (const roadmapRequest of TestBed.inject(HttpTestingController).match(
      r => r.url.includes('/roadmap/courses/') && r.url.endsWith('/roadmaps'),
    )) {
      roadmapRequest.flush({ data: [] });
    }
    await fixture.whenStable();
    fixture.detectChanges();
    expect(navigate).not.toHaveBeenCalled();
  });

  describe('order mode: SCORE vs XP (T-45.11)', () => {
    it('shows XP mode by default in the promotion card, column header, and cells', () => {
      const el = create({
        ...staffOf(2),
        rankingOrder: 'XP',
        roadmapId: 'rm-1',
      });

      expect(el.querySelector('.order-badge')).toBeNull();
      const ths = headerLabels(el);
      expect(ths).toContain('XP');
      expect(ths).not.toContain('Nota');
    });

    it('shows SCORE mode in the promotion card, column header, and row score cells', () => {
      const staffView: StaffRankingView = {
        role: 'TEACHER',
        rankingOrder: 'SCORE',
        roadmapId: 'rm-1',
        rows: [
          row(1, { studentId: 's1', avgScore: 88.5 }),
          row(2, { studentId: 's2', avgScore: null }),
        ],
        cutoffs: null,
        totalEnrolled: 2,
      };

      const el = create(staffView);

      expect(el.querySelector('.order-badge')).toBeNull();
      const ths = headerLabels(el);
      expect(ths).toContain('Nota');
      expect(ths).not.toContain('XP');

      const cells = Array.from(el.querySelectorAll('tbody tr td')).map(c => c.textContent?.trim());
      expect(cells).toContain('88.5');
      expect(cells).toContain('Sin nota');
    });

    it('does not offer a local order selector to staff', () => {
      const el = create({ ...staffOf(2), rankingOrder: 'XP', roadmapId: 'rm-1' });
      expect(el.querySelector('app-ranking-order-selector')).toBeNull();
    });
  });
});

// Register the locale used by the real regional formatter.
beforeEach(() => registerLocaleData(localeEsAr, 'es-AR'));
