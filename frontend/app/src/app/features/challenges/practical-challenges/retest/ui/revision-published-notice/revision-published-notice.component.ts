import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';

import { GenericButton, GenericButtonStyle, GenericCallout } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { generateUuidV4 } from '../../../../../../core/utils/secure-random-uuid';
import { RetestPlan } from '../../data-access/challenge-retest.models';
import { ChallengeRetestService } from '../../data-access/challenge-retest.service';

/**
 * Tells the professor, right after a new revision of a published practical challenge was published, how many
 * submitted attempts were graded with an older one and what the system will do about them, and offers to run the
 * retest at once. Asking for it authorizes the AI spend the plan shows, so there is nothing else to approve later.
 *
 * It reads the plan of the challenge when it opens. When the plan cannot be read (the feature is off, or the
 * professor has no access) it shows nothing and tells the parent it is done, so it never gets in the way of leaving.
 */
@Component({
  selector: 'tpi-revision-published-notice',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButton, GenericButtonStyle, GenericCallout, RouterLink, TPipe],
  template: `
    @if (plan(); as current) {
      <generic-callout
        [tone]="current.outdated > 0 ? 'warning' : 'success'"
        [title]="'challengeRetest.published.title' | t"
      >
        <p>{{ headline() }}</p>
        @if (current.outdated > 0) {
          <p>{{ sandboxText() }}</p>
          @if (current.mayNeedAi > 0) {
            <p>{{ aiText() }} {{ 'challengeRetest.published.authorizes' | t }}</p>
          }
        }
        @if (failed()) {
          <p role="alert">{{ 'challengeRetest.request.failed' | t }}</p>
        }
        <span action class="revision-notice__actions">
          @if (current.outdated > 0) {
            <generic-button variant="primary" [disabled]="requesting()" (click)="retest()">
              {{
                (requesting()
                  ? 'challengeRetest.published.requesting'
                  : 'challengeRetest.published.retestNow'
                ) | t
              }}
            </generic-button>
            <a
              genericButton
              variant="link"
              [routerLink]="['/challenges', 'practical', 'retest', challengeId()]"
              queryParamsHandling="preserve"
            >
              {{ 'challengeRetest.published.detail' | t }}
            </a>
          }
          <generic-button variant="ghost" [disabled]="requesting()" (click)="done.emit()">
            {{ 'challengeRetest.published.continue' | t }}
          </generic-button>
        </span>
      </generic-callout>
    }
  `,
  styles: `
    .revision-notice__actions {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--tpi-space-2, 0.5rem);
    }

    p {
      margin: 0 0 var(--tpi-space-1, 0.25rem);
    }
  `,
})
export class RevisionPublishedNoticeComponent implements OnInit {
  private readonly service = inject(ChallengeRetestService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private idempotencyKey: string | undefined;

  /** The practical challenge whose new revision was just published. */
  readonly challengeId = input.required<string>();

  /** The professor goes on, or there is nothing to tell. */
  readonly done = output<void>();

  /** What the retest would do, or null while it is read and when it cannot be read. */
  protected readonly plan = signal<RetestPlan | null>(null);
  protected readonly requesting = signal(false);
  protected readonly failed = signal(false);

  protected readonly headline = computed(() => {
    const current = this.plan();
    if (current === null) {
      return '';
    }
    this.i18n.lang();
    const key = current.outdated > 0 ? 'headline' : 'none';
    return this.i18n.t(`challengeRetest.published.${key}`, {
      revision: current.publishedRevision ?? 0,
      count: current.outdated,
    });
  });

  protected readonly sandboxText = computed(() => {
    this.i18n.lang();
    return this.i18n.t('challengeRetest.published.sandbox', {
      attempts: this.attemptsText(this.plan()?.sandboxOnly ?? 0),
    });
  });

  protected readonly aiText = computed(() => {
    this.i18n.lang();
    const calls = this.plan()?.maxAiCalls ?? 0;
    return this.i18n.t('challengeRetest.published.ai', {
      attempts: this.attemptsText(this.plan()?.mayNeedAi ?? 0),
      calls: this.i18n.t(`challengeRetest.published.calls${calls === 1 ? 'One' : ''}`, {
        count: calls,
      }),
    });
  });

  ngOnInit(): void {
    // error-toast-exempt: a notice; without a plan it says nothing and lets the professor go on.
    this.service
      .plan(this.challengeId())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: plan => {
          if (plan.publishedRevision === null) {
            this.done.emit();
            return;
          }
          this.plan.set(plan);
        },
        error: () => this.done.emit(),
      });
  }

  /** Asks for a batch with every outdated attempt, without a reason, and opens it on the retest screen. */
  protected retest(): void {
    if (this.requesting()) {
      return;
    }
    this.idempotencyKey ??= generateUuidV4();
    this.requesting.set(true);
    this.failed.set(false);
    this.service
      .request(this.challengeId(), {}, this.idempotencyKey)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: batch => {
          void this.router.navigate(['/challenges', 'practical', 'retest', this.challengeId()], {
            queryParams: { batch: batch.batchId },
            queryParamsHandling: 'merge',
          });
        },
        error: () => {
          this.requesting.set(false);
          this.failed.set(true);
        },
      });
  }

  private attemptsText(count: number): string {
    return this.i18n.t(`challengeRetest.published.attempts${count === 1 ? 'One' : ''}`, { count });
  }
}
