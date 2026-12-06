import {
  Component,
  ChangeDetectionStrategy,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  untracked,
  inject,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';

import {
  type Observable,
  catchError,
  concatMap,
  defer,
  from,
  map,
  of,
  throwError,
  toArray,
} from 'rxjs';

import {
  type GenericAchievementBadge,
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCheckbox,
  GenericModal,
  GenericCombobox,
  type GenericComboboxOption,
  GenericConfirmModal,
  GenericDisclosure,
  GenericEmptyState,
  GenericInput,
  GenericSearchField,
  GenericSegmented,
  type GenericSegmentedOption,
  GenericSpinner,
  GenericSubtitle,
  GenericTable,
  type GenericTableColumn,
  GenericTableCell,
  type GenericTableRow,
  GenericText,
  GenericTextarea,
  GenericTitle,
  GenericViewToggle,
  type ViewMode,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { valueOr } from '../../../../core/http';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { HelpHintBesideTitleDirective } from '../../../../core/ui/help-hint/help-hint-beside-title.directive';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { WholeNumberFieldDirective } from '../../../../core/ui/whole-number-field/whole-number-field.directive';
import { AccountingService } from '../../../accounting/data-access/accounting.service';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';
import { safeReturnUrl } from '../../../../core/utils/safe-return-url';

import { BadgesDataPort } from '../../data-access/badges/badges-data.port';
import { BadgesApiError } from '../../data-access/badges-http/http-badges.adapter';
import { isSessionFailure } from '../../data-access/load-failure';
import {
  BADGE_DESCRIPTION_MAX_LENGTH,
  CRITERION_LABEL,
  CRITERION_SPECIFIC_NODE,
  isBadgeEditable,
  isBuiltDescription,
  CRITERIA_WITH_VALUE,
  BadgeCriterion,
  BadgeCatalog,
  BadgeOrigin,
  NewBadge,
  BadgeType,
  BadgeCategory,
  BadgeIconTier,
  badgeCategory,
} from '../../data-access/badges/badges.models';
import { badgeReason } from '../../data-access/badges/badge-showcase';
import {
  type BadgeNodeRef,
  badgeDescription,
  badgeName,
  nodeRule,
  ruleKey,
} from '../../data-access/badges/badge-text';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { RecoveryEventsService } from '../../data-access/recovery/recovery-events.service';
import { AuthService } from '../../../../core/auth/auth.service';
import { debounceBurst } from '../../data-access/recovery/event-burst';
import { RoadmapRoleService } from '../../data-access/session/roadmap-role.service';
import { BadgeCatalogCardComponent } from '../../ui/badge-catalog-card/badge-catalog-card.component';
import { StudentBadgesComponent } from '../../ui/student-badges/student-badges.component';
import { BADGE_ICONS } from '../../ui/badge-icons/badge-icons';
import { recommendedIcons } from '../../ui/badge-icons/badge-icon-groups';
import { tintIcon } from '../../ui/badge-icons/badge-icon-tier';
import { BadgeTierPickerComponent } from '../../ui/badge-tier-picker/badge-tier-picker.component';
import {
  BadgeIconPickerComponent,
  type BadgeIconOption,
} from '../../ui/badge-icon-picker/badge-icon-picker.component';
import type { BadgeIcon } from '../../ui/badge-icons/badge-icons';
import { GENERIC_ICONS } from '../../ui/badge-icons/generic-icons';
import type { GenericIcon } from '../../ui/badge-icons/generic-icons';
import { insigniaArtOf, insigniaColorOf } from '../../ui/badge-icons/insignia-art';
import { insignia3dImageOf } from '../../ui/badge-icons/insignia-3d';
import { injectInsigniaThemeKey } from '../../ui/badge-icons/insignia-theme-key';
import { BADGES_CATALOG_HELP_TOPICS } from './help-topics';
import { BadgeStatsComponent } from '../../ui/badge-stats/badge-stats.component';
import { PixelIconComponent } from '../../ui/pixel-icon/pixel-icon.component';
import { foldText } from '../../../../core/utils/fold-text';

const DUPLICATE_NAME_KEY = 'badges.catalog.errors.duplicateName';
const DUPLICATE_RULE_KEY = 'badges.catalog.errors.duplicateRule';

/**
 * What a teacher can reward when creating a badge, in the order of the selector. The other
 * criteria already come with the platform (the fixed badges), so creating them again would only
 * duplicate them; `NODE` is the badge of one node of the roadmap, which the platform cannot bring.
 */
const REWARD_KINDS = ['MIN_XP', 'LEVEL_REACHED', 'MAX_STREAK', 'ZONE_P90', 'NODE'] as const;
type RewardKind = (typeof REWARD_KINDS)[number];
const CATEGORIES: BadgeCategory[] = ['PROGRESS', 'PERFORMANCE', 'NODES'];
/** Art of milestone, level and streak that a teacher's badge may use besides the generic icons. */
const ART_ICONS = [
  'badge_milestone_xp_bronze',
  'badge_milestone_xp_silver',
  'badge_milestone_xp_gold',
  'badge_level_up',
  'badge_streak_flame',
  'badge_first_steps',
  'badge_explorer',
  'badge_marathon',
  'badge_pioneer',
  'badge_perfect_section',
  'badge_first_try',
  'badge_second_chance',
  'badge_elite_zone',
  'badge_boss',
  'badge_event',
];
/**
 * The badges a new course can start with: the ones the platform used to bring, now created for
 * the course so the teacher can change or remove them. `key` names them in the dictionary.
 */
const SUGGESTED_BADGES: {
  key: string;
  icon: string;
  criterion: BadgeCriterion;
  value: number;
}[] = [
  { key: 'xpBronze', icon: 'badge_milestone_xp_bronze', criterion: 'MIN_XP', value: 600 },
  { key: 'xpSilver', icon: 'badge_milestone_xp_silver', criterion: 'MIN_XP', value: 1800 },
  { key: 'xpGold', icon: 'badge_milestone_xp_gold', criterion: 'MIN_XP', value: 4200 },
  { key: 'level', icon: 'badge_level_up', criterion: 'LEVEL_REACHED', value: 2 },
  { key: 'streak30', icon: 'badge_streak_flame', criterion: 'MAX_STREAK', value: 30 },
  { key: 'streak60', icon: 'badge_streak_flame', criterion: 'MAX_STREAK', value: 60 },
  { key: 'streak90', icon: 'badge_streak_flame', criterion: 'MAX_STREAK', value: 90 },
];
/**
 * The backend answers 400 `badge.value-out-of-range` beyond these caps (XP up to 1,000,000 and a
 * streak up to 365 days), which the form could only show as «invalid criterion, value or icon». The
 * front replicates them to say it before sending: if one side changes, change the other. The default
 * curve ends at 17,000 XP, so the XP cap is about 60 times that.
 */
const XP_MAX = 1_000_000;
const STREAK_MAX = 365;
/** Highest «top %» of the ranking a badge can ask for (the backend answers 400 beyond it). */
const TOP_PERCENT_MAX = 50;
/** Most levels a course can have (PAR-09 allows 200); used while the real count is not known. */
const LEVELS_MAX = 200;
const VIEW_KEY = 'tpi.view.roadmap.badges';
/** Where the student's choice of cards or list in «Mis insignias» is remembered. */
const MINE_VIEW_KEY = 'tpi.view.roadmap.mybadges';
/** Value of the «all» option of a filter list, which cannot use an empty one. */
const ALL = 'all';

/** True when the badge is already gone: another tab or another teacher removed it (404). */
function isNotFound(err: unknown): boolean {
  return err instanceof BadgesApiError && (err.status === 404 || err.code === 'badge.not-found');
}

/** i18n key of a remove failure; a 403 (not owner / system badge) is the forbidden message. */
function removeErrorMessageKey(err: unknown): string {
  if (err instanceof BadgesApiError) {
    if (err.status === 401) return 'badges.catalog.errors.session';
    if (err.status === 429) return 'badges.catalog.errors.limited';
    if (
      err.status === 403 ||
      err.code === 'course.not-owner' ||
      err.code === 'badge.system-readonly'
    ) {
      return 'badges.catalog.errors.forbidden';
    }
    if (isNotFound(err)) {
      return 'badges.catalog.errors.notFound';
    }
  }
  return 'badges.catalog.errors.deleteGeneric';
}

/** i18n key of a failure of turning a badge off or on. */
function visibilityErrorMessageKey(err: unknown): string {
  if (err instanceof BadgesApiError) {
    if (err.status === 401) return 'badges.catalog.errors.session';
    if (err.status === 429) return 'badges.catalog.errors.limited';
    if (err.status === 403 || err.code === 'course.not-owner') {
      return 'badges.catalog.errors.forbidden';
    }
    if (isNotFound(err)) return 'badges.catalog.errors.notFound';
  }
  return 'badges.catalog.errors.visibilityGeneric';
}

/** Maps a create failure to the i18n key of its message; anything unexpected gets the generic one. */
function createErrorKey(err: unknown, editing = false): string {
  if (err instanceof BadgesApiError) {
    if (err.code === 'badge.duplicate-rule') return DUPLICATE_RULE_KEY;
    if (err.status === 409 || err.code === 'badge.duplicate-name') return DUPLICATE_NAME_KEY;
    if (err.code === 'badge.value-out-of-range') return 'badges.catalog.errors.valueOutOfRange';
    if (err.code === 'badge.criterion-not-allowed') {
      return 'badges.catalog.errors.criterionNotAllowed';
    }
    if (err.status === 403 || err.code === 'course.not-owner') {
      return 'badges.catalog.errors.forbidden';
    }
    // An edit only changes name, description and icon: the criterion is not the teacher's to fix.
    if (err.status === 400) {
      return editing ? 'badges.catalog.errors.invalidEdit' : 'badges.catalog.errors.invalid';
    }
  }
  return editing ? 'badges.catalog.errors.genericEdit' : 'badges.catalog.errors.generic';
}

/**
 * Badge catalog (PROFESOR — the student sees the ones earned from their row in the
 * ranking or their inventory, not this full catalog). Creating ("ï¼‹ Nueva insignia") is PROFESOR only
 * (roadmap-requerimientos.md §9).
 */
@Component({
  selector: 'app-badges-catalog-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    BadgeCatalogCardComponent,
    BadgeIconPickerComponent,
    BadgeTierPickerComponent,
    BadgeStatsComponent,
    GenericBadge,
    GenericSegmented,
    OverlayFocusDirective,
    PageComponent,
    PixelIconComponent,
    StudentBadgesComponent,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCheckbox,
    GenericModal,
    GenericCombobox,
    GenericConfirmModal,
    GenericDisclosure,
    GenericEmptyState,
    GenericInput,
    GenericSearchField,
    GenericSpinner,
    GenericSubtitle,
    GenericTable,
    GenericTableCell,
    GenericText,
    GenericTextarea,
    GenericTitle,
    GenericViewToggle,
    WholeNumberFieldDirective,
    HelpHintBesideTitleDirective,
    HelpHintComponent,
    TPipe,
  ],
  templateUrl: './badges-catalog-page.component.html',
  styleUrl: './badges-catalog-page.component.css',
})
export class BadgesCatalogPageComponent {
  protected readonly help = BADGES_CATALOG_HELP_TOPICS;
  private readonly i18n = inject(I18nPort);
  /** What the drawn badge images depend on; shared by every screen that draws them. */
  private readonly insigniaThemeKey = injectInsigniaThemeKey();
  private readonly injector = inject(Injector);
  protected readonly roles = inject(RoadmapRoleService);
  /** A student sees «Mis insignias» instead of the catalog. */
  protected readonly isStudent = computed(() => this.roles.role() === 'STUDENT');
  protected readonly store = inject(RoadmapStore);
  private readonly data = inject(BadgesDataPort);
  private readonly events = inject(RecoveryEventsService);
  private readonly auth = inject(AuthService);
  private readonly route = inject(ActivatedRoute);
  private readonly permissions = inject(PermissionsService);

  private readonly paramMap = this.route.paramMap
    ? toSignal(this.route.paramMap, {
        initialValue: this.route.snapshot?.paramMap,
      })
    : signal(this.route.snapshot?.paramMap ?? null);

  /** The editor mounts this page as its `badges` child, under `teacher/course/:id`. */
  private readonly parentParamMap = this.route.parent
    ? toSignal(this.route.parent.paramMap, {
        initialValue: this.route.parent.snapshot.paramMap,
      })
    : signal(null);

  protected readonly courseCohortId = computed(() => {
    return this.paramMap()?.get('id') ?? this.parentParamMap()?.get('id') ?? '';
  });

  private readonly catalog = this.data.catalogResource(() => {
    const cohortId = this.courseCohortId();
    return !this.isStudent() && this.permissions.can('manageBadges') && cohortId
      ? cohortId
      : undefined;
  });
  protected readonly badges = computed(() => (this.catalog.hasValue() ? this.catalog.value() : []));
  protected readonly loading = computed(() => !this.isStudent() && this.catalog.isLoading());
  protected readonly loadError = computed(
    () =>
      !this.isStudent() &&
      (!this.courseCohortId() ||
        !this.permissions.can('manageBadges') ||
        (!this.catalog.isLoading() && !!this.catalog.error())),
  );
  protected readonly loadSessionFailed = computed(() => isSessionFailure(this.catalog.error()));
  protected readonly nodeOptionsFailed = computed(
    () => !this.isStudent() && !!this.courseCohortId() && this.store.roadmapStatus() === 'error',
  );
  protected readonly nodeOptionsLoading = computed(
    () => !this.isStudent() && !!this.courseCohortId() && this.store.roadmapStatus() === 'loading',
  );

  private readonly accounting = inject(AccountingService, { optional: true });

  constructor() {
    effect(onCleanup => {
      const courseId = this.courseCohortId();
      const studentId = this.auth.currentUser()?.id;
      if (!this.isStudent() || !courseId || !studentId) return;
      const unsubscribe = this.events.subscribe(courseId, (type, payload) => {
        if (
          type === 'resync' ||
          (type === 'badges_changed' && isBadgeEventForStudent(payload, studentId))
        )
          this.studentBadgeRefresh.update(count => count + 1);
      });
      onCleanup(unsubscribe);
    });
    effect(onCleanup => {
      const courseId = this.courseCohortId();
      if (this.isStudent() || !this.permissions.can('manageBadges') || !courseId) return;
      const reloadStats = debounceBurst(() => {
        if (this.statsOpen()) this.stats.reload();
      });
      const unsubscribe = this.events.subscribe(courseId, (type, payload) => {
        if (type === 'resync') {
          this.catalog.reload();
          reloadStats();
          return;
        }
        if (type !== 'badges_changed') return;
        // `awarded` reaches staff each time a student earns a badge: it moves the statistics, not the catalog.
        if (!isAwardedEvent(payload)) this.catalog.reload();
        reloadStats();
      });
      onCleanup(() => {
        unsubscribe();
        reloadStats.cancel();
      });
    });
    inject(BreadcrumbService).bindPageCrumbs(() => {
      if (!this.isStudent()) return [];
      const cohortId = this.courseCohortId();
      if (!cohortId) return [];
      const userAccounting = this.accounting?.userAccounting;
      const courseName = userAccounting
        ? valueOr(userAccounting, undefined)
            ?.courses.find(c => c.courseId === cohortId)
            ?.courseName.trim()
        : undefined;
      const label = courseName && courseName.length > 0 ? courseName : null;
      return [
        { label: this.i18n.t('navbar.items.dashboard'), path: '/dashboard' },
        ...(label
          ? [
              {
                label,
                path: `/courses/${cohortId}/general`,
              },
            ]
          : []),
      ];
    }, 'before');
    effect(() => {
      this.openRoadmap();
    });
  }

  // ── layout (cards or list) ─────────────────────────────────
  protected readonly view = signal<ViewMode>(readPersistedViewMode(VIEW_KEY, 'cards'));
  protected readonly isTeacher = computed(() => this.roles.role() === 'TEACHER');

  /** Cards or list of «Mis insignias»; the toggle sits in the header, next to the title. */
  protected readonly mineView = signal<ViewMode>(readPersistedViewMode(MINE_VIEW_KEY, 'cards'));
  protected readonly studentBadgeRefresh = signal(0);

  protected onMineViewChange(mode: ViewMode): void {
    this.mineView.set(mode);
    persistViewMode(MINE_VIEW_KEY, mode);
  }

  protected onViewChange(mode: ViewMode): void {
    this.view.set(mode);
    persistViewMode(VIEW_KEY, mode);
  }

  /** Columns of the list; the actions column is the teacher's only. */
  protected readonly tableColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const columns: GenericTableColumn[] = [
      { key: 'name', header: this.i18n.t('badges.catalog.colName') },
      {
        key: 'description',
        header: this.i18n.t('badges.catalog.colDescription'),
        priority: 'secondary',
      },
      { key: 'category', header: this.i18n.t('badges.catalog.colCategory'), priority: 'secondary' },
      { key: 'origin', header: this.i18n.t('badges.catalog.colOrigin'), priority: 'secondary' },
    ];
    if (this.isTeacher()) {
      columns.push({ key: 'actions', header: this.i18n.t('badges.catalog.colActions') });
    }
    return columns;
  });

  /** Text typed in the search field; it filters the cards and the list alike. */
  protected readonly query = signal('');

  private categoryText(b: BadgeCatalog): string {
    return this.i18n.t(`badges.catalog.category.${badgeCategory(b)}`);
  }

  /** What the category tag means, shown as its explanation. */
  protected categoryExplanation(b: BadgeCatalog): string {
    this.i18n.lang();
    return this.i18n.t(`badges.catalog.categoryExplanation.${badgeCategory(b)}`);
  }

  /** What the origin tag means: a platform badge is fixed, a course badge can be changed. */
  protected originExplanation(b: BadgeCatalog): string {
    this.i18n.lang();
    return this.i18n.t(
      b.origin === 'SYSTEM'
        ? 'badges.catalog.systemExplanation'
        : 'badges.catalog.teacherExplanation',
    );
  }

  private originText(b: BadgeCatalog): string {
    return this.i18n.t(`badges.catalog.origin.${b.origin}`);
  }

  /** Category the catalog is narrowed to; empty shows all. */
  protected readonly categoryFilter = signal<BadgeCategory | ''>('');
  /** Origin the catalog is narrowed to: the badges of the course or the ones of the platform. */
  protected readonly originFilter = signal<BadgeOrigin | ''>('');
  protected readonly sort = signal<string>('name-asc');

  protected readonly categoryFilterOptions = computed<GenericComboboxOption[]>(() => {
    this.i18n.lang();
    return [
      { value: ALL, label: this.i18n.t('badges.catalog.filterAll') },
      ...CATEGORIES.map(c => ({ value: c, label: this.i18n.t(`badges.catalog.category.${c}`) })),
    ];
  });

  protected readonly originFilterOptions = computed<GenericComboboxOption[]>(() => {
    this.i18n.lang();
    return [
      { value: ALL, label: this.i18n.t('badges.catalog.filterAll') },
      { value: 'TEACHER', label: this.i18n.t('badges.catalog.origin.TEACHER') },
      { value: 'SYSTEM', label: this.i18n.t('badges.catalog.origin.SYSTEM') },
    ];
  });

  protected readonly sortOptions = computed<GenericComboboxOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'name-asc', label: this.i18n.t('badges.catalog.sortNameAsc') },
      { value: 'name-desc', label: this.i18n.t('badges.catalog.sortNameDesc') },
    ];
  });

  /**
   * Badges that match the search (name, description, type or origin, accents ignored) and the
   * filters, in the order chosen.
   */
  protected readonly visibleBadges = computed(() => {
    const lang = this.i18n.lang();
    const wanted = foldText(this.query());
    const category = this.categoryFilter();
    const origin = this.originFilter();
    const direction = this.sort() === 'name-desc' ? -1 : 1;
    return this.badges()
      .filter(
        b =>
          (this.showHidden() || !b.hidden) &&
          (!category || badgeCategory(b) === category) &&
          (!origin || b.origin === origin) &&
          (!wanted ||
            foldText(
              [
                badgeName(this.i18n, b),
                badgeDescription(this.i18n, this.withNode(b)),
                this.categoryText(b),
                this.originText(b),
              ].join(' '),
            ).includes(wanted)),
      )
      .sort(
        (x, y) => direction * badgeName(this.i18n, x).localeCompare(badgeName(this.i18n, y), lang),
      );
  });

  /** The catalog also lists the system badges the teacher turned off in the course. */
  protected readonly showHidden = signal(false);

  /** The statistics section is open; the numbers are only asked for once it is. */
  protected readonly statsOpen = signal(false);
  protected readonly stats = rxResource({
    params: () =>
      this.isTeacher() && this.statsOpen() ? this.courseCohortId() || undefined : undefined,
    stream: ({ params }) => this.data.getStats(params),
  });
  protected readonly hiddenCount = computed(() => this.badges().filter(b => b.hidden).length);
  /** A badge is being turned off or back on. */
  protected readonly changingVisibility = signal(false);
  /** i18n key of the last failure of turning a badge off or on, shown in a danger callout. */
  protected readonly visibilityErrorKey = signal<string | null>(null);

  /** Badge the professor asked to hide and has not confirmed yet; null when no question is open. */
  protected readonly hideTarget = signal<BadgeCatalog | null>(null);

  /** Showing a badge again is immediate; hiding it first asks, because students stop seeing it. */
  protected requestVisibility(badge: BadgeCatalog): void {
    if (badge.hidden) {
      this.changeVisibility(badge, false);
      return;
    }
    this.hideTarget.set(badge);
  }

  protected confirmHide(): void {
    const badge = this.hideTarget();
    this.hideTarget.set(null);
    if (badge) this.changeVisibility(badge, true);
  }

  /**
   * Turns a system badge off in the course or back on, then reloads the catalog. Off, it is not
   * awarded nor shown to the students; what they already earned stays. Hiding is confirmed in
   * `requestVisibility`; this does the change.
   */
  protected changeVisibility(badge: BadgeCatalog, hidden: boolean): void {
    if (this.changingVisibility()) return;
    this.changingVisibility.set(true);
    this.visibilityErrorKey.set(null);
    this.data.setHidden(this.courseCohortId(), badge.badgeId, hidden).subscribe({
      next: () => {
        this.changingVisibility.set(false);
        this.load();
      },
      error: (err: unknown) => {
        this.changingVisibility.set(false);
        this.visibilityErrorKey.set(visibilityErrorMessageKey(err));
      },
    });
  }

  protected readonly searching = computed(() => this.query().trim() !== '');
  /** A search or a filter narrows the catalog. */
  protected readonly filtering = computed(
    () => this.searching() || this.categoryFilter() !== '' || this.originFilter() !== '',
  );

  protected clearFilters(): void {
    this.query.set('');
    this.categoryFilter.set('');
    this.originFilter.set('');
  }

  protected toCategoryFilter(value: string): BadgeCategory | '' {
    return CATEGORIES.find(c => c === value) ?? '';
  }

  protected toOriginFilter(value: string): BadgeOrigin | '' {
    return value === 'TEACHER' || value === 'SYSTEM' ? value : '';
  }

  /** «n resultados», read by screen readers when the search narrows the catalog. */
  protected readonly resultsLabel = computed(() => {
    this.i18n.lang();
    const count = this.visibleBadges().length;
    return count === 1
      ? this.i18n.t('common.filters.resultsOne')
      : this.i18n.t('common.filters.results', { count });
  });

  protected readonly tableRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return this.visibleBadges().map(b => ({
      badgeId: b.badgeId,
      name: b.hidden
        ? `${badgeName(this.i18n, b)} · ${this.i18n.t('badges.catalog.hiddenTag')}`
        : badgeName(this.i18n, b),
      description: badgeDescription(this.i18n, this.withNode(b)),
      category: this.categoryText(b),
      origin: this.originText(b),
      actions: '',
    }));
  });

  private readonly badgeById = computed(() => new Map(this.badges().map(b => [b.badgeId, b])));

  /** Badge behind a table row; the cell templates need the full object, the row only has text. */
  protected badgeOf(row: GenericTableRow): BadgeCatalog | undefined {
    return this.badgeById().get(String(row['badgeId']));
  }

  load(): void {
    this.catalog.reload();
  }

  protected retry(): void {
    if (!this.courseCohortId() || this.isStudent()) return;
    if (this.store.roadmapStatus() === 'error') this.openRoadmap();
    if (this.catalog.error() && !this.catalog.isLoading()) this.load();
  }

  private openRoadmap(): void {
    const id = this.courseCohortId();
    // The student needs it too: a badge of a node says which node earns it.
    if (id) untracked(() => this.store.open(id));
  }

  private readonly router = inject(Router);

  /** Where the student came from, when the celebration sent them here (only a local path). */
  private readonly returnUrl = toSignal(
    this.route.queryParamMap.pipe(map(params => safeReturnUrl(params.get('returnUrl')))),
    { initialValue: safeReturnUrl(this.route.snapshot.queryParamMap.get('returnUrl')) },
  );

  /** The place the student goes back to from «Mis insignias»: where they came from, or the course. */
  protected readonly courseLink = computed(() => {
    const returnUrl = this.returnUrl();
    return returnUrl
      ? this.router.parseUrl(returnUrl)
      : ['/courses', this.courseCohortId(), 'general'];
  });

  protected readonly backLabelKey = computed(() =>
    this.returnUrl() ? 'badges.mine.backToRoadmap' : 'badges.mine.backLabel',
  );

  /** Every node of the roadmap with its unit, by id, for the badges that are tied to a node. */
  protected readonly nodes = computed(
    () =>
      new Map(
        this.store
          .sections()
          .flatMap(u =>
            u.activities.map(a => [a.id, { name: a.name, unit: u.name }] as [string, BadgeNodeRef]),
          ),
      ),
  );

  // ── creation ("ï¼‹ New badge") ──────────────────────────────
  protected readonly showForm = signal(false);
  /** Badge being edited (HU-20, T-30.1); null while creating a new one. */
  protected readonly editing = signal<BadgeCatalog | null>(null);
  /** Description the teacher writes when editing; on create it is built from the rule. */
  protected readonly description = signal('');
  protected readonly descriptionMax = BADGE_DESCRIPTION_MAX_LENGTH;
  protected readonly isBadgeEditable = isBadgeEditable;
  protected readonly saving = signal(false);
  /** Grows each time a form opens, closes or sends: an answer only touches the form it came from. */
  private formAttempt = 0;
  /** i18n key of the last create error, shown in the form's danger callout. */
  protected readonly errorKey = signal<string | null>(null);
  /** The backend rejected the name (409): the Nombre field is marked invalid and linked to the error. */
  protected readonly nameRejected = computed(() => this.errorKey() === DUPLICATE_NAME_KEY);
  /** Host of the Nombre field; its native input gets the focus when the name is rejected. */
  private readonly nameInput = viewChild<string, ElementRef<HTMLElement>>('nameInput', {
    read: ElementRef,
  });
  protected readonly name = signal('');
  protected readonly iconSel = signal<string | null>(null);
  /** Metal the icon is painted with; null keeps the icon's own colors. */
  protected readonly iconTierSel = signal<BadgeIconTier | null>(null);
  /** Pixel art of the icon chosen in the form, painted with the chosen metal. */
  protected readonly previewIcon = computed<GenericIcon | null>(() => {
    const code = this.iconSel();
    return code ? tintIcon(this.genericIcon(code), this.iconTierSel()) : null;
  });
  protected readonly type = signal<BadgeType>('CROSS_CUTTING');
  protected readonly criterion = signal<BadgeCriterion | null>(null);
  protected readonly valueCriterion = signal<number | null>(null);
  protected readonly nodeId = signal<string | null>(null);

  protected readonly genericIcons = [...Object.keys(GENERIC_ICONS), ...ART_ICONS];
  protected readonly criteria = Object.keys(CRITERION_LABEL) as BadgeCriterion[];

  /** Every icon of the picker with its name and art; re-read when the language or the theme change. */
  protected readonly iconOptions = computed<BadgeIconOption[]>(() => {
    this.i18n.lang();
    const tier = this.iconTierSel();
    return this.genericIcons.map(code => ({
      code,
      label: this.iconName(code),
      imageUrl: this.insigniaImage(code, tier),
      pixel: tintIcon(this.genericIcon(code), tier),
    }));
  });

  /** Icons that fit what the badge rewards; none until the teacher has chosen it. */
  protected readonly recommendedIconCodes = computed(() => recommendedIcons(this.rewardKind()));

  /** What the badge rewards, in the teacher's words: XP, level, streak or finishing a node. */
  protected readonly rewardOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return REWARD_KINDS.map(kind => ({
      value: kind,
      label: this.i18n.t(`badges.editor.reward.${kind}`),
    }));
  });

  /** The reward chosen, derived from the type and the criterion; null until one is picked. */
  protected readonly rewardKind = computed<RewardKind | null>(() => {
    if (this.type() === 'PER_NODE') return 'NODE';
    const criterion = this.criterion();
    return REWARD_KINDS.find(kind => kind === criterion) ?? null;
  });

  /** One line under the selector saying what the chosen reward asks for. */
  protected readonly rewardHint = computed(() => {
    this.i18n.lang();
    const kind = this.rewardKind();
    return kind ? this.i18n.t(`badges.editor.rewardHint.${kind}`) : '';
  });

  /**
   * Every node of the roadmap for the searchable list. Its unit goes on a second line under the
   * name, not as a chip at the end of the row: a long node name and a long unit name would fight
   * for the same line and overlap. The unit is searched too.
   */
  protected readonly nodeComboOptions = computed<GenericComboboxOption[]>(() =>
    this.store
      .sections()
      .flatMap(u => u.activities.map(a => ({ value: a.id, label: a.name, description: u.name }))),
  );

  /** The node a badge is tied to with its unit; none when it has none or it is not in the roadmap. */
  protected badgeNode(badge: BadgeCatalog): BadgeNodeRef | undefined {
    return badge.nodeId ? this.nodes().get(badge.nodeId) : undefined;
  }

  /** The badge with its node, so its sentence says which node and unit earn it. */
  private withNode(badge: BadgeCatalog): BadgeCatalog & { node?: BadgeNodeRef } {
    return { ...badge, node: this.badgeNode(badge) };
  }

  /**
   * The rule of the badge as a sentence («Se gana al acumular 500 XP en el curso.»), built from
   * what is chosen so far. Empty until there is a rule to say. The same text shows under the
   * criterion, in the preview and, when editing, as the rule that cannot be changed.
   */
  protected readonly ruleSentence = computed(() => {
    this.i18n.lang();
    const id = this.nodeId();
    const node = id ? this.nodes().get(id) : undefined;
    if (this.type() === 'PER_NODE') {
      if (!id) return '';
      return node
        ? nodeRule(this.i18n, 'perNode', node)
        : this.i18n.t('badges.rule.perNode', { node: '…' });
    }
    const criterion = this.criterion();
    if (!criterion) return '';
    if (criterion === 'SPECIFIC_MANDATORY_NODE' && node) {
      return nodeRule(this.i18n, criterion, node);
    }
    return this.i18n.t(ruleKey(criterion, this.valueCriterion()), {
      value: this.valueCriterion() ?? '…',
      node: node?.name ?? '…',
    });
  });

  /** The badge as the student sees it, drawn with the same showcase the student's page uses. */
  protected readonly previewBadges = computed<GenericAchievementBadge[]>(() => {
    this.i18n.lang();
    const code = this.iconSel();
    return [
      {
        id: 'preview',
        label: this.name().trim() || this.i18n.t('badges.editor.previewName'),
        imageUrl: code ? this.insigniaImage(code, this.iconTierSel()) : undefined,
        imageAlt: '',
        art: insigniaArtOf(code ?? undefined),
        color: insigniaColorOf(code ?? undefined, this.iconTierSel()),
        earned: true,
        description: this.ruleSentence() || this.i18n.t('badges.editor.pickRule'),
      },
    ];
  });

  protected readonly needsValue = computed(() => {
    const c = this.criterion();
    return c !== null && CRITERIA_WITH_VALUE.has(c);
  });
  /** Hint of the "value" field: it says the unit, because a bare number is ambiguous (T-73.6). */
  protected readonly valueHint = computed(() => {
    this.i18n.lang();
    switch (this.criterion()) {
      case 'MIN_XP':
        return this.i18n.t('badges.catalog.valueXp');
      case 'LEVEL_REACHED': {
        const levels = this.levelCount();
        return levels
          ? this.i18n.t('badges.catalog.valueLevelOf', { max: levels })
          : this.i18n.t('badges.catalog.valueLevel');
      }
      case 'MAX_STREAK':
        return this.i18n.t('badges.catalog.valueStreakDays');
      case 'ZONE_P90':
        return this.i18n.t('badges.catalog.valueTopPercent');
      default:
        return '';
    }
  });
  private readonly needsNodeByCriterion = computed(
    () => this.criterion() === CRITERION_SPECIFIC_NODE,
  );
  /** PER_NODE always asks for a node; CROSS_CUTTING only if the chosen criterion is "specific node". */
  protected readonly showNode = computed(
    () => this.type() === 'PER_NODE' || this.needsNodeByCriterion(),
  );

  /**
   * A badge of the catalog, from any origin, that already has the rule being typed: same criterion
   * and value, or the same node with the same criterion. The backend answers 409
   * `badge.duplicate-rule` for it (a repeated rule would give the student two badges for one deed),
   * so the form does not let it be saved. A badge edited without touching its rule is not blocked,
   * as the backend lets an older badge that already repeats another keep being edited.
   */
  protected readonly repeatedRule = computed<BadgeCatalog | null>(() => {
    if (this.ruleLocked() || this.ruleUnchanged()) return null;
    const self = this.editing()?.badgeId;
    const nodeId = this.nodeId();
    // A rule with a node (a badge of a node or «complete this node») is the same node and criterion,
    // whatever its type, as in the backend: another node is another rule.
    if (this.showNode()) {
      if (!nodeId) return null;
      return (
        this.badges().find(
          b =>
            b.badgeId !== self &&
            b.nodeId === nodeId &&
            (b.criterion ?? CRITERION_SPECIFIC_NODE) === CRITERION_SPECIFIC_NODE,
        ) ?? null
      );
    }
    const criterion = this.criterion();
    if (!criterion) return null;
    const value = this.needsValue() ? this.valueCriterion() : null;
    if (this.needsValue() && !value) return null;
    return (
      this.badges().find(
        b =>
          b.badgeId !== self &&
          b.type === 'CROSS_CUTTING' &&
          b.criterion === criterion &&
          (b.valueCriterion ?? null) === value,
      ) ?? null
    );
  });

  /** Editing a badge and leaving its rule as it was saved. */
  private ruleUnchanged(): boolean {
    const baseline = this.editBaseline();
    if (!this.editing() || !baseline) return false;
    return (
      this.type() === baseline.type &&
      this.criterion() === baseline.criterion &&
      this.valueCriterion() === baseline.value &&
      this.nodeId() === baseline.nodeId
    );
  }

  protected readonly repeatedRuleText = computed(() => {
    this.i18n.lang();
    const same = this.repeatedRule();
    return same ? this.i18n.t('badges.editor.repeatedRule', { name: same.name }) : '';
  });

  /**
   * Levels the course has, from its own PAR-09 curve (the default one has 10, a course may set up
   * to 200). Null until it is known or when it cannot be read: the form then allows up to 200.
   */
  private readonly levelCountResource = rxResource({
    params: () => (this.isTeacher() ? this.courseCohortId() || undefined : undefined),
    stream: ({ params }) =>
      this.data.getLevelCount(params).pipe(catchError(() => of<number | null>(null))),
  });
  protected readonly levelCount = computed(() =>
    this.levelCountResource.hasValue() ? this.levelCountResource.value() : null,
  );

  /** Highest value the chosen criterion accepts, or null when it has no value. */
  protected readonly valueMax = computed(() => {
    switch (this.criterion()) {
      case 'MIN_XP':
        return XP_MAX;
      case 'MAX_STREAK':
        return STREAK_MAX;
      case 'ZONE_P90':
        return TOP_PERCENT_MAX;
      case 'LEVEL_REACHED':
        return this.levelCount() ?? LEVELS_MAX;
      default:
        return null;
    }
  });

  /** The value typed is not a whole number within the allowed range. */
  protected readonly valueInvalid = computed(() => {
    const value = this.valueCriterion();
    const max = this.valueMax();
    return value !== null && max !== null && (!Number.isInteger(value) || value > max);
  });

  /** Error text under the value field; empty while the value is fine. */
  protected readonly valueError = computed(() => {
    this.i18n.lang();
    return this.valueInvalid()
      ? this.i18n.t('badges.editor.valueInvalid', { max: this.valueMax() ?? '' })
      : '';
  });

  /**
   * The rule of the badge being edited cannot be changed. Only a rule the editor cannot offer (an
   * old badge made with a criterion that is no longer creatable) stays locked; any other can be
   * changed, and the students who already earned the badge keep it.
   */
  protected readonly ruleLocked = signal(false);

  protected readonly formValid = computed(() => {
    if (!this.name().trim() || !this.iconSel()) return false;
    // The backend refuses a rule another badge already has (409), so it is not sent.
    if (this.repeatedRule()) return false;
    // A badge whose rule is locked only changes its name, description and icon.
    if (this.ruleLocked()) return true;
    if (this.type() === 'CROSS_CUTTING') {
      if (!this.criterion()) return false;
      if (this.needsValue() && !(this.valueCriterion() && this.valueCriterion()! > 0)) return false;
      if (this.valueInvalid()) return false;
      if (this.needsNodeByCriterion() && !this.nodeId()) return false;
      return true;
    }
    return !!this.nodeId();
  });

  protected submit(e: Event): void {
    e.preventDefault();
    // Enter in a field while a save is pending must not send a second request.
    if (!this.formValid() || this.saving()) return;
    const editing = this.editing();
    if (editing) {
      this.saveEdit(editing);
      return;
    }

    const dto: NewBadge = {
      name: this.name().trim(),
      icon: this.iconSel()!,
      iconTier: this.iconTierSel() ?? undefined,
      type: this.type(),
      criterion: this.type() === 'CROSS_CUTTING' ? this.criterion()! : undefined,
      valueCriterion: this.needsValue() ? this.valueCriterion()! : undefined,
      nodeId: this.showNode() ? this.nodeId()! : undefined,
    };
    this.persist(() => this.data.create(this.courseCohortId(), dto), false);
  }

  /** Opens the form with the badge of the course to edit: its texts, its icon and its rule. */
  protected startEdit(badge: BadgeCatalog): void {
    // A badge whose rule could not be sent back (see isBadgeEditable) is never opened.
    if (!isBadgeEditable(badge)) return;
    this.cancelForm();
    this.editing.set(badge);
    this.name.set(badge.name);
    // A description built from the rule is not the teacher's text: left blank, it is built again
    // on save, so a teacher reading another language is not handed the stored Spanish to keep.
    const stored = badge.description ?? '';
    const description = stored !== '' && isBuiltDescription(stored, badge) ? '' : stored;
    this.description.set(description);
    // The backend stores the icon code in upper case; the picker's keys are lower case. A code
    // that is missing or not in the picker leaves no icon chosen, so saving asks to pick one.
    const icon = badge.code?.toLowerCase();
    this.iconSel.set(icon && this.genericIcons.includes(icon) ? icon : null);
    this.iconTierSel.set(badge.iconTier ?? null);
    this.ruleLocked.set(
      badge.type === 'CROSS_CUTTING' && !REWARD_KINDS.some(kind => kind === badge.criterion),
    );
    this.editBaseline.set({
      name: badge.name,
      description,
      icon: this.iconSel(),
      tier: badge.iconTier ?? null,
      type: badge.type,
      criterion: badge.criterion ?? null,
      value: badge.valueCriterion ?? null,
      nodeId: badge.nodeId ?? null,
    });
    this.type.set(badge.type);
    this.criterion.set(badge.criterion ?? null);
    this.valueCriterion.set(badge.valueCriterion ?? null);
    this.nodeId.set(badge.nodeId ?? null);
    this.showForm.set(true);
    // The form opens at the top of the page, maybe far from the card: take the focus to it.
    afterNextRender(() => this.nameInput()?.nativeElement.querySelector('input')?.focus(), {
      injector: this.injector,
    });
  }

  /**
   * PUT is a full replacement: it goes with the edited texts, icon and rule, or with the rule the
   * badge had when that rule is locked.
   */
  private saveEdit(badge: BadgeCatalog): void {
    const locked = this.ruleLocked();
    const dto: NewBadge = {
      name: this.name().trim(),
      description: this.description().trim(),
      icon: this.iconSel()!,
      iconTier: this.iconTierSel() ?? undefined,
      type: locked ? badge.type : this.type(),
      criterion: locked
        ? badge.criterion
        : this.type() === 'CROSS_CUTTING'
          ? this.criterion()!
          : undefined,
      valueCriterion: locked
        ? badge.valueCriterion
        : this.needsValue()
          ? this.valueCriterion()!
          : undefined,
      nodeId: locked ? badge.nodeId : this.showNode() ? this.nodeId()! : undefined,
    };
    this.persist(() => this.data.update(this.courseCohortId(), badge.badgeId, dto), true);
  }

  /**
   * Sends a create or an edit. The request is built inside `defer`, so a mapper that throws
   * synchronously (a badge from the backend without the criterion its type needs) still ends in
   * the error branch instead of leaving the form stuck in "saving". The answer only touches the
   * form it was sent from: if another one was opened meanwhile, it only reloads the catalog.
   */
  private persist(request: () => Observable<unknown>, editing: boolean): void {
    const attempt = ++this.formAttempt;
    this.saving.set(true);
    this.errorKey.set(null);
    defer(request).subscribe({
      next: () => {
        this.saving.set(false);
        if (attempt === this.formAttempt) this.closeForm();
        this.load();
      },
      error: (err: unknown) => {
        this.saving.set(false);
        if (attempt !== this.formAttempt) return;
        this.errorKey.set(createErrorKey(err, editing));
        // Move focus to the field the error is about, so keyboard users can fix it right away.
        if (this.nameRejected()) this.nameInput()?.nativeElement.querySelector('input')?.focus();
      },
    });
  }

  // ── suggested badges ───────────────────────────────────────
  /** Two-way `open` of the modal that shows the suggested badges to pick from. */
  protected readonly suggestedPanelOpen = signal(false);
  /** Keys of the suggested badges the teacher left picked. */
  protected readonly suggestedPicked = signal<ReadonlySet<string>>(new Set());
  /** True while the suggested badges are being created, one request after another. */
  protected readonly suggestedRunning = signal(false);
  /** How the last creation ended: what was made and what already existed, or the failure. */
  protected readonly suggestedOutcome = signal<{
    tone: 'success' | 'danger';
    title: string;
    message: string;
  } | null>(null);

  /** Raw input stays as text so an empty or fractional number can show a field error. */
  protected readonly suggestedValues = signal<Readonly<Record<string, string>>>(
    Object.fromEntries(SUGGESTED_BADGES.map(badge => [badge.key, String(badge.value)])),
  );

  /**
   * Every suggested badge as the panel shows it. One the course already has, by name or by the
   * same rule, is marked and cannot be ticked: creating it again would repeat it.
   */
  protected readonly suggestedItems = computed(() => {
    this.i18n.lang();
    const existing = this.badges();
    const values = this.suggestedValues();
    const picked = this.suggestedPicked();
    const prepared = SUGGESTED_BADGES.map(s => {
      const defaultName = this.i18n.t(`badges.suggested.items.${s.key}`);
      const savedBadge =
        existing.find(
          b => b.criterion === s.criterion && b.name.toLowerCase() === defaultName.toLowerCase(),
        ) ??
        existing.find(b => b.criterion === s.criterion && b.valueCriterion === s.value) ??
        existing.find(b => b.name.toLowerCase() === defaultName.toLowerCase());
      const rawValue =
        savedBadge?.criterion === s.criterion && savedBadge.valueCriterion != null
          ? String(savedBadge.valueCriterion)
          : (values[s.key] ?? String(s.value));
      const parsed = this.toPositiveNumber(rawValue);
      const value = parsed !== null && Number.isInteger(parsed) ? parsed : null;
      const max =
        s.criterion === 'MIN_XP'
          ? XP_MAX
          : s.criterion === 'MAX_STREAK'
            ? STREAK_MAX
            : (this.levelCount() ?? LEVELS_MAX);
      const name =
        savedBadge?.name ??
        (s.criterion === 'MAX_STREAK' && value !== null
          ? this.i18n.t(
              value === 1 ? 'badges.suggested.streakNameOne' : 'badges.suggested.streakName',
              { value },
            )
          : defaultName);
      return {
        key: s.key,
        name,
        icon: s.icon,
        criterion: s.criterion,
        rawValue,
        value,
        max,
        valueLabel: this.i18n.t(`badges.suggested.valueLabel.${s.criterion}`),
        rule: this.i18n.t(ruleKey(s.criterion, value), { value: value ?? '…', node: '' }),
        exists: savedBadge !== undefined,
      };
    });
    return prepared.map(item => {
      const repeated =
        item.value !== null &&
        (existing.some(
          badge =>
            badge.name.toLowerCase() === item.name.toLowerCase() ||
            (badge.criterion === item.criterion && badge.valueCriterion === item.value),
        ) ||
          prepared.some(
            other =>
              other.key !== item.key &&
              !other.exists &&
              picked.has(other.key) &&
              other.criterion === item.criterion &&
              other.value === item.value,
          ));
      const error = item.exists
        ? ''
        : item.value === null || item.value > item.max
          ? this.i18n.t('badges.suggested.valueInvalid', { max: item.max })
          : repeated
            ? this.i18n.t('badges.suggested.duplicateValue')
            : '';
      return { ...item, error };
    });
  });

  /** How many suggested badges can still be created, and how many of them are ticked. */
  protected readonly suggestedAvailable = computed(
    () => this.suggestedItems().filter(i => !i.exists).length,
  );
  protected readonly suggestedCount = computed(
    () => this.suggestedItems().filter(i => !i.exists && this.suggestedPicked().has(i.key)).length,
  );
  protected readonly suggestedSelectionValid = computed(() =>
    this.suggestedItems().every(item => !this.suggestedPicked().has(item.key) || !item.error),
  );

  /** Opens the modal with every badge that can be created already picked. */
  protected openSuggested(): void {
    this.suggestedOutcome.set(null);
    this.suggestedValues.set(
      Object.fromEntries(SUGGESTED_BADGES.map(badge => [badge.key, String(badge.value)])),
    );
    this.suggestedPicked.set(
      new Set(
        this.suggestedItems()
          .filter(i => !i.exists)
          .map(i => i.key),
      ),
    );
    this.suggestedPanelOpen.set(true);
  }

  /** Closes the modal; nothing is created. It stays open while the badges are being created. */
  protected closeSuggested(): void {
    if (this.suggestedRunning()) return;
    this.suggestedPanelOpen.set(false);
  }

  protected toggleSuggested(key: string, checked: boolean): void {
    this.suggestedPicked.update(picked => {
      const next = new Set(picked);
      if (checked) next.add(key);
      else next.delete(key);
      return next;
    });
  }

  protected setSuggestedValue(key: string, value: string): void {
    if (this.suggestedRunning()) return;
    this.suggestedValues.update(current => ({ ...current, [key]: value }));
  }

  /** Ticks every badge that can be created, or none. */
  protected pickAllSuggested(all: boolean): void {
    this.suggestedPicked.set(
      new Set(
        all
          ? this.suggestedItems()
              .filter(i => !i.exists)
              .map(i => i.key)
          : [],
      ),
    );
  }

  /**
   * Creates the ticked suggested badges one at a time. One whose name the course already has (409)
   * counts as already there, so running it again only fills what is missing; any other failure
   * stops it and says so, with what was made until then.
   */
  protected createSuggested(): void {
    if (this.suggestedRunning()) return;
    if (!this.suggestedSelectionValid()) return;
    const chosen = this.suggestedItems().filter(
      item => !item.exists && this.suggestedPicked().has(item.key),
    );
    if (chosen.length === 0) return;
    this.suggestedRunning.set(true);
    this.suggestedOutcome.set(null);
    const cohortId = this.courseCohortId();
    from(chosen)
      .pipe(
        concatMap(item =>
          this.data
            .create(cohortId, {
              name: item.name,
              icon: item.icon,
              type: 'CROSS_CUTTING',
              criterion: item.criterion,
              valueCriterion: item.value!,
            })
            .pipe(
              map(() => 'created' as const),
              catchError((err: unknown) =>
                err instanceof BadgesApiError &&
                (err.status === 409 || err.code === 'badge.duplicate-name')
                  ? of('existing' as const)
                  : throwError(() => err),
              ),
            ),
        ),
        toArray(),
      )
      .subscribe({
        next: results => {
          const created = results.filter(r => r === 'created').length;
          const existing = results.length - created;
          this.suggestedRunning.set(false);
          this.suggestedPanelOpen.set(false);
          this.suggestedOutcome.set({
            tone: 'success',
            title: this.i18n.t(
              created === 0
                ? 'badges.suggested.doneNone'
                : created === 1
                  ? 'badges.suggested.doneOne'
                  : 'badges.suggested.doneMany',
              { created },
            ),
            message:
              created === 0 || existing === 0
                ? ''
                : this.i18n.t(
                    existing === 1
                      ? 'badges.suggested.existingOne'
                      : 'badges.suggested.existingMany',
                    { existing },
                  ),
          });
          this.load();
        },
        error: (err: unknown) => {
          this.suggestedRunning.set(false);
          this.suggestedOutcome.set({
            tone: 'danger',
            title: this.i18n.t('badges.suggested.failedTitle'),
            message: this.i18n.t(createErrorKey(err)),
          });
          // Some may have been created before the failure: show them.
          this.load();
        },
      });
  }

  // ── removal ("Dar de baja", HU-20, T-30.2) ─────────────────
  /** Badge the teacher asked to remove; null when the confirmation is closed. */
  protected readonly removing = signal<BadgeCatalog | null>(null);
  /** Two-way `open` of the confirmation modal, derived from `removing`; closing it clears the badge. */
  protected readonly confirmOpen = linkedSignal(() => this.removing() !== null);
  /** True while the DELETE is in flight. */
  protected readonly deleting = signal(false);
  /** i18n key of the last removal error, shown in a danger callout above the catalog. */
  protected readonly removeErrorKey = signal<string | null>(null);
  /**
   * Title of that callout: a badge that is already gone was not left in place, so it does not
   * say that the removal failed.
   */
  protected readonly removeErrorTitle = computed(() =>
    this.removeErrorKey() === 'badges.catalog.errors.notFound'
      ? 'badges.catalog.errors.notFoundTitle'
      : 'badges.catalog.errors.deleteTitle',
  );

  /** Opens the confirmation for a badge of the course (only TEACHER badges show the action). */
  protected askRemove(badge: BadgeCatalog): void {
    this.removeErrorKey.set(null);
    // The modal can be closed with Escape or the X without emitting `cancelled`, which would
    // leave the badge set and the next request for the same badge would not reopen the modal.
    this.removing.set(null);
    this.removing.set(badge);
  }

  /** Confirms and sends the soft-delete; on success the catalog reloads without the badge. */
  protected confirmRemove(): void {
    const badge = this.removing();
    if (!badge || this.deleting()) return;
    this.deleting.set(true);
    this.data.remove(this.courseCohortId(), badge.badgeId).subscribe({
      next: () => {
        this.deleting.set(false);
        this.removing.set(null);
        this.load();
      },
      error: (err: unknown) => {
        this.deleting.set(false);
        this.removing.set(null);
        this.removeErrorKey.set(removeErrorMessageKey(err));
        // A 404 means the badge is already gone (another tab, another teacher): the catalog
        // reloads so the card disappears instead of staying there failing on every retry.
        if (isNotFound(err)) this.load();
        this.showRemoveError();
      },
    });
  }

  /**
   * Brings the error callout into view: it sits above the catalog, which can be long enough
   * for the notice to land off screen.
   */
  private showRemoveError(): void {
    afterNextRender(
      () => {
        document
          .getElementById('badge-remove-error')
          ?.scrollIntoView({ block: 'center', behavior: 'smooth' });
      },
      { injector: this.injector },
    );
  }

  protected cancelRemove(): void {
    if (this.deleting()) return;
    this.removing.set(null);
  }

  protected changeType(t: BadgeType): void {
    this.type.set(t);
    this.criterion.set(null);
    this.valueCriterion.set(null);
    this.nodeId.set(null);
    this.errorKey.set(null);
  }

  /** Picks what the badge rewards: «node» is a per-node badge, the rest are general criteria. */
  protected changeReward(value: string): void {
    const kind = REWARD_KINDS.find(k => k === value);
    if (!kind) return;
    if (kind === 'NODE') {
      this.changeType('PER_NODE');
      return;
    }
    this.changeType('CROSS_CUTTING');
    this.criterion.set(kind);
  }

  /** The value field only accepts positive numbers; anything else counts as empty. */
  protected toPositiveNumber(value: string): number | null {
    const n = Number(value);
    return value.trim() !== '' && Number.isFinite(n) && n > 0 ? n : null;
  }

  protected cancelForm(): void {
    // A save still pending belongs to the form being closed: its answer must not reach the next one.
    this.formAttempt++;
    this.showForm.set(false);
    this.editing.set(null);
    this.ruleLocked.set(false);
    this.editBaseline.set(null);
    this.discardOpen.set(false);
    this.description.set('');
    this.errorKey.set(null);
    this.name.set('');
    this.iconSel.set(null);
    this.iconTierSel.set(null);
    this.type.set('CROSS_CUTTING');
    this.criterion.set(null);
    this.valueCriterion.set(null);
    this.nodeId.set(null);
  }

  /** Pixel art of a picker icon; the backend sends the code in upper case, so both are looked up. */
  protected genericIcon(code: string): GenericIcon {
    return (
      GENERIC_ICONS[code] ??
      GENERIC_ICONS[code.toLowerCase()] ??
      BADGE_ICONS[code.toLowerCase()] ??
      GENERIC_ICONS['generic_star']
    );
  }

  /** Name of a picker icon for a screen reader; an unknown code reads as itself. */
  protected iconName(code: string): string {
    this.i18n.lang();
    const key = `badges.editor.icon.${code}`;
    const name = this.i18n.t(key);
    return name === key ? code : name;
  }

  /**
   * Escape closes the form. An Escape already used by something inside it (an open list of the
   * kit closes itself and prevents the default) is not the form's, and nothing closes while a
   * save is in flight.
   */
  protected onEscape(event: Event): void {
    if (event.defaultPrevented || this.saving()) return;
    this.requestClose();
  }

  /**
   * A click outside the panel. The modal is not dismissable, so the kit does nothing with its
   * backdrop; the click reaches the modal's host and only the backdrop itself counts, not the panel.
   */
  protected onFormBackdrop(event: Event): void {
    const target = event.target;
    if (!(target instanceof HTMLElement) || !target.classList.contains('backdrop')) return;
    if (this.saving()) return;
    this.requestClose();
  }

  /** What the edit form opened with, to tell whether the teacher changed something. */
  private readonly editBaseline = signal<{
    name: string;
    description: string;
    icon: string | null;
    tier: BadgeIconTier | null;
    type: BadgeType;
    criterion: BadgeCriterion | null;
    value: number | null;
    nodeId: string | null;
  } | null>(null);

  /** The form holds something the teacher typed or chose that closing would lose. */
  protected readonly formDirty = computed(() => {
    if (!this.showForm()) return false;
    const baseline = this.editBaseline();
    if (this.editing() && baseline) {
      return (
        this.name() !== baseline.name ||
        this.description() !== baseline.description ||
        this.iconSel() !== baseline.icon ||
        this.iconTierSel() !== baseline.tier ||
        this.type() !== baseline.type ||
        this.criterion() !== baseline.criterion ||
        this.valueCriterion() !== baseline.value ||
        this.nodeId() !== baseline.nodeId
      );
    }
    return (
      this.name().trim() !== '' ||
      this.iconSel() !== null ||
      this.iconTierSel() !== null ||
      this.type() !== 'CROSS_CUTTING' ||
      this.criterion() !== null ||
      this.valueCriterion() !== null ||
      this.nodeId() !== null
    );
  });

  /** Two-way `open` of the «discard the changes?» confirmation. */
  protected readonly discardOpen = signal(false);

  /** Cancel or Escape: closes at once, or asks first when there is something to lose. */
  protected requestClose(): void {
    if (!this.showForm()) return;
    if (this.formDirty() && !this.saving()) {
      this.discardOpen.set(true);
      return;
    }
    this.closeForm();
  }

  protected confirmDiscard(): void {
    this.discardOpen.set(false);
    this.closeForm();
  }

  /** Closes the form and gives the focus back to the button that opened it, for keyboard users. */
  protected closeForm(): void {
    this.cancelForm();
    afterNextRender(() => this.newBadgeButton()?.nativeElement.querySelector('button')?.focus(), {
      injector: this.injector,
    });
  }

  private readonly newBadgeButton = viewChild<string, ElementRef<HTMLElement>>('newBadgeButton', {
    read: ElementRef,
  });

  protected insigniaImage(code: string, tier?: BadgeIconTier | null): string | undefined {
    const themeKey = this.insigniaThemeKey();
    return insignia3dImageOf(code, themeKey, tier);
  }

  protected criterionLabel(c: BadgeCriterion): string {
    this.i18n.lang();
    return this.i18n.t(`badges.criteria.${c}`);
  }

  // ── detail of a badge, opened by clicking its card or its name in the list
  /** Id of the badge whose detail is open. */
  protected readonly detailId = signal<string | null>(null);
  protected readonly detailOpen = signal(false);

  /** The badge of the open detail, read from the catalog so an edit or a hide shows at once. */
  protected readonly detail = computed(() => {
    this.i18n.lang();
    const badge = this.badges().find(b => b.badgeId === this.detailId());
    if (!badge) return null;
    const named = this.withNode(badge);
    const how = badgeReason(this.i18n, named);
    const about = badgeDescription(this.i18n, named).trim();
    return {
      badge,
      name: badgeName(this.i18n, badge),
      imageUrl: this.insigniaImage(badge.code, badge.iconTier),
      pixel: this.icon(badge),
      how,
      // The free text of the teacher, when it says more than the rule already does.
      about: about && about !== how ? about : '',
      canEdit: this.isTeacher() && badge.origin === 'TEACHER' && isBadgeEditable(badge),
    };
  });

  /** Row the table reported for the click that is still bubbling up to the table itself. */
  private clickedRow: GenericTableRow | null = null;

  /**
   * The table reports the click on a row, buttons and links of the row included. The click reaches
   * the table element right after, where `openRememberedRow` sees what was really clicked.
   */
  protected rememberRow(row: GenericTableRow): void {
    this.clickedRow = row;
  }

  /** A click on the row itself opens its detail, like a card; a click on a control inside it does not. */
  protected openRememberedRow(event: Event): void {
    const row = this.clickedRow;
    this.clickedRow = null;
    const onControl = (event.target as Element | null)?.closest(
      'a, button, input, select, textarea, label, app-help-hint',
    );
    const badge = row ? this.badgeOf(row) : undefined;
    if (badge && !onControl) this.openDetail(badge);
  }

  /** Opens the detail of a badge named by its id, from the statistics. */
  protected openDetailById(badgeId: string): void {
    const badge = this.badges().find(b => b.badgeId === badgeId);
    if (badge) this.openDetail(badge);
  }

  protected openDetail(badge: BadgeCatalog): void {
    this.detailId.set(badge.badgeId);
    this.detailOpen.set(true);
  }

  /** Goes from the detail to the question that confirms deleting the same badge. */
  protected removeFromDetail(badge: BadgeCatalog): void {
    this.detailOpen.set(false);
    this.askRemove(badge);
  }

  /** Hides or shows the badge of the detail; hiding asks first, as in the list. */
  protected changeVisibilityFromDetail(badge: BadgeCatalog): void {
    this.detailOpen.set(false);
    this.requestVisibility(badge);
  }

  /** Goes from the detail to the editor of the same badge. */
  protected editFromDetail(badge: BadgeCatalog): void {
    this.detailOpen.set(false);
    this.startEdit(badge);
  }

  protected icon(i: BadgeCatalog): BadgeIcon | GenericIcon {
    const code = i.code;
    const lower = code?.toLowerCase();
    const base =
      BADGE_ICONS[code] ??
      (lower ? BADGE_ICONS[lower] : undefined) ??
      GENERIC_ICONS[code] ??
      (lower ? GENERIC_ICONS[lower] : undefined) ??
      GENERIC_ICONS['generic_star'];
    if (!code || !i.iconTier) return base;
    // The template reads this on every pass: the same painted icon has to be the same object.
    const key = code.toLowerCase() + '|' + i.iconTier;
    let painted = this.paintedIcons.get(key);
    if (!painted) {
      painted = tintIcon(base, i.iconTier);
      this.paintedIcons.set(key, painted);
    }
    return painted;
  }

  private readonly paintedIcons = new Map<string, GenericIcon>();
}

/** A badge was earned by a student: Roadmap sends `change: awarded`; a catalog edit sends `catalog`. */
function isAwardedEvent(payload: unknown): boolean {
  return (payload as { change?: unknown } | null)?.change === 'awarded';
}

/** Only an award for this student (or a course-wide catalog event) invalidates their badges. */
function isBadgeEventForStudent(payload: unknown, studentId: string): boolean {
  if (typeof payload !== 'object' || payload === null) return false;
  const eventStudentId = (payload as { student_id?: unknown }).student_id;
  return eventStudentId === undefined || eventStudentId === studentId;
}
