import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericAvatar, GenericBadge, GenericIcon, GenericItemIcon } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import {
  GoalContributorSummary,
  GoalMyContribution,
} from '../../data-access/course-goals-student.models';

const KEY = 'marketplace.goals.student.people';

/** One row of the list as it is drawn. */
interface ContributorRow {
  readonly key: string;
  readonly name: string;
  readonly amount: string;
  readonly isMe: boolean;
  readonly pending: boolean;
}

/**
 * "Aportantes" of a goal. Every classmate who contributed is listed with their name and
 * confirmed amount, the student's own row marked (DEC-048). The student's contribution still in
 * flight is not in that list yet, so it is added as their own row. While the list is not
 * available (loading or failed) only the student's own contribution is shown.
 */
@Component({
  selector: 'app-goal-contributors',
  imports: [GenericAvatar, GenericBadge, GenericIcon, GenericItemIcon, TPipe],
  template: `
    <section class="contributors" aria-labelledby="goal-contributors-title">
      <h3 id="goal-contributors-title" class="eyebrow">
        {{ 'marketplace.goals.student.people.title' | t }}
      </h3>

      <div class="banner">
        <generic-icon name="users" [size]="20" aria-hidden="true" />
        <strong>{{ countText() }}</strong>
        <span class="detail">{{ mineText() }}</span>
      </div>

      @if (rows().length > 0) {
        <ol class="list" [attr.aria-label]="'marketplace.goals.student.people.title' | t">
          @for (row of rows(); track row.key) {
            <li class="row" [class.is-me]="row.isMe">
              <generic-avatar
                aria-hidden="true"
                size="sm"
                [ring]="row.isMe ? 'primary' : 'none'"
                [name]="row.name"
              />
              <span class="name">
                {{ row.name }}
                @if (row.isMe) {
                  <generic-badge size="sm" tone="primary">
                    {{
                      (row.pending
                        ? 'marketplace.goals.student.people.yourPending'
                        : 'marketplace.goals.student.people.yourContribution'
                      ) | t
                    }}
                  </generic-badge>
                }
              </span>
              <span class="amount tpi-num">
                <generic-item-icon kind="coin" [size]="16" aria-hidden="true" />
                {{ row.amount }}
              </span>
            </li>
          }
        </ol>
      }
    </section>
  `,
  styleUrl: './goal-contributors.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GoalContributorsComponent {
  private readonly i18n = inject(I18nPort);

  /** How many students have contributed. */
  readonly count = input.required<number>();
  /** The student's own contribution. */
  readonly mine = input.required<GoalMyContribution>();
  /** Every contributor, oldest first; `null` while the list is loading or failed. */
  readonly contributors = input<readonly GoalContributorSummary[] | null>(null);

  /** Coins in flight take the confirmed ones' place until Accounting confirms them. */
  protected readonly pending = computed(() => this.mine().pendingAmount > 0);

  /** The own amount, formatted; `''` when the student has not contributed. */
  protected readonly mineAmount = computed(() => {
    const mine = this.mine();
    const amount = mine.pendingAmount > 0 ? mine.pendingAmount : mine.confirmedAmount;
    return amount > 0 ? formatCoinAmount(this.i18n, amount) : '';
  });

  /** The rows of the list: the classmates, and the student's own contribution. */
  protected readonly rows = computed<readonly ContributorRow[]>(() => {
    this.i18n.lang();
    const you = this.i18n.t(`${KEY}.you`);
    const list = this.contributors();
    const ownPending = this.pending() ? this.ownRow(you, true) : null;
    if (list == null) {
      const own = this.mineAmount() ? this.ownRow(you, this.pending()) : null;
      return own ? [own] : [];
    }
    const unknownName = this.i18n.t(`${KEY}.unknownName`);
    const rows = list.map((c, index) => ({
      key: `${index}-${c.contributedAt}`,
      name: c.isMe ? you : this.displayNameOf(c.displayName, unknownName),
      amount: formatCoinAmount(this.i18n, c.amount),
      isMe: c.isMe,
      // A confirmed row of the student is shown with what is in flight on top of it.
      pending: c.isMe && this.pending(),
    }));
    const listsMe = list.some(c => c.isMe);
    return ownPending && !listsMe ? [...rows, ownPending] : rows.map(r => this.withOwnAmount(r));
  });

  protected readonly countText = computed(() => {
    this.i18n.lang();
    const count = this.count();
    return this.i18n.t(
      `marketplace.goals.student.${count === 1 ? 'contributorsOne' : 'contributors'}`,
      {
        count,
      },
    );
  });

  protected readonly mineText = computed(() => {
    this.i18n.lang();
    const amount = this.mineAmount();
    if (!amount) return this.i18n.t(`${KEY}.noneYet`);
    return this.i18n.t(`${KEY}.${this.pending() ? 'bannerPending' : 'banner'}`, { amount });
  });

  private ownRow(you: string, pending: boolean): ContributorRow {
    return { key: 'me', name: you, amount: this.mineAmount(), isMe: true, pending };
  }

  /** The student's own row says what the banner says: the coins in flight while there are any. */
  private withOwnAmount(row: ContributorRow): ContributorRow {
    return row.isMe && row.pending ? { ...row, amount: this.mineAmount() } : row;
  }

  private displayNameOf(name: string | null | undefined, fallback: string): string {
    const trimmed = name?.trim();
    if (!trimmed) {
      return fallback;
    }
    return trimmed;
  }
}
