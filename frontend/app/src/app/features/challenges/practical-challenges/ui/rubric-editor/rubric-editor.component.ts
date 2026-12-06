import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';

import {
  GenericCallout,
  GenericConfirmModal,
  GenericSelect,
  GenericSelectOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import { LanguageDescriptor } from '../../data-access/language-registry';
import { RubricStyleCheck } from '../../data-access/rubric-authoring.models';
import {
  CriteriaCatalog,
  CriteriaPreset,
  IDLE_VALIDATION,
  RUBRIC_AREAS,
  RubricArea,
  RubricAreaWeights,
  RubricDocument,
  RubricValidationState,
} from '../../data-access/rubric-document.models';
import {
  RubricDraft,
  applicableAreas,
  catalogCriteria,
  countDraftChanges,
  documentFromDraft,
  draftFromDocument,
  locateIssue,
  sameRubric,
} from '../../data-access/rubric-draft';
import { systemPlanItems } from '../../data-access/plan-items';
import { normalizeAreaWeights } from '../../data-access/rubric-weights';
import { CriterionChange } from '../rubric-criteria-panel/rubric-criteria-panel.component';
import { PlanAreaPanelComponent } from '../plan-area-panel/plan-area-panel.component';
import { PlanNavComponent } from '../plan-nav/plan-nav.component';
import { PlanTotalComponent } from '../plan-total/plan-total.component';
import { CriterionIssueText } from '../rubric-criterion-row/rubric-criterion-row.component';

/** Value of the starting-point select that means "none of the ready-made levels". */
const CUSTOM_PRESET_KEY = 'custom';

/** A problem of the rubric written for the summary at the top of the editor. */
interface SummaryIssue {
  readonly where: string;
  readonly text: string;
}

/**
 * Presentational editor of the whole evaluation rubric of a challenge: the document the professor
 * can change down to each criterion. It has two levels so the screen stays short:
 *
 * 1. The AREAS (Correctness, Performance, Complexity, Style and Custom criteria), each with a
 *    relative weight on a slider and the percent of the grade it ends up as.
 * 2. Inside "Custom criteria", the criteria of the catalog by category, each a compact row that
 *    unfolds its settings on demand.
 *
 * The sliders hold RELATIVE weights: the editor normalizes them to integers that add up to 100
 * when it builds the document. Stored weights are rescaled for display only (the biggest one
 * reads 100), so reopening keeps the proportion, not the absolute values. A ready-made level only
 * loads a starting point; the moment the professor changes anything the select reads "Custom".
 * The container reads {@link builtDocument} to check it against the backend and to save it.
 */
@Component({
  selector: 'app-rubric-editor',
  imports: [
    GenericCallout,
    GenericConfirmModal,
    GenericSelect,
    PlanAreaPanelComponent,
    PlanNavComponent,
    PlanTotalComponent,
    TPipe,
  ],
  template: `
    <form
      class="rubric-editor"
      [class.rubric-editor-rail]="navCollapsed()"
      novalidate
      (submit)="submit($event)"
    >
      <app-plan-nav
        [items]="planItems()"
        [selected]="selectedKey()"
        [groupLabel]="'rubricAuthoring.plan.groupSystem' | t"
        [(collapsed)]="navCollapsed"
        (selectItem)="selectedKey.set($event)"
      >
        <app-plan-total planNavTop [total]="assignedTotal()" />
      </app-plan-nav>

      <div class="plan-main">
        <header class="rubric-heading">
          <h2>{{ 'rubricAuthoring.title' | t }}</h2>
          <div class="preset">
            <div class="preset-controls">
              <generic-select
                [label]="'rubricAuthoring.preset.label' | t"
                [placeholder]="'rubricAuthoring.preset.placeholder' | t"
                [options]="presetOptions()"
                [(value)]="presetChoice"
                [disabled]="saving()"
                [inline]="true"
                (valueChange)="requestPreset($event)"
              />
            </div>
            <!-- What the level on screen is for, in the backend's own words: a name alone says nothing. -->
            @if (presetDescription(); as description) {
              <p class="preset-description">{{ description }}</p>
            }
          </div>
        </header>

        <p class="rubric-intro">{{ 'rubricAuthoring.intro' | t }}</p>

        @if (summaryIssues().length > 0) {
          <generic-callout tone="danger" [title]="'rubricAuthoring.validation.summaryTitle' | t">
            <ul class="issue-list">
              @for (issue of summaryIssues(); track $index) {
                <li>
                  @if (issue.where) {
                    <strong>{{ issue.where }}:</strong>
                  }
                  {{ issue.text }}
                </li>
              }
            </ul>
          </generic-callout>
        }

        <p class="rubric-status" aria-live="polite">{{ statusText() }}</p>

        <!-- Every area stays mounted and the others are hidden, so switching never loses state. -->
        @for (area of areas; track area) {
          <app-plan-area-panel
            [hidden]="selectedKey() !== 'area:' + area"
            [area]="area"
            [applicable]="applicable().includes(area)"
            [position]="displayedAreas()[area]"
            [share]="split()?.[area] ?? 0"
            [saving]="saving()"
            [threshold]="threshold()"
            [styleWeightless]="styleWeightless()"
            [styleSelected]="activeStyleChecks()"
            [styleAvailable]="allStyleChecks()"
            [styleDefaults]="defaultStyleChecks()"
            [activeCriteriaCount]="activeCriteriaCount()"
            [applicableCriteriaCount]="applicableCriteriaCount()"
            [showCriteria]="draft().hadCriteriaBlock || catalogHasCriteria()"
            [catalog]="catalog()"
            [language]="document().language"
            [criteria]="draft().criteria"
            [pendingPolicy]="draft().pendingPolicy"
            [issuesByCriterion]="criterionIssues()"
            [policyError]="policyError()"
            [weightsOfTotal]="weightsOfTotal()"
            (weightChange)="changeArea(area, $event)"
            (styleChange)="applyStyleChecks($event)"
            (criterionChange)="changeCriterion($event)"
            (policyChange)="changePolicy($event)"
          />
        }

        @if (areaIssues().length > 0) {
          <generic-callout tone="danger" density="compact" [live]="false">
            @for (issue of areaIssues(); track $index) {
              <p class="issue-line">{{ issue }}</p>
            }
          </generic-callout>
        }

        @if (warningTexts().length > 0) {
          <generic-callout
            tone="info"
            density="compact"
            [live]="false"
            [title]="'rubricAuthoring.validation.warningsTitle' | t"
          >
            @for (warning of warningTexts(); track $index) {
              <p class="issue-line">{{ warning }}</p>
            }
          </generic-callout>
        }
      </div>
    </form>
    <generic-confirm-modal
      destructive
      [open]="pendingPreset() !== null"
      [title]="'rubricAuthoring.preset.replaceConfirm.title' | t"
      [message]="'rubricAuthoring.preset.replaceConfirm.message' | t"
      [confirmLabel]="'rubricAuthoring.preset.replaceConfirm.confirm' | t"
      [cancelLabel]="'common.actions.cancel' | t"
      (confirmed)="confirmPreset()"
      (cancelled)="cancelPreset()"
    />
  `,
  styleUrl: './rubric-editor.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RubricEditorComponent {
  private readonly i18n = inject(I18nPort);

  /** Rubric document currently stored for the challenge. */
  readonly document = input.required<RubricDocument>();
  /** The closed catalog of criteria. */
  readonly catalog = input.required<CriteriaCatalog>();
  /** Ready-made levels the professor can start from. */
  readonly presets = input<readonly CriteriaPreset[]>([]);
  /** What the language of the challenge offers. */
  readonly languageDescriptor = input<LanguageDescriptor | undefined>();
  /** Outcome of the last dry run, to show the problems and the weights the backend computed. */
  readonly validation = input<RubricValidationState>(IDLE_VALIDATION);
  /** Whether a save is in flight; locks the form. */
  readonly saving = input(false);

  readonly areas = RUBRIC_AREAS;
  /** Key of the plan item whose panel is open. */
  readonly selectedKey = signal('area:correctness');
  /** The plan is folded into its rail: the main panel gets the width back. */
  readonly navCollapsed = signal(false);

  // Without a descriptor only correctness is known; no language borrows another one's dimensions.
  private readonly dimensions = computed(
    () => this.languageDescriptor()?.applicableDimensions ?? (['correctness'] as const),
  );
  readonly allStyleChecks = computed<readonly RubricStyleCheck[]>(
    () => this.languageDescriptor()?.availableStyleChecks ?? [],
  );
  readonly defaultStyleChecks = computed<readonly RubricStyleCheck[]>(
    () => this.languageDescriptor()?.defaultStyleChecks ?? [],
  );
  /** Areas the language can weigh. */
  readonly applicable = computed(() =>
    applicableAreas(this.dimensions(), this.catalog(), this.document().language),
  );

  /** The draft that mirrors the stored rubric: where editing starts and what cancel goes back to. */
  private readonly storedDraft = computed(() =>
    draftFromDocument(this.document(), this.catalog(), this.defaultStyleChecks()),
  );

  /** Draft that starts over every time the stored rubric changes (save, conflict reload). */
  readonly draft = linkedSignal<RubricDraft, RubricDraft>({
    source: this.storedDraft,
    computation: stored => stored,
  });

  /** How many things differ from the stored rubric. Zero means nothing to save. */
  readonly pendingChanges = computed(() => countDraftChanges(this.draft(), this.storedDraft()));

  /** Slider positions on screen: an area the language cannot weigh always reads 0. */
  readonly displayedAreas = computed<RubricAreaWeights>(() => {
    const areas = this.draft().areas;
    const allowed = this.applicable();
    return {
      correctness: allowed.includes('correctness') ? areas.correctness : 0,
      performance: allowed.includes('performance') ? areas.performance : 0,
      complexity: allowed.includes('complexity') ? areas.complexity : 0,
      style: allowed.includes('style') ? areas.style : 0,
      customCriteria: allowed.includes('customCriteria') ? areas.customCriteria : 0,
    };
  });

  /** Split the backend will receive, or null while every slider is at 0. */
  readonly split = computed(() => normalizeAreaWeights(this.displayedAreas(), this.applicable()));

  /** Rows of the sidebar, with the share each area ends up as. */
  readonly planItems = computed(() =>
    systemPlanItems(
      this.draft(),
      this.applicable(),
      this.locatedIssues().map(({ location }) => location),
    ),
  );

  /** Weight assigned in the plan: always 100 unless every slider is at 0. */
  readonly assignedTotal = computed(() =>
    this.planItems().reduce((total, item) => total + (item.share ?? 0), 0),
  );

  /** The document the backend validates and publishes, or null while every slider is at 0. */
  readonly builtDocument = computed(() =>
    documentFromDraft(this.draft(), this.document().language, this.applicable()),
  );

  /** Share of the final split that Style takes, in percent. */
  readonly styleWeightPercent = computed(() => this.split()?.style ?? 0);
  /** Style weighs nothing: there is nothing to choose and an empty list is sent. */
  readonly styleWeightless = computed(() => this.styleWeightPercent() === 0);

  /** Style criteria in force, in catalog order. */
  readonly activeStyleChecks = computed<readonly RubricStyleCheck[]>(() =>
    this.allStyleChecks().filter(check => this.draft().styleChecks.includes(check)),
  );

  /** Style weighs something but no criterion is left to evaluate it. */
  readonly styleBlocked = computed(
    () => this.activeStyleChecks().length === 0 && this.styleWeightPercent() > 0,
  );

  private readonly criteriaList = computed(() => catalogCriteria(this.catalog()));
  readonly catalogHasCriteria = computed(() => this.criteriaList().length > 0);
  readonly applicableCriteriaCount = computed(
    () => this.criteriaList().filter(criterion => this.supports(criterion.id)).length,
  );
  readonly activeCriteriaCount = computed(
    () =>
      this.criteriaList().filter(
        criterion => this.supports(criterion.id) && this.draft().criteria[criterion.id]?.enabled,
      ).length,
  );

  readonly canSave = computed(
    () =>
      !this.saving() &&
      !this.styleBlocked() &&
      this.builtDocument() !== null &&
      this.validation().status !== 'invalid',
  );

  /** Ready-made levels plus a last "custom" entry. */
  readonly presetOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      ...this.presets().map(preset => ({ value: preset.id, label: preset.name })),
      { value: CUSTOM_PRESET_KEY, label: this.i18n.t('rubricAuthoring.preset.custom') },
    ];
  });

  private readonly presetDrafts = computed(() =>
    this.presets().map(preset => ({
      id: preset.id,
      draft: draftFromDocument(preset.rubric.rubric, this.catalog(), this.defaultStyleChecks()),
    })),
  );

  /** The ready-made level the draft still matches, or "custom" once the professor changed it. */
  readonly presetKey = computed(
    () =>
      this.presetDrafts().find(preset => sameRubric(preset.draft, this.draft(), this.applicable()))
        ?.id ?? CUSTOM_PRESET_KEY,
  );

  /**
   * What the level on screen is for, as the catalog describes it. Empty for the custom one: once
   * the professor changes something there is no ready-made level left to explain.
   */
  readonly presetDescription = computed(
    () => this.presets().find(preset => preset.id === this.presetKey())?.description ?? '',
  );

  /** Correctness threshold: owned by the base of the rubric and read-only. */
  readonly threshold = computed(() => {
    const checked = this.validation();
    const result = checked.status === 'valid' ? checked.result : null;
    return (
      result?.rubric.base.correctnessThreshold ??
      this.draft().correctnessThreshold ??
      this.document().base.correctnessThreshold ??
      '-'
    );
  });

  /** The dry run is only trusted for the document that is on screen right now. */
  private readonly validationIsFresh = computed(
    () =>
      this.validation().status === 'valid' &&
      JSON.stringify(this.validation().document) === JSON.stringify(this.builtDocument()),
  );

  /** Share of the final grade of each enabled criterion, as the backend computed it. */
  readonly weightsOfTotal = computed<Readonly<Record<string, number>>>(() => {
    const result = this.validation().result;
    if (!this.validationIsFresh() || !result) return {};
    return Object.fromEntries(
      result.effectiveWeights.items
        .filter(item => item.enabled && item.applicability !== 'NOT_APPLICABLE')
        .map(item => [item.criterionId, item.weightOfTotal]),
    );
  });

  readonly statusText = computed(() => {
    this.i18n.lang();
    const status = this.validation().status;
    if (status === 'checking') return this.i18n.t('rubricAuthoring.validation.checking');
    if (status === 'failed') return this.i18n.t('rubricAuthoring.validation.failed');
    return '';
  });

  private readonly locatedIssues = computed(() =>
    this.validation().issues.map(issue => ({
      issue,
      location: locateIssue(issue.field, this.validation().document),
    })),
  );

  /** Problems of the weights, shown next to the sliders. */
  readonly areaIssues = computed(() => {
    this.i18n.lang();
    return this.locatedIssues()
      .filter(({ location }) => location.scope === 'areas' || location.scope === 'style')
      .map(({ issue }) => this.issueText(issue));
  });

  readonly policyError = computed(() => {
    this.i18n.lang();
    const found = this.locatedIssues().find(({ location }) => location.scope === 'policy');
    return found ? this.issueText(found.issue) : '';
  });

  /** Problems of each criterion, shown on its row. */
  readonly criterionIssues = computed<ReadonlyMap<string, readonly CriterionIssueText[]>>(() => {
    this.i18n.lang();
    const grouped = new Map<string, CriterionIssueText[]>();
    for (const { issue, location } of this.locatedIssues()) {
      if (location.scope !== 'criterion' || !location.criterionId) continue;
      grouped.set(location.criterionId, [
        ...(grouped.get(location.criterionId) ?? []),
        { text: this.issueText(issue), paramId: location.paramId },
      ]);
    }
    return grouped;
  });

  /** Every problem in one place, so none is missed when its section is closed. */
  readonly summaryIssues = computed<readonly SummaryIssue[]>(() => {
    this.i18n.lang();
    return this.locatedIssues().map(({ issue, location }) => ({
      where: this.whereLabel(location.scope, location.criterionId),
      text: this.issueText(issue),
    }));
  });

  /** Warnings of a valid rubric. The one about inert criteria is already said on the panel. */
  readonly warningTexts = computed(() => {
    this.i18n.lang();
    const result = this.validation().result;
    if (!this.validationIsFresh() || !result) return [];
    return result.warnings
      .filter(warning => warning.code !== 'RUBRIC_INERT_CRITERIA')
      .map(warning => this.issueText(warning));
  });

  /** What the "Starting point" select shows: back to the level in force when a change is cancelled. */
  readonly presetChoice = linkedSignal(() => this.presetKey());
  /** The level that would replace the edited rubric, until it is confirmed. */
  readonly pendingPreset = signal<string | null>(null);

  /**
   * A level replaces the whole draft: with unsaved edits it is asked first.
   * @param key the level picked
   */
  requestPreset(key: string): void {
    if (key === this.presetKey()) return;
    if (this.pendingChanges() > 0) this.pendingPreset.set(key);
    else this.choosePreset(key);
  }

  confirmPreset(): void {
    const key = this.pendingPreset();
    this.pendingPreset.set(null);
    if (key !== null) this.choosePreset(key);
  }

  cancelPreset(): void {
    this.pendingPreset.set(null);
    this.presetChoice.set(this.presetKey());
  }

  choosePreset(key: string): void {
    const preset = this.presetDrafts().find(candidate => candidate.id === key);
    if (preset) this.draft.set(preset.draft);
  }

  changeArea(area: RubricArea, value: number): void {
    if (!this.applicable().includes(area)) return;
    this.draft.update(draft => {
      // A rubric saved with Style at 0 has no criteria: turning Style on brings the usual ones back.
      const reviveStyle =
        area === 'style' && draft.areas.style === 0 && value > 0 && draft.styleChecks.length === 0;
      return {
        ...draft,
        areas: { ...draft.areas, [area]: value },
        styleChecks: reviveStyle ? this.defaultStyleChecks() : draft.styleChecks,
      };
    });
  }

  /**
   * Takes the style criteria the popup applied.
   * @param styleChecks the chosen criteria, in catalog order
   */
  applyStyleChecks(styleChecks: readonly RubricStyleCheck[]): void {
    this.draft.update(draft => ({
      ...draft,
      styleChecks: styleChecks.filter(check => this.allStyleChecks().includes(check)),
    }));
  }

  changeCriterion(change: CriterionChange): void {
    this.draft.update(draft => ({
      ...draft,
      criteria: {
        ...draft.criteria,
        [change.criterionId]: { ...draft.criteria[change.criterionId], ...change.patch },
      },
    }));
  }

  changePolicy(pendingPolicy: RubricDraft['pendingPolicy']): void {
    this.draft.update(draft => ({ ...draft, pendingPolicy }));
  }

  submit(event: Event): void {
    event.preventDefault();
  }

  /** Goes back to the stored rubric, dropping every unsaved edit. */
  reset(): void {
    this.draft.set(this.storedDraft());
  }

  private supports(criterionId: string): boolean {
    const criterion = this.criteriaList().find(candidate => candidate.id === criterionId);
    const support = criterion?.support?.find(entry => entry.language === this.document().language);
    return (
      (support?.applicability ?? criterion?.applicability ?? 'APPLICABLE') !== 'NOT_APPLICABLE'
    );
  }

  private issueText(issue: { readonly code: string; readonly message?: string }): string {
    const key = `rubricAuthoring.issues.${issue.code.replace(/^RUBRIC_/, '')}`;
    if (this.i18n.has(key)) return this.i18n.t(key);
    if (issue.message && issue.message.length > 0) return issue.message;
    return this.i18n.t('rubricAuthoring.issues.generic');
  }

  private whereLabel(scope: string, criterionId: string | undefined): string {
    if (scope === 'criterion') {
      return this.criteriaList().find(criterion => criterion.id === criterionId)?.name ?? '';
    }
    return ['areas', 'style', 'policy', 'criteria'].includes(scope)
      ? this.i18n.t(`rubricAuthoring.validation.where.${scope}`)
      : '';
  }
}
