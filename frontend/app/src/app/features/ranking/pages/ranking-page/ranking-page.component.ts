import { DOCUMENT, NgTemplateOutlet } from '@angular/common';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  Injector,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { toObservable, toSignal, rxResource } from '@angular/core/rxjs-interop';
import { ActivatedRoute, convertToParamMap, Router, RouterLink } from '@angular/router';
import {
  catchError,
  combineLatest,
  distinctUntilChanged,
  EMPTY,
  exhaustMap,
  filter,
  forkJoin,
  finalize,
  fromEvent,
  map,
  merge,
  of,
  startWith,
  switchMap,
  tap,
  Subject,
  type Observable,
} from 'rxjs';

import {
  GenericAvatar,
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericDrawer,
  GenericEmptyState,
  GenericIcon,
  GenericPagination,
  GenericSearchField,
  GenericSegmented,
  type GenericSegmentedOption,
  GenericSelect,
  type GenericSelectOption,
  GenericSkeleton,
  GenericSpinner,
  GenericSubtitle,
  GenericTable,
  GenericTableCell,
  type GenericTableColumn,
  type GenericTableRow,
  GenericTableSeparator,
  GenericTitle,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { AuthService } from '../../../../core/auth/auth.service';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { RegionalFormatService } from '../../../../core/format';
import { HttpGenericService, skipErrorToast, valueOr } from '../../../../core/http';
import { ExportService, type CsvColumn } from '../../../../core/services/export.service';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { foldText } from '../../../../core/utils/fold-text';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { cohortDisplayName } from '../../../courses/data-access/cohort-settings.models';
import type { CourseCohortPageResponse } from '../../../courses/data-access/course-cohort.models';
import { ARCHIPELAGO_RANKING_NAVIGATION } from '../../data-access/ranking-view-preference';
import {
  RankingDataPort,
  RankingLoadError,
  type RankingFailure,
  type RankingQuery,
} from '../../data-access/ranking-data.port';
import type { RankingView } from '../../data-access/ranking.models';
import type {
  RankingAnonRow,
  RankingGroup,
  RankingOrder,
  RankingRow,
  TiebreakCriterion,
} from '../../data-access/ranking.models';
import { anonymousAlias } from '../../domain/anonymous-alias';
import {
  activeCutoffs,
  censorRow,
  standingOf,
  positionGap,
  rankGroups,
  type RankedGroup,
  type PositionGap,
} from '../../domain/ranking.rules';
import { RANKING_HELP_TOPICS } from '../../help-topics';
import { AvatarRunLoaderComponent } from '../../../roadmap/ui/avatar-run-loader/avatar-run-loader.component';
import { RankingPodium3dComponent } from '../../ui/ranking-podium-3d/ranking-podium-3d.component';
import {
  PODIUM_LIST_ROWS,
  type RankingPodiumCutoff,
  type RankingPodiumListRow,
  type RankingPodiumStageStep,
} from '../../ui/ranking-podium-3d/ranking-podium-3d.models';
import { ConfettiComponent } from '../../../../shared/ui/confetti/confetti.component';
import {
  RankingCoursePickerComponent,
  type CourseStandingCounts,
  type PickerStateChange,
} from '../../ui/ranking-course-picker/ranking-course-picker.component';
import { RankingGroupDetailComponent } from '../../ui/ranking-group-detail/ranking-group-detail.component';
import { RankingGroupsComponent } from '../../ui/ranking-groups/ranking-groups.component';
import { RankingPlaceComponent } from '../../ui/ranking-place/ranking-place.component';
import { RankingDetailComponent } from '../../ui/ranking-detail/ranking-detail.component';
import type { StreakInput } from '../../ui/ranking-detail/ranking-detail.component';
import { RoadmapDataPort } from '../../../roadmap/data-access/roadmap/roadmap-data.port';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { compareText } from '../../../../core/format';
import { CourseRoadmapsService } from '../../../roadmap/data-access/course-roadmaps/course-roadmaps.service';
import { debounceBurst } from '../../../roadmap/data-access/recovery/event-burst';
import { RecoveryEventsService } from '../../../roadmap/data-access/recovery/recovery-events.service';
import type { CourseRoadmap } from '../../../roadmap/data-access/course-roadmaps/course-roadmaps.models';
import { rankingRoadmapSelection } from '../../../roadmap/data-access/course-roadmaps/roadmap-selection';
export { rankingRoadmapSelection } from '../../../roadmap/data-access/course-roadmaps/roadmap-selection';

/** Courses of the user offered to pick from when `/ranking` arrives without a course. */
const MY_COURSES_URL = '/course/course-cohorts/me?page=0&size=100';

type Standing = 'promo' | 'regular' | 'risk';

/**
 * Message of each failure (T-45.7). Only the ones that may pass on a second try offer to retry;
 * the rest point to the course picker.
 */
const FAILURE_TEXT: Record<RankingFailure, { title: string; body: string; retry: boolean }> = {
  forbidden: {
    title: 'ranking.page.error.forbidden.title',
    body: 'ranking.page.error.forbidden.body',
    retry: false,
  },
  notFound: {
    title: 'ranking.page.error.notFound.title',
    body: 'ranking.page.error.notFound.body',
    retry: false,
  },
  unavailable: {
    title: 'ranking.page.error.unavailable.title',
    body: 'ranking.page.error.unavailable.body',
    retry: true,
  },
  network: {
    title: 'ranking.page.error.network.title',
    body: 'ranking.page.error.network.body',
    retry: true,
  },
  unknown: {
    title: 'ranking.page.error.unknown.title',
    body: 'ranking.page.error.unknown.body',
    retry: true,
  },
};

interface DataNotice {
  tone: 'info' | 'warning';
  key: string;
  params?: { date?: string; time: string };
}

export type RankingSortField =
  | 'pos'
  | 'name'
  | 'fileNumber'
  | 'level'
  | 'xp'
  | 'badges'
  | 'mandatory'
  | 'lostLives'
  | 'percentile'
  | 'standing';

export type SortDirection = 'asc' | 'desc';

interface Line {
  position: number;
  displayPosition: number;
  sharedPosition: number | null;
  label: string;
  isMe: boolean;
  /** Profile photo; only identified rows have one (RF-RNK-03). */
  photoUrl: string | null;
  level: number | null;
  xp: number;
  avgScore: number | null;
  badges: number;
  /** Only staff rows carry it (RF-RNK-03). */
  fileNumber: string | null;
  mandatoryPct: number;
  lostLives: number | null;
  /** Official course place used for zones and cutoffs, including tied places. */
  coursePlace: number;
  /** RF-RNK-02, from `coursePlace`. */
  percentile: number;
  standing: Standing;
  /** Dictionary key of the criterion that settled the XP tie of the row; null when not tied. */
  tiebreakKey: string | null;
  /** The place is shared with a neighbour (same XP, no criterion settled it). */
  shared: boolean;
  /** Row as the adapter sent it, already trimmed by role; the detail renders it as is. */
  row: RankingRow | RankingAnonRow;
}

interface RankingRequestContext {
  scope: string;
  key: string;
  searching: boolean;
}

function compareLines(
  a: Line,
  b: Line,
  field: RankingSortField,
  dir: SortDirection,
  locale?: string,
  order: RankingOrder = 'XP',
): number {
  let cmp = 0;
  switch (field) {
    case 'pos':
      cmp = a.displayPosition - b.displayPosition;
      break;
    case 'name': {
      const nameA = a.isMe ? '' : a.label;
      const nameB = b.isMe ? '' : b.label;
      cmp = compareText(nameA, nameB, locale, { sensitivity: 'base' });
      break;
    }
    case 'fileNumber': {
      if (!a.fileNumber && !b.fileNumber) cmp = 0;
      else if (!a.fileNumber) return 1;
      else if (!b.fileNumber) return -1;
      else cmp = a.fileNumber.localeCompare(b.fileNumber, undefined, { numeric: true });
      break;
    }
    case 'level': {
      if (a.level === null && b.level === null) cmp = 0;
      else if (a.level === null) return 1;
      else if (b.level === null) return -1;
      else cmp = a.level - b.level;
      break;
    }
    case 'xp':
      if (order === 'SCORE') {
        if (a.avgScore === null && b.avgScore === null) cmp = 0;
        else if (a.avgScore === null) return 1;
        else if (b.avgScore === null) return -1;
        else cmp = a.avgScore - b.avgScore;
      } else {
        cmp = a.xp - b.xp;
      }
      break;
    case 'badges':
      cmp = a.badges - b.badges;
      break;
    case 'mandatory':
      cmp = a.mandatoryPct - b.mandatoryPct;
      break;
    case 'lostLives': {
      if (a.lostLives === null && b.lostLives === null) cmp = 0;
      else if (a.lostLives === null) return 1;
      else if (b.lostLives === null) return -1;
      else cmp = a.lostLives - b.lostLives;
      break;
    }
    case 'percentile':
      cmp = a.percentile - b.percentile;
      break;
    case 'standing':
      cmp = ZONE_ORDER.indexOf(a.standing) - ZONE_ORDER.indexOf(b.standing);
      break;
  }

  if (cmp === 0) {
    return a.position - b.position;
  }

  return dir === 'asc' ? cmp : -cmp;
}

const ZONE_ORDER: Standing[] = ['promo', 'regular', 'risk'];

/** Dictionary key of the state of each zone, as the table and the export write it. */
const STATE_LABEL: Record<Standing, string> = {
  promo: 'ranking.page.state.promo',
  regular: 'ranking.page.state.regular',
  risk: 'ranking.page.state.risk',
};

/** One group of the export of the ranking of groups. */
interface GroupExportRow extends Record<string, unknown> {
  position: number;
  name: string;
  size: number;
  avgXp: string;
  avgScore: string;
}

/** One line of the staff export, with the columns of the table. */
interface ExportRow extends Record<string, unknown> {
  displayPosition: number;
  position: number;
  lastName: string;
  name: string;
  fileNumber: string;
  level: number | '';
  xp: number;
  /** Written with the decimal separator of the locale ("66,7" in Spanish). */
  score: string;
  badges: number;
  mandatory: number;
  lostLives: number | '';
  state: string;
}

/** "ranking-programacion-iv-2026-10-21": the course without accents or symbols, and the day. */
export function exportFileName(courseName: string | null, day: Date): string {
  const course = (courseName ?? '')
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-|-$/g, '');
  const pad = (n: number): string => String(n).padStart(2, '0');
  const date = `${day.getFullYear()}-${pad(day.getMonth() + 1)}-${pad(day.getDate())}`;
  return ['ranking', course, date].filter(Boolean).join('-');
}

/**
 * One step of the podium: its medal, the real place it holds (null when nobody reached it yet),
 * the row it shows and how many more share that place.
 */
interface PodiumStep {
  tier: 'gold' | 'silver' | 'bronze';
  medal: string;
  position: number | null;
  lead: Line | null;
  others: number;
}

/** How long the confetti of the podium stays when the ranking opens. */
const CELEBRATION_MS = 3000;

const PODIUM_STEPS: Pick<PodiumStep, 'tier' | 'medal'>[] = [
  { tier: 'gold', medal: 'ranking.page.topThree.gold' },
  { tier: 'silver', medal: 'ranking.page.topThree.silver' },
  { tier: 'bronze', medal: 'ranking.page.topThree.bronze' },
];

/** Short text shown under the name of a row tied on XP (HU-25, CA4). */
const TIEBREAK_KEY: Record<TiebreakCriterion, string> = {
  badges: 'ranking.tiebreak.badges',
  lostLives: 'ranking.tiebreak.lostLives',
  completedExercises: 'ranking.tiebreak.completedExercises',
  reachedFirst: 'ranking.tiebreak.reachedFirst',
  shared: 'ranking.tiebreak.shared',
};

/**
 * Ranking of the cohort (student and staff views). The adapter already trims the view by role, so
 * this page only lays it out: own-position card (students), zone-separated table and pager. A row
 * (or "see my detail") opens its detail (RF-RNK-07) in a side drawer, keeping the table in sight.
 */
@Component({
  selector: 'app-ranking-page',
  imports: [
    AnnouncePaginationDirective,
    NgTemplateOutlet,
    RouterLink,
    GenericAvatar,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericDrawer,
    GenericEmptyState,
    GenericIcon,
    GenericPagination,
    GenericSearchField,
    GenericSegmented,
    GenericSelect,
    GenericSkeleton,
    GenericSpinner,
    GenericSubtitle,
    GenericTable,
    GenericTableCell,
    GenericTableSeparator,
    GenericTitle,
    GenericTooltip,
    ErrorStateComponent,
    HelpHintComponent,
    OverlayFocusDirective,
    RankingCoursePickerComponent,
    ConfettiComponent,
    AvatarRunLoaderComponent,
    RankingPodium3dComponent,
    RankingGroupDetailComponent,
    RankingGroupsComponent,
    RankingPlaceComponent,
    RankingDetailComponent,
    TPipe,
  ],
  host: {
    '[class.immersive]': 'fullScreen()',
    '[attr.data-shell-mode]': "fullScreen() ? 'fullbleed' : null",
    '[attr.data-shell-fullbleed]': "fullScreen() ? '' : null",
    // Inside the course the scene takes the whole window: the course header and tabs step aside.
    '[attr.data-focus-task]': "fullScreen() ? '' : null",
  },
  templateUrl: './ranking-page.component.html',
  styleUrls: [
    '../../ui/scene-palette.css',
    './ranking-page.component.css',
    './ranking-page.rows.css',
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RankingPageComponent {
  protected readonly helpTopics = RANKING_HELP_TOPICS;
  private readonly data = inject(RankingDataPort);
  private readonly courseRoadmaps = inject(CourseRoadmapsService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly roadmapData = inject(RoadmapDataPort);
  private readonly recoveryEvents = inject(RecoveryEventsService);

  private readonly injector = inject(Injector);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);
  private readonly exporter = inject(ExportService);

  /**
   * Load state of each photo url. Only the ones that loaded are drawn: a broken or expired url
   * (presigned, ~1 h) shows the initials instead of the browser's broken-image icon.
   */
  private readonly photoState = signal<ReadonlyMap<string, 'ok' | 'failed'>>(new Map());
  private readonly photoPending = new Set<string>();
  private ownPhotoRetried = false;

  /**
   * Course of the URL (`/courses/:cohortId/ranking`, NAV-10); null when the sidebar opened
   * `/ranking` alone and the student still has to pick one.
   */
  private readonly courseId$ = (this.route.parent?.paramMap ?? of(convertToParamMap({}))).pipe(
    map(p => p.get('cohortId')),
  );
  protected readonly courseId = toSignal(this.courseId$, { initialValue: null });
  private readonly visibleRoadmapsResource = this.courseRoadmaps.listResource(
    () => this.courseId() ?? '',
    { quiet: true },
  );
  protected readonly roadmapRankingChoices = computed(() => {
    const resource = this.visibleRoadmapsResource;
    const roadmaps = resource.hasValue() ? resource.value() : [];
    return roadmaps.filter(
      (roadmap: CourseRoadmap) =>
        roadmap.visibleToAll === false && roadmap.progressScope === 'ROADMAP',
    );
  });
  protected readonly selectedRoadmapId = signal('');
  protected readonly roadmapRankOptions = computed<GenericSelectOption[]>(() => [
    ...(this.isStudent() ? [] : [{ value: '', label: this.i18n.t('ranking.page.roadmap.course') }]),
    ...this.roadmapRankingChoices().map(roadmap => ({
      value: roadmap.roadmapId,
      label: roadmap.name,
    })),
  ]);
  protected readonly rankingRoadmapId = computed(() => {
    const choices = this.roadmapRankingChoices();
    return rankingRoadmapSelection(choices, this.isStudent(), this.selectedRoadmapId());
  });

  /**
   * Courses of the user, read always so the active course name can be displayed. Quiet on
   * failure: the picker shows its own error state with a retry.
   */
  protected readonly myCourses = inject(HttpGenericService).resource<CourseCohortPageResponse>(
    () => ({ url: MY_COURSES_URL, context: skipErrorToast() }),
  );

  /** Whether current logged in user is a student. */
  protected readonly isStudent = computed(
    () => (this.auth.currentUser()?.role ?? '').toUpperCase() === 'STUDENT',
  );

  /** Courses the ranking endpoint rejected for this user; they are no longer offered. */
  private readonly rejectedCourseIds = signal<ReadonlySet<string>>(new Set());

  /** Courses to pick from, by the name the course shows everywhere else. */
  protected readonly choices = computed(() => {
    const isStudent = this.isStudent();
    const raw = valueOr(this.myCourses, undefined)?.content ?? [];
    const showArchived = this.queryParams().get('archived') === '1';
    const list = isStudent
      ? raw.filter(c => c.status === 'ACTIVE')
      : showArchived
        ? raw
        : raw.filter(c => c.status !== 'ARCHIVED');
    const rejected = this.rejectedCourseIds();
    const seen = new Set<string>();
    return list
      .filter(course => !rejected.has(course.id))
      .filter(course => {
        if (seen.has(course.id)) return false;
        seen.add(course.id);
        return true;
      })
      .map(course => ({
        id: course.id,
        name: cohortDisplayName(course),
      }));
  });

  /** Name of the course currently being viewed; null when not found in myCourses. */
  protected readonly courseName = computed(() => {
    const id = this.courseId();
    if (!id) return null;
    return this.choices().find(c => c.id === id)?.name ?? null;
  });

  constructor() {
    effect(onCleanup => {
      const courseId = this.courseId();
      if (!courseId) return;
      // A student hears `ranking_changed`; staff hear `progress_changed` (Roadmap sends each to one stream).
      const reload = debounceBurst(() => this.eventRefreshes.next());
      const unsubscribe = this.recoveryEvents.subscribe(courseId, type => {
        if (type === 'ranking_changed' || type === 'progress_changed' || type === 'resync')
          reload();
      });
      onCleanup(() => {
        unsubscribe();
        reload.cancel();
      });
    });
    // A podium that comes back (another course, or after a failure) is waited for again.
    effect(() => {
      if (!this.immersive()) this.podiumSettled.set(false);
    });
    // With a single course there is nothing to choose: go straight to its ranking.
    effect(() => {
      const [only, ...rest] = this.choices();
      if (!this.courseId() && only && rest.length === 0) {
        void this.router.navigate(['/courses', only.id, 'ranking'], { replaceUrl: true });
      }
    });
    // Preloads every photo on screen (and the open row's) to know which ones really load.
    effect(() => {
      const urls = this.lines().map(line => this.urlOf(line));
      const sel = this.selected();
      if (sel && (!this.hidePeerIdentity() || this.isOwn(sel))) {
        urls.push(this.urlOf({ isMe: this.isOwn(sel), photoUrl: sel.photoUrl ?? null }));
      }
      for (const url of urls) if (url) this.preload(url);
    });
  }

  /** Url to draw for a row. The own row follows the session, which refreshes an expired url. */
  private urlOf(row: { isMe: boolean; photoUrl: string | null }): string | null {
    return row.isMe ? (this.auth.currentUser()?.avatarUrl ?? row.photoUrl) : row.photoUrl;
  }

  private isOwn(row: RankingRow | RankingAnonRow): boolean {
    const id = this.auth.currentUser()?.id;
    return !!id && 'studentId' in row && row.studentId === id;
  }

  /** Photo of a line only once it loaded; undefined shows the initials. */
  protected photoOf(line: { isMe: boolean; photoUrl: string | null }): string | undefined {
    const url = this.urlOf(line);
    return url && this.photoState().get(url) === 'ok' ? url : undefined;
  }

  private preload(url: string): void {
    if (this.photoState().has(url) || this.photoPending.has(url) || typeof Image === 'undefined') {
      return;
    }
    this.photoPending.add(url);
    const done = (state: 'ok' | 'failed'): void => {
      this.photoPending.delete(url);
      this.photoState.update(map => new Map(map).set(url, state));
      // The session url expired: ask once for a fresh one, as the top bar does.
      if (
        state === 'failed' &&
        url === this.auth.currentUser()?.avatarUrl &&
        !this.ownPhotoRetried
      ) {
        this.ownPhotoRetried = true;
        this.auth.refreshAvatarUrl();
      }
    };
    const img = new Image();
    img.onload = (): void => done('ok');
    img.onerror = (): void => done('failed');
    img.src = url;
  }

  /** Bumped by `retry()` to refetch the ranking. */
  private readonly reloadCount = signal(0);
  private readonly eventRefreshes = new Subject<void>();
  private readonly backgroundRefreshing = signal(false);
  private readonly lastSuccessfulRanking = signal<
    (RankingRequestContext & { view: RankingView }) | null
  >(null);
  private readonly activeRequest = signal<RankingRequestContext | null>(null);

  protected readonly searchQuery = signal('');
  private readonly searching = computed(() => this.searchQuery().trim().length > 0);
  protected readonly standingFilter = signal<'all' | Standing>('all');
  protected readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  protected readonly sortField = signal<RankingSortField>('pos');
  protected readonly sortDirection = signal<SortDirection>('asc');
  protected readonly exportingCsv = signal(false);
  protected readonly exportFailed = signal(false);
  /** Kept before the request pipeline because the groups overview needs every ranking page. */
  private readonly groupsPicked = linkedSignal({
    source: () => this.courseId(),
    computation: () => false,
  });

  protected readonly isDefaultSort = computed(
    () => this.sortField() === 'pos' && this.sortDirection() === 'asc',
  );

  /** The table sorts its page; the page keeps the same order across all of them. */
  protected onTableSort({ key, direction }: { key: string; direction: SortDirection }): void {
    this.sortField.set(key as RankingSortField);
    this.sortDirection.set(direction);
    this.page.set(0);
  }

  protected onSearchChange(q: string): void {
    this.searchQuery.set(q);
    this.page.set(0);
  }

  /** A pressed stat is the filter; releasing it brings the whole course back. */
  protected pressStanding(standing: Standing, pressed: boolean): void {
    this.standingFilter.set(pressed ? standing : 'all');
    this.page.set(0);
  }

  /**
   * Downloads the ranking the staff sees (the whole course, or the picked group) with the columns
   * of the table, always in the course order: its positions are the ones the promotion and risk
   * state go by, so a personal view by grade never mixes both in the file. The BOM keeps the
   * accents of the names readable in Excel, and the locale picks the separators: a Spanish Excel
   * splits on ';' and reads '66,7' as a number.
   */
  protected exportCsv(): void {
    const v = this.view();
    if (v?.role !== 'TEACHER') return;
    if (this.groupsMode()) return this.exportGroupsCsv();
    const courseId = this.courseId();
    if (!courseId || this.exportingCsv()) return;

    this.exportingCsv.set(true);
    this.exportFailed.set(false);
    const query: RankingQuery = {
      page: 0,
      size: 100,
      sort: 'pos,asc',
      allPages: true,
    };
    const group = this.selectedGroup() || null;
    const roadmapId = this.rankingRoadmapId();
    const request = roadmapId
      ? this.data.getRoadmapRanking(roadmapId, group, { courseCohortId: courseId, query })
      : this.data.getRanking(courseId, group, query);
    request.pipe(finalize(() => this.exportingCsv.set(false))).subscribe({
      next: result => {
        if (result.role !== 'TEACHER') return;
        this.saveStaffCsv(result.rows);
      },
      error: () => this.exportFailed.set(true),
    });
  }

  /** Creates the CSV from all rows returned by the adapter's page-by-page export read. */
  private saveStaffCsv(rows: RankingRow[]): void {
    const t = (key: string): string => this.i18n.t(key);
    const zones = this.zonesActive();

    const exportRows: ExportRow[] = [...rows]
      .sort((a, b) => a.position - b.position)
      .map((row, index) => {
        const line = this.toLine(row, `${row.name} ${row.lastName}`, false);
        return {
          displayPosition: row.displayPosition ?? index + 1,
          position: line.position,
          lastName: row.lastName,
          name: row.name,
          fileNumber: row.fileNumber,
          level: line.level ?? '',
          xp: line.xp,
          score: line.avgScore === null ? '' : this.regional.number(line.avgScore, '1.0-2'),
          badges: line.badges,
          mandatory: line.mandatoryPct,
          lostLives: line.lostLives ?? '',
          state: zones ? t(STATE_LABEL[line.standing]) : '',
        };
      });
    const columns: CsvColumn<ExportRow>[] = [
      { key: 'displayPosition', header: t('ranking.detail.tablePosition') },
      { key: 'position', header: t('ranking.detail.officialPosition') },
      { key: 'fileNumber', header: t('ranking.page.col.fileNumber') },
      { key: 'lastName', header: t('ranking.page.export.lastName') },
      { key: 'name', header: t('ranking.page.export.firstName') },
      { key: 'level', header: t('ranking.page.col.level') },
      { key: 'xp', header: t('ranking.page.col.xp') },
      { key: 'score', header: t('ranking.page.col.score') },
      { key: 'badges', header: t('ranking.page.col.badges') },
      { key: 'mandatory', header: t('ranking.page.col.mandatory') },
      { key: 'lostLives', header: t('ranking.page.col.lostLives') },
      ...(zones ? [{ key: 'state' as const, header: t('ranking.page.col.state') }] : []),
    ];
    this.saveCsv(exportRows, columns, exportFileName(this.courseName(), new Date()));
  }

  /** The ranking of groups as shown, with its averages, in the same CSV format as the students. */
  private exportGroupsCsv(): void {
    const t = (key: string): string => this.i18n.t(key);

    const rows: GroupExportRow[] = this.rankedGroups().map(group => ({
      position: group.position,
      name: group.name,
      size: group.size,
      avgXp: this.regional.number(group.avgXp, '1.0-2'),
      avgScore: group.avgScore === null ? '' : this.regional.number(group.avgScore, '1.0-2'),
    }));
    const columns: CsvColumn<GroupExportRow>[] = [
      { key: 'position', header: t('ranking.page.export.position') },
      { key: 'name', header: t('ranking.groups.export.name') },
      { key: 'size', header: t('ranking.groups.size') },
      { key: 'avgXp', header: t('ranking.groups.avgXp') },
      { key: 'avgScore', header: t('ranking.groups.avgScore') },
    ];
    const name = exportFileName(this.courseName(), new Date()).replace(
      /^ranking/,
      'ranking-grupos',
    );
    this.saveCsv(rows, columns, name);
  }

  /** Shared locale separator, Excel BOM and download behavior for both ranking exports. */
  private saveCsv<T extends Record<string, unknown>>(
    rows: T[],
    columns: CsvColumn<T>[],
    name: string,
  ): void {
    const delimiter = this.regional.numberSeparators().csvDelimiter;
    const csv = this.exporter.convertToCsv(rows, columns, delimiter);
    const blob = new Blob(['\uFEFF' + csv], { type: 'text/csv;charset=utf-8;' });
    this.exporter.saveBlob(blob, `${name}.csv`);
  }

  protected clearFilters(): void {
    this.searchQuery.set('');
    this.standingFilter.set('all');
    this.page.set(0);
    if (this.selectedGroup()) this.onGroupChange('');
  }

  private readonly configuredStudentView = computed(() => {
    const view = this.view();
    return view?.role === 'STUDENT' && view.visibility ? view : null;
  });
  protected readonly fullStudentRanking = computed(
    () => this.configuredStudentView()?.visibility === 'FULL',
  );
  protected readonly hidePeerIdentity = computed(
    () => this.view()?.role === 'STUDENT' && !this.fullStudentRanking(),
  );
  protected goToMyPosition(): void {
    const index = this.filteredLines().findIndex(line => line.isMe);
    if (index < 0) return;
    this.page.set(Math.floor(index / this.pageSize()));
    afterNextRender(
      () => {
        const target = this.document.getElementById('ranking-my-row');
        target?.focus({ preventScroll: true });
        target?.scrollIntoView({ block: 'center' });
      },
      { injector: this.injector },
    );
  }
  /** One placeholder row per row of a full page. */

  protected readonly selectedGroup = toSignal(
    this.route.queryParamMap.pipe(
      map(q => q.get('group') ?? ''),
      distinctUntilChanged(),
    ),
    { initialValue: '' },
  );

  /** A new group starts on the first page; navigation can still set the page. */
  protected readonly page = linkedSignal({
    source: () => `${this.courseId() ?? ''}:${this.selectedGroup()}`,
    computation: () => 0,
  });

  /** Searches use the entire ranking so names and file numbers can come from the enriched roster. */
  private readonly tableRequest = computed(() => {
    if (this.groupsPicked()) return { mode: 'groups' } as const;
    if (this.searching() && !this.isStudent()) return { mode: 'search' } as const;
    return {
      mode: 'page',
      page: this.page(),
      size: this.pageSize(),
      zone: this.standingFilter(),
      sort: this.sortField(),
      direction: this.sortDirection(),
    } as const;
  });

  /**
   * The ranking, or why it failed. Searches read the whole scope once, then filter it locally.
   */
  private readonly rankingDocument = inject(DOCUMENT);
  private readonly result = toSignal(
    combineLatest([
      this.courseId$.pipe(distinctUntilChanged()),
      this.route.queryParamMap.pipe(
        map(q => q.get('group')),
        distinctUntilChanged(),
      ),
      toObservable(this.reloadCount),
      toObservable(this.rankingRoadmapId),
      toObservable(this.tableRequest),
    ]).pipe(
      // Without a course there is no ranking to read: the course picker shows instead.
      switchMap(([id, group, _reloadCount, roadmapId, requestOptions]) => {
        if (!id) {
          untracked(() => this.activeRequest.set(null));
          return of(undefined);
        }
        const query = this.isStudent() ? undefined : this.rankingQuery(requestOptions);
        const scope = JSON.stringify([id, group, roadmapId, requestOptions.mode === 'groups']);
        const context = {
          scope,
          key: JSON.stringify([scope, requestOptions]),
          searching: requestOptions.mode === 'search',
        };
        untracked(() => this.activeRequest.set(context));
        const read = (): Observable<RankingView> => {
          const request = roadmapId
            ? this.data.getRoadmapRanking(roadmapId, group, { courseCohortId: id, query })
            : this.data.getRanking(id, group, query);
          return request.pipe(
            tap(value =>
              untracked(() => this.lastSuccessfulRanking.set({ ...context, view: value })),
            ),
          );
        };
        const readWithError = (): Observable<RankingView | { failure: RankingFailure }> =>
          read().pipe(
            catchError((error: unknown) => {
              const failure = error instanceof RankingLoadError ? error.kind : 'unknown';
              if (failure === 'forbidden' && !group) {
                this.rejectedCourseIds.update(set => new Set(set).add(id));
              }
              return of({ failure });
            }),
          );
        const visibleRefreshes = merge(
          of(true),
          ...(this.rankingDocument.defaultView
            ? [fromEvent(this.rankingDocument, 'visibilitychange')]
            : []),
        ).pipe(
          filter(trigger => trigger === true || this.rankingDocument.visibilityState !== 'hidden'),
          map(() => false),
        );
        const foregroundReads = merge(
          of(undefined),
          visibleRefreshes.pipe(exhaustMap(() => readWithError())),
        );
        const backgroundReads = this.eventRefreshes.pipe(
          exhaustMap(() => {
            this.backgroundRefreshing.set(true);
            return read().pipe(
              tap({
                next: () => this.backgroundRefreshing.set(false),
                error: () => this.backgroundRefreshing.set(false),
              }),
              catchError(() => EMPTY),
              finalize(() => this.backgroundRefreshing.set(false)),
            );
          }),
        );
        return merge(foregroundReads, backgroundReads);
      }),
    ),
  );
  /** Keep the table visible while switching between paged and full data in the same scope. */
  private readonly searchSnapshot = computed(() => {
    const current = this.activeRequest();
    const last = this.lastSuccessfulRanking();
    if (!current || last?.scope !== current.scope) return undefined;
    return current.searching || last.searching ? last.view : undefined;
  });

  protected readonly view = computed((): RankingView | null | undefined => {
    const result = this.result();
    if (result && !('failure' in result)) return result;
    if (result) return null;
    const last = this.lastSuccessfulRanking();
    return last && last.key === this.activeRequest()?.key ? last.view : this.searchSnapshot();
  });

  /** Map the controls to Roadmap's allow-listed sort keys and server filters. */
  private rankingQuery(
    request: ReturnType<RankingPageComponent['tableRequest']>,
  ): RankingQuery | undefined {
    if (request.mode === 'search') return undefined;
    if (request.mode === 'groups') return { page: 0, size: 100, sort: 'pos,asc', allPages: true };
    const { page, size, zone, sort: field, direction } = request;
    const sortField: Record<RankingSortField, string> = {
      pos: 'pos',
      name: 'name',
      fileNumber: 'file_number',
      level: 'level',
      xp: this.currentOrder() === 'SCORE' ? 'avg_score' : 'xp',
      badges: 'badges',
      mandatory: 'mandatory',
      lostLives: 'lost_lives',
      percentile: 'percentile',
      standing: 'zone',
    };
    return {
      page,
      size,
      sort: `${sortField[field]},${direction}`,
      zone:
        zone === 'all' ? undefined : zone === 'promo' ? 'p90' : zone === 'risk' ? 'p10' : 'none',
    };
  }
  /** Message of the failure; null unless the fetch failed. */
  protected readonly failure = computed(() => {
    const result = this.result();
    return result && 'failure' in result ? FAILURE_TEXT[result.failure] : null;
  });
  protected readonly loading = computed(
    () => this.result() === undefined && !this.searchSnapshot() && !this.backgroundRefreshing(),
  );
  protected readonly updating = computed(
    () => this.result() === undefined && !!this.searchSnapshot(),
  );

  /**
   * Groups the filter offers. Staff get every group of the course, from the participants of
   * Courses (no backend flag involved), by name; a student, the own groups the backend sends.
   * Undefined while there is no view, so the last ones stay.
   */
  private readonly offeredGroups = computed<RankingGroup[] | undefined>(() => {
    const v = this.view();
    if (!v) return undefined;
    if (v.role !== 'TEACHER') return v.availableGroups;
    return (v.groupMembers ?? [])
      .map(({ id, name }) => ({ id, name }))
      .sort((a, b) => compareText(a.name, b.name, this.i18n.locale(), { sensitivity: 'base' }));
  });

  private readonly staffRows = computed<RankingRow[]>(() => {
    const view = this.view();
    return view?.role === 'TEACHER' ? view.rows : [];
  });

  /** Last received available groups, preserved across reloads and failures. */
  protected readonly groupOptions = linkedSignal<
    { courseId: string | null; groups: RankingGroup[] | undefined },
    RankingGroup[]
  >({
    source: () => ({ courseId: this.courseId(), groups: this.offeredGroups() }),
    computation: (source, prev) => {
      if (prev && prev.source.courseId !== source.courseId) {
        return source.groups ?? [];
      }
      return source.groups ?? prev?.value ?? [];
    },
  });

  /** Dropdown options: "Whole course" option first, then one option per group. */
  protected readonly selectOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const allLabel = this.i18n.t('ranking.page.group.all');
    return [
      { value: '', label: allLabel },
      ...this.groupOptions().map(g => ({ value: g.id, label: g.name })),
    ];
  });

  /** Query params of the URL: the course picker keeps its search, filters and page there. */
  protected readonly queryParams = toSignal(this.route.queryParamMap, {
    initialValue: convertToParamMap({}),
  });

  /**
   * Zone counts for the ranking course picker. It is a small summary, not the ranking page:
   * one light read per course, cached by the resource until the course list changes.
   */
  private readonly courseStandingsResource = rxResource({
    params: () => {
      if (this.isStudent() || this.courseId()) return undefined;
      return this.choices()
        .map(course => course.id)
        .sort()
        .join(',');
    },
    stream: ({ params }) => {
      if (!params) return of(new Map<string, CourseStandingCounts>());
      const ids = params.split(',');
      return forkJoin(
        ids.map(id => {
          const request = this.data.getRanking(id, null, {
            page: 0,
            size: 100,
            sort: 'pos,asc',
            allPages: true,
          });
          // A test double may not implement the optional summary read.
          if (!request) return of([id, null] as const);
          return request.pipe(
            map(view => {
              if (view.role !== 'TEACHER') return [id, null] as const;
              const counts: CourseStandingCounts = { promo: 0, regular: 0, risk: 0 };
              for (const row of view.rows) counts[standingOf(row)] += 1;
              return [id, counts] as const;
            }),
            catchError(() => of([id, null] as const)),
          );
        }),
      ).pipe(
        map(entries => {
          const counts = new Map<string, CourseStandingCounts>();
          for (const [id, value] of entries) if (value) counts.set(id, value);
          return counts;
        }),
      );
    },
  });

  protected readonly courseStandings = computed(
    () => this.courseStandingsResource.value() ?? new Map<string, CourseStandingCounts>(),
  );

  /** Writes the picker's state in the URL in place (no history entry per key). */
  protected onPickerChange({ changes, firstPage }: PickerStateChange): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: firstPage ? { ...changes, page: null } : changes,
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  /** A course of the picker: its ranking, inside the course (NAV-10). */
  protected onCourseChange(courseId: string): void {
    void this.router.navigate(['/courses', courseId, 'ranking']);
  }

  protected onGroupChange(value: string): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { group: value || null },
      queryParamsHandling: 'merge',
    });
  }

  /**
   * Notice above the table when the backend could not build a full, current view (T-45.7):
   * `DEGRADED` lacks some data, `STALE` comes from its cache, with the date when not from today.
   * It returns a key, not a text, so the template translates it again when the language changes.
   */
  protected readonly dataNotice = computed<DataNotice | null>(() => {
    const v = this.view();
    if (v?.dataStatus === 'DEGRADED')
      return { tone: 'info', key: 'ranking.page.dataStatus.degraded' };
    if (v?.dataStatus !== 'STALE') return null;
    const built = new Date(v.generatedAt ?? '');
    // A missing or unreadable time still warns, without it.
    if (isNaN(built.getTime()))
      return { tone: 'warning', key: 'ranking.page.dataStatus.staleNoTime' };
    const time = this.regional.time(built);
    const date = this.regional.date(built);
    if (date === this.regional.date(new Date())) {
      return { tone: 'warning', key: 'ranking.page.dataStatus.staleToday', params: { time } };
    }
    return { tone: 'warning', key: 'ranking.page.dataStatus.stale', params: { date, time } };
  });
  protected readonly staff = computed(() => this.view()?.role === 'TEACHER');
  /** Names, file numbers or groups of the staff view could not be read: the table still shows. */
  protected readonly identityIncomplete = computed(() => {
    const v = this.view();
    return v?.role === 'TEACHER' && v.identityIncomplete === true;
  });
  /** Students in the ranking: those of the picked group, or the enrolled of the course. */
  protected readonly total = computed(() => this.view()?.totalEnrolled ?? 0);

  /** Row count after server filters, used by the staff pager; student paging stays local. */
  protected readonly pageTotal = computed(() => {
    const view = this.view();
    return view?.role === 'TEACHER' && view.page
      ? view.page.totalElements
      : this.filteredLines().length;
  });

  /** When the table is filtered or past page zero, keep the podium sourced from the true top. */
  private readonly needsFirstStaffPage = computed(() => {
    const view = this.view();
    return (
      view?.role === 'TEACHER' &&
      !!view.page &&
      (view.page.page > 0 || this.narrowed() || !this.isDefaultSort())
    );
  });

  private readonly firstStaffPageResult = toSignal(
    combineLatest([
      this.courseId$.pipe(distinctUntilChanged()),
      this.route.queryParamMap.pipe(
        map(query => query.get('group')),
        distinctUntilChanged(),
      ),
      toObservable(this.rankingRoadmapId),
      toObservable(
        computed(() => {
          const request = this.tableRequest();
          return (
            request.mode === 'page' &&
            (request.page > 0 ||
              request.zone !== 'all' ||
              request.sort !== 'pos' ||
              request.direction !== 'asc')
          );
        }),
      ),
    ]).pipe(
      switchMap(([courseId, group, roadmapId, needsFirstPage]) => {
        if (!courseId || this.isStudent() || !needsFirstPage) {
          return of(null);
        }
        const query: RankingQuery = {
          page: 0,
          size: 100,
          sort: 'pos,asc',
        };
        const request = roadmapId
          ? this.data.getRoadmapRanking(roadmapId, group, { courseCohortId: courseId, query })
          : this.data.getRanking(courseId, group, query);
        return request.pipe(
          map(view => ({ courseId, group, roadmapId, view })),
          catchError(() => of(null)),
          startWith(null),
        );
      }),
    ),
    { initialValue: null },
  );

  private readonly podiumRanking = computed(() => {
    if (!this.needsFirstStaffPage()) return this.view();
    const result = this.firstStaffPageResult();
    return result?.view ?? null;
  });

  /** Order of the course (T-45.11): the one the backend ranks with, and every student sees. */
  protected readonly officialOrder = computed<RankingOrder>(
    () => this.view()?.rankingOrder ?? 'XP',
  );

  /** The page follows the order used by roadmap for the course ranking. */
  protected readonly currentOrder = computed<RankingOrder>(() => this.officialOrder());

  /** Whether staff picked the groups; it starts over with each course. */
  /**
   * Staff look at the students or at the groups of the course (by their averages). Only while the
   * course has groups: a course without them, or participants that did not load, show the students
   * again, since the switch to go back is hidden then.
   */
  protected readonly groupsMode = computed(() => this.groupsPicked() && this.hasGroupRanking());

  /** The ranking of groups needs groups with students; Courses brings them with the participants. */
  protected readonly hasGroupRanking = computed(() => {
    const v = this.view();
    return v?.role === 'TEACHER' && (v.groupMembers?.length ?? 0) > 0;
  });

  protected readonly groupModeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'students', label: this.i18n.t('ranking.groups.students') },
      { value: 'groups', label: this.i18n.t('ranking.groups.groups') },
    ];
  });

  /**
   * Groups of the course ranked by their averages in the order shown (`rankGroups`), filtered by
   * the search, which looks for the group name here.
   */
  protected readonly rankedGroups = computed<RankedGroup[]>(() => {
    const v = this.view();
    if (v?.role !== 'TEACHER') return [];
    // Keep the official course places in group details as well as in the course table.
    const placed = this.inViewOrder(
      v.rows.map(r => this.toLine(r, `${r.name} ${r.lastName}`, false)),
    ).map(line => line.row as RankingRow);
    const all = rankGroups(placed, v.groupMembers ?? [], this.currentOrder(), this.i18n.locale());
    const query = this.searchQuery().trim().toLowerCase();
    return query ? all.filter(group => group.name.toLowerCase().includes(query)) : all;
  });

  /** Group whose detail is open in the side drawer; null when it is closed. */
  protected readonly openGroup = signal<RankedGroup | null>(null);

  /** The ranking of groups compares the whole course, so a picked group filter goes away. */
  protected onGroupsMode(value: string): void {
    const groups = value === 'groups';
    this.groupsPicked.set(groups);
    this.standingFilter.set('all');
    this.page.set(0);
    if (groups && this.selectedGroup()) this.onGroupChange('');
  }

  /**
   * RF-RNK-09: with fewer than 10 enrolled there are no P90/P10 zones, so the table drops the zone
   * headers and the state column and only orders by the active criterion (XP or score).
   */
  protected readonly zonesActive = computed(() => activeCutoffs(this.total()));

  /**
   * Places of the last row of P90 and the first of P10 (RF-RNK-04), counted like the backend: a
   * tenth of the enrolled, at least one. Null without zones.
   */
  protected readonly cutPlaces = computed<{ p90: number; p10: number } | null>(() => {
    if (!this.zonesActive()) return null;
    const currentView = this.view();
    if (currentView?.role === 'TEACHER' && currentView.page) {
      return {
        p90: currentView.cutoffs?.p90 ?? 0,
        p10: currentView.cutoffs?.p10 ?? 0,
      };
    }
    const total = this.total();
    const decile = Math.max(1, Math.floor(total / 10));
    const view = this.view();
    const visible = this.lines();
    const backendP90 = view?.role === 'STUDENT' ? view.cutoffs?.p90?.position : view?.cutoffs?.p90;
    const backendP10 = view?.role === 'STUDENT' ? view.cutoffs?.p10?.position : view?.cutoffs?.p10;
    const p10Ordinal = backendP10;
    const p10Place =
      view?.role === 'TEACHER' && p10Ordinal
        ? (visible[p10Ordinal - 1]?.coursePlace ?? p10Ordinal)
        : (p10Ordinal ?? total - decile + 1);
    return {
      p90: backendP90 ?? 0,
      p10:
        view?.role === 'STUDENT'
          ? view.cutoffs?.p10?.zone === 'p10'
            ? p10Place
            : 0
          : visible.some(line => line.row.zone === 'p10')
            ? p10Place
            : 0,
    };
  });

  protected readonly lines = computed<Line[]>(() => {
    const v = this.view();
    if (!v) return [];
    const courseId = this.courseId() ?? '';
    const lang = this.i18n.lang();
    const all =
      v.role === 'TEACHER'
        ? this.staffRows().map(r => this.toLine(r, `${r.name} ${r.lastName}`, false))
        : v.list.map((r, index) => {
            if ('studentId' in r) {
              const own = r.studentId === v.me?.studentId;
              const name = `${r.name} ${r.lastName}`.trim();
              if (own) return this.toLine(r, name || this.i18n.t('ranking.page.you'), true);
              if (this.fullStudentRanking() && name) return this.toLine(r, name, false);
            }
            // The others get a programming name by their place in the list, so tied rows (same
            // position) still get one each; the row carries it too, for the detail.
            const pseudonym =
              anonymousAlias(courseId, index + 1, lang) ??
              ('pseudonym' in r
                ? r.pseudonym
                : (anonymousAlias(courseId, (index % 512) + 1, lang) ?? ''));
            return this.toLine(censorRow(r, pseudonym), pseudonym, false);
          });
    if (v.role === 'TEACHER' && v.page) return all;
    return this.inViewOrder(all);
  });

  private inViewOrder(lines: Line[]): Line[] {
    return [...lines].sort((a, b) => a.position - b.position);
  }

  protected readonly me = computed(() => this.lines().find(l => l.isMe) ?? null);

  /** Every row of the cohort in the order shown, to measure the gap to the next position. */
  private readonly allRows = computed<(RankingRow | RankingAnonRow)[]>(() =>
    this.lines().map(line => line.row),
  );

  /**
   * Search or state narrow the list: the podium and the cutoff marks no longer stand for the
   * ranking. A group does not: it is a ranking of its own, with its podium and its cutoffs.
   */
  private readonly narrowed = computed(
    () => this.searchQuery().trim().length > 0 || this.standingFilter() !== 'all',
  );

  /** Any filter at all, group included, for "Limpiar filtros". */
  protected readonly hasActiveFilters = computed(() => this.narrowed() || !!this.selectedGroup());

  /** Lines filtered by student search and standing status. */
  protected readonly filteredLines = computed<Line[]>(() => {
    // Roadmap already applied the query, zone and sort to the full dataset before paging.
    const currentView = this.view();
    if (this.staff() && currentView?.role === 'TEACHER' && currentView.page) return this.lines();
    let list = this.lines();
    const standing = this.standingFilter();
    if (standing !== 'all') list = list.filter(l => l.standing === standing);
    const q = foldText(this.searchQuery());
    if (q) {
      const words = q.split(/\s+/);
      list = list.filter(l => {
        const label = l.isMe ? `${l.label} ${this.i18n.t('ranking.page.you')}` : l.label;
        const fields = foldText(`${label} ${l.fileNumber ?? ''}`);
        return words.every(word => fields.includes(word));
      });
    }
    // A student sees the first three, their own place, the last three and the rows on the P90
    // and P10 cutoffs (RF-RNK-03), all anonymous but the own: 1, 2, 3 ... 10 ... 41 ... 91 ... 100.
    if (!this.staff() && this.me() && !this.configuredStudentView()) {
      const last = this.lines().length;
      const cutoffs = this.cutPlaces();
      list = list.filter(
        l =>
          l.position <= 3 ||
          l.isMe ||
          l.position > last - 3 ||
          l.coursePlace === cutoffs?.p90 ||
          l.coursePlace === cutoffs?.p10,
      );
    }

    const field = this.sortField();
    const dir = this.sortDirection();
    const locale = this.i18n.locale();

    if (field === 'pos' && dir === 'asc') {
      return [...list].sort((a, b) => a.position - b.position);
    }

    const order = this.currentOrder();
    return [...list].sort((a, b) => compareLines(a, b, field, dir, locale, order));
  });

  /**
   * Confetti over the podium for a moment when a ranking with a podium opens (the burst of the
   * Sokoban victory: decorative, no pointer events, off with reduced motion). Once per course.
   */
  protected readonly celebrating = signal(false);
  private celebratedCourse: string | null = null;
  private readonly celebrate = effect(onCleanup => {
    const courseId = this.courseId();
    if (
      !courseId ||
      this.configuredStudentView()?.visibility === 'COMPACT' ||
      !this.podium().some(step => step.lead) ||
      this.celebratedCourse === courseId
    )
      return;
    this.celebratedCourse = courseId;
    this.celebrating.set(true);
    const timer = setTimeout(() => this.celebrating.set(false), CELEBRATION_MS);
    onCleanup(() => clearTimeout(timer));
  });

  /**
   * Podium of the course: the first three places of the whole ranking, by position, whatever
   * page or filter the list is on (the scene is the tab, it does not move with them). Tied rows
   * share their step, shown by the own row when it is one of them, so after a tie the bronze may
   * be the 4th place. Small courses keep their students here even before anyone earns XP; a step
   * nobody reached stays, empty.
   */
  protected readonly podium = computed<PodiumStep[]>(() => {
    const view = this.podiumRanking();
    const ranked =
      view?.role === 'TEACHER' && view.page
        ? view.rows.map(row => this.toLine(row, `${row.name} ${row.lastName}`, false))
        : view?.role === 'TEACHER' && this.needsFirstStaffPage()
          ? []
          : this.lines();
    if (view?.role === 'STUDENT' && view.visibility) {
      const compact = view.visibility === 'COMPACT';
      const mine = ranked.findIndex(line => line.isMe);
      const podium = compact
        ? [ranked[mine], ...ranked.filter(line => !line.isMe)]
        : ranked.slice(0, 3);
      return PODIUM_STEPS.map((step, index) => {
        const lead = podium[index] ?? null;
        const medal = !compact
          ? step.medal
          : index === 0
            ? 'ranking.page.you'
            : lead && ranked.indexOf(lead) < mine
              ? 'ranking.settings.previousPosition'
              : 'ranking.settings.nextPosition';
        return { ...step, medal, position: lead?.position ?? null, lead, others: 0 };
      });
    }
    // Small courses keep their students on the podium too: earning no XP yet is not a reason
    // to leave them out of the ranking.
    const places = [...new Set(ranked.map(l => l.position))].sort((x, y) => x - y).slice(0, 3);
    return PODIUM_STEPS.map((step, i) => {
      const position = places[i] ?? null;
      const tied = ranked.filter(l => l.position === position);
      const lead = tied.find(l => l.isMe) ?? tied[0] ?? null;
      return { ...step, position, lead, others: Math.max(0, tied.length - 1) };
    });
  });

  /**
   * Rows of the current page. `cut` marks the first row past the P90 cutoff and the first of P10
   * (RF-RNK-04), while the list is the whole course in its own order; `gapBefore`, the places a
   * student's list skips.
   */
  protected readonly pageRows = computed(() => {
    const all = this.filteredLines();
    const currentView = this.view();
    const serverPage = this.staff() && currentView?.role === 'TEACHER' && currentView.page;
    if (serverPage) {
      return all.map(line => {
        const cut = line.row.cut ?? null;
        return {
          line,
          cut: cut === 'p90' || cut === 'p10' ? cut : null,
          gapBefore: line.row.gapBefore ?? false,
          cutPlace:
            cut === 'p90' || cut === 'p10' ? (this.cutPlaces()?.[cut] ?? line.position) : null,
        };
      });
    }
    const start = this.page() * this.pageSize();
    const marks =
      this.zonesActive() &&
      !this.narrowed() &&
      this.isDefaultSort() &&
      this.currentOrder() === this.officialOrder();
    const cutPlaces = this.cutPlaces();
    return all.slice(start, start + this.pageSize()).map((line, i) => {
      const prev = all[start + i - 1];
      const cut = marks ? this.rankingCutBefore(line, prev) : null;
      const gapBefore = i > 0 && line.displayPosition - prev.displayPosition > 1;
      const cutoffLine = cut === 'p90' ? prev : cut === 'p10' ? line : null;
      return {
        line,
        cut,
        gapBefore,
        cutPlace:
          this.staff() && cutPlaces && cut ? cutPlaces[cut] : (cutoffLine?.coursePlace ?? null),
      };
    });
  });

  /** Row whose detail is open in the side drawer; null when it is closed. */
  protected readonly selected = signal<RankingRow | RankingAnonRow | null>(null);
  protected readonly inspectedTier = signal<PodiumStep['tier'] | null>(null);

  protected closeCharacter(): void {
    this.inspectedTier.set(null);
    this.selected.set(null);
  }

  /**
   * Current lives of a row staff opens. The ranking endpoint does not bring them, so they are read
   * from the student's progress; anonymous rows never ask (RF-RNK-03), and the own row takes them
   * from its own progress (`ownProgress`). `undefined` while loading, null when unavailable.
   */
  private readonly selectedLives = toSignal(
    toObservable(this.selected).pipe(
      switchMap(sel => {
        const courseId = this.courseId();
        if (!this.staff() || !sel || !('studentId' in sel) || !courseId || this.isOwn(sel)) {
          return of(null);
        }
        return this.data.getCurrentLives(courseId, sel.studentId).pipe(
          catchError(() => of(null)),
          startWith(undefined),
        );
      }),
    ),
  );

  /**
   * Account of the open row: the most lives in the course (PAR-12, set by Backoffice per course),
   * so the detail does not show a fixed maximum, and the coins (RF-RNK-07). An anonymous row has
   * no account to read. Null when unavailable.
   */
  private readonly selectedAccount = toSignal(
    toObservable(this.selected).pipe(
      switchMap(sel => {
        const courseId = this.courseId();
        if (!sel || !('studentId' in sel) || !courseId || (!this.staff() && !this.isOwn(sel))) {
          return of(null);
        }
        return this.data
          .getAccount(courseId, sel.studentId, this.isOwn(sel))
          .pipe(catchError(() => of(null)));
      }),
    ),
    { initialValue: null },
  );

  protected readonly selectedMaxLives = computed(() => this.selectedAccount()?.maxLives ?? null);
  protected readonly selectedCoins = computed(() => this.selectedAccount()?.coins ?? null);

  /** Open row with its real current lives, as the detail shows it. */
  protected readonly selectedRow = computed<RankingRow | RankingAnonRow | null>(() => {
    const sel = this.selected();
    if (!sel) return null;
    const own = this.isOwn(sel) ? this.ownProgress : null;
    const lives = own ? (own.hasValue() ? own.value().currentLives : null) : this.selectedLives();
    const row =
      this.hidePeerIdentity() && !this.isOwn(sel)
        ? censorRow(sel, this.i18n.t('ranking.page.hidden.student'))
        : sel;
    const photoUrl = this.photoOf({ isMe: this.isOwn(row), photoUrl: row.photoUrl ?? null });
    return { ...row, lives: lives ?? null, photoUrl: photoUrl ?? null };
  });

  /** Gap of the row whose detail is open. */
  protected readonly selectedGap = computed<PositionGap | null>(() => {
    const sel = this.selected();
    if (this.configuredStudentView()?.hiddenFields?.includes('XP')) return null;
    return sel ? positionGap(sel, this.allRows(), this.currentOrder()) : null;
  });

  /**
   * Progress of the student's own row: its lives and its streak (HU-73, T-73.3), private to the
   * student, so nobody else's row ever asks. One request for both. It names a group: for a student
   * in more than one, the backend answers 400 without it, and the detail showed neither. Lives and
   * streak do not depend on the group, so the picked one, or the first of the student, will do.
   */
  private readonly ownProgress = rxResource({
    params: () => {
      const sel = this.selected();
      const courseId = this.courseId();
      if (!sel || !courseId || !('studentId' in sel) || !this.isOwn(sel)) return undefined;
      const groupId = this.selectedGroup() || this.groupOptions()[0]?.id;
      return { courseId, studentId: sel.studentId, groupId };
    },
    stream: ({ params }) =>
      this.roadmapData.getProgress(params.studentId, params.courseId, params.groupId),
  });

  /**
   * Resolved streak state for the detail: `null` before the own row asks (so the detail shows
   * nothing), loading while the resource reads, and the current/max pair or an error otherwise.
   * `null` data means unknown, never a real zero.
   */
  protected readonly selectedStreakInput = computed<StreakInput | null>(() => {
    this.selected();
    const failed = !!this.ownProgress.error();
    if (!this.ownProgress.hasValue() && !this.ownProgress.isLoading() && !failed) {
      return null;
    }
    if (this.ownProgress.hasValue() && !failed) {
      const progress = this.ownProgress.value();
      return {
        loading: false,
        error: false,
        data: { current: progress.currentStreak, max: progress.maxStreak },
      };
    }
    if (failed) {
      return { loading: false, error: true, data: null };
    }
    return { loading: true, error: false, data: null };
  });

  protected openDetail(line: Line): void {
    this.selected.set(line.row);
  }

  /** A podium step opens the detail of whoever holds it; an empty place has nothing to open. */
  protected openPodiumStep(step: PodiumStep): void {
    if (step.lead) {
      this.inspectedTier.set(this.immersive() ? step.tier : null);
      this.selected.set(step.lead.row);
    }
  }

  /** The complete view keeps the course podium; compact shows only the student's neighborhood. */
  protected readonly scenePodium = computed<PodiumStep[]>(() => {
    const view = this.view();
    if (view?.role !== 'STUDENT' || view.visibility !== 'COMPACT') return this.podium();
    const ranked = this.lines();
    const mine = ranked.findIndex(line => line.isMe);
    if (mine < 0)
      return PODIUM_STEPS.map((step, index) => ({
        ...step,
        lead: ranked[index] ?? null,
        position: ranked[index]?.position ?? null,
        others: 0,
      }));

    // Match the full podium: the best place from the visible window takes the center.
    const from = Math.max(0, Math.min(mine - 1, ranked.length - 3));
    const nearby = ranked.slice(from, from + 3);
    return PODIUM_STEPS.map((step, index) => {
      const lead = nearby[index] ?? null;
      return {
        ...step,
        medal: lead?.isMe
          ? 'ranking.page.you'
          : lead && from + index < mine
            ? 'ranking.settings.previousPosition'
            : 'ranking.settings.nextPosition',
        lead,
        position: lead?.position ?? null,
        others: 0,
      };
    });
  });

  /** Role-permitted names, real places and values for the independent 3D selection. */
  protected readonly podiumStage = computed<RankingPodiumStageStep[]>(() => {
    const score = this.currentOrder() === 'SCORE';
    const hidden = this.configuredStudentView()?.hiddenFields ?? [];
    const hideIdentity = this.hidePeerIdentity();
    const variant =
      this.configuredStudentView()?.visibility === 'COMPACT' && this.lines().some(line => line.isMe)
        ? 'nearby'
        : 'podium';
    return this.scenePodium().map(step => ({
      variant,
      avatarSeed: hideIdentity && step.lead && !step.lead.isMe ? step.lead.label : undefined,
      celebrationDance:
        step.lead && !step.lead.isMe && hideIdentity ? undefined : step.lead?.row.celebrationDance,
      celebrationAvatar: step.lead?.row.celebrationAvatar ?? null,
      badges:
        step.lead && !step.lead.isMe && hidden.includes('BADGES') ? undefined : step.lead?.badges,
      level:
        step.lead && !step.lead.isMe && hidden.includes('LEVEL') ? undefined : step.lead?.level,
      tier: step.tier,
      medalKey: step.medal,
      position:
        variant === 'nearby' ? (step.lead?.displayPosition ?? step.position) : step.position,
      label:
        hideIdentity && step.lead && !step.lead.isMe
          ? this.i18n.t('ranking.page.hidden.student')
          : (step.lead?.label ?? null),
      labelBlurred: hideIdentity && !!step.lead && !step.lead.isMe,
      isMe: step.lead?.isMe ?? false,
      others: step.others,
      value:
        step.lead && (step.lead.isMe || !hidden.includes('XP'))
          ? score
            ? step.lead.avgScore
            : step.lead.xp
          : null,
      metric: score ? 'score' : 'xp',
    }));
  });

  private rankingCutBefore(line: Line, previous?: Line): 'p90' | 'p10' | null {
    if (!previous) return null;
    const cuts = this.cutPlaces();
    if (cuts?.p90 && previous.coursePlace <= cuts.p90 && line.coursePlace > cuts.p90) {
      return 'p90';
    }
    if (cuts?.p10 && previous.coursePlace < cuts.p10 && line.coursePlace >= cuts.p10) {
      return 'p10';
    }
    if (!this.view()?.cutoffs) {
      if (previous.row.zone === 'p90' && line.row.zone !== 'p90') return 'p90';
      if (line.row.zone === 'p10' && previous.row.zone !== 'p10') return 'p10';
    }
    return null;
  }

  /**
   * The table beside the podium, as the ranking of the course reads it: the places in order, with the P90 and P10 cutoffs where they fall (RF-RNK-04), the standing of
   * each row and the student's own row always in it. When the course is longer than the table,
   * it keeps the top three, the bottom three and the student's own row, and marks the jumps.
   * Same names as the lines (aliases for others, RF-RNK-03).
   */
  protected readonly podiumRows = computed<RankingPodiumListRow[]>(() => {
    const score = this.currentOrder() === 'SCORE';
    const peerFields = (this.configuredStudentView()?.hiddenFields ?? []).filter(
      field => field !== 'NAME',
    );
    // The whole course, the podium included: the own row is always in the table, lit.
    const rest = this.lines();
    let shown = rest;
    if (rest.length > PODIUM_LIST_ROWS) {
      shown = rest.filter((line, i) => i < 3 || i >= rest.length - 3 || line.isMe);
    }
    const rows: RankingPodiumListRow[] = shown.map((line, i) => {
      const previous = shown[i - 1];
      const hideName = !line.isMe && this.hidePeerIdentity();
      return {
        position: line.displayPosition,
        sharedPosition: line.sharedPosition,
        blurredFields: line.isMe ? [] : hideName ? ['NAME', ...peerFields] : peerFields,
        label: hideName ? this.i18n.t('ranking.page.hidden.student') : line.label,
        value:
          line.isMe || !this.configuredStudentView()?.hiddenFields?.includes('XP')
            ? score
              ? line.avgScore
              : line.xp
            : null,
        metric: score ? 'score' : 'xp',
        isMe: line.isMe,
        standing:
          !line.isMe && this.configuredStudentView()?.hiddenFields?.includes('STATE')
            ? 'regular'
            : line.standing,
        gapBefore: !!previous && line.displayPosition - previous.displayPosition > 1,
        level:
          !line.isMe && this.configuredStudentView()?.hiddenFields?.includes('LEVEL')
            ? null
            : line.level,
        badges:
          !line.isMe && this.configuredStudentView()?.hiddenFields?.includes('BADGES')
            ? null
            : line.badges,
        mandatoryPct:
          !line.isMe && this.configuredStudentView()?.hiddenFields?.includes('STATE')
            ? null
            : line.mandatoryPct,
        percentile:
          this.zonesActive() &&
          (line.isMe || !this.configuredStudentView()?.hiddenFields?.includes('PERCENTILE'))
            ? line.percentile
            : null,
      };
    });
    const view = this.configuredStudentView();
    if (view?.visibility !== 'COMPACT' || !rows.length) return rows;
    const placeholder = (position: number): RankingPodiumListRow => ({
      position,
      hidden: true,
      label: '',
      value: null,
      metric: score ? 'score' : 'xp',
      isMe: false,
      standing: 'regular',
      gapBefore: false,
      level: null,
      badges: 0,
      mandatoryPct: 0,
      percentile: null,
    });
    if (rows[0].position > 1) rows.unshift(placeholder(1));
    if (view.list.length < view.totalEnrolled && rows.at(-1)!.position < view.totalEnrolled) {
      rows.push({ ...placeholder(view.totalEnrolled), omitPosition: true });
    }
    return rows.map((row, index) => ({
      ...row,
      gapBefore: index > 0 && row.position - rows[index - 1].position > 1,
    }));
  });

  /** Keep the official cuts even when the rows at the boundaries are omitted from the board. */
  protected readonly podiumCutoffs = computed<RankingPodiumCutoff[]>(() => {
    const cuts = this.cutPlaces();
    const rows = this.podiumRows();
    if (!cuts || !rows.length) return [];
    this.i18n.lang();
    return (['p90', 'p10'] as const).flatMap(zone => {
      const position = cuts[zone];
      if (!position) return [];
      const boundary = position + (zone === 'p90' ? 1 : 0);
      const index = rows.findIndex(row => (row.sharedPosition ?? row.position) >= boundary);
      return [
        {
          zone,
          beforeRow: index < 0 ? rows.length : index,
          label: this.i18n.t(`ranking.page.cut.${zone}Position`, { position, total: this.total() }),
        },
      ];
    });
  });

  /** The student's own place for the scene, so they find themselves; null for staff. */
  protected readonly podiumMe = computed(() => {
    const me = this.me();
    if (!me) return null;
    const score = this.currentOrder() === 'SCORE';
    return {
      position: me.displayPosition,
      value: score ? me.avgScore : me.xp,
      metric: score ? ('score' as const) : ('xp' as const),
    };
  });

  protected openPodiumTier(tier: PodiumStep['tier']): void {
    const step = this.scenePodium().find(s => s.tier === tier);
    if (step) this.openPodiumStep(step);
  }

  /**
   * Whether the course has a podium for the 3D scene: loading, errors, the course picker, the
   * ranking of groups and an empty course keep the plain page. It does not depend on the filters
   * or the page of the list, so searching never flips the layout.
   */
  protected readonly sceneAvailable = computed(
    () =>
      !!this.courseId() &&
      !this.loading() &&
      !this.failure() &&
      !this.groupsMode() &&
      this.podium().some(step => step.lead),
  );

  /** The course layout can mount the ranking outlet after navigation finishes. */
  private readonly opensFromArchipelago =
    (this.router.currentNavigation() ?? this.router.lastSuccessfulNavigation())?.extras.info ===
    ARCHIPELAGO_RANKING_NAVIGATION;
  private readonly sceneChosen = linkedSignal({
    source: this.courseId,
    computation: (_courseId, previous) => !previous && this.opensFromArchipelago,
  });
  private readonly sceneRequested = computed(() => this.isStudent() && this.sceneChosen());

  /**
   * The tab is the 3D scene when the person chose it: the shell gives it the whole viewport and
   * the list lives in a panel over it.
   */
  protected readonly immersive = computed(() => this.sceneRequested() && this.sceneAvailable());

  /**
   * Take the whole window while the requested scene is loading or visible.
   */
  protected readonly fullScreen = computed(
    () => this.sceneRequested() && !!this.courseId() && (this.loading() || this.sceneAvailable()),
  );

  protected setScene(scene: boolean): void {
    if (!this.isStudent()) return;
    this.sceneChosen.set(scene);
    this.panelOpen.set(false);
    this.inspectedTier.set(null);
  }

  /** Back to the plain page of the ranking. */
  protected leaveScene(): void {
    this.setScene(false);
  }

  /** The scene and the figures of the podium are in: until then a spinner covers the page. */
  protected readonly podiumSettled = signal(false);

  /** The panel with the position, the filters and the list; closed, the scene is all there is. */
  protected readonly panelOpen = signal(false);
  private readonly document = inject(DOCUMENT);

  protected togglePanel(): void {
    const open = !this.panelOpen();
    this.panelOpen.set(open);
    // The panel is inert while closed: focus moves in once it is not.
    if (open) this.focusAfterRender('ranking-panel');
  }

  protected closePanel(): void {
    if (!this.panelOpen()) return;
    this.panelOpen.set(false);
    this.focusAfterRender('ranking-panel-toggle');
  }

  private focusAfterRender(id: string): void {
    afterNextRender(() => this.document.getElementById(id)?.focus({ preventScroll: true }), {
      injector: this.injector,
    });
  }

  protected readonly staffColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const t = (key: string): string => this.i18n.t(key);
    const metric = this.currentOrder() === 'SCORE' ? 'score' : 'xp';
    return [
      { key: 'pos', header: '#', sortable: true, align: 'center', width: '7rem' },
      {
        key: 'fileNumber',
        header: t('ranking.page.col.fileNumber'),
        sortable: true,
        priority: 'secondary',
      },
      { key: 'name', header: t('ranking.page.col.staffStudent'), sortable: true },
      { key: 'level', header: t('ranking.page.col.level'), sortable: true, align: 'right' },
      { key: 'xp', header: t('ranking.page.col.' + metric), sortable: true, align: 'right' },
      { key: 'badges', header: t('ranking.page.col.badges'), sortable: true, align: 'right' },
      { key: 'mandatory', header: t('ranking.page.col.mandatory'), sortable: true, align: 'right' },
      { key: 'lostLives', header: t('ranking.page.col.lostLives'), sortable: true, align: 'right' },
      ...(this.zonesActive()
        ? ([
            {
              key: 'percentile',
              header: t('ranking.page.col.percentile'),
              sortable: true,
              align: 'right',
              help: t('ranking.page.metricTooltip.percentile'),
            },
            {
              key: 'standing',
              header: t('ranking.page.col.state'),
              sortable: true,
              align: 'center',
            },
          ] satisfies GenericTableColumn[])
        : []),
    ];
  });

  /** The current page for the table: plain values to sort by, and the cutoff marks between rows. */
  protected readonly tableRows = computed<GenericTableRow[]>(() =>
    this.pageRows().flatMap(({ line, cut, cutPlace }) => {
      const row: GenericTableRow = {
        key: this.keyOf(line),
        cut: null,
        pos: line.displayPosition,
        sharedPosition: line.sharedPosition,
        shared: line.shared,
        tiebreak: line.tiebreakKey,
        name: line.label,
        fileNumber: line.fileNumber ?? null,
        level: line.level,
        xp: this.currentOrder() === 'SCORE' ? line.avgScore : line.xp,
        badges: line.badges,
        mandatory: line.mandatoryPct,
        lostLives: line.lostLives ?? null,
        percentile: line.percentile,
        standing: ZONE_ORDER.indexOf(line.standing),
      };
      return cut ? [{ key: `cut-${cut}`, cut, cutPlace }, row] : [row];
    }),
  );

  protected readonly tableSortKey = computed(() => this.sortField());
  protected readonly tableSortDirection = computed(() => this.sortDirection());

  protected readonly isCutRow = (row: GenericTableRow): boolean => !!row['cut'];

  protected readonly staffRowTone = (row: GenericTableRow): 'success' | 'danger' | null => {
    if (this.isCutRow(row)) return null;
    const standing = this.lineOf(row).standing;
    return standing === 'promo' ? 'success' : standing === 'risk' ? 'danger' : null;
  };

  protected readonly rowToneLabels = computed(() => {
    this.i18n.lang();
    return {
      success: this.i18n.t(STATE_LABEL.promo),
      danger: this.i18n.t(STATE_LABEL.risk),
    };
  });

  /** A student's columns: none sorts, since a student's ranking only goes by XP. */
  protected readonly studentColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const t = (key: string): string => this.i18n.t(key);
    return [
      { key: 'pos', header: '#', align: 'center', width: '7rem' },
      { key: 'name', header: t('ranking.page.col.student') },
      { key: 'level', header: t('ranking.page.col.level'), align: 'right', priority: 'secondary' },
      {
        key: 'xp',
        header: t(
          this.currentOrder() === 'SCORE' ? 'ranking.page.col.score' : 'ranking.page.col.xp',
        ),
        align: 'right',
      },
      {
        key: 'badges',
        header: t('ranking.page.col.badges'),
        align: 'right',
        priority: 'secondary',
      },
      ...(this.zonesActive()
        ? ([
            {
              key: 'percentile',
              header: t('ranking.page.col.percentile'),
              align: 'right',
              priority: 'secondary',
              help: t('ranking.page.metricTooltip.percentile'),
            },
            { key: 'standing', header: t('ranking.page.col.state'), align: 'center' },
          ] satisfies GenericTableColumn[])
        : []),
    ];
  });

  /**
   * A student's current page for the table: the cutoff marks, and a rule before a row whose place
   * the list skips (the top, their own place, the bottom), as separators between the rows.
   */
  protected readonly studentRows = computed<GenericTableRow[]>(() => {
    const view = this.configuredStudentView();
    // The full list has consecutive rows even when tied places skip numbers.
    const showGaps = !this.fullStudentRanking();
    const rows = this.pageRows().flatMap(({ line, cut, gapBefore, cutPlace }) => {
      const key = this.keyOf(line);
      const row: GenericTableRow = {
        key,
        pos: line.position,
        displayPosition: line.displayPosition,
        sharedPosition: line.sharedPosition,
        shared: line.shared,
        tiebreak: line.tiebreakKey,
        name: line.label,
        level: line.level,
        xp: this.currentOrder() === 'SCORE' ? line.avgScore : line.xp,
        badges: line.badges,
        percentile: line.percentile,
        standing: line.standing,
      };
      return [
        ...(showGaps && gapBefore ? [{ key: `gap-${key}`, gap: true }] : []),
        ...(cut && !view ? [{ key: `cut-${cut}`, cut, cutPlace }] : []),
        row,
      ];
    });
    if (!view || !rows.length) return rows;
    const compact = view.visibility === 'COMPACT';
    if (compact && Number(rows[0]['pos']) > 1) {
      rows.unshift({ key: 'hidden-first', pos: 1, hidden: true });
    }
    if (
      compact &&
      view.list.length < view.totalEnrolled &&
      Number(rows.at(-1)?.['pos']) < view.totalEnrolled
    ) {
      rows.push({ key: 'hidden-last', pos: view.totalEnrolled, hidden: true, omitPosition: true });
    }
    const cutPlaces = this.cutPlaces();
    if (!cutPlaces) return rows;
    for (const cut of ['p90', 'p10'] as const) {
      const cutPlace = cutPlaces[cut];
      if (!cutPlace) continue;
      const boundary = cutPlace + (cut === 'p90' ? 1 : 0);
      const index = rows.findIndex(row => Number(row['pos']) >= boundary);
      if (!compact && (index < 0 || boundary < (this.pageRows()[0]?.line.position ?? 0))) continue;
      rows.splice(index < 0 ? rows.length : index, 0, {
        key: `cut-${cut}`,
        cut,
        cutPlace,
      });
    }
    return rows;
  });

  protected readonly isStudentSeparatorRow = (row: GenericTableRow): boolean =>
    !!row['cut'] || !!row['gap'];

  protected studentFieldHidden(row: GenericTableRow, field: string): boolean {
    if (row['hidden'] || this.isStudentSeparatorRow(row)) return false;
    const view = this.configuredStudentView();
    if (!view || this.lineOf(row).isMe) return false;
    const fields: Record<string, string> = {
      level: 'LEVEL',
      xp: 'XP',
      badges: 'BADGES',
      percentile: 'PERCENTILE',
      standing: 'STATE',
    };
    return (
      view.hiddenFields?.includes(fields[field] as NonNullable<typeof view.hiddenFields>[number]) ??
      false
    );
  }

  /** Green candidates (RF-RNK-05), red risk (RF-RNK-06), and the own row when it is in no zone. */
  protected readonly studentRowTone = (
    row: GenericTableRow,
  ): 'success' | 'danger' | 'primary' | null => {
    if (this.isStudentSeparatorRow(row) || row['hidden']) return null;
    const line = this.lineOf(row);
    if (!this.studentFieldHidden(row, 'standing')) {
      if (line.standing === 'promo') return 'success';
      if (line.standing === 'risk') return 'danger';
    }
    return line.isMe ? 'primary' : null;
  };

  protected readonly studentRowToneLabels = computed(() => {
    this.i18n.lang();
    return {
      success: this.i18n.t(STATE_LABEL.promo),
      danger: this.i18n.t(STATE_LABEL.risk),
      primary: this.i18n.t('ranking.page.you'),
    };
  });

  /**
   * One key per line: its index in `lines()`. The course place is not unique: a student's partial
   * list can give two tied lines the same place, and a shared key would render one of them twice.
   */
  private readonly keysByLine = computed(
    () => new Map<Line, string>(this.lines().map((line, index) => [line, `line-${index}`])),
  );

  private readonly linesByKey = computed(
    () => new Map<string, Line>(this.lines().map((line, index) => [`line-${index}`, line])),
  );

  private keyOf(line: Line): string {
    return this.keysByLine().get(line) ?? `line-${line.position}-${line.label}`;
  }

  protected lineOf(row: GenericTableRow): Line {
    return this.linesByKey().get(String(row['key']))!;
  }

  protected openStaffRow(row: GenericTableRow): void {
    if (!this.isCutRow(row)) this.openDetail(this.lineOf(row));
  }

  protected readonly selectedRowKey = computed(() => {
    const selected = this.selected();
    const line = selected && this.lines().find(candidate => candidate.row === selected);
    return line ? this.keyOf(line) : null;
  });

  protected stateKey(standing: Standing): string {
    return STATE_LABEL[standing];
  }

  protected standingTone(standing: Standing): 'success' | 'danger' | 'neutral' {
    return standing === 'promo' ? 'success' : standing === 'risk' ? 'danger' : 'neutral';
  }

  protected retry(): void {
    this.reloadCount.update(count => count + 1);
  }

  private toLine(r: RankingRow | RankingAnonRow, label: string, isMe: boolean): Line {
    return {
      position: r.position,
      displayPosition: r.displayPosition ?? r.position,
      sharedPosition:
        r.tiebreak === 'shared' && r.displayPosition !== undefined ? r.position : null,
      label,
      isMe,
      photoUrl: r.photoUrl ?? null,
      level: r.nodeLevel,
      xp: r.xpTotal,
      avgScore: r.avgScore ?? null,
      badges: r.badges,
      fileNumber: 'fileNumber' in r ? r.fileNumber : null,
      mandatoryPct: r.mandatoryPassedPct,
      lostLives: r.lostLives,
      coursePlace: r.position,
      percentile: r.percentile,
      standing: standingOf(r),
      tiebreakKey: r.tiebreak && r.tiebreak !== 'shared' ? TIEBREAK_KEY[r.tiebreak] : null,
      shared: r.tiebreak === 'shared',
      row: r,
    };
  }
}
