import { DecimalPipe } from '@angular/common';
import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  input,
  linkedSignal,
  model,
  output,
  signal,
  viewChildren,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';
import {
  DEFAULT_CURRICULUM_LABELS,
  GenericCurriculumEdge,
  GenericCurriculumLabels,
  GenericCurriculumNode,
  GenericCurriculumRejectedConnection,
} from './curriculum-graph.models';
import {
  boxEdgePoint,
  connectionProblem,
  findCycleNodes,
  GraphPoint,
  meetFit,
  nearestInDirection,
} from './curriculum-graph.utils';

/** Width of a node box in graph units. */
export const CURRICULUM_NODE_WIDTH = 168;
/** Height of a node box in graph units. */
export const CURRICULUM_NODE_HEIGHT = 56;
const PADDING = 48;
const MAX_LABEL_CHARS = 22;

interface DrawnEdge {
  key: string;
  edge: GenericCurriculumEdge;
  path: string;
  cyclic: boolean;
}

/**
 * Interactive 2D map of a course: unit nodes, directed prerequisite edges with arrowheads, cycle
 * detection, a connect mode to add edges, zoom and panning, and a minimap. Presentational: the
 * host owns `nodes` and `edges` and adds an edge when `connect` fires.
 *
 * Keyboard: the nodes are one tab stop; arrows move to the nearest node in that direction,
 * Enter/Space select (or, in connect mode, choose the start and then the target), Escape cancels a
 * connection, `+` / `-` / `0` zoom. Connections and refusals are announced in a polite live region.
 *
 * @example
 * ```html
 * <generic-curriculum-graph
 *   caption="Course map"
 *   [nodes]="units"
 *   [edges]="links"
 *   [connectMode]="editing()"
 *   (connect)="links = [...links, $event]"
 *   (selectNode)="open($event)"
 * />
 * ```
 */
@Component({
  selector: 'generic-curriculum-graph',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DecimalPipe],
  templateUrl: './curriculum-graph.html',
  styleUrl: './curriculum-graph.css',
})
export class GenericCurriculumGraph {
  private readonly uid = uniqueId('generic-curriculum-graph');
  private readonly nodeElements = viewChildren<ElementRef<SVGGElement>>('nodeEl');

  /** Nodes of the map. */
  readonly nodes = input<GenericCurriculumNode[]>([]);
  /** Directed edges (`from` before `to`). */
  readonly edges = input<GenericCurriculumEdge[]>([]);
  /** Turns clicks and Enter into "choose start, then choose target" to add an edge. */
  readonly connectMode = input(false, { transform: booleanAttribute });
  /** Accessible name of the map. */
  readonly caption = input('Mapa del curso');
  /** Draws the overview map in the corner. */
  readonly minimap = input(true, { transform: booleanAttribute });
  /** Overrides any of the default (Spanish) texts. */
  readonly labels = input<Partial<GenericCurriculumLabels>>({});
  /** Id of the selected node (two-way). */
  readonly selectedId = model<string | null>(null);
  /** Zoom factor (two-way), kept between 0.4 and 2.5. */
  readonly zoom = model(1);

  /** Emits a valid new edge; the host adds it to `edges`. */
  readonly connect = output<GenericCurriculumEdge>();
  /** Emits a refused connection with the reason (`self`, `duplicate` or `cycle`). */
  readonly connectRejected = output<GenericCurriculumRejectedConnection>();
  /** Emits the node that was selected. */
  readonly selectNode = output<GenericCurriculumNode>();

  /** Start of the connection in progress. */
  readonly connectFrom = signal<string | null>(null);
  /** Node that holds the single tab stop. */
  readonly focusId = signal<string | null>(null);
  /** Polite announcement for the live region. */
  readonly announcement = signal('');
  /**
   * Offset of the visible area from the top-left of the content, in graph units. It is clamped to
   * the content again whenever the content or the zoom change (a host swapping `nodes` for a
   * smaller set while the map is scrolled), so what it holds is always what is drawn.
   */
  readonly pan = linkedSignal<readonly [unknown, number], GraphPoint>({
    source: () => [this.bounds(), this.zoom()] as const,
    computation: (_source, previous) => this.clampPan(previous?.value ?? { x: 0, y: 0 }),
  });

  readonly markerId = `${this.uid}-arrow`;
  readonly nodeWidth = CURRICULUM_NODE_WIDTH;
  readonly nodeHeight = CURRICULUM_NODE_HEIGHT;

  readonly text = computed<GenericCurriculumLabels>(() => ({
    ...DEFAULT_CURRICULUM_LABELS,
    ...this.labels(),
  }));

  constructor() {
    effect(() => {
      if (!this.connectMode() && this.connectFrom() !== null) {
        this.connectFrom.set(null);
      }
    });
  }

  /** Bounding box of the content with some padding. */
  readonly bounds = computed(() => {
    const nodes = this.nodes();
    if (!nodes.length) return { x: 0, y: 0, width: 400, height: 240 };
    const left = Math.min(...nodes.map(node => node.x)) - CURRICULUM_NODE_WIDTH / 2 - PADDING;
    const right = Math.max(...nodes.map(node => node.x)) + CURRICULUM_NODE_WIDTH / 2 + PADDING;
    const top = Math.min(...nodes.map(node => node.y)) - CURRICULUM_NODE_HEIGHT / 2 - PADDING;
    const bottom = Math.max(...nodes.map(node => node.y)) + CURRICULUM_NODE_HEIGHT / 2 + PADDING;
    return { x: left, y: top, width: right - left, height: bottom - top };
  });

  /** The area of the plane that is visible: smaller than `bounds` when zoomed in. */
  readonly viewport = computed(() => {
    const { x, y, width, height } = this.bounds();
    const zoom = Math.min(2.5, Math.max(0.4, this.zoom() || 1));
    const pan = this.pan();
    return { x: x + pan.x, y: y + pan.y, width: width / zoom, height: height / zoom };
  });

  readonly viewBox = computed(() => {
    const view = this.viewport();
    return `${view.x} ${view.y} ${view.width} ${view.height}`;
  });

  private readonly byId = computed(() => new Map(this.nodes().map(node => [node.id, node])));

  /** Nodes that sit on a cycle of the current edges. */
  readonly cycleNodes = computed(() => findCycleNodes(this.nodes(), this.edges()));

  /** Edges with their drawn path, clipped to the node boxes. */
  readonly drawnEdges = computed<DrawnEdge[]>(() => {
    const cyclic = this.cycleNodes();
    const halfW = CURRICULUM_NODE_WIDTH / 2;
    const halfH = CURRICULUM_NODE_HEIGHT / 2;
    const drawn: DrawnEdge[] = [];
    // The host's `edges` are not validated: a repeated pair would repeat the `@for` track key.
    const seen = new Set<string>();
    for (const edge of this.edges()) {
      const from = this.byId().get(edge.from);
      const to = this.byId().get(edge.to);
      if (!from || !to || from === to) continue;
      const key = `${edge.from}->${edge.to}`;
      if (seen.has(key)) continue;
      seen.add(key);
      const start = boxEdgePoint(from, to, halfW, halfH);
      const end = boxEdgePoint(to, from, halfW + 3, halfH + 3);
      drawn.push({
        key,
        edge,
        path: `M ${start.x} ${start.y} L ${end.x} ${end.y}`,
        cyclic: cyclic.has(edge.from) && cyclic.has(edge.to),
      });
    }
    return drawn;
  });

  /** Id of the node that takes the tab stop: the focused one, the selected one or the first. */
  readonly tabStopId = computed(() => {
    const nodes = this.nodes();
    const wanted = this.focusId() ?? this.selectedId();
    return nodes.some(node => node.id === wanted) ? wanted : (nodes[0]?.id ?? null);
  });

  /** Overview map: the content scaled into a small box, plus the visible rectangle. */
  readonly overview = computed(() => {
    const bounds = this.bounds();
    const view = this.viewport();
    return {
      viewBox: `${bounds.x} ${bounds.y} ${bounds.width} ${bounds.height}`,
      view,
    };
  });

  /** Index-based so ids containing spaces or quotes never break `aria-describedby`. */
  descriptionId(node: GenericCurriculumNode): string {
    return `${this.uid}-desc-${this.nodes().indexOf(node)}`;
  }

  /** Text read after a node's name: prerequisites, what it unlocks and state flags. */
  describe(node: GenericCurriculumNode): string {
    const text = this.text();
    const names = (ids: string[]) =>
      ids
        .map(id => this.byId().get(id)?.label)
        .filter(Boolean)
        .join(', ');
    const requires = this.edges()
      .filter(edge => edge.to === node.id)
      .map(edge => edge.from);
    const unlocks = this.edges()
      .filter(edge => edge.from === node.id)
      .map(edge => edge.to);
    const parts: string[] = [];
    if (node.subtitle) parts.push(node.subtitle);
    if (requires.length) parts.push(`${text.requires}: ${names(requires)}`);
    if (unlocks.length) parts.push(`${text.unlocks}: ${names(unlocks)}`);
    if (this.cycleNodes().has(node.id)) parts.push(text.inCycle);
    if (this.connectFrom() === node.id) parts.push(text.connecting);
    return parts.join('. ');
  }

  /** Label as drawn: cut with an ellipsis; the full name stays in the accessible name. */
  shortLabel(label: string): string {
    return label.length > MAX_LABEL_CHARS ? `${label.slice(0, MAX_LABEL_CHARS - 1)}…` : label;
  }

  /** Select a node, or in connect mode choose the start and then the target of an edge. */
  activate(node: GenericCurriculumNode): void {
    this.focusId.set(node.id);
    if (!this.connectMode()) {
      this.selectedId.set(node.id);
      this.announcement.set(`${node.label}. ${this.text().selected}`);
      this.selectNode.emit(node);
      return;
    }
    const from = this.connectFrom();
    if (from === null) {
      this.connectFrom.set(node.id);
      this.announcement.set(`${this.text().pickTarget}: ${node.label}`);
      return;
    }
    if (from === node.id) {
      this.cancelConnection();
      return;
    }
    this.tryConnect(from, node);
  }

  /** Drops the connection in progress. */
  cancelConnection(): void {
    if (this.connectFrom() === null) return;
    this.connectFrom.set(null);
    this.announcement.set(this.text().cancelled);
  }

  onNodeKeydown(event: KeyboardEvent, node: GenericCurriculumNode): void {
    switch (event.key) {
      case 'Enter':
      case ' ':
        event.preventDefault();
        this.activate(node);
        return;
      case 'Escape':
        if (this.connectFrom() !== null) {
          event.preventDefault();
          event.stopPropagation();
          this.cancelConnection();
        }
        return;
      case 'ArrowLeft':
      case 'ArrowRight':
      case 'ArrowUp':
      case 'ArrowDown': {
        event.preventDefault();
        const direction = {
          ArrowLeft: 'left',
          ArrowRight: 'right',
          ArrowUp: 'up',
          ArrowDown: 'down',
        }[event.key] as 'left' | 'right' | 'up' | 'down';
        const target = nearestInDirection(this.nodes(), node, direction);
        if (target) this.focusNode(target);
        return;
      }
      case 'Home':
      case 'End': {
        event.preventDefault();
        const nodes = this.nodes();
        const target = event.key === 'Home' ? nodes[0] : nodes[nodes.length - 1];
        if (target) this.focusNode(target);
        return;
      }
    }
  }

  /** `+`, `-` and `0` zoom from anywhere in the map (plain keys only, not browser shortcuts). */
  onViewportKeydown(event: KeyboardEvent): void {
    if (event.ctrlKey || event.metaKey || event.altKey) return;
    if (event.key === '+' || event.key === '=') this.zoomBy(1.25);
    else if (event.key === '-' || event.key === '_') this.zoomBy(0.8);
    else if (event.key === '0') this.resetView();
  }

  /** Ctrl/Cmd + wheel zooms; a plain wheel keeps scrolling the page. */
  onWheel(event: WheelEvent): void {
    if (!event.ctrlKey && !event.metaKey) return;
    event.preventDefault();
    this.zoomBy(event.deltaY < 0 ? 1.1 : 0.9);
  }

  /** Zooms around the centre of the visible area. */
  zoomBy(factor: number): void {
    const before = this.viewport();
    const zoom = Math.min(2.5, Math.max(0.4, this.zoom() * factor));
    if (zoom === this.zoom()) return;
    const bounds = this.bounds();
    const width = bounds.width / zoom;
    const height = bounds.height / zoom;
    this.zoom.set(zoom);
    this.pan.set(
      this.clampPan({
        x: before.x + (before.width - width) / 2 - bounds.x,
        y: before.y + (before.height - height) / 2 - bounds.y,
      }),
    );
  }

  resetView(): void {
    this.zoom.set(1);
    this.pan.set({ x: 0, y: 0 });
  }

  /** Dragging the background pans the map. */
  onPointerDown(event: PointerEvent): void {
    const target = event.target as Element | null;
    if (target?.closest('.node, button')) return;
    const svg = event.currentTarget as SVGSVGElement;
    const rect = svg.getBoundingClientRect();
    if (!rect.width || !rect.height) return;
    let last = { x: event.clientX, y: event.clientY };
    const move = (moveEvent: PointerEvent) => {
      // The SVG letterboxes its viewBox ("meet"), so pixels map to plane units with one scale
      // taken from the tighter axis, not from the width alone.
      const unitsPerPixel = 1 / meetFit(rect, this.viewport()).scale;
      const dx = (moveEvent.clientX - last.x) * unitsPerPixel;
      const dy = (moveEvent.clientY - last.y) * unitsPerPixel;
      last = { x: moveEvent.clientX, y: moveEvent.clientY };
      this.pan.update(pan => this.clampPan({ x: pan.x - dx, y: pan.y - dy }));
    };
    const stop = () => {
      svg.removeEventListener('pointermove', move);
      svg.removeEventListener('pointerup', stop);
      svg.removeEventListener('pointercancel', stop);
    };
    svg.setPointerCapture?.(event.pointerId);
    svg.addEventListener('pointermove', move);
    svg.addEventListener('pointerup', stop);
    svg.addEventListener('pointercancel', stop);
  }

  /** Clicking the minimap centres the map on that point. */
  onMinimapClick(event: MouseEvent): void {
    const svg = event.currentTarget as SVGSVGElement;
    const rect = svg.getBoundingClientRect();
    if (!rect.width || !rect.height) return;
    const bounds = this.bounds();
    const view = this.viewport();
    // Discount the letterbox margin the SVG leaves when its box and the content differ in shape.
    const fit = meetFit(rect, bounds);
    const x = bounds.x + (event.clientX - rect.left - fit.offsetX) / fit.scale;
    const y = bounds.y + (event.clientY - rect.top - fit.offsetY) / fit.scale;
    this.pan.set(
      this.clampPan({ x: x - view.width / 2 - bounds.x, y: y - view.height / 2 - bounds.y }),
    );
  }

  private tryConnect(fromId: string, to: GenericCurriculumNode): void {
    const from = this.byId().get(fromId);
    const problem = connectionProblem(this.edges(), fromId, to.id);
    this.connectFrom.set(null);
    if (problem) {
      const text = this.text();
      const message = {
        self: text.rejectedSelf,
        duplicate: text.rejectedDuplicate,
        cycle: text.rejectedCycle,
      }[problem];
      this.announcement.set(message);
      this.connectRejected.emit({ from: fromId, to: to.id, reason: problem });
      return;
    }
    this.announcement.set(`${this.text().connected}: ${from?.label ?? fromId} → ${to.label}`);
    this.connect.emit({ from: fromId, to: to.id });
  }

  /** Moves focus to a node and pans just enough to keep it visible. */
  private focusNode(node: GenericCurriculumNode): void {
    this.focusId.set(node.id);
    this.revealNode(node);
    queueMicrotask(() =>
      this.nodeElements()
        .find(ref => ref.nativeElement.dataset['id'] === node.id)
        ?.nativeElement.focus(),
    );
  }

  private revealNode(node: GenericCurriculumNode): void {
    const view = this.viewport();
    let { x, y } = this.pan();
    const left = node.x - CURRICULUM_NODE_WIDTH / 2 - PADDING / 2;
    const right = node.x + CURRICULUM_NODE_WIDTH / 2 + PADDING / 2;
    const top = node.y - CURRICULUM_NODE_HEIGHT / 2 - PADDING / 2;
    const bottom = node.y + CURRICULUM_NODE_HEIGHT / 2 + PADDING / 2;
    if (left < view.x) x -= view.x - left;
    else if (right > view.x + view.width) x += right - (view.x + view.width);
    if (top < view.y) y -= view.y - top;
    else if (bottom > view.y + view.height) y += bottom - (view.y + view.height);
    if (x !== this.pan().x || y !== this.pan().y) {
      this.pan.set(this.clampPan({ x, y }));
    }
  }

  /** Keeps the visible area inside the content, or centred on it when zoomed out. */
  private clampPan(pan: GraphPoint): GraphPoint {
    const bounds = this.bounds();
    const zoom = Math.min(2.5, Math.max(0.4, this.zoom() || 1));
    const fit = (offset: number, size: number): number => {
      const visible = size / zoom;
      return visible >= size ? (size - visible) / 2 : Math.min(size - visible, Math.max(0, offset));
    };
    return { x: fit(pan.x, bounds.width), y: fit(pan.y, bounds.height) };
  }
}
