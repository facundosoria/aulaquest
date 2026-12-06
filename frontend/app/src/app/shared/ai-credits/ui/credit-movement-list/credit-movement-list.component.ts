import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';

import { GenericListItem, type GenericIconName } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort } from '../../../../core/i18n';
import { formatCreditDecimal } from '../../data-access/ai-credit-format';
import type { CreditAmount } from '../../data-access/ai-credit.models';
import {
  type CreditMovementAudience,
  type CreditMovementLike,
  creditMovementLabel,
} from '../../data-access/credit-movement-label';

/** A movement of the student or teacher history, with the fields the list shows. */
export interface CreditMovementEntry extends CreditMovementLike {
  readonly id: string;
  readonly occurredAt: string;
  readonly postedDelta: CreditAmount | null;
}

interface MovementRow {
  readonly id: string;
  readonly title: string;
  readonly icon: GenericIconName;
  readonly time: string;
  readonly occurredAt: string;
  readonly amount: string;
  /** "Entrada" or "Salida", read before the amount by screen readers. */
  readonly directionLabel: string;
  readonly up: boolean;
}

/**
 * The credit movements of one student, simple: one day heading, then each movement with its plain
 * name (by source or AI feature), its time and its amount with sign. No reservations, quality or
 * technical states. The host pages and filters; this only draws the page it is given, in the order
 * the service sent it.
 */
@Component({
  selector: 'app-credit-movement-list',
  imports: [GenericListItem],
  templateUrl: './credit-movement-list.component.html',
  styleUrl: './credit-movement-list.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CreditMovementListComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  readonly movements = input.required<readonly CreditMovementEntry[]>();
  /** The student reads "Te asignó el docente"; a teacher, "Asignación del docente". */
  readonly audience = input<CreditMovementAudience>('student');
  /** Heading level of each day, under the section title of the host. */
  readonly dayLevel = input<3 | 4>(3);

  private readonly now = signal(new Date());
  private readonly groupedDays = computed(() => {
    this.i18n.lang();
    const days = new Map<string, MovementRow[]>();
    for (const movement of this.movements()) {
      const key = this.format.dayKey(movement.occurredAt);
      const row = this.row(movement);
      const items = days.get(key);
      if (items) items.push(row);
      else days.set(key, [row]);
    }
    return [...days];
  });

  readonly days = computed(() => {
    this.i18n.lang();
    const { today, yesterday } = this.format.todayAndYesterdayKeys(this.now());
    return this.groupedDays().map(([key, items]) => ({
      key,
      items,
      label:
        key === today
          ? this.i18n.t('aiCredits.movements.today')
          : key === yesterday
            ? this.i18n.t('aiCredits.movements.yesterday')
            : this.format.date(items[0].occurredAt),
    }));
  });

  readonly unit = computed(() => {
    this.i18n.lang();
    return this.i18n.t('aiCredits.movements.unit');
  });

  constructor() {
    const timer = setInterval(() => this.now.set(new Date()), 60_000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  private row(movement: CreditMovementEntry): MovementRow {
    const label = creditMovementLabel(movement, this.audience());
    const locale = this.i18n.locale();
    return {
      id: movement.id,
      title: this.i18n.t(label.key),
      icon: label.icon,
      time: this.format.time(movement.occurredAt),
      occurredAt: movement.occurredAt,
      amount: movement.postedDelta
        ? formatCreditDecimal(movement.postedDelta.credits, locale, movement.direction)
        : this.i18n.t('aiCredits.unknown'),
      directionLabel: this.i18n.t('aiCredits.direction.' + movement.direction),
      up: movement.direction === 'CREDIT' && !!movement.postedDelta,
    };
  }
}
