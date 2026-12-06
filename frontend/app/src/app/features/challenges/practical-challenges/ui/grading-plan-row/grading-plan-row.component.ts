import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  model,
  output,
} from '@angular/core';

import { GenericButton, GenericInput } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../core/i18n';

import { WEIGHT_FIELD, decimalSeparator, numericText } from '../../data-access/numeric-field';
import { NumericFieldDirective } from '../numeric-field/numeric-field.directive';
import { RubricWeightSliderComponent } from '../rubric-weight-slider/rubric-weight-slider.component';

let nextRowId = 0;

/** Everything inside the header that does its own thing on click and must not toggle the row. */
const CONTROL_SELECTOR =
  'input, button, a, select, textarea, [role="slider"], [role="button"], [data-no-toggle], .row-weight';

function isControl(target: EventTarget | null): boolean {
  return target instanceof Element && target.closest(CONTROL_SELECTOR) !== null;
}

/** Whether the person has selected some text that starts inside the given header. */
function selectedTextIn(head: EventTarget | null): boolean {
  const selection = window.getSelection();
  return (
    head instanceof Node &&
    selection !== null &&
    !selection.isCollapsed &&
    selection.toString() !== '' &&
    selection.anchorNode !== null &&
    head.contains(selection.anchorNode)
  );
}

/**
 * One evaluation of the grading plan as a row: its colour, its name with chips, a one-line
 * description, the exact weight (a number box before the bar) and a chevron that shows the body
 * the host projects (its settings, or the rows of a group). The body stays mounted while closed,
 * so nothing typed in it is lost. Presentational: the host owns the plan.
 */
@Component({
  selector: 'app-grading-plan-row',
  imports: [GenericButton, GenericInput, NumericFieldDirective, RubricWeightSliderComponent],
  template: `
    <article
      class="row"
      [class.is-open]="expanded()"
      [class.has-issue]="flagged()"
      [class.is-nested]="nested()"
      [attr.data-tone]="tone()"
    >
      <!-- Pointer convenience only: the chevron stays the keyboard and screen-reader control. -->
      <!-- eslint-disable-next-line @angular-eslint/template/click-events-have-key-events, @angular-eslint/template/interactive-supports-focus -->
      <div class="row-head" (pointerdown)="rememberPress($event)" (click)="toggleFromHead($event)">
        <span class="dot" [class.dot-stack]="stack().length > 0" aria-hidden="true">
          @for (member of stack(); track $index) {
            <i [attr.data-tone]="member"></i>
          }
        </span>
        <div class="row-id">
          <div class="row-name">
            <span class="name-text">{{ name() }}</span>
            <ng-content select="[rowChips]" />
          </div>
          @if (description()) {
            <p class="row-desc">{{ description() }}</p>
          }
        </div>
        <div class="row-weight">
          <generic-input
            class="weight-input"
            inputmode="decimal"
            unit="%"
            labelHidden
            [label]="weightLabel()"
            [chars]="5"
            [(value)]="weightText"
            [error]="weightError()"
            [disabled]="disabled()"
            [appNumericField]="weightRule"
            [appNumericFieldFallback]="weight()"
            (numericCommit)="commitWeight($event)"
          />
          <app-rubric-weight-slider
            layout="track"
            [label]="weightLabel()"
            [value]="weight()"
            [disabled]="disabled()"
            (valueChange)="weightChange.emit($event)"
          />
        </div>
        <div class="row-more">
          <generic-button
            variant="quiet"
            size="sm"
            icon="chevron"
            [iconOnly]="true"
            [ariaExpanded]="expanded()"
            [ariaControls]="bodyId"
            [ariaLabel]="toggleLabel()"
            (click)="expanded.set(!expanded())"
          />
        </div>
      </div>
      <div class="row-body" [id]="bodyId" [hidden]="!expanded()">
        <ng-content />
      </div>
    </article>
  `,
  styleUrl: './grading-plan-row.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GradingPlanRowComponent {
  private readonly i18n = inject(I18nPort);

  /** Name of the evaluation (or of the group). */
  readonly name = input.required<string>();
  /** One line under the name: what it looks at. */
  readonly description = input('');
  /** Weight in the plan, 0 to 100 with two decimals. */
  readonly weight = input.required<number>();
  /** Colour of the row (0 to 8). */
  readonly tone = input<number | null>(null);
  /** Colours of the members of a group, drawn as a stack of dots instead of one dot. */
  readonly stack = input<readonly number[]>([]);
  /** Why the weight is not valid, under the number box. */
  readonly weightError = input('');
  /** The row has something to review: its border says so (the chips say it in words). */
  readonly flagged = input(false);
  /** A row inside a group. */
  readonly nested = input(false);
  readonly disabled = input(false);
  /** Whether the body is shown. */
  readonly expanded = model(false);

  /** A new weight: live from the bar, once the box is left from the number. */
  readonly weightChange = output<number>();

  protected readonly weightRule = WEIGHT_FIELD;
  readonly bodyId = `grading-plan-row-body-${nextRowId++}`;

  /**
   * The text of the weight box. The row owns it so that, after a commit the plan clamps or ignores
   * (auto-balance keeps a lone item at 100, or the others at their floor), the box goes back to
   * the weight the plan really stores instead of keeping what was typed.
   */
  protected readonly weightText = linkedSignal(() => this.textOf(this.weight()));
  protected readonly weightLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t('rubricAuthoring.gradingPlan.row.weightOf', { name: this.name() });
  });
  protected readonly toggleLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.expanded()
        ? 'rubricAuthoring.gradingPlan.row.collapse'
        : 'rubricAuthoring.gradingPlan.row.expand',
      { name: this.name() },
    );
  });

  /** The weight with the decimal separator of the screen language, like the legend. */
  private textOf(weight: number): string {
    return numericText(weight, decimalSeparator(this.i18n.locale()));
  }

  /** Whether the last press started on a control, so a drag released over the header is not a click. */
  private pressedOnControl = false;

  protected rememberPress(event: Event): void {
    this.pressedOnControl = isControl(event.target);
  }

  /**
   * A click on the header card toggles the body like the chevron does, unless it comes from a
   * control (weight box, bar, chip button or link, the chevron itself, anything marked
   * `data-no-toggle`), from a press that began on one (a bar drag released elsewhere makes the
   * browser fire the click on the common ancestor), or from a text selection made in the header.
   */
  protected toggleFromHead(event: Event): void {
    const pressedOnControl = this.pressedOnControl;
    this.pressedOnControl = false;
    if (pressedOnControl || isControl(event.target) || selectedTextIn(event.currentTarget)) return;
    this.expanded.set(!this.expanded());
  }

  protected commitWeight(value: number | null): void {
    if (value !== null && value !== this.weight()) this.weightChange.emit(value);
    // When the plan takes the number as is, the new weight resets the text anyway; when it clamps
    // or ignores it, the box shows the stored weight again.
    this.weightText.set(this.textOf(this.weight()));
  }
}
