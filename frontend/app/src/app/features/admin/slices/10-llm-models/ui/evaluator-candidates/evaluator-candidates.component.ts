import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericConfirmModal,
  GenericDisclosure,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n';
import { FunctionModelsService } from '../../data-access/function-models.service';
import {
  EvaluatorSlot,
  MAX_EVALUATOR_PLACES,
  placesTaken,
} from '../../data-access/evaluator-slots';
import { EvaluatorSlotsDiagramComponent } from '../evaluator-slots-diagram/evaluator-slots-diagram.component';

/**
 * "Candidatos (N de 3)": the evaluator in use and the candidates that wait for a calibration, each
 * with its state. A candidate can be discarded (after a confirmation); the evaluator in use never
 * can. The teacher sees the same rows without any action.
 */
@Component({
  selector: 'app-evaluator-candidates',
  imports: [
    EvaluatorSlotsDiagramComponent,
    GenericBadge,
    GenericButton,
    GenericConfirmModal,
    GenericDisclosure,
    TPipe,
  ],
  templateUrl: './evaluator-candidates.component.html',
  styleUrl: './evaluator-candidates.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvaluatorCandidatesComponent {
  /** The rows: the principal first, then the candidates. */
  readonly slots = input.required<readonly EvaluatorSlot[]>();
  /** The teacher's view: no "Descartar", and a note that the administrator changes them. */
  readonly readOnly = input(false);
  /** A change is running: the buttons wait. */
  readonly busy = input(false);
  /** The administrator confirmed to discard this candidate. */
  readonly discard = output<string>();

  readonly taken = computed(() => placesTaken(this.slots()));
  /** Empty places, drawn as free rows so the "N de 3" can be seen. */
  readonly free = computed(() =>
    Array.from({ length: Math.max(0, MAX_EVALUATOR_PLACES - this.taken()) }),
  );
  private readonly models = inject(FunctionModelsService);
  /** Courses with an active calibration on each candidate; a model without an answer is absent. */
  readonly courses = signal<Readonly<Record<string, number>>>({});
  private readonly asked = new Set<string>();
  readonly confirming = signal(false);
  readonly target = signal<EvaluatorSlot | null>(null);

  constructor() {
    // Only the administrator sees the count; a candidate is asked once, a failure leaves it out.
    effect(() => {
      const slots = this.slots();
      if (this.readOnly()) return;
      untracked(() => {
        for (const item of slots) {
          if (item.role !== 'candidate' || this.asked.has(item.id)) continue;
          this.asked.add(item.id);
          // error-toast-exempt: el conteo de cursos es secundario; si falla, se muestra solo «Candidato para la organización».
          this.models.calibratedCourses(item.id).subscribe({
            next: count => this.courses.update(current => ({ ...current, [item.id]: count })),
            error: () => this.asked.delete(item.id),
          });
        }
      });
    });
  }

  protected ask(slot: EvaluatorSlot): void {
    this.target.set(slot);
    this.confirming.set(true);
  }

  protected confirmed(): void {
    const slot = this.target();
    this.target.set(null);
    if (slot) {
      this.discard.emit(slot.id);
    }
  }

  protected cancelled(): void {
    this.target.set(null);
  }
}
