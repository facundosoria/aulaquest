import {
  afterNextRender,
  ElementRef,
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';

import { catchError, combineLatest, map, of, startWith, switchMap } from 'rxjs';

import {
  GenericAvatar,
  GenericBadge,
  GenericBadgeShowcase,
  GenericButton,
  GenericCard,
  GenericCoinCounter,
  GenericDataList,
  GenericDataValue,
  GenericEmptyState,
  GenericProgress,
  GenericTitle,
  type GenericDataItem,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  RankingOrder,
  RankingRow,
  RankingAnonRow,
  RankingRules,
} from '../../data-access/ranking.models';
import { defaultRules } from '../../data-access/ranking-settings.transport';
import {
  activeCutoffs,
  type CheckState,
  inRiskRegularity,
  isCandidatePromotion,
  meetsPromotionRequirements,
  type PositionGap,
  promotionChecklist,
} from '../../domain/ranking.rules';
import { BadgesDataPort } from '../../../roadmap/data-access/badges/badges-data.port';
import { StudentBadge } from '../../../roadmap/data-access/badges/badges.models';
import { badgeShowcaseItem } from '../../../roadmap/data-access/badges/badge-showcase';
import { insignia3dImageOf } from '../../../roadmap/ui/badge-icons/insignia-3d';
import { injectInsigniaThemeKey } from '../../../roadmap/ui/badge-icons/insignia-theme-key';
import { StreakComponent } from '../../../roadmap/ui/streak/streak.component';

type DetailRow = RankingRow | RankingAnonRow;

/**
 * Streak of a row, as the page reads it from the progress endpoint (HU-73, T-73.3). `null` data
 * means the value is unknown (still loading, row it cannot read, or failed), never a real zero.
 */
export interface StreakInput {
  loading: boolean;
  error: boolean;
  data: { current: number; max: number } | null;
}

function isIdentified(f: DetailRow): f is RankingRow {
  return 'name' in f;
}

/**
 * Detail of a ranking row (RF-RNK-07), built with the UI kit (stats, badges and the badge
 * showcase). Visibility is already resolved in the data:
 *  - identified row (`name` present) → identity can be drawn. Course closing is shown to
 *    the student concerned and to staff.
 *  - anonymous row → only stats (level, XP, badges, next position); lives only come for
 *    identified rows, read by the page from the student's progress.
 * This component does not decide anything about privacy again: it renders what it received.
 */
@Component({
  selector: 'app-ranking-detail',
  imports: [
    GenericBadge,
    GenericBadgeShowcase,
    GenericButton,
    GenericCard,
    GenericCoinCounter,
    GenericDataList,
    GenericDataValue,
    GenericEmptyState,
    GenericProgress,
    GenericAvatar,
    GenericTitle,
    StreakComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './ranking-detail.component.html',
  styleUrls: ['../scene-palette.css', './ranking-detail.component.css'],
})
export class RankingDetailComponent {
  readonly row = input.required<DetailRow>();
  readonly rules = input<RankingRules | null>();
  protected readonly effectiveRules = computed(() => this.rules() ?? defaultRules);
  readonly hiddenFields = input<
    readonly ('NAME' | 'LEVEL' | 'XP' | 'BADGES' | 'PERCENTILE' | 'STATE')[]
  >([]);
  protected hidden(field: 'NAME' | 'LEVEL' | 'XP' | 'BADGES' | 'PERCENTILE' | 'STATE'): boolean {
    return !this.isMe() && this.hiddenFields().includes(field);
  }
  constructor() {
    const host = inject<ElementRef<HTMLElement>>(ElementRef);
    afterNextRender(() => {
      if (this.cinematic())
        host.nativeElement
          .closest('.character-inspection')
          ?.querySelector<HTMLElement>('button')
          ?.focus({ preventScroll: true });
    });
  }

  readonly total = input<number>(0);
  /** The course opened by the ranking page, including routes nested below a course. */
  readonly courseId = input<string | null>(null);
  readonly cinematic = input(false);
  protected readonly selectedBadgeId = signal<string | null>(null);
  protected readonly selectedBadge = computed(
    () => this.earnedShowcase().find(b => b.id === this.selectedBadgeId()) ?? null,
  );

  /** Ranking order mode: 'XP' or 'SCORE' (T-45.11). */
  readonly order = input<RankingOrder>('XP');

  /**
   * Most lives in the course (PAR-12), which Backoffice sets per course. Null while unknown: the
   * lives are then shown alone, never against a made-up maximum.
   */
  readonly maxLives = input<number | null>(null);

  /** Coins of the student (RF-RNK-07), from their account; null shows a dash (anonymous rows). */
  readonly coins = input<number | null>(null);

  /**
   * Lives and the course maximum (PAR-12), drawn as hearts like the course card. Null while either
   * is unknown: then the number alone, never hearts out of a made-up maximum.
   */
  protected readonly livesKnown = computed<{ lives: number; max: number } | null>(() => {
    const lives = this.row().lives;
    const max = this.maxLives();
    if (lives === null || lives === undefined || max === null) return null;
    return { lives, max: Math.max(max, lives) };
  });

  /** Distance to the position above, measured by the page over the whole list. */
  readonly gap = input<PositionGap | null>(null);

  private readonly badgesData = inject(BadgesDataPort);
  private readonly auth = inject(AuthService);
  private readonly format = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);
  /** What the drawn badge images depend on; shared by every screen that draws them. */
  private readonly insigniaThemeKey = injectInsigniaThemeKey();
  private readonly regional = inject(RegionalFormatService);

  protected readonly identified = computed(() => {
    const f = this.row();
    return isIdentified(f) ? f : null;
  });
  protected readonly anon = computed(() => this.row() as RankingAnonRow);

  /** Name the avatar falls back to (its initials): the student's, or the pseudonym. */
  protected readonly displayName = computed(() => {
    if (this.hidden('NAME')) return this.i18n.t('ranking.page.hidden.student');
    const f = this.identified();
    return f ? `${f.name} ${f.lastName}` : this.anon().pseudonym;
  });
  private readonly route = inject(ActivatedRoute, { optional: true });

  private readonly paramMap = this.route?.paramMap
    ? toSignal(this.route.paramMap, { initialValue: this.route.snapshot?.paramMap })
    : signal(this.route?.snapshot?.paramMap ?? null);
  private readonly queryParamMap = this.route?.queryParamMap
    ? toSignal(this.route.queryParamMap, { initialValue: this.route.snapshot?.queryParamMap })
    : signal(this.route?.snapshot?.queryParamMap ?? null);

  // The page passes its course when the route is nested under /courses/:courseId. Direct ranking
  // routes can still supply the id themselves. Without a course, no badges are requested.
  protected readonly courseCohortId = computed(() => {
    const params = this.paramMap();
    const query = this.queryParamMap();
    return (
      this.courseId() ??
      params?.get('courseId') ??
      params?.get('id') ??
      query?.get('courseId') ??
      null
    );
  });
  protected readonly noCourse = computed(() => !this.courseCohortId());

  protected readonly isMe = computed(() => {
    const f = this.identified();
    if (!f) return false;
    const user = this.auth.currentUser();
    // Staff would request badges with their own id and get 403 student.not-enrolled.
    if (user && user.role.toLowerCase() !== 'student') return false;
    return f.studentId === user?.id;
  });

  /** Staff session: the backend lets the course professor read the badges of every student. */
  protected readonly isStaff = computed(() => {
    const role = this.auth.currentUser()?.role;
    return !!role && role.toLowerCase() !== 'student';
  });

  /** Badges show on the own row, and on any row the staff opens. */
  protected readonly canSeeBadges = computed(
    () => !!this.identified() && (this.isMe() || this.isStaff()),
  );

  private readonly badgesQuery = computed(() => {
    const courseId = this.courseCohortId();
    const f = this.identified();
    if (!courseId || !f || !this.canSeeBadges()) {
      return null;
    }
    // `isMe` already matched the row with the session, so its id serves for both own and staff.
    return { courseId, studentId: f.studentId };
  });

  protected readonly reloadCount = signal(0);

  /**
   * Streak of the open row, read by the page (a smart component) from the progress endpoint and
   * passed down as data (HU-73, T-73.3): a presentational component never fetches. Only shown on
   * the student's own row — HU-73 keeps the streak private to the student. `null` while the page
   * has nothing to pass.
   */
  readonly streak = input<StreakInput | null>(null);

  private readonly studentBadgesState = toSignal(
    combineLatest([toObservable(this.badgesQuery), toObservable(this.reloadCount)]).pipe(
      switchMap(([query]) => {
        if (!query) {
          return of({
            loading: false,
            error: false,
            data: { earned: [] as StudentBadge[], pending: [] as StudentBadge[] },
          });
        }
        return this.badgesData.getStudentBadges(query.courseId, query.studentId).pipe(
          map(data => ({ loading: false, error: false, data })),
          catchError(() =>
            of({
              loading: false,
              error: true,
              data: { earned: [] as StudentBadge[], pending: [] as StudentBadge[] },
            }),
          ),
          startWith({
            loading: true,
            error: false,
            data: { earned: [] as StudentBadge[], pending: [] as StudentBadge[] },
          }),
        );
      }),
    ),
    {
      initialValue: {
        loading: false,
        error: false,
        data: { earned: [] as StudentBadge[], pending: [] as StudentBadge[] },
      },
    },
  );

  protected readonly badgesLoading = computed(() => this.studentBadgesState().loading);
  protected readonly hasBadgesError = computed(() => this.studentBadgesState().error);
  protected readonly earnedBadges = computed(() => this.studentBadgesState().data.earned);

  protected retryBadges(): void {
    this.reloadCount.update(c => c + 1);
  }

  /** Earned badges for the UI kit's showcase: why each one was earned and when. */
  protected readonly earnedShowcase = computed(() => {
    this.i18n.lang(); // re-translate the descriptions when the language changes
    const themeKey = this.insigniaThemeKey();
    return this.earnedBadges().map(badge =>
      badgeShowcaseItem(
        this.i18n,
        this.regional,
        badge,
        true,
        insignia3dImageOf(badge.code, themeKey),
      ),
    );
  });
  /** Pending badges, greyed out by the showcase, with the criterion that earns them. */
  protected readonly pendingShowcase = computed(() => {
    this.i18n.lang();
    const themeKey = this.insigniaThemeKey();
    return this.studentBadgesState().data.pending.map(badge =>
      badgeShowcaseItem(
        this.i18n,
        this.regional,
        badge,
        false,
        insignia3dImageOf(badge.code, themeKey),
      ),
    );
  });

  /** Share of the current level already earned (0..100), for the XP stat bar. */
  protected readonly xpPct = computed(() =>
    this.hidden('LEVEL') ? null : this.row().levelProgressPct,
  );

  protected readonly resourceItems = computed<GenericDataItem[]>(() => {
    this.i18n.lang();
    const row = this.row();
    const lives = this.livesKnown();
    return [
      {
        label: this.i18n.t('ranking.detail.badges'),
        value: this.hidden('BADGES') ? '—' : row.badges,
      },
      { label: this.i18n.t('ranking.detail.coins'), value: this.coins() ?? '—', key: 'coins' },
      {
        label: this.i18n.t('ranking.detail.lives'),
        value: lives ? `${lives.lives}/${lives.max}` : (row.lives ?? '—'),
        key: 'lives',
      },
    ];
  });

  /** Formatted average score or "Sin nota" placeholder when null/unavailable (T-45.11). */
  protected readonly scoreValue = computed<string | number>(() => {
    this.i18n.lang();
    const s = this.row().avgScore;
    return s ?? this.i18n.t('ranking.detail.noScore');
  });

  /** Bar percentage for average score (0..100) or undefined if no score (T-45.11). */
  protected readonly scoreBar = computed<number | undefined>(() => {
    const s = this.row().avgScore;
    return s ?? undefined;
  });

  /** Hint for score stat card (T-45.11). */
  protected readonly scoreHint = computed<string>(() => {
    this.i18n.lang();
    const s = this.row().avgScore;
    return s != null
      ? this.i18n.t('ranking.detail.scoreHint')
      : this.i18n.t('ranking.detail.noScoreHint');
  });

  /** Next position in words: first place, tied, or the XP/score still missing. */
  protected readonly gapText = computed(() => {
    const gap = this.gap();
    this.i18n.lang();
    if (!gap) return '—';
    if (gap.kind === 'top') return this.i18n.t('ranking.detail.gap.top');
    if (gap.kind === 'tied') {
      return this.order() === 'SCORE'
        ? this.i18n.t('ranking.detail.gap.tiedScore', { position: gap.position })
        : this.i18n.t('ranking.detail.gap.tied', { position: gap.position });
    }
    if (this.order() === 'SCORE') {
      return this.i18n.t('ranking.detail.gap.behindScore', {
        score: gap.score ?? 0,
        position: gap.position,
      });
    }
    return this.i18n.t('ranking.detail.gap.behind', {
      xp: gap.xp ?? 0,
      position: gap.position,
    });
  });

  /** Promotion conditions of an identified row (own or staff), one by one. */
  protected readonly checklist = computed(() => {
    const f = this.identified();
    return f ? promotionChecklist(f, this.total(), this.effectiveRules()) : null;
  });

  /** Explain why the general position does or does not grant a P90 place. */
  protected readonly promotionReasonKey = computed(() => {
    const f = this.identified();
    if (!f || !this.zonesActive()) return 'ranking.detail.promotionReason.inactive';
    if (f.lostLives === null) return 'ranking.detail.promotionReason.unknown';
    if (!meetsPromotionRequirements(f, this.effectiveRules())) {
      return 'ranking.detail.promotionReason.requirements';
    }
    return f.zone === 'p90'
      ? 'ranking.detail.promotionReason.inside'
      : 'ranking.detail.promotionReason.outside';
  });

  protected toneOf(state: CheckState): 'success' | 'gold' | 'danger' | 'neutral' {
    if (state === 'ok') return 'success';
    if (state === 'pending') return 'gold';
    return state === 'failed' ? 'danger' : 'neutral';
  }

  protected stateLabel(state: CheckState): string {
    this.i18n.lang();
    return this.i18n.t(`ranking.detail.checklist.${state}`);
  }

  /** RF-RNK-09: below 10 enrolled there are no zones, so no row is candidate, regular or at risk. */
  protected readonly zonesActive = computed(() => activeCutoffs(this.total()));

  protected readonly candidate = computed(() => {
    const f = this.identified();
    return f ? isCandidatePromotion(f, this.effectiveRules()) : false;
  });
  protected readonly isAtRisk = computed(() => {
    const f = this.identified();
    return f ? inRiskRegularity(f, this.effectiveRules()) : false;
  });

  /** Level of the row, or a dash when the source did not bring it. */
  protected level(): string {
    const level = this.row().nodeLevel;
    return level === null ? '—' : this.pad(level);
  }

  protected pad(n: number): string {
    return String(n).padStart(2, '0');
  }
}
