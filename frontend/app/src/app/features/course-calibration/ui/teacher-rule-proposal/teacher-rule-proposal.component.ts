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

import { GenericButton, GenericCallout, GenericSkeleton, GenericTextarea } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { TeacherRulesService } from '../../data-access/teacher-rules-api';
import { teacherRuleProblem, TeacherRuleProblem } from '../../data-access/teacher-rules.problem';
import {
  criterionProblem,
  RULE_MAX_LENGTH,
  TeacherRule,
  TeacherRuleDecisionRequest,
} from '../../data-access/teacher-rules.models';

/** What the teacher did with the proposed rule. */
export type TeacherRuleProposalResult = 'approved' | 'rejected';

/**
 * After the teacher confirmed or corrected a doubt, the rule the system proposes from that case:
 * approve it, edit it (checked as it is typed: length, no code) and approve, or reject it. When it
 * contradicts a rule in force, the teacher is asked which one rules. Nothing takes effect until the
 * teacher decides. The component asks for the proposal by itself and shows loading, error and the
 * proposal.
 */
@Component({
  selector: 'app-teacher-rule-proposal',
  imports: [GenericButton, GenericCallout, GenericSkeleton, GenericTextarea, TPipe],
  templateUrl: './teacher-rule-proposal.component.html',
  styleUrl: './teacher-rule-proposal.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeacherRuleProposalComponent {
  private readonly service = inject(TeacherRulesService);
  private readonly i18n = inject(I18nPort);

  readonly courseId = input.required<string>();
  readonly attemptId = input.required<string>();
  /** Emits when the teacher decided, so the page can read the rules again. */
  readonly decided = output<TeacherRuleProposalResult>();

  protected readonly maxLength = RULE_MAX_LENGTH;

  readonly loading = signal(true);
  readonly failure = signal<TeacherRuleProblem | null>(null);
  readonly rule = signal<TeacherRule | null>(null);
  readonly editing = signal(false);
  readonly text = signal('');
  readonly sending = signal(false);
  readonly decisionFailure = signal<TeacherRuleProblem | null>(null);
  readonly done = signal<TeacherRuleProposalResult | null>(null);
  /** Whether the approval asks to retire the rules in force, after a decision that needed it. */
  readonly recalibrate = signal(false);

  readonly conflicts = computed(() => this.rule()?.conflicts ?? []);

  /** The sentence that says what is wrong with the typed criterion; empty while it is fine. */
  readonly textError = computed(() => {
    const problem = this.editing() ? criterionProblem(this.text()) : null;
    return problem === null
      ? ''
      : this.i18n.t(`practicalReview.aiGradeReview.rule.errors.criterion.${problem}`, {
          max: RULE_MAX_LENGTH,
        });
  });
  readonly remaining = computed(() => RULE_MAX_LENGTH - this.text().trim().length);
  readonly canApprove = computed(
    () => !this.sending() && (!this.editing() || criterionProblem(this.text()) === null),
  );

  /** The proposal read in flight; a newer read cancels it so an old answer cannot replace a newer one. */
  private proposing: Subscription | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.proposing?.unsubscribe());
    effect(() => {
      this.load(this.courseId(), this.attemptId());
    });
  }

  /** Asks for the proposal again after a failure. */
  retry(): void {
    this.load(this.courseId(), this.attemptId());
  }

  startEditing(): void {
    this.text.set(this.rule()?.criterion ?? '');
    this.editing.set(true);
    this.decisionFailure.set(null);
  }

  cancelEditing(): void {
    if (!this.sending()) this.editing.set(false);
  }

  /** Approves the rule as proposed, or as edited. With a contradiction, `retireConflicts` says who rules. */
  approve(retireConflicts = false): void {
    const request: TeacherRuleDecisionRequest = {
      action: 'APPROVE',
      ...(this.editing() ? { criterion: this.text().trim() } : {}),
      ...(retireConflicts
        ? { retire_rule_ids: this.conflicts().map(conflict => conflict.id) }
        : {}),
    };
    this.decide(request, 'approved');
  }

  /** Turns the proposal down; with a contradiction it is the way to keep the rule in force. */
  reject(): void {
    this.decide({ action: 'REJECT' }, 'rejected');
  }

  private decide(request: TeacherRuleDecisionRequest, result: TeacherRuleProposalResult): void {
    const rule = this.rule();
    if (!rule || this.sending()) return;
    if (request.action === 'APPROVE' && !this.canApprove()) return;
    this.sending.set(true);
    this.decisionFailure.set(null);
    this.service.decide(this.courseId(), rule.id, request).subscribe({
      next: answer => {
        this.sending.set(false);
        this.editing.set(false);
        this.recalibrate.set(answer.recalibration_required);
        this.done.set(result);
        this.decided.emit(result);
      },
      error: (failure: unknown) => {
        this.sending.set(false);
        this.decisionFailure.set(teacherRuleProblem(failure));
      },
    });
  }

  private load(courseId: string, attemptId: string): void {
    this.loading.set(true);
    this.failure.set(null);
    this.rule.set(null);
    this.done.set(null);
    this.editing.set(false);
    this.decisionFailure.set(null);
    this.proposing?.unsubscribe();
    this.proposing = this.service.propose(courseId, attemptId).subscribe({
      next: rule => {
        this.rule.set(rule);
        this.loading.set(false);
      },
      error: (failure: unknown) => {
        this.failure.set(teacherRuleProblem(failure));
        this.loading.set(false);
      },
    });
  }
}
