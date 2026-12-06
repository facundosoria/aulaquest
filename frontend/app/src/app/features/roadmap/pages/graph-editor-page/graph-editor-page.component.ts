import { NgTemplateOutlet } from '@angular/common';
import {
  afterNextRender,
  afterRenderEffect,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  Injector,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink, type UrlTree } from '@angular/router';
import { map } from 'rxjs';

import {
  GenericBadge,
  GenericCard,
  GenericStat,
  GenericTitle,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCheckbox,
  GenericConfirmModal,
  GenericDrawer,
  GenericDisclosure,
  GenericDropdown,
  GenericEmptyState,
  GenericIcon,
  GenericIconButton,
  GenericModal,
  GenericPageLoading,
  GenericSearchField,
  GenericSelect,
  type GenericMenuItem,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

import type { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { reloadAfterWrite } from '../../../../core/http';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ApiError } from '../../../../core/models/problem-details.model';
import { injectCourseName } from '../../data-access/course-name';
import { CohortGroupsService } from '../../../courses/data-access/cohort-groups.service';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import type { CourseContent } from '../../../courses/data-access/course-content.models';
import { CourseContentService } from '../../../courses/data-access/course-content.service';
import { SectionsService } from '../../../courses/data-access/sections.service';
import {
  DEFAULT_SECTION_SETTINGS_RESPONSE,
  type SectionResponse,
} from '../../../courses/data-access/section.models';
import { RepositorySelectionDrawerComponent } from '../../../courses/pages/repository-selection-page/repository-selection-drawer.component';
import {
  SectionFormModalComponent,
  type SectionFormValue,
} from '../../../courses/ui/section-form-modal/section-form-modal.component';
import { SectionDeleteConfirmModalComponent } from '../../../courses/ui/section-delete-confirm-modal/section-delete-confirm-modal.component';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ToastService } from '../../../../core/services/toast.service';
import { roadmapsVisibleToGroup } from '../../data-access/course-roadmaps/course-roadmaps.models';
import { CourseRoadmapsService } from '../../data-access/course-roadmaps/course-roadmaps.service';
import { ChallengePoolStore } from '../../data-access/challenge-pool/challenge-pool.store';
import { CourseParametersStore } from '../../data-access/course-parameters/course-parameters.store';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import {
  CATALOG_RELATION_LABEL_KEY,
  CREATEABLE_RELATION_TYPES,
  RELATION_LINE_STYLE,
  isCatalogRelationType,
  validateGraphConnection,
} from '../../data-access/roadmap/generic-graph.models';
import type {
  Activity,
  CatalogRelationType,
  PrerequisiteMode,
  RuleGroup,
  RuleNode,
  Section,
} from '../../data-access/roadmap/roadmap.models';
import {
  isEditableActivity,
  sortOrderOf,
  withSubsections,
} from '../../data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import type { Biome } from '../../data-access/roadmap/biomes';
import type { NodeShape } from '../../domain/map-layout/map-layout';
import { RoadmapApiError } from '../../data-access/roadmap-http/http-roadmap.adapter';
import {
  editorGraphEdgesOf,
  editorNodesOf,
  editorActivitiesByIdOf,
  editorNodesByIdOf,
  editorCanvasUnitsOf,
  editorCanvasRelationsOf,
  editorOwnerRelationRowsOf,
  editorRelationsOf,
  editorRegionLinksOf,
  editorSelectedUnitOf,
  savedNodeRuleOf,
  visibleEditorRelations,
  type EditorNode,
  type EditorRelation,
  type EditorRelationFilter,
} from '../../domain/graph-editor-projection';
import {
  canBePrerequisite,
  describePrerequisiteRejection,
  prerequisitePolicy,
  type PrerequisiteRejection,
} from '../../domain/prerequisite-policy';
import {
  applyCandidateBatch,
  draftFromRule,
  draftLeafIds,
  draftToRule,
  removeDraftLeaf,
  requirementCanvasOf,
  requirementItemsOf,
  requirementSummary,
  type RequirementDraft,
} from '../../domain/requirement-picker';
import { isRecoveryNode } from '../../domain/lives-recovery';
import { nodeMoveViolations } from '../../domain/semantic-move';
import { roadmapErrorMessage } from '../../data-access/roadmap/roadmap-error-message';
import { isSectionManagedInCourses } from '../../domain/section-ownership';
import { isRuleGroup, ruleLeavesTyped, validateRule } from '../../domain/rule-tree';
import {
  CatalogManageService,
  mapOffer,
} from '../../../marketplace/data-access/catalog-manage.service';
import { BIOME_LABEL, NODE_TYPE_LABEL, SELECTABLE_BIOMES } from '../../ui/labels';
import { prerequisitesOf } from '../../domain/unlock-rules';
import {
  ResourceWizardHandoffService,
  type ResourceWizardHandoff,
} from '../../ui/resource-wizard/resource-wizard-handoff.service';
import {
  buildResourceEditTarget,
  wizardContentDescriptorOf,
  wizardNodeIconOf,
  wizardPanelRowOf,
  type ResourceEditTarget,
} from '../../ui/resource-wizard/resource-wizard.edit';
import type { WizardPanelRow } from '../../ui/resource-wizard/resource-wizard.state';
import { isLandmarkType, nodeGlyphOf, regionThemeOf } from '../../domain/region-theme';
import {
  LearningMapCanvasComponent,
  type LearningMapConnection,
  type LearningMapConnectionRequest,
  type LearningMapConnectionValidation,
  type LearningMapCreateRequest,
  type LearningMapEndpoint,
  type LearningMapRelation,
  type LearningMapUnit,
} from '../../ui/learning-map-canvas/learning-map-canvas.component';
import {
  NodeConnectionsComponent,
  type NodeConnectionRow,
} from '../../ui/node-connections/node-connections.component';
import {
  NodeInspectorComponent,
  type InspectorConnection,
} from '../../ui/node-inspector/node-inspector.component';
import {
  CreateTypeChooserComponent,
  type CreateChoice,
} from '../../ui/create-type-chooser/create-type-chooser.component';
import {
  GraphStructureTreeComponent,
  type GraphTreeSelection,
} from '../../ui/graph-structure-tree/graph-structure-tree.component';
import {
  GraphOverviewPanelComponent,
  type GraphOverviewCounts,
  type GraphOverviewReviewItem,
} from '../../ui/graph-overview-panel/graph-overview-panel.component';
import { PendingRelationInspectorComponent } from '../../ui/pending-relation-inspector/pending-relation-inspector.component';
import { RelationInspectorComponent } from '../../ui/relation-inspector/relation-inspector.component';
import { GraphEditorSession } from './graph-editor-session';
import { foldText } from '../../../../core/utils/fold-text';

/** Id of the root group of a rule. */
const ROOT_GROUP = 0;
/** Also the `maxlength` of the name input and of a relation's own label (`nameMax`). */
const NAME_MAX = 80;

/**
 * Toolbar «Seleccionar / Relacionar». In `connect` each card shows a drag handle and a press on a
 * card relates instead of selecting it.
 */
type EditorMode = 'select' | 'connect';

/** One type a pending relation could take, with its sentence and why it is refused. */
interface RelationOption {
  /** Catalog type the relation would be created with. */
  readonly type: CatalogRelationType;
  /** Translated type name: the quick picker's button and the inspector's select option. */
  readonly label: string;
  /** What the relation would mean with both names («B requiere A»), shown when allowed. */
  readonly sentence: string;
  /**
   * Whether it can be created now: the prerequisite policy (REQUIRES) or the relation validator
   * (informational types) accepts it, and it is not a duplicate.
   */
  readonly allowed: boolean;
  /** Why it is refused, shown in place of the sentence; empty when allowed. */
  readonly reason: string;
}

/** Types offered right at the drop; every createable type stays in «Más opciones…». */
const QUICK_RELATION_TYPES: readonly CatalogRelationType[] = [
  'REQUIRES',
  'RECOMMENDS',
  'RELATED_TO',
];

/** A connection drawn on the map, waiting for its type and confirmation. */
interface PendingConnection {
  /** Card the drag started on: the prerequisite side of a REQUIRES. */
  readonly from: string;
  /** Card it was dropped on: for a REQUIRES, the dependent node that owns the rule. */
  readonly to: string;
}

/**
 * Learning map editor (`teacher/course/:id/graph`): every unit of the course as a region, every
 * node as a card and every relation as an arrow on the learning map canvas, with a contextual
 * inspector on the right. The inspector shows, in this order of priority, a relation being
 * created («Más opciones…»), the selected relation, the selected unit or the selected node (tabs
 * «Datos» and «Desbloqueo» with a fixed footer).
 *
 * The rule tree is authoritative. REQUIRES arrows are a projection of saved rules; editing happens
 * on a draft kept per node, so changing the selected node never discards work. «Guardar» sends the
 * active node's draft and only a confirmed response clears it. Candidates come from the shared
 * prerequisite policy (no display-order restriction) and are applied all or nothing to the active
 * group. A `requires` connection drawn on the map adds a leaf to the target's draft; an
 * informational one is saved at once with its own command. Invalid saved prerequisites stay
 * visible and removable, and block the save until removed. Leaving with rule drafts asks to
 * discard them or stay.
 *
 * This page is the container: it coordinates the session, the store, the policy calls,
 * the announcements, focus and routing. Each inspector view is presentational and only renders
 * what it gets and emits intents: `app-pending-relation-inspector` («Nueva relación»),
 * `app-relation-inspector`, `app-node-inspector` (tabs and footer, with the «+ Agregar»
 * `app-requirement-popover` inside) and `app-node-connections`, projected into the node view's
 * head. The unit view and the quick type picker on the map stay in this template.
 *
 * The canvas replaced the kit's `GenericCurriculumGraph`, which has no regions, typed or parallel
 * edges or edge selection (docs/roadmap/ui-kit-issues-draft.md). Behaviour is described in
 * docs/roadmap/learning-map-editor.md and docs/roadmap/learning-map-inspector.md.
 */
@Component({
  selector: 'app-graph-editor-page',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    OverlayFocusDirective,
    ErrorStateComponent,
    SectionFormModalComponent,
    SectionDeleteConfirmModalComponent,
    GenericBadge,
    GenericCard,
    GenericStat,
    GenericTitle,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCheckbox,
    GenericConfirmModal,
    GenericDrawer,
    GenericDisclosure,
    GenericDropdown,
    GenericEmptyState,
    GenericIcon,
    GenericIconButton,
    GenericModal,
    GenericPageLoading,
    GenericSearchField,
    GenericSelect,
    LearningMapCanvasComponent,
    NodeConnectionsComponent,
    NodeInspectorComponent,
    CreateTypeChooserComponent,
    NgTemplateOutlet,
    GraphStructureTreeComponent,
    GraphOverviewPanelComponent,
    PendingRelationInspectorComponent,
    RelationInspectorComponent,
    RepositorySelectionDrawerComponent,
    RouterLink,
    TPipe,
  ],
  providers: [GraphEditorSession, ChallengePoolStore, CourseParametersStore],
  templateUrl: './graph-editor-page.component.html',
  styleUrl: './graph-editor-page.component.css',
  host: {
    '(window:resize)': 'measureWorkspace()',
    '(document:keydown)': 'onDocumentKeydown($event)',
    '(window:keydown)': 'onPanelKeydown($event)',
  },
})
export class GraphEditorPageComponent implements LeaveConfirmable {
  /** Translates every label, option, sentence and announcement of the page. */
  private readonly i18n = inject(I18nPort);
  /** The page's own element: the root of the focus queries of `focusAfterRender`. */
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  /** Lets `afterNextRender` run from event handlers, outside an injection context. */
  private readonly injector = inject(Injector);
  /**
   * The open course's roadmap and every command this page sends (node edit, rule save,
   * informational relations). Public for the template's loading and error states and its retry.
   */
  readonly store = inject(RoadmapStore);
  private readonly session = inject(GraphEditorSession);
  private readonly router = inject(Router);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly coursesSections = inject(SectionsService);
  private readonly contentService = inject(CourseContentService);
  private readonly wizardHandoff = inject(ResourceWizardHandoffService);
  readonly challengePoolStore = inject(ChallengePoolStore);
  /** Effective PAR-01/PAR-13/PAR-20 of the cohort, handed to the node editors. */
  readonly courseParameters = inject(CourseParametersStore);
  /** The pool is only read once an editor that offers challenges opens. */
  private readonly enablePoolOnEditor = effect(() => {
    if (this.creationContext() || this.inspectedActivity()?.challengeId) {
      untracked(() => this.challengePoolStore.enable());
    }
  });
  private readonly itemCatalog = inject(CatalogManageService).catalogResource(
    () => this.store.courseCohortId() ?? undefined,
  );
  readonly itemOffers = computed(() =>
    this.itemCatalog.error() ? [] : (this.itemCatalog.value() ?? []).map(mapOffer),
  );
  private readonly toast = inject(ToastService);
  /** Course name for the top bar subtitle. */
  readonly courseName = injectCourseName(() => this.courseCohortId());
  /** Any save in flight: the top bar reads «Guardando…» until it settles. */
  readonly saving = computed(() => !!this.savingOwner() || this.editingNodeSaving());
  readonly materialsOf = (id: string): ReturnType<RoadmapStore['materialChoicesOf']> =>
    this.store.materialChoicesOf(id);
  /** Gives the course id (on the parent route) and the `?node=` entry point. */
  private readonly route = inject(ActivatedRoute);

  /** Course of the parent editor route; the store is opened by it, this keeps a direct link working. */
  readonly courseCohortId = toSignal(
    (this.route.parent ?? this.route).paramMap.pipe(map(params => params.get('id') ?? '')),
    { initialValue: (this.route.parent ?? this.route).snapshot.paramMap.get('id') ?? '' },
  );

  private readonly roadmapsApi = inject(CourseRoadmapsService);
  private readonly roadmaps = this.roadmapsApi.listResource(this.courseCohortId);
  readonly creatingRoadmap = signal(false);
  readonly createRoadmapFailed = signal(false);

  /** A course with no map yet: creates its primary roadmap, then reads it; the editor syncs the units. */
  createCourseRoadmap(): void {
    const courseId = this.courseCohortId();
    if (!courseId || this.creatingRoadmap()) return;
    this.creatingRoadmap.set(true);
    this.createRoadmapFailed.set(false);
    this.roadmapsApi.create(courseId, this.i18n.t('graphEditor.missing.defaultName')).subscribe({
      next: () => {
        this.creatingRoadmap.set(false);
        this.roadmaps.reload();
        this.store.reload();
      },
      error: () => {
        this.creatingRoadmap.set(false);
        this.createRoadmapFailed.set(true);
      },
    });
  }
  private readonly groupsResource = inject(CohortGroupsService).listGroups(
    () => this.courseCohortId() || undefined,
  );
  private readonly cohortContents = this.contentService.listContents(
    () => this.courseCohortId() || undefined,
    () => undefined,
    () => true,
    { quiet: true },
  );
  private readonly readyCohortContents = computed<readonly CourseContent[]>(() =>
    this.cohortContents.error()
      ? []
      : (this.cohortContents.value() ?? []).filter(content => content.status === 'READY'),
  );
  private readonly cohortContentsById = computed<ReadonlyMap<string, CourseContent>>(
    () => new Map(this.readyCohortContents().map(content => [content.id, content])),
  );
  private readonly routeContext = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });
  /** The group in the address, or the only group of the course. */
  readonly selectedGroupId = computed(() => {
    const groups = this.commissionOptions();
    return this.routeContext().get('group') ?? (groups.length === 1 ? groups[0].value : '');
  });
  readonly commissionOptions = computed<GenericSelectOption[]>(() => {
    const groups = (this.groupsResource.error() ? [] : (this.groupsResource.value() ?? [])).map(
      group => ({ value: group.id, label: group.name }),
    );
    // With a single group there is no "all commissions" choice, and the selector stays hidden.
    return groups.length === 1
      ? groups
      : [{ value: '', label: this.i18n.t('graphEditor.context.allCommissions') }, ...groups];
  });
  readonly visibleRoadmaps = computed(() =>
    roadmapsVisibleToGroup(
      this.roadmaps.error() ? [] : (this.roadmaps.value() ?? []),
      this.selectedGroupId() || null,
    ),
  );
  readonly hasNoVisibleRoadmaps = computed(
    () =>
      !!this.selectedGroupId() &&
      !this.roadmaps.isLoading() &&
      !this.roadmaps.error() &&
      this.visibleRoadmaps().length === 0,
  );
  readonly roadmapOptions = computed<GenericSelectOption[]>(() => {
    const options = this.visibleRoadmaps().map(roadmap => ({
      value: roadmap.roadmapId,
      label: roadmap.name,
    }));
    const activeId = this.activeRoadmapId();
    if (activeId && !options.some(option => option.value === activeId)) {
      const name = this.activeRoadmapName();
      if (name) options.push({ value: activeId, label: name });
    }
    return options;
  });
  readonly primaryRoadmapId = computed(() => {
    const roads = this.roadmaps.value() ?? [];
    return roads.find(roadmap => roadmap.isPrimary)?.roadmapId ?? roads[0]?.roadmapId ?? '';
  });
  readonly activeRoadmapId = computed(
    () => this.routeContext().get('roadmap') ?? this.primaryRoadmapId(),
  );
  readonly activeRoadmapName = computed(
    () =>
      (this.roadmaps.value() ?? []).find(roadmap => roadmap.roadmapId === this.activeRoadmapId())
        ?.name ??
      this.store.roadmap()?.name ??
      '',
  );
  readonly commissionLabel = computed(() => {
    const id = this.selectedGroupId() || this.store.selectedGroupId();
    return id
      ? (this.groupsResource.value()?.find(group => group.id === id)?.name ??
          this.store.availableGroups().find(group => group.id === id)?.name ??
          id)
      : this.i18n.t('graphEditor.context.allCommissions');
  });

  async onRoadmapChange(id: string): Promise<void> {
    if (
      !id ||
      id === this.activeRoadmapId() ||
      !this.visibleRoadmaps().some(roadmap => roadmap.roadmapId === id)
    )
      return;
    // Only the commission in the address travels: the course's single group is implicit.
    await this.navigateContext(id, this.routeContext().get('group') ?? '');
  }

  async onCommissionChange(groupId: string): Promise<void> {
    const visible = roadmapsVisibleToGroup(this.roadmaps.value() ?? [], groupId || null);
    const fallback =
      visible.find(roadmap => roadmap.roadmapId === this.activeRoadmapId()) ??
      visible.find(roadmap => roadmap.isPrimary) ??
      visible[0];
    await this.navigateContext(fallback?.roadmapId ?? '', groupId);
  }

  private async navigateContext(id: string, groupId: string): Promise<void> {
    const changesRoadmap = !!id && id !== this.activeRoadmapId();
    if (changesRoadmap && !(await this.canLeave())) {
      this.restoreContextControls();
      return;
    }
    const navigated = await this.router.navigate([], {
      relativeTo: this.route,
      queryParams: {
        group: groupId || null,
        roadmap: id && id !== this.primaryRoadmapId() ? id : null,
        ...(changesRoadmap ? { node: null } : {}),
      },
      queryParamsHandling: 'merge',
    });
    if (!navigated) {
      this.restoreContextControls();
      return;
    }
    if (changesRoadmap) this.resetRoadmapContext();
  }

  private restoreContextControls(): void {
    this.host.nativeElement
      .querySelectorAll<HTMLSelectElement>('.context-select select')
      .forEach(select => {
        select.value = select.closest('.roadmap-select')
          ? this.activeRoadmapId()
          : this.selectedGroupId();
      });
  }

  private resetRoadmapContext(): void {
    this.selectedId.set(null);
    this.selectedUnitId.set(null);
    this.selectedRelationKey.set(null);
    this.creationContext.set(null);
    this.repositoryDrawerUnitId.set(null);
    this.batchActive.set(false);
    this.batchSources.set([]);
    this.batchTarget.set(null);
    this.cancelPending(false);
    this.contextualPanelOpen.set(false);
  }

  readonly isOwnRoadmap = computed(() => {
    const selected = this.store.roadmapId();
    const roadmaps = this.roadmaps.value() ?? [];
    const roadmap = selected
      ? roadmaps.find(item => item.roadmapId === selected)
      : roadmaps.find(item => item.isPrimary);
    return roadmap?.sectionSource === 'OWN';
  });

  /** Opens the course in the store and keeps the workspace measured as the page renders. */
  constructor() {
    let previousRoadmap = this.routeContext().get('roadmap');
    effect(() => {
      const roadmap = this.routeContext().get('roadmap');
      if (roadmap !== previousRoadmap) {
        previousRoadmap = roadmap;
        untracked(() => this.resetRoadmapContext());
      }
    });
    // A no-op when the course editor shell already opened this course; a direct link opens it.
    effect(() => {
      const course = this.courseCohortId();
      if (course)
        untracked(() => {
          this.store.ensureOpen(course);
          // The write role decides whether «Nueva sección» is offered, like in the General view.
          this.cohortContext.loadCohort(course);
        });
    });
    // The commission picked in the address also filters the nodes, not only the roadmaps: with a
    // single roadmap it is the only way to see what one commission gets. It waits for the store to
    // hold the course, since opening another course clears the filter.
    effect(() => {
      const course = this.store.courseCohortId();
      const group = this.routeContext().get('group');
      if (course) untracked(() => this.store.filterByGroup(group));
    });
    // The store outlives the page: the other screens of the course read the whole roadmap again.
    inject(DestroyRef).onDestroy(() => this.store.filterByGroup(null));
    effect(() => {
      const userId = this.tokenStore.userId();
      if (!userId) return;
      untracked(() => this.restorePanelPreferences(userId));
    });
    effect(() => {
      const requested = this.requestedNode();
      const nodes = this.nodes();
      if (
        !this.initialRequestedNodeOpened &&
        requested &&
        nodes.some(node => node.id === requested)
      ) {
        this.initialRequestedNodeOpened = true;
        untracked(() => {
          this.onSelectNode({ id: requested });
          afterNextRender(() => this.graphCanvas()?.focusElement({ id: requested, kind: 'node' }), {
            injector: this.injector,
          });
        });
      } else if (
        !this.initialRequestedNodeOpened &&
        requested &&
        this.store.sectionById(requested)
      ) {
        this.initialRequestedNodeOpened = true;
        untracked(() => {
          this.onSelectUnit(requested);
          this.announce('graphEditor.save.saved');
          afterNextRender(
            () => this.graphCanvas()?.focusElement({ id: requested, kind: 'section' }),
            { injector: this.injector },
          );
        });
      }
    });
    // Back from the resource wizard page after «Eliminar recurso»: open the graph's node removal
    // flow (which checks dependents before confirming deletion).
    effect(() => {
      const nodes = this.nodes();
      const key = (history.state as { removeRowKey?: string } | null)?.removeRowKey;
      if (!key || !nodes.some(node => node.id === key)) return;
      history.replaceState({ ...(history.state as object), removeRowKey: undefined }, '');
      untracked(() => this.nodeAction({ id: key, action: 'delete' }));
    });
    // After each render where something above the workspace may have changed its height.
    afterRenderEffect(() => {
      this.store.roadmapStatus();
      this.pending();
      this.nodes();
      this.measureWorkspace();
    });
  }

  // ---------------------------------------------------------------------------------------------
  // Workspace: the map fills the window below the tools; the inspector can fold away.
  // ---------------------------------------------------------------------------------------------

  /** The row with the map and the inspector, measured so it fills the window below it. */
  private readonly workspace = viewChild<ElementRef<HTMLElement>>('workspace');
  private readonly graphCanvas = viewChild(LearningMapCanvasComponent);

  /**
   * Height below the tools with room to use the map; the page may scroll on shorter screens.
   * `null` on narrow screens, where the panels use overlays.
   */
  readonly workspaceHeight = signal<number | null>(null);
  readonly structureWidth = signal(this.loadStructureWidth());
  readonly resizingStructure = signal(false);
  private structureDrag: { pointerId: number; startX: number; startWidth: number } | null = null;

  structureMinWidth(): number {
    return this.rootFontSize() * 12;
  }

  structureMaxWidth(): number {
    return Math.max(
      this.structureMinWidth(),
      Math.min(this.rootFontSize() * 32, window.innerWidth * 0.45),
    );
  }

  private rootFontSize(): number {
    return typeof window === 'undefined'
      ? 16
      : Number.parseFloat(getComputedStyle(document.documentElement).fontSize) || 16;
  }

  private clampStructureWidth(width: number): number {
    if (typeof window === 'undefined') return width;
    return Math.round(
      Math.max(this.structureMinWidth(), Math.min(this.structureMaxWidth(), width)),
    );
  }

  private loadStructureWidth(): number {
    const fallback = this.rootFontSize() * 14.75;
    try {
      const saved = localStorage.getItem('roadmap.graphEditor.structureWidth');
      const width = saved === null ? fallback : Number(saved);
      return this.clampStructureWidth(Number.isFinite(width) && width > 0 ? width : fallback);
    } catch {
      return this.clampStructureWidth(fallback);
    }
  }

  private setStructureWidth(width: number): void {
    const clamped = this.clampStructureWidth(width);
    this.structureWidth.set(clamped);
    try {
      localStorage.setItem('roadmap.graphEditor.structureWidth', String(clamped));
    } catch {
      // Storage may be unavailable in private browsing.
    }
  }

  startStructureResize(event: PointerEvent): void {
    if (event.button !== 0) return;
    (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
    this.structureDrag = {
      pointerId: event.pointerId,
      startX: event.clientX,
      startWidth: this.structureWidth(),
    };
    this.resizingStructure.set(true);
    event.preventDefault();
  }

  moveStructureResize(event: PointerEvent): void {
    const drag = this.structureDrag;
    if (drag?.pointerId === event.pointerId)
      this.setStructureWidth(drag.startWidth + event.clientX - drag.startX);
  }

  endStructureResize(event: PointerEvent): void {
    if (this.structureDrag?.pointerId !== event.pointerId) return;
    this.structureDrag = null;
    this.resizingStructure.set(false);
    const target = event.currentTarget as HTMLElement;
    if (target.hasPointerCapture(event.pointerId)) target.releasePointerCapture(event.pointerId);
  }

  onStructureResizeKeydown(event: KeyboardEvent): void {
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
    event.preventDefault();
    event.stopPropagation();
    this.setStructureWidth(
      this.structureWidth() + (event.key === 'ArrowLeft' ? -1 : 1) * (event.shiftKey ? 64 : 16),
    );
  }

  resetStructureWidth(): void {
    this.setStructureWidth(this.rootFontSize() * 14.75);
  }

  readonly nodeShape = signal<NodeShape>('card');
  readonly nodeShapeOptions = computed<GenericSelectOption[]>(() => [
    { value: 'card', label: this.i18n.t('graphEditor.nodeShape.card') },
    { value: 'circle', label: this.i18n.t('graphEditor.nodeShape.circle') },
  ]);

  setNodeShape(value: string): void {
    if (value !== 'card' && value !== 'circle') return;
    this.nodeShape.set(value);
    this.savePanelPreferences();
    this.announce('graphEditor.nodeShape.changed', {
      shape: this.i18n.t(`graphEditor.nodeShape.${value}`),
    });
  }

  readonly isMobile = signal(
    typeof window !== 'undefined' && !!window.matchMedia?.('(max-width: 767px)').matches,
  );
  readonly mobilePanel = signal<'tree' | 'inspector' | null>(null);
  /** On desktop the edge arrows fold each column away; mobile opens them as drawers. */
  readonly treeCollapsed = signal(false);
  readonly sidePanelCollapsed = signal(false);
  readonly treeVisible = computed(() =>
    this.isMobile() ? this.mobilePanel() === 'tree' : !this.treeCollapsed(),
  );
  private readonly contextualPanelOpen = signal(false);
  private initialRequestedNodeOpened = false;
  readonly inspectorOpen = computed(() =>
    this.isMobile() ? this.mobilePanel() === 'inspector' : !this.sidePanelCollapsed(),
  );

  private openContextualPanel(): void {
    this.contextualPanelOpen.set(true);
    if (this.isMobile()) this.mobilePanel.set('inspector');
  }

  closeMobilePanel(panel: 'tree' | 'inspector'): void {
    if (this.mobilePanel() !== panel) return;
    this.mobilePanel.set(null);
    if (panel === 'inspector') this.contextualPanelOpen.set(false);
  }

  private restorePanelPreferences(userId: string): void {
    this.treeCollapsed.set(false);
    this.sidePanelCollapsed.set(false);
    this.nodeShape.set('card');
    try {
      const value = localStorage.getItem(`roadmap.panels.${userId}`);
      if (!value) return;
      const parsed: unknown = JSON.parse(value);
      if (typeof parsed !== 'object' || !parsed) return;
      const state = parsed as Record<string, unknown>;
      if (typeof state['tree'] === 'boolean') this.treeCollapsed.set(state['tree']);
      if (typeof state['side'] === 'boolean') this.sidePanelCollapsed.set(state['side']);
      if (state['nodeShape'] === 'circle') this.nodeShape.set('circle');
    } catch {
      /* Storage can be unavailable. */
    }
  }

  private savePanelPreferences(): void {
    const userId = this.tokenStore.userId();
    if (!userId) return;
    try {
      localStorage.setItem(
        `roadmap.panels.${userId}`,
        JSON.stringify({
          tree: this.treeCollapsed(),
          side: this.sidePanelCollapsed(),
          nodeShape: this.nodeShape(),
        }),
      );
    } catch {
      /* The current session keeps its preference without storage. */
    }
  }

  toggleTreePanel(): void {
    if (this.isMobile()) {
      this.mobilePanel.set(this.mobilePanel() === 'tree' ? null : 'tree');
      return;
    }
    this.treeCollapsed.update(value => !value);
    this.savePanelPreferences();
    this.announce(
      this.treeCollapsed()
        ? 'graphEditor.panels.treeClosedStatus'
        : 'graphEditor.panels.treeOpenStatus',
    );
    this.focusAfterRender(this.treeCollapsed() ? '.tree-toggle' : '.tree-close');
  }

  /** Escape event already claimed by an open overlay on `document:keydown`, skipped on `window`. */
  private escapeBlockedByOverlay: KeyboardEvent | null = null;

  /**
   * Snapshots whether an overlay was open when Escape reached `document`, before overlay listeners
   * close themselves on the same event, so one Escape closes only the overlay and never also
   * clears the graph selection.
   */
  onDocumentKeydown(event: KeyboardEvent): void {
    if (event.key !== 'Escape') return;
    const target = event.target instanceof Element ? event.target : null;
    if (this.hasOpenOverlay(target)) this.escapeBlockedByOverlay = event;
  }

  onPanelKeydown(event: KeyboardEvent): void {
    if (event.ctrlKey || event.altKey || event.metaKey || event.shiftKey || event.defaultPrevented)
      return;
    const target = event.target instanceof Element ? event.target : null;
    if (
      target?.closest('input, textarea, select, [contenteditable]:not([contenteditable="false"])')
    )
      return;
    if (event.key === 'Escape') {
      if (this.escapeBlockedByOverlay === event) {
        this.escapeBlockedByOverlay = null;
        return;
      }
      if (this.hasOpenOverlay(target)) return;
      if (this.batchActive()) {
        event.preventDefault();
        this.cancelBatch();
        this.mobilePanel.set(null);
        return;
      }
      if (this.pending()) {
        event.preventDefault();
        this.cancelPending();
        this.mobilePanel.set(null);
        return;
      }
      if (this.selectedRelationKey() || this.selectedId() || this.selectedUnitId()) {
        event.preventDefault();
        this.clearSelectionToCanvas();
      }
      return;
    }
    if (event.key === '[') {
      event.preventDefault();
      this.toggleTreePanel();
    }
    if (event.key === ']') {
      event.preventDefault();
      this.toggleInspector();
    }
  }

  /** Whether a modal, drawer, menu or popover is currently open and owns Escape. */
  private hasOpenOverlay(target: Element | null): boolean {
    if (
      this.creationContext() ||
      this.biomeDialogOpen() ||
      this.moveDialogOpen() ||
      this.confirmRemoveRelation() ||
      this.confirmLeave() ||
      this.deletingSectionId() ||
      this.ownSectionEditing() ||
      this.managedDeleting() ||
      this.repositoryDrawerUnitId() ||
      this.showNodeDeleteDialog()
    ) {
      return true;
    }
    const targetOverlay = target?.closest(
      '[role="dialog"], [role="alertdialog"], [role="menu"], dialog[open]',
    );
    if (targetOverlay && this.isOverlayElement(targetOverlay)) {
      return true;
    }
    return Array.from(
      document.querySelectorAll(
        '[role="dialog"]:not([hidden]), [role="alertdialog"]:not([hidden]), [role="menu"]:not([hidden]), dialog[open]',
      ),
    ).some(el => this.isOverlayElement(el));
  }

  /**
   * True when `el` is an overlay (modal, menu, confirm dialog, or another drawer) rather than the
   * mobile structure/inspector panel or the pending-relation quick picker, which are handled by
   * canvas Escape directly.
   */
  private isOverlayElement(el: Element): boolean {
    if (el.getAttribute('role') !== 'dialog') return true;
    if (el.classList.contains('relation-popover')) return false;
    const drawer = el.closest('generic-drawer');
    if (!drawer || (drawer.id !== 'graph-structure' && drawer.id !== 'graph-panel')) {
      return true;
    }
    return drawer.querySelector('[role="dialog"]') !== el;
  }

  /** Clears the current node/section/relation selection, closes the contextual panel, and focuses the canvas. */
  private clearSelectionToCanvas(): void {
    this.selectedRelationKey.set(null);
    this.confirmRemoveRelation.set(false);
    this.selectedId.set(null);
    this.selectedUnitId.set(null);
    this.contextualPanelOpen.set(false);
    this.mobilePanel.set(null);
    afterNextRender(() => this.graphCanvas()?.focusViewport(), { injector: this.injector });
  }

  /**
   * Recomputes `workspaceHeight` on window resize (host listener) and after renders that may move
   * the workspace, accounting for the shell padding and retaining a usable minimum height.
   */
  measureWorkspace(): void {
    this.structureWidth.set(this.clampStructureWidth(this.structureWidth()));
    const mobile = !!window.matchMedia?.('(max-width: 767px)').matches;
    if (mobile !== this.isMobile()) {
      this.isMobile.set(mobile);
      this.mobilePanel.set(null);
    }
    const element = this.workspace()?.nativeElement;
    if (!element) return;
    // Narrow screens use overlay panels and let the page scroll normally.
    if (this.isMobile()) {
      this.workspaceHeight.set(null);
      return;
    }
    const top = element.getBoundingClientRect().top + window.scrollY;
    const main = element.closest('main');
    const bottomPadding = main ? Number.parseFloat(getComputedStyle(main).paddingBottom) || 0 : 0;
    this.workspaceHeight.set(
      Math.max(560, Math.floor(window.innerHeight - top - bottomPadding - 12)),
    );
  }

  /**
   * The inspector's top-right button and the floating «Inspector» button: folds or opens the
   * column by hand, then focuses the button that undoes it, so focus never stays on a hidden
   * element.
   */
  toggleInspector(): void {
    if (this.isMobile()) {
      this.mobilePanel.set(this.mobilePanel() === 'inspector' ? null : 'inspector');
      return;
    }
    const close = this.inspectorOpen();
    this.sidePanelCollapsed.set(close);
    this.contextualPanelOpen.set(false);
    this.savePanelPreferences();
    this.announce(
      close ? 'graphEditor.panels.sideClosedStatus' : 'graphEditor.panels.sideOpenStatus',
    );
    this.focusAfterRender(close ? '.inspector-open' : '.inspector-close');
  }

  // ---------------------------------------------------------------------------------------------
  // Toolbar: presentation state only, never domain state.
  // ---------------------------------------------------------------------------------------------

  /** «Seleccionar / Relacionar»; the canvas shows the drag handles in `connect`. */
  readonly mode = signal<EditorMode>('select');
  /** «Ver»: every relation, only REQUIRES ones or only informational ones. */
  readonly relationFilter = signal<EditorRelationFilter>('all');
  /** «Mostrar relaciones ocultas»: relations saved as not visible are drawn too, marked hidden. */
  readonly showHidden = signal(true);

  /** Options of the «Ver» select. */
  readonly filterOptions = computed<GenericSelectOption[]>(() => [
    { value: 'all', label: this.i18n.t('graphEditor.filter.all') },
    { value: 'requires', label: this.i18n.t('graphEditor.filter.requires') },
    { value: 'info', label: this.i18n.t('graphEditor.filter.info') },
  ]);

  /**
   * Every createable type with its translated name; REQUIRES reads «Requiere · bloquea». The
   * current template does not bind it: the new relation view uses `pendingTypeOptions`.
   */
  readonly relationTypeOptions = computed<GenericSelectOption[]>(() =>
    CREATEABLE_RELATION_TYPES.map(type => ({
      value: type,
      label: this.i18n.t(
        type === 'REQUIRES' ? 'graphEditor.pending.requiresType' : CATALOG_RELATION_LABEL_KEY[type],
      ),
    })),
  );

  /**
   * The mode segmented control; any value other than `connect` means select. Leaving «Relacionar»
   * drops a pending relation without its own announcement, since the mode change is announced.
   */
  setMode(value: string): void {
    const next: EditorMode = value === 'connect' ? 'connect' : 'select';
    this.mode.set(next);
    if (next === 'select') this.cancelPending(false);
    this.announce(
      next === 'connect' ? 'graphEditor.announce.connectOn' : 'graphEditor.announce.connectOff',
    );
  }

  /** The «Ver» select; a value outside the three filters is ignored. */
  setFilter(value: string): void {
    if (value === 'all' || value === 'requires' || value === 'info') this.relationFilter.set(value);
  }

  // ---------------------------------------------------------------------------------------------
  // Graph projection.
  // ---------------------------------------------------------------------------------------------

  /**
   * Every editable node, unit by unit in display order, derived again on each store reload. With
   * none, the page shows the empty callout instead of the map.
   */
  readonly nodes = computed<EditorNode[]>(() => editorNodesOf(this.store.sections()));

  /** Editable nodes by id: names, types, units and mandatory flags. */
  private readonly nodesById = computed(() => editorNodesByIdOf(this.nodes()));

  /**
   * Every saved activity by id, subsections included: the source of saved rules, and of the names
   * of referenced nodes that are not editable.
   */
  private readonly activities = computed(() => editorActivitiesByIdOf(this.store.sections()));

  /**
   * Every relation the editor knows, before the toolbar filter: REQUIRES derived from saved rules,
   * then the informational ones with their own ids. Duplicate checks and selection look here.
   */
  readonly relations = computed<EditorRelation[]>(() =>
    editorRelationsOf(
      this.store.sections(),
      this.store.connections(),
      this.store.roadmap()?.relations ?? [],
    ),
  );

  /**
   * Relations after «Ver» and «Mostrar relaciones ocultas»: what the map draws and «Conexiones»
   * lists. Presentation only; nothing here edits a relation.
   */
  readonly shownRelations = computed(() =>
    visibleEditorRelations(this.relations(), this.relationFilter(), this.showHidden()),
  );

  /**
   * Directed pairs of the shown relations, one per pair (parallel ones collapse here). Read by the
   * specs; the canvas draws `canvasRelations`, which keeps parallel relations apart.
   */
  readonly graphEdges = computed(() => editorGraphEdgesOf(this.shownRelations()));

  /**
   * Bands of the canvas: every unit, empty ones too, with each card's rule in words. A drafted rule
   * wins over the saved one, and `draft` marks the cards with unsaved rule changes.
   */
  readonly canvasUnits = computed<LearningMapUnit[]>(() => {
    const byId = this.nodesById();
    const drafts = this.drafts();
    return editorCanvasUnitsOf(this.store.sections(), byId, regionThemeOf, node => {
      const id = node.id;
      const draft = drafts.get(id) ?? this.savedDraftOf(id);
      return {
        id,
        name: node.name,
        typeLabel: this.typeLabel(node),
        glyph: nodeGlyphOf(node.type),
        landmark: isLandmarkType(node.type),
        optional: !node.mandatory,
        summary: draft
          ? requirementSummary(draft, ref => this.nameOf(ref), this.summaryWords())
          : '',
        draft: drafts.has(id),
      };
    });
  });

  /** Unit rules between regions: they order the regions on the map. */
  readonly regionLinks = computed(() => editorRegionLinksOf(this.store.sections()));

  /** Relations as the canvas draws them: line style, direction and translated label. */
  readonly canvasRelations = computed<LearningMapRelation[]>(() =>
    editorCanvasRelationsOf(
      this.shownRelations(),
      relation => RELATION_LINE_STYLE[relation.type],
      relation => this.i18n.t(CATALOG_RELATION_LABEL_KEY[relation.type]),
      relation => this.relationText(relation),
      label => this.i18n.t('graphEditor.relations.hidden', { text: label }),
    ),
  );

  /** Relations of the active node, listed in its inspector: the keyboard way to every arrow. */
  readonly ownerRelationRows = computed(() =>
    editorOwnerRelationRowsOf(this.relationRows(), this.selectedId()),
  );

  /** «Conexiones» folds away by default; the teacher's choice stays while moving between nodes. */
  readonly connectionsOpen = signal(false);

  /** Arrows that end on the active node: what it needs or what points to it. */
  readonly incomingRows = computed(() => {
    const id = this.selectedId();
    return this.ownerRelationRows()
      .filter(row => row.relation.targetId === id)
      .map(row => this.connectionRow(row.relation, row.relation.sourceId, row.text));
  });

  /** Arrows that leave the active node: what it unlocks or points to. */
  readonly outgoingRows = computed(() => {
    const id = this.selectedId();
    // A relation from the node to itself is already listed once, under «Entrantes».
    return this.ownerRelationRows()
      .filter(row => row.relation.sourceId === id && row.relation.targetId !== id)
      .map(row => this.connectionRow(row.relation, row.relation.targetId, row.text));
  });

  /** A compact row: the other node and the type; the full sentence stays for screen readers. */
  private connectionRow(
    relation: EditorRelation,
    otherId: string,
    text: string,
  ): NodeConnectionRow {
    const own = relation.label?.trim() ? relation.label : '';
    return {
      relation,
      name: this.nameOf(
        otherId,
        otherId === relation.sourceId ? relation.sourceKind : relation.targetKind,
      ),
      type: own || this.i18n.t(CATALOG_RELATION_LABEL_KEY[relation.type]),
      text,
    };
  }

  /**
   * Region shown in the inspector after its name is pressed on the map. Cleared by selecting a
   * node or an arrow; while set, the canvas highlights the region instead of the node.
   */
  readonly selectedUnitId = signal<string | null>(null);

  /**
   * The unit view: name, biome icon and label, position among the units (from 1) and node count.
   * `null` when nothing is selected or the id is no longer a unit.
   */
  readonly selectedSectionDetails = computed(() =>
    withSubsections(this.store.sections()).find(section => section.id === this.selectedUnitId()),
  );
  readonly selectedSectionAccent = computed(() => {
    const accent = regionThemeOf(this.selectedSectionDetails()?.biome).accent;
    return accent === 'neutral' ? null : accent === 'warning' ? 'gold' : accent;
  });

  readonly selectedUnit = computed(() => {
    return editorSelectedUnitOf(
      withSubsections(this.store.sections()),
      this.selectedUnitId(),
      regionThemeOf,
      biome => this.i18n.t(BIOME_LABEL[biome].label),
    );
  });

  /**
   * A region's name on the map, and the unit view's back arrow: toggles the unit view. An open
   * relation view closes without moving focus.
   */
  onSelectUnit(unitId: string): void {
    if (this.batchActive()) {
      this.batchCanvasPick({ id: unitId, kind: 'section' });
      return;
    }
    this.closeEdgeEditor(false);
    this.selectedUnitId.set(this.selectedUnitId() === unitId ? null : unitId);
    if (this.selectedUnitId()) this.openContextualPanel();
    else this.contextualPanelOpen.set(false);
  }

  readonly editingNodeSaving = signal(false);
  readonly deletingNodeId = signal<string | null>(null);
  readonly nodeDeleteError = signal('');
  readonly showNodeDeleteDialog = signal(false);
  /** Confirmation of removing a recovery node: lives stop coming back, so it never goes unasked. */
  readonly recoveryDeleteOpen = signal(false);
  /** Warning of that confirmation; it says so when this is the only recovery node of the course. */
  readonly recoveryDeleteLead = computed(() =>
    this.store.isLastRecoveryNode(this.deletingNodeId() ?? '')
      ? 'roadmapNodes.removeLastRecoveryConfirmLead'
      : 'roadmapNodes.removeRecoveryConfirmLead',
  );
  readonly nodesByIdForDeletion = computed(() => this.nodesById().get(this.deletingNodeId() ?? ''));
  readonly nodeDependents = computed(() => {
    const id = this.deletingNodeId();
    const ids = new Set(
      this.relations()
        .filter(
          relation =>
            relation.kind === 'requires' &&
            relation.sourceKind !== 'section' &&
            relation.targetKind !== 'section' &&
            relation.sourceId === id &&
            relation.targetId !== id,
        )
        .map(relation => relation.targetId),
    );
    return [...ids]
      .map(dependentId => this.nodesById().get(dependentId))
      .filter((node): node is EditorNode => !!node);
  });
  /** Units whose rule requires the node being deleted: they also lose a requirement. */
  readonly sectionDependents = computed(() => {
    const id = this.deletingNodeId();
    const ids = new Set(
      this.relations()
        .filter(
          relation =>
            relation.kind === 'requires' &&
            relation.sourceKind !== 'section' &&
            relation.targetKind === 'section' &&
            relation.sourceId === id,
        )
        .map(relation => relation.targetId),
    );
    return [...ids]
      .map(unitId => this.store.sectionById(unitId))
      .filter((section): section is Section => !!section);
  });
  /** Everything whose rule needs the node, in the order the deletion dialog lists it. */
  readonly deleteDependents = computed(() => [
    ...this.nodeDependents().map(node => ({
      owner: 'node' as const,
      id: node.id,
      name: node.name,
    })),
    ...this.sectionDependents().map(unit => ({
      owner: 'section' as const,
      id: unit.id,
      name: unit.name,
    })),
  ]);
  readonly nodeMenus = computed<ReadonlyMap<string, GenericMenuItem[]>>(() => {
    this.i18n.lang();
    const menus = new Map<string, GenericMenuItem[]>();
    for (const section of this.allSections()) {
      const nodes = section.activities.filter(isEditableActivity);
      nodes.forEach((node, index) => {
        const ids = [
          'edit',
          'change',
          'rule',
          'move',
          ...(index > 0 ? ['up'] : []),
          ...(index < nodes.length - 1 ? ['down'] : []),
          'delete',
        ];
        menus.set(
          node.id,
          ids.map(id => ({ id, label: this.i18n.t(`graphEditor.nodeActions.${id}`) })),
        );
      });
    }
    return menus;
  });
  nodeAction(request: { id: string; action: string }): void {
    if (
      !this.nodeMenus()
        .get(request.id)
        ?.some(item => item.id === request.action) ||
      this.editingNodeSaving() ||
      this.moveSectionBusy()
    )
      return;
    const node = this.nodesById().get(request.id);
    if (!node) return;
    this.selectedUnitId.set(null);
    this.selectedId.set(request.id);
    this.creationContext.set(null);
    if (request.action !== 'edit' && request.action !== 'change') this.openContextualPanel();
    if (request.action === 'rule') {
      this.openRules('node', node.id);
    } else if (request.action === 'edit') {
      this.editNodeFromGraph(node);
    } else if (request.action === 'change') {
      this.navigateNodeEdit(node, true);
    } else if (request.action === 'delete') {
      this.nodeDeleteError.set('');
      this.deletingNodeId.set(node.id);
      if (this.deleteDependents().length) this.showNodeDeleteDialog.set(true);
      else if (this.isRecoveryActivity(node)) this.recoveryDeleteOpen.set(true);
      else this.deleteNode();
    } else if (request.action === 'move') {
      this.captureDialogOrigin();
      this.moveSectionError.set('');
      this.moveDialogOpen.set(true);
    } else this.moveSelectedActivity(request.action === 'up' ? -1 : 1);
  }

  /**
   * Mirrors the simple view (`RoadmapSectionNodesComponent.edit`): a reading node linked to a
   * file, link, video or text resource opens `ResourceWizard` in edit mode; repositories,
   * challenges and other nodes keep `navigateNodeEdit`.
   */
  private editNodeFromGraph(node: EditorNode): void {
    const activity = this.activities().get(node.id);
    const content = activity ? this.resourceContentOf(activity) : undefined;
    if (activity && content && content.type !== 'GITHUB_REPO') {
      this.openResourceEdit(node, activity, content);
      return;
    }
    if (activity?.type === 'theory' && activity.contentId && this.cohortContents.isLoading()) {
      // error-toast-exempt: falls back to the node edit page if the lookup fails
      this.contentService.getContent(activity.contentId).subscribe({
        next: fetched => {
          if (fetched.type !== 'GITHUB_REPO') this.openResourceEdit(node, activity, fetched);
          else this.navigateNodeEdit(node, false);
        },
        error: () => this.navigateNodeEdit(node, false),
      });
      return;
    }
    this.navigateNodeEdit(node, false);
  }

  private resourceContentOf(activity: Activity): CourseContent | undefined {
    if (activity.type !== 'theory') return undefined;
    if (activity.contentId) return this.cohortContentsById().get(activity.contentId);
    if (!activity.resourceUrl) return undefined;
    return this.readyCohortContents().find(
      content =>
        content.type !== 'FILE' &&
        content.type !== 'HTML_INTERACTIVE' &&
        content.type !== 'GITHUB_REPO' &&
        content.externalUrl === activity.resourceUrl,
    );
  }

  private openResourceEdit(node: EditorNode, activity: Activity, content: CourseContent): void {
    const unit = this.store.sectionById(node.unitId);
    if (!unit) return;
    const descriptor = wizardContentDescriptorOf(content);
    this.goToResourceWizard(
      unit,
      buildResourceEditTarget({
        rowKey: activity.id,
        contentId: content.id,
        title: content.title,
        kind: descriptor.kind,
        url: content.externalUrl,
        richContentFormat: descriptor.richContentFormat,
        indexing: descriptor.indexing,
        node: activity,
        unitActivities: unit.activities,
        prerequisiteIds: prerequisitesOf(this.store.connections(), activity.id),
        canPrecede: canBePrerequisite,
      }),
    );
  }

  private navigateNodeEdit(node: EditorNode, change: boolean): void {
    const unit = this.store.sectionById(node.unitId);
    const kind = node.type === 'theory' || node.type === 'milestone' ? 'content' : 'challenge';
    const sectionId = unit?.courseSectionId;
    void this.router.navigate(
      [
        '/courses',
        this.courseCohortId(),
        'general',
        ...(sectionId ? ['sections', sectionId] : []),
        kind,
        node.id,
        'edit',
      ],
      {
        queryParams: {
          nodeUnitId: node.unitId,
          roadmapId: this.store.roadmapId(),
          group: this.selectedGroupId() || undefined,
          returnUrl: this.router.url,
          ...(change && kind === 'challenge' ? { stepStart: 'challenge' } : {}),
        },
      },
    );
  }

  /** The editor's node card carries no lives policy: it is read from the unit that holds it. */
  private isRecoveryActivity(node: EditorNode): boolean {
    const activity = this.store.sectionById(node.unitId)?.activities.find(a => a.id === node.id);
    return !!activity && isRecoveryNode(activity);
  }

  cancelNodeDelete(): void {
    if (this.editingNodeSaving()) return;
    this.showNodeDeleteDialog.set(false);
    this.recoveryDeleteOpen.set(false);
    this.deletingNodeId.set(null);
  }

  editNodeDependents(): void {
    const id = this.deletingNodeId();
    const dependents = this.deleteDependents();
    if (!id || !dependents.length || this.editingNodeSaving()) return;
    const back = this.router.createUrlTree([], {
      relativeTo: this.route,
      queryParams: { select: id, roadmap: this.store.roadmapId() },
      queryParamsHandling: 'merge',
    });
    const first = dependents.reduceRight<UrlTree>(
      (next, dependent) =>
        this.router.createUrlTree(
          ['/roadmap/teacher/course', this.courseCohortId(), 'requirements'],
          {
            queryParams: {
              owner: dependent.owner,
              id: dependent.id,
              roadmap: this.store.roadmapId(),
              returnUrl: this.router.serializeUrl(next),
            },
          },
        ),
      back,
    );
    this.showNodeDeleteDialog.set(false);
    void this.router.navigateByUrl(first).then(navigated => {
      if (!navigated) this.showNodeDeleteDialog.set(true);
    });
  }

  deleteNode(): void {
    const id = this.deletingNodeId();
    const node = this.nodesById().get(id ?? '');
    if (!id || !node || this.editingNodeSaving()) return;
    this.editingNodeSaving.set(true);
    this.store.removeActivity(
      node.unitId,
      id,
      () =>
        this.store.reloadConfirmed(
          () => {
            this.editingNodeSaving.set(false);
            this.deletingNodeId.set(null);
            this.showNodeDeleteDialog.set(false);
            this.selectedId.set(null);
            this.announce('graphEditor.nodeActions.deleted');
            this.focusAfterRender(
              `[data-section="${CSS.escape(node.unitId)}"], [data-tree-id="${CSS.escape(node.unitId)}"]`,
            );
          },
          () => {
            this.editingNodeSaving.set(false);
            this.liveAlert.set(this.i18n.t('graphEditor.save.refreshFailed'));
          },
        ),
      error => {
        this.editingNodeSaving.set(false);
        this.nodeDeleteError.set(
          roadmapErrorMessage(
            error,
            this.i18n.t('graphEditor.nodeActions.deleteFailed'),
            this.i18n,
          ),
        );
        this.liveAlert.set(this.nodeDeleteError());
      },
    );
  }

  readonly biomeDialogOpen = signal(false);
  readonly biomeDraft = signal('Forest');
  readonly moveDialogOpen = signal(false);
  private dialogOrigin: HTMLElement | null = null;

  private captureDialogOrigin(): void {
    this.dialogOrigin =
      document.activeElement instanceof HTMLElement ? document.activeElement : null;
  }

  closeEditDialog(kind: 'biome' | 'move'): void {
    if (this.sectionActionBusy() || this.moveSectionBusy()) return;
    if (kind === 'biome') this.biomeDialogOpen.set(false);
    else this.moveDialogOpen.set(false);
    const origin = this.dialogOrigin;
    this.dialogOrigin = null;
    afterNextRender(() => origin?.isConnected && origin.focus(), { injector: this.injector });
  }

  readonly sectionActionBusy = signal(false);
  /** OWN-roadmap unit being edited in `SectionFormModalComponent` (mirrors simple view). */
  readonly ownSectionEditing = signal<SectionResponse | null>(null);
  readonly deletingSectionId = signal<string | null>(null);
  readonly sectionMenus = computed<ReadonlyMap<string, GenericMenuItem[]>>(() => {
    this.i18n.lang();
    const menus = new Map<string, GenericMenuItem[]>();
    const visit = (sections: readonly Section[], depth: number): void => {
      const siblings = [...sections].sort((a, b) => a.order - b.order);
      siblings.forEach(section => {
        const items: GenericMenuItem[] = [];
        const add = (id: string): void => {
          items.push({ id, label: this.i18n.t(`graphEditor.sectionActions.${id}`) });
        };
        add('biome');
        if (isSectionManagedInCourses(section) || this.isOwnRoadmap()) {
          add('edit');
          if (depth < 5) add('add');
          add(section.visible === false ? 'show' : 'hide');
          add('delete');
        }
        menus.set(section.id, items);
        visit(section.subsections ?? [], depth + 1);
      });
    };
    visit(this.store.sections(), 1);
    return menus;
  });

  sectionAction(request: { id: string; action: string }): void {
    const section = this.store.sectionById(request.id);
    if (
      !section ||
      this.sectionActionBusy() ||
      !this.sectionMenus()
        .get(request.id)
        ?.some(item => item.id === request.action)
    )
      return;
    this.selectedId.set(null);
    this.selectedUnitId.set(request.id);
    this.openContextualPanel();
    if (request.action === 'biome') {
      this.captureDialogOrigin();
      this.biomeDraft.set(section.biome ?? 'Forest');
      this.biomeDialogOpen.set(true);
      return;
    }
    if (request.action === 'edit') {
      this.editSectionFromGraph(section);
      return;
    }
    if (request.action === 'add') {
      this.navigateCreateSubsection(section);
      return;
    }
    if (section.courseSectionId) {
      this.managedSectionAction(section, request.action);
      return;
    }
    switch (request.action) {
      case 'delete':
        this.deletingSectionId.set(section.id);
        break;
      case 'show':
      case 'hide':
        this.sectionActionBusy.set(true);
        this.store.updateSectionVisibility(
          section.id,
          request.action === 'show',
          () => this.sectionActionComplete(section.id),
          () => this.sectionActionFailed(),
        );
        break;
    }
  }

  readonly sectionBiomeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return SELECTABLE_BIOMES.map(value => ({
      value,
      label: this.i18n.t(BIOME_LABEL[value].label),
    }));
  });

  changeSectionBiome(value: string): void {
    const section = this.store.sectionById(this.selectedUnitId() ?? '');
    if (
      !section ||
      this.sectionActionBusy() ||
      !(value in BIOME_LABEL) ||
      value === (section.biome ?? 'Forest')
    )
      return;
    this.sectionActionBusy.set(true);
    this.store.editSection(
      section.id,
      { name: section.name, xpThreshold: section.xpThreshold, biome: value as Biome },
      () => this.sectionActionComplete(section.id, this.biomeDialogOpen() ? 'biome' : undefined),
      () => this.sectionActionFailed(),
    );
  }

  private openRules(owner: 'section' | 'node', id: string): void {
    void this.router.navigate([this.unitRulesLink()], {
      queryParams: {
        owner,
        id,
        returnUrl: this.router.url,
        ...(this.store.roadmapId() ? { roadmap: this.store.roadmapId() } : {}),
      },
    });
  }

  /**
   * Mirrors the simple view (`CohortGeneralPageComponent`): Courses-managed sections navigate to
   * `SectionEditPage`, while OWN-roadmap units edit in `SectionFormModalComponent`.
   */
  private editSectionFromGraph(section: Section, step?: 'general' | 'rules' | 'content'): void {
    const cohortId = this.courseCohortId();
    if (!cohortId) return;
    if (section.courseSectionId) {
      void this.router.navigate(
        ['/courses', cohortId, 'general', 'sections', section.courseSectionId, 'edit'],
        {
          queryParams: {
            returnUrl: this.router.url,
            ...(this.store.roadmapId() ? { roadmapId: this.store.roadmapId() } : {}),
            ...(step ? { stepStart: step } : {}),
          },
        },
      );
      return;
    }
    this.managedError.set('');
    this.ownSectionEditing.set({
      id: section.id,
      courseCohortId: cohortId,
      title: section.name,
      description: '',
      orderIndex: section.order,
      ...(section.parentSectionId ? { parentSectionId: section.parentSectionId } : {}),
      isVisible: section.visible !== false,
      isActive: true,
      activeActivityCount: section.activities.length,
      settings: DEFAULT_SECTION_SETTINGS_RESPONSE,
      createdAt: '',
      updatedAt: '',
    });
  }

  /** Saves an OWN-roadmap section edit from `SectionFormModalComponent` (mirrors simple view). */
  saveOwnSectionEdit(value: SectionFormValue): void {
    const target = this.ownSectionEditing();
    const section = target ? this.store.sectionById(target.id) : undefined;
    if (!target || !section || this.sectionActionBusy()) return;
    this.sectionActionBusy.set(true);
    this.managedError.set('');
    const finish = (): void => {
      this.ownSectionEditing.set(null);
      this.sectionActionComplete(section.id);
    };
    this.store.editSection(
      section.id,
      {
        name: value.title,
        xpThreshold: section.xpThreshold,
        biome: section.biome,
      },
      () => {
        if (value.isVisible !== (section.visible !== false)) {
          this.store.updateSectionVisibility(section.id, value.isVisible, finish, () =>
            this.sectionActionFailed(),
          );
          return;
        }
        finish();
      },
      () => this.sectionActionFailed(),
    );
  }

  readonly managedDeleting = signal<SectionResponse | null>(null);
  readonly managedError = signal('');
  private readonly cohortContext = inject(CohortContextFacade);
  /** Same rule as the General view: a write role on a cohort that is not archived. */
  readonly canCreateSections = computed(
    () =>
      this.cohortContext.cohort()?.id === this.courseCohortId() && this.cohortContext.canWrite(),
  );
  /** Fold of the left pane's structure tree. */
  readonly structureOpen = signal(true);

  readonly manualLayoutKey = computed(() => {
    const user = this.tokenStore.userId();
    const organization = this.tokenStore.organizationId();
    const course = this.courseCohortId();
    const roadmap = this.activeRoadmapId() || this.store.roadmapId();
    return user && organization && course && roadmap
      ? `roadmap.visual-layout.${encodeURIComponent(JSON.stringify([organization, user, course, roadmap]))}`
      : '';
  });

  /** «Nueva sección» (chooser, empty map): navigates to `SubsectionCreatePage` (`kind=section`). */
  openNewSection(): void {
    const cohortId = this.courseCohortId();
    if (!cohortId || !this.canCreateSections() || this.sectionActionBusy()) return;
    void this.router.navigate(['/courses', cohortId, 'general', 'section', 'new'], {
      queryParams: {
        returnUrl: this.router.url,
        ...(this.isOwnRoadmap() && this.store.roadmapId()
          ? { roadmapId: this.store.roadmapId() }
          : {}),
        ...(this.selectedGroupId() ? { group: this.selectedGroupId() } : {}),
      },
    });
  }

  /** «Agregar subsección» (chooser or ⋮ menu): navigates to `SubsectionCreatePage`. */
  private navigateCreateSubsection(unit: Section, context?: LearningMapCreateRequest): void {
    const cohortId = this.courseCohortId();
    if (!cohortId) return;
    const courseSectionId = this.isOwnRoadmap() ? undefined : unit.courseSectionId;
    void this.router.navigate(
      [
        '/courses',
        cohortId,
        'general',
        ...(courseSectionId ? ['sections', courseSectionId] : []),
        'subsection',
        'new',
      ],
      {
        queryParams: {
          nodeUnitId: unit.id,
          roadmapId: this.store.roadmapId(),
          group: this.selectedGroupId() || undefined,
          prerequisiteId: context?.prerequisiteId,
          prerequisiteKind: context?.prerequisiteKind,
          returnUrl: this.router.url,
        },
      },
    );
  }

  private managedSectionAction(section: Section, action: string): void {
    if (!section.courseSectionId) return;
    this.sectionActionBusy.set(true);
    this.managedError.set('');
    this.coursesSections.getAllActiveSections(this.courseCohortId()).subscribe({
      next: sections => {
        const target = sections.find(item => item.id === section.courseSectionId);
        if (!target) {
          this.sectionActionFailed();
          return;
        }
        if (action === 'delete') {
          this.sectionActionBusy.set(false);
          this.managedDeleting.set(target);
          return;
        }
        if (action === 'show' || action === 'hide') {
          this.coursesSections
            .updateSection(target.id, {
              title: target.title,
              description: target.description,
              isVisible: action === 'show',
            })
            .subscribe({
              next: () => this.managedActionComplete(section.id),
              error: () => this.sectionActionFailed(),
            });
          return;
        }
      },
      error: () => this.sectionActionFailed(),
    });
  }

  deleteManagedSection(): void {
    const target = this.managedDeleting();
    const id = this.selectedUnitId();
    if (!target || !id || this.sectionActionBusy()) return;
    this.sectionActionBusy.set(true);
    this.managedError.set('');
    this.coursesSections.deleteSection(target.id).subscribe({
      next: () => {
        this.managedDeleting.set(null);
        this.selectedUnitId.set(null);
        this.managedActionComplete(id);
      },
      error: () => {
        this.sectionActionBusy.set(false);
        this.managedError.set(this.i18n.t('graphEditor.sectionActions.failed'));
      },
    });
  }

  private managedActionComplete(id: string): void {
    this.store.syncSections({
      quiet: true,
      includeSecondary: true,
      onOk: () => this.sectionActionComplete(id),
      onError: () => this.sectionActionFailed(),
    });
  }

  deleteSection(): void {
    const id = this.deletingSectionId();
    if (!id || this.sectionActionBusy()) return;
    this.sectionActionBusy.set(true);
    this.store.removeSection(
      id,
      () => {
        this.deletingSectionId.set(null);
        this.selectedUnitId.set(null);
        this.sectionActionComplete(id);
      },
      () => this.sectionActionFailed(),
    );
  }

  private sectionActionComplete(id: string, dialog?: 'biome'): void {
    this.store.reloadConfirmed(
      () => {
        this.sectionActionBusy.set(false);
        this.announce('graphEditor.sectionActions.saved');
        if (dialog) {
          this.closeEditDialog(dialog);
          return;
        }
        this.focusAfterRender(
          `[data-section="${CSS.escape(id)}"], [data-tree-id="${CSS.escape(id)}"], .tree-toggle`,
        );
      },
      () => this.sectionActionFailed(),
    );
  }

  private sectionActionFailed(): void {
    this.sectionActionBusy.set(false);
    this.liveAlert.set(this.i18n.t('graphEditor.sectionActions.failed'));
  }

  /**
   * An arrow clicked on the map opens the same relation inspector as the list. Unlike a row,
   * pressing the selected arrow again keeps it open; an unknown key is ignored.
   */
  onCanvasRelation(key: string): void {
    const relation = this.relations().find(candidate => candidate.key === key);
    if (!relation) return;
    this.selectedUnitId.set(null);
    if (!this.isSelectedRelation(relation)) this.selectRelation(relation);
    else this.openContextualPanel();
  }

  /** Opens the assistant without navigating away from the graph. */
  onAddNode(): void {
    this.openCreation({});
  }

  openCreation(context: LearningMapCreateRequest): void {
    this.creationTrigger =
      document.activeElement instanceof HTMLElement ? document.activeElement : null;
    this.creationContext.set(context);
    if (context.sectionId) {
      const section = this.nameOf(context.sectionId, 'section');
      if (context.prerequisiteId)
        this.announce('graphEditor.wizard.contextPrerequisite', {
          section,
          prerequisite: this.nameOf(context.prerequisiteId, context.prerequisiteKind ?? 'node'),
        });
      else this.announce('graphEditor.wizard.contextSection', { section });
    } else if (context.prerequisiteId) {
      this.announce('graphEditor.wizard.contextFreePrerequisite', {
        prerequisite: this.nameOf(context.prerequisiteId, context.prerequisiteKind ?? 'node'),
      });
    } else this.announce('graphEditor.connect.createRequested');
    this.store.loadMaterials();
  }

  /** The chooser's pick: opens the same screen or wizard the simple view uses. */
  onCreateChosen(choice: CreateChoice): void {
    const context = this.creationContext();
    if (!context) return;
    if (choice.kind === 'section') {
      this.closeCreation();
      this.openNewSection();
      return;
    }
    const cohortId = this.courseCohortId();
    const unit = this.store.sectionById(choice.sectionId);
    if (!cohortId || !unit) return;
    if (choice.kind === 'resource') {
      this.creationContext.set(null);
      this.goToResourceWizard(unit, null);
      return;
    }
    if (choice.kind === 'repository') {
      this.creationContext.set(null);
      if (!this.isOwnRoadmap() && unit.courseSectionId) {
        void this.router.navigate(
          ['/courses', cohortId, 'general', 'sections', unit.courseSectionId, 'repository'],
          {
            queryParams: {
              returnUrl: this.router.url,
              nodeUnitId: unit.id,
              ...(this.store.roadmapId() ? { roadmapId: this.store.roadmapId() } : {}),
            },
          },
        );
      } else {
        this.repositoryDrawerUnitId.set(unit.id);
      }
      return;
    }
    if (choice.kind === 'subsection') {
      this.creationContext.set(null);
      this.navigateCreateSubsection(unit, context);
      return;
    }
    const courseSectionId = unit.courseSectionId;
    void this.router.navigate(
      [
        '/courses',
        cohortId,
        'general',
        ...(courseSectionId ? ['sections', courseSectionId] : []),
        'challenge',
        'new',
      ],
      {
        queryParams: {
          nodeUnitId: unit.id,
          roadmapId: this.store.roadmapId(),
          group: this.selectedGroupId() || undefined,
          prerequisiteId: context.prerequisiteId,
          prerequisiteKind: context.prerequisiteKind,
          returnUrl: this.router.url,
        },
      },
    );
  }

  /** Unit open in `RepositorySelectionDrawerComponent` for OWN-roadmap units; null when closed. */
  readonly repositoryDrawerUnitId = signal<string | null>(null);

  /** Closes the repository drawer for OWN-roadmap units and refreshes graph + materials. */
  onRepositoryDrawerFinished(): void {
    this.repositoryDrawerUnitId.set(null);
    this.store.reload();
    reloadAfterWrite(this.cohortContents, this.injector);
    this.store.loadMaterials();
    const trigger = this.creationTrigger;
    this.creationTrigger = null;
    afterNextRender(() => trigger?.isConnected && trigger.focus(), { injector: this.injector });
  }

  /** Current rows of `unit`, for the resource wizard's «Así queda» preview panel. */
  private wizardPanelRowsFor(unit: Section): WizardPanelRow[] {
    const contentsById = this.cohortContentsById();
    return unit.activities.filter(isEditableActivity).map(node => {
      const content = node.contentId ? contentsById.get(node.contentId) : undefined;
      const resourceIcon = content ? wizardContentDescriptorOf(content).icon : undefined;
      const prerequisiteNames = node.rule
        ? null
        : prerequisitesOf(this.store.connections(), node.id).map(id => this.nameOf(id));
      return wizardPanelRowOf({
        id: node.id,
        title: node.name,
        icon: wizardNodeIconOf(node, resourceIcon),
        availableFrom: node.availableFrom,
        availableUntil: node.availableUntil,
        prerequisiteNames,
        i18n: this.i18n,
      });
    });
  }

  /**
   * Navigates to the shared resource wizard page to add resources to `unit` or edit one (`edit`).
   * Hands off the unit's preview rows and edit target through `ResourceWizardHandoffService` and
   * router state so reloads keep them, and sets `returnUrl` to the graph URL.
   */
  private goToResourceWizard(unit: Section, edit: ResourceEditTarget | null = null): void {
    const cohortId = this.courseCohortId();
    if (!cohortId) return;
    const courseSectionId = this.isOwnRoadmap() ? '' : (unit.courseSectionId ?? '');
    const handoff: ResourceWizardHandoff = {
      unitRows: this.wizardPanelRowsFor(unit),
      edit,
    };
    this.wizardHandoff.put(handoff);
    void this.router.navigate(
      [
        '/courses',
        cohortId,
        'general',
        ...(courseSectionId ? ['sections', courseSectionId] : []),
        'resource-wizard',
      ],
      {
        queryParams: {
          nodeUnitId: unit.id,
          roadmapId: this.store.roadmapId(),
          group: this.selectedGroupId() || undefined,
          returnUrl: this.router.url,
        },
        state: handoff,
      },
    );
  }

  closeCreation(): void {
    this.creationContext.set(null);
    this.repositoryDrawerUnitId.set(null);
    this.contextualPanelOpen.set(false);
    const trigger = this.creationTrigger;
    afterNextRender(() => trigger?.focus(), { injector: this.injector });
  }

  /**
   * Every shown relation with its sentence: the accessible, typed alternative to the arrows.
   * `ownerRelationRows` keeps the active node's ones for «Conexiones».
   */
  readonly relationRows = computed(() =>
    this.relations()
      .filter(relation => relation.kind === 'requires' || this.shownRelations().includes(relation))
      .map(relation => ({ relation, text: this.relationText(relation) })),
  );

  /** «Entrega final requiere Introducción»; symmetric relations never read as a direction. */
  private relationText(relation: EditorRelation): string {
    const source = this.nameOf(relation.sourceId, relation.sourceKind);
    const target = this.nameOf(relation.targetId, relation.targetKind);
    // A blank own label falls back to the type's name, like an absent one.
    const label = relation.label?.trim()
      ? relation.label
      : this.i18n.t(CATALOG_RELATION_LABEL_KEY[relation.type]);
    const base =
      relation.kind === 'requires'
        ? this.i18n.t('graphEditor.relations.requires', { target, source })
        : relation.type === 'RELATED_TO'
          ? this.i18n.t('graphEditor.relations.symmetric', { source, target, label })
          : this.i18n.t('graphEditor.relations.directed', { source, target, label });
    return relation.visible ? base : this.i18n.t('graphEditor.relations.hidden', { text: base });
  }

  /**
   * Display name of a node: an editable node first, then any activity, then the raw id, so a
   * stale reference still reads as something.
   */
  private nameOf(id: string, kind: 'node' | 'section' = 'node'): string {
    if (kind === 'section') {
      const find = (sections: readonly Section[]): string | undefined => {
        for (const section of sections) {
          if (section.id === id) return section.name;
          const nested = find(section.subsections ?? []);
          if (nested) return nested;
        }
        return undefined;
      };
      return find(this.store.sections()) ?? id;
    }
    return (
      this.nodesById().get(id)?.name ??
      this.activities().get(id)?.name ??
      this.nameOf(id, 'section')
    );
  }

  // ---------------------------------------------------------------------------------------------
  // Active owner and per-owner drafts.
  // ---------------------------------------------------------------------------------------------

  /** Node an entry point asked for, e.g. the course map's «Editar en el mapa de aprendizaje». */
  private readonly requestedNode = toSignal(
    this.route.queryParamMap.pipe(map(params => params.get('select') ?? params.get('node'))),
    {
      initialValue:
        this.route.snapshot.queryParamMap.get('select') ??
        this.route.snapshot.queryParamMap.get('node'),
    },
  );

  /**
   * Graph selection, which is also the panel's owner. Starts on the node asked for by `?node=`,
   * else the first node with a saved rule, else the first node. A reload keeps it while the node
   * still exists. Every per-node signal below (`linkedSignal` on it) resets when it changes.
   */
  readonly selectedId = linkedSignal<EditorNode[], string | null>({
    source: this.nodes,
    computation: (nodes, previous) => {
      if (previous && (previous.value || previous.source.length > 0))
        return previous.value && nodes.some(node => node.id === previous.value)
          ? previous.value
          : null;
      const requested = this.requestedNode();
      return requested && nodes.some(node => node.id === requested) ? requested : null;
    },
  });

  readonly collapsedTreeIds = signal<readonly string[]>([]);
  readonly allSections = computed(() => withSubsections(this.store.sections()));
  readonly overviewCounts = computed<GraphOverviewCounts>(() => ({
    nodes: this.nodes().length,
    relations: this.relations().length,
    sections: this.allSections().length,
  }));
  readonly overviewKicker = computed(
    () => `${this.activeRoadmapName()} · ${this.commissionLabel()}`,
  );
  readonly overviewReview = computed<GraphOverviewReviewItem[]>(() => {
    const empty = this.allSections()
      .filter(
        section => !section.activities.some(isEditableActivity) && !section.subsections?.length,
      )
      .map(section => ({
        id: section.id,
        name: section.name,
        kind: 'section' as const,
        reason: 'empty' as const,
      }));
    return empty.slice(0, 4);
  });

  /** «⋯» menu: what the old toolbar offered besides the map itself. */
  readonly viewMenuItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    const mark = (active: boolean, label: string): string => (active ? `✓ ${label}` : label);
    return [
      {
        id: 'batch',
        label: this.i18n.t(
          this.batchActive() ? 'graphEditor.batch.close' : 'graphEditor.batch.start',
        ),
        disabled: !!this.savingOwner(),
      },
      ...(['all', 'requires', 'info'] as const).map(value => ({
        id: `filter:${value}`,
        label: mark(
          this.relationFilter() === value,
          `${this.i18n.t('graphEditor.filter.label')}: ${this.i18n.t(`graphEditor.filter.${value}`)}`,
        ),
      })),
      {
        id: 'hidden',
        label: this.i18n.t(
          this.showHidden() ? 'graphEditor.topbar.hiddenOn' : 'graphEditor.topbar.hiddenOff',
        ),
      },
    ];
  });

  onViewMenu(id: string): void {
    if (id === 'batch') {
      if (this.batchActive()) this.cancelBatch();
      else this.startBatch();
    } else if (id === 'hidden') this.showHidden.update(value => !value);
    else if (id.startsWith('filter:')) this.setFilter(id.slice('filter:'.length));
  }

  readonly searchQuery = signal('');
  readonly searchResults = computed<GraphTreeSelection[]>(() => {
    const query = foldText(this.searchQuery());
    if (!query) return [];
    return [
      ...this.allSections()
        .filter(section => foldText(section.name).includes(query))
        .map(section => ({ id: section.id, kind: 'section' as const })),
      ...this.nodes()
        .filter(node => foldText(node.name).includes(query))
        .map(node => ({ id: node.id, kind: 'node' as const })),
    ];
  });
  readonly searchIndex = signal(-1);

  setSearchQuery(value: string): void {
    this.searchQuery.set(value);
    this.searchIndex.set(-1);
  }

  searchNext(event: KeyboardEvent): void {
    if (
      event.key !== 'Enter' ||
      event.isComposing ||
      event.altKey ||
      event.ctrlKey ||
      event.metaKey ||
      event.shiftKey
    )
      return;
    event.preventDefault();
    const results = this.searchResults();
    if (!results.length) {
      this.announce('graphEditor.search.noResults');
      return;
    }
    const index = (this.searchIndex() + 1) % results.length;
    this.searchIndex.set(index);
    this.selectTreeItem(results[index]);
    this.announce('graphEditor.search.position', { current: index + 1, total: results.length });
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLElement>('.toolbar-search input')?.focus(),
      {
        injector: this.injector,
      },
    );
  }

  toggleTree(id: string): void {
    this.collapsedTreeIds.update(ids =>
      ids.includes(id) ? ids.filter(value => value !== id) : [...ids, id],
    );
  }

  collapseAllTree(): void {
    this.collapsedTreeIds.set(this.allSections().map(section => section.id));
  }

  selectTreeItem(item: GraphTreeSelection): void {
    if (this.batchActive()) {
      this.batchCanvasPick(item);
      return;
    }
    this.mode.set('select');
    this.creationContext.set(null);
    this.openContextualPanel();
    if (item.kind === 'section') {
      this.selectedId.set(null);
      this.closeEdgeEditor(false);
      this.selectedUnitId.set(item.id);
      this.openContextualPanel();
    } else this.onSelectNode({ id: item.id });
    if (!this.isMobile())
      afterNextRender(() => this.graphCanvas()?.focusElement(item), { injector: this.injector });
  }

  /** The node of the node view; `null` shows the empty inspector. */
  readonly inspectedActivity = computed(
    () => this.activities().get(this.selectedId() ?? '') ?? null,
  );
  readonly inspectedOrder = computed(() => {
    const node = this.inspectedActivity();
    const owner = this.owner();
    if (!node || !owner) return null;
    const siblings = this.store.sectionById(owner.unitId)?.activities ?? [];
    return sortOrderOf(
      node,
      siblings.findIndex(item => item.id === node.id),
    );
  });
  readonly inspectedChallengeName = computed(() => {
    const id = this.inspectedActivity()?.challengeId;
    if (!id) return '';
    const catalog = this.challengePoolStore.catalog();
    return (
      [...catalog.PRACTICAL.challenges, ...catalog.THEORETICAL.challenges].find(
        item => item.challengeId === id,
      )?.title ?? ''
    );
  });

  readonly owner = computed<EditorNode | null>(() => {
    const id = this.selectedId();
    return id ? (this.nodesById().get(id) ?? null) : null;
  });

  readonly moveSectionTarget = linkedSignal(() => this.owner()?.unitId ?? '');
  readonly moveSectionBusy = signal(false);
  readonly moveSectionError = signal('');
  readonly moveSectionOptions = computed<GenericSelectOption[]>(() => {
    const result: GenericSelectOption[] = [];
    const visit = (sections: readonly Section[], depth: number): void => {
      for (const section of sections) {
        result.push({ value: section.id, label: `${'— '.repeat(depth)}${section.name}` });
        visit(section.subsections ?? [], depth + 1);
      }
    };
    visit(this.store.sections(), 0);
    return result;
  });
  readonly validateNodeMove = (
    nodeId: string,
    target: string,
  ): { allowed: boolean; reason: string; dependency?: boolean } => {
    const node = this.nodesById().get(nodeId);
    if (!node || !target || node.unitId === target)
      return { allowed: false, reason: this.i18n.t('graphEditor.data.moveSection.choose') };
    const violations = nodeMoveViolations(
      this.store.sections(),
      this.store.connections(),
      nodeId,
      target,
    );
    if (violations === null)
      return { allowed: false, reason: this.i18n.t('graphEditor.save.invalid') };
    if (violations.length)
      return {
        allowed: false,
        dependency: true,
        reason: this.i18n.t('graphEditor.data.moveSection.blockedByDependency'),
      };
    return { allowed: true, reason: '' };
  };
  readonly moveSectionPreflight = computed(
    () => this.validateNodeMove(this.owner()?.id ?? '', this.moveSectionTarget()).reason,
  );

  readonly moveSectionReason = computed(
    () => this.moveSectionError() || this.moveSectionPreflight(),
  );

  setMoveSection(value: string): void {
    this.moveSectionError.set('');
    this.moveSectionTarget.set(value);
  }

  moveSelectedToSection(): void {
    const owner = this.owner();
    if (!owner) return;
    this.moveNodeToSection(owner.id, this.moveSectionTarget(), true);
  }

  moveNodeToSection(nodeId: string, target: string, fromSelector = false): void {
    const validation = this.validateNodeMove(nodeId, target);
    if (this.moveSectionBusy()) return;
    if (!validation.allowed) {
      this.liveAlert.set(validation.reason);
      if (validation.dependency && !fromSelector) this.toast.show('error', validation.reason);
      return;
    }
    this.moveSectionError.set('');
    this.moveSectionBusy.set(true);
    this.announce('graphEditor.data.moveSection.saving');
    this.store.moveActivityToSection(
      nodeId,
      target,
      () => {
        this.store.reloadConfirmed(
          () => {
            this.moveSectionBusy.set(false);
            this.announce('graphEditor.data.moveSection.saved');
            if (fromSelector && this.moveDialogOpen()) {
              this.closeEditDialog('move');
              return;
            }
            afterNextRender(() => this.graphCanvas()?.focusElement({ id: nodeId, kind: 'node' }), {
              injector: this.injector,
            });
          },
          () => {
            this.moveSectionBusy.set(false);
            this.moveSectionError.set(this.i18n.t('graphEditor.save.refreshFailed'));
            this.liveAlert.set(this.moveSectionError());
          },
        );
      },
      error => {
        this.moveSectionBusy.set(false);
        this.moveSectionError.set(
          roadmapErrorMessage(error, this.i18n.t('graphEditor.data.moveSection.failed'), this.i18n),
        );
        this.liveAlert.set(this.moveSectionError());
        if (fromSelector)
          this.focusAfterRender(
            this.moveDialogOpen()
              ? '#move-dialog-select select'
              : 'app-node-inspector .move-section select',
          );
        else
          afterNextRender(() => this.graphCanvas()?.focusElement({ id: nodeId, kind: 'node' }), {
            injector: this.injector,
          });
      },
    );
  }

  readonly selectedActivityIndex = computed(() => {
    const node = this.owner();
    if (!node) return -1;
    const section = this.allSections().find(item => item.id === node.unitId);
    return (
      section?.activities.filter(isEditableActivity).findIndex(item => item.id === node.id) ?? -1
    );
  });
  readonly canMoveSelectedUp = computed(() => this.selectedActivityIndex() > 0);
  readonly canMoveSelectedDown = computed(() => {
    const node = this.owner();
    if (!node) return false;
    const section = this.allSections().find(item => item.id === node.unitId);
    const index = this.selectedActivityIndex();
    return index >= 0 && index < (section?.activities.filter(isEditableActivity).length ?? 0) - 1;
  });

  moveSelectedActivity(offset: number): void {
    const node = this.owner();
    if (!node || (offset < 0 ? !this.canMoveSelectedUp() : !this.canMoveSelectedDown())) return;
    this.reorderNode({ nodeId: node.id, targetIndex: this.selectedActivityIndex() + offset });
  }

  connectSelectedActivity(): void {
    const node = this.owner();
    if (!node) return;
    this.setMode('connect');
    this.graphCanvas()?.beginConnection({ id: node.id, kind: 'node' });
    if (this.isMobile()) this.mobilePanel.set(null);
  }

  reorderNode(request: { nodeId: string; targetIndex: number }): void {
    if (this.moveSectionBusy()) return;
    const node = this.nodesById().get(request.nodeId);
    if (!node) return;
    const section = withSubsections(this.store.sections()).find(item => item.id === node.unitId);
    const editable = section?.activities.filter(isEditableActivity) ?? [];
    const remaining = editable.filter(item => item.id !== node.id);
    if (!remaining.length) return;
    const index = Math.max(0, Math.min(request.targetIndex, remaining.length));
    if (editable.findIndex(item => item.id === node.id) === index) return;
    const neighbor = remaining[Math.min(index, remaining.length - 1)];
    if (!neighbor) return;
    this.moveSectionBusy.set(true);
    this.announce('graphEditor.data.moveSection.saving');
    const focus = (): void => {
      afterNextRender(() => this.graphCanvas()?.focusElement({ id: node.id, kind: 'node' }), {
        injector: this.injector,
      });
    };
    this.store.moveActivityTo(
      node.unitId,
      node.id,
      neighbor.id,
      index < remaining.length,
      () => {
        this.store.reloadConfirmed(
          () => {
            this.moveSectionBusy.set(false);
            this.announce('graphEditor.data.moveSection.saved');
            focus();
          },
          () => {
            this.moveSectionBusy.set(false);
            this.liveAlert.set(this.i18n.t('graphEditor.save.refreshFailed'));
            focus();
          },
        );
      },
      () => {
        this.moveSectionBusy.set(false);
        this.liveAlert.set(this.i18n.t('graphEditor.data.moveSection.failed'));
        focus();
      },
    );
  }

  /** `maxlength` of the name input and of a relation's own label. */
  readonly nameMax = NAME_MAX;

  /** Route of the prerequisites screen: «Configurar prerrequisitos» in the node and unit views. */
  readonly unitRulesLink = computed(
    () => `/roadmap/teacher/course/${this.courseCohortId()}/requirements`,
  );

  /**
   * Unsaved drafts by owner id: switching nodes keeps each one until saved or discarded. A draft
   * also goes when it matches the saved rule again (`commit`) or when the teacher leaves the page
   * discarding them; a failed save keeps it.
   */
  readonly drafts = this.session.drafts;

  protected readonly savingOwner = this.session.savingOwner;

  readonly creationContext = signal<LearningMapCreateRequest | null>(null);
  private creationTrigger: HTMLElement | null = null;
  readonly collapsedFrames = signal<readonly string[]>([]);
  readonly connectionRetry = signal<LearningMapConnectionRequest | null>(null);
  readonly connectionError = signal('');
  private readonly refreshRetry = signal(false);
  readonly refreshingConnection = signal(false);

  private connectionRule(target: LearningMapEndpoint): RuleGroup | null {
    if (target.kind === 'node') {
      const activity = this.activities().get(target.id);
      return activity
        ? (activity.rule ?? savedNodeRuleOf(activity, this.store.connections()))
        : null;
    }
    const section = this.store.sectionById(target.id);
    return section
      ? (section.rule ?? {
          op: section.prerequisiteMode ?? 'AND',
          operands: (section.prerequisiteSectionIds ?? []).map(elementId => ({ elementId })),
        })
      : null;
  }

  readonly batchActive = signal(false);
  readonly batchPhase = signal<'sources' | 'target'>('sources');
  readonly batchSources = signal<readonly LearningMapEndpoint[]>([]);
  readonly batchTarget = signal<LearningMapEndpoint | null>(null);
  readonly batchOperator = signal<PrerequisiteMode>('AND');
  readonly batchError = signal('');
  readonly batchReadOnlyRetry = signal(false);
  readonly batchOptions = computed(() => [
    ...this.allSections().map(section => ({
      id: section.id,
      kind: 'section' as const,
      name: section.name,
    })),
    ...this.nodes().map(node => ({ id: node.id, kind: 'node' as const, name: node.name })),
  ]);
  readonly batchOperatorOptions = computed<GenericSelectOption[]>(() => [
    { value: 'AND', label: this.i18n.t('graphEditor.batch.and') },
    { value: 'OR', label: this.i18n.t('graphEditor.batch.or') },
  ]);
  readonly batchSourceNames = computed(() =>
    this.batchSources()
      .map(source => this.nameOf(source.id, source.kind))
      .join(', '),
  );
  readonly batchOperatorLabel = computed(() =>
    this.i18n.t(this.batchOperator() === 'AND' ? 'graphEditor.batch.and' : 'graphEditor.batch.or'),
  );
  readonly batchSelectedKeys = computed(() =>
    this.batchSources().map(source => `${source.kind}:${source.id}`),
  );
  readonly batchTargetOptions = computed<GenericSelectOption[]>(() => [
    { value: '', label: this.i18n.t('graphEditor.batch.chooseTarget') },
    ...this.batchOptions().map(item => ({ value: `${item.kind}:${item.id}`, label: item.name })),
  ]);

  startBatch(): void {
    if (this.savingOwner()) return;
    this.mode.set('select');
    this.batchSources.set([]);
    this.batchTarget.set(null);
    this.batchPhase.set('sources');
    this.batchOperator.set('AND');
    this.batchError.set('');
    this.batchReadOnlyRetry.set(false);
    this.batchActive.set(true);
    if (this.isMobile()) this.mobilePanel.set(null);
    this.announce('graphEditor.batch.instructions');
    this.focusAfterRender('#batch-heading');
  }

  cancelBatch(): void {
    if (!this.batchActive() || this.savingOwner()) return;
    this.batchActive.set(false);
    this.batchSources.set([]);
    this.batchTarget.set(null);
    this.batchError.set('');
    this.announce('graphEditor.announce.connectOff');
  }

  batchCanvasPick(endpoint: LearningMapEndpoint): void {
    if (this.batchPhase() === 'target') {
      this.batchTarget.set(endpoint);
      this.batchPhase.set('sources');
      this.announce('graphEditor.batch.targetSelected', {
        name: this.nameOf(endpoint.id, endpoint.kind),
      });
      return;
    }
    this.toggleBatchSource(
      endpoint,
      !this.batchSelectedKeys().includes(`${endpoint.kind}:${endpoint.id}`),
    );
  }

  toggleBatchSource(source: LearningMapEndpoint, checked: boolean): void {
    if (this.savingOwner() || this.batchReadOnlyRetry()) return;
    const target = this.batchTarget();
    if (checked && target) {
      const verdict = this.validateCanvasConnection(source, target);
      if (!verdict.allowed) {
        this.batchError.set(verdict.reason);
        this.liveAlert.set(verdict.reason);
        return;
      }
    }
    const remaining = this.batchSources().filter(
      item => item.id !== source.id || item.kind !== source.kind,
    );
    this.batchSources.set(checked ? [...remaining, source] : remaining);
    this.batchError.set('');
    this.announce('graphEditor.batch.selectedCount', { count: this.batchSources().length });
  }

  nameOfBatch(item: LearningMapEndpoint): string {
    return this.nameOf(item.id, item.kind);
  }

  setBatchTarget(value: string): void {
    const item = this.batchOptions().find(
      candidate => `${candidate.kind}:${candidate.id}` === value,
    );
    this.batchTarget.set(item ? { id: item.id, kind: item.kind } : null);
    this.batchError.set('');
  }

  setBatchOperator(value: string): void {
    if (value === 'AND' || value === 'OR') this.batchOperator.set(value);
  }

  saveBatch(): void {
    if (this.savingOwner() || this.refreshingConnection()) return;
    const target = this.batchTarget();
    const sources = this.batchSources();
    if (!target || !sources.length) return;
    if (this.batchReadOnlyRetry()) {
      this.refreshingConnection.set(true);
      this.store.reloadConfirmed(
        () => {
          this.refreshingConnection.set(false);
          this.batchReadOnlyRetry.set(false);
          this.cancelBatch();
          this.announce('graphEditor.save.saved');
        },
        () => {
          this.refreshingConnection.set(false);
          this.batchError.set(this.i18n.t('graphEditor.save.refreshFailed'));
        },
      );
      return;
    }
    for (const source of sources) {
      const verdict = this.validateCanvasConnection(source, target);
      if (!verdict.allowed) {
        this.batchError.set(verdict.reason);
        this.liveAlert.set(verdict.reason);
        return;
      }
    }
    const previous = this.connectionRule(target);
    if (!previous) return;
    const leaves: RuleNode[] = sources.map(source => ({
      elementId: source.id,
      elementType: source.kind === 'node' ? 'NODE' : 'SECTION',
    }));
    const hasPrevious = previous.operands.length > 0 || previous.minXp !== undefined;
    const newGroup: RuleGroup = { op: this.batchOperator(), operands: leaves };
    const rule: RuleGroup = hasPrevious ? { op: 'AND', operands: [previous, newGroup] } : newGroup;
    this.batchError.set('');
    this.announce('graphEditor.save.saving');
    this.session.saveConnectionRule(
      target.id,
      target.kind,
      rule,
      () => {
        this.cancelBatch();
        this.announce('graphEditor.save.saved');
        afterNextRender(() => this.graphCanvas()?.focusElement(target), {
          injector: this.injector,
        });
      },
      error => {
        const reason =
          error === 'refresh-failed'
            ? this.i18n.t('graphEditor.save.refreshFailed')
            : roadmapErrorMessage(error, this.i18n.t('graphEditor.save.failed'), this.i18n);
        this.batchReadOnlyRetry.set(error === 'refresh-failed');
        this.batchError.set(reason);
        this.liveAlert.set(reason);
      },
    );
  }

  readonly removalError = signal('');
  readonly activeEndpoint = computed<LearningMapEndpoint | null>(() => {
    const section = this.selectedUnitId();
    if (section) return { id: section, kind: 'section' };
    const node = this.selectedId();
    return node ? { id: node, kind: 'node' } : null;
  });
  readonly inspectorConnections = computed<readonly InspectorConnection[]>(() => {
    const active = this.activeEndpoint();
    if (!active) return [];
    const owners: LearningMapEndpoint[] = [
      ...this.nodes().map(node => ({ id: node.id, kind: 'node' as const })),
      ...this.allSections().map(section => ({ id: section.id, kind: 'section' as const })),
    ];
    return owners.flatMap(owner => {
      const rule = this.connectionRule(owner);
      if (!rule) return [];
      return ruleLeavesTyped(rule, owner.kind)
        .filter(
          leaf =>
            (owner.id === active.id && owner.kind === active.kind) ||
            (leaf.id === active.id && leaf.kind === active.kind),
        )
        .map(leaf => ({
          ownerId: owner.id,
          ownerKind: owner.kind,
          leafId: leaf.id,
          leafKind: leaf.kind,
          name:
            owner.id === active.id && owner.kind === active.kind
              ? this.nameOf(leaf.id, leaf.kind)
              : this.nameOf(owner.id, owner.kind),
        }));
    });
  });
  readonly inspectorPrerequisites = computed(() => {
    const active = this.activeEndpoint();
    return this.inspectorConnections().filter(
      item => item.ownerId === active?.id && item.ownerKind === active.kind,
    );
  });
  readonly inspectorDependents = computed(() => {
    const active = this.activeEndpoint();
    return this.inspectorConnections().filter(
      item => item.leafId === active?.id && item.leafKind === active.kind,
    );
  });

  removeEdgeFromCanvas(connection: Omit<InspectorConnection, 'name'>): void {
    const edge = this.relations().find(
      relation =>
        relation.kind === 'requires' &&
        relation.targetId === connection.ownerId &&
        (relation.targetKind ?? 'node') === connection.ownerKind &&
        relation.sourceId === connection.leafId &&
        (relation.sourceKind ?? 'node') === connection.leafKind,
    );
    if (!edge) {
      this.removalError.set(this.i18n.t('graphEditor.save.invalid'));
      this.liveAlert.set(this.removalError());
      return;
    }
    this.removeSavedConnection(connection, success => {
      if (!success) {
        afterNextRender(() => this.graphCanvas()?.focusRelation(edge.key), {
          injector: this.injector,
        });
        return;
      }
      this.closeEdgeEditor(false);
      this.mode.set('select');
      if (connection.ownerKind === 'node') this.onSelectNode({ id: connection.ownerId });
      else {
        this.selectedId.set(null);
        this.selectedUnitId.set(connection.ownerId);
        this.openContextualPanel();
      }
      this.announce('graphEditor.save.saved');
      afterNextRender(
        () =>
          this.graphCanvas()?.focusElement({ id: connection.ownerId, kind: connection.ownerKind }),
        { injector: this.injector },
      );
    });
  }

  removeSavedConnection(
    connection: Omit<InspectorConnection, 'name'>,
    completed?: (success: boolean) => void,
  ): void {
    const owner: LearningMapEndpoint = { id: connection.ownerId, kind: connection.ownerKind };
    if (this.savingOwner()) {
      const reason = this.i18n.t('graphEditor.save.busy');
      this.removalError.set(reason);
      this.liveAlert.set(reason);
      completed?.(false);
      return;
    }
    const original = this.connectionRule(owner);
    if (
      !original ||
      !ruleLeavesTyped(original, owner.kind).some(
        leaf => leaf.id === connection.leafId && leaf.kind === connection.leafKind,
      )
    ) {
      this.removalError.set(this.i18n.t('graphEditor.save.invalid'));
      this.liveAlert.set(this.removalError());
      completed?.(false);
      return;
    }
    const remove = (group: RuleGroup): RuleGroup => ({
      ...group,
      operands: group.operands.flatMap<RuleNode>(item => {
        if (isRuleGroup(item)) {
          const next = remove(item);
          return next.operands.length || next.minXp !== undefined ? [next] : [];
        }
        const kind = item.elementType
          ? item.elementType === 'NODE'
            ? 'node'
            : 'section'
          : owner.kind;
        return item.elementId === connection.leafId && kind === connection.leafKind ? [] : [item];
      }),
    });
    const next = remove(original);
    if (owner.kind === 'node' && this.drafts().has(owner.id)) {
      const draft = this.drafts().get(owner.id);
      if (draft) {
        this.commit(removeDraftLeaf(draft, connection.leafId), owner.id);
      }
    }
    this.removalError.set('');
    this.announce('graphEditor.save.saving');
    this.session.saveConnectionRule(
      owner.id,
      owner.kind,
      next,
      () => {
        this.announce('graphEditor.save.saved');
        if (completed) completed(true);
        else
          this.focusAfterRender('app-node-inspector .requirement-list button, #graph-panel-title');
      },
      error => {
        const code =
          error instanceof ApiError || error instanceof RoadmapApiError ? (error.code ?? '') : '';
        const normalizedCode = code.toLowerCase();
        const key = normalizedCode.includes('cycle')
          ? 'cycle'
          : normalizedCode.includes('archived')
            ? 'archived'
            : normalizedCode.includes('containment')
              ? 'containment'
              : normalizedCode.includes('duplicate')
                ? 'duplicate'
                : normalizedCode.includes('invalid') ||
                    normalizedCode.includes('out-of-scope') ||
                    normalizedCode.includes('out_of_scope')
                  ? 'invalid'
                  : normalizedCode.includes('malformed') ||
                      normalizedCode.includes('too-deep') ||
                      normalizedCode.includes('too_deep') ||
                      normalizedCode.includes('empty-group')
                    ? 'malformed'
                    : 'failed';
        const status =
          error instanceof ApiError
            ? error.problem.status
            : error instanceof RoadmapApiError
              ? error.status
              : null;
        this.removalError.set(
          this.i18n.t(
            error === 'refresh-failed'
              ? 'graphEditor.save.refreshFailed'
              : status === 403
                ? 'graphEditor.save.forbidden'
                : `graphEditor.save.${key}`,
          ),
        );
        this.liveAlert.set(this.removalError());
        completed?.(false);
      },
    );
  }

  readonly validateCanvasConnection = (
    source: LearningMapEndpoint,
    target: LearningMapEndpoint,
  ): LearningMapConnectionValidation => {
    if (this.savingOwner() || this.refreshingConnection())
      return { allowed: false, reason: this.i18n.t('graphEditor.save.busy') };
    if (target.kind === 'node' && this.drafts().has(target.id)) {
      return { allowed: false, reason: this.i18n.t('graphEditor.save.unsaved') };
    }
    const rule = this.connectionRule(target);
    if (!rule) return { allowed: false, reason: this.reasonText(['missing']) };
    const contains = (item: RuleNode): boolean =>
      isRuleGroup(item)
        ? item.operands.some(contains)
        : item.elementId === source.id &&
          (item.elementType ?? (target.kind === 'node' ? 'NODE' : 'SECTION')) ===
            (source.kind === 'node' ? 'NODE' : 'SECTION');
    if (contains(rule)) {
      return { allowed: false, reason: this.i18n.t('graphEditor.save.duplicate') };
    }
    const verdict = this.policy()(target, source);
    return verdict.allowed
      ? { allowed: true, reason: '' }
      : { allowed: false, reason: this.reasonText(verdict.reasons) };
  };

  onConnectionRequested(request: LearningMapConnectionRequest): void {
    const source: LearningMapEndpoint = { id: request.sourceId, kind: request.sourceKind };
    const target: LearningMapEndpoint = { id: request.targetId, kind: request.targetKind };
    const verdict = this.validateCanvasConnection(source, target);
    if (!verdict.allowed) {
      this.liveAlert.set(verdict.reason);
      return;
    }
    const previous = this.connectionRule(target);
    if (!previous) return;
    const rule: RuleGroup = {
      ...previous,
      operands: [
        ...previous.operands,
        { elementId: source.id, elementType: source.kind === 'node' ? 'NODE' : 'SECTION' },
      ],
    };
    this.connectionRetry.set(null);
    this.connectionError.set('');
    this.announce('graphEditor.save.saving');
    this.session.saveConnectionRule(
      target.id,
      target.kind,
      rule,
      () => this.announce('graphEditor.save.saved'),
      error => {
        this.connectionRetry.set(request);
        this.refreshRetry.set(error === 'refresh-failed');
        const code =
          error instanceof ApiError || error instanceof RoadmapApiError ? error.code : null;
        const status =
          error instanceof ApiError
            ? error.problem.status
            : error instanceof RoadmapApiError
              ? error.status
              : null;
        const reasons: Record<string, string> = {
          'node.prerequisite-cycle': 'cycle',
          'section.prerequisite-cycle': 'cycle',
          ROADMAP_NODE_PREREQUISITE_CYCLE: 'cycle',
          ROADMAP_SECTION_PREREQUISITE_CYCLE: 'cycle',
          'section.prerequisite-containment': 'containment',
          ROADMAP_SECTION_PREREQUISITE_CONTAINMENT: 'containment',
          'node.prerequisite-duplicate': 'duplicate',
          'rule.duplicate-operand': 'duplicate',
          ROADMAP_NODE_PREREQUISITE_DUPLICATE: 'duplicate',
          'node.prerequisite-invalid': 'invalid',
          'section.prerequisite-invalid': 'invalid',
          'node.prerequisite-out-of-scope': 'invalid',
          ROADMAP_NODE_PREREQUISITE_INVALID: 'invalid',
          ROADMAP_SECTION_PREREQUISITE_INVALID: 'invalid',
          ROADMAP_NODE_PREREQUISITE_OUT_OF_SCOPE: 'invalid',
          'course.archived': 'archived',
          ROADMAP_COURSE_ARCHIVED: 'archived',
          'rule.min-xp-negative': 'malformed',
          'rule.empty-group': 'malformed',
          'rule.too-deep': 'malformed',
          'rule.malformed': 'malformed',
        };
        const key =
          error === 'refresh-failed'
            ? 'refreshFailed'
            : ((code ? reasons[code] : undefined) ?? (status === 403 ? 'forbidden' : 'failed'));
        const reason = this.i18n.t(`graphEditor.save.${key}`);
        this.connectionError.set(reason);
        this.liveAlert.set(reason);
      },
    );
  }

  retryConnection(): void {
    if (this.refreshingConnection()) return;
    if (this.refreshRetry()) {
      this.refreshingConnection.set(true);
      this.announce('graphEditor.save.saving');
      this.store.reloadConfirmed(
        () => {
          this.refreshingConnection.set(false);
          this.refreshRetry.set(false);
          this.connectionRetry.set(null);
          this.connectionError.set('');
          this.announce('graphEditor.save.saved');
        },
        () => {
          this.refreshingConnection.set(false);
          this.liveAlert.set(this.i18n.t('graphEditor.save.refreshFailed'));
        },
      );
      return;
    }
    const request = this.connectionRetry();
    if (request) this.onConnectionRequested(request);
  }

  /** Shared policy of the whole roadmap, for any owner (graph connections included). */
  private readonly policy = computed(() =>
    prerequisitePolicy(this.store.sections(), this.store.connections()),
  );

  /**
   * Every candidate for the active node's rule, unit by unit, with the policy's verdict on each:
   * the popover's rows and units and the save's course order. `null` without a node.
   */
  readonly canvas = computed(() => {
    const id = this.selectedId();
    return id
      ? requirementCanvasOf(this.store.sections(), 'node', id, this.store.connections())
      : null;
  });

  /**
   * A node's saved rule read as a draft, invalid leaves kept; `null` for an unknown node. The
   * baseline that drafts are compared with, and what a node without a draft shows.
   */
  private savedDraftOf(ownerId: string): RequirementDraft | null {
    const activity = this.activities().get(ownerId);
    if (!activity) return null;
    // Only the draft is used: every leaf stays, and `invalidLeafIds` judges them on its own.
    return draftFromRule(savedNodeRuleOf(activity, this.store.connections()), new Set()).draft;
  }

  /** The active node's draft, or its saved rule when it has none: what «Desbloqueo» edits. */
  readonly draft = computed<RequirementDraft | null>(() => {
    const id = this.selectedId();
    if (!id) return null;
    return this.drafts().get(id) ?? this.savedDraftOf(id);
  });

  /** Names of every node with a rule draft: the leave message and the footer status tooltip. */
  readonly dirtyNames = computed(() => [...this.drafts().keys()].map(id => this.nameOf(id)));

  /** Connectors and XP wording of `requirementSummary`, for the inspector and the cards alike. */
  private readonly summaryWords = computed(() => ({
    and: this.i18n.t('rulesWizard.group.and'),
    or: this.i18n.t('rulesWizard.group.or'),
    xp: (minXp: number): string => this.i18n.t('graphEditor.rule.xpAtLeast', { xp: minXp }),
  }));

  /** The active draft in words: the status line's tooltip and the selection announcement. */
  readonly summary = computed(() => {
    const draft = this.draft();
    if (!draft) return '';
    return requirementSummary(draft, id => this.nameOf(id), this.summaryWords());
  });

  /**
   * The requirements set aside by «Automático», per node, back if the teacher changes their mind.
   * `drafted` tells whether they were an unsaved draft (put back) or the saved rule (the empty
   * draft is just dropped). Kept per node like the drafts themselves, so visiting another node and
   * coming back still restores them; cleared by «Descartar», by leaving with discard, and once that
   * node's draft asks for something again.
   */
  private readonly stashes = this.session.stashes;

  /**
   * A card pressed on the map, ignored in «Relacionar», where a press relates instead. Opens the
   * node view: closes the unit and relation views and the popover, clears the last save status
   * and announces the node with its rule. The previous node's draft stays.
   */
  onSelectNode(node: { readonly id: string }): void {
    if (this.batchActive()) {
      this.batchCanvasPick({ id: node.id, kind: 'node' });
      return;
    }
    if (this.mode() === 'connect') return;
    this.selectedUnitId.set(null);
    this.selectedId.set(node.id);
    this.closeEdgeEditor(false);
    this.openContextualPanel();
    queueMicrotask(() => {
      if (this.selectedId() !== node.id || this.selectedRelationKey() || this.selectedUnitId())
        return;
      const owner = this.nodesById().get(node.id);
      if (owner) {
        this.announce('graphEditor.announce.selected', {
          name: owner.name,
          unit: owner.unitName,
          rule: this.summary() || this.i18n.t('requirementsPicker.summaryEmpty'),
        });
      }
    });
  }

  /** The draft as the wire rule, with the leaves in course order (not the order they were added). */
  private ruleOf(draft: RequirementDraft): RuleGroup {
    const canvas = this.canvas();
    const order = new Map(
      canvas ? requirementItemsOf(canvas).map(item => [item.id, item.index]) : [],
    );
    return draftToRule(draft, itemId => order.get(itemId) ?? 0);
  }

  /**
   * Why the backend would refuse a rule, in words, or `''`: an empty group nested below another
   * one (`draftToRule` only drops empty groups at the root), a group repeating a requirement or
   * nesting deeper than allowed. The minimum XP has its own check and message.
   */
  private ruleProblemOf(rule: RuleGroup): string {
    const issue = validateRule(rule).find(candidate => candidate.code !== 'invalid-min-xp');
    return issue ? this.i18n.t(`graphEditor.rule.issue.${issue.code}`) : '';
  }

  /**
   * Writes a draft; one that equals the saved rule again is dropped, so nothing reads as unsaved.
   * `ownerId` defaults to the active node; a relation drawn or removed on the map writes its
   * target's draft instead. Apart from this, only `dropDraft`, a confirmed save and leaving the
   * page change `drafts`.
   */
  private commit(draft: RequirementDraft, ownerId = this.selectedId()): void {
    if (!ownerId) return;
    this.session.commit(ownerId, draft, this.savedDraftOf(ownerId));
  }

  // ---------------------------------------------------------------------------------------------
  // Connect mode: the map proposes source → target; the quick picker next to the drop (or the
  // inspector, after «Más opciones…») picks the type and creates it.
  // ---------------------------------------------------------------------------------------------

  /** The relation being created: set by a drop on the map, cleared once created or cancelled. */
  readonly pending = signal<PendingConnection | null>(null);
  /** Type for the pending relation: the first allowed one at the drop, then the teacher's pick. */
  readonly pendingType = signal<CatalogRelationType>('REQUIRES');
  /** Why the last attempt to create it was refused or failed; cleared by a new drop or type. */
  readonly pendingError = signal('');
  /** An informational relation being saved: disables the create buttons. */
  readonly pendingBusy = this.session.pendingBusy;

  /** «Nueva relación: «A» → «B»». The current template does not bind it. */
  readonly pendingText = computed(() => {
    const pending = this.pending();
    return pending
      ? this.i18n.t('graphEditor.pending.pair', {
          source: this.nameOf(pending.from),
          target: this.nameOf(pending.to),
        })
      : '';
  });

  /** Where the quick type picker opens (viewport pixels, kept inside the map). */
  readonly pendingAnchor = signal<{ x: number; y: number } | null>(null);
  /** «Más opciones…»: the pending relation is configured in the inspector instead. */
  readonly pendingInInspector = signal(false);

  /** The quick picker shows while a pending relation is not moved to the inspector. */
  readonly popoverAnchor = computed(() =>
    this.pending() && !this.pendingInInspector() ? this.pendingAnchor() : null,
  );

  /**
   * Both ends of the pending relation being configured in the inspector; `null` hides the new
   * relation view.
   */
  readonly pendingEnds = computed(() => {
    const pending = this.pending();
    if (!pending || !this.pendingInInspector()) return null;
    // Same orientation as the saved relation view (`edgeView`): a requirement reads «dependent ↓
    // Requiere prerequisite»; an informational relation reads «source ↓ type target», with ↕ when
    // it has no direction.
    const requires = this.pendingType() === 'REQUIRES';
    return {
      top: this.nameOf(requires ? pending.to : pending.from),
      bottom: this.nameOf(requires ? pending.from : pending.to),
      arrow: this.pendingType() === 'RELATED_TO' ? '↕' : '↓',
    };
  });

  /**
   * What a relation from `from` to `to` can be right now, per type, with the reason when not.
   * Direction follows the map: `from` is the prerequisite side, so «Requiere» reads
   * «to requires from». Nothing here persists: the backend stays the final authority.
   */
  optionsFor(from: string, to: string): RelationOption[] {
    const source = this.nameOf(from);
    const target = this.nameOf(to);
    const endpoints = this.nodes().map(node => ({ id: node.id, kind: 'node' }));
    const links = this.relations().map(relation => ({
      nodeOriginId: relation.sourceId,
      nodeDestinationId: relation.targetId,
      relationType: relation.type,
    }));
    return CREATEABLE_RELATION_TYPES.map(type => {
      const label = this.i18n.t(CATALOG_RELATION_LABEL_KEY[type]);
      const sentence = this.i18n.t(`graphEditor.pending.sentence.${type}`, { source, target });
      if (from === to) {
        return { type, label, sentence, allowed: false, reason: this.reasonText(['self']) };
      }
      if (type === 'REQUIRES') {
        const verdict = this.policy()({ kind: 'node', id: to }, { kind: 'node', id: from });
        // A duplicate is checked against the target's draft, not only its saved rule.
        const draft = this.drafts().get(to) ?? this.savedDraftOf(to);
        if (draft && draftLeafIds(draft).includes(from)) {
          return {
            type,
            label,
            sentence,
            allowed: false,
            reason: this.i18n.t('graphEditor.pending.duplicate'),
          };
        }
        return verdict.allowed
          ? { type, label, sentence, allowed: true, reason: '' }
          : { type, label, sentence, allowed: false, reason: this.reasonText(verdict.reasons) };
      }
      // Informational types: no exact duplicate, then the relation validator.
      const duplicate = this.relations().some(
        relation =>
          relation.type === type && relation.sourceId === from && relation.targetId === to,
      );
      if (duplicate) {
        return {
          type,
          label,
          sentence,
          allowed: false,
          reason: this.i18n.t('graphEditor.pending.duplicate'),
        };
      }
      return validateGraphConnection(from, to, endpoints, links, type)
        ? { type, label, sentence, allowed: true, reason: '' }
        : {
            type,
            label,
            sentence,
            allowed: false,
            reason: this.i18n.t('graphEditor.pending.invalid'),
          };
    });
  }

  /**
   * Drag feedback for the map: a target is valid when at least one type is possible. An arrow
   * function, since the canvas calls it as its `canConnect` input, without `this`.
   */
  readonly isConnectable = (from: string, to: string): boolean =>
    from !== to && this.optionsFor(from, to).some(option => option.allowed);

  /** Every type for the pending pair, allowed or not; empty without a pending relation. */
  readonly pendingOptions = computed(() => {
    const pending = this.pending();
    return pending ? this.optionsFor(pending.from, pending.to) : [];
  });

  /** The three common types offered right at the drop; the rest live under «Más opciones…». */
  readonly quickOptions = computed(() =>
    this.pendingOptions().filter(option => QUICK_RELATION_TYPES.includes(option.type)),
  );

  /** Type select of the new relation view: every type, the refused ones disabled. */
  readonly pendingTypeOptions = computed<GenericSelectOption[]>(() =>
    this.pendingOptions().map(option => ({
      value: option.type,
      label: option.label,
      disabled: !option.allowed,
    })),
  );

  /**
   * The option of the chosen type: its label heads the new relation view, its reason shows under
   * the select when refused, and `allowed` enables «Crear».
   */
  readonly pendingChoice = computed(
    () => this.pendingOptions().find(option => option.type === this.pendingType()) ?? null,
  );

  /**
   * Relations waiting for confirmation, drawn dashed: the pair being typed, and prerequisites
   * already in a rule draft but not saved yet.
   */
  readonly pendingLinks = computed(() => {
    const links: { from: string; to: string }[] = [];
    const pending = this.pending();
    if (pending) links.push({ from: pending.from, to: pending.to });
    for (const [owner, draft] of this.drafts()) {
      const saved = new Set(draftLeafIds(this.savedDraftOf(owner) ?? draft));
      for (const leaf of draftLeafIds(draft)) {
        if (!saved.has(leaf)) links.push({ from: leaf, to: owner });
      }
    }
    return links;
  });

  /**
   * `connect` from the canvas, a drop on a card in «Relacionar» (or two cards pressed in a row):
   * opens the quick picker next to the drop with the first allowed type chosen, announces the
   * pair and focuses the first enabled option. Nothing is created or drafted yet.
   */
  private pendingTrigger: HTMLElement | null = null;

  onConnect(edge: LearningMapConnection): void {
    this.pendingTrigger =
      document.activeElement instanceof HTMLElement && document.activeElement !== document.body
        ? document.activeElement
        : null;
    this.pending.set({ from: edge.from, to: edge.to });
    this.pendingError.set('');
    this.pendingInInspector.set(false);
    const width = edge.viewportWidth ?? 0;
    const height = edge.viewportHeight ?? 0;
    // Near the drop, but always fully inside the map: 300 × 260 px leaves room for the picker.
    this.pendingAnchor.set({
      x: Math.max(8, Math.min((edge.x ?? 24) + 12, width - 300)),
      y: Math.max(8, Math.min((edge.y ?? 24) + 12, height - 260)),
    });
    const options = this.optionsFor(edge.from, edge.to);
    this.pendingType.set(options.find(option => option.allowed)?.type ?? 'REQUIRES');
    this.announce('graphEditor.announce.pending', {
      source: this.nameOf(edge.from),
      target: this.nameOf(edge.to),
    });
    this.focusAfterRender('.relation-popover button:not([disabled])');
  }

  /** One click on a type in the picker creates the relation with that type. */
  quickCreate(type: CatalogRelationType): void {
    this.pendingType.set(type);
    this.confirmPending();
  }

  /**
   * «Más opciones…»: moves the pending relation to the inspector with every type, reopening the
   * inspector even if the teacher closed it, and focuses the new relation view's heading.
   */
  openPendingInInspector(): void {
    this.pendingInInspector.set(true);
    this.openContextualPanel();
    this.focusAfterRender('#graph-panel-title');
  }

  /** Type select of the new relation view; a value that is not a catalog type is ignored. */
  setPendingType(value: string): void {
    if (isCatalogRelationType(value)) this.pendingType.set(value);
    this.pendingError.set('');
  }

  /**
   * A type in the quick picker, or «Crear» in the new relation view. A `requires` saves the target rule immediately; the other types are saved as their own relation. A refusal, or a failed
   * save, keeps the picker or view open with the reason and adds nothing. Nothing happens without
   * a pending relation or while one is being saved.
   */
  confirmPending(): void {
    const pending = this.pending();
    if (!pending || this.pendingBusy()) return;
    const type = this.pendingType();
    if (type === 'REQUIRES') {
      // Revalidated now: the target owns the rule and the source is its candidate prerequisite.
      const verdict = this.policy()(
        { kind: 'node', id: pending.to },
        { kind: 'node', id: pending.from },
      );
      if (!verdict.allowed) {
        this.rejectPending(
          this.i18n.t('courseMap.cannotConnectReason', {
            reason: this.reasonText(verdict.reasons),
          }),
        );
        return;
      }
      const draft = this.drafts().get(pending.to) ?? this.savedDraftOf(pending.to);
      if (!draft) return;
      const result = applyCandidateBatch(
        draft,
        [pending.from],
        ROOT_GROUP,
        'active',
        () => verdict,
      );
      const names = { source: this.nameOf(pending.from), target: this.nameOf(pending.to) };
      if (!result.ok || result.added.length === 0) {
        this.pending.set(null);
        this.selectedId.set(pending.to);
        this.announce('requirementsPicker.announce.batchNothing', names);
        return;
      }
      // The inspector is read-only now: confirming the connection saves the rule right away.
      const rule = this.ruleOf(result.draft);
      const problem = this.ruleProblemOf(rule);
      if (problem) {
        this.rejectPending(problem);
        return;
      }
      this.pendingBusy.set(true);
      this.session.saveRules(
        pending.to,
        rule,
        () => {
          this.pendingBusy.set(false);
          this.pending.set(null);
          this.selectedId.set(pending.to);
          this.announce('graphEditor.announce.requiresSaved', names);
        },
        (err: unknown) => {
          this.pendingBusy.set(false);
          this.rejectPending(
            this.store.failureMessage(err, this.i18n.t('graphEditor.status.saveFailed')),
          );
        },
      );
      return;
    }
    // Informational types: validated against every relation, then saved with their own command.
    const links = this.relations().map(relation => ({
      nodeOriginId: relation.sourceId,
      nodeDestinationId: relation.targetId,
      relationType: relation.type,
    }));
    const endpoints = this.nodes().map(node => ({ id: node.id, kind: 'node' }));
    if (!validateGraphConnection(pending.from, pending.to, endpoints, links, type)) {
      this.rejectPending(this.i18n.t('graphEditor.pending.invalid'));
      return;
    }
    this.session.addRelation(
      pending.from,
      pending.to,
      type,
      () => {
        this.pending.set(null);
        this.announce('courseMap.connected');
      },
      (err: unknown) => {
        this.rejectPending(this.store.failureMessage(err, this.i18n.t('courseMap.cannotConnect')));
      },
    );
  }

  /**
   * «Cancelar», Escape in the quick picker, and leaving connect mode: drops the whole intent,
   * nothing is created. `announce` is false when leaving «Relacionar», which announces itself.
   */
  cancelPending(announce = true): void {
    if (!this.pending()) return;
    const restoreFocus = announce && this.host.nativeElement.contains(document.activeElement);
    const trigger = this.pendingTrigger;
    this.pendingTrigger = null;
    this.pending.set(null);
    this.pendingAnchor.set(null);
    this.pendingInInspector.set(false);
    this.pendingError.set('');
    if (restoreFocus && trigger?.isConnected) {
      // `preventScroll`: focusing a card inside the clipped map would scroll it and shift the view.
      afterNextRender(() => trigger.isConnected && trigger.focus({ preventScroll: true }), {
        injector: this.injector,
      });
    }
    if (announce) this.announce('graphEditor.announce.pendingCancelled');
  }

  /** Keeps the pending relation and shows why in its picker or view and in the alert region. */
  private rejectPending(message: string): void {
    this.pendingError.set(message);
    this.liveAlert.set(message);
  }

  // ---------------------------------------------------------------------------------------------
  // Edge editor: an arrow on the map or a row of «Conexiones» opens it in the panel, in place of
  // the node's tabs.
  // ---------------------------------------------------------------------------------------------

  /**
   * Key of the relation in the relation view. Cleared by its back arrow and Escape, by selecting a
   * node or a unit, by «Editar regla» and once an informational relation is removed.
   */
  readonly selectedRelationKey = signal<string | null>(null);

  /** The selected relation as currently saved; it closes by itself once the relation is gone. */
  readonly selectedRelation = computed<EditorRelation | null>(() => {
    const key = this.selectedRelationKey();
    return key ? (this.relations().find(relation => relation.key === key) ?? null) : null;
  });

  /** Sentence of the selected relation: the view heading's accessible name, the removal modal. */
  readonly selectedRelationText = computed(() => {
    const relation = this.selectedRelation();
    return relation ? this.relationText(relation) : '';
  });

  /**
   * The relation as two ends and a verb: a requirement reads «dependent ↓ Requiere prerequisite».
   * ORIGEN (`top`) is the node that owns the rule, the opposite of the map's arrow, which points
   * from the prerequisite to the dependent.
   */
  readonly edgeView = computed(() => {
    const relation = this.selectedRelation();
    if (!relation) return null;
    const own = relation.label?.trim() ? relation.label : '';
    const requires = relation.kind === 'requires';
    return {
      top: this.nameOf(requires ? relation.targetId : relation.sourceId),
      bottom: this.nameOf(requires ? relation.sourceId : relation.targetId),
      verb: own || this.i18n.t(CATALOG_RELATION_LABEL_KEY[relation.type]),
      arrow: relation.type === 'RELATED_TO' ? '↕' : '↓',
      hidden: !relation.visible,
    };
  });

  /** Saved values of the informational relation, so a failed save keeps what was typed. */
  private readonly savedEdgeKey = computed(() => {
    const relation = this.selectedRelation();
    return relation ? `${relation.key}|${relation.visible}|${relation.label ?? ''}` : '';
  });

  /** Own label typed for an informational relation; resets when it or its saved values change. */
  readonly edgeLabel = linkedSignal({
    source: this.savedEdgeKey,
    computation: () => untracked(() => this.selectedRelation()?.label ?? ''),
  });

  /** «Visible para el alumno» as ticked for an informational relation; resets like `edgeLabel`. */
  readonly edgeVisible = linkedSignal({
    source: this.savedEdgeKey,
    computation: () => untracked(() => this.selectedRelation()?.visible ?? true),
  });

  /** A save or removal of the informational relation in flight: disables its fields and buttons. */
  readonly edgeSaving = this.session.edgeSaving;
  /** Failure of the last save or removal of the relation; resets with the selected relation. */
  readonly edgeError = linkedSignal({ source: this.selectedRelationKey, computation: () => '' });
  /** Opens the destructive confirmation before an informational relation is removed. */
  readonly confirmRemoveRelation = signal(false);

  /** Whether the label (trimmed) or the visibility differ from what is saved: enables «Guardar». */
  readonly edgeDirty = computed(() => {
    const relation = this.selectedRelation();
    if (!relation) return false;
    return (
      this.edgeLabel().trim() !== (relation.label?.trim() ?? '') ||
      this.edgeVisible() !== relation.visible
    );
  });

  /** Whether the relation is the one in the relation view: a connection row's pressed state. */
  isSelectedRelation(relation: EditorRelation): boolean {
    return this.selectedRelationKey() === relation.key;
  }

  /**
   * A row of «Conexiones», or an arrow on the map: opens the relation view, closing a pending
   * removal confirmation. A second press on the selected row closes the editor, as the pressed
   * state says.
   */
  selectRelation(relation: EditorRelation): void {
    if (this.isSelectedRelation(relation)) {
      this.closeEdgeEditor(true);
      return;
    }
    this.selectedRelationKey.set(relation.key);
    this.openContextualPanel();
    this.edgeSaving.set(false);
    this.confirmRemoveRelation.set(false);
    this.announce('graphEditor.edge.opened', { text: this.relationText(relation) });
  }

  /**
   * Escape and the view's back arrow (the relation view's `back`, which ignores Escape while the
   * removal confirmation is open): back to the node's tabs; `returnFocus` puts focus on the row
   * again. Selecting a node or a unit also calls it, without moving focus.
   */
  closeEdgeEditor(returnFocus: boolean): void {
    const key = this.selectedRelationKey();
    if (!key) return;
    this.selectedRelationKey.set(null);
    this.contextualPanelOpen.set(false);
    this.confirmRemoveRelation.set(false);
    if (returnFocus) this.focusAfterRender(`[data-relation-key="${CSS.escape(key)}"]`);
  }

  /**
   * «Guardar» of an informational relation: its own label (blank falls back to the type) and
   * visibility, saved at once. A failure keeps what was typed and shows the error. Ignored for a
   * REQUIRES relation, one without an id, or while a save is in flight.
   */
  saveRelation(): void {
    const relation = this.selectedRelation();
    if (relation?.kind !== 'info' || !relation.relationId || this.edgeSaving()) return;
    const label = this.edgeLabel().trim();
    this.edgeError.set('');
    this.session.updateRelation(
      relation.relationId,
      { label: label || null, visible: this.edgeVisible() },
      () => {
        this.announce('graphEditor.edge.saved');
      },
      (err: unknown) => {
        this.failEdge('graphEditor.edge.saveFailed', err);
      },
    );
  }

  /**
   * «Eliminar relación» on an informational relation: asks first, since it is saved at once. A
   * REQUIRES relations are changed through the rule editor instead.
   */
  requestRemoveRelation(): void {
    if (this.selectedRelation()?.kind === 'info') this.confirmRemoveRelation.set(true);
  }

  /**
   * Confirmation of the removal modal. Removes exactly that informational relation, never every
   * connection between the pair, without waiting for any «Guardar». On success the view closes;
   * a failure keeps it open with the error.
   */
  removeRelation(): void {
    this.confirmRemoveRelation.set(false);
    const relation = this.selectedRelation();
    if (relation?.kind !== 'info' || !relation.relationId || this.edgeSaving()) return;
    const text = this.relationText(relation);
    this.edgeError.set('');
    this.session.removeRelation(
      relation.relationId,
      () => {
        this.selectedRelationKey.set(null);
        this.announce('graphEditor.edge.removed', { text });
        // No element of the current template has this id (the relation list is gone), so this
        // moves focus nowhere.
        this.focusAfterRender('#graph-relations-heading');
      },
      (err: unknown) => {
        this.failEdge('graphEditor.edge.removeFailed', err);
      },
    );
  }

  /** Open the rule editor belonging to the dependent endpoint. */
  editRequiresRule(): void {
    const relation = this.selectedRelation();
    if (relation?.kind !== 'requires') return;
    if (relation.targetKind === 'section') {
      const section = this.store.sectionById(relation.targetId);
      if (section?.courseSectionId) {
        this.editSectionFromGraph(section, 'rules');
      } else {
        this.openRules('section', relation.targetId);
      }
      this.selectedRelationKey.set(null);
      return;
    }
    this.openRules('node', relation.targetId);
    this.selectedRelationKey.set(null);
  }

  /**
   * Shows a failed save or removal of a relation under its fields and in the alert region, with
   * the reason the store resolves from the error (the store adds no toast for these saves).
   */
  private failEdge(key: string, err: unknown): void {
    const message = this.store.failureMessage(err, this.i18n.t(key));
    this.edgeError.set(message);
    this.liveAlert.set(message);
  }

  /**
   * Focuses the first element inside the page that matches `selector` once the next render has
   * run, so an element that is about to appear exists; when none matches, focus does not move.
   */
  private focusAfterRender(selector: string): void {
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(selector)?.focus(), {
      injector: this.injector,
    });
  }

  // ---------------------------------------------------------------------------------------------
  // Leaving with unsaved rule drafts: the shared unsaved-changes guard asks this page.
  // ---------------------------------------------------------------------------------------------

  /** Opens the leave confirmation («Descartar y salir» or «Seguir editando»). */
  readonly confirmLeave = signal(false);
  /** The answer the router waits for, shared by repeated guard calls while the modal is open. */
  private leaveDecision?: Promise<boolean>;
  /** Settles `leaveDecision` from the modal. */
  private leaveResolver?: (leave: boolean) => void;

  /** The modal's text, with the names of every node that has a rule draft. */
  readonly leaveMessage = computed(() =>
    this.i18n.t('graphEditor.leave.message', { names: this.dirtyNames().join(', ') }),
  );

  /**
   * Asked by `unsavedChangesGuard` on any navigation away. Leaving keeps nothing: with drafts, the
   * teacher discards them or stays. Saving from here is not offered, since each owner's rule is
   * saved and confirmed on its own. Without rule drafts it answers `true` at once; unsaved
   * «Datos» changes are not guarded.
   */
  canLeave(): boolean | Promise<boolean> {
    if (this.drafts().size === 0) return true;
    this.confirmLeave.set(true);
    this.leaveDecision ??= new Promise<boolean>(resolve => {
      this.leaveResolver = resolve;
    });
    return this.leaveDecision;
  }

  /**
   * The leave modal's answer: leaving drops every draft and lets the navigation through; staying
   * keeps them and cancels it. The settled answer is forgotten, so a later navigation asks afresh.
   */
  resolveLeave(leave: boolean): void {
    this.confirmLeave.set(false);
    if (leave) {
      this.drafts.set(new Map());
      this.stashes.set(new Map());
    }
    this.leaveResolver?.(leave);
    this.leaveResolver = undefined;
    this.leaveDecision = undefined;
  }

  // ---------------------------------------------------------------------------------------------
  // Announcements.
  // ---------------------------------------------------------------------------------------------

  /** Polite status region: selection, edits, saves. */
  readonly liveStatus = signal('');
  /** Assertive region: refusals and failures. */
  readonly liveAlert = signal('');

  /** Writes a translated message to the polite region. */
  private announce(key: string, params?: Record<string, string | number>): void {
    this.liveStatus.set(this.i18n.t(key, params));
  }

  /** A policy refusal in words: popover rows, invalid notes and refused relation options. */
  protected reasonText(reasons: readonly PrerequisiteRejection[]): string {
    return describePrerequisiteRejection(reasons, (key, params) => this.i18n.t(key, params));
  }

  /** Translated node type («Desafío práctico»); empty for a node without a type. */
  protected typeLabel(activity: EditorNode): string {
    return activity.type ? this.i18n.t(NODE_TYPE_LABEL[activity.type]) : '';
  }
}
