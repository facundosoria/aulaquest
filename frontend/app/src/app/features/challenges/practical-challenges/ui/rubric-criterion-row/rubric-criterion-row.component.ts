import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericSegmented,
  GenericSegmentedOption,
  GenericStatusIcon,
  GenericSwitch,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import { CriterionDraft, CriterionSupport } from '../../data-access/rubric-draft';
import {
  CRITERION_IMPORTANCES,
  CatalogCriterion,
  CriterionImportance,
  CriterionParamValue,
  paramKey,
} from '../../data-access/rubric-document.models';
import { RubricParamFieldComponent } from '../rubric-param-field/rubric-param-field.component';

/** Value of the importance selector when the document gave the criterion an exact weight. */
const EXACT_IMPORTANCE = 'EXACT';

/** A problem of this criterion, already written for the professor. */
export interface CriterionIssueText {
  readonly text: string;
  /** Id of the parameter the problem is about, when it is about one. */
  readonly paramId?: string;
}

let nextRowId = 0;

/**
 * One criterion of the catalog as a compact row: a switch to turn it on, its name with a short
 * explanation (the full one is a tooltip away), the importance it has and, only when it has
 * parameters, an "Adjust" button that unfolds them on demand. A criterion the language cannot
 * evaluate stays visible but off, with the reason, instead of disappearing.
 */
@Component({
  selector: 'app-rubric-criterion-row',
  imports: [
    GenericBadge,
    GenericButton,
    GenericSegmented,
    GenericStatusIcon,
    GenericSwitch,
    RubricParamFieldComponent,
    TPipe,
  ],
  template: `
    <article class="criterion" [class.criterion-off]="!active()">
      <div class="criterion-head">
        <generic-switch
          class="criterion-switch"
          [label]="criterion().name"
          [checked]="active()"
          [disabled]="disabled() || !isSupported()"
          (checkedChange)="toggle($event)"
        />
      </div>

      <!-- The whole explanation as text: no hint hides it behind an icon. -->
      <p class="criterion-brief">{{ criterion().description }}</p>

      @if (support().applicability !== 'APPLICABLE') {
        <p class="criterion-note">
          <generic-badge size="sm" appearance="outline" [tone]="isSupported() ? 'gold' : 'neutral'">
            {{
              (isSupported()
                ? 'rubricAuthoring.criterion.partial'
                : 'rubricAuthoring.criterion.notApplicable'
              ) | t
            }}
          </generic-badge>
          @if (support().reason) {
            <span>{{ 'rubricAuthoring.criterion.reason' | t: { reason: support().reason } }}</span>
          }
        </p>
      }

      @if (active()) {
        <div class="criterion-controls">
          <generic-segmented
            size="sm"
            [label]="'rubricAuthoring.criterion.importanceLabel' | t: { name: criterion().name }"
            [options]="importanceOptions()"
            [value]="importanceValue()"
            (valueChange)="chooseImportance($event)"
          />
          @if (weightOfTotal() !== null) {
            <span class="criterion-share">
              {{ 'rubricAuthoring.criterion.weightOfTotal' | t: { value: weightOfTotal() ?? 0 } }}
            </span>
          }
          @if (criterion().params.length > 0) {
            <generic-button
              variant="quiet"
              size="sm"
              [ariaExpanded]="adjustOpen()"
              [ariaControls]="panelId"
              (click)="adjusting.set(!adjustOpen())"
            >
              {{
                (adjustOpen()
                  ? 'rubricAuthoring.criterion.adjustHide'
                  : 'rubricAuthoring.criterion.adjust'
                ) | t
              }}
            </generic-button>
          }
        </div>
      }

      @if (active() && adjustOpen() && criterion().params.length > 0) {
        <div
          class="criterion-params"
          role="group"
          [id]="panelId"
          [attr.aria-label]="'rubricAuthoring.criterion.adjustAria' | t: { name: criterion().name }"
        >
          @for (param of criterion().params; track param.id) {
            <app-rubric-param-field
              [param]="param"
              [value]="draft().params[keyOf(param.id)]"
              [error]="paramError(param.id)"
              [disabled]="disabled()"
              (valueChange)="changeParam(param.id, $event)"
            />
          }
        </div>
      }

      @for (issue of rowIssues(); track $index) {
        <p class="criterion-error" role="alert">
          <generic-status-icon tone="danger" [size]="16" />
          {{ issue.text }}
        </p>
      }
    </article>
  `,
  styleUrl: './rubric-criterion-row.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RubricCriterionRowComponent {
  private readonly i18n = inject(I18nPort);

  /** The criterion as the catalog describes it. */
  readonly criterion = input.required<CatalogCriterion>();
  /** What the language of the challenge can do with it. */
  readonly support = input.required<CriterionSupport>();
  /** How the professor has it configured. */
  readonly draft = input.required<CriterionDraft>();
  /** Problems the backend found in this criterion. */
  readonly issues = input<readonly CriterionIssueText[]>([]);
  /** Share of the final grade the backend computed for this criterion, when known. */
  readonly weightOfTotal = input<number | null>(null);
  /** Locks the row while a save is in flight. */
  readonly disabled = input(false);
  /** Emits the part of the configuration that changed. */
  readonly changed = output<Partial<CriterionDraft>>();

  readonly panelId = `rubric-criterion-params-${nextRowId++}`;
  readonly adjusting = signal(false);

  readonly isSupported = computed(() => this.support().applicability !== 'NOT_APPLICABLE');
  /** A criterion the language cannot evaluate never reads as on. */
  readonly active = computed(() => this.isSupported() && this.draft().enabled);

  /** The parameters open by themselves when one of them has a problem to show. */
  readonly adjustOpen = computed(
    () => this.adjusting() || this.issues().some(issue => issue.paramId !== undefined),
  );
  readonly rowIssues = computed(() => this.issues().filter(issue => issue.paramId === undefined));

  readonly importanceValue = computed(() => this.draft().importance ?? EXACT_IMPORTANCE);

  readonly importanceOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    const options: GenericSegmentedOption[] = CRITERION_IMPORTANCES.map(level => ({
      value: level,
      label: this.i18n.t(`rubricAuthoring.criterion.importance.${level}`),
      disabled: this.disabled(),
    }));
    const exact = this.draft().exactWeight;
    return exact === null
      ? options
      : [
          ...options,
          {
            value: EXACT_IMPORTANCE,
            label: this.i18n.t('rubricAuthoring.criterion.importance.EXACT', { value: exact }),
            disabled: true,
          },
        ];
  });

  keyOf(paramId: string): string {
    return paramKey(paramId);
  }

  paramError(paramId: string): string {
    return this.issues().find(issue => issue.paramId === paramId)?.text ?? '';
  }

  toggle(enabled: boolean): void {
    this.changed.emit({ enabled });
  }

  chooseImportance(value: string): void {
    if (value === EXACT_IMPORTANCE) return;
    this.changed.emit({ importance: value as CriterionImportance, exactWeight: null });
  }

  changeParam(paramId: string, value: CriterionParamValue): void {
    this.changed.emit({ params: { ...this.draft().params, [paramKey(paramId)]: value } });
  }
}
