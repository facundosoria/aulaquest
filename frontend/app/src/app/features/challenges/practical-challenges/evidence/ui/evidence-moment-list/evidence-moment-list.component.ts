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

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericEmptyState,
  GenericIcon,
  GenericSpinner,
  type GenericIconName,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import type {
  EvidenceMoment,
  EvidenceMomentCategory,
  EvidencePhase,
} from '../../data-access/evidence-moments.models';
import { evidencePreviewDetailText } from '../../evidence-catalog';
import {
  EvidenceTextPart,
  describePhase,
  formatMomentDuration,
  highlightParts,
  momentActorLabel,
  momentFolder,
  momentIcon,
  momentKindLabel,
  momentTitle,
  phaseTitle,
  pluralText,
} from './evidence-moment-presentation';

const LIST = 'evidencePanel.explorer.list';

/** Distance kept between the top of the scroll box and a row scrolled to, under the sticky header. */
const SCROLL_MARGIN_PX = 96;

type BadgeTone = 'success' | 'danger' | 'gold' | 'neutral';

/** A small status next to the row meta. */
interface RowBadge {
  readonly key: string;
  readonly label: string;
  readonly tone: BadgeTone;
  readonly icon: GenericIconName | null;
}

/** Everything a row shows, already translated and formatted. */
interface MomentRowView {
  readonly id: string;
  readonly category: EvidenceMomentCategory;
  readonly technical: boolean;
  readonly child: boolean;
  readonly selected: boolean;
  readonly cited: boolean;
  readonly time: string;
  readonly iso: string;
  readonly icon: GenericIconName;
  readonly monoTitle: boolean;
  readonly titleParts: readonly EvidenceTextPart[];
  readonly folderParts: readonly EvidenceTextPart[];
  readonly actor: string;
  readonly detail: string | null;
  readonly lines: { readonly added: number; readonly removed: number } | null;
  readonly badges: readonly RowBadge[];
  readonly signalLabel: string | null;
  readonly ariaLabel: string;
}

/** One collapsible stretch of the attempt with the rows it holds. */
interface PhaseGroupView {
  readonly id: string;
  readonly title: string;
  readonly range: string;
  readonly count: number;
  readonly description: string;
  readonly open: boolean;
  readonly rows: readonly MomentRowView[];
}

/**
 * The moments of the process explorer, grouped by stretch of the attempt (mockup `#list`). Each
 * stretch folds; each row is one moment with its time, category tile, title, who did it and what
 * it was. It only presents: the shell filters and decides what is selected.
 */
@Component({
  selector: 'app-evidence-moment-list',
  imports: [
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericEmptyState,
    GenericIcon,
    GenericSpinner,
    TPipe,
  ],
  templateUrl: './evidence-moment-list.component.html',
  styleUrl: './evidence-moment-list.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceMomentListComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly injector = inject(Injector);

  /** The stretches of the attempt, in time order. */
  readonly phases = input.required<readonly EvidencePhase[]>();
  /** The moments to list, already filtered, in time order. */
  readonly moments = input.required<readonly EvidenceMoment[]>();
  /** The moment shown in the inspector. */
  readonly selectedId = input<string | null>(null);
  /** The moments cited for a mark. */
  readonly citedIds = input<ReadonlySet<string>>(new Set());
  /** How many recorded events the attempt has, for the footer. */
  readonly totalEvents = input(0);
  /** The search text; matches are highlighted. */
  readonly query = input('');
  readonly loading = input(false);
  readonly failed = input(false);

  /** Emitted with the id of the moment a row picked. */
  readonly momentSelected = output<string>();
  /** Emitted when the professor asks to remove the filters of an empty list. */
  readonly filtersCleared = output<void>();
  /** Emitted when the professor asks to load the moments again. */
  readonly retry = output<void>();

  private readonly scrollBox = viewChild<ElementRef<HTMLElement>>('scrollBox');
  private readonly collapsed = signal<ReadonlySet<string>>(new Set());

  private readonly rowViews = computed<ReadonlyMap<string, MomentRowView>>(() => {
    this.i18n.lang();
    const query = this.query();
    const selected = this.selectedId();
    const cited = this.citedIds();
    return new Map(
      this.moments().map(moment => [moment.id, this.rowOf(moment, query, selected, cited)]),
    );
  });

  /** The stretches that have at least one listed moment. */
  readonly groups = computed<readonly PhaseGroupView[]>(() => {
    this.i18n.lang();
    const moments = this.moments();
    const rows = this.rowViews();
    const collapsed = this.collapsed();
    return this.phases().flatMap(phase => {
      const inside = moments.filter(moment => moment.phaseId === phase.id);
      if (inside.length === 0) return [];
      return [
        {
          id: phase.id,
          title: phaseTitle(this.i18n, phase),
          range: `${this.format.time(phase.startMs)}–${this.format.time(phase.endMs)}`,
          count: inside.length,
          description: describePhase(this.i18n, phase, inside),
          open: !collapsed.has(phase.id),
          rows: inside.flatMap(moment => rows.get(moment.id) ?? []),
        },
      ];
    });
  });

  /** "{n} momentos · resumen de {m} de {total} registros". */
  readonly summary = computed(() => {
    this.i18n.lang();
    const moments = this.moments();
    return pluralText(this.i18n, `${LIST}.footer.summary`, moments.length, {
      events: moments.reduce((sum, moment) => sum + moment.events.length, 0),
      total: this.totalEvents(),
    });
  });

  constructor() {
    // A selection made elsewhere (the lanes, a link) must not stay hidden inside a folded stretch.
    effect(() => {
      const id = this.selectedId();
      if (id === null) return;
      const phaseId = untracked(this.moments).find(moment => moment.id === id)?.phaseId;
      if (phaseId !== undefined && untracked(this.collapsed).has(phaseId)) {
        this.collapsed.update(set => new Set([...set].filter(entry => entry !== phaseId)));
      }
    });
  }

  /** Folds or unfolds a stretch. */
  toggle(phaseId: string): void {
    this.collapsed.update(set => {
      const next = new Set(set);
      if (!next.delete(phaseId)) next.add(phaseId);
      return next;
    });
  }

  /**
   * Scrolls the list, and only the list, so the row of a moment is in view. A folded stretch is
   * opened first.
   * @param id the id of the moment
   */
  scrollToMoment(id: string): void {
    const phaseId = this.moments().find(moment => moment.id === id)?.phaseId;
    if (phaseId !== undefined && this.collapsed().has(phaseId)) {
      this.collapsed.update(set => new Set([...set].filter(entry => entry !== phaseId)));
    }
    afterNextRender(() => this.revealRow(id), { injector: this.injector });
  }

  /** ArrowUp / ArrowDown move the focus between the stretch headers and the rows. */
  onKeydown(event: KeyboardEvent): void {
    if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return;
    const box = this.scrollBox()?.nativeElement;
    const current = (event.target as HTMLElement | null)?.closest<HTMLElement>('[data-nav]');
    if (!box || !current) return;
    const stops = [...box.querySelectorAll<HTMLElement>('[data-nav]')];
    const index = stops.indexOf(current);
    const next = stops[index + (event.key === 'ArrowDown' ? 1 : -1)];
    event.preventDefault();
    next?.focus();
  }

  private revealRow(id: string): void {
    const box = this.scrollBox()?.nativeElement;
    const row = [...(box?.querySelectorAll<HTMLElement>('[data-moment-id]') ?? [])].find(
      element => element.dataset['momentId'] === id,
    );
    if (!box || !row) return;
    const rowBox = row.getBoundingClientRect();
    const boxBox = box.getBoundingClientRect();
    if (rowBox.top < boxBox.top + SCROLL_MARGIN_PX || rowBox.bottom > boxBox.bottom) {
      box.scrollTop += rowBox.top - boxBox.top - SCROLL_MARGIN_PX;
    }
  }

  private rowOf(
    moment: EvidenceMoment,
    query: string,
    selectedId: string | null,
    cited: ReadonlySet<string>,
  ): MomentRowView {
    const i18n = this.i18n;
    const kind = momentKindLabel(i18n, moment);
    const title = momentTitle(i18n, moment);
    const folder = momentFolder(moment);
    const time = this.format.timeWithSeconds(moment.startMs);
    const signals = moment.reviewFlagCodes.length;
    const signalLabel = signals > 0 ? pluralText(i18n, `${LIST}.badges.signal`, signals) : null;
    const isCited = cited.has(moment.id);
    const aria = [
      time,
      kind,
      title,
      signals > 0 ? pluralText(i18n, `${LIST}.row.signalsAria`, signals) : null,
      isCited ? i18n.t(`${LIST}.row.cited`) : null,
    ].filter((part): part is string => part !== null);
    const { addedLines, removedLines } = moment.facts;
    return {
      id: moment.id,
      category: moment.category,
      technical: moment.technical,
      child: moment.child,
      selected: moment.id === selectedId,
      cited: isCited,
      time,
      iso: new Date(moment.startMs).toISOString(),
      icon: momentIcon(moment),
      monoTitle: moment.kind === 'command',
      titleParts: highlightParts(title, query),
      folderParts: folder ? highlightParts(folder, query) : [],
      actor: momentActorLabel(i18n, moment.actor),
      detail: this.detailOf(moment, time),
      lines:
        addedLines !== null || removedLines !== null
          ? { added: addedLines ?? 0, removed: removedLines ?? 0 }
          : null,
      badges: this.badgesOf(moment),
      signalLabel,
      ariaLabel: aria.join('. '),
    };
  }

  /** The "what" of the meta line: only what the previews already say. */
  private detailOf(moment: EvidenceMoment, time: string): string | null {
    const i18n = this.i18n;
    const facts = moment.facts;
    switch (moment.kind) {
      case 'turn':
        return facts.steps === null
          ? null
          : [
              pluralText(i18n, `${LIST}.meta.steps`, facts.steps),
              pluralText(i18n, `${LIST}.meta.actions`, facts.toolCalls ?? 0),
              facts.durationMs !== null ? formatMomentDuration(i18n, facts.durationMs) : null,
            ]
              .filter((part): part is string => part !== null)
              .join(' · ');
      case 'agentReads':
        return i18n.t(`${LIST}.meta.readsOnly`);
      case 'agentEdit':
      case 'fileChange':
        return facts.operation ? evidencePreviewDetailText(i18n, facts.operation) : null;
      case 'focusAway':
      case 'gap':
        return i18n.t(`${LIST}.meta.range`, {
          from: time,
          to: this.format.timeWithSeconds(moment.endMs),
        });
      case 'starterLoad':
      case 'heartbeats':
        return facts.count === null ? null : pluralText(i18n, `${LIST}.meta.records`, facts.count);
      default:
        return null;
    }
  }

  private badgesOf(moment: EvidenceMoment): readonly RowBadge[] {
    const i18n = this.i18n;
    const badges: RowBadge[] = [];
    const facts = moment.facts;
    if (moment.kind === 'agentEdit' && facts.resolution) {
      const known: Readonly<Record<string, [string, BadgeTone, GenericIconName | null]>> = {
        ACCEPTED: ['accepted', 'success', 'check'],
        REJECTED: ['rejected', 'danger', 'close'],
        MODIFIED: ['modified', 'neutral', null],
      };
      const entry = known[facts.resolution];
      badges.push({
        key: 'resolution',
        label: entry ? i18n.t(`${LIST}.badges.${entry[0]}`) : facts.resolution,
        tone: entry?.[1] ?? 'neutral',
        icon: entry?.[2] ?? null,
      });
    }
    if (moment.kind === 'turn' && facts.turnReason) {
      const known: Readonly<Record<string, [string, BadgeTone, GenericIconName | null]>> = {
        end: ['completed', 'success', 'check'],
        error: ['error', 'danger', 'close'],
        cap: ['cap', 'gold', null],
        cancelled: ['cancelled', 'neutral', null],
      };
      const entry = known[facts.turnReason];
      if (entry) {
        badges.push({
          key: 'reason',
          label: i18n.t(`${LIST}.badges.${entry[0]}`),
          tone: entry[1],
          icon: entry[2],
        });
      }
    }
    if (moment.kind === 'command' && facts.finished !== null) {
      badges.push(
        facts.finished
          ? {
              key: 'finished',
              label:
                facts.durationMs !== null && facts.durationMs >= 1000
                  ? i18n.t(`${LIST}.badges.finishedIn`, {
                      duration: formatMomentDuration(i18n, facts.durationMs),
                    })
                  : i18n.t(`${LIST}.badges.finished`),
              tone: 'success',
              icon: 'check',
            }
          : {
              key: 'unfinished',
              label: i18n.t(`${LIST}.badges.unfinished`),
              tone: 'neutral',
              icon: null,
            },
      );
    }
    return badges;
  }
}
