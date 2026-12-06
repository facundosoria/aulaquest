import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  signal,
  untracked,
  viewChild,
  viewChildren,
  ViewEncapsulation,
} from '@angular/core';
import { Router } from '@angular/router';

import { finalize, forkJoin } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericModal,
} from '@2026-p4-fe/ui';

import { FormSkeletonComponent } from '../../../../core/ui/form-skeleton/form-skeleton.component';
import { FormStepsSkeletonComponent } from '../../../../core/ui/form-skeleton/form-steps-skeleton.component';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import type { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { AuthService } from '../../../../core/auth/auth.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { safeReturnUrl } from '../../../../core/utils/safe-return-url';
import { scrollPageToTop } from '../../../../core/utils/scroll-to-top';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { CourseContentService } from '../../../courses/data-access/course-content.service';
import {
  CatalogManageService,
  mapOffer,
} from '../../../marketplace/data-access/catalog-manage.service';
import type { CourseCatalogManageOffer } from '../../../marketplace/data-access/catalog-manage.models';
import { isEditableActivity, withSubsections } from '../../data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { NodeDraftStorage, type NodeDraft } from '../../data-access/node-draft/node-draft.storage';
import {
  NO_PREREQUISITE_OPTIONS,
  prerequisiteOptionsForNewNode,
  prerequisiteOptionsOf,
} from '../../domain/prerequisite-options';
import { flatRule, ruleLeavesTyped } from '../../domain/rule-tree';
import { savedNodeRuleOf } from '../../domain/graph-editor-projection';
import { nodeRuleCandidates } from '../../domain/unlock-rules';
import {
  editedNodeFromEditor,
  newNodeFromEditor,
} from '../../ui/entity-editor-dialog/editor-mappers';
import {
  EntityEditorDialogComponent,
  type EditorResult,
  type NodeEditorTab,
} from '../../ui/entity-editor-dialog/entity-editor-dialog.component';

/** Most resources one load can hold: every tab keeps a whole editor alive. */
export const MAX_BATCH_TABS = 8;

/** One tab of the load: it becomes one node. A `created` tab already has its node and stays hidden. */
/** What every node of a load takes from the first tab: its steps 2 and 3. */
const SHARED_KEYS = [
  'available',
  'availableFrom',
  'availableUntil',
  'alwaysAvailable',
  'isMandatory',
  'ruleIds',
  'ruleMode',
  'rule',
  'usesAi',
  'aiMode',
  'agentLevel',
  'aiRoles',
  'allowedItemEffects',
] as const satisfies readonly (keyof EditorResult)[];

export /** A tab of the load that waits for its node: its editor builds what is saved. */
interface BatchEntry {
  readonly slot: BatchSlot;
  readonly editor: EntityEditorDialogComponent;
  readonly resultOf: (editor: EntityEditorDialogComponent) => EditorResult;
}

interface BatchSlot {
  readonly id: string;
  readonly state: 'draft' | 'created';
}

/**
 * «Añadir contenido → Actividad o recurso» as a page, like the challenge node page: the node
 * editor the side panel used keeps every option it has (file, link, video, HTML or Markdown page,
 * availability, rules) and is hosted here inline, its tabs drawn as the steps beside the title.
 * The node is created at the end of its unit, as the panel did, and the page goes back to the course.
 */
@Component({
  selector: 'app-content-node-create-page',
  imports: [
    FormSkeletonComponent,
    FormStepsSkeletonComponent,
    EntityEditorDialogComponent,
    ErrorStateComponent,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    GenericModal,
    OverlayFocusDirective,
    PageComponent,
    TPipe,
  ],
  templateUrl: './content-node-create-page.component.html',
  styleUrl: './content-node-create-page.component.css',
  // The step strip is projected into the page header: its rules are scoped by the host tag.
  encapsulation: ViewEncapsulation.None,
  host: {
    '(window:beforeunload)': 'onBeforeUnload($event)',
    'data-hide-course-header': '',
    'data-hide-course-nav': '',
    // Like the challenge node page: the steps fit the window, so the course layout adds no
    // full-window height below them (that empty space made every step scroll).
    'data-fit-viewport': '',
  },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ContentNodeCreatePageComponent implements LeaveConfirmable {
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly facade = inject(CohortContextFacade);
  readonly permissions = inject(PermissionsService);
  private readonly auth = inject(AuthService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly marketCatalog = inject(CatalogManageService);
  private readonly contents = inject(CourseContentService);
  readonly store = inject(RoadmapStore);
  private readonly drafts = inject(NodeDraftStorage);

  /** Route `:cohortId`. */
  readonly cohortId = input.required<string>();
  /** Route `:sectionId`: the Courses section; absent for a unit that exists only in its roadmap. */
  readonly sectionId = input<string>();
  readonly nodeId = input<string>();
  readonly resumeNodeDraft = input<string>();
  readonly resourceId = input<string>();
  readonly resourceTitle = input<string>();
  readonly resourceUrl = input<string>();
  readonly resourceType = input<'FILE' | 'LINK' | 'VIDEO_EXTERNAL' | 'GITHUB_REPO'>();
  readonly resourceFormat = input<'html' | 'markdown'>();
  readonly openRichFormat = input<'html' | 'markdown'>();
  readonly repositoryId = input<string>();
  readonly draft = signal<NodeDraft | null>(null);
  /** Query `nodeUnitId`: the roadmap unit the node goes into. */
  readonly nodeUnitId = input<string>();
  readonly roadmapId = input<string>();
  readonly group = input<string>();
  readonly prerequisiteId = input<string>();
  readonly prerequisiteKind = input<'node' | 'section'>();
  /** Query `returnUrl`: the course page the teacher came from. */
  readonly returnUrl = input<string>();

  /** The editor hosted by the page: it owns the form, its tabs are this page's steps. */
  protected readonly editor = viewChild(EntityEditorDialogComponent);
  /** Every hosted editor, in the order of the tabs: the first one also owns steps 2 and 3. */
  readonly editors = viewChildren(EntityEditorDialogComponent);

  /**
   * The unit the node goes into: the one the page was sent with or, when this page's own store does
   * not have it (a subsection created a moment ago), the one of the Courses section in the route.
   */
  readonly unit = computed(() => {
    const nodeId = this.nodeId();
    if (nodeId)
      return withSubsections(this.store.sections()).find(unit =>
        unit.activities.some(node => node.id === nodeId),
      );
    const id = this.nodeUnitId();
    const byId = id ? this.store.sectionById(id) : undefined;
    if (byId) return byId;
    const courseSectionId = this.sectionId();
    return courseSectionId
      ? withSubsections(this.store.sections()).find(
          unit => unit.courseSectionId === courseSectionId,
        )
      : undefined;
  });
  readonly loading = computed(
    () =>
      (this.store.roadmapStatus() !== 'ready' && this.store.roadmapStatus() !== 'error') ||
      this.store.sectionSync().status === 'syncing',
  );
  readonly node = computed(() => this.unit()?.activities.find(node => node.id === this.nodeId()));
  readonly nodeMissing = computed(
    () => !!this.nodeId() && !this.loading() && (!this.node() || !isEditableActivity(this.node()!)),
  );
  readonly unitMissing = computed(() => !this.loading() && !this.unit() && !this.nodeId());
  readonly nodeRule = computed(() =>
    this.node() ? savedNodeRuleOf(this.node()!, this.store.connections()) : undefined,
  );
  readonly ruleIds = computed(() =>
    this.nodeRule()
      ? ruleLeavesTyped(this.nodeRule()!, 'node')
          .filter(leaf => leaf.kind === 'node')
          .map(leaf => leaf.id)
      : [],
  );
  readonly ruleCandidates = computed(() =>
    this.nodeId()
      ? nodeRuleCandidates(this.store.sections(), this.store.connections(), this.nodeId()!)
      : [],
  );
  readonly canWrite = computed(
    () =>
      this.facade.canWrite() ||
      (this.permissions.can('editRoadmap') &&
        !!this.facade.cohort() &&
        !this.facade.isLoading() &&
        !this.facade.error() &&
        !this.facade.isArchived()),
  );
  readonly aiEnabled = computed(() => this.facade.cohort()?.aiEnabled !== false);
  readonly currentUserId = computed(() => this.auth.currentUser()?.id ?? null);
  readonly isAdmin = this.tokenStore.isAdmin;

  readonly exitUrl = computed(
    () => safeReturnUrl(this.returnUrl() ?? null) ?? `/courses/${this.cohortId()}/general`,
  );
  /** The way back as an address with its query and its fragment, so the course opens where it was. */
  readonly backLink = computed(() => this.router.parseUrl(this.returnWithSelection()));

  /** Courses section the files of the new reading are published in. */
  readonly courseSectionId = computed(() => this.sectionId() ?? this.unit()?.courseSectionId ?? '');
  readonly materials = computed(() => this.store.materialChoicesOf(this.unit()?.id ?? ''));
  readonly ruleOptions = computed(() => {
    if (this.nodeId())
      return prerequisiteOptionsOf(this.store.sections(), this.store.connections(), this.nodeId()!);
    const unitId = this.unit()?.id;
    return unitId
      ? prerequisiteOptionsForNewNode(this.store.sections(), this.store.connections(), unitId)
      : NO_PREREQUISITE_OPTIONS;
  });

  private readonly marketOffers = this.marketCatalog.catalogResource(
    () => this.store.courseCohortId() ?? undefined,
  );
  /** Offers of the course catalog, with the name and effect the teacher picks from. */
  readonly itemOffers = computed<CourseCatalogManageOffer[]>(() => {
    if (this.marketOffers.error()) return [];
    return (this.marketOffers.value() ?? []).map(mapOffer);
  });

  /** The node is being created: a second «Guardar» must not create it twice. */
  readonly saving = signal(false);
  readonly saveError = signal('');
  readonly pendingTurnOff = signal<EditorResult | null>(null);
  readonly pendingNavigation = signal<{ url: string } | null>(null);
  /** The resources are being deleted before leaving. */
  readonly removingResources = signal(false);
  readonly removalFailed = signal(false);

  /**
   * Files and links published from this page and not linked to a node: publishing is immediate in
   * Courses, so leaving without saving the node would leave them behind as loose resources.
   */
  readonly sessionResources = computed(() =>
    this.draftEditors().flatMap(({ editor }) => editor.publishedResources()),
  );
  readonly sessionResourceNames = computed(() =>
    this.sessionResources()
      .map(resource => resource.title)
      .join(', '),
  );
  private leaveConfirmed = false;
  /** The unit is looked up in Courses once: a section that has none is not in the course. */
  private syncTried = false;

  /** Position of the step the editor is on. */
  readonly activeIndex = computed(() => {
    const editor = this.editor();
    if (!editor) return 0;
    return Math.max(
      0,
      editor.tabs().findIndex(tab => tab.id === editor.activeTab()),
    );
  });

  /** The tabs of the load: one resource each, one node each. A single tab is the page as it was. */
  readonly slots = signal<readonly BatchSlot[]>([{ id: 'slot-1', state: 'draft' }]);
  readonly activeSlotId = signal('slot-1');
  readonly maxBatchTabs = MAX_BATCH_TABS;
  /** What a screen reader hears when a tab is added or closed. */
  readonly liveMessage = signal('');
  /** The tab the teacher asked to close and whose content would be lost. */
  readonly pendingClose = signal<{ slotId: string; kind: 'resource' | 'text' } | null>(null);
  readonly closing = signal(false);
  readonly closeFailed = signal(false);
  private slotCounter = 1;

  /** More than one tab: the editors work as steps of the load. */
  readonly batch = computed(() => !this.nodeId() && this.slots().length > 1);
  readonly extraSlots = computed(() => this.slots().slice(1));
  /** The tabs that still wait for their node: the ones the strip lists. */
  readonly visibleSlots = computed(() => this.slots().filter(slot => slot.state === 'draft'));
  /** Steps 2 and 3 belong to the first editor; the others stay on the first step. */
  readonly onStep1 = computed(() => (this.editor()?.activeTab() ?? 'identity') === 'identity');

  /**
   * A tab cannot be left while its upload or a window of its editor is open, so a window of a hidden
   * tab never floats over another one.
   */
  readonly canSwitchTab = computed(() => {
    const editor = this.editorOf(this.activeSlotId());
    return (
      !editor ||
      !(
        editor.uploadingResource() ||
        editor.uploadModalOpen() ||
        editor.externalModalOpen() ||
        editor.htmlEditorOpen()
      )
    );
  });
  readonly canAddSlot = computed(
    () =>
      !this.nodeId() &&
      !this.saving() &&
      this.slots().length < MAX_BATCH_TABS &&
      this.canSwitchTab(),
  );
  /** The active tab shares its name with another one: a soft notice, saving is not blocked. */
  readonly duplicateTitle = computed(() => {
    const active = this.editorOf(this.activeSlotId());
    const title = active?.title().trim().toLowerCase();
    if (!title) return false;
    return this.draftEditors().some(
      ({ slot, editor }) =>
        slot.id !== this.activeSlotId() && editor.title().trim().toLowerCase() === title,
    );
  });
  /** Tabs that already have their node. */
  readonly createdCount = computed(
    () => this.slots().filter(slot => slot.state === 'created').length,
  );
  /** The node that could not be created, with the reason; its tab stays open. */
  readonly failure = signal<{ slotId: string; message: string } | null>(null);
  /** A node that was created without its resource linked, so the teacher knows where it went. */
  readonly unlinkedNote = signal('');
  readonly createLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.createdCount() > 0
        ? 'contentNodeCreate.batch.createRemaining'
        : 'contentNodeCreate.batch.createN',
      { count: this.visibleSlots().length },
    );
  });
  readonly failureText = computed(() => {
    const failure = this.failure();
    if (!failure) return '';
    this.i18n.lang();
    return this.i18n.t('contentNodeCreate.batch.failed', {
      name: this.labelOf(failure.slotId),
      reason: failure.message,
      done: this.createdCount(),
      total: this.slots().length,
    });
  });
  /** Ids of the nodes this load has created, in order. */
  private createdNodeIds: string[] = [];
  readonly closeName = computed(() => {
    const pending = this.pendingClose();
    return pending ? this.labelOf(pending.slotId) : '';
  });
  readonly closeResourceNames = computed(() => {
    const pending = this.pendingClose();
    const editor = pending ? this.editorOf(pending.slotId) : undefined;
    return (editor?.publishedResources() ?? []).map(resource => resource.title).join(', ');
  });

  /** The editor of a tab: the first tab is the page's own `viewChild`, the rest follow in order. */
  private editorOf(slotId: string): EntityEditorDialogComponent | undefined {
    const index = this.slots().findIndex(slot => slot.id === slotId);
    if (index < 0) return undefined;
    return index === 0 ? this.editor() : this.editors()[index];
  }

  /** The editors of the tabs that wait for their node, with their tab. */
  private draftEditors(): { slot: BatchSlot; editor: EntityEditorDialogComponent }[] {
    const result: { slot: BatchSlot; editor: EntityEditorDialogComponent }[] = [];
    for (const slot of this.slots()) {
      const editor = slot.state === 'draft' ? this.editorOf(slot.id) : undefined;
      if (editor) result.push({ slot, editor });
    }
    return result;
  }

  /** Name of a tab: the node's name, or «Recurso N» while it has none. */
  labelOf(slotId: string): string {
    const name = this.editorOf(slotId)?.title().trim();
    if (name) return name;
    const number = this.visibleSlots().findIndex(slot => slot.id === slotId) + 1;
    return this.i18n.t('contentNodeCreate.batch.tabDefault', { number: Math.max(number, 1) });
  }

  /** One editor is on screen at a time: the active tab on step 1, the first editor on steps 2 and 3. */
  isShown(slotId: string): boolean {
    if (!this.batch()) return true;
    if (!this.onStep1()) return slotId === 'slot-1';
    return (
      slotId === this.activeSlotId() &&
      this.slots().find(slot => slot.id === slotId)?.state === 'draft'
    );
  }

  /** The first tab keeps the shared steps, so it stays while there are others. */
  closable(slot: BatchSlot): boolean {
    return slot.id !== 'slot-1' && this.visibleSlots().length > 1;
  }

  addSlot(): void {
    if (!this.canAddSlot()) return;
    const id = `slot-${++this.slotCounter}`;
    this.slots.update(list => [...list, { id, state: 'draft' }]);
    this.activeSlotId.set(id);
    this.liveMessage.set(
      this.i18n.t('contentNodeCreate.batch.announceAdded', { number: this.visibleSlots().length }),
    );
    this.focusLater(`#cn-panel-${id} input`);
  }

  selectSlot(slotId: string): boolean {
    if (slotId === this.activeSlotId()) return true;
    if (!this.canSwitchTab()) return false;
    this.activeSlotId.set(slotId);
    return true;
  }

  /** Arrows, Home and End move between the tabs; Delete asks to close the one in focus. */
  onTabKeydown(event: KeyboardEvent, index: number): void {
    const list = this.visibleSlots();
    const count = list.length;
    let next: number;
    switch (event.key) {
      case 'ArrowRight':
        next = (index + 1) % count;
        break;
      case 'ArrowLeft':
        next = (index - 1 + count) % count;
        break;
      case 'Home':
        next = 0;
        break;
      case 'End':
        next = count - 1;
        break;
      case 'Delete': {
        const slot = list[index];
        if (slot && this.closable(slot)) {
          event.preventDefault();
          this.askCloseSlot(slot.id);
        }
        return;
      }
      default:
        return;
    }
    event.preventDefault();
    const target = list[next];
    if (target && this.selectSlot(target.id)) this.focusLater(`#cn-tab-${target.id}`);
  }

  /** Closing asks first when the tab holds an uploaded resource or what was typed. */
  askCloseSlot(slotId: string): void {
    const slot = this.slots().find(candidate => candidate.id === slotId);
    const editor = this.editorOf(slotId);
    if (!slot || !editor || !this.closable(slot) || editor.saveBlocked() || this.closing()) return;
    this.closeFailed.set(false);
    if (editor.publishedResources().length > 0) {
      this.pendingClose.set({ slotId, kind: 'resource' });
    } else if (editor.formDirty()) {
      this.pendingClose.set({ slotId, kind: 'text' });
    } else {
      this.removeSlot(slotId);
    }
  }

  confirmClose(): void {
    const pending = this.pendingClose();
    if (!pending || this.closing()) return;
    const resources = this.editorOf(pending.slotId)?.publishedResources() ?? [];
    if (resources.length === 0) {
      this.pendingClose.set(null);
      this.removeSlot(pending.slotId);
      return;
    }
    this.closing.set(true);
    this.closeFailed.set(false);
    forkJoin(resources.map(resource => this.contents.deleteContent(resource.id, { quiet: true })))
      .pipe(finalize(() => this.closing.set(false)))
      .subscribe({
        next: () => {
          this.pendingClose.set(null);
          this.removeSlot(pending.slotId);
        },
        error: () => this.closeFailed.set(true),
      });
  }

  cancelClose(): void {
    if (this.closing()) return;
    this.closeFailed.set(false);
    this.pendingClose.set(null);
  }

  private removeSlot(slotId: string): void {
    const visible = this.visibleSlots();
    const index = visible.findIndex(slot => slot.id === slotId);
    const neighbour = visible[index - 1] ?? visible[index + 1];
    this.slots.update(list => list.filter(slot => slot.id !== slotId));
    if (neighbour && this.activeSlotId() === slotId) this.activeSlotId.set(neighbour.id);
    this.liveMessage.set(this.i18n.t('contentNodeCreate.batch.announceClosed'));
    if (neighbour) this.focusLater(`#cn-tab-${neighbour.id}`);
  }

  private focusLater(selector: string): void {
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(selector)?.focus(), {
      injector: this.injector,
    });
  }

  constructor() {
    // The shell scrolls inside, so a page opened from a long one would keep its scroll: the page
    // starts at its top, and again once it has loaded and grown.
    effect(() => {
      this.loading();
      untracked(() =>
        afterNextRender(() => scrollPageToTop(this.host.nativeElement), {
          injector: this.injector,
        }),
      );
    });
    // This route has its own store: open the course, then read the files its unit can link.
    effect(() => {
      const cohortId = this.cohortId();
      const roadmapId = this.roadmapId();
      const group = this.group();
      untracked(() => {
        if (roadmapId) this.store.open(cohortId, roadmapId);
        else this.store.ensureOpen(cohortId);
        if (group) this.store.selectGroup(group);
      });
    });
    // A subsection created a moment ago has no unit yet: Courses is synced once to bring it in, as
    // the course page does before sending the teacher here.
    effect(() => {
      if (this.store.roadmapStatus() !== 'ready' || this.unit() || this.syncTried) return;
      this.syncTried = true;
      untracked(() => this.store.syncSections({ quiet: true }));
    });
    effect(() => {
      if (this.unit()) untracked(() => this.store.loadMaterials());
    });
    effect(() => {
      const unit = this.unit();
      if (unit && this.resumeNodeDraft() === '1' && !this.draft()) {
        const draft = this.drafts.take(unit.id);
        if (draft) untracked(() => this.draft.set(draft));
      }
    });
    // The window of availability is the whole step: show it open instead of a closed card.
    effect(() => {
      const editor = this.editor();
      if (editor) untracked(() => editor.setGroupOpen('retries', true));
    });
  }

  /**
   * Opens the step the teacher clicked in the strip beside the title. Going back is always free;
   * going forward asks for the same as «Siguiente»: the editor shows what the step is missing.
   */
  goToStep(id: string): void {
    const editor = this.editor();
    if (!editor) return;
    const tabs = editor.tabs();
    const target = tabs.findIndex(tab => tab.id === id);
    if (target < 0) return;
    if (!this.nodeId() && target > this.activeIndex()) {
      // Every tab needs its name and resource before the shared steps: the first one that lacks
      // them is opened and says what is missing.
      for (const { slot, editor: candidate } of this.draftEditors()) {
        if (candidate.canAdvance()) continue;
        this.activeSlotId.set(slot.id);
        editor.activeTab.set('identity');
        candidate.nextStep();
        return;
      }
    }
    editor.activeTab.set(id as NodeEditorTab);
  }

  /** Creates the node at the end of its unit, with the rule only if the teacher opened the rules. */
  onSave(result: EditorResult, confirmed = false): void {
    const unit = this.unit();
    if (!unit || this.saving()) return;
    if (this.batch()) {
      this.createBatch(unit.id);
      return;
    }
    if (!result.title.trim()) return;
    const current = this.node();
    if (this.nodeId()) {
      if (!current || !isEditableActivity(current)) return;
      if (
        !confirmed &&
        result.available === false &&
        (current.available ?? true) &&
        this.store.requirersOf(current.id).length
      ) {
        this.pendingTurnOff.set(result);
        return;
      }
      this.saving.set(true);
      this.saveError.set('');
      this.store.saveNodeEdit(
        unit.id,
        current,
        editedNodeFromEditor(result, current),
        result,
        () => {
          this.saving.set(false);
          this.leaveTo(this.returnWithSelection());
        },
        error => {
          this.saving.set(false);
          this.saveError.set(
            this.store.failureMessage(error, this.i18n.t('graphEditor.nodeActions.saveFailed')),
          );
        },
        { inlineError: true },
      );
      return;
    }
    this.saving.set(true);
    const done = (created?: { id: string }): void => {
      this.saving.set(false);
      const tree = this.router.parseUrl(this.exitUrl());
      if (
        created &&
        tree.root.children['primary']?.segments.some(segment => segment.path === 'map')
      ) {
        tree.queryParams = { ...tree.queryParams, select: created.id };
      }
      this.leaveTo(this.router.serializeUrl(tree));
    };
    const failed = (): void => this.saving.set(false);
    if (result.ruleIds === undefined) {
      this.store.addActivityAfterPrevious(unit.id, newNodeFromEditor(result), done, failed);
    } else {
      this.store.addActivityAt(
        unit.id,
        newNodeFromEditor(result),
        '__end',
        done,
        failed,
        result.rule ?? flatRule(result.ruleMode ?? 'AND', result.ruleIds),
      );
    }
  }

  /**
   * Creates one node per tab, in the order of the tabs and one after the other: each waits for the
   * previous one and for the reload of the unit, so every node lands after the last one. Nothing is
   * sent when a tab cannot be saved. A node that fails stops the queue: the ones already created
   * stay, and saving again sends only the rest.
   */
  private createBatch(unitId: string): void {
    const host = this.editor();
    if (!host) return;
    const drafts = this.draftEditors();
    for (const { slot, editor } of drafts) {
      if (editor.canSave()) continue;
      this.activeSlotId.set(slot.id);
      host.activeTab.set('identity');
      editor.save();
      return;
    }
    const shared = host.snapshot();
    const resultOf = (editor: EntityEditorDialogComponent): EditorResult => {
      const result: EditorResult = { ...editor.snapshot() };
      for (const key of SHARED_KEYS) Object.assign(result, { [key]: shared[key] });
      return result;
    };
    const queue = drafts.map(({ slot, editor }) => ({ slot, editor, resultOf }));
    this.saving.set(true);
    this.saveError.set('');
    this.failure.set(null);
    this.unlinkedNote.set('');
    this.createFrom(unitId, queue, 0);
  }

  private createFrom(unitId: string, queue: readonly BatchEntry[], index: number): void {
    const entry = queue[index];
    if (!entry) {
      this.finishBatch();
      return;
    }
    const { slot, editor } = entry;
    // The resource of a tab is published only now, right before its node, so a tab that is never
    // reached leaves nothing in the course and a failure stops with every earlier node complete.
    editor.commitPendingResource().subscribe({
      next: () => this.createNodeOf(unitId, queue, index, entry.resultOf(editor)),
      error: () => {
        this.saving.set(false);
        this.failure.set({ slotId: slot.id, message: editor.commitError() });
        this.activeSlotId.set(slot.id);
        this.editor()?.activeTab.set('identity');
        this.liveMessage.set(this.failureText());
      },
    });
  }

  private createNodeOf(
    unitId: string,
    queue: readonly BatchEntry[],
    index: number,
    result: EditorResult,
  ): void {
    const { slot } = queue[index];
    const markCreated = (): void =>
      this.slots.update(list =>
        list.map(item => (item.id === slot.id ? { ...item, state: 'created' as const } : item)),
      );
    const rule =
      result.ruleIds === undefined
        ? undefined
        : (result.rule ?? flatRule(result.ruleMode ?? 'AND', result.ruleIds));
    this.store.addActivityAt(
      unitId,
      newNodeFromEditor(result),
      '__end',
      created => {
        markCreated();
        if (!created) {
          // The node exists but its resource was not linked: sending it again would duplicate it.
          this.saving.set(false);
          this.unlinkedNote.set(
            this.i18n.t('contentNodeCreate.batch.createdUnlinked', { name: result.title }),
          );
          this.openFirstDraft();
          return;
        }
        this.createdNodeIds.push(created.id);
        this.createFrom(unitId, queue, index + 1);
      },
      error => {
        this.saving.set(false);
        this.failure.set({
          slotId: slot.id,
          message: this.store.failureMessage(
            error,
            this.i18n.t('graphEditor.nodeActions.saveFailed'),
          ),
        });
        this.activeSlotId.set(slot.id);
        this.editor()?.activeTab.set('identity');
        this.liveMessage.set(this.failureText());
      },
      rule,
      { silent: index < queue.length - 1, awaitReload: true },
    );
  }

  /** Back to the first tab that still waits for its node, with the shared steps closed. */
  private openFirstDraft(): void {
    const first = this.visibleSlots()[0];
    if (first) this.activeSlotId.set(first.id);
    this.editor()?.activeTab.set('identity');
  }

  private finishBatch(): void {
    this.saving.set(false);
    const tree = this.router.parseUrl(this.exitUrl());
    const firstId = this.createdNodeIds[0];
    if (
      firstId &&
      tree.root.children['primary']?.segments.some(segment => segment.path === 'map')
    ) {
      tree.queryParams = { ...tree.queryParams, select: firstId };
    }
    this.leaveTo(this.router.serializeUrl(tree));
  }

  /** Shows the tab that failed. */
  goToFailedTab(): void {
    const failure = this.failure();
    if (!failure || !this.selectSlot(failure.slotId)) return;
    this.editor()?.activeTab.set('identity');
    this.focusLater('#cn-tab-' + failure.slotId);
  }

  readonly turnOffMessage = computed(() =>
    this.store
      .requirersOf(this.nodeId() ?? '')
      .map(node => node.name)
      .join(', '),
  );

  confirmTurnOff(): void {
    const result = this.pendingTurnOff();
    this.pendingTurnOff.set(null);
    if (result) this.onSave(result, true);
  }

  private returnWithSelection(): string {
    const tree = this.router.parseUrl(this.exitUrl());
    if (this.nodeId()) tree.queryParams = { ...tree.queryParams, select: this.nodeId() };
    return this.router.serializeUrl(tree);
  }

  /** The editor already asked before discarding what was typed. */
  cancel(): void {
    if (this.saving()) return;
    if (this.sessionResources().length > 0) {
      this.pendingNavigation.set({ url: this.returnWithSelection() });
      return;
    }
    this.leaveTo(this.returnWithSelection());
  }

  private leaveTo(url: string): void {
    this.leaveConfirmed = true;
    void this.router.navigateByUrl(url).then(departed => {
      if (!departed) this.leaveConfirmed = false;
    });
  }

  /** Asked by the route guard: unsaved work holds the navigation and opens the confirmation. */
  canLeave(targetUrl: string): boolean {
    if (this.leaveConfirmed || !this.hasUnsavedWork()) return true;
    if (!this.pendingNavigation()) this.pendingNavigation.set({ url: targetUrl });
    return false;
  }

  /** Something typed, or a resource published, that no saved node holds yet. */
  private hasUnsavedWork(): boolean {
    return (
      this.draftEditors().some(({ editor }) => editor.formDirty()) ||
      this.sessionResources().length > 0
    );
  }

  confirmLeave(): void {
    // Resources published from this page never stay without a node: they are deleted or the node is saved.
    if (this.sessionResources().length > 0) return;
    const pending = this.pendingNavigation();
    this.pendingNavigation.set(null);
    if (pending) this.leaveTo(pending.url);
  }

  cancelLeave(): void {
    if (this.removingResources()) return;
    this.removalFailed.set(false);
    this.pendingNavigation.set(null);
  }

  /** Leaves and deletes the resources published from this page, so none is left loose. */
  removeResourcesAndLeave(): void {
    const pending = this.pendingNavigation();
    const resources = this.sessionResources();
    if (!pending || this.removingResources()) return;
    if (resources.length === 0) {
      this.pendingNavigation.set(null);
      this.leaveTo(pending.url);
      return;
    }
    this.removingResources.set(true);
    this.removalFailed.set(false);
    forkJoin(resources.map(resource => this.contents.deleteContent(resource.id, { quiet: true })))
      .pipe(finalize(() => this.removingResources.set(false)))
      .subscribe({
        next: () => {
          this.pendingNavigation.set(null);
          this.leaveTo(pending.url);
        },
        error: () => this.removalFailed.set(true),
      });
  }

  onBeforeUnload(event: BeforeUnloadEvent): void {
    if (this.leaveConfirmed || !this.hasUnsavedWork()) return;
    event.preventDefault();
    event.returnValue = '';
  }
}
