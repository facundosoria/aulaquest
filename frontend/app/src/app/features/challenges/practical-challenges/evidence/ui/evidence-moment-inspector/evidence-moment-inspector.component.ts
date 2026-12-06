import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  output,
  untracked,
  viewChild,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericDisclosure,
  GenericIcon,
  type GenericIconName,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { isCitableMoment, momentsDuring } from '../../data-access/evidence-moments';
import type {
  EvidenceMoment,
  EvidenceMomentCategory,
  EvidencePhase,
} from '../../data-access/evidence-moments.models';
import { evidenceFlagReasons } from '../../data-access/evidence-flag-reasons';
import { EvidenceDetailState } from '../../evidence-event-detail.state';
import { evidencePreviewDetailText, evidenceValueText } from '../../evidence-catalog';
import {
  ErasureAuditPayload,
  EvidenceFlag,
  EvidenceSession,
  TimelineItem,
} from '../../evidence-panel.models';
import { ConfidenceLabelComponent } from '../confidence-label/confidence-label.component';
import { EvidenceEventDetailComponent } from '../evidence-event-detail/evidence-event-detail.component';
import { EvidenceGapBlockComponent } from '../evidence-gap-block/evidence-gap-block.component';
import { EvidenceLinkedEventsComponent } from '../evidence-linked-events/evidence-linked-events.component';
import type { EvidenceReference } from '../evidence-timeline/evidence-timeline.component';
import {
  describePhase,
  formatMomentDuration,
  isDetailOpenable,
  momentActorLabel,
  momentFolder,
  momentIcon,
  momentKindLabel,
  momentTitle,
  phaseTitle,
  pluralText,
} from '../evidence-moment-list/evidence-moment-presentation';

const INSPECTOR = 'evidencePanel.explorer.inspector';
const LIST = 'evidencePanel.explorer.list';

/** Events listed under "Evidencia registrada"; the rest is counted, not drawn. */
const EVIDENCE_LISTED = 40;

/** Moments offered as links under "Qué se registró mientras tanto". */
const MEANWHILE_LISTED = 12;

/** A movement within the moments is longer than this, so the header shows its end too. */
const RANGE_MIN_MS = 1500;

/** The header of the open moment. */
interface InspectorHeadView {
  readonly moment: EvidenceMoment;
  readonly category: EvidenceMomentCategory;
  readonly technical: boolean;
  readonly icon: GenericIconName;
  readonly kind: string;
  readonly time: string;
  readonly iso: string;
  readonly title: string;
  readonly actor: string;
  readonly folder: string | null;
}

/** One figure of the data grid; `lines` is drawn as +added −removed. */
interface InspectorFactView {
  readonly key: string;
  readonly label: string;
  readonly text: string;
  readonly lines: { readonly added: number; readonly removed: number } | null;
}

/** Why a signal marked the moment, as texts ready to show. */
interface InspectorReasonView {
  readonly code: string;
  readonly title: string;
  readonly text: string;
  readonly limit: string | null;
}

/** A button that opens another moment. */
interface InspectorLinkView {
  readonly id: string;
  readonly icon: GenericIconName;
  readonly label: string;
}

/** One stretch of the summary shown while no moment is open. */
interface InspectorPhaseView {
  readonly id: string;
  readonly title: string;
  readonly range: string;
  readonly duration: string;
  readonly description: string;
}

/**
 * The right pane of the process explorer (mockup `#detail`): the summary of the attempt while no
 * moment is open, or the evidence of one moment. Its own summary only uses what the timeline
 * previews say; the content of the event is read on demand and shown by the existing detail.
 */
@Component({
  selector: 'app-evidence-moment-inspector',
  imports: [
    ConfidenceLabelComponent,
    EvidenceEventDetailComponent,
    EvidenceGapBlockComponent,
    EvidenceLinkedEventsComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericDisclosure,
    GenericIcon,
    TPipe,
  ],
  templateUrl: './evidence-moment-inspector.component.html',
  styleUrl: './evidence-moment-inspector.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceMomentInspectorComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  /** The open moment; null shows the summary of the attempt. */
  readonly moment = input<EvidenceMoment | null>(null);
  readonly phases = input<readonly EvidencePhase[]>([]);
  /** Every moment of the attempt, whatever the filters, for the links between moments. */
  readonly allMoments = input<readonly EvidenceMoment[]>([]);
  /** Where the open moment sits among the listed ones; `index` starts at 0. Null: outside the filter. */
  readonly position = input<{ readonly index: number; readonly total: number } | null>(null);
  /** Whether the open moment is cited for a mark. */
  readonly cited = input(false);
  readonly attemptId = input<string>();
  readonly timelineItems = input<readonly TimelineItem[]>([]);
  readonly flags = input<readonly EvidenceFlag[]>([]);
  readonly sessions = input<readonly EvidenceSession[]>([]);
  /** The event whose content the page is reading. */
  readonly selectedItem = input<TimelineItem | null>(null);
  readonly detailState = input<EvidenceDetailState>('loading');
  readonly detailPayload = input<unknown>(undefined);
  readonly detailAudit = input<ErasureAuditPayload | null>(null);

  /** Emitted with the event whose content the professor asks to read. */
  readonly detailRequested = output<TimelineItem>();
  /** Emitted when the content of the event is closed. */
  readonly detailClosed = output<void>();
  /** Emitted when a failed read is retried. */
  readonly detailRetry = output<void>();
  /** Emitted with an event a link of the content points at, for the page to read. */
  readonly referenceRequested = output<EvidenceReference>();
  /** Emitted with the id of another moment the professor asks to open. */
  readonly momentRequested = output<string>();
  /** Emitted with the id of the stretch the professor asks to see. */
  readonly phaseRequested = output<string>();
  /** Emitted when the cite button is pressed. */
  readonly citeToggled = output<void>();
  /** Emitted when the pane is closed (button or Escape). */
  readonly closed = output<void>();
  /** Emitted with -1 / 1 to open the previous / next listed moment. */
  readonly stepRequested = output<1 | -1>();

  private readonly pane = viewChild<ElementRef<HTMLElement>>('pane');
  private opener: HTMLElement | null = null;
  private lastMomentId: string | null = null;
  private autoRequested = false;

  /** The header of the open moment. */
  readonly head = computed<InspectorHeadView | null>(() => {
    const moment = this.moment();
    if (!moment) return null;
    this.i18n.lang();
    const start = this.format.timeWithSeconds(moment.startMs);
    const isRange = moment.endMs - moment.startMs > RANGE_MIN_MS;
    return {
      moment,
      category: moment.category,
      technical: moment.technical,
      icon: momentIcon(moment),
      kind: momentKindLabel(this.i18n, moment),
      time: isRange ? `${start} → ${this.format.timeWithSeconds(moment.endMs)}` : start,
      iso: new Date(moment.startMs).toISOString(),
      title:
        moment.kind === 'turn'
          ? momentKindLabel(this.i18n, moment)
          : momentTitle(this.i18n, moment),
      actor: momentActorLabel(this.i18n, moment.actor),
      folder: momentFolder(moment),
    };
  });

  /** A gap has no event to cite, and a tutor record of the web tutor is not a signed event. */
  readonly canCite = computed(() => isCitableMoment(this.moment()));

  /** The stretches of the attempt, told for the summary. */
  readonly phaseViews = computed<readonly InspectorPhaseView[]>(() => {
    this.i18n.lang();
    const moments = this.allMoments();
    return this.phases().map(phase => ({
      id: phase.id,
      title: phaseTitle(this.i18n, phase),
      range: `${this.format.time(phase.startMs)}–${this.format.time(phase.endMs)}`,
      duration: formatMomentDuration(this.i18n, Math.max(0, phase.endMs - phase.startMs)),
      description: describePhase(this.i18n, phase, moments),
    }));
  });

  /** Why the signals that cite this moment were raised. */
  readonly reasons = computed<readonly InspectorReasonView[]>(() => {
    const moment = this.moment();
    if (!moment || moment.reviewFlagCodes.length === 0) return [];
    this.i18n.lang();
    const ids = new Set(moment.events.map(event => event.eventId));
    const cites = this.flags().filter(
      flag =>
        moment.reviewFlagCodes.includes(flag.code) &&
        (flag.evidenceEventIds.length === 0
          ? moment.kind === 'gap'
          : flag.evidenceEventIds.some(id => ids.has(id))),
    );
    const known = (key: string): string | null => (this.i18n.has(key) ? this.i18n.t(key) : null);
    return evidenceFlagReasons(cites).map(reason => {
      const facts = reason.factsKey ? this.i18n.t(reason.factsKey, reason.params) : null;
      const why = known(reason.whyKey);
      return {
        code: reason.code,
        title: reason.verbatimTitle ?? this.i18n.t(reason.titleKey),
        text: [facts, why].filter((part): part is string => !!part).join(' '),
        limit: known(reason.limitKey),
      };
    });
  });

  /** The own summary of the moment: only what its facts say. */
  readonly facts = computed<readonly InspectorFactView[]>(() => {
    const moment = this.moment();
    return moment ? this.factsOf(moment) : [];
  });

  /** The question of a turn or the command of a command, shown whole. */
  readonly subject = computed(() => {
    const moment = this.moment();
    if (!moment?.subject) return null;
    if (moment.kind === 'turn') {
      return { label: this.i18n.t(`${INSPECTOR}.turn.asked`), text: moment.subject, mono: false };
    }
    return moment.kind === 'command'
      ? { label: this.i18n.t(`${INSPECTOR}.command.title`), text: moment.subject, mono: true }
      : null;
  });

  /** What the agent did in a turn: the moments that belong to it. */
  readonly children = computed<readonly InspectorLinkView[]>(() => {
    const moment = this.moment();
    if (moment?.kind !== 'turn' || moment.turnNumber === null) return [];
    this.i18n.lang();
    return this.allMoments()
      .filter(
        other =>
          other.id !== moment.id && !other.technical && other.turnNumber === moment.turnNumber,
      )
      .map(other => this.linkOf(other, momentTitle(this.i18n, other)));
  });

  /** How many files a turn only read, when it did nothing else. */
  readonly turnReads = computed(() => {
    const moment = this.moment();
    return moment?.kind === 'turn' ? (moment.facts.reads ?? 0) : 0;
  });

  /** The turn a child moment belongs to. */
  readonly parentTurn = computed<{ readonly id: string; readonly label: string } | null>(() => {
    const moment = this.moment();
    if (!moment?.child || moment.turnNumber === null) return null;
    const turn = this.allMoments().find(
      other => other.kind === 'turn' && other.turnNumber === moment.turnNumber,
    );
    return turn
      ? {
          id: turn.id,
          label: this.i18n.t(`${INSPECTOR}.turn.view`, { n: moment.turnNumber }),
        }
      : null;
  });

  /** What was recorded while the app was away or the signal was missing. */
  readonly meanwhile = computed<{
    readonly summary: string | null;
    readonly links: readonly InspectorLinkView[];
  } | null>(() => {
    const moment = this.moment();
    if (!moment || (moment.kind !== 'focusAway' && moment.kind !== 'gap')) return null;
    this.i18n.lang();
    const during = momentsDuring(this.allMoments(), moment);
    const meanwhile = `${INSPECTOR}.meanwhile`;
    const kinds: readonly { readonly kind: string; readonly key: string }[] = [
      { kind: 'turn', key: 'turns' },
      { kind: 'agentEdit', key: 'edits' },
      { kind: 'command', key: 'runs' },
    ];
    const parts = kinds.flatMap(({ kind, key }) => {
      const n = during.filter(other => other.kind === kind).length;
      return n > 0 ? [pluralText(this.i18n, `${meanwhile}.${key}`, n)] : [];
    });
    return {
      summary:
        during.length === 0
          ? null
          : parts.length > 0
            ? `${parts.join(' · ')}.`
            : this.i18n.t(`${meanwhile}.onlySession`),
      links: during
        .slice(0, MEANWHILE_LISTED)
        .map(other =>
          this.linkOf(
            other,
            `${this.format.time(other.startMs)} · ${momentKindLabel(this.i18n, other)}`,
          ),
        ),
    };
  });

  /** The event the page is reading, when it is one of this moment. */
  readonly detailItem = computed<TimelineItem | null>(() => {
    const item = this.selectedItem();
    const moment = this.moment();
    return item && moment?.events.some(event => event.eventId === item.eventId) ? item : null;
  });

  /** What to offer when the content is not open: read it, or say there is none. */
  readonly contentOffer = computed<'load' | 'unavailable' | null>(() => {
    const primary = this.moment()?.primary;
    if (!primary) return null;
    return isDetailOpenable(primary) ? 'load' : 'unavailable';
  });

  /** The events of the moment that are listed under "Evidencia registrada". */
  readonly listedEventIds = computed(() =>
    (this.moment()?.events ?? []).slice(0, EVIDENCE_LISTED).map(event => event.eventId),
  );

  /** How many events of the moment are not listed. */
  readonly unlistedEvents = computed(() =>
    Math.max(0, (this.moment()?.events.length ?? 0) - EVIDENCE_LISTED),
  );

  /** Whether a previous listed moment exists. */
  readonly canGoPrevious = computed(() => (this.position()?.index ?? 0) > 0);

  /** Whether a next listed moment exists. */
  readonly canGoNext = computed(() => {
    const position = this.position();
    return position !== null && position.index < position.total - 1;
  });

  /** The position text of the footer. */
  readonly positionText = computed(() => {
    const position = this.position();
    this.i18n.lang();
    return position
      ? this.i18n.t(`${INSPECTOR}.position`, {
          position: position.index + 1,
          total: position.total,
        })
      : this.i18n.t(`${INSPECTOR}.outOfFilter`);
  });

  constructor() {
    // Remember where the focus was before the pane filled, to give it back when it closes.
    effect(() => {
      const open = this.moment() !== null;
      untracked(() => {
        if (open && this.opener === null) {
          const active = document.activeElement;
          const pane = this.pane()?.nativeElement;
          this.opener = active instanceof HTMLElement && !pane?.contains(active) ? active : null;
        }
      });
    });
    // The request of a turn is the one thing the professor came to read: its content opens by
    // itself, as the legacy timeline does for any row; the others wait for the button.
    effect(() => {
      const moment = this.moment();
      const selected = this.selectedItem();
      untracked(() => {
        if ((moment?.id ?? null) !== this.lastMomentId) {
          this.lastMomentId = moment?.id ?? null;
          this.autoRequested = false;
        }
        if (moment?.kind !== 'turn' || !moment.primary || this.autoRequested) return;
        if (!isDetailOpenable(moment.primary)) return;
        this.autoRequested = true;
        if (selected?.eventId !== moment.primary.eventId) {
          this.detailRequested.emit(moment.primary);
        }
      });
    });
  }

  /** Moves the focus to the pane. */
  focus(): void {
    this.pane()?.nativeElement.focus({ preventScroll: true });
  }

  /** Closes the pane and gives the focus back to what opened it. */
  close(): void {
    if (this.moment() === null) return;
    this.detailClosed.emit();
    this.closed.emit();
    const opener = this.opener;
    this.opener = null;
    requestAnimationFrame(() => {
      if (opener?.isConnected) opener.focus({ preventScroll: true });
    });
  }

  /** Asks for the content of the primary event of the moment. */
  requestContent(): void {
    const primary = this.moment()?.primary;
    if (primary) this.detailRequested.emit(primary);
  }

  /** Opens the content of an event of this moment from the list of recorded evidence. */
  openEvent(eventId: string): void {
    const event = this.moment()?.events.find(entry => entry.eventId === eventId);
    if (event) this.detailRequested.emit(event);
  }

  private linkOf(moment: EvidenceMoment, label: string): InspectorLinkView {
    return { id: moment.id, icon: momentIcon(moment), label };
  }

  private factsOf(moment: EvidenceMoment): readonly InspectorFactView[] {
    const i18n = this.i18n;
    i18n.lang();
    const labels = `${INSPECTOR}.facts`;
    const out: InspectorFactView[] = [];
    const add = (key: string, text: string | null | undefined): void => {
      if (text !== null && text !== undefined && text !== '') {
        out.push({ key, label: i18n.t(`${labels}.${key}`), text, lines: null });
      }
    };
    const time = (ms: number): string => this.format.timeWithSeconds(ms);
    const duration = (ms: number | null): string | null =>
      ms !== null && ms > 0 ? formatMomentDuration(i18n, ms) : null;
    const facts = moment.facts;

    if (moment.kind === 'focusAway') {
      add('wentAway', time(moment.startMs));
      add('cameBack', time(moment.endMs));
      add('timeAway', formatMomentDuration(i18n, Math.max(0, moment.endMs - moment.startMs)));
      return out;
    }
    if (moment.kind === 'gap') {
      add('lastBeat', time(moment.startMs));
      add('signalBack', time(moment.endMs));
      add('noSignal', formatMomentDuration(i18n, Math.max(0, moment.endMs - moment.startMs)));
      if (moment.gap) {
        add('status', evidenceValueText(i18n, 'gap', moment.gap.status));
      }
      return out;
    }
    if (facts.addedLines !== null || facts.removedLines !== null) {
      out.push({
        key: 'lines',
        label: i18n.t(`${labels}.${moment.kind === 'agentEdit' ? 'proposedChange' : 'lines'}`),
        text: '',
        lines: { added: facts.addedLines ?? 0, removed: facts.removedLines ?? 0 },
      });
    }
    if (facts.resolution) {
      const key = `${LIST}.badges.${facts.resolution.toLowerCase()}`;
      add('decision', i18n.has(key) ? i18n.t(key) : facts.resolution);
    }
    add('operation', facts.operation ? evidencePreviewDetailText(i18n, facts.operation) : null);
    add('runKind', facts.runKind ? evidencePreviewDetailText(i18n, facts.runKind) : null);
    if (facts.launchedBy) {
      const actor = facts.launchedBy === 'AGENT' ? 'agent' : 'student';
      add(
        'launchedBy',
        facts.launchedBy === 'AGENT' || facts.launchedBy === 'STUDENT'
          ? momentActorLabel(i18n, actor)
          : facts.launchedBy,
      );
    }
    if (facts.finished !== null) {
      add('outcome', i18n.t(`${LIST}.badges.${facts.finished ? 'finished' : 'unfinished'}`));
    }
    if (moment.kind === 'turn') {
      add('duration', duration(facts.durationMs));
      add('steps', facts.steps?.toString());
      add('actions', facts.toolCalls?.toString());
      add('edits', facts.edits?.toString());
      add('commands', facts.commands?.toString());
      add('reads', facts.reads?.toString());
      const reasons: Readonly<Record<string, string>> = {
        end: 'completed',
        error: 'error',
        cap: 'cap',
        cancelled: 'cancelled',
      };
      const reason = facts.turnReason ? reasons[facts.turnReason] : undefined;
      add('outcome', reason ? i18n.t(`${LIST}.badges.${reason}`) : facts.turnReason);
    } else {
      add('duration', moment.kind === 'command' ? duration(facts.durationMs) : null);
      add('count', facts.count?.toString());
    }
    return out;
  }
}
