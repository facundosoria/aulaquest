import {
  ChangeDetectionStrategy,
  Component,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericDisclosure,
  GenericIcon,
  GenericPopover,
} from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { EvidenceFlagReason, evidenceFlagReasons } from '../../data-access/evidence-flag-reasons';
import { isGraveEvidenceSignal } from '../../data-access/evidence-review-signals';
import { EvidenceFlag, EvidenceGap } from '../../evidence-panel.models';

/** How many signals one page shows. */
const PAGE_SIZE = 2;

/**
 * The signals to review, two at a time, and the technical notes folded under them. Signals are
 * orientation for the review, never findings: each one says what it does not prove.
 */
@Component({
  selector: 'app-evidence-signal-board',
  imports: [
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericDisclosure,
    GenericIcon,
    GenericPopover,
    TPipe,
  ],
  templateUrl: './evidence-signal-board.component.html',
  styleUrl: './evidence-signal-board.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceSignalBoardComponent {
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);

  /** The flags of the attempt; the board splits them into signals and technical notes. */
  readonly flags = input<readonly EvidenceFlag[]>([]);
  /** The gaps of the attempt, to point a technical note at an unexplained stretch. */
  readonly gaps = input<readonly EvidenceGap[]>([]);
  /** "Ver en el recorrido" of a signal or note: the id of its first evidence event. */
  readonly eventRequested = output<string>();
  /** "Ver" of an unexplained-gap note that cites no event: the first unexplained gap with times. */
  readonly gapRequested = output<EvidenceGap>();

  private readonly previous = viewChild<GenericButton>('previous');
  private readonly next = viewChild<GenericButton>('next');

  private readonly pageIndex = signal(0);

  private readonly reasons = computed(() => evidenceFlagReasons(this.flags()));

  /** Review signals and evidence-integrity notices, in the order the backend sent them. */
  protected readonly signals = computed(() =>
    this.reasons().filter(reason => reason.category !== 'TECHNICAL_NOTE'),
  );
  /** Technical notes: context that explains holes in the timeline; never badged as signals. */
  protected readonly notes = computed(() =>
    this.reasons().filter(reason => reason.category === 'TECHNICAL_NOTE'),
  );

  protected readonly pageCount = computed(() =>
    Math.max(1, Math.ceil(this.signals().length / PAGE_SIZE)),
  );
  /** The page shown, kept inside the range when the signals shrink. */
  protected readonly page = computed(() => Math.min(this.pageIndex(), this.pageCount() - 1));
  protected readonly paged = computed(() => this.signals().length > PAGE_SIZE);
  protected readonly visibleSignals = computed(() =>
    this.signals().slice(this.page() * PAGE_SIZE, this.page() * PAGE_SIZE + PAGE_SIZE),
  );
  protected readonly range = computed(() => {
    this.i18n.lang();
    const from = this.page() * PAGE_SIZE + 1;
    return this.i18n.t('evidencePanel.explorer.signals.range', {
      from,
      to: Math.min(from + PAGE_SIZE - 1, this.signals().length),
      total: this.signals().length,
    });
  });
  protected readonly title = computed(() => {
    this.i18n.lang();
    const count = this.signals().length;
    const key = count === 1 ? 'titleOne' : 'titleMany';
    return this.i18n.t(`evidencePanel.explorer.signals.${key}`, { count });
  });

  /** The first unexplained gap with both times, for the note that has no event to point at. */
  private readonly firstUnexplainedGap = computed(
    () => this.gaps().find(gap => gap.status === 'UNEXPLAINED' && gap.fromAt && gap.toAt) ?? null,
  );

  /** Callout tone: the strongest one for a grave signal, a warning for the rest. */
  protected tone(reason: EvidenceFlagReason): 'danger' | 'warning' {
    return isGraveEvidenceSignal(reason.code) ? 'danger' : 'warning';
  }

  /** The name of a signal, or the code verbatim when this screen does not know it. */
  protected name(reason: EvidenceFlagReason): string {
    return reason.verbatimTitle ?? this.i18n.t(reason.titleKey);
  }

  /** What happened (the numbers, when the backend sent them) and why the signal exists. */
  protected facts(reason: EvidenceFlagReason): string {
    const why = this.i18n.t(reason.whyKey);
    return reason.factsKey ? `${this.i18n.t(reason.factsKey, reason.params)} ${why}` : why;
  }

  /** A technical note's facts followed by its limit. */
  protected noteText(reason: EvidenceFlagReason): string {
    const limit = this.i18n.t(reason.limitKey);
    return reason.factsKey ? `${this.i18n.t(reason.factsKey, reason.params)} ${limit}` : limit;
  }

  /** Whether a technical note has somewhere to lead. */
  protected canView(reason: EvidenceFlagReason): boolean {
    return reason.eventIds.length > 0 || this.gapOf(reason) !== null;
  }

  protected goToSignal(reason: EvidenceFlagReason): void {
    const eventId = reason.eventIds[0];
    if (eventId) this.eventRequested.emit(eventId);
  }

  protected goToNote(reason: EvidenceFlagReason): void {
    const eventId = reason.eventIds[0];
    if (eventId) {
      this.eventRequested.emit(eventId);
      return;
    }
    const gap = this.gapOf(reason);
    if (gap) this.gapRequested.emit(gap);
  }

  protected goPrevious(): void {
    this.pageIndex.set(Math.max(0, this.page() - 1));
    if (this.page() === 0) afterNextRender(() => this.next()?.focus(), { injector: this.injector });
  }

  protected goNext(): void {
    this.pageIndex.set(Math.min(this.pageCount() - 1, this.page() + 1));
    if (this.page() === this.pageCount() - 1) {
      afterNextRender(() => this.previous()?.focus(), { injector: this.injector });
    }
  }

  private gapOf(reason: EvidenceFlagReason): EvidenceGap | null {
    return reason.code === 'UNEXPLAINED_GAP' ? this.firstUnexplainedGap() : null;
  }
}
