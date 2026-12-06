import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Injector,
  OnInit,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  runInInjectionContext,
  signal,
  viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { HttpResourceRef } from '@angular/common/http';

import { Observable, concatMap, finalize, from, last, map, of } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericDisclosure,
  GenericDrawer,
  GenericInput,
  GenericSelect,
  GenericSelectOption,
  GenericTabs,
  type GenericTabItem,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { courseErrorMessage } from '../../data-access/http-error.utils';
import { SectionPresentationSettings, SectionResponse } from '../../data-access/section.models';
import { SectionsService } from '../../data-access/sections.service';
import { SectionRestrictionsService } from '../../data-access/section-restrictions.service';
import { CohortGroupsService } from '../../data-access/cohort-groups.service';
import { CohortGroup } from '../../data-access/cohort-groups.models';
import { SectionSettingsEditorComponent } from '../../ui/section-settings-editor/section-settings-editor.component';
import {
  RestrictionCondition,
  RestrictionOnUnmet,
  RestrictionOperator,
  SectionRestrictionConfiguration,
} from '../../data-access/course-section.models';

import {
  isEditableActivity,
  type PrerequisiteMode,
  type RuleGroup,
  type RuleNode,
  type Section,
} from '../../../roadmap/data-access/roadmap/roadmap.models';
import type { Biome } from '../../../roadmap/data-access/roadmap/biomes';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';
import {
  addDraftLeaf,
  draftFromRule,
  draftLeafIds,
  draftToRule,
  dissolveDraftGroup,
  groupMarkedOperands,
  lastGroupId,
  removeDraftLeaf,
  requirementLeaf,
  requirementSummary,
  invalidMinXpGroupIds,
  setDraftMinXp,
  setDraftOp,
  type RequirementDraft,
  type RequirementGroupDraft,
  type RequirementRef,
} from '../../../roadmap/domain/requirement-picker';
import { isRuleGroup, needsRuleTree, ruleLeaves } from '../../../roadmap/domain/rule-tree';
import {
  optionIdsOf,
  type PrerequisiteOption,
  type PrerequisiteOptions,
  type PrerequisiteSection,
} from '../../../roadmap/domain/prerequisite-options';
import { prerequisitePolicy } from '../../../roadmap/domain/prerequisite-policy';
import { roadmapErrorMessage } from '../../../roadmap/data-access/roadmap/roadmap-error-message';
import { PrerequisitePickerComponent } from '../../../roadmap/ui/prerequisite-picker/prerequisite-picker.component';
import {
  RequirementsRulePanelComponent,
  requirementOperandRows,
  ruleOperandRowId,
  type RequirementsRuleOperand,
} from '../../../roadmap/ui/requirements-rule-panel/requirements-rule-panel.component';
import { BIOME_LABEL, SELECTABLE_BIOMES } from '../../../roadmap/ui/labels';

/** Tabs of the section drawer. */
type SectionTab = 'general' | 'rules' | 'content';

/**
 * Editor of a Courses section from the course content page: its settings, its map biome, the
 * group/date visibility filter and the unlock rules of the roadmap unit, in the same drawer the
 * node editor uses.
 */
@Component({
  selector: 'app-section-editor-drawer',
  imports: [
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericDisclosure,
    GenericDrawer,
    GenericInput,
    GenericSelect,
    GenericTabs,
    NgTemplateOutlet,
    OverlayFocusDirective,
    PrerequisitePickerComponent,
    RequirementsRulePanelComponent,
    SectionSettingsEditorComponent,
    TPipe,
  ],
  templateUrl: './section-editor-drawer.component.html',
  styleUrl: './section-editor-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SectionEditorDrawerComponent implements OnInit {
  private readonly i18n = inject(I18nPort);
  private readonly sections = inject(SectionsService);
  private readonly restrictions = inject(SectionRestrictionsService);
  private readonly groups = inject(CohortGroupsService);
  private readonly store = inject(RoadmapStore);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);

  readonly section = input.required<SectionResponse>();
  /** `inline` leaves the form in a page that draws the steps and the buttons and calls `save`. */
  readonly presentation = input<'drawer' | 'inline'>('drawer');
  /** Step/tab selected when the editor opens (e.g. `rules` when jumping to section prerequisites). */
  readonly initialTab = input<SectionTab>('general');
  /** Every subsection inside the section, at any depth, as the page listed them. */
  readonly subsections = input<readonly SectionResponse[]>([]);
  readonly roadmapGroupIds = input<readonly string[]>([]);
  readonly closed = output<void>();
  readonly saved = output<void>();

  readonly settingsResource = this.sections.getSectionSettings(() => this.section().id);

  readonly effectiveSection = computed<SectionResponse>(() => {
    const s = this.section();
    const settings = this.settingsResource.value();
    if (!settings) return s;
    return {
      ...s,
      settings: {
        ...s.settings,
        ...settings,
        content: settings.content ?? s.settings.content,
        presentation: settings.presentation ?? s.settings.presentation,
        navigation: settings.navigation ?? s.settings.navigation,
        studentExperience: settings.studentExperience ?? s.settings.studentExperience,
      },
    };
  });

  /** Settings revision this drawer writes with; updated after each successful save. */
  private readonly revision = linkedSignal(() => this.effectiveSection().settings.revision);

  private readonly settingsEditor = viewChild<SectionSettingsEditorComponent>('sectionSettings');

  readonly activeTab = linkedSignal<SectionTab>(() => this.initialTab());
  readonly saving = signal(false);
  readonly saveError = signal('');
  readonly visibilityError = signal('');
  readonly inheriting = signal(false);
  readonly inheritFeedback = signal<{ text: string; error: boolean } | null>(null);

  /** Roadmap unit of the Courses section, absent until the section is synced. */
  readonly unit = computed<Section | undefined>(() =>
    this.store.unitOfCourseSection(this.section().title, this.section().id),
  );

  readonly biome = linkedSignal<Biome>(() => this.unit()?.biome ?? 'Forest');
  readonly biomeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return SELECTABLE_BIOMES.map(value => ({
      value,
      label: this.i18n.t(BIOME_LABEL[value].label),
    }));
  });

  /** The part of the settings form the tab shows; Rules has none, it is the drawer's own. */
  readonly editorPart = computed(() => {
    const tab = this.activeTab();
    return tab === 'rules' ? 'none' : tab;
  });

  readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'general', label: this.i18n.t('sectionDrawer.tabs.general') },
      { id: 'rules', label: this.i18n.t('sectionDrawer.tabs.rules') },
      { id: 'content', label: this.i18n.t('sectionDrawer.tabs.content') },
    ];
  });

  // --- Visibility (group / date) -------------------------------------------------------------

  readonly selectedGroupIds = signal<readonly string[]>([]);
  readonly visibleFrom = signal('');
  readonly visibleUntil = signal('');
  private readonly otherConditions = signal<RestrictionCondition[]>([]);
  private readonly operator = signal<RestrictionOperator>('ALL');
  private readonly onUnmet = signal<RestrictionOnUnmet>('LOCKED');
  private readonly groupResource = signal<HttpResourceRef<CohortGroup[] | undefined> | null>(null);
  private readonly visibilityDirty = signal(false);
  private restrictionsLoaded = false;

  // --- Rules ---------------------------------------------------------------------------------

  readonly selecting = signal(false);
  readonly ruleMarked = signal<readonly string[]>([]);
  private readonly ruleDraft = signal<RequirementDraft | null>(null);
  private readonly ruleDirty = signal(false);
  /** The last save failed on the rules step, so its error is a Roadmap one. */
  private ruleSaveFailed = false;

  readonly ruleOptions = computed<PrerequisiteOptions>(() => {
    const unit = this.unit();
    if (!unit) return { sections: [], elements: [] };
    const policy = prerequisitePolicy(this.store.sections(), this.store.connections());
    // Saved leaves, read from the unit and not from the draft: the draft depends on these options.
    const saved = new Set(unit.rule ? ruleLeaves(unit.rule) : (unit.prerequisiteSectionIds ?? []));
    const verdictFor = (kind: 'section' | 'node', id: string) =>
      policy({ kind: 'section', id: unit.id }, { kind, id });
    const reasonFor = (kind: 'section' | 'node', id: string): string => {
      const verdict = verdictFor(kind, id);
      const reason = verdict.reasons[0];
      if (!reason) return '';
      if (reason === 'containment')
        return this.i18n.t(
          kind === 'node'
            ? 'sectionDrawer.rules.blocked.nodeContainment'
            : 'sectionDrawer.rules.blocked.sectionContainment',
        );
      if (reason === 'self') return this.i18n.t('sectionDrawer.rules.blocked.self');
      if (reason === 'cycle') return this.i18n.t('sectionDrawer.rules.blocked.cycle');
      return this.i18n.t('sectionDrawer.rules.blocked.other', {
        reason: this.i18n.t(`prerequisitePolicy.reason.${reason}`),
      });
    };
    const elements: PrerequisiteOption[] = [];
    const build = (section: Section, path: string): PrerequisiteSection => {
      const element: PrerequisiteOption = {
        id: section.id,
        kind: 'section',
        name: section.name,
        path,
        blocked: !verdictFor('section', section.id).allowed && !saved.has(section.id),
        reason: reasonFor('section', section.id),
      };
      elements.push(element);
      const nodes: PrerequisiteOption[] = section.activities
        // A section rule can only require nodes that block on their own. A node whose flag is
        // absent counts as mandatory, like the rest of the editor.
        .filter(activity => isEditableActivity(activity) && activity.isMandatory !== false)
        .map(activity => ({
          id: activity.id,
          kind: 'node',
          name: activity.name,
          path: '',
          blocked: !verdictFor('node', activity.id).allowed && !saved.has(activity.id),
          reason: reasonFor('node', activity.id),
        }));
      elements.push(...nodes);
      const childSections = [...(section.subsections ?? [])]
        .sort((a, b) => a.order - b.order)
        .map(child => build(child, section.name));
      return { element, nodes, sections: childSections };
    };

    const tree = this.store.sections().map(section => build(section, ''));
    return { sections: tree, elements };
  });

  private readonly ruleNames = computed(
    () => new Map(this.ruleOptions().elements.map(element => [element.id, element.name])),
  );

  private readonly knownIds = computed(() => optionIdsOf(this.ruleOptions()));

  private readonly savedRuleDraft = computed<RequirementDraft>(() => {
    const unit = this.unit();
    if (!unit) return { op: 'AND', minXpText: '', operands: [] };
    if (unit.rule) return draftFromRule(unit.rule, this.knownIds()).draft;
    return {
      op: unit.prerequisiteMode ?? 'AND',
      minXpText: '',
      operands: (unit.prerequisiteSectionIds ?? []).map(id => requirementLeaf(id)),
    };
  });

  private readonly currentRuleDraft = computed(() => this.ruleDraft() ?? this.savedRuleDraft());

  readonly ruleLeafIds = computed(() => draftLeafIds(this.currentRuleDraft()));
  readonly ruleMinXpText = computed(() => this.currentRuleDraft().minXpText);
  readonly invalidRuleMinXp = computed(
    () => invalidMinXpGroupIds(this.currentRuleDraft()).length > 0,
  );
  readonly ruleMode = computed(() => this.currentRuleDraft().op);
  readonly ruleRows = computed<RequirementsRuleOperand[]>(() => {
    this.i18n.lang();
    return requirementOperandRows(
      this.currentRuleDraft(),
      id => this.ruleNames().get(id) ?? id,
      n => this.i18n.t('requirementsPicker.groupLabel', { n }),
      id =>
        this.ruleOptions().elements.find(element => element.id === id)?.kind === 'node'
          ? 'node'
          : 'unit',
    );
  });
  readonly ruleSummary = computed(() => {
    this.i18n.lang();
    return requirementSummary(this.currentRuleDraft(), id => this.ruleNames().get(id) ?? id, {
      and: this.i18n.t('rulesWizard.group.and'),
      or: this.i18n.t('rulesWizard.group.or'),
      xp: minXp => this.i18n.t('requirementsPicker.xpValue', { xp: minXp }),
    });
  });

  ngOnInit(): void {
    this.groupResource.set(
      runInInjectionContext(this.injector, () =>
        // Only fills a select: a failed load leaves "any group", so no global toast.
        this.groups.listGroups(() => this.section().courseCohortId, { quiet: true }),
      ),
    );
    this.loadVisibility();
  }

  private loadVisibility(): void {
    this.restrictions
      .getRestrictions(this.section().id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: configuration => {
          this.restrictionsLoaded = true;
          const conditions = configuration.conditions ?? [];
          const date = conditions.find(condition => condition.type === 'DATE');
          // Every persisted group is kept here, even one outside the roadmap (not shown as a
          // checkbox), so saving never drops it, whenever the roadmap groups arrive.
          const groupIds = conditions.flatMap(condition =>
            condition.type === 'GROUP' && condition.cohortGroupId ? [condition.cohortGroupId] : [],
          );
          this.otherConditions.set(
            conditions.filter(condition => condition !== date && condition.type !== 'GROUP'),
          );
          this.operator.set(configuration.operator);
          this.onUnmet.set(configuration.onUnmet);
          this.selectedGroupIds.set([...new Set(groupIds)]);
          this.visibleFrom.set(this.toLocalValue(date?.from));
          this.visibleUntil.set(this.toLocalValue(date?.until));
        },
        error: () => this.visibilityError.set(this.i18n.t('sectionDrawer.visibility.loadError')),
      });
  }

  setSelectedGroup(groupId: string, checked: boolean): void {
    this.selectedGroupIds.update(selected =>
      checked
        ? selected.includes(groupId)
          ? selected
          : [...selected, groupId]
        : selected.filter(id => id !== groupId),
    );
    this.visibilityDirty.set(true);
    this.visibilityError.set('');
  }

  setVisibleFrom(value: string): void {
    this.visibleFrom.set(value);
    this.visibilityDirty.set(true);
    this.visibilityError.set('');
  }

  setVisibleUntil(value: string): void {
    this.visibleUntil.set(value);
    this.visibilityDirty.set(true);
    this.visibilityError.set('');
  }

  setBiome(value: string): void {
    if (value in BIOME_LABEL) this.biome.set(value as Biome);
  }

  /** `datetime-local` shows local time without a zone; the API receives the local offset. */
  toLocalValue(value?: string): string {
    return value ? value.slice(0, 16) : '';
  }

  private toOffsetDateTime(localValue: string): string {
    const localDate = new Date(localValue);
    const offsetMinutes = -localDate.getTimezoneOffset();
    const sign = offsetMinutes >= 0 ? '+' : '-';
    const absoluteMinutes = Math.abs(offsetMinutes);
    const hours = Math.floor(absoluteMinutes / 60)
      .toString()
      .padStart(2, '0');
    const minutes = (absoluteMinutes % 60).toString().padStart(2, '0');
    return `${localValue}:00${sign}${hours}:${minutes}`;
  }

  close(): void {
    this.cancelRuleSelection();
    this.closed.emit();
  }

  // --- Rule editing (same behaviour as the node editor) --------------------------------------

  toggleRuleSelection(): void {
    if (this.selecting()) {
      this.selecting.set(false);
      this.ruleMarked.set([]);
      return;
    }
    this.startRulePicking();
    this.selecting.set(true);
  }

  toggleRuleLeaf(id: string): void {
    this.startRulePicking();
    const draft = this.currentRuleDraft();
    const wasRequired = draftLeafIds(draft).includes(id);
    this.writeRuleDraft(wasRequired ? removeDraftLeaf(draft, id) : addDraftLeaf(draft, id));
  }

  markRuleOperand(rowId: string): void {
    const marked = this.ruleMarked();
    this.ruleMarked.set(
      marked.includes(rowId) ? marked.filter(id => id !== rowId) : [...marked, rowId],
    );
  }

  groupRuleOperands(op: PrerequisiteMode): void {
    this.startRulePicking();
    const refs = this.markedRuleRefs();
    if (refs.length === 0) return;
    const draft = this.currentRuleDraft();
    const groupId = lastGroupId(draft) + 1;
    this.writeRuleDraft(groupMarkedOperands(draft, refs, op, groupId));
    this.ruleMarked.set([]);
  }

  removeRuleOperand(rowId: string): void {
    this.startRulePicking();
    const draft = this.currentRuleDraft();
    const group = draft.operands.find(
      (operand): operand is RequirementGroupDraft =>
        operand.kind === 'group' && ruleOperandRowId(operand) === rowId,
    );
    this.writeRuleDraft(
      group ? dissolveDraftGroup(draft, group.id) : removeDraftLeaf(draft, rowId),
    );
    this.ruleMarked.set(this.ruleMarked().filter(id => id !== rowId));
  }

  setRuleMode(op: PrerequisiteMode): void {
    this.startRulePicking();
    this.writeRuleDraft(setDraftOp(this.currentRuleDraft(), 0, op));
  }

  cancelRuleSelection(): void {
    this.ruleDraft.set(null);
    this.ruleDirty.set(false);
    this.selecting.set(false);
    this.ruleMarked.set([]);
  }

  private startRulePicking(): void {
    if (this.ruleDraft() === null) this.ruleDraft.set(this.savedRuleDraft());
    if (!this.selecting()) {
      this.selecting.set(true);
      this.ruleMarked.set([]);
    }
  }

  private writeRuleDraft(draft: RequirementDraft): void {
    this.ruleDraft.set(draft);
    this.ruleDirty.set(true);
    const rows = new Set(draft.operands.map(ruleOperandRowId));
    this.ruleMarked.set(this.ruleMarked().filter(id => rows.has(id)));
  }

  setRuleMinXp(text: string): void {
    if (this.ruleDraft() === null) this.ruleDraft.set(this.savedRuleDraft());
    this.writeRuleDraft(setDraftMinXp(this.currentRuleDraft(), 0, text));
  }

  private markedRuleRefs(): RequirementRef[] {
    const draft = this.currentRuleDraft();
    const marked = this.ruleMarked();
    return draft.operands.flatMap<RequirementRef>(operand => {
      if (!marked.includes(ruleOperandRowId(operand))) return [];
      return operand.kind === 'leaf'
        ? [{ kind: 'leaf', itemId: operand.itemId }]
        : [{ kind: 'group', groupId: operand.id }];
    });
  }

  private ruleTree(): RuleGroup | undefined {
    const positions = new Map(
      this.ruleOptions().elements.map((element, index) => [element.id, index]),
    );
    const tree = draftToRule(
      this.currentRuleDraft(),
      id => positions.get(id) ?? Number.MAX_SAFE_INTEGER,
    );
    const typed = this.withElementTypes(tree);
    const hasNode = this.ruleLeafIds().some(
      id => this.ruleOptions().elements.find(element => element.id === id)?.kind === 'node',
    );
    return needsRuleTree(typed) || hasNode ? typed : undefined;
  }

  /** Explicit types are required when a section rule names a node. */
  private withElementTypes(rule: RuleGroup): RuleGroup {
    const kinds = new Map(this.ruleOptions().elements.map(element => [element.id, element.kind]));
    const walk = (node: RuleNode): RuleNode =>
      isRuleGroup(node)
        ? { ...node, operands: node.operands.map(walk) }
        : {
            ...node,
            elementType: kinds.get(node.elementId) === 'section' ? 'SECTION' : 'NODE',
          };
    return walk(rule) as RuleGroup;
  }

  private ruleModeOfSave(): PrerequisiteMode {
    return this.ruleRows().length >= 2 ? this.ruleMode() : 'AND';
  }

  readonly roadmapGroups = computed<CohortGroup[]>(() => {
    const resource = this.groupResource();
    const groups = resource?.hasValue() ? (resource.value() ?? []) : [];
    const groupIds = new Set(this.roadmapGroupIds());
    return groups.filter(group => groupIds.has(group.id));
  });

  // --- Presentation of the subsections ------------------------------------------------------

  /**
   * Copies the presentation the form holds to every subsection, one after another, each with the
   * revision the page listed. Only the presentation is patched; the rest of each subsection stays.
   */
  inheritPresentation(presentation: SectionPresentationSettings): void {
    const targets = this.subsections();
    if (!targets.length || this.inheriting()) return;
    this.inheriting.set(true);
    this.inheritFeedback.set(null);
    from(targets)
      .pipe(
        concatMap(target =>
          this.sections.patchSectionSettings(target.id, target.settings.revision, { presentation }),
        ),
        last(),
        takeUntilDestroyed(this.destroyRef),
        finalize(() => {
          this.inheriting.set(false);
          // Even a partial copy changed some subsections: the page reads them again.
          this.sections.invalidateListingCache();
          this.saved.emit();
        }),
      )
      .subscribe({
        next: () =>
          this.inheritFeedback.set({
            text: this.i18n.t('courses.sectionEditor.inheritPresentationDone'),
            error: false,
          }),
        error: (error: unknown) =>
          this.inheritFeedback.set({ text: this.errorText(error), error: true }),
      });
  }

  // --- Save ----------------------------------------------------------------------------------

  save(): void {
    const draft = this.currentRuleDraft();
    if (this.unit() && invalidMinXpGroupIds(draft).length > 0) {
      this.saveError.set(this.i18n.t('requirementsPicker.xpInvalid'));
      this.activeTab.set('rules');
      return;
    }
    const value = this.settingsEditor()?.collect();
    if (!value) {
      this.activeTab.set('general');
      return;
    }
    if (
      this.visibleFrom() &&
      this.visibleUntil() &&
      Date.parse(this.visibleFrom()) >= Date.parse(this.visibleUntil())
    ) {
      this.saveError.set(this.i18n.t('courses.restrictionEditor.errors.dateOrder'));
      this.activeTab.set('general');
      return;
    }
    if (this.visibilityDirty() && !this.restrictionsLoaded) {
      this.saveError.set(this.i18n.t('sectionDrawer.visibility.loadError'));
      this.activeTab.set('general');
      return;
    }
    this.saving.set(true);
    this.saveError.set('');
    this.ruleSaveFailed = false;
    const current = this.section();
    const coreChanged =
      value.title !== current.title ||
      value.description !== (current.description ?? '') ||
      value.isVisible !== current.isVisible;

    // Title, description and visibility live on the same row as the settings revision (its
    // @Version), so updating them bumps it. The settings go first, with the revision this drawer
    // read; the section update carries no precondition, so it can follow with the stale one.
    const section$ = coreChanged
      ? this.sections.updateSection(current.id, {
          title: value.title,
          description: value.description,
          isVisible: value.isVisible,
        })
      : of(current);

    this.sections
      .replaceSectionSettings(current.id, this.revision(), value.settings)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        map(settings => {
          this.revision.set(settings.revision);
          return settings;
        }),
        concatMap(() => section$),
        concatMap(() => this.saveBiome()),
        concatMap(() => this.saveRules()),
        concatMap(() => this.saveVisibility()),
        finalize(() => this.saving.set(false)),
      )
      .subscribe({
        next: () => {
          this.visibilityDirty.set(false);
          this.settingsResource.reload();
          this.sections.invalidateListingCache();
          this.saved.emit();
          this.closed.emit();
        },
        error: (error: unknown) => {
          // A step after the settings may have bumped the revision: re-read it so a retry does
          // not hit a false conflict.
          this.settingsResource.reload();
          this.saveError.set(
            this.ruleSaveFailed
              ? roadmapErrorMessage(error, this.i18n.t('roadmapStore.unitRulesFailed'), this.i18n)
              : this.errorText(error),
          );
        },
      });
  }

  private saveBiome(): Observable<void> {
    const unit = this.unit();
    if (!unit) return of(void 0);
    const biome = this.biome();
    if (biome === (unit.biome ?? 'Forest')) return of(void 0);
    this.store.editSection(unit.id, {
      name: unit.name,
      xpThreshold: unit.xpThreshold,
      biome,
    });
    return of(void 0);
  }

  private saveRules(): Observable<void> {
    const unit = this.unit();
    if (!unit || !this.ruleDirty()) return of(void 0);
    return new Observable<void>(subscriber => {
      this.store.saveUnitRules(
        unit.id,
        {
          mode: this.ruleModeOfSave(),
          prerequisiteIds: this.ruleLeafIds().filter(
            id =>
              this.ruleOptions().elements.find(element => element.id === id)?.kind === 'section',
          ),
          rule: this.ruleTree(),
        },
        () => {
          this.ruleDirty.set(false);
          subscriber.next();
          subscriber.complete();
        },
        error => {
          this.ruleSaveFailed = true;
          subscriber.error(error);
        },
        { inlineError: true },
      );
    });
  }

  private saveVisibility(): Observable<void> {
    if (!this.restrictionsLoaded || !this.visibilityDirty()) return of(void 0);
    const conditions = [...this.otherConditions()];
    const selected = this.selectedGroupIds();
    const roadmapGroupIds = this.roadmapGroupIds();
    // GROUP conditions are OR-ed, so keeping only outside groups would hide the section from
    // the whole roadmap. "None checked" means every roadmap group, so they are listed too.
    const groups =
      selected.length > 0 && !selected.some(id => roadmapGroupIds.includes(id))
        ? [...selected, ...roadmapGroupIds]
        : selected;
    const from = this.visibleFrom();
    const until = this.visibleUntil();
    for (const cohortGroupId of groups) conditions.push({ type: 'GROUP', cohortGroupId });
    if (from || until) {
      conditions.push({
        type: 'DATE',
        from: from ? this.toOffsetDateTime(from) : undefined,
        until: until ? this.toOffsetDateTime(until) : undefined,
      });
    }
    const configuration: SectionRestrictionConfiguration = {
      operator: this.operator(),
      onUnmet: this.onUnmet(),
      conditions,
    };
    return this.restrictions
      .replaceRestrictions(this.section().id, configuration)
      .pipe(map(() => void 0));
  }

  private errorText(error: unknown): string {
    return courseErrorMessage(error, this.i18n, {
      fallbackKey: 'courses.sectionSettings.errors.generic',
      byStatus: { 409: 'courses.sectionSettings.errors.conflict' },
    });
  }
}
