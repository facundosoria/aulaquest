import { NgTemplateOutlet, DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericDisclosure,
  GenericDrawer,
  GenericInput,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';

import { PlanDimension } from '../../data-access/grading-plan.models';
import { CatalogCriterion } from '../../data-access/rubric-document.models';

/** Why a dimension cannot be added right now. */
export type DimensionBlock = 'added' | 'notApplicable' | null;

/** A dimension offered by the dialog and the reason it may be off. */
export interface DimensionChoice {
  readonly value: PlanDimension;
  readonly blocked: DimensionBlock;
}

/** A criterion of the catalog offered by the dialog and why it may be off. */
export interface CatalogChoice {
  readonly criterion: CatalogCriterion;
  /** `added`: already in the plan; `notApplicable`: the language cannot grade it. */
  readonly blocked: 'added' | 'notApplicable' | null;
  /** The language grades it only in part. */
  readonly partial: boolean;
  /** Why the language grades it partly or not at all. */
  readonly reason: string;
}

/** A catalog category with its criteria. */
export interface CatalogChoiceCategory {
  readonly id: string;
  readonly name: string;
  readonly criteria: readonly CatalogChoice[];
}

/** What an AI criterion is made of. */
export interface NewAiCriterion {
  readonly label: string;
  readonly description: string;
}

/** What the drawer adds: a review the system makes, or a criterion the AI grades. */
export type AddDialogMode = 'system' | 'ai';

/** Example AI criteria the teacher can start from (keys under `gradingPlan.addAi.ideas`). */
const AI_IDEAS: readonly string[] = ['explains', 'classTools', 'comments'];

/**
 * Adds an evaluation to the plan. In `system` mode it lists the dimensions ("about the result")
 * and the catalog by category ("about the quality of the code"), each one that cannot be added
 * visible with its reason; it stays open so several can be added. In `ai` mode it asks for the
 * name and the description of a criterion the AI grades, with ideas to start from; the text
 * survives closing the drawer and starts over once the criterion is added.
 */
@Component({
  selector: 'app-grading-plan-add-dialog',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericDisclosure,
    GenericDrawer,
    GenericInput,
    NgTemplateOutlet,
    OverlayFocusDirective,
    GenericTextarea,
    HelpHintComponent,
    TPipe,
  ],
  template: `
    <generic-drawer
      [open]="open()"
      (openChange)="onOpenChange($event)"
      side="right"
      [size]="mode() === 'ai' ? 'md' : 'lg'"
      [title]="mode() === 'ai' ? ('rubricAuthoring.gradingPlan.addAi.title' | t) : ''"
      [ariaLabel]="mode() === 'ai' ? '' : ('rubricAuthoring.gradingPlan.addSystem.title' | t)"
      [subtitle]="mode() === 'ai' ? ('rubricAuthoring.gradingPlan.addAi.subtitle' | t) : ''"
      [closeLabel]="'rubricAuthoring.style.dialog.close' | t"
    >
      <ng-template
        #removeButton
        let-key="key"
        let-name="name"
        let-dimension="dimension"
        let-criterion="criterion"
      >
        <generic-button
          type="button"
          variant="ghost"
          size="sm"
          [destructive]="true"
          [attr.data-focus]="key + ':remove'"
          [ariaLabel]="'rubricAuthoring.gradingPlan.add.removeNamed' | t: { name }"
          [disabled]="locked()"
          (click)="remove(key, dimension, criterion)"
        >
          {{ 'rubricAuthoring.gradingPlan.row.remove' | t }}
        </generic-button>
      </ng-template>

      <div class="dialog">
        @if (full()) {
          <generic-callout tone="warning" [live]="false">
            <p>{{ 'rubricAuthoring.gradingPlan.add.full' | t }}</p>
          </generic-callout>
        }

        @if (mode() === 'system') {
          <!--
            The kit's drawer takes its title as plain text and has no slot beside it, so in this mode
            the drawer gets no kit title (its accessible name comes from ariaLabel) and the visible
            title is drawn here, with the info marker flowing right after its last word.
          -->
          <div class="dialog-title">
            <h2 class="dialog-heading">
              {{ 'rubricAuthoring.gradingPlan.addSystem.title' | t }}
            </h2>
            <app-help-hint
              [title]="'rubricAuthoring.gradingPlan.addSystem.title' | t"
              [steps]="['rubricAuthoring.gradingPlan.addSystem.subtitle' | t]"
            />
          </div>
          <section class="group group-result">
            <div class="section-head">
              <h3 class="sub">
                {{ 'rubricAuthoring.gradingPlan.addSystem.independent.title' | t }}
              </h3>
              <generic-badge size="sm" appearance="outline">
                {{
                  (dimensions().length === 1
                    ? 'rubricAuthoring.gradingPlan.addSystem.independent.countOne'
                    : 'rubricAuthoring.gradingPlan.addSystem.independent.count'
                  ) | t: { count: dimensions().length }
                }}
              </generic-badge>
              <app-help-hint
                [title]="'rubricAuthoring.gradingPlan.addSystem.independent.title' | t"
                [steps]="['rubricAuthoring.gradingPlan.addSystem.independent.hint' | t]"
              />
            </div>
            <ul class="choices rows">
              @for (choice of dimensions(); track choice.value) {
                <li class="choice choice-row">
                  <span class="choice-name">
                    <strong>
                      {{ 'rubricAuthoring.dimensions.' + choice.value.toLowerCase() | t }}
                    </strong>
                    <app-help-hint
                      [title]="'rubricAuthoring.dimensions.' + choice.value.toLowerCase() | t"
                      [steps]="
                        choice.blocked === 'notApplicable'
                          ? [
                              'rubricAuthoring.dimensionHints.' + choice.value.toLowerCase() | t,
                              'rubricAuthoring.gradingPlan.add.notApplicable' | t,
                            ]
                          : ['rubricAuthoring.dimensionHints.' + choice.value.toLowerCase() | t]
                      "
                    />
                  </span>
                  @if (choice.blocked === 'added') {
                    <span class="choice-actions">
                      <generic-badge size="sm" appearance="outline">
                        {{ 'rubricAuthoring.gradingPlan.add.alreadyAdded' | t }}
                      </generic-badge>
                      <ng-container
                        [ngTemplateOutlet]="removeButton"
                        [ngTemplateOutletContext]="{
                          key: 'd:' + choice.value,
                          name: ('rubricAuthoring.dimensions.' + choice.value.toLowerCase() | t),
                          dimension: choice.value,
                        }"
                      />
                    </span>
                  } @else {
                    <span class="choice-actions">
                      @if (choice.blocked === 'notApplicable') {
                        <generic-badge size="sm" appearance="outline">
                          {{ 'rubricAuthoring.gradingPlan.add.notApplicable' | t }}
                        </generic-badge>
                      }
                      <generic-button
                        type="button"
                        variant="secondary"
                        size="sm"
                        [attr.data-focus]="'d:' + choice.value + ':add'"
                        [ariaLabel]="
                          'rubricAuthoring.gradingPlan.add.addNamed'
                            | t
                              : {
                                  name:
                                    ('rubricAuthoring.dimensions.' + choice.value.toLowerCase()
                                    | t),
                                }
                        "
                        [disabled]="full() || choice.blocked !== null"
                        (click)="addDimension.emit(choice.value)"
                      >
                        {{ 'rubricAuthoring.gradingPlan.add.add' | t }}
                      </generic-button>
                    </span>
                  }
                </li>
              }
            </ul>
          </section>

          <section class="group group-quality">
            <div class="section-head">
              <h3 class="sub">{{ 'rubricAuthoring.gradingPlan.addSystem.composite.title' | t }}</h3>
              @if (reviewCount() > 0) {
                <generic-badge size="sm" appearance="outline">
                  {{
                    (reviewCount() === 1
                      ? 'rubricAuthoring.gradingPlan.addSystem.composite.countOne'
                      : 'rubricAuthoring.gradingPlan.addSystem.composite.count'
                    ) | t: { count: reviewCount() }
                  }}
                </generic-badge>
              }
            </div>
            <div class="composite">
              <h4 class="composite-title">{{ 'rubricAuthoring.gradingPlan.quality.title' | t }}</h4>
              <p class="hint">{{ 'rubricAuthoring.gradingPlan.addSystem.composite.hint' | t }}</p>
              <div class="members">
                @for (category of catalog(); track category.id) {
                  <!--
                    A group with one rubric is titled with the rubric (the name the plan row will use)
                    and tells its category in a chip beside the title; with several, the category
                    titles the group and the rubric names are its rows.
                  -->
                  @let lone = loneChoice(category);
                  <generic-disclosure
                    [title]="lone ? lone.criterion.name : category.name"
                    [count]="category.criteria.length"
                    density="compact"
                    [flush]="true"
                  >
                    @if (lone) {
                      <generic-badge
                        disclosureBadges
                        class="category-chip"
                        size="sm"
                        appearance="outline"
                      >
                        {{ category.name }}
                      </generic-badge>
                    }
                    <!-- A group with one rubric is added from its header; with several, from each row. -->
                    <!--
                      A projected @if block lands in a named slot only when its content is ONE
                      element carrying the slot attribute: a nested block or a second root sends
                      the whole block to the default (body) slot, hidden while the group is closed.
                    -->
                    @if (loneAddedChoice(category); as added) {
                      <span disclosureActions class="header-state">
                        <generic-badge size="sm" appearance="outline">
                          {{ 'rubricAuthoring.gradingPlan.add.alreadyAdded' | t }}
                        </generic-badge>
                        <ng-container
                          [ngTemplateOutlet]="removeButton"
                          [ngTemplateOutletContext]="{
                            key: 'h:' + added.criterion.id,
                            name: added.criterion.name,
                            criterion: added.criterion,
                          }"
                        />
                      </span>
                    }
                    @if (loneOpenChoice(category); as only) {
                      <generic-button
                        disclosureActions
                        type="button"
                        class="quick-add"
                        variant="secondary"
                        size="sm"
                        [ariaLabel]="
                          'rubricAuthoring.gradingPlan.add.addNamed'
                            | t: { name: only.criterion.name }
                        "
                        [attr.data-focus]="'h:' + only.criterion.id + ':add'"
                        [disabled]="full() || only.blocked !== null"
                        (click)="addFromHeader(only.criterion)"
                      >
                        {{ 'rubricAuthoring.gradingPlan.add.add' | t }}
                      </generic-button>
                    }
                    <!-- A lone rubric keeps only its description here: its name and controls are in the header. -->
                    @let several = category.criteria.length > 1;
                    <ul class="choices">
                      @for (choice of category.criteria; track choice.criterion.id) {
                        <li class="choice">
                          <div class="choice-text">
                            @if (!lone) {
                              <strong>{{ choice.criterion.name }}</strong>
                            }
                            <span class="hint">
                              {{
                                choice.blocked === 'notApplicable'
                                  ? ('rubricAuthoring.gradingPlan.add.criterionNotApplicable' | t)
                                  : choice.criterion.description
                              }}
                            </span>
                            @if (choice.reason && choice.blocked !== 'added') {
                              <span class="hint">
                                {{
                                  'rubricAuthoring.criterion.reason' | t: { reason: choice.reason }
                                }}
                              </span>
                            }
                            @if (choice.partial) {
                              <generic-badge size="sm" appearance="outline" tone="gold">
                                {{ 'rubricAuthoring.criterion.partial' | t }}
                              </generic-badge>
                            }
                          </div>
                          @if (several) {
                            @if (choice.blocked === 'added') {
                              <span class="choice-actions">
                                <generic-badge size="sm" appearance="outline">
                                  {{ 'rubricAuthoring.gradingPlan.add.alreadyAdded' | t }}
                                </generic-badge>
                                <ng-container
                                  [ngTemplateOutlet]="removeButton"
                                  [ngTemplateOutletContext]="{
                                    key: 'r:' + choice.criterion.id,
                                    name: choice.criterion.name,
                                    criterion: choice.criterion,
                                  }"
                                />
                              </span>
                            } @else {
                              <generic-button
                                type="button"
                                variant="secondary"
                                size="sm"
                                [attr.data-focus]="'r:' + choice.criterion.id + ':add'"
                                [ariaLabel]="
                                  'rubricAuthoring.gradingPlan.add.addNamed'
                                    | t: { name: choice.criterion.name }
                                "
                                [disabled]="full() || choice.blocked !== null"
                                (click)="addCriterion.emit(choice.criterion)"
                              >
                                {{ 'rubricAuthoring.gradingPlan.add.add' | t }}
                              </generic-button>
                            }
                          }
                        </li>
                      }
                    </ul>
                  </generic-disclosure>
                } @empty {
                  <p class="hint">{{ 'rubricAuthoring.gradingPlan.add.noCatalog' | t }}</p>
                }
              </div>
            </div>
          </section>
        } @else {
          <section class="group">
            <h3 class="sub">{{ 'rubricAuthoring.gradingPlan.addAi.ideasTitle' | t }}</h3>
            <div class="ideas">
              @for (idea of ideas; track idea) {
                <generic-button type="button" variant="secondary" size="sm" (click)="useIdea(idea)">
                  {{ 'rubricAuthoring.gradingPlan.addAi.ideas.' + idea + '.label' | t }}
                </generic-button>
              }
            </div>
          </section>
          <div class="form">
            <generic-input
              [label]="'rubricAuthoring.gradingPlan.row.aiLabel' | t"
              [placeholder]="'llmGradingRubric.criteria.labelPlaceholder' | t"
              [required]="true"
              [(value)]="aiLabel"
            />
            <generic-textarea
              [label]="'rubricAuthoring.gradingPlan.row.aiDescription' | t"
              [placeholder]="'llmGradingRubric.criteria.descriptionPlaceholder' | t"
              [hint]="'rubricAuthoring.gradingPlan.addAi.descriptionHint' | t"
              [rows]="4"
              [required]="true"
              [(value)]="aiDescription"
            />
            <generic-callout tone="info" density="compact" [live]="false">
              <p>{{ 'rubricAuthoring.gradingPlan.addAi.approveNote' | t }}</p>
            </generic-callout>
          </div>
        }
      </div>

      <div footer class="footer">
        @if (mode() === 'ai') {
          <generic-button type="button" variant="ghost" (click)="closed.emit()">
            {{ 'common.actions.cancel' | t }}
          </generic-button>
          <generic-button
            type="button"
            variant="primary"
            [disabled]="full() || !aiReady()"
            (click)="submitAi()"
          >
            {{ 'rubricAuthoring.gradingPlan.addAi.submit' | t }}
          </generic-button>
        } @else {
          <generic-button type="button" variant="secondary" (click)="closed.emit()">
            {{ 'rubricAuthoring.gradingPlan.addSystem.done' | t }}
          </generic-button>
        }
      </div>
    </generic-drawer>
  `,
  styleUrl: './grading-plan-add-dialog.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GradingPlanAddDialogComponent {
  private readonly i18n = inject(I18nPort);
  private readonly document = inject(DOCUMENT);
  private readonly injector = inject(Injector);

  readonly open = input(false);
  /** What the drawer adds. */
  readonly mode = input<AddDialogMode>('system');
  readonly dimensions = input.required<readonly DimensionChoice[]>();
  /** The catalog by category, each criterion with what the language and the plan say about it. */
  readonly catalog = input<readonly CatalogChoiceCategory[]>([]);
  /** The plan reached its maximum number of items. */
  readonly full = input(false);

  readonly addDimension = output<PlanDimension>();
  readonly addCriterion = output<CatalogCriterion>();
  readonly addAi = output<NewAiCriterion>();
  /** The teacher took a dimension that is in the plan out of it. */
  readonly removeDimension = output<PlanDimension>();
  /** The teacher took a catalog criterion that is in the plan out of it. */
  readonly removeCriterion = output<CatalogCriterion>();
  readonly closed = output<void>();

  /** Items cannot be taken out while a save runs or the language metadata is missing. */
  readonly locked = input(false);

  protected readonly ideas = AI_IDEAS;

  /**
   * The AI criterion being written. It survives closing the drawer without adding it (Cancel, X,
   * Escape), so reopening it gives the text back; it starts over once the criterion is added.
   */
  readonly aiLabel = signal('');
  readonly aiDescription = signal('');
  protected readonly aiReady = computed(
    () => this.aiLabel().trim() !== '' && this.aiDescription().trim() !== '',
  );

  /** Fills the form with an example criterion, which the teacher then adapts. */
  useIdea(idea: string): void {
    this.aiLabel.set(this.i18n.t(`rubricAuthoring.gradingPlan.addAi.ideas.${idea}.label`));
    this.aiDescription.set(
      this.i18n.t(`rubricAuthoring.gradingPlan.addAi.ideas.${idea}.description`),
    );
  }

  submitAi(): void {
    if (!this.aiReady()) return;
    this.addAi.emit({ label: this.aiLabel().trim(), description: this.aiDescription().trim() });
    this.aiLabel.set('');
    this.aiDescription.set('');
  }

  /** How many reviews the composite evaluation can hold: every criterion of the catalog. */
  protected readonly reviewCount = computed(() =>
    this.catalog().reduce((total, category) => total + category.criteria.length, 0),
  );

  /** The only criterion of a group, or null when the group has none or several. */
  protected loneChoice(category: CatalogChoiceCategory): CatalogChoice | null {
    return category.criteria.length === 1 ? category.criteria[0] : null;
  }

  /** The only criterion of a group while it is in the plan, shown and removed from the header. */
  protected loneAddedChoice(category: CatalogChoiceCategory): CatalogChoice | null {
    const lone = this.loneChoice(category);
    return lone !== null && lone.blocked === 'added' ? lone : null;
  }

  /** The only criterion of a group while it can still be added from the header. */
  protected loneOpenChoice(category: CatalogChoiceCategory): CatalogChoice | null {
    const lone = this.loneChoice(category);
    return lone !== null && lone.blocked !== 'added' ? lone : null;
  }

  /** "Agregar" in a group header: adds the criterion and keeps the focus on the header's "Quitar". */
  protected addFromHeader(criterion: CatalogCriterion): void {
    this.addCriterion.emit(criterion);
    this.focusEntry(`h:${criterion.id}:remove`);
  }

  /** "Quitar": takes the entry out at once and moves the focus to its "Agregar", where it flips. */
  protected remove(key: string, dimension?: PlanDimension, criterion?: CatalogCriterion): void {
    if (this.locked()) return;
    if (dimension) this.removeDimension.emit(dimension);
    else if (criterion) this.removeCriterion.emit(criterion);
    else return;
    this.focusEntry(`${key}:add`);
  }

  /** Focuses a control of the drawer once the view has rendered it. */
  private focusEntry(name: string): void {
    afterNextRender(
      () => this.document.querySelector<HTMLElement>(`[data-focus="${name}"] button`)?.focus(),
      { injector: this.injector },
    );
  }

  protected onOpenChange(open: boolean): void {
    if (!open) this.closed.emit();
  }
}
