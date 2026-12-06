import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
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
  GenericButton,
  GenericCard,
  GenericIcon,
  GenericPopover,
  GenericSegmented,
  GenericSegmentedOption,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { EvidenceMoment, EvidenceMomentCategory } from '../../data-access/evidence-moments.models';
import { EvidenceSession } from '../../evidence-panel.models';

const I18N = 'evidencePanel.explorer.lanes';
const DURATION_I18N = 'evidencePanel.process.stats.duration';

/** Pixels reserved at the left for the lane names. */
const LABEL_WIDTH = 138;
/** Pixels left free at the right edge of the plot. */
const RIGHT_PAD = 12;
const LANE_HEIGHT = 32;
const TOP = 4;
/** Room under the lanes for the time axis. */
const AXIS_HEIGHT = 26;
/** The narrowest the drawing is laid out, so a tiny container still reads. */
const MIN_WIDTH = 480;
/** The shortest span the view can zoom into. */
const MIN_SPAN_MS = 60_000;
const ZOOM_STEP = 1.6;
const WHEEL_IN = 0.8;
const WHEEL_OUT = 1.25;
/** The tick spacings tried, narrowest first, until two ticks are far enough apart. */
const TICK_STEPS_MS = [10_000, 30_000, 60_000, 120_000, 300_000, 600_000];
const MIN_TICK_GAP_PX = 84;
const FALLBACK_TICK_MS = 900_000;

type LaneKey = 'focus' | 'ai' | 'files' | 'terminal' | 'session' | 'team';
const LANE_KEYS: readonly LaneKey[] = ['focus', 'ai', 'files', 'terminal', 'session', 'team'];
const LANE_INDEX: Readonly<Record<LaneKey, number>> = {
  focus: 0,
  ai: 1,
  files: 2,
  terminal: 3,
  session: 4,
  team: 5,
};

/** The view presets of the segmented control; an empty value means a custom window. */
type RangePreset = 'all' | 'ia' | 'end';

/** The figure a mark is drawn as. */
type MarkShape =
  | 'away'
  | 'turn'
  | 'bar'
  | 'square'
  | 'hollowSquare'
  | 'dot'
  | 'hollowDot'
  | 'triangle'
  | 'diamond'
  | 'gap';

/** One selectable mark of the lanes. */
interface LaneMark {
  readonly id: string;
  readonly shape: MarkShape;
  readonly category: EvidenceMomentCategory;
  /** Left edge, or the centre for a point shape. */
  readonly x: number;
  /** Vertical centre of the lane. */
  readonly mid: number;
  readonly width: number;
  readonly label: string | null;
  /** A turn that ended with an error carries a distinct end cap. */
  readonly error: boolean;
  /** A push that carries a review signal is ringed. */
  readonly ring: boolean;
  readonly dim: boolean;
  readonly selected: boolean;
}

interface LaneRow {
  readonly key: LaneKey;
  readonly label: string;
  readonly y: number;
  readonly mid: number;
  readonly striped: boolean;
  readonly category: EvidenceMomentCategory | null;
}

interface AxisTick {
  readonly x: number;
  readonly label: string;
}

interface TooltipState {
  readonly kind: string;
  readonly text: string;
  readonly time: string;
  readonly left: number;
  readonly top: number;
}

interface View {
  readonly start: number;
  readonly end: number;
  readonly preset: RangePreset | '';
}

let nextLanesId = 0;

/**
 * The swimlanes of the process explorer: the whole attempt on one drawing, one lane per kind of
 * activity. It owns its time window (presets, zoom, pan) and only reports which moment is chosen
 * and when the arrow keys ask for the previous or next one. The list below has the same content
 * as text, so the drawing is hidden from assistive technology.
 */
@Component({
  selector: 'app-evidence-process-lanes',
  imports: [GenericButton, GenericCard, GenericIcon, GenericPopover, GenericSegmented, TPipe],
  templateUrl: './evidence-process-lanes.component.html',
  styleUrl: './evidence-process-lanes.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceProcessLanesComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly destroyRef = inject(DestroyRef);

  /** Every moment of the attempt. */
  readonly moments = input.required<readonly EvidenceMoment[]>();
  /** The ids that pass the filters; the other marks are dimmed. */
  readonly visibleIds = input.required<ReadonlySet<string>>();
  /** The moment that is open, shown with a band and a line. */
  readonly selectedId = input<string | null>(null);
  /** The sessions, drawn as the base "in the app" band. */
  readonly sessions = input<readonly EvidenceSession[]>([]);
  /** Whether the bookkeeping moments are drawn. */
  readonly showTechnical = input(false);
  /** A mark was chosen. */
  readonly momentSelected = output<string>();
  /** ArrowRight (1) or ArrowLeft (-1) with the focus on the lanes. */
  readonly stepRequested = output<1 | -1>();

  private readonly frame = viewChild<ElementRef<HTMLElement>>('frame');
  private readonly svg = viewChild<ElementRef<SVGSVGElement>>('svg');

  /** The id suffix that keeps the pattern and clip of this instance apart from any other. */
  protected readonly uid = `evidence-lanes-${nextLanesId++}`;
  protected readonly top = TOP;
  protected readonly labelPad = LABEL_WIDTH;
  protected readonly laneHeight = LANE_HEIGHT;

  private readonly measuredWidth = signal(0);
  private readonly view = signal<View | null>(null);
  protected readonly tooltip = signal<TooltipState | null>(null);
  private drag: { readonly x: number; readonly start: number; readonly end: number } | null = null;

  /** The whole attempt: the first to the last instant of the moments and sessions. */
  private readonly full = computed(() => {
    let start = Number.POSITIVE_INFINITY;
    let end = Number.NEGATIVE_INFINITY;
    for (const moment of this.moments()) {
      start = Math.min(start, moment.startMs);
      end = Math.max(end, moment.endMs);
    }
    for (const session of this.sessions()) {
      const from = Date.parse(session.startedAt);
      if (Number.isFinite(from)) start = Math.min(start, from);
      const to = session.endedAt ? Date.parse(session.endedAt) : Number.NaN;
      if (Number.isFinite(to)) end = Math.max(end, to);
    }
    if (!Number.isFinite(start) || !Number.isFinite(end)) return { start: 0, end: MIN_SPAN_MS };
    return end - start < MIN_SPAN_MS ? { start, end: start + MIN_SPAN_MS } : { start, end };
  });

  /** The window being shown, kept inside the attempt. */
  protected readonly viewWindow = computed<View>(() => {
    const full = this.full();
    const view = this.view();
    return view
      ? { ...this.clamp(view.start, view.end), preset: view.preset }
      : { ...full, preset: 'all' };
  });

  protected readonly geometry = computed(() => {
    const width = Math.max(MIN_WIDTH, this.measuredWidth());
    const plot = width - LABEL_WIDTH - RIGHT_PAD;
    return {
      width,
      plot,
      height: TOP + LANE_KEYS.length * LANE_HEIGHT + AXIS_HEIGHT,
      axisY: TOP + LANE_KEYS.length * LANE_HEIGHT,
    };
  });

  protected readonly rows = computed<readonly LaneRow[]>(() => {
    this.i18n.lang();
    const categories: Readonly<Record<LaneKey, EvidenceMomentCategory | null>> = {
      focus: 'focus',
      ai: 'ai',
      files: 'files',
      terminal: 'terminal',
      session: 'session',
      team: null,
    };
    return LANE_KEYS.map((key, index) => ({
      key,
      label: this.i18n.t(`${I18N}.lanes.${key}`),
      y: TOP + index * LANE_HEIGHT,
      mid: TOP + index * LANE_HEIGHT + LANE_HEIGHT / 2,
      striped: index % 2 === 0,
      category: categories[key],
    }));
  });

  /** The base band of the focus lane: the time the sessions were open, in the app. */
  protected readonly sessionBands = computed(() => {
    const full = this.full();
    const bands = this.sessions().flatMap(session => {
      const from = Date.parse(session.startedAt);
      if (!Number.isFinite(from)) return [];
      const to = session.endedAt ? Date.parse(session.endedAt) : full.end;
      return Number.isFinite(to) && to > from
        ? [{ x: this.x(from), width: this.x(to) - this.x(from) }]
        : [];
    });
    return bands.length > 0
      ? bands
      : [{ x: this.x(full.start), width: this.x(full.end) - this.x(full.start) }];
  });

  protected readonly ticks = computed<readonly AxisTick[]>(() => {
    this.i18n.lang();
    const { start, end } = this.viewWindow();
    const span = end - start;
    const plot = this.geometry().plot;
    const step =
      TICK_STEPS_MS.find(candidate => plot / (span / candidate) >= MIN_TICK_GAP_PX) ??
      FALLBACK_TICK_MS;
    const ticks: AxisTick[] = [];
    for (let time = Math.ceil(start / step) * step; time <= end; time += step) {
      ticks.push({
        x: this.x(time),
        label: step < 60_000 ? this.format.timeWithSeconds(time) : this.format.time(time),
      });
    }
    return ticks;
  });

  protected readonly marks = computed<readonly LaneMark[]>(() => {
    this.i18n.lang();
    const visible = this.visibleIds();
    const selected = this.selectedId();
    const technical = this.showTechnical();
    const marks: LaneMark[] = [];
    for (const moment of this.moments()) {
      if (moment.kind === 'heartbeats' || (moment.technical && !technical)) continue;
      const mark = this.markOf(moment, visible.has(moment.id), moment.id === selected);
      if (mark) marks.push(mark);
    }
    return marks;
  });

  /** The tick of every heartbeat; they are context for the signal lane, not marks. */
  protected readonly heartbeats = computed(() =>
    this.moments()
      .filter(moment => moment.kind === 'heartbeats')
      .flatMap(moment => moment.events.map(event => Date.parse(event.serverTs)))
      .filter(time => Number.isFinite(time))
      .map(time => this.x(time)),
  );

  /** The band and the line of the open moment. */
  protected readonly selection = computed(() => {
    const id = this.selectedId();
    const moment = id === null ? null : this.moments().find(item => item.id === id);
    if (!moment) return null;
    const from = this.x(moment.startMs);
    return { x: from, width: Math.max(2, this.x(moment.endMs) - from) };
  });

  protected readonly rangeText = computed(() => {
    this.i18n.lang();
    const { start, end } = this.full();
    return this.i18n.t(`${I18N}.range`, {
      date: this.format.date(start),
      from: this.format.time(start),
      to: this.format.time(end),
    });
  });

  protected readonly presetOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return (['all', 'ia', 'end'] as const).map(value => ({
      value,
      label: this.i18n.t(`${I18N}.presets.${value}`),
    }));
  });

  private readonly byId = computed(
    () => new Map(this.moments().map(moment => [moment.id, moment])),
  );

  constructor() {
    afterNextRender(() => {
      const element = this.frame()?.nativeElement;
      if (!element) return;
      this.measuredWidth.set(element.clientWidth);
      if (typeof ResizeObserver === 'undefined') return;
      const observer = new ResizeObserver(() => this.measuredWidth.set(element.clientWidth));
      observer.observe(element);
      this.destroyRef.onDestroy(() => observer.disconnect());
    });

    // Recentre the window when the open moment falls outside it, keeping the zoom.
    effect(() => {
      const moment = this.byId().get(this.selectedId() ?? '');
      if (!moment) return;
      untracked(() => {
        const { start, end } = this.viewWindow();
        if (moment.startMs >= start && moment.startMs <= end) return;
        const half = (end - start) / 2;
        const centre = (moment.startMs + moment.endMs) / 2;
        this.setView(centre - half, centre + half);
      });
    });
  }

  protected setPreset(value: string): void {
    const full = this.full();
    const moments = this.moments();
    if (value === 'ia') {
      const turns = moments.filter(moment => moment.kind === 'turn');
      if (turns.length === 0) return this.setView(full.start, full.end, 'all');
      const last = Math.max(...turns.map(turn => turn.endMs));
      return this.setView(turns[0].startMs - 60_000, last + 90_000, 'ia');
    }
    if (value === 'end') {
      const push = [...moments].reverse().find(moment => moment.kind === 'push');
      if (!push) return this.setView(full.start, full.end, 'all');
      return this.setView(push.startMs - 100_000, full.end + 20_000, 'end');
    }
    this.setView(full.start, full.end, 'all');
  }

  protected zoom(factor: number, around?: number): void {
    const { start, end } = this.viewWindow();
    const centre = around ?? (start + end) / 2;
    this.setView(centre - (centre - start) * factor, centre + (end - centre) * factor);
  }

  protected zoomIn(): void {
    this.zoom(1 / ZOOM_STEP);
  }

  protected zoomOut(): void {
    this.zoom(ZOOM_STEP);
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (event.ctrlKey || event.metaKey || event.altKey) return;
    switch (event.key) {
      case 'ArrowRight':
        event.preventDefault();
        this.stepRequested.emit(1);
        break;
      case 'ArrowLeft':
        event.preventDefault();
        this.stepRequested.emit(-1);
        break;
      case '+':
      case '=':
        event.preventDefault();
        this.zoomIn();
        break;
      case '-':
        event.preventDefault();
        this.zoomOut();
        break;
      case '0':
        event.preventDefault();
        this.setPreset('all');
        break;
      default:
        break;
    }
  }

  protected onClick(event: MouseEvent): void {
    const id = this.markId(event.target);
    if (id !== null) this.momentSelected.emit(id);
  }

  protected onPointerDown(event: PointerEvent): void {
    if (this.markId(event.target) !== null) return;
    const { start, end } = this.viewWindow();
    this.drag = { x: event.clientX, start, end };
    const target = event.currentTarget as HTMLElement | null;
    target?.setPointerCapture?.(event.pointerId);
  }

  protected onPointerMove(event: PointerEvent): void {
    const svg = this.svg()?.nativeElement;
    if (this.drag && svg) {
      const rect = svg.getBoundingClientRect();
      const scale = rect.width > 0 ? this.geometry().width / rect.width : 1;
      const shift =
        (((event.clientX - this.drag.x) * scale) / this.geometry().plot) *
        (this.drag.end - this.drag.start);
      this.tooltip.set(null);
      this.setView(this.drag.start - shift, this.drag.end - shift);
      return;
    }
    this.showTooltip(event);
  }

  protected onPointerEnd(): void {
    this.drag = null;
  }

  protected onPointerLeave(): void {
    this.drag = null;
    this.tooltip.set(null);
  }

  /** Ctrl + wheel changes the scale around the pointer; a plain wheel scrolls the page. */
  protected onWheel(event: WheelEvent): void {
    if (!event.ctrlKey) return;
    event.preventDefault();
    const svg = this.svg()?.nativeElement;
    const rect = svg?.getBoundingClientRect();
    const scale = rect && rect.width > 0 ? this.geometry().width / rect.width : 1;
    const px = rect ? (event.clientX - rect.left) * scale : LABEL_WIDTH;
    this.zoom(event.deltaY > 0 ? WHEEL_OUT : WHEEL_IN, this.timeAt(px));
  }

  private showTooltip(event: PointerEvent): void {
    const id = this.markId(event.target);
    const moment = id === null ? undefined : this.byId().get(id);
    const frame = this.frame()?.nativeElement;
    if (!moment || !frame) {
      this.tooltip.set(null);
      return;
    }
    const rect = frame.getBoundingClientRect();
    this.tooltip.set({
      kind: this.i18n.t(`${I18N}.kinds.${moment.kind}`),
      text: this.tooltipText(moment),
      time: this.format.timeWithSeconds(moment.startMs),
      left: Math.max(0, Math.min(rect.width - 280, event.clientX - rect.left + 12)),
      top: event.clientY - rect.top + 14,
    });
  }

  private tooltipText(moment: EvidenceMoment): string {
    const duration = this.duration(moment.facts.durationMs ?? moment.endMs - moment.startMs);
    if (moment.kind === 'focusAway') return this.i18n.t(`${I18N}.awayFor`, { duration });
    if (moment.kind === 'gap') return this.i18n.t(`${I18N}.gapFor`, { duration });
    if (moment.kind === 'turn' && moment.turnNumber !== null) {
      return this.i18n.t(`${I18N}.turn`, { number: moment.turnNumber });
    }
    return moment.subject ?? '';
  }

  private markId(target: EventTarget | null): string | null {
    const element = target instanceof Element ? target.closest('[data-id]') : null;
    return element?.getAttribute('data-id') ?? null;
  }

  /** The drawing of one moment, or null when the moment has none in the lanes. */
  private markOf(moment: EvidenceMoment, visible: boolean, selected: boolean): LaneMark | null {
    const left = this.x(moment.startMs);
    const span = Math.max(0, this.x(moment.endMs) - left);
    const lane = (key: LaneKey): number => TOP + LANE_INDEX[key] * LANE_HEIGHT + LANE_HEIGHT / 2;
    const base = {
      id: moment.id,
      category: moment.category,
      x: left,
      width: 0,
      label: null,
      error: false,
      ring: false,
      dim: !visible,
      selected,
    };
    switch (moment.kind) {
      case 'focusAway': {
        const width = Math.max(4, span);
        const label =
          width > 118
            ? this.i18n.t(`${I18N}.away`, {
                duration: this.duration(moment.facts.durationMs ?? moment.endMs - moment.startMs),
              })
            : null;
        return { ...base, shape: 'away', mid: lane('focus'), width, label };
      }
      case 'focusEvent':
        return { ...base, shape: 'hollowDot', mid: lane('focus') };
      case 'turn': {
        const width = Math.max(6, span);
        const error = moment.facts.turnReason === 'error';
        const number = moment.turnNumber ?? 0;
        const label =
          width > 74
            ? this.i18n.t(error && width > 120 ? `${I18N}.turnError` : `${I18N}.turn`, { number })
            : null;
        return { ...base, shape: 'turn', mid: lane('ai'), width, label, error };
      }
      case 'aiEvent':
        return { ...base, shape: 'dot', mid: lane('ai') };
      case 'agentReads':
        return { ...base, shape: 'hollowDot', mid: lane('ai') };
      case 'agentEdit':
      case 'fileChange':
      case 'editorInput':
        return { ...base, shape: 'square', mid: lane('files') };
      case 'starterLoad':
        return { ...base, shape: 'hollowSquare', mid: lane('files') };
      case 'fileSnapshot':
        return { ...base, shape: 'hollowDot', mid: lane('files') };
      case 'command':
        return { ...base, shape: 'bar', mid: lane('terminal'), width: Math.max(9, span) };
      case 'preview':
        return { ...base, shape: 'triangle', mid: lane('terminal') };
      case 'push':
        return {
          ...base,
          shape: 'diamond',
          mid: lane('session'),
          ring: moment.reviewFlagCodes.length > 0,
        };
      case 'session':
        return { ...base, shape: moment.technical ? 'hollowDot' : 'dot', mid: lane('session') };
      case 'gap': {
        const width = Math.max(6, span);
        const label = width > 96 ? this.i18n.t(`${I18N}.noSignal`) : null;
        return { ...base, shape: 'gap', mid: lane('team'), width, label };
      }
      default:
        return null;
    }
  }

  /** Where an instant falls on the drawing. */
  private x(time: number): number {
    const { start, end } = this.viewWindow();
    return LABEL_WIDTH + ((time - start) / (end - start)) * this.geometry().plot;
  }

  /** The instant under an x position of the drawing. */
  private timeAt(px: number): number {
    const { start, end } = this.viewWindow();
    return start + ((px - LABEL_WIDTH) / this.geometry().plot) * (end - start);
  }

  /** Keeps a window at least a minute wide, no wider than the attempt, and inside it. */
  private clamp(start: number, end: number): { start: number; end: number } {
    const full = this.full();
    let from = start;
    let to = end;
    if (to - from < MIN_SPAN_MS) {
      const centre = (from + to) / 2;
      from = centre - MIN_SPAN_MS / 2;
      to = centre + MIN_SPAN_MS / 2;
    }
    if (to - from > full.end - full.start) return { start: full.start, end: full.end };
    if (from < full.start) {
      to += full.start - from;
      from = full.start;
    }
    if (to > full.end) {
      from -= to - full.end;
      to = full.end;
    }
    return { start: from, end: to };
  }

  private setView(start: number, end: number, preset: RangePreset | '' = ''): void {
    const range = this.clamp(start, end);
    const full = this.full();
    const whole = range.start === full.start && range.end === full.end;
    this.view.set({ ...range, preset: preset || (whole ? 'all' : '') });
  }

  /** A span as hours and minutes, minutes and seconds, or seconds. */
  private duration(ms: number): string {
    const seconds = Math.max(0, Math.round(ms / 1000));
    const hours = Math.floor(seconds / 3600);
    const minutes = Math.floor((seconds % 3600) / 60);
    const unit = hours > 0 ? 'hours' : minutes > 0 ? 'minutes' : 'seconds';
    return this.i18n.t(`${DURATION_I18N}.${unit}`, { hours, minutes, seconds: seconds % 60 });
  }
}
