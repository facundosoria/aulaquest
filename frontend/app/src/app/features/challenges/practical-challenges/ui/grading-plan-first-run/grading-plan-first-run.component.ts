import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';

import { GenericButton, GenericOptionCard, GenericOptionCards } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

/**
 * First visit to the rubric of a challenge that has no saved plan: the teacher picks a ready-made
 * level (one card each), one of their own templates, or keeps only Correctness. Choosing a card
 * only selects it (arrow keys browse the cards freely); the level is applied by "Usar este nivel".
 * Keeping Correctness leaves the plan the editor already has.
 */
@Component({
  selector: 'app-grading-plan-first-run',
  imports: [GenericButton, GenericOptionCards, TPipe],
  template: `
    <section class="first" aria-labelledby="grading-plan-first-title">
      <h3 id="grading-plan-first-title">{{ 'rubricAuthoring.gradingPlan.firstRun.title' | t }}</h3>
      @if (levels().length > 0) {
        <generic-option-cards
          name="grading-plan-first-level"
          [label]="'rubricAuthoring.gradingPlan.firstRun.title' | t"
          [options]="cards()"
          [value]="picked()"
          (valueChange)="picked.set($event ?? '')"
        />
        <div class="use">
          <generic-button
            variant="primary"
            size="sm"
            [disabled]="disabled() || picked() === ''"
            (click)="use()"
          >
            {{ 'rubricAuthoring.gradingPlan.start.useLevel' | t }}
          </generic-button>
        </div>
      } @else {
        <p class="note">{{ 'rubricAuthoring.gradingPlan.firstRun.noLevels' | t }}</p>
      }
      <div class="alt">
        @if (hasTemplates()) {
          <generic-button
            variant="secondary"
            size="sm"
            icon="folder"
            [disabled]="disabled()"
            (click)="useTemplates.emit()"
          >
            {{ 'rubricAuthoring.gradingPlan.firstRun.templates' | t }}
          </generic-button>
        }
        <generic-button
          variant="ghost"
          size="sm"
          [disabled]="disabled()"
          (click)="startBlank.emit()"
        >
          {{ 'rubricAuthoring.gradingPlan.firstRun.blank' | t }}
        </generic-button>
        <span>{{ 'rubricAuthoring.gradingPlan.firstRun.templatesHint' | t }}</span>
      </div>
    </section>
  `,
  styleUrl: './grading-plan-first-run.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GradingPlanFirstRunComponent {
  /** One card per ready-made level of the language. */
  readonly levels = input<GenericOptionCard[]>([]);
  /** The professor has templates of this language to start from. */
  readonly hasTemplates = input(false);
  readonly disabled = input(false);

  /** A level was picked: its id. */
  readonly pickLevel = output<string>();
  /** Opens the professor's templates. */
  readonly useTemplates = output<void>();
  /** Keeps the plan with Correctness only. */
  readonly startBlank = output<void>();

  /** The card selected, not applied yet. */
  protected readonly picked = signal('');
  /** The cards, unselectable while the plan is locked. */
  protected readonly cards = computed<GenericOptionCard[]>(() =>
    this.disabled() ? this.levels().map(card => ({ ...card, disabled: true })) : this.levels(),
  );

  protected use(): void {
    const value = this.picked();
    if (value && !this.disabled()) this.pickLevel.emit(value);
  }
}
