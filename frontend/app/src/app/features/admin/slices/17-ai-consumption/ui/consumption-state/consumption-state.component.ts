import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericButton, GenericEmptyState, GenericSkeleton } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';

import {
  ConsumptionErrorText,
  ConsumptionProblem,
  describeConsumptionError,
} from '../../data-access/consumption-error';
import { formatUsd } from '../../data-access/decimal-usd';

/** First status of a server failure: from here on a retry may work. */
const FIRST_SERVER_ERROR = 500;

const MS_PER_SECOND = 1000;

/**
 * Loading, error and empty states of an AI consumption screen. When none applies it shows the
 * projected content, so a screen wraps its data in it:
 *
 * ```html
 * <app-consumption-state [loading]="summary.isLoading()" [problem]="problem()" [empty]="isEmpty()"
 *   emptyTitleKey="..." emptyDescriptionKey="..." (retry)="summary.reload()">
 *   ...the data...
 *   <a stateAction routerLink="/admin/ai-consumption/domains">Volver a Dominios</a>
 * </app-consumption-state>
 * ```
 *
 * The error names what the service reported (the lowest amount accepted, the amount available or
 * the refused parameter) and titles a denied access apart from a load that failed. Content marked
 * `stateAction` is the way out the screen offers next to the retry (back to a list, clear filters).
 *
 * The error offers a retry only when it may work: no answer at all or a server failure (the `503`
 * of the contract). When the service says how long to wait (`retry_after`), the retry stays
 * disabled for that time, so the admin is not offered a request that would fail again. There is no
 * error-state component in the UI kit, so the error reuses `GenericEmptyState`, as `AGENTS.md` asks.
 */
@Component({
  selector: 'app-consumption-state',
  standalone: true,
  imports: [GenericButton, GenericEmptyState, GenericSkeleton, TPipe],
  template: `
    @if (loading()) {
      <div class="state" role="status" aria-busy="true">
        <span class="tpi-sr-only">{{ 'admin.aiConsumption.state.loading' | t }}</span>
        <generic-skeleton variant="text" [lines]="3" aria-hidden="true" />
      </div>
    } @else if (problem(); as failure) {
      <div class="state" role="alert">
        <generic-empty-state
          [title]="errorText().titleKey | t"
          [description]="errorText().messageKey | t: errorText().params"
        >
          <div action class="actions">
            @if (canRetry()) {
              @if (retryLocked()) {
                <p>
                  {{
                    'admin.aiConsumption.state.retryAfter'
                      | t: { seconds: failure.retryAfterSeconds ?? 0 }
                  }}
                </p>
              }
              <generic-button
                variant="secondary"
                size="sm"
                [disabled]="retryLocked()"
                (click)="retry.emit()"
              >
                {{ 'admin.aiConsumption.state.retry' | t }}
              </generic-button>
            }
            <ng-content select="[stateAction]" />
          </div>
        </generic-empty-state>
      </div>
    } @else if (empty()) {
      <div class="state">
        <generic-empty-state
          [title]="emptyTitleKey() | t"
          [description]="emptyDescriptionKey() | t"
        />
      </div>
    } @else {
      <ng-content />
    }
  `,
  styleUrl: './consumption-state.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ConsumptionStateComponent {
  /** Whether the data is still loading. */
  readonly loading = input(false);

  /** Failure of the last request; null while there is none. */
  readonly problem = input<ConsumptionProblem | null>(null);

  /** Whether the answer has nothing to show. */
  readonly empty = input(false);

  /** Translation key of the title of the empty state. */
  readonly emptyTitleKey = input('admin.aiConsumption.state.emptyTitle');

  /** Translation key of the description of the empty state. */
  readonly emptyDescriptionKey = input('admin.aiConsumption.state.emptyDescription');

  /** The admin asked to retry the failed request. */
  readonly retry = output<void>();

  private readonly i18n = inject(I18nPort);

  /** Title, message and named values of the current failure. */
  protected readonly errorText = computed<ConsumptionErrorText>(() => {
    const failure = this.problem();
    const locale = this.i18n.locale();
    return failure
      ? describeConsumptionError(failure, amount => formatUsd(amount, locale))
      : { titleKey: '', messageKey: '', params: {} };
  });

  /** True while the time the service asked to wait before a retry has not passed. */
  protected readonly retryLocked = signal(false);

  constructor() {
    effect(onCleanup => {
      const seconds = this.problem()?.retryAfterSeconds ?? 0;
      this.retryLocked.set(seconds > 0);
      if (seconds > 0) {
        const timer = setTimeout(() => this.retryLocked.set(false), seconds * MS_PER_SECOND);
        onCleanup(() => clearTimeout(timer));
      }
    });
  }

  /** Whether a retry may work: no answer at all, or a server failure. */
  protected readonly canRetry = computed(() => {
    const status = this.problem()?.status;
    return status === 0 || (status !== undefined && status >= FIRST_SERVER_ERROR);
  });
}
