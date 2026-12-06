import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericSectionCard,
} from '@2026-p4-fe/ui';

import { AppDateTimePipe } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import type { CreditAmount } from '../../data-access/ai-credit.models';
import { formatCreditDecimal } from '../../data-access/ai-credit-format';
import type { StudentCreditPosition } from '../../data-access/credit-economy-v2.models';
import {
  creditEconomyAccess,
  creditEconomyLabelKey,
  creditEconomyRetryable,
  creditProvenanceGroups,
  creditPurchaseState,
  studentCreditView,
  type CreditPurchaseState,
} from '../../data-access/credit-economy-presentation';
import { CreditAmountComponent } from '../credit-amount/credit-amount.component';

type BadgeTone = 'success' | 'gold' | 'neutral';

const PURCHASE_TONES: Record<CreditPurchaseState, BadgeTone> = {
  DELIVERED: 'success',
  WITHDRAWN: 'gold',
  CLOSED: 'neutral',
  UNKNOWN: 'neutral',
};

/**
 * Whether a failed V2 student read is worth reading again: only a failure that may pass. V2 off,
 * a cohort without economy, a denial or a lost session would not change by polling.
 */
export function canRefreshCreditEconomy(error: unknown): boolean {
  return !error || creditEconomyRetryable(error);
}

/** One delivered market purchase as the service sent it; nothing is recomputed. */
export interface StudentPurchaseRow {
  readonly orderId: string;
  readonly stateKey: string;
  readonly tone: BadgeTone;
  readonly delivered: string;
  readonly withdrawn: string;
  readonly remaining: string;
}

/**
 * The credit economy V2 of one student: spendable and accounting balances, their breakdown by
 * funding origin and acquisition, and delivered market purchases. It is shown only in MANAGED;
 * in TRACKING, with an unknown mode or while loading it renders nothing, so the V1 screen keeps
 * its meaning. A failed read never hides the V1 screen: it is told in a compact notice.
 */
@Component({
  selector: 'app-student-credit-economy',
  imports: [
    RouterLink,
    TPipe,
    AppDateTimePipe,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericSectionCard,
    CreditAmountComponent,
  ],
  templateUrl: './student-credit-economy.component.html',
  styleUrl: './student-credit-economy.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StudentCreditEconomyComponent {
  private readonly i18n = inject(I18nPort);

  readonly position = input<StudentCreditPosition | undefined>();
  readonly error = input<unknown>();
  /** Market destination of the purchases, only for the student; the teacher view has no link. */
  readonly marketLink = input<readonly string[] | null>(null);
  readonly description = input.required<string>();
  readonly retry = output<void>();

  readonly view = computed(() => studentCreditView(this.position()));
  readonly managed = computed(() => {
    const view = this.view();
    return view.view === 'MANAGED' ? view : null;
  });
  readonly groups = computed(() => creditProvenanceGroups(this.position()?.breakdown));
  readonly purchases = computed<StudentPurchaseRow[]>(() =>
    (this.position()?.purchases ?? []).map(purchase => {
      const state = creditPurchaseState(purchase);
      return {
        orderId: purchase.orderId,
        stateKey: `aiCredits.economy.student.purchaseState.${state}`,
        tone: PURCHASE_TONES[state],
        delivered: purchase.delivered,
        withdrawn: purchase.withdrawn,
        remaining: purchase.remaining,
      };
    }),
  );
  readonly reasonKey = computed(() => {
    const reason = this.managed()?.restrictionReason;
    return reason ? creditEconomyLabelKey('reason', reason) : null;
  });
  /**
   * V2 off or a course without a V2 economy shows nothing: the V1 screen keeps its meaning without
   * a permanent notice. A denial or a lost session is said, without a retry that would not help;
   * any other failure may pass, so it offers one.
   */
  readonly failure = computed<'failed' | 'forbidden' | 'unauthenticated' | null>(() => {
    const access = creditEconomyAccess(this.error());
    return access === 'failed' || access === 'forbidden' || access === 'unauthenticated'
      ? access
      : null;
  });

  amount(value: string | null): CreditAmount | null {
    return value === null ? null : { credits: value, exactCredits: value };
  }

  credits(value: string): string {
    return formatCreditDecimal(value, this.i18n.locale());
  }
}
