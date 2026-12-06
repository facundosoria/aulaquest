import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCodeBlock,
  GenericInput,
  GenericStatusIcon,
  GenericSwitch,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { CodeVerdictComponent } from '../../../../../shared/ui/code-verdict/code-verdict.component';

import { PlanIssue } from '../../data-access/grading-plan-draft';
import { PlanExample, planExampleFor } from '../../data-access/grading-plan-examples';
import { planIssueText } from '../../data-access/grading-plan-issue-text';
import { GradingPlanItem } from '../../data-access/grading-plan.models';
import {
  PERCENT_FIELD,
  PRIORITY_FIELD,
  decimalSeparator,
  numericText,
} from '../../data-access/numeric-field';
import { percentFormatter } from '../../data-access/percent-format';
import { RubricStyleCheck } from '../../data-access/rubric-authoring.models';
import {
  CatalogCriterion,
  CriterionParamValue,
  RUBRIC_AREAS,
  RubricArea,
  paramKey,
} from '../../data-access/rubric-document.models';
import { CriterionSupport } from '../../data-access/rubric-draft';
import { DimensionExplanationComponent } from '../dimension-explanation/dimension-explanation.component';
import { NumericFieldDirective } from '../numeric-field/numeric-field.directive';
import { RubricParamFieldComponent } from '../rubric-param-field/rubric-param-field.component';
import { RubricStyleCriteriaComponent } from '../rubric-style-criteria/rubric-style-criteria.component';

/** What the body can change of an item; `null` in `minimum` clears it. */
export interface PlanItemChange {
  readonly weight?: number;
  readonly minimum?: number | null;
  readonly priority?: number;
  readonly label?: string;
  readonly description?: string;
}

/** A parameter of a catalog criterion the teacher changed. */
export interface PlanParamChange {
  /** Id of the parameter as the catalog announces it (`max_statements`). */
  readonly id: string;
  readonly value: CriterionParamValue;
}

/** Where the prompt of an AI item stands, as the saved plan says. */
export type PlanPromptState = 'approved' | 'pending' | 'draft';

/** Fields the body shows an error for next to their own control (the weight goes to the row). */
const FIELDS: readonly string[] = ['weight', 'minimum', 'priority', 'label', 'description'];

/** Dimensions whose explanation is long (check cards with code pairs) and needs the full row. */
const WIDE_BODY_DIMENSIONS: ReadonlySet<string> = new Set(['STYLE']);

/**
 * Settings of one evaluation of the grading plan, inside its expanded row: what it looks at (the
 * explanation of a dimension, the Style checks, the parameters of a catalog criterion, or the text
 * of an AI criterion), whether it is required (a minimum), its priority under the advanced
 * options, the state of its prompt and the action that takes it out of the plan. Presentational.
 */
@Component({
  selector: 'app-grading-plan-item-body',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCodeBlock,
    GenericInput,
    GenericStatusIcon,
    GenericSwitch,
    GenericTextarea,
    CodeVerdictComponent,
    DimensionExplanationComponent,
    NumericFieldDirective,
    RubricParamFieldComponent,
    RubricStyleCriteriaComponent,
    TPipe,
  ],
  template: `
    @if (firstIssue(null); as other) {
      <generic-callout tone="danger" density="compact" [live]="false" [title]="other" />
    }

    <div class="cols" [class.cols-wide]="wide()" [attr.data-layout]="wide() ? 'wide' : 'columns'">
      <div class="col col-info">
        <section class="sec">
          <h4>{{ 'rubricAuthoring.plan.looksAt' | t }}</h4>
          @if (dimensionArea(); as area) {
            <!-- What the system measures in a dimension (Style too), in the professor's words. -->
            <app-dimension-explanation [area]="area" [showExample]="!example()" />
          }
          @if (isAi()) {
            <div class="fields fields-stack">
              <generic-input
                [label]="'rubricAuthoring.gradingPlan.row.aiLabel' | t"
                [placeholder]="'llmGradingRubric.criteria.labelPlaceholder' | t"
                [value]="item().configuration.label"
                [disabled]="disabled()"
                [required]="true"
                [error]="firstIssue('label')"
                (valueChange)="itemChange.emit({ label: $event })"
              />
              <generic-textarea
                [label]="'rubricAuthoring.gradingPlan.row.aiDescription' | t"
                [placeholder]="'llmGradingRubric.criteria.descriptionPlaceholder' | t"
                [hint]="'rubricAuthoring.gradingPlan.row.aiDescriptionHint' | t"
                [value]="item().configuration.description"
                [rows]="3"
                [disabled]="disabled()"
                [required]="true"
                [error]="firstIssue('description')"
                (valueChange)="itemChange.emit({ description: $event })"
              />
            </div>
          } @else if (isStyle()) {
            <app-rubric-style-criteria
              [selected]="styleShown()"
              [available]="styleAvailable()"
              [defaults]="styleDefaults()"
              [styleWeight]="item().weight"
              [disabled]="disabled()"
              [layout]="wide() ? 'wide' : 'default'"
              (selectedChange)="styleChange.emit($event)"
            />
          } @else if (criterion(); as catalog) {
            <p class="line">{{ catalog.description }}</p>
          }
          @if (category() || support().applicability !== 'APPLICABLE') {
            <p class="line badges">
              @if (category()) {
                <generic-badge size="sm" appearance="outline">{{ category() }}</generic-badge>
              }
              @if (support().applicability !== 'APPLICABLE') {
                <generic-badge
                  size="sm"
                  appearance="outline"
                  [tone]="support().applicability === 'PARTIAL' ? 'gold' : 'neutral'"
                >
                  {{
                    (support().applicability === 'PARTIAL'
                      ? 'rubricAuthoring.criterion.partial'
                      : 'rubricAuthoring.criterion.notApplicable'
                    ) | t
                  }}
                </generic-badge>
              }
              @if (support().reason) {
                <span>
                  {{ 'rubricAuthoring.criterion.reason' | t: { reason: support().reason } }}
                </span>
              }
            </p>
          }
        </section>

        @if (shownExample(); as sample) {
          <section class="sec">
            <h4>{{ 'rubricAuthoring.dimensionDetails.labels.example' | t }}</h4>
            <div class="samples">
              <app-code-verdict
                verdict="bad"
                [label]="'rubricAuthoring.gradingPlan.row.exampleBadLabel' | t"
              >
                <generic-code-block
                  [code]="sample.bad"
                  [filename]="'rubricAuthoring.gradingPlan.row.exampleBad' | t"
                  [showCopyButton]="false"
                />
              </app-code-verdict>
              <app-code-verdict
                verdict="good"
                [label]="'rubricAuthoring.gradingPlan.row.exampleGoodLabel' | t"
              >
                <generic-code-block
                  [code]="sample.good"
                  [filename]="'rubricAuthoring.gradingPlan.row.exampleGood' | t"
                  [showCopyButton]="false"
                />
              </app-code-verdict>
            </div>
          </section>
        }
      </div>

      <div class="col col-config">
        @if (criterion(); as catalog) {
          <section class="sec">
            <h4>{{ 'rubricAuthoring.gradingPlan.row.strictness' | t }}</h4>
            <div class="fields">
              @for (param of catalog.params; track param.id) {
                <app-rubric-param-field
                  [param]="param"
                  [value]="paramValue(param.id)"
                  [error]="firstIssue('param:' + param.id)"
                  [disabled]="disabled()"
                  [clampOnBlur]="true"
                  (valueChange)="paramChange.emit({ id: param.id, value: $event })"
                />
              } @empty {
                <p class="line">{{ 'rubricAuthoring.gradingPlan.row.noParams' | t }}</p>
              }
            </div>
          </section>
        }

        <section class="sec">
          <h4>{{ 'rubricAuthoring.plan.whenTitle' | t }}</h4>
          <p class="line">
            {{
              (support().applicability === 'PARTIAL'
                ? 'rubricAuthoring.gradingPlan.when.partial'
                : 'rubricAuthoring.gradingPlan.when.always'
              ) | t
            }}
            @if (support().applicability === 'PARTIAL' && support().reason) {
              {{ 'rubricAuthoring.criterion.reason' | t: { reason: support().reason } }}
            }
          </p>
          <p class="line">{{ 'rubricAuthoring.gradingPlan.when.order' | t: { order: order() } }}</p>
          @if (item().minimum !== null) {
            <p class="line">
              {{ 'rubricAuthoring.gradingPlan.when.minimum' | t: { value: minimumShown() } }}
            </p>
          }
        </section>

        <section class="sec">
          <h4>{{ 'rubricAuthoring.gradingPlan.row.required' | t }}</h4>
          <div class="minimum">
            <generic-switch
              [label]="'rubricAuthoring.gradingPlan.row.requireMinimum' | t"
              [hint]="minimumHint()"
              [disabled]="disabled()"
              [checked]="minimumOn()"
              (checkedChange)="toggleMinimum($event)"
            />
            @if (minimumOn()) {
              <generic-input
                class="number"
                inputmode="decimal"
                unit="%"
                labelHidden
                [label]="'rubricAuthoring.gradingPlan.item.minimum' | t"
                [chars]="5"
                [value]="minimumText()"
                [disabled]="disabled()"
                [error]="firstIssue('minimum')"
                [appNumericField]="percentRule"
                [appNumericFieldFallback]="item().minimum"
                (numericCommit)="commitMinimum($event)"
              />
            }
          </div>
        </section>

        @if (showAdvanced()) {
          <section class="sec">
            <h4>{{ 'rubricAuthoring.gradingPlan.row.advanced' | t }}</h4>
            <div class="fields">
              <generic-input
                inputmode="numeric"
                [label]="'rubricAuthoring.gradingPlan.item.priority' | t"
                [hint]="'rubricAuthoring.gradingPlan.item.priorityHint' | t"
                [value]="'' + item().priority"
                [disabled]="disabled()"
                [error]="firstIssue('priority')"
                [appNumericField]="priorityRule"
                [appNumericFieldFallback]="item().priority"
                (numericCommit)="commitPriority($event)"
              />
            </div>
          </section>
        }

        <footer class="foot">
          @if (isAi() && promptState(); as state) {
            <div class="prompt-state">
              <generic-status-icon
                [tone]="state === 'approved' ? 'success' : 'warning'"
                [size]="16"
              />
              <span>{{ 'rubricAuthoring.gradingPlan.row.promptNote.' + state | t }}</span>
              <generic-button
                size="sm"
                [variant]="state === 'approved' ? 'ghost' : 'primary'"
                (click)="openPrompt.emit()"
              >
                {{
                  (state === 'approved'
                    ? 'rubricAuthoring.gradingPlan.row.viewPrompt'
                    : 'rubricAuthoring.gradingPlan.row.reviewPrompt'
                  ) | t
                }}
              </generic-button>
            </div>
          } @else {
            <span></span>
          }
          <generic-button
            variant="ghost"
            size="sm"
            icon="trash"
            [destructive]="true"
            [disabled]="disabled()"
            (click)="remove.emit()"
          >
            {{ 'rubricAuthoring.gradingPlan.row.remove' | t }}
          </generic-button>
        </footer>
      </div>
    </div>
  `,
  styleUrl: './grading-plan-item-body.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GradingPlanItemBodyComponent {
  private readonly i18n = inject(I18nPort);

  readonly item = input.required<GradingPlanItem>();
  /** Issues of this item, from the client checks and from the backend. */
  readonly issues = input<readonly PlanIssue[]>([]);
  /** Locks every control while a save is in flight or the language is unknown. */
  readonly disabled = input(false);
  /** The style checks the language offers and its usual ones (Style only). */
  readonly styleAvailable = input<readonly RubricStyleCheck[]>([]);
  readonly styleDefaults = input<readonly RubricStyleCheck[]>([]);
  /** The criterion of the catalog this item points to (catalog items only). */
  readonly criterion = input<CatalogCriterion | undefined>();
  /** Name of the catalog category of the criterion. */
  readonly category = input('');
  /** What the language of the challenge can do with the criterion. */
  readonly support = input<CriterionSupport>({ applicability: 'APPLICABLE', reason: '' });
  /** Place of the item when the plan is graded (1 is first). */
  readonly order = input(1);
  /** The teacher turned the advanced options on: the priority is shown. */
  readonly advanced = input(false);
  /** Where the prompt of an AI item stands; null for the others. */
  readonly promptState = input<PlanPromptState | null>(null);

  readonly itemChange = output<PlanItemChange>();
  readonly paramChange = output<PlanParamChange>();
  readonly remove = output<void>();
  /** The teacher chose another set of style criteria. */
  readonly styleChange = output<readonly RubricStyleCheck[]>();
  /** Opens the prompt of the plan, where the AI criteria are approved. */
  readonly openPrompt = output<void>();

  protected readonly percentRule = PERCENT_FIELD;
  protected readonly priorityRule = PRIORITY_FIELD;

  readonly isAi = computed(() => this.item().source === 'NON_DETERMINISTIC');
  /** Area of a dimension, for its explanation: the stored ref is the uppercase enum. */
  protected readonly dimensionArea = computed<RubricArea | null>(() => {
    if (this.item().refType !== 'DIMENSION') return null;
    const area = this.item().refId.toLowerCase();
    return RUBRIC_AREAS.includes(area as RubricArea) ? (area as RubricArea) : null;
  });
  /** Code the evaluation flags and code it accepts; none for an AI criterion or an unknown id. */
  protected readonly example = computed<PlanExample | undefined>(() => {
    const { source, refType, refId } = this.item();
    return source === 'NON_DETERMINISTIC' || refType === 'LLM_CRITERION'
      ? undefined
      : planExampleFor(refId);
  });
  /**
   * Whether the body uses the full width (info on top, settings below). It is data, not a template
   * check: a dimension listed in `WIDE_BODY_DIMENSIONS` carries its own side-by-side examples.
   */
  protected readonly wide = computed(
    () => this.item().refType === 'DIMENSION' && WIDE_BODY_DIMENSIONS.has(this.item().refId),
  );
  /**
   * The generic example pair to render. Not shown in wide mode: those rubrics (Style) already
   * show their own AVOID / PREFER pair per check, so the generic one would repeat it. The entry
   * stays in `PLAN_EXAMPLES` (its spec requires every id).
   */
  protected readonly shownExample = computed<PlanExample | undefined>(() =>
    this.wide() ? undefined : this.example(),
  );
  readonly isStyle = computed(
    () => this.item().refType === 'DIMENSION' && this.item().refId === 'STYLE',
  );
  private readonly styleChecks = computed<readonly RubricStyleCheck[]>(() => {
    const checks = this.item().configuration.params['styleChecks'];
    return Array.isArray(checks) ? (checks as RubricStyleCheck[]) : [];
  });
  /** Only an omitted list means the server applies the usual criteria of the language. */
  protected readonly styleShown = computed(() => {
    const params = this.item().configuration.params;
    return params['styleChecks'] === undefined ? this.styleDefaults() : this.styleChecks();
  });

  /**
   * Whether the item asks for a minimum. Turning it on shows an empty box (no number is assumed);
   * the minimum exists once a number is typed, and turning it off clears it.
   */
  readonly minimumOn = linkedSignal<number | null, boolean>({
    // Keyed on the minimum alone: another change of the item (its weight moved by auto-balance,
    // its label) never turns off a switch the teacher just turned on.
    source: () => this.item().minimum,
    computation: (minimum, previous) => minimum !== null || (previous?.value ?? false),
  });
  /** The minimum with the separators of the screen language, for the sentences. */
  protected readonly minimumShown = computed(() =>
    percentFormatter(this.i18n.locale())(this.item().minimum ?? 0),
  );
  protected readonly minimumText = computed(() =>
    numericText(this.item().minimum, decimalSeparator(this.i18n.locale())),
  );
  protected readonly minimumHint = computed(() => {
    this.i18n.lang();
    const minimum = this.item().minimum;
    return minimum === null
      ? this.i18n.t('rubricAuthoring.gradingPlan.row.minimumOff')
      : this.i18n.t('rubricAuthoring.gradingPlan.row.minimumOn', {
          value: percentFormatter(this.i18n.locale())(minimum),
        });
  });

  /** The priority shows with the advanced options, or by itself when it has a problem. */
  protected readonly showAdvanced = computed(
    () => this.advanced() || this.firstIssue('priority') !== '',
  );

  protected toggleMinimum(on: boolean): void {
    this.minimumOn.set(on);
    if (!on && this.item().minimum !== null) this.itemChange.emit({ minimum: null });
  }

  protected commitMinimum(value: number | null): void {
    if (value !== this.item().minimum) this.itemChange.emit({ minimum: value });
  }

  protected commitPriority(value: number | null): void {
    if (value !== null && value !== this.item().priority) this.itemChange.emit({ priority: value });
  }

  /** Current value of a catalog parameter, as the document carries it. */
  protected paramValue(paramId: string): CriterionParamValue | undefined {
    return this.item().configuration.params[paramKey(paramId)] as CriterionParamValue | undefined;
  }

  /** The first text of a field, or of the item as a whole when `field` is null. */
  firstIssue(field: string | null): string {
    const issue = this.issues().find(candidate =>
      field === null
        ? !FIELDS.includes(candidate.field ?? '') && !candidate.field?.startsWith('param:')
        : candidate.field === field,
    );
    return issue ? planIssueText(this.i18n, issue) : '';
  }
}
