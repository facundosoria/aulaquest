import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  model,
  OnInit,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { GenericCallout, GenericCheckbox } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n';
import { FunctionModelsService } from '../../data-access/function-models.service';
import {
  FunctionMode,
  FunctionPolicyImpact,
  LlmFunction,
} from '../../data-access/function-models.models';

/** The Moderator leaving the organization blocks the tutor and the agent: needs the checkbox. */
export function needsDependentsAcknowledge(fn: LlmFunction, mode: FunctionMode): boolean {
  return fn === 'MODERATOR' && mode !== 'ORGANIZATION';
}

/**
 * The impact of moving a function to a mode: how many courses, tutors/agents and teacher keys it
 * reaches. When the Moderator stops being served by the organization the tutor and the agent block
 * (fail closed), so the admin must acknowledge it. If the impact cannot be calculated it renders
 * without numbers and the change can still be confirmed.
 *
 * It is the one place that computes it: the impact dialog (drawer, bulk) and the review dialog of
 * the function screen both embed it, and read `canConfirm` to enable their confirm button.
 */
@Component({
  selector: 'app-function-policy-impact',
  imports: [GenericCallout, GenericCheckbox, TPipe],
  templateUrl: './function-policy-impact.component.html',
  styleUrl: './function-policy-impact.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FunctionPolicyImpactComponent implements OnInit {
  private readonly models = inject(FunctionModelsService);
  private readonly destroyRef = inject(DestroyRef);

  readonly function = input.required<LlmFunction>();
  readonly mode = input.required<FunctionMode>();
  readonly courseId = input<string>();
  readonly courseIds = input<readonly string[]>();
  /** The checkbox of the dependents, when the change needs it. */
  readonly acknowledged = model(false);

  readonly impact = signal<FunctionPolicyImpact | null>(null);
  readonly loading = signal(true);
  readonly failed = signal(false);

  readonly needsAcknowledge = computed(() =>
    needsDependentsAcknowledge(this.function(), this.mode()),
  );

  /** Whether the host may confirm: the impact is read and, if needed, acknowledged. */
  readonly canConfirm = computed(
    () => !this.loading() && (!this.needsAcknowledge() || this.acknowledged()),
  );

  protected readonly dependents = computed(() => this.impact()?.dependentFunctions ?? []);

  protected readonly nothingAffected = computed(() => {
    const impact = this.impact();
    return (
      !!impact &&
      impact.coursesAffected === 0 &&
      !impact.coursesWithoutTutor &&
      !impact.teacherKeysAffected &&
      !this.dependents().length
    );
  });

  ngOnInit(): void {
    const courseId = this.courseId();
    const courseIds = this.courseIds();
    (courseIds?.length
      ? this.models.bulkCoursePolicyImpact(this.function(), courseIds, this.mode())
      : courseId
        ? this.models.coursePolicyImpact(this.function(), courseId, this.mode())
        : this.models.policyImpact(this.function(), this.mode())
    )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: impact => {
          this.impact.set(impact);
          this.loading.set(false);
        },
        error: () => {
          this.failed.set(true);
          this.loading.set(false);
        },
      });
  }
}
