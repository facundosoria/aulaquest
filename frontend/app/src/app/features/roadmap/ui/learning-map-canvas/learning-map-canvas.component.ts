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
  linkedSignal,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericDropdown,
  GenericIcon,
  type GenericIconName,
  type GenericMenuItem,
  type GenericSegmentedOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RoadmapLayoutStore } from '../../data-access/roadmap/roadmap-layout.store';
import type { EdgeGeometry, LayoutEdgeIdentity } from '../../domain/roadmap-layout.models';
import {
  buildCustomEdgeRoute,
  nearestEdgeAnchor,
  type EdgeCustomRoute,
  type EdgeAnchor,
} from '../../domain/map-layout/edge-custom-route';
import { SpatialGrid } from '../../domain/map-layout/spatial-grid';
import { DagreLayoutEngine } from '../../domain/map-layout/dagre-layout.engine';
import { offsetMapRegions, type RegionOffset } from '../../domain/map-layout/manual-map-layout';
import { resolveMapCollisions } from '../../domain/map-layout/resolve-map-collisions';
import {
  ARROW_GAP,
  routeBoundedEdges,
  type BoundedEdgeInput,
  type Point,
  type RoutedEdge,
} from '../../domain/map-layout/edge-router';
import {
  MAP_LAYOUT_ENGINE,
  MAP_METRICS,
  type LayoutResult,
  type MapRect,
  type NodeShape,
} from '../../domain/map-layout/map-layout';
import {
  centreOn,
  clampCamera,
  fitCamera,
  visibleWorld,
  zoomAt,
  type MapCamera,
} from '../../domain/map-layout/map-camera';
import type { RegionAccent } from '../../domain/region-theme';
import { LearningMapEdgesComponent } from './learning-map-edges.component';
import { LearningMapToolbarComponent } from './learning-map-toolbar.component';
import { LearningMapMinimapComponent } from './learning-map-minimap.component';

/** Endpoint of a prerequisite connection on the map. */
export interface LearningMapEndpoint {
  readonly id: string;
  readonly kind: 'node' | 'section';
}

/** Connection request from a prerequisite endpoint to its dependent endpoint. */
export interface LearningMapConnectionRequest {
  readonly sourceId: string;
  readonly sourceKind: 'node' | 'section';
  readonly targetId: string;
  readonly targetKind: 'node' | 'section';
}

/** Creation request optionally scoped to a section and a prerequisite. */
export interface LearningMapCreateRequest {
  readonly sectionId?: string;
  readonly prerequisiteId?: string;
  readonly prerequisiteKind?: 'node' | 'section';
}

/** Validation feedback; reason is a display-ready localized message. */
export interface LearningMapConnectionValidation {
  readonly allowed: boolean;
  readonly reason: string;
}

/** A learning node drawn as a compact card inside its region. */
export interface LearningMapNode {
  /** Node id: the key of its card in the layout, of relation ends and of `selectNode`. */
  readonly id: string;
  /** Shown on the card and used in announcements («pick a target for …»). */
  readonly name: string;
  /** Translated type, e.g. «Desafío práctico». */
  readonly typeLabel: string;
  /** Decorative glyph of the stored type. */
  readonly glyph: GenericIconName;
  /** Boss or milestone: kept visible when the region is summarised. */
  readonly landmark: boolean;
  /** Not mandatory for the student: the card says «opcional» and gets the optional style. */
  readonly optional: boolean;
  /** The node's rule in words (`A y (B o C) · ≥ 200 XP`); empty when it has none. */
  readonly summary: string;
  /** The rule shown is an unsaved draft. */
  readonly draft: boolean;
}

/** A unit or subsection drawn as a region of the world; empty ones too. */
export interface LearningMapUnit {
  /** Section id: the region's key in the layout and the payload of `selectUnit` and `addNode`. */
  readonly id: string;
  /** Shown in the region header, on the button that selects the unit. */
  readonly name: string;
  /** Decorative biome glyph from `regionThemeOf`; the name always carries the meaning. */
  readonly icon: string;
  /** Biome colour from `regionThemeOf`, applied through `data-accent` on the region and minimap. */
  readonly accent: RegionAccent;
  /** Every node of the unit in display order; the region's view decides which ones get a card. */
  readonly nodes: readonly LearningMapNode[];
  /** Count of learning objectives, excluding system boundaries and recovery utilities. */
  readonly countableNodeCount?: number;
  readonly parentId?: string | null;
  readonly depth?: number;
}

/** One relation to draw. `requires` points from the prerequisite to the node that needs it. */
export interface LearningMapRelation {
  /**
   * Stable identity (`REQUIRES:<a>-><b>` or `<TYPE>:<id>`), so parallel relations of different
   * types stay apart; emitted by `selectRelation` and matched against `selectedRelationKey`.
   */
  readonly key: string;
  /** Where the line starts: the prerequisite of a `requires`, the stored source otherwise. */
  readonly sourceId: string;
  readonly sourceKind?: 'node' | 'section';
  readonly targetKind?: 'node' | 'section';
  /** Where the line ends: for a `requires`, the node that needs the prerequisite. */
  readonly targetId: string;
  /**
   * `requires` is derived from saved unlock rules; `info` is an informational relation with its
   * own id. Prerequisites are routed last, so they hop over the informational ones.
   */
  readonly kind: 'requires' | 'info';
  /** Stroke by type: solid for requires, dashed for recommends, dotted for related. */
  readonly lineStyle: 'solid' | 'dashed' | 'dotted';
  /** Symmetric relations (RELATED_TO) have no arrowhead. */
  readonly directed: boolean;
  /** Label already translated, with «(oculta)» appended when hidden. */
  readonly label: string;
  /** The relation as a sentence, e.g. «Entrega final requiere Introducción». */
  readonly sentence: string;
  /** The student does not see it; the teacher's map still draws it, faded, when asked to. */
  readonly hidden: boolean;
}

/**
 * A connection the teacher asked for in connect mode (drag from a card's port, or two clicks); the
 * page validates and types it. Direction follows the map: `from` is the prerequisite side and the
 * arrow points to `to` (so a «requires» reads «to requires from»). `x`/`y` place the type picker
 * near the drop, in viewport pixels.
 */
export interface LearningMapConnection {
  /** Source card: where the drag started, or the first card activated. */
  readonly from: string;
  /** Target card: where the drag was released, or the second card activated. */
  readonly to: string;
  /** Picker anchor: the drop point for a drag, the target card's right edge for two clicks. */
  readonly x?: number;
  /** Picker anchor: the drop point for a drag, the target card's vertical middle for two clicks. */
  readonly y?: number;
  /** Viewport width when emitted, in pixels, so the page keeps the picker inside the map. */
  readonly viewportWidth?: number;
  /** Viewport height when emitted, in pixels, so the page keeps the picker inside the map. */
  readonly viewportHeight?: number;
}

/** A relation drawn as pending (not saved yet): a plain dashed line outside the routing. */
export interface LearningMapPendingLink {
  /** Card the dashed line leaves from (the prerequisite side); not drawn while it has no card. */
  readonly from: string;
  /** Card the dashed line points at; not drawn while it has no card. */
  readonly to: string;
}

/** The relation being dragged; kept apart from the map's normal state. */
interface RelationDragState {
  /** Card whose handle started the drag. */
  readonly source: string;
  readonly sourceKind: LearningMapEndpoint['kind'];
  readonly startClient: { readonly x: number; readonly y: number };
  readonly moved: boolean;
  readonly targetKind: LearningMapEndpoint['kind'] | null;
  readonly reason: string;
  /** Pointer in world coordinates (through the camera). */
  readonly pointer: { readonly x: number; readonly y: number };
  /** Shown card under the pointer, possibly the source itself; `null` over empty space. */
  readonly target: string | null;
  /** The target is another card that `canConnect` accepts: the preview snaps to it. */
  readonly valid: boolean;
  /** Pointer that owns the gesture; other pointers never move, finish or cancel it. */
  readonly pointerId: number;
}

/** Dependency between regions (a unit rule), which orders regions on the map. */
export interface LearningMapRegionLink {
  /** Unit that must come first: its region is placed before the target's. */
  readonly source: string;
  /** Unit whose rule requires the source. */
  readonly target: string;
}

/**
 * How much of a region is shown: `collapsed` keeps only the header, `summary` up to
 * {@link SUMMARY_SIZE} cards and «+N más», `expanded` every card.
 */
export type RegionView = 'collapsed' | 'summary' | 'expanded';

/** How a selection weighs a card or a line: brought forward, untouched (no selection) or faded. */
type Emphasis = 'focus' | 'normal' | 'dim';

/** A line the template draws: one relation, or a group of them when an end is hidden. */
export interface DrawnRelation {
  /** The relation drawn; for a group, the first one with the group's label. */
  readonly relation: LearningMapRelation;
  /** Keys of every relation this line stands for: more than one when grouped. */
  readonly members: readonly string[];
  /** Regions to expand when a grouped line is chosen. */
  readonly hiddenRegions: readonly string[];
  /** Orthogonal path, label anchor and bus membership from the edge router, in world pixels. */
  readonly route: RoutedEdge;
  readonly routeInput: BoundedEdgeInput;
  /** How the current selection weighs this line. */
  readonly emphasis: Emphasis;
  /** Whether the label badge is drawn: zoom, emphasis, room on the route and overlaps decide. */
  readonly showLabel: boolean;
}

/** Elements whose own interaction wins over panning: the pan starts only on empty space. */
const NO_PAN =
  'button, a, input, select, textarea, [role="button"], [data-node], [data-handle], .edge-hit, .zoom-tools, .minimap';
/** Regions with more nodes open summarised, so a large unit never floods the map. */
const SUMMARY_THRESHOLD = 8;
/** Cards a summarised region shows before «+N». */
const SUMMARY_SIZE = 4;
/**
 * Below this zoom no relation label is drawn but the selected one's; between both, only focused,
 * informational and grouped ones.
 */
const LABELS_NONE_BELOW = 0.6;
/** From this zoom every line that is not dimmed may show its label, room and overlaps allowing. */
const LABELS_ALL_FROM = 0.95;

/**
 * Learning map canvas: a navigable world of regions (units, with biome icon and accent, three
 * views) holding compact node cards, and relations routed between card ports.
 *
 * Positions come from an injected {@link MAP_LAYOUT_ENGINE} (dagre by default) and relations from
 * the orthogonal edge router, so the map looks right without anyone arranging it. Prerequisites are
 * solid and heavier with a clear arrow, recommendations dashed, symmetric relations dotted without
 * arrow. Selecting a node brings its incoming and outgoing relations forward and dims the rest;
 * selecting a relation focuses only that relation and its two ends. Labels follow the zoom.
 *
 * Keyboard: cards and region controls are real buttons; arrow keys move between cards; `+`, `-`
 * and `0` zoom when the map has focus. In connect mode the first activation picks the source and
 * the second emits the connection; `Escape` cancels. Every relation is also reachable from the
 * inspector's connection list, and each card says in words whether it is on the selected path.
 *
 * TEMPORARY: the institutional `GenericCurriculumGraph` has no regions, typed or parallel edges or
 * node templates; replace this canvas once the UI kit provides them.
 */
@Component({
  selector: 'app-learning-map-canvas',
  providers: [RoadmapLayoutStore],
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericBadge,
    GenericDropdown,
    GenericIcon,
    GenericButtonStyle,
    TPipe,
    LearningMapEdgesComponent,
    LearningMapToolbarComponent,
    LearningMapMinimapComponent,
  ],
  templateUrl: './learning-map-canvas.component.html',
  styleUrls: [
    './learning-map-canvas.component.css',
    './learning-map-canvas.surface.css',
    './learning-map-canvas.popover.css',
  ],
})
export class LearningMapCanvasComponent {
  /** Translates the texts built here: announcements, card descriptions, grouped and bus labels. */
  private readonly i18n = inject(I18nPort);
  /**
   * Disconnects the viewport's resize observer and cancels a pending auto-pan frame when the
   * canvas goes away.
   */
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  /** Computes positions; a provided {@link MAP_LAYOUT_ENGINE} swaps dagre out, canvas untouched. */
  private readonly engine =
    inject(MAP_LAYOUT_ENGINE, { optional: true }) ?? new DagreLayoutEngine();

  /**
   * Every unit and subsection as a region, in display order, empty ones too. The page projects
   * them from the store with their theme and each card's rule in words (`canvasUnits`).
   */
  readonly units = input.required<readonly LearningMapUnit[]>();
  /** Manual placement is an editor-only visual preference, not a roadmap mutation. */
  readonly manualEditing = input(false);
  readonly manualLayoutKey = input('');
  readonly roadmapId = input('');
  private readonly layoutStore = inject(RoadmapLayoutStore);
  private readonly regionOffsets = this.layoutStore.regionOffsets;
  private readonly edgeRoutes = this.layoutStore.edgeRoutes;
  private edgeMove: {
    pointer: number;
    item: DrawnRelation;
    index: number;
    startX: number;
    startY: number;
    points: readonly Point[];
  } | null = null;
  protected readonly popover = signal<{
    kind: 'node' | 'section';
    id: string;
    unitId: string;
  } | null>(null);

  protected openPopover(kind: 'node' | 'section', id: string, unitId: string): void {
    this.popover.set({ kind, id, unitId });
    setTimeout(() =>
      this.viewport().nativeElement.querySelector<HTMLElement>('[data-map-popover]')?.focus(),
    );
  }

  protected closePopover(restore = false): void {
    const current = this.popover();
    this.popover.set(null);
    if (restore && current) this.focusEndpoint({ kind: current.kind, id: current.id });
  }

  protected popoverRect(): MapRect {
    const current = this.popover();
    return current?.kind === 'node'
      ? (this.layout().nodes.get(current.id) ?? this.regionRect(current.unitId))
      : this.regionRect(current?.id ?? '');
  }

  private regionMove: {
    pointer: number;
    id: string;
    startX: number;
    startY: number;
    offset: RegionOffset;
    moved: boolean;
    delta: RegionOffset;
    elements: HTMLElement[];
    ports: Map<number, SVGGElement>;
    pending: Map<
      string,
      {
        path: SVGPathElement;
        source: Point;
        target: Point;
        moveSource: boolean;
        moveTarget: boolean;
      }
    >;
    edges: Map<
      string,
      {
        paths: SVGPathElement[];
        source: Point;
        target: Point;
        moveSource: boolean;
        moveTarget: boolean;
        decorations: Element[];
      }
    >;
  } | null = null;
  private pendingRegionCommit: (() => void) | null = null;
  private regionCommitFrame: number | null = null;
  private regionCommitRendering = false;
  private regionDestroyed = false;
  private regionCommitTimer: ReturnType<typeof setTimeout> | null = null;
  readonly sectionMenus = input<ReadonlyMap<string, GenericMenuItem[]>>(new Map());
  readonly sectionAction = output<{ id: string; action: string }>();
  readonly nodeMenus = input<ReadonlyMap<string, GenericMenuItem[]>>(new Map());
  readonly nodeAction = output<{ id: string; action: string }>();
  readonly nodeShape = input<NodeShape>('card');
  readonly nodeShapeChange = output<NodeShape>();
  /** «Tarjetas | Círculos» of the bottom bar. */
  protected readonly shapeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'card', label: this.i18n.t('graphEditor.nodeShape.card') },
      { value: 'circle', label: this.i18n.t('graphEditor.nodeShape.circle') },
    ];
  });

  protected setShape(value: string): void {
    if (value === 'card' || value === 'circle') this.nodeShapeChange.emit(value);
  }
  /** Relations to draw, already filtered by the toolbar and translated by the page. */
  readonly relations = input<readonly LearningMapRelation[]>([]);
  /** Unit prerequisites from the section rules: they only order the regions, never drawn here. */
  readonly regionLinks = input<readonly LearningMapRegionLink[]>([]);
  /**
   * Selected node: its relations and their other ends come forward, the rest dims, and a
   * summarised region always keeps its card. The page passes `null` while a relation or a unit is
   * selected.
   */
  readonly batchSelectedKeys = input<readonly string[]>([]);
  readonly selectedId = input<string | null>(null);
  /** Retains the visible summary card while an edge or section inspector is open. */
  readonly layoutSelectedId = input<string | null | undefined>(undefined);
  /** Selected relation: only it and its two ends stay at full strength; its label always shows. */
  readonly selectedRelationKey = input<string | null>(null);
  /** Selected unit: its region is outlined and its name button pressed; nothing else dims. */
  readonly selectedUnitId = input<string | null>(null);
  /**
   * Clicks pick a source and then a target instead of selecting. Set by the page in «Relacionar»;
   * cards also show the handle a relation is dragged from.
   */
  readonly connectMode = input(false);
  /**
   * Whether a relation from one card to another could be created (any type): drag feedback only.
   * The page passes `isConnectable`; typing and validating happen after `connect`.
   */
  readonly canConnect = input<(from: string, to: string) => boolean>(() => true);
  /** Validate a prerequisite connection; reason must be localized by the caller. */
  readonly validateConnection = input<
    (source: LearningMapEndpoint, target: LearningMapEndpoint) => LearningMapConnectionValidation
  >(() => ({ allowed: true, reason: '' }));
  readonly connectRequested = output<LearningMapConnectionRequest>();
  readonly createRequested = output<LearningMapCreateRequest>();
  readonly moveRequested = output<{ nodeId: string; targetSectionId: string }>();
  readonly reorderRequested = output<{ nodeId: string; targetIndex: number }>();
  readonly validateMove = input<
    (nodeId: string, sectionId: string) => LearningMapConnectionValidation
  >(() => ({ allowed: true, reason: '' }));
  protected readonly nodeMove = signal<{
    nodeId: string;
    sectionId: string;
    pointerId: number;
    x: number;
    y: number;
    moved: boolean;
    targetSectionId: string | null;
    targetIndex: number;
    reason: string;
    valid: boolean;
  } | null>(null);
  // A press alone is not a visual drag; avoid invalidating every card until the threshold.
  protected readonly activeNodeMove = computed(() => {
    const move = this.nodeMove();
    return move?.moved ? move : null;
  });
  private nodeMoveElement: HTMLElement | null = null;
  private moveHitCache: { layout: LayoutResult; area: MapRect } | null = null;
  private readonly moveValidations = new Map<string, LearningMapConnectionValidation>();
  private suppressNodeClick = false;
  private longPress: {
    pointerId: number;
    x: number;
    y: number;
    timer: ReturnType<typeof setTimeout>;
  } | null = null;
  private readonly touches = new Map<number, { x: number; y: number }>();
  private pinch: { distance: number; camera: MapCamera; x: number; y: number } | null = null;
  readonly initiallyCollapsed = input<readonly string[]>([]);
  readonly collapseChanged = output<readonly string[]>();
  protected readonly keyboardSource = signal<LearningMapEndpoint | null>(null);
  protected readonly keyboardTarget = signal<LearningMapEndpoint | null>(null);
  /**
   * Relations waiting for confirmation, drawn dashed until saved: the pair being typed in the
   * picker and prerequisites that only exist in a rule draft.
   */
  readonly pendingLinks = input<readonly LearningMapPendingLink[]>([]);

  /** Id of a card activated outside connect mode (click, Enter or Space). */
  readonly selectNode = output<string>();
  /**
   * Key of the relation behind a clicked line (the first member for a group). A line that stands
   * for hidden ends expands their regions instead and emits nothing.
   */
  readonly selectRelation = output<string>();
  /** Route key of the edge whose handles are shown: group keys never match `selectedRelationKey`. */
  protected readonly editingEdge = signal<string | null>(null);
  readonly removeEdgeRequested = output<{
    ownerId: string;
    ownerKind: 'node' | 'section';
    leafId: string;
    leafKind: 'node' | 'section';
  }>();
  protected readonly focusedEdgeKey = signal<string | null>(null);
  protected readonly edgeConfirmation = signal<string | null>(null);
  /** Id of the unit whose name the teacher pressed in a region header. */
  readonly selectUnit = output<string>();
  /**
   * Legacy connection event retained for input compatibility; new prerequisite gestures emit
   * `connectRequested` instead and never open a relation-type picker.
   */
  readonly connect = output<LearningMapConnection>();
  /** «+ Agregar primer nodo» of an empty region, with that unit's id. */
  readonly addNode = output<string>();

  /**
   * The element the camera works in: pointer capture, the origin of hit-testing, the size for
   * fitting and clamping, and where keyboard navigation finds the cards.
   */
  private readonly viewport = viewChild.required<ElementRef<HTMLElement>>('viewport');

  /** Shared sizes in world pixels; the template reads the region header height. */
  protected readonly metrics = MAP_METRICS;
  /** Space between an arrow tip and its card; the paths here use {@link ARROW_GAP} directly. */
  protected readonly arrowGap = ARROW_GAP;

  /** Views the teacher chose; regions not listed use their default. Presentation only. */
  private readonly views = signal<ReadonlyMap<string, RegionView>>(new Map());
  protected readonly hoveredRelation = signal<string | null>(null);
  /**
   * Source picked by the first activation in connect mode; cleared by the second one, Escape or a
   * handle drag. Linked to `connectMode`: switching the mode resets it silently, so a source picked
   * before leaving «Relacionar» never completes a relation after coming back.
   */
  protected readonly connectFrom = linkedSignal<boolean, string | null>({
    source: this.connectMode,
    computation: () => null,
  });
  /** Text of the polite live region: view changes, picked source, drag start, cancellations. */
  protected readonly announcement = signal('');
  /** The camera over the world: the only thing that moves when the teacher navigates. */
  private readonly camera = signal<MapCamera>({ x: 0, y: 0, zoom: 1 });
  /** Scale of the world (`scale()` in the template). */
  protected readonly zoom = computed(() => this.camera().zoom);
  /** Screen offset of the world's origin in the viewport (`translate()` in the template). */
  protected readonly pan = computed(() => ({ x: this.camera().x, y: this.camera().y }));
  /** A pan is in progress: the viewport switches to the grabbing cursor. */
  protected readonly dragging = signal(false);
  /** Pointer that is centring the camera from the minimap; `null` when none is. */
  private minimapPointer: number | null = null;
  /** The relation drag in progress, or `null`: drives the preview line and the drop states. */
  protected readonly relationDrag = signal<RelationDragState | null>(null);
  /** Pending frame of the auto-pan loop, cancelled when the drag stops or the canvas goes away. */
  private autoPanFrame: number | null = null;
  /**
   * Last client position of the dragging pointer: auto-pan frames re-test it while the pointer
   * rests, and the drop uses it to anchor the picker.
   */
  private lastClient = { x: 0, y: 0 };
  /** Measured viewport size; zero until the first render, which every camera operation guards. */
  private readonly viewportSize = signal({ width: 0, height: 0 });
  /** The initial fit ran: later layout changes keep the teacher's view instead of reframing. */
  private fitted = false;
  /** Region to keep in view once the next layout lands. */
  private pendingReveal: string | null = null;
  /** Pan in progress: its pointer, its start (client pixels) and the camera offset at that time. */
  private drag: { pointer: number; x: number; y: number; panX: number; panY: number } | null = null;

  /** Latest high-frequency pointer samples, applied at most once per animation frame. */
  private pointerFrame: number | null = null;
  private pendingPointerMove: PointerEvent | null = null;
  private regionFrame: number | null = null;
  private pendingRegionMove: PointerEvent | null = null;
  private wheelFrame: number | null = null;
  private pendingWheel: {
    factor: number;
    x: number;
    y: number;
    clientX: number;
    clientY: number;
  }[] = [];

  /** Zoom as a whole percentage for the toolbar readout. */
  protected readonly zoomPercent = computed(() => Math.round(this.zoom() * 100));

  /** Region of every node (node id → unit id), to group relations whose end is not shown. */
  private readonly unitOfNode = computed(() => {
    const map = new Map<string, string>();
    for (const unit of this.units()) for (const node of unit.nodes) map.set(node.id, unit.id);
    return map;
  });

  /** Sections hidden by a collapsed ancestor are not laid out or exposed to hit testing. */
  protected readonly visibleUnits = computed(() => {
    const byId = new Map(this.units().map(unit => [unit.id, unit]));
    return this.units().filter(unit => {
      const seen = new Set<string>();
      let parent = unit.parentId;
      while (parent && !seen.has(parent)) {
        seen.add(parent);
        const ancestor = byId.get(parent);
        if (!ancestor) break;
        if (this.viewOf(ancestor) === 'collapsed') return false;
        parent = ancestor.parentId;
      }
      return true;
    });
  });

  /** Nodes of each region that its current view shows. */
  protected readonly visibleNodes = computed(
    () => {
      const map = new Map<string, readonly LearningMapNode[]>();
      const withPrerequisite = new Set(
        this.relations()
          .filter(relation => relation.kind === 'requires')
          .map(relation => relation.targetId),
      );
      const layoutSelection = this.layoutSelectedId();
      const selected = layoutSelection === undefined ? this.selectedId() : layoutSelection;
      for (const unit of this.units()) {
        const view = this.viewOf(unit);
        if (view === 'collapsed') {
          map.set(unit.id, []);
          continue;
        }
        if (view === 'expanded') {
          map.set(unit.id, unit.nodes);
          continue;
        }
        // Possible entry points (no prerequisite) and landmarks first, in display order; the
        // selected node always stays so the focus never points at a hidden card.
        const picked = new Set<string>();
        if (selected && unit.nodes.some(node => node.id === selected)) picked.add(selected);
        const preferred = unit.nodes.filter(
          node => node.landmark || !withPrerequisite.has(node.id),
        );
        for (const node of [...preferred, ...unit.nodes]) {
          if (picked.size >= SUMMARY_SIZE) break;
          picked.add(node.id);
        }
        map.set(
          unit.id,
          unit.nodes.filter(node => picked.has(node.id)),
        );
      }
      return map;
    },
    {
      // Selection only changes layout when it actually changes a summary's visible cards.
      equal: (previous, current) =>
        previous.size === current.size &&
        [...previous].every(([id, nodes]) => {
          const next = current.get(id);
          return (
            !!next &&
            nodes.length === next.length &&
            nodes.every((node, index) => node === next[index])
          );
        }),
    },
  );

  /**
   * One pipeline: inner layout of every region (from its full graph, showing the current view),
   * measured regions packed into the map, then relations routed on the reserved channels.
   */
  private readonly automaticLayout = computed<LayoutResult>(() => {
    const visible = this.visibleNodes();
    return this.engine.calculate({
      nodeShape: this.nodeShape(),
      regions: this.visibleUnits().map(unit => ({
        id: unit.id,
        parentId: unit.parentId,
        depth: unit.depth,
        nodeIds: unit.nodes.map(node => node.id),
        shownIds: (visible.get(unit.id) ?? []).map(node => node.id),
        // An empty region is never collapsed: it keeps room for «+ Agregar primer nodo».
        collapsed: this.viewOf(unit) === 'collapsed',
      })),
      edges: this.relations().map(relation => ({
        id: relation.key,
        source: relation.sourceId,
        target: relation.targetId,
        kind: relation.kind,
      })),
      regionLinks: this.regionLinks(),
      aspect: 1.6,
      labelWidth: this.labelWidth(),
    });
  });
  protected readonly layout = computed(() =>
    resolveMapCollisions(
      offsetMapRegions(this.automaticLayout(), this.regionOffsets()),
      new Set(this.regionOffsets().keys()),
    ),
  );

  private readonly spatial = computed(() => {
    const layout = this.layout();
    return {
      nodes: SpatialGrid.build(
        [...layout.nodes].map(([id, rect], order) => ({ ...rect, id, order })),
      ),
      regions: SpatialGrid.build(
        [...layout.regions].map(([id, rect], order) => ({ ...rect, id, order })),
      ),
    };
  });
  private readonly unitsById = computed(() => new Map(this.units().map(unit => [unit.id, unit])));

  private writeRegionOffset(id: string, offset: RegionOffset): void {
    const next = new Map(this.regionOffsets());
    next.delete(id);
    next.set(id, offset);
    this.layoutStore.setOffsets(next);
  }

  private writeEdgeRoutes(routes: ReadonlyMap<string, EdgeCustomRoute>): void {
    this.layoutStore.setRoutes(routes);
  }

  protected resetEdgeRoute(id: string): void {
    const routes = new Map(this.edgeRoutes());
    routes.delete(id);
    this.writeEdgeRoutes(routes);
  }

  protected resetRegionLayout(): void {
    void this.layoutStore.reset();
  }

  /** Converts a delta from the resolved frame back into a raw persisted offset. */
  private resolvedRegionOffset(
    id: string,
    offset: RegionOffset,
    delta: RegionOffset,
  ): RegionOffset {
    const rawRegions = offsetMapRegions(this.automaticLayout(), this.regionOffsets()).regions;
    const drawnRegions = this.layout().regions;
    const raw = rawRegions.get(id);
    const drawn = drawnRegions.get(id);
    if (!raw || !drawn) return { x: offset.x + delta.x, y: offset.y + delta.y };
    const parentRaw = raw.parentId ? rawRegions.get(raw.parentId) : undefined;
    const parentDrawn = raw.parentId ? drawnRegions.get(raw.parentId) : undefined;
    const parentX =
      parentRaw && parentDrawn
        ? (parentDrawn.columnX[0] ?? parentDrawn.x) - (parentRaw.columnX[0] ?? parentRaw.x)
        : 0;
    const parentY = parentRaw && parentDrawn ? parentDrawn.topLaneY - parentRaw.topLaneY : 0;
    return {
      x: offset.x + delta.x + (drawn.columnX[0] ?? drawn.x) - (raw.columnX[0] ?? raw.x) - parentX,
      y: offset.y + delta.y + drawn.topLaneY - raw.topLaneY - parentY,
    };
  }

  private moveRegionBy(id: string, offset: RegionOffset, dx: number, dy: number): void {
    const region = this.layout().regions.get(id);
    if (!region) return;
    const parent = region.parentId ? this.layout().regions.get(region.parentId) : undefined;
    const minimumX = parent ? parent.x + MAP_METRICS.regionPadding : 0;
    const minimumY = parent ? parent.y + MAP_METRICS.regionHeader : 0;
    const maxX = parent ? parent.x + parent.width - region.width : Number.POSITIVE_INFINITY;
    const maxY = parent ? parent.y + parent.height - region.height : Number.POSITIVE_INFINITY;
    const nextX = Math.max(minimumX, Math.min(maxX, region.x + dx));
    const nextY = Math.max(minimumY, Math.min(maxY, region.y + dy));
    const nextOffset = this.resolvedRegionOffset(id, offset, {
      x: nextX - region.x,
      y: nextY - region.y,
    });
    this.writeRegionOffset(id, nextOffset);
    this.announcement.set(
      this.i18n.t('graphEditor.canvas.sectionPosition', {
        name: this.units().find(unit => unit.id === id)?.name ?? id,
        x: Math.round(nextX),
        y: Math.round(nextY),
      }),
    );
  }

  protected selectRegionBackground(event: PointerEvent, id: string): void {
    if (event.target !== event.currentTarget || event.button !== 0) return;
    event.stopPropagation();
    this.startRegionMove(event, id);
  }

  protected startRegionHeaderMove(event: PointerEvent, id: string): void {
    if ((event.target as Element).closest('button:not(.region-name), generic-dropdown')) return;
    this.startRegionMove(event, id);
  }

  protected startRegionMove(event: PointerEvent, id: string): void {
    if (event.button !== 0) return;
    event.stopPropagation();
    this.flushPendingRegionCommit();
    if (this.regionCommitRendering) return;
    const handle = event.currentTarget as HTMLElement;
    handle.setPointerCapture?.(event.pointerId);
    this.regionMove = {
      pointer: event.pointerId,
      id,
      startX: event.clientX,
      startY: event.clientY,
      offset: this.regionOffsets().get(id) ?? { x: 0, y: 0 },
      moved: false,
      delta: { x: 0, y: 0 },
      elements: [],
      ports: new Map(),
      pending: new Map(),
      edges: new Map(),
    };
  }

  private prepareRegionPreview(drag: NonNullable<typeof this.regionMove>): void {
    const regions = this.layout().regions;
    const belongs = (id: string): boolean => {
      const seen = new Set<string>();
      for (
        let current: string | null | undefined = id;
        current && !seen.has(current);
        current = regions.get(current)?.parentId
      ) {
        if (current === drag.id) return true;
        seen.add(current);
      }
      return false;
    };
    const root = this.viewport().nativeElement;
    drag.elements = [...root.querySelectorAll<HTMLElement>('[data-region-id]')].filter(element =>
      belongs(element.dataset['regionId'] ?? ''),
    );
    const portOwners = [
      ...[...regions.keys()].map(id => belongs(id)),
      ...[...this.portNodes().keys()].map(id => belongs(this.unitOfNode().get(id) ?? '')),
    ];
    for (const element of root.querySelectorAll<SVGGElement>('[data-port-index]')) {
      const index = Number(element.getAttribute('data-port-index'));
      if (portOwners[index]) drag.ports.set(index, element);
    }
    const pendingElements = new Map(
      [...root.querySelectorAll<SVGPathElement>('[data-pending-key]')].map(element => [
        element.getAttribute('data-pending-key'),
        element,
      ]),
    );
    for (const link of this.pendingLinks()) {
      const key = `${link.from}->${link.to}`;
      const path = pendingElements.get(key);
      const source = this.layout().nodes.get(link.from);
      const target = this.layout().nodes.get(link.to);
      const moveSource = belongs(this.unitOfNode().get(link.from) ?? '');
      const moveTarget = belongs(this.unitOfNode().get(link.to) ?? '');
      if (!path || !source || !target || (!moveSource && !moveTarget)) continue;
      drag.pending.set(key, {
        path,
        source: { x: source.x + source.width, y: source.y + source.height / 2 },
        target: { x: target.x - ARROW_GAP, y: target.y + target.height / 2 },
        moveSource,
        moveTarget,
      });
    }
    const groups = new Map(
      [...root.querySelectorAll<SVGGElement>('[data-edge-group]')].map(element => [
        element.getAttribute('data-edge-group'),
        element,
      ]),
    );
    const decorations = new Map<string, Element[]>();
    for (const element of root.querySelectorAll('[data-edge-decoration]')) {
      const key = element.getAttribute('data-edge-decoration') ?? '';
      decorations.set(key, [...(decorations.get(key) ?? []), element]);
    }
    const drawn = new Map(this.drawn().map(item => [item.relation.key, item]));
    const nodeUnits = this.unitOfNode();
    for (const [key, group] of this.routed().ordered) {
      const moved = (endpoint: string): boolean =>
        belongs(
          endpoint.startsWith('region:') ? endpoint.slice(7) : (nodeUnits.get(endpoint) ?? ''),
        );
      const moveSource = moved(group.source);
      const moveTarget = moved(group.target);
      const item = drawn.get(key);
      const element = groups.get(key);
      const source = item?.route.points[0];
      const target = item?.route.points.at(-1);
      if ((!moveSource && !moveTarget) || !element || !source || !target) continue;
      const hidden = [
        ...(decorations.get(key) ?? []),
        ...element.querySelectorAll('.route-handle, .port-dot'),
      ];
      for (const decoration of hidden)
        (decoration as HTMLElement | SVGElement).style.visibility = 'hidden';
      drag.edges.set(key, {
        paths: [
          ...element.querySelectorAll<SVGPathElement>(
            'path.edge, path.edge-underlay, path.edge-hit',
          ),
        ],
        source,
        target,
        moveSource,
        moveTarget,
        decorations: hidden,
      });
    }
    // The CSS transform transition would lag the section behind its ports and edges.
    for (const element of drag.elements) {
      element.style.willChange = 'transform';
      element.style.transition = 'none';
    }
  }

  private paintRegionPreview(drag: NonNullable<typeof this.regionMove>): void {
    const { x, y } = drag.delta;
    for (const element of drag.elements) element.style.transform = `translate(${x}px, ${y}px)`;
    for (const port of drag.ports.values()) port.setAttribute('transform', `translate(${x} ${y})`);
    const paint = (edge: {
      source: Point;
      target: Point;
      moveSource: boolean;
      moveTarget: boolean;
    }): string => {
      const sx = edge.source.x + (edge.moveSource ? x : 0);
      const sy = edge.source.y + (edge.moveSource ? y : 0);
      const tx = edge.target.x + (edge.moveTarget ? x : 0);
      const ty = edge.target.y + (edge.moveTarget ? y : 0);
      return `M ${sx} ${sy} C ${(sx + tx) / 2} ${sy}, ${(sx + tx) / 2} ${ty}, ${tx} ${ty}`;
    };
    for (const edge of drag.edges.values()) {
      const d = paint(edge);
      for (const path of edge.paths) path.setAttribute('d', d);
    }
    for (const item of drag.pending.values()) item.path.setAttribute('d', paint(item));
  }

  private clearRegionPreview(
    drag: NonNullable<typeof this.regionMove>,
    restorePaths: boolean,
  ): void {
    for (const element of drag.elements) {
      element.style.transform = '';
      element.style.willChange = '';
    }
    // Flush the reset before restoring the transition so the section does not animate back.
    void this.viewport().nativeElement.offsetWidth;
    for (const element of drag.elements) element.style.transition = '';
    for (const port of drag.ports.values()) port.removeAttribute('transform');
    const pending = restorePaths
      ? new Map(this.pendingPaths().map(item => [item.key, item.d]))
      : null;
    for (const [key, item] of drag.pending) {
      if (pending?.has(key)) item.path.setAttribute('d', pending.get(key)!);
    }
    const drawn = restorePaths
      ? new Map(this.drawn().map(item => [item.relation.key, item.route.d]))
      : null;
    for (const [key, edge] of drag.edges) {
      if (drawn?.has(key)) for (const path of edge.paths) path.setAttribute('d', drawn.get(key)!);
      for (const decoration of edge.decorations)
        (decoration as HTMLElement | SVGElement).style.visibility = '';
    }
  }

  protected continueRegionMove(event: PointerEvent): void {
    const drag = this.regionMove;
    if (drag?.pointer !== event.pointerId) return;
    event.stopPropagation();
    if (!this.manualEditing()) return;
    if (!drag.moved && Math.hypot(event.clientX - drag.startX, event.clientY - drag.startY) >= 4)
      drag.moved = true;
    if (typeof requestAnimationFrame === 'undefined') {
      this.applyRegionMove(event);
      return;
    }
    this.pendingRegionMove = event;
    this.regionFrame ??= requestAnimationFrame(() => {
      this.regionFrame = null;
      const pending = this.pendingRegionMove;
      this.pendingRegionMove = null;
      if (pending) this.applyRegionMove(pending);
    });
  }

  private applyRegionMove(event: PointerEvent): void {
    const drag = this.regionMove;
    if (drag?.pointer !== event.pointerId || !this.manualEditing()) return;
    if (!drag.moved && Math.hypot(event.clientX - drag.startX, event.clientY - drag.startY) < 4)
      return;
    if (!drag.elements.length) this.prepareRegionPreview(drag);
    drag.moved = true;
    this.closePopover();
    const region = this.layout().regions.get(drag.id);
    if (!region) return;
    const parent = region.parentId ? this.layout().regions.get(region.parentId) : undefined;
    const dx = (event.clientX - drag.startX) / this.zoom();
    const dy = (event.clientY - drag.startY) / this.zoom();
    const x = Math.max(
      parent ? parent.x + MAP_METRICS.regionPadding : 0,
      Math.min(parent ? parent.x + parent.width - region.width : Infinity, region.x + dx),
    );
    const y = Math.max(
      parent ? parent.y + MAP_METRICS.regionHeader : 0,
      Math.min(parent ? parent.y + parent.height - region.height : Infinity, region.y + dy),
    );
    drag.delta = { x: x - region.x, y: y - region.y };
    this.paintRegionPreview(drag);
    this.announcement.set(
      this.i18n.t('graphEditor.canvas.sectionPosition', {
        name: this.units().find(unit => unit.id === drag.id)?.name ?? drag.id,
        x: Math.round(x),
        y: Math.round(y),
      }),
    );
  }

  protected finishRegionMove(event: PointerEvent): void {
    if (this.regionMove?.pointer !== event.pointerId) return;
    event.stopPropagation();
    if (event.type === 'pointercancel') {
      if (this.regionFrame !== null) cancelAnimationFrame(this.regionFrame);
      this.regionFrame = null;
      this.pendingRegionMove = null;
      this.clearRegionPreview(this.regionMove, true);
      this.regionMove = null;
      return;
    }
    this.commitRegionMove();
  }

  private commitRegionMove(activate = true): void {
    this.flushRegionMove();
    const drag = this.regionMove;
    if (!drag) return;
    this.regionMove = null;
    if (!drag.moved) {
      if (activate) this.activateSection(drag.id);
    } else {
      for (const element of drag.elements) element.style.willChange = '';
      const commit = (): void => {
        this.pendingRegionCommit = null;
        this.writeRegionOffset(
          drag.id,
          this.resolvedRegionOffset(drag.id, drag.offset, drag.delta),
        );
        if (this.regionDestroyed) {
          this.clearRegionPreview(drag, false);
        } else {
          this.regionCommitRendering = true;
          afterNextRender(
            () => {
              this.clearRegionPreview(drag, true);
              this.regionCommitRendering = false;
            },
            { injector: this.injector },
          );
        }
      };
      this.pendingRegionCommit = commit;
      if (!activate || typeof requestAnimationFrame === 'undefined')
        this.flushPendingRegionCommit();
      else
        this.regionCommitFrame = requestAnimationFrame(() => {
          this.regionCommitFrame = null;
          this.regionCommitTimer = setTimeout(() => this.flushPendingRegionCommit(), 0);
        });
    }
  }

  private flushPendingRegionCommit(): void {
    if (this.regionCommitFrame !== null) cancelAnimationFrame(this.regionCommitFrame);
    if (this.regionCommitTimer !== null) clearTimeout(this.regionCommitTimer);
    this.regionCommitFrame = null;
    this.regionCommitTimer = null;
    this.pendingRegionCommit?.();
  }

  private flushRegionMove(): void {
    if (this.regionFrame !== null) cancelAnimationFrame(this.regionFrame);
    this.regionFrame = null;
    const pending = this.pendingRegionMove;
    this.pendingRegionMove = null;
    if (pending) this.applyRegionMove(pending);
  }

  protected moveRegionWithKey(event: KeyboardEvent, id: string): void {
    if (!this.manualEditing()) return;
    const step = event.shiftKey ? 40 : 10;
    const delta =
      event.key === 'ArrowLeft'
        ? [-step, 0]
        : event.key === 'ArrowRight'
          ? [step, 0]
          : event.key === 'ArrowUp'
            ? [0, -step]
            : event.key === 'ArrowDown'
              ? [0, step]
              : null;
    if (!delta) return;
    event.preventDefault();
    event.stopPropagation();
    this.moveRegionBy(id, this.regionOffsets().get(id) ?? { x: 0, y: 0 }, delta[0], delta[1]);
  }

  protected startEdgeMove(event: PointerEvent, item: DrawnRelation, index: number): void {
    if (!this.manualEditing() || event.button !== 0) return;
    event.preventDefault();
    event.stopPropagation();
    const handle = event.currentTarget as SVGElement;
    handle.focus();
    handle.setPointerCapture?.(event.pointerId);
    this.edgeMove = {
      pointer: event.pointerId,
      item,
      index,
      startX: event.clientX,
      startY: event.clientY,
      points: item.route.points,
    };
  }

  protected continueEdgeMove(event: PointerEvent): void {
    const drag = this.edgeMove;
    if (drag?.pointer !== event.pointerId) return;
    event.stopPropagation();
    const dx = (event.clientX - drag.startX) / this.zoom();
    const dy = (event.clientY - drag.startY) / this.zoom();
    if (drag.index < 0) {
      const endpoint =
        drag.index === -1 ? drag.item.routeInput.source : drag.item.routeInput.target;
      const original = drag.index === -1 ? drag.points[0] : drag.points[drag.points.length - 1];
      this.moveEdgeEndpoint(
        drag.item,
        drag.index === -1,
        nearestEdgeAnchor(endpoint, { x: original.x + dx, y: original.y + dy }),
      );
    } else this.moveEdgeSegment(drag.item, drag.index, dx, dy, drag.points);
  }

  protected finishEdgeMove(event: PointerEvent): void {
    if (this.edgeMove?.pointer === event.pointerId) {
      event.stopPropagation();
      this.edgeMove = null;
    }
  }

  protected moveEdgeWithKey(event: KeyboardEvent, item: DrawnRelation, index: number): void {
    const delta =
      event.key === 'ArrowLeft'
        ? [-8, 0]
        : event.key === 'ArrowRight'
          ? [8, 0]
          : event.key === 'ArrowUp'
            ? [0, -8]
            : event.key === 'ArrowDown'
              ? [0, 8]
              : null;
    if (!delta) return;
    event.preventDefault();
    event.stopPropagation();
    if (index >= 0) this.moveEdgeSegment(item, index, delta[0], delta[1], item.route.points);
    else {
      const rect = index === -1 ? item.routeInput.source : item.routeInput.target;
      const point =
        index === -1 ? item.route.points[0] : item.route.points[item.route.points.length - 1];
      this.moveEdgeEndpoint(
        item,
        index === -1,
        nearestEdgeAnchor(rect, {
          x: point.x + delta[0],
          y: point.y + delta[1],
        }),
      );
    }
  }

  private saveEdgeCandidate(item: DrawnRelation, custom: EdgeCustomRoute): boolean {
    const candidate = custom;
    const routes = new Map(this.edgeRoutes());
    routes.set(item.relation.key, candidate);
    this.writeEdgeRoutes(routes);
    return true;
  }

  private moveEdgeSegment(
    item: DrawnRelation,
    index: number,
    dx: number,
    dy: number,
    original: readonly Point[],
  ): void {
    const a = original[index],
      b = original[index + 1];
    if (!a || !b) return;
    const horizontal = a.y === b.y;
    const shift = horizontal ? dy : dx;
    if (!shift) return;
    const shifted = (p: Point): Point =>
      horizontal ? { x: p.x, y: p.y + shift } : { x: p.x + shift, y: p.y };
    const points = original.map(p => ({ ...p }));
    // Preserve the endpoint's outward run before moving the first or last segment.
    if (index === 0) {
      const distance = horizontal ? b.x - a.x : b.y - a.y;
      const stub = horizontal
        ? { x: a.x + distance / 3, y: a.y }
        : { x: a.x, y: a.y + distance / 3 };
      points.splice(1, 0, stub, shifted(stub));
    } else points[index] = shifted(a);
    const endIndex = index + 1 + (index === 0 ? 2 : 0);
    if (index === original.length - 2) {
      const distance = horizontal ? a.x - b.x : a.y - b.y;
      const stub = horizontal
        ? { x: b.x + distance / 3, y: b.y }
        : { x: b.x, y: b.y + distance / 3 };
      points.splice(endIndex, 0, shifted(stub), stub);
    } else points[endIndex] = shifted(b);
    const previous = this.edgeRoutes().get(item.relation.key);
    const custom: EdgeCustomRoute = {
      sourceAnchor:
        previous?.sourceAnchor ?? nearestEdgeAnchor(item.routeInput.source, original[0]),
      targetAnchor:
        previous?.targetAnchor ??
        nearestEdgeAnchor(item.routeInput.target, original[original.length - 1]),
      waypoints: points.slice(1, -1),
    };
    this.saveEdgeCandidate(item, custom);
  }

  private moveEdgeEndpoint(item: DrawnRelation, source: boolean, anchor: EdgeAnchor): void {
    const previous = this.edgeRoutes().get(item.relation.key);
    this.saveEdgeCandidate(item, {
      sourceAnchor: source
        ? anchor
        : (previous?.sourceAnchor ??
          nearestEdgeAnchor(item.routeInput.source, item.route.points[0])),
      targetAnchor: source
        ? (previous?.targetAnchor ??
          nearestEdgeAnchor(
            item.routeInput.target,
            item.route.points[item.route.points.length - 1],
          ))
        : anchor,
      waypoints: previous?.waypoints ?? item.route.points.slice(1, -1),
    });
  }

  /** What the selection brings forward: nodes and relations at full strength. */
  private readonly focus = computed<{
    nodes: ReadonlySet<string>;
    relations: ReadonlySet<string>;
  } | null>(() => {
    const relationKey = this.hoveredRelation() ?? this.selectedRelationKey();
    if (relationKey) {
      const relation = this.relations().find(candidate => candidate.key === relationKey);
      return relation
        ? {
            nodes: new Set([relation.sourceId, relation.targetId]),
            relations: new Set([relation.key]),
          }
        : null;
    }
    const selected = this.selectedId();
    if (!selected) return null;
    const touching = this.relations().filter(
      relation => relation.sourceId === selected || relation.targetId === selected,
    );
    return {
      nodes: new Set([selected, ...touching.flatMap(r => [r.sourceId, r.targetId])]),
      relations: new Set(touching.map(relation => relation.key)),
    };
  });

  /**
   * Relations to draw. A relation whose end is hidden by its region's view is grouped with the
   * others between the same two ends (a card or a region), so a summarised map shows «4 relaciones»
   * instead of a tangle; choosing that line expands the regions involved.
   */
  private readonly portNodes = computed(
    () =>
      new Map(
        [...this.layout().nodes].map(([id, rect]) => [
          id,
          this.nodeShape() === 'circle'
            ? { x: rect.x + (rect.width - 58) / 2, y: rect.y + 4, width: 58, height: 58 }
            : rect,
        ]),
      ),
  );

  protected readonly ports = computed<MapRect[]>(() => [
    ...this.layout().regions.values(),
    ...this.portNodes().values(),
  ]);

  /** Routing only depends on which label-visibility band contains the current zoom. */
  private readonly labelZoom = computed(() => {
    const zoom = this.zoom();
    return zoom >= LABELS_ALL_FROM
      ? LABELS_ALL_FROM
      : zoom >= LABELS_NONE_BELOW
        ? LABELS_NONE_BELOW
        : 0;
  });

  // Routing is independent of selection, hover and zoom. Keep its expensive obstacle search
  // cached while the presentation layer updates emphasis and labels.
  private readonly routed = computed(() => {
    const layout = this.layout();
    const units = this.unitOfNode();
    const groups = new Map<
      string,
      {
        relations: LearningMapRelation[];
        source: string;
        target: string;
        sourceRegion: string;
        targetRegion: string;
      }
    >();
    const byId = new Map(this.units().map(unit => [unit.id, unit]));
    const visibleRegion = (id: string): string => {
      let current = byId.get(id);
      let visible = id;
      const seen = new Set<string>();
      while (current?.parentId && !seen.has(current.parentId)) {
        seen.add(current.parentId);
        const parent = byId.get(current.parentId);
        if (!parent) break;
        if (this.viewOf(parent) === 'collapsed') visible = parent.id;
        current = parent;
      }
      return visible;
    };
    for (const relation of this.relations().filter(item => item.kind === 'requires')) {
      const sourceOriginal =
        relation.sourceKind === 'section'
          ? byId.has(relation.sourceId)
            ? relation.sourceId
            : undefined
          : relation.sourceKind === 'node'
            ? units.get(relation.sourceId)
            : (units.get(relation.sourceId) ??
              (byId.has(relation.sourceId) ? relation.sourceId : undefined));
      const targetOriginal =
        relation.targetKind === 'section'
          ? byId.has(relation.targetId)
            ? relation.targetId
            : undefined
          : relation.targetKind === 'node'
            ? units.get(relation.targetId)
            : (units.get(relation.targetId) ??
              (byId.has(relation.targetId) ? relation.targetId : undefined));
      if (!sourceOriginal || !targetOriginal) continue;
      const sourceRegion = visibleRegion(sourceOriginal);
      const targetRegion = visibleRegion(targetOriginal);
      const sourceShown =
        relation.sourceKind !== 'section' &&
        sourceRegion === sourceOriginal &&
        layout.nodes.has(relation.sourceId);
      const targetShown =
        relation.targetKind !== 'section' &&
        targetRegion === targetOriginal &&
        layout.nodes.has(relation.targetId);
      const source = sourceShown ? relation.sourceId : `region:${sourceRegion}`;
      const target = targetShown ? relation.targetId : `region:${targetRegion}`;
      if (source === target) continue;
      const key =
        sourceShown && targetShown ? relation.key : `${source}->${target}:${relation.kind}`;
      const group = groups.get(key) ?? {
        relations: [],
        source,
        target,
        sourceRegion,
        targetRegion,
      };
      group.relations.push(relation);
      groups.set(key, group);
    }
    const ordered = [...groups.entries()];
    const rectOf = (id: string): MapRect | undefined =>
      id.startsWith('region:') ? layout.regions.get(id.slice(7)) : this.portNodes().get(id);
    const ancestorChain = (id: string): string[] => {
      const result: string[] = [];
      let current = byId.get(id);
      while (current && !result.includes(current.id)) {
        result.push(current.id);
        current = current.parentId ? byId.get(current.parentId) : undefined;
      }
      return result;
    };
    const routeInputs = ordered.flatMap(([key, group]) => {
      const source = rectOf(group.source);
      const target = rectOf(group.target);
      if (!source || !target) return [];
      const common = ancestorChain(group.sourceRegion).find(id =>
        ancestorChain(group.targetRegion).includes(id),
      );
      const frame = (common ? layout.regions.get(common) : undefined) ?? {
        x: 0,
        y: 0,
        width: layout.width,
        height: layout.height,
      };
      const obstacles: MapRect[] = [...layout.nodes].flatMap(([id, rect]) =>
        id === group.source || id === group.target ? [] : [rect],
      );
      const sourceAncestors = new Set(ancestorChain(group.sourceRegion));
      const targetAncestors = new Set(ancestorChain(group.targetRegion));
      for (const [id, region] of layout.regions) {
        if (!sourceAncestors.has(id) && !targetAncestors.has(id)) {
          obstacles.push(region);
        } else if (region !== source && region !== target) {
          obstacles.push({
            ...region,
            height: Math.min(region.height, MAP_METRICS.regionHeader),
          });
        }
      }
      return [
        {
          id: key,
          source,
          target,
          frame,
          obstacles,
          crossesRegions: group.sourceRegion !== group.targetRegion,
        },
      ];
    });
    // Reserve the provisional label boxes when routing other edges; an edge never blocks itself.
    const initial = routeBoundedEdges(routeInputs);
    const labels = initial.flatMap(route => {
      const group = groups.get(route.id);
      if (!group) return [];
      const width = labelWidthOf(group.relations[0].label);
      return route.labelRoom >= width + 8
        ? [
            {
              id: route.id,
              box: { x: route.label.x - width / 2, y: route.label.y - 9, width, height: 18 },
            },
          ]
        : [];
    });
    const routes = new Map(
      routeBoundedEdges(
        routeInputs.map(edge => ({
          ...edge,
          obstacles: [
            ...edge.obstacles,
            ...labels.filter(label => label.id !== edge.id).map(label => label.box),
          ],
        })),
      ).map(route => [route.id, route]),
    );
    for (const route of initial) {
      if (!routes.has(route.id)) routes.set(route.id, route);
    }
    const inputsById = new Map(routeInputs.map(input => [input.id, input]));
    return { ordered, routes, inputsById };
  });

  protected readonly drawn = computed<DrawnRelation[]>(() => {
    const { ordered, routes, inputsById } = this.routed();
    const focus = this.focus();
    const zoom = this.labelZoom();
    const placed = SpatialGrid.build<MapRect>([], 176);
    const labelledBuses = new Set<string>();
    const selectedRelation = this.selectedRelationKey();
    // Bus members are drawn first so the shared run is labelled once, by its first member.
    return ordered.flatMap(([key, group]) => {
      const automaticRoute = routes.get(key);
      if (!automaticRoute) return [];
      const input = inputsById.get(key);
      if (!input) return [];
      const custom =
        group.relations.length === 1 && !(automaticRoute.bundle && automaticRoute.bundleSize > 1)
          ? this.edgeRoutes().get(key)
          : undefined;
      const route = custom
        ? (buildCustomEdgeRoute(input, automaticRoute, custom) ?? automaticRoute)
        : automaticRoute;
      const first = group.relations[0];
      const members = group.relations.map(relation => relation.key);
      const count = members.length;
      const busKind = first.kind === 'requires' ? 'requires' : 'info';
      const text =
        route.bundle && route.bundleSize > 1
          ? this.i18n.t(`graphEditor.canvas.bus.${busKind}`, { n: route.bundleSize })
          : count > 1
            ? this.i18n.t('graphEditor.canvas.grouped', { n: count })
            : first.label;
      const relation: LearningMapRelation = {
        ...first,
        key,
        label: text,
        sentence: count > 1 ? text : first.sentence,
      };
      const emphasis: Emphasis =
        focus === null
          ? 'normal'
          : members.some(member => focus.relations.has(member))
            ? 'focus'
            : 'dim';
      const hiddenRegions = [
        ...new Set([
          ...(group.source.startsWith('region:') ? [group.sourceRegion] : []),
          ...(group.target.startsWith('region:') ? [group.targetRegion] : []),
        ]),
      ];
      // The selected relation always says what it is, whatever the zoom or the room.
      const forced = selectedRelation !== null && members.includes(selectedRelation);
      const secondOnBus = route.bundle !== null && labelledBuses.has(route.bundle);
      const wanted =
        forced ||
        (!secondOnBus &&
          (zoom >= LABELS_ALL_FROM
            ? emphasis !== 'dim'
            : zoom >= LABELS_NONE_BELOW &&
              (emphasis === 'focus' || relation.kind === 'info' || count > 1)));
      let showLabel = false;
      // A label needs room on its run and must not cover one placed before; the selected one wins.
      if (wanted && (!secondOnBus || forced)) {
        const width = labelWidthOf(relation.label);
        const fits = route.labelRoom >= width + 8;
        const box = { x: route.label.x - width / 2, y: route.label.y - 9, width, height: 18 };
        const overlaps = placed
          .queryRect(box)
          .some(
            other =>
              box.x < other.x + other.width &&
              other.x < box.x + box.width &&
              box.y < other.y + other.height &&
              other.y < box.y + box.height,
          );
        if (forced || (fits && !overlaps)) {
          placed.insert(box);
          showLabel = true;
          if (route.bundle) labelledBuses.add(route.bundle);
        }
      }
      return [{ relation, members, hiddenRegions, route, routeInput: input, emphasis, showLabel }];
    });
  });

  /** Widest label the map may show, so the layout leaves room for it between columns. */
  private readonly labelWidth = computed(() => {
    const relations = this.relations();
    const fanIn = new Map<string, number>();
    for (const relation of relations) {
      if (relation.kind === 'requires') {
        fanIn.set(relation.targetId, (fanIn.get(relation.targetId) ?? 0) + 1);
      }
    }
    // The busiest target gets a bus label («N requisitos»), which may outgrow every own label.
    const busy = Math.max(0, ...fanIn.values());
    const texts = relations.map(relation => relation.label);
    if (busy > 1) texts.push(this.i18n.t('graphEditor.canvas.bus.requires', { n: busy }));
    return Math.max(0, ...texts.map(labelWidthOf));
  });

  /** The viewport's rectangle in world coordinates, for the minimap. */
  protected readonly visibleArea = computed(() => visibleWorld(this.camera(), this.viewportSize()));

  /** The minimap shows the regions with some world around them, and the viewport inside it. */
  protected readonly minimapBox = computed(() => {
    const content = this.layout().content;
    const view = this.visibleArea();
    const margin = 120;
    // The box also spans the viewport, so its rectangle never falls outside the minimap.
    const x = Math.min(content.x - margin, view.x);
    const y = Math.min(content.y - margin, view.y);
    const right = Math.max(content.x + content.width + margin, view.x + view.width);
    const bottom = Math.max(content.y + content.height + margin, view.y + view.height);
    return x + ' ' + y + ' ' + (right - x) + ' ' + (bottom - y);
  });

  /**
   * Measures the viewport after the first render and on every resize, frames the whole map once
   * both the layout and the viewport have a size, and keeps a region in view after a view change
   * reflows the map.
   */
  constructor() {
    effect(() => {
      const id = this.roadmapId();
      const key = this.manualLayoutKey();
      const canWrite = this.manualEditing();
      const identities = new Map<string, LayoutEdgeIdentity>();
      for (const relation of this.relations()) {
        const separator = relation.key.indexOf(':');
        if (separator < 0) continue;
        const kind = relation.key.slice(0, separator);
        identities.set(relation.key, {
          key: relation.key,
          kind,
          sourceType: relation.sourceKind ?? 'node',
          sourceId: relation.sourceId,
          targetType: relation.targetKind ?? 'node',
          targetId: relation.targetId,
          relationId: kind === 'REQUIRES' ? null : relation.key.slice(separator + 1),
        });
      }
      untracked(() => this.layoutStore.configure(id, key, canWrite, identities));
    });
    effect(() => {
      const geometries = new Map<string, EdgeGeometry>();
      for (const item of this.drawn()) {
        if (item.members.length !== 1) continue;
        geometries.set(item.relation.key, {
          points: item.route.points,
          source: item.routeInput.source,
          target: item.routeInput.target,
        });
      }
      untracked(() => this.layoutStore.setGeometries(geometries));
    });
    // Without ResizeObserver (some test environments) the size comes only from the first render.
    const observer =
      typeof ResizeObserver === 'undefined'
        ? null
        : new ResizeObserver(entries => {
            const rect = entries[0]?.contentRect;
            if (rect) this.resizeViewport(rect.width, rect.height);
          });
    afterNextRender(() => {
      const element = this.viewport().nativeElement;
      this.resizeViewport(element.clientWidth, element.clientHeight);
      observer?.observe(element);
    });
    const flushDrag = (): void => {
      this.commitRegionMove(false);
      this.flushPendingRegionCommit();
    };
    this.layoutStore.setBeforeDestroy(flushDrag);
    const onPageHide = flushDrag;
    if (typeof window !== 'undefined') window.addEventListener('pagehide', onPageHide);
    this.destroyRef.onDestroy(() => {
      if (typeof window !== 'undefined') window.removeEventListener('pagehide', onPageHide);
      this.regionDestroyed = true;
      flushDrag();
      this.layoutStore.setBeforeDestroy(null);
      if (this.wheelFrame !== null) cancelAnimationFrame(this.wheelFrame);
      this.clearLongPress();
      observer?.disconnect();
      // A drag still in progress would otherwise keep re-arming frames on a destroyed view.
      this.cancelAutoPan();
      if (this.pointerFrame !== null) cancelAnimationFrame(this.pointerFrame);
      if (this.regionFrame !== null) cancelAnimationFrame(this.regionFrame);
    });
    // First layout with a known viewport: frame the whole map once; later changes keep the view.
    effect(() => {
      const layout = this.layout();
      const size = this.viewportSize();
      // Only once the viewport has a real size: fitting into a zero-height box picks the minimum zoom.
      if (
        this.fitted ||
        size.width <= 0 ||
        size.height <= 0 ||
        layout.content.width <= 0 ||
        layout.content.height <= 0
      )
        return;
      this.fitted = true;
      untracked(() => this.fit());
    });
    // A view change reflows the map: reveal the region against the new layout, not the old one.
    effect(() => {
      this.layout();
      const unitId = this.pendingReveal;
      if (!unitId) return;
      this.pendingReveal = null;
      untracked(() => this.revealRegion(unitId));
    });
  }

  /**
   * The region's current view: the teacher's choice, else summary above {@link SUMMARY_THRESHOLD}
   * nodes and expanded otherwise.
   */
  protected viewOf(unit: LearningMapUnit): RegionView {
    // Sections are always open: a stored or initial 'collapsed' view is ignored.
    const view = this.views().get(unit.id);
    return view && view !== 'collapsed' ? view : 'expanded';
  }

  protected isEmptyRegion(unit: LearningMapUnit): boolean {
    return unit.nodes.length === 0 && !this.units().some(child => child.parentId === unit.id);
  }

  private readonly activeEdgeEndpoints = computed(() => {
    const key = this.hoveredRelation() ?? this.selectedRelationKey();
    const relation = this.relations().find(item => item.key === key);
    return relation ? new Set([relation.sourceId, relation.targetId]) : new Set<string>();
  });

  protected isEdgeEndpoint(id: string): boolean {
    return this.activeEdgeEndpoints().has(id);
  }

  /** The region's rectangle in world pixels; an empty one while the layout does not know it. */
  protected regionRect(unitId: string): MapRect {
    return this.layout().regions.get(unitId) ?? { x: 0, y: 0, width: 0, height: 0 };
  }

  /**
   * Card position relative to its region, since cards are placed inside the region's section;
   * empty when the card is not laid out.
   */
  protected cardRect(unitId: string, nodeId: string): MapRect {
    const region = this.regionRect(unitId);
    const node = this.layout().nodes.get(nodeId);
    return node
      ? {
          x:
            node.x -
            region.x -
            ((this.visibleUnits().find(unit => unit.id === unitId)?.depth ?? 0) > 0 ? 3 : 1),
          y:
            node.y -
            region.y -
            ((this.visibleUnits().find(unit => unit.id === unitId)?.depth ?? 0) > 0 ? 1 : 3),
          width: node.width,
          height: node.height,
        }
      : { x: 0, y: 0, width: 0, height: 0 };
  }

  /** Cards the region's current view leaves out: the N of «+N más». */
  protected hiddenCount(unit: LearningMapUnit): number {
    return unit.nodes.length - (this.visibleNodes().get(unit.id)?.length ?? 0);
  }

  /**
   * Applies a view chosen in the region header («+N más», the collapse toggle) and
   * announces it. Presentation only: nothing is saved.
   */
  protected setView(unit: LearningMapUnit, view: RegionView): void {
    const next = new Map(this.views());
    next.set(unit.id, view);
    this.views.set(next);
    this.collapseChanged.emit(
      this.units()
        .filter(item => this.viewOf(item) === 'collapsed')
        .map(item => item.id),
    );
    // The map reflows; keep the region the teacher just changed in view.
    this.pendingReveal = unit.id;
    this.announcement.set(
      this.i18n.t(`graphEditor.canvas.view.${view}Announce`, { unit: unit.name }),
    );
  }

  /** Collapse toggle of the header: collapsed ↔ the region's default open view. */
  protected toggleCollapsed(unit: LearningMapUnit): void {
    if (this.viewOf(unit) !== 'collapsed') {
      this.setView(unit, 'collapsed');
      return;
    }
    this.setView(unit, unit.nodes.length > SUMMARY_THRESHOLD ? 'summary' : 'expanded');
  }

  /** How the current selection weighs a card (`data-emphasis`); `normal` with nothing selected. */
  protected nodeEmphasis(nodeId: string): Emphasis {
    const focus = this.focus();
    if (focus === null) return 'normal';
    return focus.nodes.has(nodeId) ? 'focus' : 'dim';
  }

  /** A region fades while something is selected and none of its nodes is in the focus. */
  protected regionDimmed(unit: LearningMapUnit): boolean {
    const focus = this.focus();
    return focus !== null && !unit.nodes.some(node => focus.nodes.has(node.id));
  }

  /**
   * What a card says to a screen reader (`aria-describedby`): type, «opcional», its rule or that it
   * has none, draft, whether it is on the selected path, and whether it is the picked source. The
   * visual card shows only part of this.
   */
  protected cardDescription(node: LearningMapNode): string {
    const parts = [node.typeLabel];
    if (node.optional) parts.push(this.i18n.t('graphEditor.node.optional'));
    parts.push(
      node.summary
        ? this.i18n.t('graphEditor.canvas.unlocksWith', { rule: node.summary })
        : this.i18n.t('requirementsPicker.summaryEmpty'),
    );
    if (node.draft) parts.push(this.i18n.t('graphEditor.canvas.draft'));
    if (node.id !== this.selectedId() && this.nodeEmphasis(node.id) === 'focus') {
      parts.push(this.i18n.t('graphEditor.canvas.onPath'));
    }
    if (this.connectFrom() === node.id) parts.push(this.i18n.t('graphEditor.canvas.source'));
    return parts.filter(Boolean).join('. ');
  }

  /**
   * A card's click, Enter or Space. Outside connect mode it selects the node. In connect mode the
   * first activation picks the source and the second requests a prerequisite; activating it again
   * cancels instead.
   */
  protected activate(node: LearningMapNode): void {
    if (this.suppressNodeClick) {
      this.suppressNodeClick = false;
      return;
    }
    if (this.keyboardSource()) {
      this.chooseTouchTarget({ id: node.id, kind: 'node' });
      return;
    }
    if (!this.connectMode()) {
      this.selectNode.emit(node.id);
      const unit = this.units().find(item => item.nodes.some(n => n.id === node.id));
      if (unit) this.openPopover('node', node.id, unit.id);
      return;
    }
    const from = this.connectFrom();
    if (!from) {
      this.connectFrom.set(node.id);
      this.announcement.set(this.i18n.t('graphEditor.canvas.pickTarget', { name: node.name }));
      return;
    }
    this.connectFrom.set(null);
    if (from === node.id) {
      this.announcement.set(this.i18n.t('graphEditor.graph.cancelled'));
      return;
    }
    const source: LearningMapEndpoint = { id: from, kind: 'node' };
    const target: LearningMapEndpoint = { id: node.id, kind: 'node' };
    const status = this.connectionStatus(source, target);
    if (!status.allowed) {
      this.announcement.set(status.reason || this.i18n.t('graphEditor.connect.invalid'));
      return;
    }
    this.emitConnectionRequest(source, target);
    this.announcement.set(this.i18n.t('graphEditor.connect.requested'));
  }

  // ---------------------------------------------------------------------------------------------
  // Relation drag: temporary interaction that emits a prerequisite request without persisting it.
  // ---------------------------------------------------------------------------------------------

  /**
   * Client point (window pixels, as pointer events report it) → world point: relative to the map
   * viewport, then through the camera.
   */
  private toWorld(clientX: number, clientY: number): { x: number; y: number } {
    const rect = this.viewport().nativeElement.getBoundingClientRect();
    const camera = this.camera();
    return {
      x: (clientX - rect.left - camera.x) / camera.zoom,
      y: (clientY - rect.top - camera.y) / camera.zoom,
    };
  }

  /**
   * The shown card under a world point; hidden nodes are never targets. Used instead of
   * `event.target`, which the captured pointer always reports as the viewport.
   */
  private nodeAt(point: { x: number; y: number }): string | null {
    const candidates = this.spatial().nodes.query(point);
    return candidates.length ? candidates.reduce((a, b) => (a.order < b.order ? a : b)).id : null;
  }

  /** Validates identity locally before consulting the caller. */
  private connectionStatus(
    source: LearningMapEndpoint,
    target: LearningMapEndpoint,
  ): LearningMapConnectionValidation {
    if (source.id === target.id && source.kind === target.kind) {
      return { allowed: false, reason: this.i18n.t('graphEditor.connect.sameEndpoint') };
    }
    return this.validateConnection()(source, target);
  }

  /** Find the deepest containing section; only the header is a connection endpoint. */
  private sectionAt(point: { x: number; y: number }): { id: string; header: boolean } | null {
    const candidates = this.spatial().regions.query(point);
    const found = candidates.sort(
      (a, b) => (b.depth ?? 0) - (a.depth ?? 0) || a.order - b.order,
    )[0];
    return found ? { id: found.id, header: point.y <= found.y + MAP_METRICS.regionHeader } : null;
  }

  protected dropState(nodeId: string): 'source' | 'valid' | 'invalid' | null {
    const drag = this.relationDrag();
    if (!drag) return this.keyboardDropState({ id: nodeId, kind: 'node' });
    if (nodeId === drag.source && drag.sourceKind === 'node') return 'source';
    return this.connectionStatus(
      { id: drag.source, kind: drag.sourceKind },
      { id: nodeId, kind: 'node' },
    ).allowed
      ? 'valid'
      : 'invalid';
  }

  protected keyboardDropState(
    endpoint: LearningMapEndpoint,
  ): 'source' | 'valid' | 'invalid' | null {
    const source = this.keyboardSource();
    const target = this.keyboardTarget();
    if (!source || !target) return null;
    if (source.id === endpoint.id && source.kind === endpoint.kind) return 'source';
    if (target.id !== endpoint.id || target.kind !== endpoint.kind) return null;
    return this.connectionStatus(source, endpoint).allowed ? 'valid' : 'invalid';
  }

  private endpointOf(element: Element | null): LearningMapEndpoint | null {
    if (!(element instanceof HTMLElement)) return null;
    if (element.dataset['node']) return { id: element.dataset['node'], kind: 'node' };
    if (element.dataset['section']) return { id: element.dataset['section'], kind: 'section' };
    return null;
  }

  private resizeViewport(width: number, height: number): void {
    const old = this.viewportSize();
    const camera = this.camera();
    const worldX = (old.width / 2 - camera.x) / camera.zoom;
    const worldY = (old.height / 2 - camera.y) / camera.zoom;
    this.viewportSize.set({ width, height });
    if (this.fitted && old.width > 0 && old.height > 0 && width > 0 && height > 0) {
      this.setCamera(centreOn(camera, worldX, worldY, { width, height }));
    }
  }

  /** Moves keyboard focus back to the interactive map viewport (e.g. after clearing selection). */
  focusViewport(): void {
    this.viewport().nativeElement.focus();
  }

  /** Opens hidden ancestors, then focuses and centres an endpoint after its layout is rendered. */
  focusElement(endpoint: LearningMapEndpoint): void {
    const units = this.units();
    let unit =
      endpoint.kind === 'section'
        ? units.find(item => item.id === endpoint.id)
        : units.find(item => item.nodes.some(node => node.id === endpoint.id));
    const seen = new Set<string>();
    while (unit && !seen.has(unit.id)) {
      seen.add(unit.id);
      this.setView(unit, 'expanded');
      unit = units.find(item => item.id === unit?.parentId);
    }
    afterNextRender(
      () => {
        this.focusEndpoint(endpoint);
        const rect =
          endpoint.kind === 'node'
            ? this.layout().nodes.get(endpoint.id)
            : this.layout().regions.get(endpoint.id);
        if (rect)
          this.setCamera(
            centreOn(
              this.camera(),
              rect.x + rect.width / 2,
              rect.y + rect.height / 2,
              this.viewportSize(),
            ),
          );
      },
      { injector: this.injector },
    );
  }

  private focusEndpoint(endpoint: LearningMapEndpoint): void {
    const elements = this.endpointElements();
    const element = elements.find(item => {
      const candidate = this.endpointOf(item);
      return candidate?.id === endpoint.id && candidate.kind === endpoint.kind;
    });
    element?.focus();
    const rect =
      endpoint.kind === 'node'
        ? this.layout().nodes.get(endpoint.id)
        : this.layout().regions.get(endpoint.id);
    if (rect) this.revealRect(rect);
  }

  private endpointElements(): HTMLButtonElement[] {
    return Array.from(
      this.viewport().nativeElement.querySelectorAll<HTMLButtonElement>(
        'button[data-node], button[data-section]',
      ),
    );
  }

  private chooseKeyboardTarget(element: HTMLButtonElement): void {
    const source = this.keyboardSource();
    const target = this.endpointOf(element);
    if (!source || !target) return;
    this.keyboardTarget.set(target);
    this.focusEndpoint(target);
    const status = this.connectionStatus(source, target);
    const feedback = status.allowed
      ? this.i18n.t('graphEditor.connect.valid')
      : status.reason || this.i18n.t('graphEditor.connect.invalid');
    this.announcement.set(`${element.textContent?.trim() ?? ''}: ${feedback}`);
  }

  /** Opens node creation at a section, optionally requiring the given node. */
  protected requestCreation(sectionId: string, prerequisiteId?: string, event?: Event): void {
    if (event?.currentTarget instanceof HTMLElement) event.currentTarget.focus();
    if (!prerequisiteId && this.keyboardSource()) {
      this.createFromKeyboard(sectionId);
      return;
    }
    this.createRequested.emit({ sectionId, ...(prerequisiteId ? { prerequisiteId } : {}) });
  }

  /** Start choosing a destination from an external inspector action. */
  beginConnection(source: LearningMapEndpoint): void {
    this.connectFrom.set(null);
    this.keyboardSource.set(source);
    this.keyboardTarget.set(null);
    this.announcement.set(this.i18n.t('graphEditor.connect.pickTarget'));
  }

  protected chooseTouchTarget(endpoint: LearningMapEndpoint): void {
    const source = this.keyboardSource();
    if (!source) return;
    this.keyboardTarget.set(endpoint);
    const status = this.connectionStatus(source, endpoint);
    this.announcement.set(
      status.allowed
        ? this.i18n.t('graphEditor.connect.valid')
        : status.reason || this.i18n.t('graphEditor.connect.invalid'),
    );
  }

  protected cancelTouchConnection(): void {
    this.keyboardSource.set(null);
    this.keyboardTarget.set(null);
    this.announcement.set(this.i18n.t('graphEditor.graph.cancelled'));
  }

  protected confirmTouchTarget(): void {
    const target = this.keyboardTarget();
    if (target) this.activatePort(target);
  }

  protected activateSection(id: string): void {
    if (this.keyboardSource()) this.chooseTouchTarget({ id, kind: 'section' });
    else {
      this.selectUnit.emit(id);
      this.openPopover('section', id, id);
    }
  }

  /** A port click provides a keyboard and single-pointer alternative to dragging. */
  protected activatePort(endpoint: LearningMapEndpoint): void {
    const source = this.keyboardSource();
    if (!source) {
      this.keyboardSource.set(endpoint);
      this.announcement.set(this.i18n.t('graphEditor.connect.pickTarget'));
      return;
    }
    const status = this.connectionStatus(source, endpoint);
    if (!status.allowed) {
      this.announcement.set(status.reason || this.i18n.t('graphEditor.connect.invalid'));
      return;
    }
    this.keyboardSource.set(null);
    this.keyboardTarget.set(null);
    this.emitConnectionRequest(source, endpoint);
    this.announcement.set(this.i18n.t('graphEditor.connect.requested'));
  }

  protected createFromKeyboard(sectionId?: string): void {
    const source = this.keyboardSource();
    if (!source) return;
    this.keyboardSource.set(null);
    this.keyboardTarget.set(null);
    this.createRequested.emit({
      ...(sectionId ? { sectionId } : {}),
      prerequisiteId: source.id,
      ...(source.kind === 'section' ? { prerequisiteKind: 'section' as const } : {}),
    });
    this.announcement.set(this.i18n.t('graphEditor.connect.createRequested'));
  }

  private emitConnectionRequest(source: LearningMapEndpoint, target: LearningMapEndpoint): void {
    this.connectRequested.emit({
      sourceId: source.id,
      sourceKind: source.kind,
      targetId: target.id,
      targetKind: target.kind,
    });
  }

  protected startRelationDrag(event: PointerEvent, endpoint: LearningMapEndpoint): void {
    if (event.button !== 0) return;
    event.preventDefault();
    event.stopPropagation();
    if (event.currentTarget instanceof HTMLElement) event.currentTarget.focus();
    this.connectFrom.set(null);
    this.lastClient = { x: event.clientX, y: event.clientY };
    this.relationDrag.set({
      source: endpoint.id,
      sourceKind: endpoint.kind,
      startClient: { x: event.clientX, y: event.clientY },
      moved: false,
      targetKind: null,
      reason: '',
      pointer: this.toWorld(event.clientX, event.clientY),
      target: null,
      valid: false,
      pointerId: event.pointerId,
    });
    this.viewport().nativeElement.setPointerCapture?.(event.pointerId);
    this.announcement.set(this.i18n.t('graphEditor.connect.pickTarget'));
    this.scheduleAutoPan();
  }

  private updateRelationDrag(clientX: number, clientY: number): void {
    const drag = this.relationDrag();
    if (!drag) return;
    this.lastClient = { x: clientX, y: clientY };
    const pointer = this.toWorld(clientX, clientY);
    const moved =
      drag.moved || Math.hypot(clientX - drag.startClient.x, clientY - drag.startClient.y) >= 4;
    if (moved && !drag.moved) {
      this.keyboardSource.set(null);
      this.keyboardTarget.set(null);
    }
    const node = this.nodeAt(pointer);
    const section = node ? null : this.sectionAt(pointer);
    const target = node ?? (section?.header ? section.id : null);
    const targetKind = node ? 'node' : section?.header ? 'section' : null;
    const status =
      target && targetKind
        ? this.connectionStatus(
            { id: drag.source, kind: drag.sourceKind },
            { id: target, kind: targetKind },
          )
        : { allowed: false, reason: '' };
    if (target !== drag.target || targetKind !== drag.targetKind || status.reason !== drag.reason) {
      this.announcement.set(
        target
          ? status.allowed
            ? this.i18n.t('graphEditor.connect.valid')
            : status.reason || this.i18n.t('graphEditor.connect.invalid')
          : '',
      );
    }
    this.relationDrag.set({
      ...drag,
      moved:
        drag.moved || Math.hypot(clientX - drag.startClient.x, clientY - drag.startClient.y) >= 4,
      pointer,
      target,
      targetKind,
      valid: status.allowed,
      reason: status.reason,
    });
  }

  private finishRelationDrag(): void {
    const drag = this.relationDrag();
    this.stopRelationDrag();
    if (!drag) return;
    if (!drag.moved) {
      this.activatePort({ id: drag.source, kind: drag.sourceKind });
      return;
    }
    if (drag.target && drag.targetKind) {
      if (drag.valid) {
        this.emitConnectionRequest(
          { id: drag.source, kind: drag.sourceKind },
          { id: drag.target, kind: drag.targetKind },
        );
        this.announcement.set(this.i18n.t('graphEditor.connect.requested'));
      } else {
        this.announcement.set(drag.reason || this.i18n.t('graphEditor.connect.invalid'));
      }
      return;
    }
    const section = this.sectionAt(drag.pointer);
    this.createRequested.emit({
      ...(section ? { sectionId: section.id } : {}),
      prerequisiteId: drag.source,
      ...(drag.sourceKind === 'section' ? { prerequisiteKind: 'section' as const } : {}),
    });
    this.announcement.set(this.i18n.t('graphEditor.connect.createRequested'));
  }

  /** Abandons the drag without emitting (Escape, a cancelled pointer) and announces it. */
  protected cancelRelationDrag(): void {
    if (!this.relationDrag()) return;
    this.stopRelationDrag();
    this.announcement.set(this.i18n.t('graphEditor.graph.cancelled'));
  }

  /**
   * Teardown shared by drop and cancel: releases the pointer capture if still held, clears the
   * drag and stops the auto-pan loop.
   */
  private stopRelationDrag(): void {
    const drag = this.relationDrag();
    if (drag && this.viewport().nativeElement.hasPointerCapture?.(drag.pointerId)) {
      this.viewport().nativeElement.releasePointerCapture?.(drag.pointerId);
    }
    this.relationDrag.set(null);
    this.cancelAutoPan();
  }

  /** Cancels the pending auto-pan frame, if any, which ends the loop. */
  private cancelAutoPan(): void {
    if (this.autoPanFrame !== null) cancelAnimationFrame(this.autoPanFrame);
    this.autoPanFrame = null;
  }

  /**
   * Near a viewport edge the camera drifts towards it, faster the closer the pointer gets, so a
   * relation can reach a card that is off screen. The temporary line follows through the camera.
   * The band is 48 px wide and the drift tops out at 14 px per frame. Without
   * `requestAnimationFrame` (tests) it does nothing. Only one loop runs at a time; it ends by
   * itself once the drag is gone, and the canvas cancels it when destroyed.
   */
  private scheduleAutoPan(): void {
    if (typeof requestAnimationFrame === 'undefined') return;
    this.cancelAutoPan();
    const step = (): void => {
      const drag = this.relationDrag();
      if (!drag) {
        this.autoPanFrame = null;
        return;
      }
      const rect = this.viewport().nativeElement.getBoundingClientRect();
      const edge = 48;
      const speed = (distance: number): number =>
        distance < edge ? ((edge - distance) / edge) * 14 : 0;
      // Near the left or top edge the world moves right or down, revealing what lies past it.
      const dx = speed(this.lastClient.x - rect.left) - speed(rect.right - this.lastClient.x);
      const dy = speed(this.lastClient.y - rect.top) - speed(rect.bottom - this.lastClient.y);
      if (dx !== 0 || dy !== 0) {
        const camera = this.camera();
        this.setCamera({ ...camera, x: camera.x + dx, y: camera.y + dy });
        // The pointer rests but the world under it moved: hit-test again.
        this.updateRelationDrag(this.lastClient.x, this.lastClient.y);
      }
      this.autoPanFrame = requestAnimationFrame(step);
    };
    this.autoPanFrame = requestAnimationFrame(step);
  }

  /**
   * The temporary line: from the source's port to the pointer, or to a valid target's port. A
   * cubic curve in world pixels; an invalid target never pulls the line to itself.
   */
  protected readonly previewPath = computed(() => {
    const drag = this.relationDrag();
    if (!drag) return null;
    const source =
      drag.sourceKind === 'node'
        ? this.layout().nodes.get(drag.source)
        : this.layout().regions.get(drag.source);
    if (!source) return null;
    const start = {
      x: source.x + source.width,
      y: source.y + source.height / 2,
    };
    const target =
      drag.valid && drag.target
        ? drag.targetKind === 'section'
          ? this.layout().regions.get(drag.target)
          : this.layout().nodes.get(drag.target)
        : undefined;
    const end = target
      ? {
          x: target.x - ARROW_GAP,
          y: target.y + target.height / 2,
        }
      : drag.pointer;
    const middle = (start.x + end.x) / 2;
    return `M ${start.x} ${start.y} C ${middle} ${start.y}, ${middle} ${end.y}, ${end.x} ${end.y}`;
  });

  /**
   * Relations not saved yet: a plain dashed line between both cards, outside the routing. A link
   * whose card is hidden by its region's view is skipped.
   */
  protected readonly pendingPaths = computed(() =>
    this.pendingLinks().flatMap(link => {
      const source = this.layout().nodes.get(link.from);
      const target = this.layout().nodes.get(link.to);
      if (!source || !target) return [];
      const start = { x: source.x + source.width, y: source.y + source.height / 2 };
      const end = { x: target.x - ARROW_GAP, y: target.y + target.height / 2 };
      const middle = (start.x + end.x) / 2;
      return [
        {
          key: `${link.from}->${link.to}`,
          d: `M ${start.x} ${start.y} C ${middle} ${start.y}, ${middle} ${end.y}, ${end.x} ${end.y}`,
        },
      ];
    }),
  );

  // ---------------------------------------------------------------------------------------------
  // Camera: the world never scrolls, the camera moves over it (translate + scale).
  // ---------------------------------------------------------------------------------------------

  /** Moves the camera freely, with only a numeric safety limit. */
  private setCamera(next: MapCamera): void {
    this.camera.set(clampCamera(next));
  }

  /** Zooms around the viewport centre (toolbar buttons, `+` and `-`), within the zoom limits. */
  protected zoomBy(factor: number): void {
    const size = this.viewportSize();
    this.setCamera(
      zoomAt(this.camera(), this.camera().zoom * factor, size.width / 2, size.height / 2),
    );
  }

  /**
   * «Ajustar»: frames the regions' bounding box plus some air, never enlarged past 100%. It does
   * not define the world's limits; the camera stays free afterwards. Relations are left out, so a
   * long route never shrinks the whole map. Like the initial fit, it keeps the camera while the
   * viewport has no width or no height (fitting into nothing picks the minimum zoom), and while the
   * map has no content.
   */
  protected fit(): void {
    const content = this.layout().content;
    const size = this.viewportSize();
    if (size.width === 0 || size.height === 0 || content.width <= 0 || content.height <= 0) return;
    this.setCamera(fitCamera(content, size));
  }

  /** A line that stands for hidden ends expands their regions; any other selects the relation. */
  /** Focuses a rendered arrow after cancelling or a rejected removal. */
  focusRelation(key: string): void {
    this.viewport()
      .nativeElement.querySelector<SVGElement>(`[data-edge-key="${CSS.escape(key)}"]`)
      ?.focus();
  }

  protected onEdgeBlur(event: FocusEvent): void {
    this.hoveredRelation.set(null);
    const next = event.relatedTarget;
    if (next && !(next instanceof Element && next.closest('.edge-actions')))
      this.focusedEdgeKey.set(null);
  }

  protected beginEdgeRemoval(item: DrawnRelation): void {
    this.confirmEdgeRemoval(item);
  }

  protected cancelEdgeRemoval(): void {
    const key = this.edgeConfirmation();
    this.edgeConfirmation.set(null);
    if (key) afterNextRender(() => this.focusRelation(key), { injector: this.injector });
  }

  protected confirmEdgeRemoval(item: DrawnRelation): void {
    if (item.relation.kind !== 'requires' || item.members.length !== 1) return;
    this.edgeConfirmation.set(null);
    const relation = item.relation;
    this.removeEdgeRequested.emit({
      ownerId: relation.targetId,
      ownerKind: relation.targetKind ?? 'node',
      leafId: relation.sourceId,
      leafKind: relation.sourceKind ?? 'node',
    });
  }

  protected onEdgeKeydown(event: KeyboardEvent, item: DrawnRelation): void {
    if (event.ctrlKey || event.altKey || event.metaKey || event.shiftKey) return;
    if (
      this.manualEditing() &&
      (this.editingEdge() === item.relation.key ||
        this.selectedRelationKey() === item.relation.key) &&
      item.members.length === 1 &&
      !(item.route.bundle && item.route.bundleSize > 1) &&
      event.key.startsWith('Arrow')
    ) {
      this.moveEdgeWithKey(event, item, 0);
      return;
    }
    if (event.key === 'Delete' || event.key === 'Backspace') {
      event.preventDefault();
      event.stopPropagation();
      this.beginEdgeRemoval(item);
      return;
    }
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
    const arrows = Array.from(
      this.viewport().nativeElement.querySelectorAll<SVGElement>('[data-edge-key]'),
    );
    const current = arrows.indexOf(event.currentTarget as SVGElement);
    if (current < 0 || !arrows.length) return;
    event.preventDefault();
    event.stopPropagation();
    arrows[
      (current + (event.key === 'ArrowRight' ? 1 : -1) + arrows.length) % arrows.length
    ].focus();
  }

  protected chooseRelation(item: DrawnRelation): void {
    this.editingEdge.set(item.relation.key);
    if (item.hiddenRegions.length > 0) {
      const next = new Map(this.views());
      for (const id of item.hiddenRegions) next.set(id, 'expanded');
      this.views.set(next);
      this.pendingReveal = item.hiddenRegions[0];
      this.announcement.set(this.i18n.t('graphEditor.canvas.groupExpanded'));
      return;
    }
    this.selectRelation.emit(item.members[0]);
  }

  /**
   * Pans just enough to bring a rectangle (a region, a card) into view, keeping the zoom. `margin`
   * is in screen pixels; a rectangle larger than the viewport shows its top-left corner.
   */
  private revealRect(rect: MapRect, margin = 24): void {
    const camera = this.camera();
    const size = this.viewportSize();
    const left = rect.x * camera.zoom + camera.x;
    const top = rect.y * camera.zoom + camera.y;
    const right = left + rect.width * camera.zoom;
    const bottom = top + rect.height * camera.zoom;
    let x = camera.x;
    let y = camera.y;
    // Far edge first, then the near one, so the near edge wins when both cannot fit.
    if (right > size.width - margin) x -= right - (size.width - margin);
    if (left + (x - camera.x) < margin) x += margin - (left + (x - camera.x));
    if (bottom > size.height - margin) y -= bottom - (size.height - margin);
    if (top + (y - camera.y) < margin) y += margin - (top + (y - camera.y));
    this.setCamera({ ...camera, x, y });
  }

  /** Brings a region into view after a reflow; a region gone from the layout is ignored. */
  private revealRegion(unitId: string): void {
    const region = this.layout().regions.get(unitId);
    if (region) this.revealRect(region);
  }

  /**
   * The wheel zooms like a map: the point under the pointer stays where it is. The page never
   * scrolls under the map.
   */
  protected onWheel(event: WheelEvent): void {
    event.preventDefault();
    const rect = this.viewport().nativeElement.getBoundingClientRect();
    this.pendingWheel.push({
      factor: Math.exp(-Math.max(-60, Math.min(60, event.deltaY)) * 0.004),
      x: event.clientX - rect.left,
      y: event.clientY - rect.top,
      clientX: event.clientX,
      clientY: event.clientY,
    });
    if (typeof requestAnimationFrame === 'undefined') this.flushWheel();
    else this.wheelFrame ??= requestAnimationFrame(() => this.flushWheel());
  }

  private flushWheel(): void {
    if (this.wheelFrame !== null) cancelAnimationFrame(this.wheelFrame);
    this.wheelFrame = null;
    const events = this.pendingWheel;
    this.pendingWheel = [];
    if (!events.length) return;
    let camera = this.camera();
    for (const event of events) {
      camera = clampCamera(zoomAt(camera, camera.zoom * event.factor, event.x, event.y));
    }
    this.setCamera(camera);
    const last = events[events.length - 1];
    if (this.relationDrag()) this.updateRelationDrag(last.clientX, last.clientY);
  }

  /**
   * A cancelled pointer (system gesture, lost window) ends a relation drag without creating it;
   * any other cancelled pointer ends a pan like a release.
   */
  /** The popover's node menu keeps only what the map has no button for: no ordering here. */
  protected readonly popoverNodeMenus = computed(() => {
    const menus = new Map<string, GenericMenuItem[]>();
    for (const [id, items] of this.nodeMenus())
      menus.set(
        id,
        items.filter(item => !['edit', 'change', 'up', 'down'].includes(item.id)),
      );
    return menus;
  });

  protected popoverNodeAction(id: string, action: 'edit' | 'change'): void {
    this.closePopover();
    this.nodeAction.emit({ id, action });
  }

  protected startNodeMove(event: PointerEvent, nodeId: string, sectionId: string): void {
    if (event.button !== 0 || this.connectMode() || this.keyboardSource() || this.relationDrag())
      return;
    this.moveValidations.clear();
    this.nodeMoveElement =
      (event.currentTarget as HTMLElement | null)?.closest<HTMLElement>('.card-slot') ?? null;
    this.nodeMove.set({
      nodeId,
      sectionId,
      pointerId: event.pointerId,
      x: event.clientX,
      y: event.clientY,
      moved: false,
      targetSectionId: null,
      targetIndex: -1,
      reason: '',
      valid: false,
    });
    (event.currentTarget as Element).setPointerCapture?.(event.pointerId);
  }

  private clearLongPress(): void {
    if (this.longPress) clearTimeout(this.longPress.timer);
    this.longPress = null;
  }

  private updateNodeMove(event: PointerEvent): void {
    const drag = this.nodeMove();
    if (drag?.pointerId !== event.pointerId) return;
    const moved = drag.moved || Math.hypot(event.clientX - drag.x, event.clientY - drag.y) >= 4;
    if (!moved) return;
    if (this.nodeMoveElement) {
      this.nodeMoveElement.style.transition = 'none';
      this.nodeMoveElement.style.transform = `translate(${(event.clientX - drag.x) / this.zoom()}px, ${(event.clientY - drag.y) / this.zoom()}px)`;
    }
    const point = this.toWorld(event.clientX, event.clientY);
    const cached = this.moveHitCache;
    if (
      drag.moved &&
      cached?.layout === this.layout() &&
      point.x > cached.area.x &&
      point.x < cached.area.x + cached.area.width &&
      point.y > cached.area.y &&
      point.y < cached.area.y + cached.area.height
    )
      return;
    this.moveHitCache = null;
    const targetSectionId = this.sectionAt(point)?.id ?? null;
    const targetNodeId = this.nodeAt(point);
    const targetUnit = targetSectionId ? this.unitsById().get(targetSectionId) : undefined;
    const nodes = targetUnit?.nodes.filter(node => node.id !== drag.nodeId) ?? [];
    const index = nodes.findIndex(node => node.id === targetNodeId);
    const rect = targetNodeId ? this.layout().nodes.get(targetNodeId) : null;
    const targetIndex =
      index < 0 ? nodes.length : index + (rect && point.x > rect.x + rect.width / 2 ? 1 : 0);
    if (targetSectionId && targetNodeId && rect) {
      const spatial = this.spatial();
      const section = spatial.regions.query(point).find(item => item.id === targetSectionId);
      const node = spatial.nodes.query(point).find(item => item.id === targetNodeId);
      if (section && node) {
        const left = Math.max(
          section.x,
          node.x,
          point.x > node.x + node.width / 2 ? node.x + node.width / 2 : node.x,
        );
        const right = Math.min(
          section.x + section.width,
          node.x + node.width,
          point.x > node.x + node.width / 2 ? node.x + node.width : node.x + node.width / 2,
        );
        const top = Math.max(section.y, node.y);
        const bottom = Math.min(section.y + section.height, node.y + node.height);
        const area = { x: left, y: top, width: right - left, height: bottom - top };
        const competingNode = spatial.nodes.queryRect(area).some(item => item.order < node.order);
        const competingSection = spatial.regions
          .queryRect(area)
          .some(
            item =>
              item.id !== section.id &&
              ((item.depth ?? 0) > (section.depth ?? 0) ||
                ((item.depth ?? 0) === (section.depth ?? 0) && item.order < section.order)),
          );
        if (!competingNode && !competingSection)
          this.moveHitCache = { layout: this.layout(), area };
      }
    }
    let validation = targetSectionId ? this.moveValidations.get(targetSectionId) : undefined;
    if (!validation) {
      validation =
        targetSectionId && targetSectionId !== drag.sectionId
          ? this.validateMove()(drag.nodeId, targetSectionId)
          : { allowed: !!targetSectionId, reason: '' };
      if (targetSectionId) this.moveValidations.set(targetSectionId, validation);
    }
    if (
      drag.moved === moved &&
      drag.targetSectionId === targetSectionId &&
      drag.targetIndex === targetIndex &&
      drag.reason === validation.reason &&
      drag.valid === validation.allowed
    )
      return;
    this.nodeMove.set({
      ...drag,
      moved,
      targetSectionId,
      targetIndex,
      reason: validation.reason,
      valid: validation.allowed,
    });
  }

  private clearNodeMove(): void {
    if (this.nodeMoveElement) {
      this.nodeMoveElement.style.transform = '';
      void this.nodeMoveElement.offsetWidth;
      this.nodeMoveElement.style.transition = '';
    }
    this.nodeMoveElement = null;
    this.moveHitCache = null;
    this.moveValidations.clear();
    this.nodeMove.set(null);
  }

  protected onPointerCancel(event: PointerEvent): void {
    this.flushPointerMove();
    if (this.longPress?.pointerId === event.pointerId) this.clearLongPress();
    this.touches.delete(event.pointerId);
    this.pinch = null;
    if (this.nodeMove()?.pointerId === event.pointerId) {
      this.clearNodeMove();
      return;
    }
    if (this.relationDrag()?.pointerId === event.pointerId) {
      this.cancelRelationDrag();
      return;
    }
    this.onPointerUp(event);
  }

  /**
   * Dragging an empty spot (the background or a region's body) moves the camera. Anything
   * interactive under the pointer — a card, a relation, a button, a control, a future handle —
   * wins: it keeps its own gesture and the pan never starts. Primary button only; the pointer is
   * captured so the pan goes on outside the viewport.
   */
  protected onPointerDown(event: PointerEvent): void {
    this.flushWheel();
    this.flushPointerMove();
    const target = event.target as Element | null;
    if (!target?.closest('.region, [data-map-popover], .edge-actions')) this.closePopover();
    if (!target?.closest('.edge-hit, .route-handle, .port-dot, .edge-actions'))
      this.editingEdge.set(null);
    if (event.pointerType === 'touch' && !target?.closest('.zoom-tools, .minimap, [data-handle]')) {
      this.touches.set(event.pointerId, { x: event.clientX, y: event.clientY });
      if (this.touches.size === 2 && !this.nodeMove() && !this.relationDrag()) {
        this.clearLongPress();
        const [a, b] = [...this.touches.values()];
        this.pinch = {
          distance: Math.hypot(a.x - b.x, a.y - b.y),
          camera: this.camera(),
          x: (a.x + b.x) / 2,
          y: (a.y + b.y) / 2,
        };
        this.drag = null;
        this.dragging.set(false);
        this.viewport().nativeElement.setPointerCapture?.(event.pointerId);
        return;
      }
    }
    if (event.button !== 0 || target?.closest(NO_PAN)) return;
    this.drag = {
      pointer: event.pointerId,
      x: event.clientX,
      y: event.clientY,
      panX: this.camera().x,
      panY: this.camera().y,
    };
    this.dragging.set(true);
    this.viewport().nativeElement.setPointerCapture?.(event.pointerId);
  }

  /**
   * A relation drag follows the pointer; otherwise the pan's pointer moves the camera by its
   * distance from where it went down. Other pointers are ignored.
   */
  protected onPointerMove(event: PointerEvent): void {
    if (
      this.longPress?.pointerId === event.pointerId &&
      Math.hypot(event.clientX - this.longPress.x, event.clientY - this.longPress.y) >= 8
    )
      this.clearLongPress();
    const nodeDrag = this.nodeMove();
    if (
      nodeDrag?.pointerId === event.pointerId &&
      !nodeDrag.moved &&
      Math.hypot(event.clientX - nodeDrag.x, event.clientY - nodeDrag.y) >= 4
    ) {
      this.nodeMove.set({ ...nodeDrag, moved: true });
      this.closePopover();
    }
    // Keep both pinch pointers current even when their camera update is deferred.
    if (this.touches.has(event.pointerId))
      this.touches.set(event.pointerId, { x: event.clientX, y: event.clientY });
    if (typeof requestAnimationFrame === 'undefined') {
      this.applyPointerMove(event);
      return;
    }
    if (
      !(this.pinch && this.touches.has(event.pointerId)) &&
      this.nodeMove()?.pointerId !== event.pointerId &&
      this.relationDrag()?.pointerId !== event.pointerId &&
      this.drag?.pointer !== event.pointerId
    )
      return;
    this.pendingPointerMove = event;
    this.pointerFrame ??= requestAnimationFrame(() => {
      this.pointerFrame = null;
      const pending = this.pendingPointerMove;
      this.pendingPointerMove = null;
      if (pending) this.applyPointerMove(pending);
    });
  }

  private applyPointerMove(event: PointerEvent): void {
    if (this.pinch && this.touches.size >= 2) {
      const [a, b] = [...this.touches.values()];
      const distance = Math.hypot(a.x - b.x, a.y - b.y);
      const rect = this.viewport().nativeElement.getBoundingClientRect();
      const { camera, x, y } = this.pinch;
      if (this.pinch.distance > 0) {
        const next = zoomAt(
          camera,
          (camera.zoom * distance) / this.pinch.distance,
          x - rect.left,
          y - rect.top,
        );
        this.setCamera({
          ...next,
          x: next.x + (a.x + b.x) / 2 - x,
          y: next.y + (a.y + b.y) / 2 - y,
        });
      }
      return;
    }
    if (this.nodeMove()?.pointerId === event.pointerId) {
      this.updateNodeMove(event);
      return;
    }
    if (this.relationDrag()) {
      if (this.relationDrag()?.pointerId !== event.pointerId) return;
      this.updateRelationDrag(event.clientX, event.clientY);
      return;
    }
    if (this.drag?.pointer !== event.pointerId) return;
    this.setCamera({
      zoom: this.camera().zoom,
      x: this.drag.panX + event.clientX - this.drag.x,
      y: this.drag.panY + event.clientY - this.drag.y,
    });
  }

  /** The dragging pointer drops the relation, the pan's pointer ends the pan; others do nothing. */
  protected onPointerUp(event: PointerEvent): void {
    this.flushPointerMove();
    if (this.longPress?.pointerId === event.pointerId) this.clearLongPress();
    this.touches.delete(event.pointerId);
    if (this.pinch) {
      this.pinch = null;
      this.drag = null;
      this.dragging.set(false);
      return;
    }
    if (this.nodeMove()?.pointerId === event.pointerId) {
      this.updateNodeMove(event);
      const drag = this.nodeMove();
      this.clearNodeMove();
      if (drag?.moved) {
        this.suppressNodeClick = true;
        setTimeout(() => {
          this.suppressNodeClick = false;
        }, 0);
        if (drag.valid && drag.targetSectionId) {
          if (drag.targetSectionId === drag.sectionId)
            this.reorderRequested.emit({ nodeId: drag.nodeId, targetIndex: drag.targetIndex });
          else
            this.moveRequested.emit({ nodeId: drag.nodeId, targetSectionId: drag.targetSectionId });
        } else if (drag.reason) this.announcement.set(drag.reason);
      }
      return;
    }
    if (this.relationDrag()?.pointerId === event.pointerId) {
      this.updateRelationDrag(event.clientX, event.clientY);
      this.finishRelationDrag();
      return;
    }
    if (this.drag?.pointer !== event.pointerId) return;
    this.drag = null;
    this.dragging.set(false);
  }

  private flushPointerMove(): void {
    if (this.pointerFrame !== null) cancelAnimationFrame(this.pointerFrame);
    this.pointerFrame = null;
    const pending = this.pendingPointerMove;
    this.pendingPointerMove = null;
    if (pending) this.applyPointerMove(pending);
  }

  /** Minimap: a click centres the camera there; dragging keeps centring it, like a handle. */
  protected onMinimapPointerDown(event: PointerEvent): void {
    if (event.button !== 0) return;
    event.preventDefault();
    this.minimapPointer = event.pointerId;
    (event.currentTarget as Element).setPointerCapture?.(event.pointerId);
    this.centreFromMinimap(event);
  }

  /** Keeps centring the camera while the minimap's pointer is down. */
  protected onMinimapPointerMove(event: PointerEvent): void {
    if (this.minimapPointer === event.pointerId) this.centreFromMinimap(event);
  }

  /** Ends the minimap gesture on release or cancel. */
  protected onMinimapPointerUp(event: PointerEvent): void {
    if (this.minimapPointer === event.pointerId) this.minimapPointer = null;
  }

  /**
   * Maps the pointer to world coordinates through the minimap SVG's screen matrix (its viewBox is
   * in world pixels) and centres the camera there. Skipped where the SVG geometry API is missing.
   */
  private centreFromMinimap(event: PointerEvent): void {
    const svg = event.currentTarget as SVGSVGElement;
    const point = svg.createSVGPoint?.();
    const matrix = svg.getScreenCTM?.();
    if (!point || !matrix) return;
    point.x = event.clientX;
    point.y = event.clientY;
    const world = point.matrixTransform(matrix.inverse());
    this.setCamera(centreOn(this.camera(), world.x, world.y, this.viewportSize()));
  }

  /**
   * Keyboard on the focused map. Escape cancels a relation drag, else a picked source. `+` (or
   * `=`), `-` and `0` zoom and fit, only without modifiers so browser shortcuts keep working.
   * Arrows, Home and End move focus between the shown cards, wrapping around, and bring the
   * focused card into view.
   */
  protected onKeydown(event: KeyboardEvent): void {
    const target = event.target instanceof Element ? event.target : null;
    if (
      event.ctrlKey ||
      event.metaKey ||
      event.altKey ||
      target?.closest('input, textarea, select, [contenteditable]:not([contenteditable="false"])')
    )
      return;
    if (event.key === 'Escape' && this.popover()) {
      event.preventDefault();
      event.stopPropagation();
      this.closePopover(true);
      return;
    }
    if (event.key === 'Escape' && this.relationDrag()) {
      event.preventDefault();
      event.stopPropagation();
      this.cancelRelationDrag();
      return;
    }
    if (event.key === 'Escape' && this.keyboardSource()) {
      event.preventDefault();
      event.stopPropagation();
      const source = this.keyboardSource();
      this.keyboardSource.set(null);
      this.keyboardTarget.set(null);
      if (source) this.focusEndpoint(source);
      this.announcement.set(this.i18n.t('graphEditor.graph.cancelled'));
      return;
    }
    if (event.key === 'Escape' && this.connectFrom()) {
      event.preventDefault();
      event.stopPropagation();
      this.connectFrom.set(null);
      this.announcement.set(this.i18n.t('graphEditor.graph.cancelled'));
      return;
    }
    if (
      (event.key === 'Delete' || event.key === 'Backspace') &&
      target === this.viewport().nativeElement
    ) {
      const selected = this.drawn().find(item => item.relation.key === this.selectedRelationKey());
      if (selected?.relation.kind === 'requires') {
        event.preventDefault();
        this.beginEdgeRemoval(selected);
      }
      return;
    }
    const endpoint =
      this.endpointOf(target) ??
      this.endpointOf(
        target?.closest('.card-slot')?.querySelector('[data-node]') ??
          target?.closest('.region-head')?.querySelector('[data-section]') ??
          null,
      );
    if (
      event.key.toLowerCase() === 'n' &&
      endpoint &&
      !this.keyboardSource() &&
      !this.relationDrag()
    ) {
      const sectionId =
        endpoint.kind === 'section'
          ? endpoint.id
          : this.units().find(unit => unit.nodes.some(node => node.id === endpoint.id))?.id;
      if (sectionId) {
        event.preventDefault();
        this.requestCreation(sectionId, endpoint.kind === 'node' ? endpoint.id : undefined);
      }
      return;
    }
    if (event.key.toLowerCase() === 'c' && endpoint && !this.keyboardSource()) {
      event.preventDefault();
      this.connectFrom.set(null);
      this.keyboardSource.set(endpoint);
      this.keyboardTarget.set(null);
      this.announcement.set(this.i18n.t('graphEditor.connect.pickTarget'));
      return;
    }
    if (this.keyboardSource()) {
      const elements = this.endpointElements();
      if (['Tab', 'ArrowRight', 'ArrowLeft', 'ArrowDown', 'ArrowUp'].includes(event.key)) {
        if (!elements.length) return;
        event.preventDefault();
        const current = elements.findIndex(element => element === target);
        const backwards =
          event.key === 'ArrowLeft' ||
          event.key === 'ArrowUp' ||
          (event.key === 'Tab' && event.shiftKey);
        const next = (current + (backwards ? -1 : 1) + elements.length) % elements.length;
        this.chooseKeyboardTarget(elements[next]);
        return;
      }
      if (event.key === 'Enter' && endpoint && this.keyboardTarget()) {
        event.preventDefault();
        const source = this.keyboardSource();
        if (!source) return;
        const status = this.connectionStatus(source, endpoint);
        if (!status.allowed) {
          this.announcement.set(status.reason || this.i18n.t('graphEditor.connect.invalid'));
          return;
        }
        this.keyboardSource.set(null);
        this.keyboardTarget.set(null);
        this.emitConnectionRequest(source, endpoint);
        this.announcement.set(this.i18n.t('graphEditor.connect.requested'));
        return;
      }
    }
    if (!event.ctrlKey && !event.metaKey && !event.altKey) {
      if (event.key === '+' || event.key === '=') {
        event.preventDefault();
        this.zoomBy(1.15);
        return;
      }
      if (event.key === '-') {
        event.preventDefault();
        this.zoomBy(1 / 1.15);
        return;
      }
      if (event.key === '0') {
        event.preventDefault();
        this.fit();
        return;
      }
    }
    const keys = ['ArrowRight', 'ArrowLeft', 'ArrowDown', 'ArrowUp', 'Home', 'End'];
    if (!keys.includes(event.key)) return;
    // Cards in DOM order: region by region, each in its display order.
    const cards = Array.from(
      this.viewport().nativeElement.querySelectorAll<HTMLButtonElement>('button[data-node]'),
    );
    const current = cards.findIndex(card => card === event.target);
    // Only from a focused card: on the viewport or a header button the arrows keep their default.
    if (current < 0 || cards.length === 0) return;
    event.preventDefault();
    let next = current;
    if (event.key === 'ArrowRight' || event.key === 'ArrowDown')
      next = (current + 1) % cards.length;
    if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') {
      next = (current - 1 + cards.length) % cards.length;
    }
    if (event.key === 'Home') next = 0;
    if (event.key === 'End') next = cards.length - 1;
    cards[next].focus();
    const node = this.layout().nodes.get(cards[next].dataset['node'] ?? '');
    if (node) this.revealRect(node);
  }
}

/**
 * Width of a compact label badge (10–11 px text, 6 px padding each side), estimated without
 * measuring the DOM; capped at 176 px, the badge's `max-width`, past which the text is ellipsised.
 */
function labelWidthOf(text: string): number {
  return Math.min(176, Math.ceil(text.length * 6.2 + 12));
}
