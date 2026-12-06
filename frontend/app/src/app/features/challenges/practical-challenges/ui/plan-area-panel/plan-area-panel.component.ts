import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericBadge, GenericDisclosure } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import { RubricStyleCheck } from '../../data-access/rubric-authoring.models';
import {
  CriteriaCatalog,
  PendingPolicy,
  RubricArea,
} from '../../data-access/rubric-document.models';
import { CriterionDraft } from '../../data-access/rubric-draft';
import { DimensionExplanationComponent } from '../dimension-explanation/dimension-explanation.component';
import {
  CriterionChange,
  RubricCriteriaPanelComponent,
} from '../rubric-criteria-panel/rubric-criteria-panel.component';
import { CriterionIssueText } from '../rubric-criterion-row/rubric-criterion-row.component';
import { RubricStyleCriteriaComponent } from '../rubric-style-criteria/rubric-style-criteria.component';
import { RubricWeightSliderComponent } from '../rubric-weight-slider/rubric-weight-slider.component';

/**
 * Panel of one area of the plan: its weight on a slider, plus what the area looks at. Purely
 * presentational: the editor owns the draft and hands down already derived values. An area the
 * language cannot weigh keeps its reason on screen and its controls disabled.
 */
@Component({
  selector: 'app-plan-area-panel',
  imports: [
    GenericBadge,
    GenericDisclosure,
    DimensionExplanationComponent,
    RubricCriteriaPanelComponent,
    RubricStyleCriteriaComponent,
    RubricWeightSliderComponent,
    TPipe,
  ],
  template: `
    <section class="panel" [attr.aria-label]="'rubricAuthoring.dimensions.' + area() | t">
      <header class="head">
        <div class="id">
          <generic-badge size="sm" tone="secondary">
            {{ 'rubricAuthoring.plan.groupSystem' | t }}
          </generic-badge>
          <h2 class="name">{{ 'rubricAuthoring.dimensions.' + area() | t }}</h2>
        </div>
        <app-rubric-weight-slider
          layout="stepper"
          [label]="'rubricAuthoring.dimensions.' + area() | t"
          [heading]="'rubricAuthoring.plan.weightLabel' | t"
          [description]="'rubricAuthoring.plan.relative' | t: { position: position() }"
          [downLabel]="
            'rubricAuthoring.plan.weightDown'
              | t: { name: 'rubricAuthoring.dimensions.' + area() | t }
          "
          [upLabel]="
            'rubricAuthoring.plan.weightUp'
              | t: { name: 'rubricAuthoring.dimensions.' + area() | t }
          "
          [value]="position()"
          [share]="share()"
          [valueText]="
            'rubricAuthoring.areas.shareLabel' | t: { position: position(), value: share() }
          "
          [disabled]="!applicable() || saving()"
          (valueChange)="weightChange.emit($event)"
        />
      </header>

      <generic-disclosure
        flush
        [order]="1"
        [title]="'rubricAuthoring.plan.looksAt' | t"
        [summary]="looksAtSummary()"
        [open]="true"
      >
        <app-dimension-explanation [area]="area()" [applicable]="applicable()" />

        @switch (area()) {
          @case ('correctness') {
            @if (applicable() && threshold() !== '-') {
              <p class="line">
                <strong>{{ 'rubricAuthoring.plan.thresholdNote' | t: { n: threshold() } }}</strong>
              </p>
            }
          }
          @case ('style') {
            @if (styleWeightless()) {
              <p class="line line-off">{{ 'rubricAuthoring.style.weightless' | t }}</p>
            }
            <app-rubric-style-criteria
              [selected]="styleSelected()"
              [available]="styleAvailable()"
              [defaults]="styleDefaults()"
              [styleWeight]="share()"
              [disabled]="saving() || styleWeightless()"
              (selectedChange)="styleChange.emit($event)"
            />
          }
          @case ('customCriteria') {
            <!-- Not wrapped in another disclosure: the panel has its own category disclosures. -->
            @if (showCriteria()) {
              <app-rubric-criteria-panel
                [catalog]="catalog()"
                [language]="language()"
                [criteria]="criteria()"
                [pendingPolicy]="pendingPolicy()"
                [issuesByCriterion]="issuesByCriterion()"
                [policyError]="policyError()"
                [weightsOfTotal]="weightsOfTotal()"
                [blockPercent]="share()"
                [disabled]="saving() || !applicable()"
                (criterionChange)="criterionChange.emit($event)"
                (policyChange)="policyChange.emit($event)"
              />
            }
          }
        }
      </generic-disclosure>

      <generic-disclosure
        flush
        [order]="2"
        [title]="'rubricAuthoring.plan.whenTitle' | t"
        [summary]="whenSummary()"
      >
        @if (!applicable()) {
          <p class="line">{{ 'rubricAuthoring.notApplicable' | t }}</p>
        } @else if (gated()) {
          <p class="line">{{ 'rubricAuthoring.plan.whenGate' | t: { n: threshold() } }}</p>
        } @else {
          <p class="line">{{ 'rubricAuthoring.plan.whenAlways' | t }}</p>
        }
      </generic-disclosure>
    </section>
  `,
  styleUrl: './plan-area-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlanAreaPanelComponent {
  readonly area = input.required<RubricArea>();
  /** Whether the language can weigh this area. */
  readonly applicable = input(true);
  /** Relative slider position, 0 to 100. */
  readonly position = input.required<number>();
  /** Percent of the final grade the area ends up as. */
  readonly share = input.required<number>();
  /** Locks the panel while a save is in flight. */
  readonly saving = input(false);
  /** Correctness threshold (read-only). */
  readonly threshold = input<string | number>('-');
  /** One line the closed "what it looks at" section keeps in view. */
  protected readonly looksAtSummary = computed(() => {
    this.i18n.lang();
    if (this.area() === 'style' && !this.styleWeightless()) {
      return this.i18n.t('rubricAuthoring.style.summary', {
        active: this.activeStyleCount(),
        total: this.totalStyleCount(),
      });
    }
    return this.area() === 'customCriteria' && this.applicable()
      ? this.i18n.t('rubricAuthoring.areas.criteriaCount', {
          active: this.activeCriteriaCount(),
          total: this.applicableCriteriaCount(),
        })
      : '';
  });
  private readonly i18n = inject(I18nPort);

  readonly styleWeightless = input(false);
  /** Style criteria in force, the ones the language offers and its usual ones. */
  readonly styleSelected = input<readonly RubricStyleCheck[]>([]);
  readonly styleAvailable = input<readonly RubricStyleCheck[]>([]);
  readonly styleDefaults = input<readonly RubricStyleCheck[]>([]);
  protected readonly activeStyleCount = computed(() => this.styleSelected().length);
  protected readonly totalStyleCount = computed(() => this.styleAvailable().length);

  /** The area only counts when Correction reaches its threshold. */
  protected readonly gated = computed(
    () => this.area() !== 'correctness' && this.threshold() !== '-',
  );
  protected readonly whenSummary = computed(() => {
    this.i18n.lang();
    if (!this.applicable()) return this.i18n.t('rubricAuthoring.plan.never');
    return this.gated()
      ? this.i18n.t('rubricAuthoring.plan.gated', { n: this.threshold() })
      : this.i18n.t('rubricAuthoring.plan.always');
  });

  readonly activeCriteriaCount = input(0);
  readonly applicableCriteriaCount = input(0);
  readonly showCriteria = input(false);
  readonly catalog = input.required<CriteriaCatalog>();
  readonly language = input.required<string>();
  readonly criteria = input.required<Readonly<Record<string, CriterionDraft>>>();
  readonly pendingPolicy = input.required<PendingPolicy>();
  readonly issuesByCriterion = input<ReadonlyMap<string, readonly CriterionIssueText[]>>(new Map());
  readonly policyError = input('');
  readonly weightsOfTotal = input<Readonly<Record<string, number>>>({});

  readonly weightChange = output<number>();
  /** The professor chose another set of style criteria. */
  readonly styleChange = output<readonly RubricStyleCheck[]>();
  readonly criterionChange = output<CriterionChange>();
  readonly policyChange = output<PendingPolicy>();
}
