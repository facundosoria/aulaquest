import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import { GenericPageLoading } from '@2026-p4-fe/ui';

import { SystemSettingsService } from '../../../../../../core/config/system-settings';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { ErrorStateComponent } from '../../../../../../core/ui/error-state/error-state.component';
import { AiUsage } from '../../data-access/evidence-ai-usage';
import {
  buildEvidenceProcess,
  filterMoments,
  isCitableMoment,
  momentCounts,
  momentMatches,
  momentOfEvent,
} from '../../data-access/evidence-moments';
import {
  EVIDENCE_MOMENT_CATEGORIES,
  EvidenceMoment,
  EvidenceMomentCategoryFilter,
  EvidenceMomentFilters,
} from '../../data-access/evidence-moments.models';
import { CreateReviewMark } from '../../data-access/review-marks.models';
import { EvidenceDetailState } from '../../evidence-event-detail.state';
import {
  ErasureAuditPayload,
  EvidenceFlag,
  EvidenceGap,
  EvidenceSession,
  TimelineItem,
} from '../../evidence-panel.models';
import { EvidenceMarkComposerComponent } from '../evidence-mark-composer/evidence-mark-composer.component';
import { EvidenceMomentInspectorComponent } from '../evidence-moment-inspector/evidence-moment-inspector.component';
import { EvidenceMomentListComponent } from '../evidence-moment-list/evidence-moment-list.component';
import { EvidenceProcessFiltersComponent } from '../evidence-process-filters/evidence-process-filters.component';
import { EvidenceProcessLanesComponent } from '../evidence-process-lanes/evidence-process-lanes.component';
import { EvidenceProcessStatsComponent } from '../evidence-process-stats/evidence-process-stats.component';
import { EvidenceSignalBoardComponent } from '../evidence-signal-board/evidence-signal-board.component';
import type { EvidenceReference } from '../evidence-timeline/evidence-timeline.component';

/** How often the "now" of an open session advances, in milliseconds. */
export const EXPLORER_CLOCK_INTERVAL_MS = 10_000;

/** What a keyboard shortcut of a number key picks: `0` shows everything, `1`..`5` one category. */
const CATEGORY_KEYS: Readonly<Record<string, EvidenceMomentCategoryFilter>> = {
  '0': 'all',
  '1': EVIDENCE_MOMENT_CATEGORIES[0],
  '2': EVIDENCE_MOMENT_CATEGORIES[1],
  '3': EVIDENCE_MOMENT_CATEGORIES[2],
  '4': EVIDENCE_MOMENT_CATEGORIES[3],
  '5': EVIDENCE_MOMENT_CATEGORIES[4],
};

/** Where a selection came from decides whether the work area is brought into view. */
interface SelectOptions {
  /** Scroll the work area into view (a click far from it: a signal, a reference). */
  readonly reveal?: boolean;
  /** Move the focus to the inspector once it shows the moment. */
  readonly focusInspector?: boolean;
}

/**
 * The process explorer of an attempt: the reading strip, the signals, the swimlanes, the filters and
 * the work area (moments and inspector) laid out on one screen. It owns the UI state (filters, the
 * selected moment, the cited moments, the mark drawer) and derives everything it shows from the
 * evidence the page hands it; payload reads and the mark request stay in the page.
 */
@Component({
  selector: 'app-evidence-process-explorer',
  imports: [
    GenericPageLoading,
    TPipe,
    ErrorStateComponent,
    EvidenceProcessStatsComponent,
    EvidenceSignalBoardComponent,
    EvidenceProcessLanesComponent,
    EvidenceProcessFiltersComponent,
    EvidenceMomentListComponent,
    EvidenceMomentInspectorComponent,
    EvidenceMarkComposerComponent,
  ],
  templateUrl: './evidence-process-explorer.component.html',
  styleUrl: './evidence-process-explorer.component.css',
  host: { '(keydown)': 'onKeydown($event)' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceProcessExplorerComponent {
  /** The attempt being read. */
  readonly attemptId = input<string>();
  /** The whole timeline snapshot, in time order. */
  readonly items = input<readonly TimelineItem[]>([]);
  readonly gaps = input<readonly EvidenceGap[]>([]);
  readonly sessions = input<readonly EvidenceSession[]>([]);
  readonly flags = input<readonly EvidenceFlag[]>([]);
  readonly aiUsage = input<AiUsage | null>(null);
  /** Whether the snapshot is still being read. */
  readonly loading = input(false);
  /** Whether reading the snapshot failed. */
  readonly failed = input(false);
  /** Whether the snapshot holds every event of the attempt. */
  readonly complete = input(false);
  /** The event whose payload the page is reading. */
  readonly selectedItem = input<TimelineItem | null>(null);
  readonly detailState = input<EvidenceDetailState>('loading');
  readonly detailPayload = input<unknown>(undefined);
  readonly detailAudit = input<ErasureAuditPayload | null>(null);
  /** An event to show, asked from outside (a signal, a link of another tab). */
  readonly revealEventId = input<string | null>(null);
  readonly markSaving = input(false);
  readonly markFailed = input(false);
  /** Changes every time a mark was saved. */
  readonly markSavedTick = input(0);

  readonly detailRequested = output<TimelineItem>();
  readonly detailClosed = output<void>();
  readonly detailRetry = output<void>();
  readonly referenceRequested = output<EvidenceReference>();
  readonly markSubmitted = output<CreateReviewMark>();
  readonly retryLoad = output<void>();
  /** Answers `revealEventId`: whether a moment of the snapshot stands for that event. */
  readonly revealHandled = output<boolean>();
  /** A signal named an event no moment stands for, even once the snapshot is settled. */
  readonly revealUnresolved = output<string>();

  readonly category = signal<EvidenceMomentCategoryFilter>('all');
  readonly query = signal('');
  readonly showTechnical = signal(false);
  readonly signalsOnly = signal(false);
  readonly selectedId = signal<string | null>(null);
  readonly citedIds = signal<ReadonlySet<string>>(new Set());
  readonly markOpen = signal(false);
  /** An event a signal asked for while the snapshot was still being read. */
  private readonly pendingReveal = signal<string | null>(null);

  private readonly systemSettings = inject(SystemSettingsService);
  private readonly injector = inject(Injector);
  private readonly list = viewChild(EvidenceMomentListComponent);
  private readonly inspector = viewChild(EvidenceMomentInspectorComponent);
  private readonly composer = viewChild(EvidenceMarkComposerComponent);
  private readonly filtersBar = viewChild(EvidenceProcessFiltersComponent);
  private readonly work = viewChild<ElementRef<HTMLElement>>('work');
  private readonly bar = viewChild<ElementRef<HTMLElement>>('bar');
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** The instant an open session counts up to; it only advances while a session is in progress. */
  private readonly now = signal(Date.now());
  /** The last event already revealed, so a model rebuild does not select it again. */
  private lastRevealed: string | null = null;
  private lastSavedTick: number | null = null;

  readonly timeZone = computed(() => this.systemSettings.settings().timeZone);

  readonly model = computed(() =>
    buildEvidenceProcess({
      items: this.items(),
      gaps: this.gaps(),
      sessions: this.sessions(),
      flags: this.flags(),
      aiUsage: this.aiUsage(),
      nowMs: this.now(),
    }),
  );
  readonly moments = computed(() => this.model().moments);
  private readonly filters = computed<EvidenceMomentFilters>(() => ({
    category: this.category(),
    query: this.query().trim().toLowerCase(),
    showTechnical: this.showTechnical(),
    signalsOnly: this.signalsOnly(),
  }));
  readonly visible = computed(() => filterMoments(this.moments(), this.filters()));
  readonly visibleIds = computed<ReadonlySet<string>>(
    () => new Set(this.visible().map(moment => moment.id)),
  );
  readonly counts = computed(() => momentCounts(this.moments(), this.filters()));
  readonly technicalCount = computed(
    () => this.moments().filter(moment => moment.technical).length,
  );
  /** The search text the list names in its empty state. */
  readonly searchText = computed(() => this.filters().query);

  readonly selected = computed<EvidenceMoment | null>(() => {
    const id = this.selectedId();
    return id ? (this.moments().find(moment => moment.id === id) ?? null) : null;
  });
  /** Where the selected moment sits among the visible ones (zero-based), null when it is filtered out. */
  readonly position = computed(() => {
    const id = this.selectedId();
    if (!id) return null;
    const index = this.visible().findIndex(moment => moment.id === id);
    return index < 0 ? null : { index, total: this.visible().length };
  });
  readonly citedMoments = computed(() => {
    const cited = this.citedIds();
    return this.moments().filter(moment => cited.has(moment.id));
  });
  readonly selectedCited = computed(() => this.citedIds().has(this.selectedId() ?? ''));

  /** Nothing to show yet: the snapshot is being read for the first time. */
  readonly initialLoading = computed(
    () => this.items().length === 0 && this.loading() && !this.failed(),
  );
  /** Nothing to show: the snapshot failed before any event arrived. */
  readonly initialFailed = computed(() => this.items().length === 0 && this.failed());

  constructor() {
    // The sticky filter bar is measured so the work area sits fully under it at any scroll.
    effect(onCleanup => {
      const bar = this.bar()?.nativeElement;
      if (!bar || typeof ResizeObserver === 'undefined') return;
      const publish = (): void =>
        this.host.nativeElement.style.setProperty(
          '--explorer-filters-height',
          `${bar.getBoundingClientRect().height}px`,
        );
      publish();
      const observer = new ResizeObserver(publish);
      observer.observe(bar);
      onCleanup(() => observer.disconnect());
    });
    // A session in progress keeps counting while the explorer is open.
    effect(onCleanup => {
      if (!this.sessions().some(session => session.state === 'ACTIVE')) return;
      this.now.set(Date.now());
      const timer = setInterval(() => this.now.set(Date.now()), EXPLORER_CLOCK_INTERVAL_MS);
      onCleanup(() => clearInterval(timer));
    });
    // An event asked from outside: select its moment as soon as the snapshot holds it.
    effect(() => {
      const eventId = this.revealEventId();
      const moments = this.moments();
      const settled = this.complete() || this.failed();
      if (!eventId) {
        this.lastRevealed = null;
        return;
      }
      if (eventId === this.lastRevealed) return;
      untracked(() => {
        const moment = momentOfEvent(moments, eventId);
        if (moment) {
          this.lastRevealed = eventId;
          this.select(moment.id, { reveal: true, focusInspector: true });
          this.revealHandled.emit(true);
        } else if (settled) {
          this.lastRevealed = eventId;
          this.revealHandled.emit(false);
        }
      });
    });
    // Another attempt starts over: nothing asked for the previous one is waiting any more.
    effect(() => {
      this.attemptId();
      untracked(() => this.pendingReveal.set(null));
    });
    // An event asked from inside (a signal) that the snapshot did not hold yet: wait for it.
    effect(() => {
      const eventId = this.pendingReveal();
      const moments = this.moments();
      const settled = this.complete() || this.failed();
      if (!eventId) return;
      untracked(() => {
        const moment = momentOfEvent(moments, eventId);
        if (moment) {
          this.pendingReveal.set(null);
          this.select(moment.id, { reveal: true, focusInspector: true });
        } else if (settled) {
          this.pendingReveal.set(null);
          this.revealUnresolved.emit(eventId);
        }
      });
    });
    // A saved mark empties the tray and the form.
    effect(() => {
      const tick = this.markSavedTick();
      const previous = this.lastSavedTick;
      this.lastSavedTick = tick;
      if (previous === null || tick === previous) return;
      untracked(() => {
        this.citedIds.set(new Set());
        this.composer()?.reset();
        this.markOpen.set(false);
      });
    });
  }

  /**
   * Selects a moment from the list, the lanes, the signals or the inspector. A technical moment turns
   * the technical events on, and a moment the filters hide clears them.
   */
  select(id: string, options: SelectOptions = {}): void {
    const moment = this.moments().find(item => item.id === id);
    if (!moment) return;
    // A pick of the user wins over a reveal still waiting for its page; a reveal is the exception.
    if (!options.reveal) this.pendingReveal.set(null);
    if (moment.technical && !this.showTechnical()) this.showTechnical.set(true);
    if (!momentMatches(moment, this.filters())) this.clearFilters();
    const open = this.selectedItem();
    if (open && !moment.events.some(event => event.eventId === open.eventId)) {
      this.detailClosed.emit();
    }
    this.selectedId.set(id);
    afterNextRender(
      () => {
        this.list()?.scrollToMoment(id);
        if (options.reveal) this.scrollWorkIntoView();
        if (options.focusInspector) this.inspector()?.focus();
      },
      { injector: this.injector },
    );
  }

  /** Goes to the previous (-1) or next (1) visible moment; with none selected, to the first or last. */
  step(direction: 1 | -1): void {
    const visible = this.visible();
    if (!visible.length) return;
    const current = visible.findIndex(moment => moment.id === this.selectedId());
    const target =
      current < 0
        ? direction > 0
          ? 0
          : visible.length - 1
        : Math.min(visible.length - 1, Math.max(0, current + direction));
    this.select(visible[target].id);
  }

  /** The inspector closes: nothing is selected and the payload read is dropped. */
  closeInspector(): void {
    this.pendingReveal.set(null);
    this.selectedId.set(null);
    this.detailClosed.emit();
  }

  /** The first moment of a phase (a visible one when there is one), from the overview of the inspector. */
  selectPhase(phaseId: string): void {
    const inPhase = (moment: EvidenceMoment): boolean => moment.phaseId === phaseId;
    const target = this.visible().find(inPhase) ?? this.moments().find(inPhase);
    if (target) this.select(target.id);
  }

  /** A signal or a note names an event: show the moment that stands for it. */
  revealEvent(eventId: string): void {
    const moment = momentOfEvent(this.moments(), eventId);
    if (moment) {
      this.pendingReveal.set(null);
      this.select(moment.id, { reveal: true, focusInspector: true });
    } else if (this.complete() || this.failed()) {
      this.revealUnresolved.emit(eventId);
    } else {
      // Later pages are still arriving: the event may show up once they are in.
      this.pendingReveal.set(eventId);
    }
  }

  /** A note names an interval without events: show its gap moment. */
  revealGap(gap: EvidenceGap): void {
    const moment = this.moments().find(
      item =>
        item.kind === 'gap' &&
        item.gap !== null &&
        (item.gap === gap || (item.gap.fromAt === gap.fromAt && item.gap.toAt === gap.toAt)),
    );
    if (moment) {
      this.pendingReveal.set(null);
      this.select(moment.id, { reveal: true, focusInspector: true });
    }
  }

  /** Cites or uncites the selected moment; a gap or a tutor record has no assessment event to cite. */
  toggleCite(): void {
    const moment = this.selected();
    if (!moment || !isCitableMoment(moment)) return;
    this.citedIds.update(current => {
      const next = new Set(current);
      if (!next.delete(moment.id)) next.add(moment.id);
      return next;
    });
  }

  clearCited(): void {
    this.citedIds.set(new Set());
  }

  /** The filters the list shows nothing under: back to every kind of moment, without a search. */
  clearFilters(): void {
    this.category.set('all');
    this.query.set('');
    this.signalsOnly.set(false);
  }

  onKeydown(event: KeyboardEvent): void {
    if (event.defaultPrevented || event.ctrlKey || event.metaKey || event.altKey) return;
    if (this.markOpen() || this.isTextTarget(event.target)) return;
    const category = CATEGORY_KEYS[event.key];
    if (category !== undefined) {
      // The lanes use `0` for their own scale while they have the focus.
      if (!this.isInLanes(event.target)) this.category.set(category);
      return;
    }
    switch (event.key) {
      case 'j':
        event.preventDefault();
        this.step(1);
        break;
      case 'k':
        event.preventDefault();
        this.step(-1);
        break;
      case '/':
        event.preventDefault();
        this.filtersBar()?.focusSearch();
        break;
      case 'c':
        if (this.selectedId()) {
          event.preventDefault();
          this.toggleCite();
        }
        break;
      default:
        break;
    }
  }

  private isTextTarget(target: EventTarget | null): boolean {
    if (!(target instanceof HTMLElement)) return false;
    return (
      target.isContentEditable ||
      ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName) ||
      ['textbox', 'searchbox', 'combobox'].includes(target.getAttribute('role') ?? '')
    );
  }

  private isInLanes(target: EventTarget | null): boolean {
    return target instanceof HTMLElement && target.closest('app-evidence-process-lanes') !== null;
  }

  private scrollWorkIntoView(): void {
    const reduced =
      typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches;
    this.work()?.nativeElement.scrollIntoView?.({
      behavior: reduced ? 'auto' : 'smooth',
      block: 'start',
    });
  }
}
