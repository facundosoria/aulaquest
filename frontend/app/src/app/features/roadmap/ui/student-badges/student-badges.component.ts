import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { DOCUMENT } from '@angular/common';
import { rxResource } from '@angular/core/rxjs-interop';
import {
  type GenericAchievementBadge,
  type InsigniaKind,
  GenericBadge,
  GenericBadgeShowcase,
  GenericButton,
  GenericButtonStyle,
  GenericEmptyState,
  GenericInsigniaIcon,
  GenericModal,
  GenericTable,
  GenericTableCell,
  type GenericTableColumn,
  type GenericTableRow,
  type ViewMode,
  GenericSpinner,
  GenericSubtitle,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { AuthService } from '../../../../core/auth/auth.service';
import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { BadgesDataPort } from '../../data-access/badges/badges-data.port';
import { BadgeSpotlight } from '../../data-access/badges/badge-spotlight';
import {
  newlyEarned,
  readSeen,
  seenKey,
  writeSeen,
} from '../../data-access/badges/badge-celebration';
import { badgeDate, badgeReason, badgeShowcaseItem } from '../../data-access/badges/badge-showcase';
import {
  type BadgeNodeRef,
  badgeDescription,
  badgeName,
  nodeOfBadge,
} from '../../data-access/badges/badge-text';
import type { StudentBadge } from '../../data-access/badges/badges.models';
import { insignia3dImageOf } from '../badge-icons/insignia-3d';
import { injectInsigniaThemeKey } from '../badge-icons/insignia-theme-key';
import { insigniaArtOf, insigniaColorOf } from '../badge-icons/insignia-art';
import { BadgeCelebrationComponent } from '../badge-celebration/badge-celebration.component';
import { flyBadges, type BadgeFlightHandle } from './badge-fly';

/** Wait for the scroll to a card before its badge flies in, in ms. */
const SCROLL_SETTLE_MS = 450;

/**
 * «Mis insignias» of a course for the student: the earned ones, saying why each was earned and
 * when, and the pending ones, saying what earns them. Same data as their row of the ranking, in a
 * place of its own reached from the course content.
 */
@Component({
  selector: 'app-student-badges',
  imports: [
    GenericBadge,
    GenericBadgeShowcase,
    GenericButton,
    GenericButtonStyle,
    GenericEmptyState,
    GenericInsigniaIcon,
    GenericModal,
    GenericTable,
    GenericTableCell,
    GenericSpinner,
    GenericSubtitle,
    BadgeCelebrationComponent,
    OverlayFocusDirective,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(window:resize)': 'placePills()' },
  templateUrl: './student-badges.component.html',
  styleUrl: './student-badges.component.css',
})
export class StudentBadgesComponent {
  /** Course-cohort whose badges are shown. */
  readonly courseCohortId = input.required<string>();
  /** Each node of the course by its id, so a badge of a node says which node and unit earn it. */
  readonly nodes = input<ReadonlyMap<string, BadgeNodeRef>>(new Map());
  /** Incremented by the page when an event for this student invalidates the badges. */
  readonly refreshTrigger = input(0);

  private readonly data = inject(BadgesDataPort);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nPort);
  /** What the drawn badge images depend on; shared by every screen that draws them. */
  private readonly insigniaThemeKey = injectInsigniaThemeKey();
  private readonly regional = inject(RegionalFormatService);

  /** The badge with its node, when the roadmap of the course has it. */
  private withNode(badge: StudentBadge): StudentBadge & { node?: BadgeNodeRef } {
    return { ...badge, node: nodeOfBadge(badge, this.nodes()) };
  }

  /** The signed-in student's badges of the course (never another student's). */
  protected readonly badges = rxResource({
    params: () => {
      const courseId = this.courseCohortId();
      const studentId = this.auth.currentUser()?.id;
      return courseId && studentId ? { courseId, studentId } : undefined;
    },
    stream: ({ params }) => this.data.getStudentBadges(params.courseId, params.studentId),
  });

  protected readonly earned = computed(() => {
    this.i18n.lang(); // re-translate when the language changes
    const themeKey = this.insigniaThemeKey();
    return (this.badges.value()?.earned ?? []).map(b =>
      badgeShowcaseItem(
        this.i18n,
        this.regional,
        this.withNode(b),
        true,
        insignia3dImageOf(b.code, themeKey, b.iconTier),
        false,
      ),
    );
  });

  // ── cards or list, as in the teacher's catalog
  /** Cards or list, chosen in the header of the page. */
  readonly view = input<ViewMode>('cards');

  /** Columns of the list of earned badges; a pending one has no date yet. */
  protected readonly earnedColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'name', header: this.i18n.t('badges.mine.col.name') },
      { key: 'how', header: this.i18n.t('badges.mine.col.how'), priority: 'secondary' },
      { key: 'date', header: this.i18n.t('badges.mine.col.date'), priority: 'secondary' },
    ];
  });

  protected readonly pendingColumns = computed<GenericTableColumn[]>(() =>
    this.earnedColumns().slice(0, 2),
  );

  protected readonly earnedRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return (this.badges.hasValue() ? this.badges.value().earned : []).map(b => ({
      badgeId: b.badgeId,
      name: badgeName(this.i18n, b),
      how: badgeReason(this.i18n, this.withNode(b)),
      date: badgeDate(this.regional, b.grantedIn),
    }));
  });

  protected readonly pendingRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return (this.badges.hasValue() ? this.badges.value().pending : []).map(b => ({
      badgeId: b.badgeId,
      name: badgeName(this.i18n, b),
      how: badgeReason(this.i18n, this.withNode(b)),
    }));
  });

  private readonly badgeById = computed(() => {
    const value = this.badges.hasValue() ? this.badges.value() : undefined;
    return new Map([...(value?.earned ?? []), ...(value?.pending ?? [])].map(b => [b.badgeId, b]));
  });

  /** Badge behind a table row; the cell template needs the whole badge, the row only has text. */
  protected badgeOf(row: GenericTableRow): StudentBadge | undefined {
    return this.badgeById().get(String(row['badgeId']));
  }

  protected rowImage(b: StudentBadge): string | undefined {
    return insignia3dImageOf(b.code, this.insigniaThemeKey(), b.iconTier);
  }

  protected rowArt(b: StudentBadge): InsigniaKind {
    return insigniaArtOf(b.code);
  }

  protected rowColor(b: StudentBadge): string {
    return insigniaColorOf(b.code, b.iconTier) ?? 'var(--accent-primary)';
  }

  // ── detail of a badge, opened by clicking its card
  /** Id of the badge whose detail is open. */
  protected readonly detailId = signal<string | null>(null);
  protected readonly detailOpen = signal(false);

  /** The badge of the open detail: big medallion, state, how it is earned and when. */
  protected readonly detail = computed(() => {
    this.i18n.lang();
    const id = this.detailId();
    const value = this.badges.hasValue() ? this.badges.value() : undefined;
    const earnedBadge = value?.earned.find(b => b.badgeId === id);
    const badge = earnedBadge ?? value?.pending.find(b => b.badgeId === id);
    if (!badge) return null;
    const named = this.withNode(badge);
    const how = badgeReason(this.i18n, named);
    const about = badgeDescription(this.i18n, named).trim();
    const date = earnedBadge ? badgeDate(this.regional, badge.grantedIn) : '';
    return {
      name: badgeName(this.i18n, badge),
      earned: earnedBadge !== undefined,
      imageUrl: insignia3dImageOf(badge.code, this.insigniaThemeKey(), badge.iconTier),
      art: insigniaArtOf(badge.code),
      color: insigniaColorOf(badge.code, badge.iconTier) ?? 'var(--accent-primary)',
      how,
      // The free text of the teacher, when it says more than the rule already does.
      about: about && about !== how ? about : '',
      date: date ? this.i18n.t('badges.mine.earnedOn', { date }) : '',
    };
  });

  protected openDetail(item: GenericAchievementBadge): void {
    this.showDetail(item.id);
  }

  /** A click anywhere on a row of the list opens the detail, like a card does. */
  protected openRow(row: GenericTableRow): void {
    this.showDetail(String(row['badgeId']));
  }

  protected showDetail(id: string): void {
    this.clearPill(id);
    this.detailId.set(id);
    this.detailOpen.set(true);
  }

  // ── celebration of a badge just earned
  private readonly document = inject(DOCUMENT);
  private readonly earnedSection = viewChild<ElementRef<HTMLElement>>('earnedSection');

  /** The badges earned since the student last looked, shown in the celebration. */
  protected readonly celebrated = signal<StudentBadge[]>([]);
  protected readonly celebrationOpen = signal(false);

  protected readonly celebratedItems = computed(() => {
    this.i18n.lang();
    const themeKey = this.insigniaThemeKey();
    return this.celebrated().map(b =>
      badgeShowcaseItem(
        this.i18n,
        this.regional,
        this.withNode(b),
        true,
        insignia3dImageOf(b.code, themeKey, b.iconTier),
        false,
      ),
    );
  });

  constructor() {
    effect(() => {
      if (this.refreshTrigger() > 0) untracked(() => this.badges.reload());
    });
    effect(() => {
      // `value()` throws while the resource is in error: only read it when there is one.
      const earned = this.badges.hasValue() ? this.badges.value().earned : undefined;
      if (earned) untracked(() => this.celebrateNew(earned));
    });
    // The badges of a celebration the student asked to see: point them out once they are drawn.
    effect(() => {
      const request = this.spotlight.request();
      if (request?.courseId !== this.courseCohortId() || !this.badges.hasValue()) return;
      untracked(() => {
        this.spotlight.clear();
        afterNextRender(() => this.pointOut(request.badgeIds), { injector: this.injector });
      });
    });
    this.destroyRef.onDestroy(() => {
      this.flight?.cancel();
      if (this.settleTimer) clearTimeout(this.settleTimer);
    });
  }

  // ── pointing out the badges just earned: scroll to them, fly them in, mark them «new»
  private readonly spotlight = inject(BadgeSpotlight);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  private flight: BadgeFlightHandle | undefined;
  private settleTimer: ReturnType<typeof setTimeout> | undefined;
  private spotlighted: readonly string[] = [];

  /** «New» marks over the cards of the badges just earned, placed against the earned section. */
  protected readonly newPills = signal<{ id: string; top: number; right: number }[]>([]);

  /** Cards of the earned badges, by badge id, as the showcase drew them. */
  private cardsOf(ids: readonly string[]): { id: string; card: HTMLElement }[] {
    const section = this.earnedSection()?.nativeElement;
    if (!section || this.view() !== 'cards' || !this.badges.hasValue()) return [];
    const cards = section.querySelectorAll<HTMLElement>('.tpi-badge-tile');
    const earned = this.badges.value().earned;
    return ids.flatMap(id => {
      const card = cards[earned.findIndex(badge => badge.badgeId === id)];
      return card ? [{ id, card }] : [];
    });
  }

  private reducedMotion(): boolean {
    return (
      this.document.defaultView?.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false
    );
  }

  /**
   * Shows where the badges just earned are: scrolls to the first one, makes each card say «new»
   * and, unless the student prefers reduced motion, flies each badge in from the middle of the
   * screen. In the list view, or without cards, it only scrolls to the earned section.
   */
  private pointOut(ids: readonly string[]): void {
    this.flight?.cancel();
    this.spotlighted = ids;
    const targets = this.cardsOf(ids);
    const behavior = this.reducedMotion() ? 'auto' : 'smooth';
    if (targets.length === 0) {
      this.earnedSection()?.nativeElement.scrollIntoView({ block: 'start', behavior });
      return;
    }
    targets[0].card.scrollIntoView({ block: 'center', behavior });
    this.placePills();
    if (this.reducedMotion()) return;
    if (this.settleTimer) clearTimeout(this.settleTimer);
    this.settleTimer = setTimeout(() => {
      const earned = this.earned();
      const flights = this.cardsOf(ids).flatMap(({ id, card }) => {
        const item = earned.find(badge => badge.id === id);
        const target = card.querySelector<HTMLElement>('.art');
        return item?.imageUrl && target ? [{ imageUrl: item.imageUrl, target }] : [];
      });
      this.flight = flyBadges(this.document, flights);
    }, SCROLL_SETTLE_MS);
  }

  /** Puts a «new» mark on the corner of each card of the badges just earned. */
  protected placePills(): void {
    const section = this.earnedSection()?.nativeElement.getBoundingClientRect();
    if (!section) return;
    this.newPills.set(
      this.cardsOf(this.spotlighted).map(({ id, card }) => {
        const rect = card.getBoundingClientRect();
        return { id, top: rect.top - section.top, right: section.right - rect.right };
      }),
    );
  }

  protected clearPill(id: string): void {
    this.spotlighted = this.spotlighted.filter(item => item !== id);
    this.newPills.update(pills => pills.filter(pill => pill.id !== id));
  }

  /**
   * Celebrates the badges earned since the student last looked. The first time nothing is
   * celebrated (they would all be «new»); what was seen is remembered right away so reloading the
   * page does not celebrate it again. Without a usable storage nothing is celebrated at all.
   */
  private celebrateNew(earned: StudentBadge[]): void {
    const studentId = this.auth.currentUser()?.id;
    let storage: Storage | undefined;
    try {
      storage = this.document.defaultView?.localStorage;
    } catch {
      storage = undefined;
    }
    if (!studentId || !storage) return;
    const key = seenKey(this.courseCohortId(), studentId);
    const seen = readSeen(storage, key);
    const fresh = newlyEarned(earned, seen);
    const remembered = writeSeen(storage, key, [...(seen ?? []), ...earned.map(b => b.badgeId)]);
    if (fresh.length > 0 && remembered) {
      this.celebrated.set(fresh);
      this.celebrationOpen.set(true);
    }
  }

  /** Closes the celebration and takes the student to their earned badges. */
  protected viewEarned(): void {
    const ids = this.celebrated().map(badge => badge.badgeId);
    this.celebrationOpen.set(false);
    const section = this.earnedSection()?.nativeElement;
    if (!section) return;
    this.pointOut(ids);
    section.focus({ preventScroll: true });
  }

  protected readonly pending = computed(() => {
    this.i18n.lang();
    const themeKey = this.insigniaThemeKey();
    return (this.badges.value()?.pending ?? []).map(b =>
      badgeShowcaseItem(
        this.i18n,
        this.regional,
        this.withNode(b),
        false,
        insignia3dImageOf(b.code, themeKey, b.iconTier),
      ),
    );
  });
}
