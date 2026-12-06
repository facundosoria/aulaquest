import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { TPipe } from '../../../../../core/i18n';

import { RubricArea } from '../../data-access/rubric-document.models';

/**
 * What an area of the rubric weighs, in the words of a professor: a one-line summary, three short
 * facts about how the system computes it and an example in its own block. It is the same text in
 * the editor of the legacy document and in the panel of the grading plan, so both screens explain
 * the same thing.
 *
 * It is plain body text on purpose: the explanation is read, not looked up in a hint, so it uses
 * the primary text color. The three points and the example exist to break the wall of text: a
 * paragraph of eight lines is not read. An area the language cannot weigh says so in the same
 * place instead of disappearing.
 */
@Component({
  selector: 'app-dimension-explanation',
  imports: [TPipe],
  template: `
    @if (applicable()) {
      <p class="lead">{{ 'rubricAuthoring.dimensionDetails.' + area() + '.lead' | t }}</p>
      <ul class="points">
        <li>{{ 'rubricAuthoring.dimensionDetails.' + area() + '.point1' | t }}</li>
        <li>{{ 'rubricAuthoring.dimensionDetails.' + area() + '.point2' | t }}</li>
        <li>{{ 'rubricAuthoring.dimensionDetails.' + area() + '.point3' | t }}</li>
      </ul>
      @if (showExample()) {
        <p class="example">
          <span class="example-label">
            {{ 'rubricAuthoring.dimensionDetails.labels.example' | t }}
          </span>
          {{ 'rubricAuthoring.dimensionDetails.' + area() + '.example' | t }}
        </p>
      }
    } @else {
      <p class="lead">{{ 'rubricAuthoring.notApplicable' | t }}</p>
    }
  `,
  styles: `
    :host {
      display: block;
    }

    .lead {
      margin: 0 0 var(--space-2, 0.5rem);
      color: var(--tpi-text);
      font-size: var(--fs-ui);
      font-weight: 600;
      line-height: 1.5;
    }

    .points {
      display: grid;
      gap: var(--space-1, 0.25rem);
      margin: 0 0 var(--space-3, 0.75rem);
      padding-left: 1.15rem;
      color: var(--tpi-text);
      font-size: var(--fs-small);
      line-height: 1.6;
    }

    .points li::marker {
      color: var(--tpi-primary);
    }

    /* The example is set apart so it reads as a case, not as more of the same explanation. */
    .example {
      margin: 0;
      padding: var(--space-2, 0.5rem) var(--space-3, 0.75rem);
      border-left: 3px solid var(--tpi-primary);
      border-radius: 0 var(--radius-control) var(--radius-control) 0;
      background: color-mix(in srgb, var(--tpi-primary) 8%, transparent);
      color: var(--tpi-text);
      font-size: var(--fs-small);
      line-height: 1.6;
    }

    .example-label {
      display: block;
      margin-bottom: 2px;
      font-size: var(--fs-micro);
      font-weight: 700;
      letter-spacing: 0.04em;
      text-transform: uppercase;
      color: var(--tpi-primary);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DimensionExplanationComponent {
  /** Area of the rubric being explained. */
  readonly area = input.required<RubricArea>();
  /** Whether the language of the challenge can weigh this area. */
  readonly applicable = input(true);
  /** Whether the plain-text example is shown; a screen that draws its own example turns it off. */
  readonly showExample = input(true);
}
