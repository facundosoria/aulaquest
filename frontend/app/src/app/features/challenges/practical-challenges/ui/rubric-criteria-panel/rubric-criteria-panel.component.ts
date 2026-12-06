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
  GenericCallout,
  GenericDisclosure,
  GenericSelect,
  GenericSelectOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';

import { CriterionDraft, CriterionSupport, criterionSupport } from '../../data-access/rubric-draft';
import {
  CatalogCategory,
  CatalogCriterion,
  CriteriaCatalog,
  PendingPolicy,
} from '../../data-access/rubric-document.models';
import {
  CriterionIssueText,
  RubricCriterionRowComponent,
} from '../rubric-criterion-row/rubric-criterion-row.component';

/** Change of one criterion, as the panel hands it to its container. */
export interface CriterionChange {
  readonly criterionId: string;
  readonly patch: Partial<CriterionDraft>;
}

/**
 * Second level of the rubric editor: the criteria of the catalog grouped by category, each group
 * a collapsible section that shows how many of its criteria are on. Closed by default so the
 * screen stays short; a group opens by itself when one of its criteria has a problem to show.
 */
@Component({
  selector: 'app-rubric-criteria-panel',
  imports: [
    GenericCallout,
    GenericDisclosure,
    GenericSelect,
    HelpHintComponent,
    RubricCriterionRowComponent,
    TPipe,
  ],
  template: `
    <section class="criteria" aria-labelledby="rubric-criteria-title">
      <header class="criteria-head">
        <div class="criteria-title">
          <h3 id="rubric-criteria-title">{{ 'rubricAuthoring.criteria.title' | t }}</h3>
          <app-help-hint
            [title]="'rubricAuthoring.criteria.title' | t"
            [steps]="['rubricAuthoring.criteria.intro' | t]"
          />
        </div>
        <span class="criteria-counter">
          {{
            'rubricAuthoring.criteria.counter' | t: { active: activeCount(), total: totalCount() }
          }}
        </span>
      </header>
      @if (blockPercent() === 0 && activeCount() > 0) {
        <generic-callout tone="info" density="compact" [live]="false">
          {{ 'rubricAuthoring.criteria.blockOff' | t }}
        </generic-callout>
      }

      <generic-select
        class="criteria-policy"
        [label]="'rubricAuthoring.criteria.pending.label' | t"
        [hint]="'rubricAuthoring.criteria.pending.hint' | t"
        [options]="policyOptions()"
        [value]="pendingPolicy()"
        [disabled]="disabled()"
        [error]="policyError()"
        (valueChange)="policyChange.emit($event === 'EXCLUDE' ? 'EXCLUDE' : 'HOLD')"
      />

      <div class="criteria-groups">
        @for (category of catalog().categories; track category.id) {
          <generic-disclosure
            [title]="category.name"
            [summary]="categorySummary(category)"
            [open]="isOpen(category)"
            (openChange)="setOpen(category.id, $event)"
          >
            <ul class="criteria-list">
              @for (criterion of category.criteria; track criterion.id) {
                <li>
                  <app-rubric-criterion-row
                    [criterion]="criterion"
                    [support]="supportOf(criterion)"
                    [draft]="criteria()[criterion.id]"
                    [issues]="issuesOf(criterion.id)"
                    [weightOfTotal]="weightsOfTotal()[criterion.id] ?? null"
                    [disabled]="disabled()"
                    (changed)="criterionChange.emit({ criterionId: criterion.id, patch: $event })"
                  />
                </li>
              }
            </ul>
          </generic-disclosure>
        } @empty {
          <p class="criteria-empty">{{ 'rubricAuthoring.criteria.empty' | t }}</p>
        }
      </div>
    </section>
  `,
  styleUrl: './rubric-criteria-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RubricCriteriaPanelComponent {
  private readonly i18n = inject(I18nPort);

  /** The closed catalog of criteria. */
  readonly catalog = input.required<CriteriaCatalog>();
  /** Language of the challenge, to know which criteria it can evaluate. */
  readonly language = input.required<string>();
  /** How the professor has each criterion configured, by criterion id. */
  readonly criteria = input.required<Readonly<Record<string, CriterionDraft>>>();
  /** What the block does with a criterion that could not be evaluated. */
  readonly pendingPolicy = input.required<PendingPolicy>();
  /** Problems found per criterion id. */
  readonly issuesByCriterion = input<ReadonlyMap<string, readonly CriterionIssueText[]>>(new Map());
  /** Problem found in the pending policy, empty when there is none. */
  readonly policyError = input('');
  /** Share of the final grade of each criterion the backend computed, by criterion id. */
  readonly weightsOfTotal = input<Readonly<Record<string, number>>>({});
  /** Percent of the final grade the whole block takes. */
  readonly blockPercent = input(0);
  /** Locks the panel while a save is in flight. */
  readonly disabled = input(false);

  /** A criterion was turned on or off, re-weighted or adjusted. */
  readonly criterionChange = output<CriterionChange>();
  /** The pending policy changed. */
  readonly policyChange = output<PendingPolicy>();

  private readonly openedByUser = signal<ReadonlySet<string>>(new Set());

  readonly totalCount = computed(
    () =>
      this.catalog().categories.flatMap(category =>
        category.criteria.filter(criterion => this.isApplicable(criterion)),
      ).length,
  );
  readonly activeCount = computed(
    () =>
      this.catalog().categories.flatMap(category =>
        category.criteria.filter(criterion => this.isActive(criterion)),
      ).length,
  );

  readonly policyOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'HOLD', label: this.i18n.t('rubricAuthoring.criteria.pending.hold') },
      { value: 'EXCLUDE', label: this.i18n.t('rubricAuthoring.criteria.pending.exclude') },
    ];
  });

  supportOf(criterion: CatalogCriterion): CriterionSupport {
    return criterionSupport(criterion, this.language());
  }

  issuesOf(criterionId: string): readonly CriterionIssueText[] {
    return this.issuesByCriterion().get(criterionId) ?? [];
  }

  categorySummary(category: CatalogCategory): string {
    this.i18n.lang();
    return this.i18n.t('rubricAuthoring.criteria.categorySummary', {
      active: category.criteria.filter(criterion => this.isActive(criterion)).length,
      total: category.criteria.filter(criterion => this.isApplicable(criterion)).length,
    });
  }

  isOpen(category: CatalogCategory): boolean {
    return (
      this.openedByUser().has(category.id) ||
      category.criteria.some(criterion => this.issuesOf(criterion.id).length > 0)
    );
  }

  setOpen(categoryId: string, open: boolean): void {
    this.openedByUser.update(current => {
      const next = new Set(current);
      if (open) next.add(categoryId);
      else next.delete(categoryId);
      return next;
    });
  }

  private isApplicable(criterion: CatalogCriterion): boolean {
    return this.supportOf(criterion).applicability !== 'NOT_APPLICABLE';
  }

  private isActive(criterion: CatalogCriterion): boolean {
    return this.isApplicable(criterion) && (this.criteria()[criterion.id]?.enabled ?? false);
  }
}
