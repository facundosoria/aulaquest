import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { Subscription } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { TOrPipe, TPipe } from '../../../../core/i18n';
import { TeacherRulesService } from '../../data-access/teacher-rules-api';
import { teacherRuleProblem, TeacherRuleProblem } from '../../data-access/teacher-rules.problem';
import { shortId, TeacherRule, TeacherRuleList } from '../../data-access/teacher-rules.models';
import { GlossaryHintComponent } from '../glossary-hint/glossary-hint.component';

/**
 * "Reglas del docente" of a course: the rules the teacher approved for the evaluator (text,
 * criterion, state, origin and version), the way to take one out with a confirmation, and the
 * notice to calibrate again when a rule was approved and the calibration does not have it yet.
 */
@Component({
  selector: 'app-teacher-rules-panel',
  imports: [
    GlossaryHintComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericSkeleton,
    TOrPipe,
    TPipe,
  ],
  templateUrl: './teacher-rules-panel.component.html',
  styleUrl: './teacher-rules-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeacherRulesPanelComponent {
  private readonly service = inject(TeacherRulesService);
  /** The list read in flight; a newer read cancels it so an old answer cannot replace a newer one. */
  private listing: Subscription | null = null;

  readonly courseId = input.required<string>();
  /** Whether the person may take rules out; otherwise the list only informs. */
  readonly canWrite = input(false);
  readonly changed = output<void>();
  readonly dimensions = input<readonly { key: string; label: string | null }[]>([]);
  /** Changes when a rule was decided elsewhere on the page, to read the list again. */
  readonly refreshKey = input<unknown>(null);

  readonly loading = signal(true);
  readonly failure = signal<TeacherRuleProblem | null>(null);
  readonly list = signal<TeacherRuleList | null>(null);
  /** A rule asked to retire, waiting for the confirmation. */
  readonly retiring = signal<TeacherRule | null>(null);
  readonly busy = signal(false);
  readonly retireFailure = signal<TeacherRuleProblem | null>(null);

  readonly rules = computed(() => this.list()?.items ?? []);
  readonly confirmOpen = computed(() => this.retiring() !== null);

  constructor() {
    inject(DestroyRef).onDestroy(() => this.listing?.unsubscribe());
    effect(() => {
      this.refreshKey();
      this.load(this.courseId());
    });
  }

  retry(): void {
    this.load(this.courseId());
  }

  askRetire(rule: TeacherRule): void {
    this.retireFailure.set(null);
    this.retiring.set(rule);
  }

  cancelRetire(): void {
    if (!this.busy()) this.retiring.set(null);
  }

  confirmRetire(): void {
    const rule = this.retiring();
    if (!rule || this.busy()) return;
    this.busy.set(true);
    this.service.decide(this.courseId(), rule.id, { action: 'RETIRE' }).subscribe({
      next: answer => {
        this.busy.set(false);
        this.retiring.set(null);
        if (answer.recalibration_required) this.changed.emit();
        this.load(this.courseId());
      },
      error: (failure: unknown) => {
        this.busy.set(false);
        this.retiring.set(null);
        this.retireFailure.set(teacherRuleProblem(failure));
      },
    });
  }

  decideProposed(rule: TeacherRule, action: 'APPROVE' | 'REJECT'): void {
    if (this.busy()) return;
    this.busy.set(true);
    this.retireFailure.set(null);
    this.service
      .decide(this.courseId(), rule.id, {
        action,
        ...(action === 'APPROVE' && rule.conflicts?.length
          ? { retire_rule_ids: rule.conflicts.map(conflict => conflict.id) }
          : {}),
      })
      .subscribe({
        next: answer => {
          this.busy.set(false);
          if (answer.recalibration_required) this.changed.emit();
          this.load(this.courseId());
        },
        error: (failure: unknown) => {
          this.busy.set(false);
          this.retireFailure.set(teacherRuleProblem(failure));
        },
      });
  }

  dimensionName(rule: TeacherRule): string | null {
    if (!rule.dimension) return null;
    return this.dimensions().find(dimension => dimension.key === rule.dimension)?.label ?? null;
  }

  /** @param rule a rule @returns the first eight characters of the case it came from */
  origin(rule: TeacherRule): string {
    return shortId(rule.origin_attempt_id);
  }

  private load(courseId: string): void {
    this.loading.set(true);
    this.failure.set(null);
    this.listing?.unsubscribe();
    this.listing = this.service.list(courseId).subscribe({
      next: list => {
        this.list.set(list);
        this.loading.set(false);
      },
      error: (failure: unknown) => {
        this.failure.set(teacherRuleProblem(failure));
        this.loading.set(false);
      },
    });
  }
}
