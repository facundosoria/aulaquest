import { ChangeDetectionStrategy, Component } from '@angular/core';

import { TPipe } from '../../../../../../core/i18n';

/**
 * Draws how the three evaluator places work: one principal in use and two candidates; the person
 * who calibrates picks which candidate runs; one that passes and is activated becomes the
 * principal; never in the middle of a challenge. Pure drawing, with every word translated.
 */
@Component({
  selector: 'app-evaluator-slots-diagram',
  imports: [TPipe],
  templateUrl: './evaluator-slots-diagram.component.html',
  styleUrl: './evaluator-slots-diagram.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvaluatorSlotsDiagramComponent {}
