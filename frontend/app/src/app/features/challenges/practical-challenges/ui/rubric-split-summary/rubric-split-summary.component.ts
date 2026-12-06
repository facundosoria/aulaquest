import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericButtonStyle, GenericTooltip } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import { percentFormatter } from '../../data-access/percent-format';

/** Share of the final grade one area takes. */
export interface SplitPart {
  readonly key: string;
  readonly label: string;
  /** Percent of the final grade, 0 to 100. */
  readonly value: number;
  /** Colour of the part (`plan` palette); the position in the list when absent. */
  readonly tone?: number;
  /** A legend row that details the row above it (a member of a group). */
  readonly sub?: boolean;
}

/**
 * Summary of how the grade is split between the areas: one bar whose segments are as wide as the
 * share of each area, and a legend that names every share with its number, so nothing depends on
 * telling the segments apart by color. In the `interactive` mode every segment takes the focus and
 * shows its name and share in a tooltip, and each legend name is a button that goes to its row.
 */
@Component({
  selector: 'app-rubric-split-summary',
  imports: [GenericButtonStyle, GenericTooltip, TPipe],
  template: `
    <section
      class="split"
      [attr.data-palette]="palette()"
      [attr.aria-labelledby]="heading() ? 'rubric-split-title' : null"
      [attr.aria-label]="heading() ? null : ('rubricAuthoring.summary.barLabel' | t)"
    >
      @if (heading()) {
        <header class="split-head">
          <h3 id="rubric-split-title">{{ 'rubricAuthoring.summary.title' | t }}</h3>
          <span class="split-total">{{ 'rubricAuthoring.summary.total' | t }}</span>
        </header>
      }
      @if (interactive()) {
        <div
          class="split-bar"
          role="group"
          [attr.aria-label]="'rubricAuthoring.summary.barLabel' | t"
        >
          @for (part of parts(); track part.key; let index = $index) {
            @if (part.value > 0) {
              <generic-tooltip
                class="split-slot"
                position="top"
                [style.flex-grow]="part.value"
                [text]="segmentText(part)"
              >
                <span
                  class="split-segment split-segment-focusable"
                  tabindex="0"
                  role="img"
                  [attr.aria-label]="segmentText(part)"
                  [attr.data-tone]="part.tone ?? index"
                ></span>
              </generic-tooltip>
            }
          }
        </div>
      } @else {
        <div
          class="split-bar"
          role="img"
          [attr.aria-label]="'rubricAuthoring.summary.barLabel' | t"
        >
          @for (part of parts(); track part.key; let index = $index) {
            @if (part.value > 0) {
              <span
                class="split-segment"
                [style.flex-grow]="part.value"
                [attr.data-tone]="part.tone ?? index"
              ></span>
            }
          }
        </div>
      }
      <ul class="split-legend" [class.split-legend-list]="interactive()">
        @for (part of legendParts(); track part.key; let index = $index) {
          <li [class.split-legend-zero]="part.value === 0" [class.split-legend-sub]="part.sub">
            <span
              class="split-swatch"
              aria-hidden="true"
              [attr.data-tone]="part.tone ?? index"
            ></span>
            @if (interactive()) {
              <button
                genericButton
                variant="link"
                size="sm"
                type="button"
                class="split-pick"
                (click)="pick.emit(part.key)"
              >
                {{ part.label }}
              </button>
            } @else {
              {{ part.label }}
            }
            <strong>
              {{ 'rubricAuthoring.summary.percent' | t: { value: format()(part.value) } }}
            </strong>
          </li>
        }
      </ul>
    </section>
  `,
  styleUrl: './rubric-split-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RubricSplitSummaryComponent {
  private readonly i18n = inject(I18nPort);

  /** Every area with the share of the grade it takes. */
  readonly parts = input.required<readonly SplitPart[]>();
  /** Rows of the legend when they differ from the segments (a group and its members). */
  readonly legend = input<readonly SplitPart[] | null>(null);
  /** Focusable segments with a tooltip, and legend names that can be picked. */
  readonly interactive = input(false);
  /** Shows the title and the total above the bar. */
  readonly heading = input(true);
  /** `tints` of the primary colour, or the `plan` colours the grading plan rows use. */
  readonly palette = input<'tints' | 'plan'>('tints');
  /** A legend name was picked: the key of its part. */
  readonly pick = output<string>();

  protected readonly legendParts = computed(() => this.legend() ?? this.parts());
  protected readonly format = computed(() => percentFormatter(this.i18n.locale()));

  /** "Name · 40 %": what a segment says when it is hovered or focused. */
  protected segmentText(part: SplitPart): string {
    this.i18n.lang();
    return this.i18n.t('rubricAuthoring.summary.segment', {
      name: part.label,
      value: this.format()(part.value),
    });
  }
}
