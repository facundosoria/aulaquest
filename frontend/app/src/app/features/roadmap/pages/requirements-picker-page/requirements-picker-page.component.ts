import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { map } from 'rxjs';

import {
  GenericButton,
  GenericConfirmModal,
  GenericButtonStyle,
  GenericIconButton,
  GenericInput,
  GenericModal,
  GenericPageLoading,
  GenericSearchField,
  GenericSegmented,
  GenericSelect,
  GenericTitle,
  GenericTooltip,
  type GenericSegmentedOption,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import type { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  BreadcrumbService,
  PageCrumb,
} from '../../../../core/layout/breadcrumb/breadcrumb.service';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
  stripOrganizationRoutePrefix,
} from '../../../../core/organization/organization-route.util';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { injectCourseName } from '../../data-access/course-name';
import { ROADMAP_HELP_TOPICS } from '../../help-topics';
import { BackLinkComponent } from '../../../../shared/ui/back-link/back-link.component';
import type {
  Activity,
  PrerequisiteMode,
  RuleGroup,
  Section,
} from '../../data-access/roadmap/roadmap.models';
import {
  isEditableActivity,
  prerequisiteModeOf,
  withSubsections,
} from '../../data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import {
  describePrerequisiteRejection,
  type PrerequisiteRejection,
  type PrerequisiteVerdict,
} from '../../domain/prerequisite-policy';
import { savedNodeRuleOf } from '../../domain/graph-editor-projection';
import { regionThemeOf } from '../../domain/region-theme';
import {
  combinedRuleOf,
  needsRuleTree,
  parseMinXp,
  ruleLeaves,
  validateRule,
} from '../../domain/rule-tree';
import {
  addEmptyDraftGroup,
  applyCandidateBatch,
  canvasVerdictOf,
  dissolveDraftGroup,
  draftFromRule,
  draftGroupIds,
  draftLeafIds,
  draftToRule,
  emptyRequirementDraft,
  invalidDraftLeafIds,
  invalidMinXpGroupIds,
  isInternalUrl,
  removeDraftLeaf,
  requirementCanvasOf,
  requirementItemsOf,
  setDraftMinXp,
  setDraftOp,
  type RequirementDraft,
  type RequirementDraftNode,
  type RequirementOwner,
} from '../../domain/requirement-picker';
import { prerequisitesOf } from '../../domain/unlock-rules';
import { NODE_TYPE_LABEL } from '../../ui/labels';
import { foldText } from '../../../../core/utils/fold-text';

/**
 * Id of the root group: it is the rule itself, not one of its groups. The domain helpers read 0 as
 * the root, so every pick, the panel's «Todas / Cualquiera» and the minimum XP target it.
 */
const ROOT_GROUP = 0;
/**
 * Todas / Disponibles / Seleccionadas: every candidate, only the ones that can still be picked
 * (eligible and not picked yet), or only the picked ones, which replaces a second list of picks.
 */
type ListFilter = 'all' | 'available' | 'picked';

/** A node inside a unit, as the unfolded row lists it. */
interface UnitContent {
  /** Node id; the `track` key of the unfolded list. */
  readonly id: string;
  /** Node name; its `title` shows it in full when the row cuts it. */
  readonly name: string;
  /** Node type, already translated through `NODE_TYPE_LABEL`. */
  readonly type: string;
  /** How many elements the node's saved rule requires, groups included; 0 hides the lock. */
  readonly requires: number;
  readonly picked: boolean;
  readonly eligible: boolean;
  readonly short: string;
  readonly full: string;
}

/**
 * A draft that asks for nothing: no requirement and no positive minimum XP. The summary reads it as
 * «Sin prerrequisitos»; a minimum of 0, or text that is not a positive number, asks for nothing
 * here (the save still refuses text that is not a whole number).
 */
function isOpenDraft(draft: RequirementDraft): boolean {
  return draft.operands.length === 0 && !(validMinXp(draft.minXpText) > 0);
}

/**
 * The minimum XP the save would actually send: a whole number of 0 or more, read with the same
 * `parseMinXp` the save uses, so the summary never announces a value the save refuses. Anything
 * else (blank, negative, decimal, text) reads as 0.
 */
function validMinXp(text: string): number {
  const xp = parseMinXp(text);
  return xp !== undefined && Number.isFinite(xp) ? xp : 0;
}

/**
 * Prerequisites of a unit or a node (`teacher/course/:id/requirements?owner=section|node&id=…`),
 * opened from the learning map as a secondary workspace.
 *
 * It answers one question: what must the student complete before this one? The candidates are
 * compact rows (units with their biome and node count, or nodes with their type and unit), found
 * by a search and filters; a click on a row picks or unpicks it at once, and the chevron of a unit
 * only unfolds its nodes. The access panel infers the state from what is picked (nothing means no
 * prerequisites), offers «Todas» or «Cualquiera» from two members on, an optional minimum XP
 * behind a button and a one-line summary in plain language. Groups (`A y (B o C)`) live behind
 * «Combinar condiciones», a modal that edits a copy of the draft and previews it as a tree.
 *
 * Eligibility comes from the shared prerequisite policy: refused candidates stay visible, disabled,
 * with a short reason. Saved prerequisites the policy now refuses stay in the rule, marked, and
 * the save waits until they are removed. «Guardar y volver» uses the node or unit rules endpoint
 * the store already has and returns to `returnUrl`. See `docs/roadmap/prerequisites-screen.md`.
 */
@Component({
  selector: 'app-requirements-picker-page',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    BackLinkComponent,
    HelpHintComponent,
    ErrorStateComponent,
    GenericButton,
    GenericConfirmModal,
    GenericButtonStyle,
    GenericIconButton,
    GenericInput,
    GenericModal,
    GenericPageLoading,
    GenericSearchField,
    GenericSegmented,
    GenericSelect,
    GenericTitle,
    GenericTooltip,
    OverlayFocusDirective,
    RouterLink,
    TPipe,
  ],
  templateUrl: './requirements-picker-page.component.html',
  styleUrl: './requirements-picker-page.component.css',
})
export class RequirementsPickerPageComponent implements LeaveConfirmable {
  protected readonly helpTopics = ROADMAP_HELP_TOPICS;
  /** Translates every label, summary and screen-reader announcement of the screen. */
  private readonly i18n = inject(I18nPort);
  /**
   * The shared roadmap store: the sections and connections the canvas is built from, the load
   * status the template branches on, and the rules endpoints `save()` calls. Public because the
   * template reads `roadmapStatus()` and calls `reload()`.
   */
  readonly store = inject(RoadmapStore);
  /** Source of `:id` and of the `owner`, `id` and `returnUrl` query params. */
  private readonly route = inject(ActivatedRoute);
  /** Navigates back to `returnUrl` in `leave()`. */
  private readonly router = inject(Router);
  /** Lets `afterNextRender` run from event handlers, which are outside an injection context. */
  private readonly injector = inject(Injector);
  /** Host element, to find the XP input and the rule heading that take the focus after a render. */
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /**
   * Course of the route; reading it as a signal keeps the page right if only `:id` changes. It
   * opens the course in the store, builds the fallback `returnUrl` and is part of `ownerKey`.
   */
  readonly courseCohortId = toSignal(
    this.route.paramMap.pipe(map(params => params.get('id') ?? '')),
    { initialValue: this.route.snapshot.paramMap.get('id') ?? '' },
  );

  /** Name of the course from Courses for location breadcrumbs and course back labels. */
  readonly courseName = injectCourseName(this.courseCohortId);

  /**
   * Query params as a signal: `owner`, `id` and `returnUrl` are read from it, so a reused route
   * with new params recomputes every owner-dependent value instead of keeping the first one.
   */
  private readonly query = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });

  /** Whose prerequisites are being picked. Anything but `section` falls back to `node`. */
  readonly owner = computed<RequirementOwner>(() =>
    this.query().get('owner') === 'section' ? 'section' : 'node',
  );

  /**
   * Id of the unit or node whose rule is edited. Empty when the query has none, which leaves
   * `canvas` null and shows «No se encontró el elemento».
   */
  readonly ownerId = computed(() => this.query().get('id') ?? '');

  /**
   * Route reuse must never carry a draft into another node, unit or course. Every per-owner
   * `linkedSignal` (the edited draft, search, filters, unfolded unit, XP field and its error, save
   * error) uses it as source and resets when it changes; `save()` compares it to drop an answer
   * that arrives for a previous owner.
   */
  private readonly ownerKey = computed(() =>
    JSON.stringify([this.courseCohortId(), this.owner(), this.ownerId()]),
  );
  private readonly leaving = linkedSignal({ source: this.ownerKey, computation: () => false });

  /**
   * Where «Volver» goes: the editor that opened the screen, never another site. Read by the back
   * link, the error states and `leave()`; without a usable `returnUrl` it falls back to the course
   * map, or to the teacher home when there is no course either.
   */
  readonly returnUrl = computed(() => {
    const prefix = organizationPathPrefix(this.router.url);
    const given = this.query().get('returnUrl');
    if (isInternalUrl(given)) return scopeOrganizationPath(prefix, given);
    const course = this.courseCohortId();
    const fallback = course ? `/roadmap/teacher/course/${course}/map` : '/roadmap/teacher';
    return scopeOrganizationPath(prefix, fallback);
  });

  /** Parsed return URL so `[routerLink]` preserves query parameters and fragments. */
  readonly returnLink = computed(() => this.router.parseUrl(this.returnUrl()));

  /** Back link label matching the actual destination (map, course, or generic fallback). */
  readonly backLabel = computed(() => {
    this.i18n.lang();
    const clean = stripOrganizationRoutePrefix(this.returnUrl());
    if (/\/(?:map|graph)\/?$/.test(clean)) {
      return this.i18n.t('requirementsPicker.backToMap');
    }
    if (/^\/courses\/[^/]+\/general\/?$/.test(clean)) {
      const name = this.courseName();
      return name
        ? this.i18n.t('navbar.backTo', { target: name })
        : this.i18n.t('courseEditor.backToCourse');
    }
    return this.i18n.t('requirementsPicker.back');
  });

  /** Page title naming the owner; the name is empty while the canvas loads or the owner is gone. */
  readonly heading = computed(() =>
    this.i18n.t(
      this.owner() === 'section'
        ? 'requirementsPicker.headingUnit'
        : 'requirementsPicker.headingNode',
      { name: this.canvas()?.ownerName ?? '' },
    ),
  );

  /** What the screen decides, under the title, worded for a unit or a node. */
  readonly subtitle = computed(() =>
    this.i18n.t(
      this.owner() === 'section'
        ? 'requirementsPicker.subtitleUnit'
        : 'requirementsPicker.subtitleNode',
    ),
  );

  /**
   * Opens the course of the route in the store. `ensureOpen` skips the request when that course is
   * already open (the usual case, coming from the map), and `untracked` keeps the signals the store
   * reads while opening from re-running the effect: only a new `:id` opens again.
   */
  constructor() {
    inject(BreadcrumbService).bindPageCrumbs(() => {
      this.i18n.lang();
      const courseId = this.courseCohortId();
      const name = this.courseName();
      const crumbs: PageCrumb[] = [
        { label: this.i18n.t('navbar.items.courses'), path: '/courses' },
      ];
      if (courseId && name) {
        crumbs.push({
          label: name,
          path: `/courses/${encodeURIComponent(courseId)}/general`,
        });
      }
      const cleanReturn = stripOrganizationRoutePrefix(this.returnUrl());
      if (/\/(?:map|graph)\/?$/.test(cleanReturn)) {
        crumbs.push({
          label: this.i18n.t('graphEditor.title'),
          path: this.returnUrl(),
        });
      }
      return crumbs;
    }, 'section');
    effect(() => {
      const course = this.courseCohortId();
      const roadmap = this.query().get('roadmap');
      if (course) untracked(() => this.store.open(course, roadmap));
    });
  }

  /**
   * Units and nodes with the policy's verdict; `null` while loading or when the owner is gone. Once
   * the store is no longer loading, `null` is what shows «No se encontró el elemento».
   */
  readonly canvas = computed(() =>
    requirementCanvasOf(
      this.store.sections(),
      this.owner(),
      this.ownerId(),
      this.store.connections(),
    ),
  );

  /**
   * The policy's verdict per candidate, for adding and for the save boundary. Without a canvas
   * every id is refused as `missing`, so nothing can be added while the roadmap loads.
   */
  private readonly verdictOf = computed(() => {
    const canvas = this.canvas();
    return canvas
      ? canvasVerdictOf(canvas, this.owner())
      : (): PrerequisiteVerdict => ({ allowed: false, reasons: ['missing'] });
  });

  /** Every section, subsections included, by id: each card's biome and the nodes a unit unfolds. */
  private readonly sectionsById = computed(
    () => new Map(withSubsections(this.store.sections()).map(section => [section.id, section])),
  );

  /**
   * The unit or node being edited, as the store has it; `undefined` when it is gone. Its saved rule
   * seeds the draft, and `save()` sends nothing without it.
   */
  private readonly ownerElement = computed<Activity | Section | undefined>(() => {
    const id = this.ownerId();
    const sections = withSubsections(this.store.sections());
    if (this.owner() === 'section') return sections.find(section => section.id === id);
    return sections.flatMap(section => section.activities).find(node => node.id === id);
  });

  /** The rule as it is saved, flat fields included: the starting point of the draft. */
  private readonly savedRule = computed<RuleGroup | undefined>(() => {
    const element = this.ownerElement();
    if (!element) return undefined;
    if ('activities' in element) {
      const section = element;
      // A unit keeps a tree only when its flat fields cannot say the rule (groups or a minimum XP).
      if (section.rule && needsRuleTree(section.rule)) return section.rule;
      return {
        op: section.prerequisiteMode ?? 'AND',
        operands: (section.prerequisiteSectionIds ?? []).map(id => ({ elementId: id })),
      };
    }
    const node = element;
    const grouped = combinedRuleOf(node);
    if (grouped) return grouped;
    // A flat node rule lives in the connections that point at the node, not on the node itself.
    return {
      op: prerequisiteModeOf(node),
      operands: prerequisitesOf(this.store.connections(), node.id).map(id => ({ elementId: id })),
    };
  });

  /**
   * Elements the policy lets the owner require, never itself. `draftFromRule` checks the saved
   * leaves against it.
   */
  private readonly selectableIds = computed(() => {
    const canvas = this.canvas();
    if (!canvas) return new Set<string>();
    return new Set([
      ...canvas.units.filter(unit => unit.eligible).map(unit => unit.id),
      ...requirementItemsOf(canvas)
        .filter(item => item.eligible && !item.self)
        .map(item => item.id),
    ]);
  });

  /**
   * The saved rule read into the draft. Leaves the policy now refuses, or that are gone, stay in
   * the draft where they were: the screen marks them and the save waits until they are removed.
   * Only `draft` is read from it: `invalidLeafIds` recomputes the refused leaves from the live
   * draft, so removing one clears it at once. An empty draft stands in while the owner is missing.
   */
  private readonly initial = computed<{ draft: RequirementDraft; invalid: string[] }>(() => {
    const saved = this.savedRule();
    if (!saved) return { draft: emptyRequirementDraft(), invalid: [] };
    return draftFromRule(saved, this.selectableIds());
  });

  /**
   * What the teacher changed; `null` means the draft still mirrors the saved rule. Every edit goes
   * through `commit()`; «Descartar» and an owner change (`ownerKey`) put it back to `null`.
   */
  private readonly edited = linkedSignal({
    source: this.ownerKey,
    computation: (): RequirementDraft | null => null,
  });
  /**
   * The draft the screen shows and saves: the teacher's edit, or the saved rule while there is
   * none, so a store reload refreshes it only while nothing was edited.
   */
  readonly draft = computed(() => this.edited() ?? this.initial().draft);
  /**
   * Changed only when what would be saved differs: an undone change no longer counts. Drives the
   * footer status and whether it offers «Descartar» or «Cancelar»; `save()` without it just leaves.
   */
  readonly dirty = computed(() => {
    const edited = this.edited();
    return edited !== null && this.canonical(edited) !== this.canonical(this.initial().draft);
  });
  /**
   * Every picked element, groups included, once each in draft order: the picked state of each card,
   * the counts and the summary.
   */
  readonly leafIds = computed(() => draftLeafIds(this.draft()));

  /**
   * The draft as `save()` would send it, serialized, so `dirty` compares saved rules and not draft
   * shapes: pick order, groups left empty and the mode of a single member never count.
   */
  private canonical(draft: RequirementDraft): string {
    return JSON.stringify(draftToRule(draft, id => this.positions().get(id) ?? 0));
  }

  /**
   * Leaves of the current draft the policy refuses: shown, removable, never saved. The panel's
   * error note counts them, `save()` stops on them and `commit()` checks them.
   */
  readonly invalidLeafIds = computed(() => invalidDraftLeafIds(this.draft(), this.verdictOf()));

  /** Names by id, units and nodes, for the rule tree, the summary and the announcements. */
  private readonly names = computed(() => {
    const names = new Map<string, string>();
    for (const unit of this.canvas()?.units ?? []) {
      names.set(unit.id, unit.name);
      unit.items.forEach(item => names.set(item.id, item.name));
    }
    return names;
  });

  /**
   * Name of a unit or node; falls back to the id for an element the canvas no longer knows, such as
   * a deleted prerequisite that is still in the saved rule.
   */
  private nameOf(id: string): string {
    return this.names().get(id) ?? id;
  }

  // ---------------------------------------------------------------------------------------------
  // Left: the candidates, found by a search, picked with one click.
  // ---------------------------------------------------------------------------------------------

  /** Text of the search field, as typed; written by the field, emptied when the owner changes. */
  readonly search = linkedSignal({ source: this.ownerKey, computation: () => '' });
  /** Todas / Disponibles / Seleccionadas, set by `setListFilter()`; back to all on a new owner. */
  readonly listFilter = linkedSignal<string, ListFilter>({
    source: this.ownerKey,
    computation: () => 'all',
  });
  /** Filter the available elements, regardless of their kind. */
  readonly filterOptions = computed<GenericSegmentedOption[]>(() => [
    { value: 'all', label: this.i18n.t('requirementsPicker.filter.allNodes') },
    { value: 'available', label: this.i18n.t('requirementsPicker.filter.available') },
    {
      value: 'picked',
      label: this.i18n.t('requirementsPicker.filter.pickedNodes'),
      count: this.leafIds().length,
    },
  ]);

  /**
   * Unit cards contain nodes for either owner. Refused candidates stay with their reasons, and
   * the owner itself is omitted.
   */
  private readonly allCandidates = computed(() => {
    const canvas = this.canvas();
    if (!canvas) return [];
    const picked = new Set(this.leafIds());
    return canvas.units
      .filter(unit => this.owner() !== 'section' || unit.id !== this.ownerId())
      .map(unit => {
        const theme = regionThemeOf(this.sectionsById().get(unit.id)?.biome);
        return {
          id: unit.id,
          name: unit.name,
          icon: theme.icon,
          accent: theme.accent,
          meta: this.countText(unit.nodeNames.length),
          contents: this.unitContents(unit.id),
          picked: picked.has(unit.id),
          eligible: unit.eligible,
          ...this.refusal(unit.reasons),
        };
      });
  });

  /**
   * The cards narrowed by search and the list filter, where «Disponibles» means eligible and not
   * picked yet.
   */
  readonly candidates = computed(() => {
    const query = foldText(this.search());
    const filter = this.listFilter();
    return this.allCandidates().flatMap(candidate => {
      const unitMatches = !query || foldText(`${candidate.name} ${candidate.meta}`).includes(query);
      const nodeMatches = query
        ? candidate.contents.filter(node => foldText(node.name).includes(query))
        : [];
      if (!unitMatches && nodeMatches.length === 0) return [];
      if (filter === 'picked' && !candidate.picked && !candidate.contents.some(node => node.picked))
        return [];
      if (
        filter === 'available' &&
        !(candidate.eligible && !candidate.picked) &&
        !candidate.contents.some(node => node.eligible && !node.picked)
      )
        return [];
      const autoOpen =
        (filter === 'picked' && candidate.contents.some(node => node.picked)) ||
        nodeMatches.length > 0;
      const contents = candidate.contents.filter(
        node =>
          (filter !== 'picked' || !autoOpen || node.picked) &&
          (!query || nodeMatches.length === 0 || foldText(node.name).includes(query)),
      );
      return [
        {
          ...candidate,
          contents,
          autoOpen,
          pickedNodeCount: candidate.contents.filter(node => node.picked).length,
        },
      ];
    });
  });

  /**
   * The nodes of a unit, with how many prerequisites each one asks for: what the chevron of a unit
   * card unfolds. Built for every unit card each time the list is built; empty for a lost unit.
   */
  private unitContents(unitId: string): UnitContent[] {
    const section = this.sectionsById().get(unitId);
    if (!section) return [];
    const items = new Map(
      this.canvas()
        ?.units.find(unit => unit.id === unitId)
        ?.items.map(item => [item.id, item]) ?? [],
    );
    const picked = new Set(this.leafIds());
    return section.activities
      .filter(isEditableActivity)
      .filter(node => node.id !== this.ownerId())
      .map(node => ({
        id: node.id,
        name: node.name,
        type: this.i18n.t(NODE_TYPE_LABEL[node.type]),
        requires: ruleLeaves(savedNodeRuleOf(node, this.store.connections())).length,
        picked: picked.has(node.id),
        eligible: items.get(node.id)?.eligible ?? false,
        ...this.refusal(items.get(node.id)?.reasons ?? []),
      }));
  }

  /**
   * One unit unfolded at a time, so a long list never grows without end. `null` when none is;
   * folds back when the owner changes.
   */
  readonly expandedId = linkedSignal({
    source: this.ownerKey,
    computation: (): string | null => null,
  });

  /**
   * The chevron of a unit card: unfolds it and folds any other one, or folds it when it was open.
   * Exploring never picks or unpicks the unit.
   */
  readonly closedAutoId = linkedSignal({
    source: this.ownerKey,
    computation: (): string | null => null,
  });

  isOpen(item: { id: string; autoOpen: boolean }): boolean {
    return this.expandedId() === item.id || (item.autoOpen && this.closedAutoId() !== item.id);
  }

  toggleExpanded(id: string): void {
    const item = this.candidates().find(candidate => candidate.id === id);
    if (!item) return;
    if (this.isOpen(item)) {
      this.expandedId.set(null);
      this.closedAutoId.set(id);
    } else {
      this.closedAutoId.set(null);
      this.expandedId.set(id);
    }
  }

  /**
   * Whether anything can be picked at all. False shows the "nothing can be a prerequisite" note
   * instead of the "no matches" row, since no search or filter would change it.
   */
  readonly hasCandidates = computed(() =>
    this.allCandidates().some(item => item.eligible || item.contents.some(node => node.eligible)),
  );

  /** «N nodos» of a unit card, singular for one. */
  private countText(n: number): string {
    return this.i18n.t(n === 1 ? 'requirementsPicker.nodeOne' : 'requirementsPicker.nodeMany', {
      n,
    });
  }

  /**
   * A short reason for a refused card, and the full one for its tooltip. A cycle gets its own short
   * text («Crearía una dependencia circular»); every other reason shares a generic one. Both are
   * empty for an eligible card.
   */
  private refusal(reasons: readonly PrerequisiteRejection[]): { short: string; full: string } {
    if (reasons.length === 0) return { short: '', full: '' };
    return {
      short: this.i18n.t(
        reasons.includes('cycle')
          ? 'requirementsPicker.short.cycle'
          : 'requirementsPicker.short.other',
      ),
      full: this.reasonText(reasons),
    };
  }

  /**
   * The list filter's segmented control. Ignores any value that is not a known filter, so the
   * signal always holds a `ListFilter`.
   */
  setListFilter(value: string): void {
    if (value === 'all' || value === 'available' || value === 'picked') this.listFilter.set(value);
  }

  /**
   * A click on a row: picks it into the rule, or takes it out. Taking out works for a refused saved
   * leaf too: its row stays enabled while picked. Picking goes through `applyCandidateBatch`, so
   * the policy is checked again against the latest draft; a refusal is only announced and leaves
   * the draft as it was. New picks go to the main rule, never into a group.
   */
  private leafTypeOf(id: string): 'NODE' | 'SECTION' | undefined {
    const canvas = this.canvas();
    if (!canvas) return undefined;
    if (this.owner() === 'section' && requirementItemsOf(canvas).some(item => item.id === id))
      return 'NODE';
    if (this.owner() === 'node' && canvas.units.some(unit => unit.id === id)) return 'SECTION';
    return undefined;
  }

  toggleCandidate(id: string): void {
    const name = this.nameOf(id);
    if (this.leafIds().includes(id)) {
      this.commit(removeDraftLeaf(this.draft(), id));
      this.announcement.set(this.i18n.t('requirementsPicker.announce.unpicked', { name }));
      return;
    }
    const result = applyCandidateBatch(
      this.draft(),
      [id],
      ROOT_GROUP,
      'active',
      this.verdictOf(),
      id => this.leafTypeOf(id),
    );
    if (!result.ok) {
      this.announcement.set(this.i18n.t('requirementsPicker.announce.batchRejected'));
      return;
    }
    // Already required somewhere in the draft: nothing to write or announce.
    if (result.added.length === 0) return;
    this.commit(result.draft);
    this.announcement.set(this.i18n.t('requirementsPicker.announce.picked', { name }));
  }

  // ---------------------------------------------------------------------------------------------
  // Right: access settings. The state is inferred: nothing picked means no prerequisites.
  // ---------------------------------------------------------------------------------------------

  /**
   * «Todas / Cualquiera», worded for units or nodes: the panel, the modal's main rule and each
   * group of the modal share these options.
   */
  readonly matchOptions = computed<GenericSegmentedOption[]>(() => [
    {
      value: 'AND',
      label: this.i18n.t('requirementsPicker.unlock.allNodes'),
    },
    { value: 'OR', label: this.i18n.t('requirementsPicker.unlock.any') },
  ]);

  /**
   * «Todas / Cualquiera» only means something once the rule has two or more members; with one,
   * both would say the same. A group counts as one member of the main rule.
   */
  readonly showMatch = computed(() => this.draft().operands.length >= 2);

  /**
   * Whether the main rule holds a group. The panel then trades «Todas / Cualquiera» for the rule in
   * words and «Editar combinación».
   */
  readonly hasGroups = computed(() =>
    // An empty group is dropped by the save, so it does not make the rule a combined one.
    this.draft().operands.some(operand => operand.kind === 'group' && operand.operands.length > 0),
  );

  /** Count line at the top of the panel: no, one or several units or nodes picked. */
  readonly pickedText = computed(() => {
    const n = this.leafIds().length;
    const section = this.owner() === 'section';
    if (n === 0) {
      return this.i18n.t('requirementsPicker.access.noneElements');
    }
    const kind = this.leafIds().some(id => this.leafTypeOf(id) !== undefined)
      ? 'Element'
      : section
        ? 'Unit'
        : 'Node';
    return this.i18n.t(
      n === 1 ? `requirementsPicker.access.one${kind}` : `requirementsPicker.access.many${kind}s`,
      { n },
    );
  });

  /** The panel's «Todas / Cualquiera»: sets the mode of the main rule. */
  setRootOp(value: string): void {
    this.setOp(ROOT_GROUP, value);
  }

  /**
   * Sets the mode of the main rule (0) or of one of its groups, straight on the draft (the modal
   * uses `setComboOp` on its copy instead). Anything but `OR` is read as `AND`.
   */
  setOp(groupId: number, value: string): void {
    const op: PrerequisiteMode = value === 'OR' ? 'OR' : 'AND';
    this.commit(setDraftOp(this.draft(), groupId, op));
  }

  /**
   * «+ XP mínimo» shows the field; a saved minimum shows it from the start. Set by `openXp()`,
   * cleared by `removeXp()`, «Descartar» and an owner change.
   */
  private readonly xpRequested = linkedSignal({ source: this.ownerKey, computation: () => false });
  /**
   * Whether the XP field is on screen: asked for, holding a typed or saved minimum, or marked
   * invalid by the last save, so the error never disappears with its field.
   */
  readonly showXp = computed(
    () => this.xpRequested() || this.draft().minXpText.trim() !== '' || this.invalidXp(),
  );

  /**
   * «+ XP mínimo»: shows the field and moves the focus into it once it has rendered. The draft is
   * not touched: an empty field asks for nothing.
   */
  openXp(): void {
    if (!this.ownerMayRequire()) return;
    this.xpRequested.set(true);
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLInputElement>('.xp-field input')?.focus(),
      { injector: this.injector },
    );
  }

  /**
   * The × next to the XP field: hides it, clears its error and empties the main rule's minimum.
   * The draft is written only when something was typed, so hiding an empty field is not an edit.
   * Group minimums are never touched.
   */
  removeXp(): void {
    this.xpRequested.set(false);
    this.invalidXp.set(false);
    if (this.draft().minXpText !== '') this.commit(setDraftMinXp(this.draft(), ROOT_GROUP, ''));
  }

  /**
   * Each change of the XP field: keeps the text as typed (it is parsed only by `draftToRule` and
   * checked by `save()`) and clears the error the last save left.
   */
  setXp(text: string): void {
    // A recovery owner may only empty its rule: a minimum XP is never typed in, only removed.
    if (!this.ownerMayRequire() && text.trim() !== '') return;
    this.invalidXp.set(false);
    this.commit(setDraftMinXp(this.draft(), ROOT_GROUP, text));
  }

  /**
   * Set by `save()` when the minimum is not a whole number of zero or more; the field shows the
   * error. Cleared by the next change of the field, removing it, «Descartar» or an owner change.
   */
  readonly invalidXp = linkedSignal({ source: this.ownerKey, computation: () => false });

  /**
   * The rule in one line: «🔒 Requiere las 3 unidades seleccionadas · 200 XP». Three shapes: open
   * (unlocked, no prerequisites), combined (groups, the rule in words) and flat (one element, all
   * or any of them, or XP only). Only a positive minimum is mentioned.
   */
  readonly summary = computed(() => {
    const draft = this.draft();
    const section = this.owner() === 'section';
    if (isOpenDraft(draft)) {
      return {
        locked: false,
        title: this.i18n.t('requirementsPicker.summary.none'),
        detail: this.i18n.t(
          section ? 'requirementsPicker.summary.openUnit' : 'requirementsPicker.summary.openNode',
        ),
      };
    }
    const xp = validMinXp(draft.minXpText);
    const xpText = xp > 0 ? this.i18n.t('requirementsPicker.xpValue', { xp }) : '';
    const n = this.leafIds().length;
    // A combined rule is not a count of picks: it is read out in words instead.
    if (this.hasGroups()) {
      return {
        locked: true,
        title: this.i18n.t('requirementsPicker.summary.combined'),
        detail: [
          this.i18n.t('requirementsPicker.natural.lead', { rule: this.naturalRule(draft) }),
          xpText,
        ]
          .filter(Boolean)
          .join(' · '),
      };
    }
    let title: string;
    if (n === 0) {
      title = this.i18n.t('requirementsPicker.summary.xpOnly');
    } else if (n === 1) {
      title = this.i18n.t('requirementsPicker.summary.one', {
        name: this.nameOf(this.leafIds()[0]),
      });
    } else {
      const kind = this.leafIds().some(id => this.leafTypeOf(id) !== undefined)
        ? 'Elements'
        : section
          ? 'Units'
          : 'Nodes';
      const mode = draft.op === 'OR' ? 'any' : 'all';
      title = this.i18n.t(`requirementsPicker.summary.${mode}${kind}`, { n });
    }
    return { locked: true, title, detail: xpText };
  });

  /**
   * A rule in plain words: «Unidad 2 y una de estas: Unidad 3 o Unidad 4». Each group reads «una de
   * estas:» or «todas estas:» followed by its members, recursively; the summary uses it only for
   * rules with groups.
   */
  private naturalRule(draft: RequirementDraft): string {
    const joiner = (op: PrerequisiteMode): string =>
      ` ${this.i18n.t(op === 'OR' ? 'requirementsPicker.natural.or' : 'requirementsPicker.natural.and')} `;
    const describe = (node: RequirementDraftNode): string => {
      if (node.kind === 'leaf') return this.nameOf(node.itemId);
      return this.i18n.t(
        node.op === 'OR' ? 'requirementsPicker.natural.anyOf' : 'requirementsPicker.natural.allOf',
        { items: node.operands.map(describe).join(joiner(node.op)) },
      );
    };
    // Empty groups are dropped by the save, so they are left out of the words too.
    const kept = draft.operands.filter(
      operand => operand.kind === 'leaf' || operand.operands.length > 0,
    );
    return kept.map(describe).join(joiner(draft.op));
  }

  // ---------------------------------------------------------------------------------------------
  // «Combinar condiciones»: groups such as `A y (B o C)`, in a modal that works on a copy.
  // ---------------------------------------------------------------------------------------------

  /**
   * Whether the owner may require anything. A life-recovery node may only empty its rule: no
   * minimum XP and no groups are offered, as in the challenge page.
   */
  readonly ownerMayRequire = computed(() => this.canvas()?.ownerMayRequire !== false);

  /** Offered once there is something to combine (three or more) or the rule already combines. */
  readonly showCombine = computed(
    () => this.ownerMayRequire() && (this.leafIds().length >= 3 || this.hasGroups()),
  );

  /**
   * The copy the modal edits; «Aplicar regla» writes it to the draft, «Cancelar» drops it. `null`
   * while the modal is closed, which is what its `[open]` reads. A plain signal, not tied to
   * `ownerKey`: only those actions and «Descartar» clear it.
   */
  readonly combo = signal<RequirementDraft | null>(null);
  /** The copy while the modal is open, the draft otherwise: the modal views never read `null`. */
  private readonly comboDraft = computed(() => this.combo() ?? this.draft());

  /**
   * «Combinar condiciones» or «Editar combinación»: opens the modal on the current draft. The
   * draft helpers never mutate, they return new objects, so the reference itself is a safe copy.
   */
  openCombine(): void {
    if (!this.ownerMayRequire()) return;
    this.combo.set(this.draft());
  }

  /** «Cancelar» or closing the modal: drops the copy and leaves the draft as it was. */
  cancelCombine(): void {
    this.combo.set(null);
  }

  /**
   * «Aplicar regla»: writes the copy to the draft and closes the modal. Nothing is saved yet: the
   * screen still needs «Guardar y volver».
   */
  applyCombine(): void {
    const combo = this.combo();
    // Closed first, so the modal goes away even if there was no copy to apply.
    this.combo.set(null);
    if (!combo) return;
    this.commit(combo);
    this.announcement.set(this.i18n.t('requirementsPicker.announce.combined'));
  }

  /**
   * Runs one modal edit on the copy. A `null` result (a refused move, a missing group) leaves the
   * copy as it was; the draft is never touched here.
   */
  private editCombo(change: (draft: RequirementDraft) => RequirementDraft | null): void {
    const next = change(this.comboDraft());
    if (next) this.combo.set(next);
  }

  /** Where each picked element sits in the copy: the main rule (0) or one of its groups. */
  private readonly comboParentOf = computed(() => {
    const parents = new Map<string, number>();
    const visit = (operands: readonly RequirementDraftNode[], groupId: number): void => {
      for (const operand of operands) {
        if (operand.kind === 'leaf') parents.set(operand.itemId, groupId);
        else visit(operand.operands, operand.id);
      }
    };
    visit(this.comboDraft().operands, ROOT_GROUP);
    return parents;
  });

  /** Mode of the copy's main rule: the modal's first control and the heading of the preview. */
  readonly comboOp = computed(() => this.comboDraft().op);

  /**
   * Every group of the copy with its mode and members, for the left column. Nested groups follow
   * their parent, depth first; `members` names only the group's own elements, not nested groups.
   */
  readonly comboGroups = computed(() => {
    const groups: {
      id: number;
      title: string;
      op: PrerequisiteMode;
      members: string[];
    }[] = [];
    const visit = (operands: readonly RequirementDraftNode[]): void => {
      for (const operand of operands) {
        if (operand.kind !== 'group') continue;
        groups.push({
          id: operand.id,
          title: this.i18n.t('requirementsPicker.groupLabel', { n: operand.id }),
          op: operand.op,
          members: operand.operands.flatMap(member =>
            member.kind === 'leaf' ? [this.nameOf(member.itemId)] : [],
          ),
        });
        visit(operand.operands);
      }
    };
    visit(this.comboDraft().operands);
    return groups;
  });

  /** Where an element can go: the main rule or any group of the copy, as string select values. */
  readonly comboPlaceOptions = computed<GenericSelectOption[]>(() => [
    { value: String(ROOT_GROUP), label: this.i18n.t('requirementsPicker.advancedRoot') },
    ...draftGroupIds(this.comboDraft()).map(id => ({
      value: String(id),
      label: this.i18n.t('requirementsPicker.groupLabel', { n: id }),
    })),
  ]);

  /** Every picked element of the copy with the group it sits in, for «Dónde va cada elemento». */
  readonly comboLeaves = computed(() =>
    draftLeafIds(this.comboDraft()).map(id => ({
      id,
      name: this.nameOf(id),
      place: String(this.comboParentOf().get(id) ?? ROOT_GROUP),
    })),
  );

  /**
   * The copy drawn as the student would read it: «TODAS: A, y CUALQUIERA DE: B, C». One row per
   * element or group, depth first; `depth` becomes the indentation of the preview.
   */
  readonly comboTree = computed(() => {
    const rows: { key: string; depth: number; kind: 'leaf' | 'group'; text: string }[] = [];
    const visit = (operands: readonly RequirementDraftNode[], depth: number): void => {
      for (const operand of operands) {
        if (operand.kind === 'leaf') {
          rows.push({
            key: `leaf-${operand.itemId}`,
            depth,
            kind: 'leaf',
            text: this.nameOf(operand.itemId),
          });
        } else {
          rows.push({
            key: `group-${operand.id}`,
            depth,
            kind: 'group',
            text: this.i18n.t(
              operand.op === 'OR'
                ? 'requirementsPicker.tree.anyOf'
                : 'requirementsPicker.tree.allOf',
            ),
          });
          visit(operand.operands, depth + 1);
        }
      }
    };
    visit(this.comboDraft().operands, 0);
    return rows;
  });

  /**
   * A «Todas / Cualquiera» of the modal: sets the mode of the copy's main rule (0) or of one of its
   * groups. Anything but `OR` is read as `AND`.
   */
  setComboOp(groupId: number, value: string): void {
    const op: PrerequisiteMode = value === 'OR' ? 'OR' : 'AND';
    this.editCombo(draft => setDraftOp(draft, groupId, op));
  }

  /**
   * «+ Crear grupo»: an empty «Cualquiera» group the teacher then moves elements into. It goes in
   * the main rule; left empty, `draftToRule` drops it, so it never reaches the backend.
   */
  comboAddGroup(): void {
    if (!this.ownerMayRequire()) return;
    this.editCombo(draft => addEmptyDraftGroup(draft, ROOT_GROUP, 'OR')?.draft ?? null);
  }

  /**
   * Moves a picked element into a group, or back to the main rule. It is a remove then an add
   * through `applyCandidateBatch`, so the policy is checked again: a refused element or a target
   * group that no longer exists keeps the copy as it was. A group the move empties disappears.
   */
  comboMoveLeaf(id: string, value: string): void {
    const target = Number(value);
    // A value that is not a group id, or the place the element already has: nothing to move.
    if (!Number.isInteger(target) || this.comboParentOf().get(id) === target) return;
    this.editCombo(draft => {
      const result = applyCandidateBatch(
        removeDraftLeaf(draft, id),
        [id],
        target,
        'active',
        this.verdictOf(),
        id => this.leafTypeOf(id),
      );
      return result.ok && result.added.length > 0 ? result.draft : null;
    });
  }

  /**
   * The × of a group in the modal: removes the group and keeps its members where it was, in the
   * main rule or, for a nested group, in its parent group. Only the copy changes.
   */
  comboRemoveGroup(groupId: number): void {
    this.editCombo(draft => dissolveDraftGroup(draft, groupId));
  }

  // ---------------------------------------------------------------------------------------------
  // Footer: save and go back, or discard.
  // ---------------------------------------------------------------------------------------------

  /**
   * True while the save request is in flight: the footer says so, «Guardar y volver» and
   * «Descartar» are disabled, and another `save()` returns at once. Both answers set it back.
   */
  readonly saving = signal(false);
  /**
   * The footer's error, when the save was refused or failed. Cleared by the next save attempt,
   * «Descartar», an owner change, and `commit()` once no refused leaf is left.
   */
  readonly saveError = linkedSignal({ source: this.ownerKey, computation: () => '' });

  /**
   * Text for screen readers when something is picked, grouped or removed. It also tells when a
   * pick is refused, the changes are discarded or a save is blocked; a polite live region reads it.
   */
  readonly announcement = signal('');

  /**
   * «Descartar»: back to the saved rule, the XP field and any pending combination included, with
   * every error cleared. Sends nothing and stays on the screen.
   */
  discard(): void {
    this.edited.set(null);
    this.xpRequested.set(false);
    this.combo.set(null);
    this.saveError.set('');
    this.invalidXp.set(false);
    this.announcement.set(this.i18n.t('requirementsPicker.announce.discarded'));
  }

  /**
   * Saves the rule with the endpoint of the store and goes back to the editor. Without changes it
   * just goes back. A minimum XP that is not a whole number of zero or more stops the save.
   *
   * «Guardar y volver» triggers it. Refused prerequisites stop it too, with the footer error and
   * the focus on the rule heading; neither check sends a request. On failure the store shows its
   * toast and the screen stays with the footer error and the draft intact, ready to retry.
   */
  /**
   * Why the backend would refuse the current rule, in words, or `''`: an empty group nested below
   * another one (`draftToRule` only drops empty groups at the root), a group repeating an element
   * or nesting deeper than allowed. The minimum XP has its own check. While it is set «Guardar y
   * volver» is disabled and the footer shows the reason.
   */
  readonly ruleProblem = computed(() => {
    if (!this.dirty()) return '';
    const rule = draftToRule(this.draft(), id => this.positions().get(id) ?? 0);
    const issue = validateRule(rule).find(candidate => candidate.code !== 'invalid-min-xp');
    return issue ? this.i18n.t(`graphEditor.rule.issue.${issue.code}`) : '';
  });

  save(): void {
    if (this.saving()) return;
    // An invalid minimum is checked first: `draftToRule` drops it, so on its own it would not
    // count as a change and the screen would leave silently, losing what was typed.
    if (invalidMinXpGroupIds(this.draft()).length > 0) {
      this.invalidXp.set(true);
      this.saveError.set(this.i18n.t('requirementsPicker.xpInvalid'));
      this.announcement.set(this.i18n.t('requirementsPicker.xpInvalid'));
      return;
    }
    if (!this.dirty()) {
      this.leave();
      return;
    }
    // The final mutation boundary revalidates every leaf: a refused one is never resent.
    if (this.invalidLeafIds().length > 0) {
      this.saveError.set(this.i18n.t('requirementsPicker.invalidBlock'));
      this.announcement.set(this.i18n.t('requirementsPicker.invalidBlock'));
      this.focusById('requirements-access-title');
      return;
    }
    const rule = draftToRule(this.draft(), id => this.positions().get(id) ?? 0);
    // A rule the backend would refuse (an empty nested group, too deep) never leaves the screen.
    const problem = this.ruleProblem();
    if (problem) {
      this.saveError.set(problem);
      this.announcement.set(problem);
      return;
    }
    // Mode and ids always go; the tree only when they cannot say the rule (groups or a minimum XP).
    const choice = {
      mode: rule.op,
      prerequisiteIds: ruleLeaves(rule),
      ...(needsRuleTree(rule) ? { rule } : {}),
    };
    const id = this.ownerId();
    // No owner to save to (gone after a reload, or never there): nothing is sent.
    if (!id || !this.canvas() || !this.ownerElement()) return;
    // An answer that arrives after the route moved to another owner must not navigate or show an
    // error there.
    const ownerKey = this.ownerKey();
    this.saveError.set('');
    this.saving.set(true);
    const onOk = (): void => {
      this.saving.set(false);
      if (this.ownerKey() !== ownerKey) return;
      this.leave(true);
    };
    // The footer says why the save failed, with the reason the store resolves: no toast on top.
    const onError = (err: unknown): void => {
      this.saving.set(false);
      if (this.ownerKey() !== ownerKey) return;
      this.saveError.set(
        this.store.failureMessage(err, this.i18n.t('requirementsPicker.saveError')),
      );
    };
    const failure = { inlineError: true };
    if (this.owner() === 'node') this.store.saveRules(id, choice, onOk, onError, failure);
    else this.store.saveUnitRules(id, choice, onOk, onError, failure);
  }

  /**
   * Leaves the screen; after saving, the editor is told which element was updated. «Cancelar» and
   * a save without changes call it without `saved`. It never asks about pending changes:
   * «Cancelar» is only offered while nothing changed.
   */
  leave(saved = false): void {
    // The screen's own way out never asks: it runs after a save or while nothing changed.
    this.leaving.set(true);
    const target = this.returnUrl();
    if (!saved) {
      void this.router.navigateByUrl(target);
      return;
    }
    // Parsed so the query params `returnUrl` already carries are kept next to the new one.
    const tree = this.router.parseUrl(target);
    tree.queryParams = { ...tree.queryParams, requirementsUpdated: this.ownerId() };
    void this.router.navigateByUrl(tree);
  }

  /** The «¿Salir sin guardar?» confirmation is open. */
  readonly confirmLeave = signal(false);
  private leaveResolver?: (leave: boolean) => void;

  /** Message of the confirmation, naming the element whose prerequisites are being edited. */
  readonly leaveMessage = computed(() =>
    this.i18n.t('graphEditor.leave.message', { names: this.canvas()?.ownerName ?? '' }),
  );

  /**
   * Asked by the shared unsaved-changes guard when the teacher leaves another way (Back, the
   * sidebar, a link): with changes, a destructive confirmation offers to discard or stay.
   */
  canLeave(): boolean | Promise<boolean> {
    if (this.leaving() || !this.dirty()) return true;
    this.confirmLeave.set(true);
    return new Promise<boolean>(resolve => {
      this.leaveResolver = resolve;
    });
  }

  /** «Descartar y salir» (`true`) drops the changes and lets the navigation go; «Seguir editando» stays. */
  resolveLeave(leave: boolean): void {
    this.confirmLeave.set(false);
    if (leave) this.edited.set(null);
    this.leaveResolver?.(leave);
    this.leaveResolver = undefined;
  }

  /**
   * Position of each element, so the saved rule keeps course order: units by their order, nodes
   * by their index across every unit. Callers place an id it does not know at 0.
   */
  private readonly positions = computed(() => {
    const positions = new Map<string, number>();
    const canvas = this.canvas();
    if (!canvas) return positions;
    canvas.units.forEach(unit => positions.set(unit.id, unit.order));
    requirementItemsOf(canvas).forEach(item =>
      positions.set(item.id, canvas.units.length + item.index),
    );
    return positions;
  });

  /** Why the policy now refuses a saved leaf. */
  private invalidNote(id: string): string {
    return this.i18n.t('requirementsPicker.invalidNote', {
      reason: this.reasonText(this.verdictOf()(id).reasons),
    });
  }

  /** The policy's reasons in words, such as the full reason a refused card shows in its tooltip. */
  private reasonText(reasons: readonly PrerequisiteRejection[]): string {
    return describePrerequisiteRejection(reasons, (key, params) => this.i18n.t(key, params));
  }

  /**
   * Writes a new draft; every edit of the screen goes through here, the modal's «Aplicar regla»
   * included. An edit that leaves no refused leaf also clears the footer error, which no longer
   * describes the draft on screen. Never saves.
   */
  private commit(draft: RequirementDraft): void {
    this.edited.set(draft);
    if (this.invalidLeafIds().length === 0 && this.saveError()) this.saveError.set('');
  }

  /** Sends the focus to a heading that stayed on screen after the control used was removed. */
  private focusById(id: string): void {
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(`#${id}`)?.focus(), {
      injector: this.injector,
    });
  }
}
