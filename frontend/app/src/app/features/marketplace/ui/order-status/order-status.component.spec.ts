import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { beforeEach, describe, expect, it } from 'vitest';

import { GenericBadge, GenericStatusIcon } from '@2026-p4-fe/ui';

import { provideFakeI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

import { OrderStatusEvent } from '../../data-access/order-status.models';
import { describeOrderStatus } from '../../data-access/order-status.text';
import { OrderStatusComponent } from './order-status.component';

const BASE_EVENT = {
  orderId: '42',
  courseId: 'COURSE_PROG4_2026',
  offerId: 1,
  createdAt: '2026-10-01T10:00:00',
} as const;

const PROCESSING: OrderStatusEvent = { ...BASE_EVENT, status: 'HOLD_GRANTED' };

const CONFIRMED: OrderStatusEvent = { ...BASE_EVENT, status: 'CONFIRMED' };

function failed(reason?: string, message?: string): OrderStatusEvent {
  return { ...BASE_EVENT, status: 'REJECTED_INSUFFICIENT_FUNDS', reason, message };
}

const GENERIC_FAILURE_DETAIL = 'No pudimos completar la compra. No se te cobró nada.';

describe('OrderStatusComponent', () => {
  let fixture: ComponentFixture<OrderStatusComponent>;
  let host: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [OrderStatusComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(OrderStatusComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  function show(event: OrderStatusEvent | null): void {
    fixture.componentRef.setInput('event', event);
    fixture.detectChanges();
  }

  function liveRegion(): HTMLElement | null {
    return host.querySelector<HTMLElement>('[aria-live="polite"]');
  }

  function text(): string {
    return host.textContent ?? '';
  }

  function statusIconTone(): string | undefined {
    const icon = fixture.debugElement.query(By.directive(GenericStatusIcon));
    return (icon?.componentInstance as GenericStatusIcon | undefined)?.tone();
  }

  function badgeTone(): string | undefined {
    const badge = fixture.debugElement.query(By.directive(GenericBadge));
    return (badge?.componentInstance as GenericBadge | undefined)?.tone();
  }

  function spinner(): Element | null {
    return host.querySelector('generic-spinner');
  }

  it('shows a processing purchase with a primary badge and a spinner, and no callout', () => {
    show(PROCESSING);

    expect(host.querySelector('generic-badge')?.textContent).toContain('En proceso');
    expect(host.querySelector('generic-callout')).toBeNull();
    // The badge is the visible message; the explanation stays for screen readers.
    expect(host.querySelector('.order-status-detail')).toBeNull();
    expect(liveRegion()?.textContent).toContain('Tu compra está en proceso…');
    expect(badgeTone()).toBe('primary');
    expect(statusIconTone()).toBe('info');
    expect(spinner()).not.toBeNull();
  });

  it('does not render the status visual or live text for a confirmed purchase', () => {
    show(CONFIRMED);

    expect(host.querySelector('.order-status-visual')).toBeNull();
    expect(host.querySelector('.visually-hidden')).toBeNull();
    expect(host.querySelector('generic-badge')).toBeNull();
    expect(host.querySelector('generic-callout')).toBeNull();
    expect(text().trim()).toBe('');
  });

  it('explains a rejection caused by insufficient funds', () => {
    show(failed('INSUFFICIENT_FUNDS'));

    expect(host.querySelector('generic-badge')?.textContent).toContain('Rechazada');
    expect(text()).toContain('La compra fue rechazada');
    expect(text()).toContain('No te alcanzan las monedas. No se te cobró nada.');
    expect(badgeTone()).toBe('danger');
    expect(statusIconTone()).toBe('danger');
    expect(spinner()).toBeNull();
  });

  it('explains a rejection where the item could not be delivered and the coins were released', () => {
    show(failed('ITEM_PROVISION_FAILED_FUNDS_RELEASED'));

    expect(text()).toContain('La compra fue rechazada');
    expect(text()).toContain('No se pudo entregar el ítem. Te devolvimos las monedas.');
    expect(statusIconTone()).toBe('danger');
  });

  it('shows a cancelled purchase when cancelled by the student', () => {
    show({ ...BASE_EVENT, status: 'CANCELLED', reason: 'CANCELLED_BY_STUDENT' });

    expect(host.querySelector('generic-badge')?.textContent).toContain('Cancelada');
    expect(text()).toContain('La compra fue cancelada');
    expect(text()).toContain('Cancelaste la compra. Las monedas reservadas vuelven a tu saldo.');
    expect(badgeTone()).toBe('danger');
    expect(statusIconTone()).toBe('danger');
    expect(spinner()).toBeNull();
  });

  it('shows a cancelled purchase when hold was not settled and coins were not deducted', () => {
    show({ ...BASE_EVENT, status: 'CANCELLED', reason: 'HOLD_NOT_SETTLED' });

    expect(host.querySelector('generic-badge')?.textContent).toContain('Cancelada');
    expect(text()).toContain('La compra fue cancelada');
    expect(text()).toContain('La compra no se completó y no se descontaron monedas.');
    expect(badgeTone()).toBe('danger');
    expect(statusIconTone()).toBe('danger');
    expect(spinner()).toBeNull();
  });

  it('shows a cancelled purchase when item provision failed and coins were refunded', () => {
    show({ ...BASE_EVENT, status: 'CANCELLED', reason: 'ITEM_PROVISION_FAILED' });

    expect(host.querySelector('generic-badge')?.textContent).toContain('Cancelada');
    expect(text()).toContain('La compra fue cancelada');
    expect(text()).toContain('No se pudo entregar el ítem. Te devolvimos las monedas.');
    expect(badgeTone()).toBe('danger');
    expect(statusIconTone()).toBe('danger');
    expect(spinner()).toBeNull();
  });

  it('shows a cancelled purchase with neutral explanation when reason is missing or unknown', () => {
    show({ ...BASE_EVENT, status: 'CANCELLED' });

    expect(host.querySelector('generic-badge')?.textContent).toContain('Cancelada');
    expect(text()).toContain('La compra fue cancelada');
    expect(text()).toContain('La compra no se pudo completar. Podés intentar de nuevo.');
    expect(text()).not.toContain('devolvimos');
    expect(text()).not.toContain('descontaron');

    show({ ...BASE_EVENT, status: 'CANCELLED', reason: 'UNKNOWN_REASON' });
    expect(text()).toContain('La compra no se pudo completar. Podés intentar de nuevo.');
  });

  it('shows an expired purchase with its own badge and explanation', () => {
    show({ ...BASE_EVENT, status: 'EXPIRED' });

    expect(host.querySelector('generic-badge')?.textContent).toContain('Expirada');
    expect(text()).toContain('La reserva expiró');
    expect(text()).toContain(
      'La reserva de monedas expiró. No se te cobró nada, intentá de nuevo.',
    );
    expect(badgeTone()).toBe('danger');
    expect(statusIconTone()).toBe('danger');
    expect(spinner()).toBeNull();
  });

  it('falls back to a generic explanation for an unknown reason without leaking backend codes', () => {
    show(failed('SOMETHING_NEW', 'PURCHASE_REJECTED_BY_BANK'));

    expect(text()).toContain('La compra fue rechazada');
    expect(text()).toContain(GENERIC_FAILURE_DETAIL);
    expect(text()).not.toContain('SOMETHING_NEW');
    expect(text()).not.toContain('PURCHASE_REJECTED_BY_BANK');
    expect(statusIconTone()).toBe('danger');
  });

  it('falls back to a generic explanation when the rejection has no reason', () => {
    show(failed(undefined, 'PURCHASE_REJECTED_BY_BANK'));

    expect(text()).toContain(GENERIC_FAILURE_DETAIL);
    expect(text()).not.toContain('PURCHASE_REJECTED_BY_BANK');
  });

  it('never shows the backend status code', () => {
    show(PROCESSING);
    expect(text()).not.toContain('HOLD_GRANTED');

    show(CONFIRMED);
    expect(text()).not.toContain('CONFIRMED');

    show(failed());
    expect(text()).not.toContain('REJECTED_INSUFFICIENT_FUNDS');
  });

  it('keeps an empty live region while there is no order status', () => {
    show(null);

    const region = liveRegion();
    expect(region).not.toBeNull();
    expect(region?.textContent?.trim()).toBe('');
    expect(host.querySelector('generic-callout')).toBeNull();
    expect(host.querySelector('generic-badge')).toBeNull();
  });

  describe('compact', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('compact', true);
    });

    function label(): HTMLElement | null {
      return host.querySelector<HTMLElement>('.compact-label');
    }

    it('shows the status word in its tone with a status icon and no callout or badge', () => {
      show(CONFIRMED);
      expect(label()?.textContent).toContain('Confirmada');
      expect(label()?.classList.contains('tone-success')).toBe(true);
      expect(label()?.querySelector('generic-status-icon')).not.toBeNull();
      expect(host.querySelector('generic-callout')).toBeNull();
      expect(host.querySelector('generic-badge')).toBeNull();
    });

    it('explains nothing for a confirmed purchase', () => {
      show(CONFIRMED);
      expect(host.querySelector('.compact-status p')).toBeNull();
    });

    it('explains a purchase still in progress or that did not go through, in its tone', () => {
      show(PROCESSING);
      expect(label()?.classList.contains('tone-info')).toBe(true);
      expect(host.querySelector('.compact-status p')?.textContent).toContain('en proceso');

      show(failed('INSUFFICIENT_FUNDS'));
      expect(label()?.classList.contains('tone-danger')).toBe(true);
      expect(host.querySelector('.compact-status p')?.textContent).toContain('No te alcanzan');
    });

    it('still announces the title and detail through the live region', () => {
      show(CONFIRMED);
      expect(liveRegion()?.querySelector('.visually-hidden')?.textContent).toContain(
        'Compra confirmada',
      );
    });
  });

  describe('accessibility', () => {
    it('announces status changes through the same atomic polite live region', () => {
      show(PROCESSING);
      const regionBefore = liveRegion();

      show(failed());
      const regionAfter = liveRegion();

      expect(regionBefore).not.toBeNull();
      expect(regionAfter).toBe(regionBefore);
      expect(regionAfter?.getAttribute('aria-atomic')).toBe('true');
      expect(regionAfter?.textContent).toContain('La compra fue rechazada');
      expect(regionAfter?.textContent).not.toContain('Compra en proceso');
    });

    it('keeps the live region from before the first status arrives', () => {
      const regionBefore = liveRegion();

      show(PROCESSING);

      expect(regionBefore).not.toBeNull();
      expect(liveRegion()).toBe(regionBefore);
      expect(regionBefore?.textContent).toContain('Compra en proceso');
    });

    it('hides the spinner status role from assistive technology', () => {
      show(PROCESSING);

      const spinnerStatus = host.querySelector('generic-spinner [role="status"]');
      const hiddenAncestor = spinnerStatus?.closest('[aria-hidden="true"]');

      expect(spinnerStatus).not.toBeNull();
      expect(hiddenAncestor).not.toBeNull();
      expect(host.contains(hiddenAncestor ?? null)).toBe(true);
    });

    it('announces the callout without repeating the badge label', () => {
      show(failed('INSUFFICIENT_FUNDS'));

      const region = liveRegion();
      const walker = document.createTreeWalker(region ?? host, NodeFilter.SHOW_TEXT);
      let announced = '';
      for (let node = walker.nextNode(); node; node = walker.nextNode()) {
        if (!node.parentElement?.closest('[aria-hidden="true"]')) {
          announced += node.textContent ?? '';
        }
      }

      expect(host.querySelector('generic-badge')?.closest('[aria-hidden="true"]')).not.toBeNull();
      expect(announced).not.toContain('Rechazada');
      expect(announced).toContain('La compra fue rechazada');
      expect(announced).toContain('No te alcanzan las monedas. No se te cobró nada.');
    });

    it('exposes exactly one live region to assistive technology', () => {
      show(PROCESSING);

      const exposedRegions = Array.from(
        host.querySelectorAll('[aria-live], [role="status"], [role="alert"], [role="log"]'),
      ).filter(element => element.closest('[aria-hidden="true"]') === null);

      expect(exposedRegions).toHaveLength(1);
      expect(exposedRegions[0]).toBe(liveRegion());
    });
  });
});

describe('describeOrderStatus', () => {
  it('uses the specific reason texts and ignores the backend message', () => {
    expect(describeOrderStatus(failed('INSUFFICIENT_FUNDS', 'RAW_MESSAGE'))!.detail).toBe(
      'No te alcanzan las monedas. No se te cobró nada.',
    );
    expect(describeOrderStatus(failed('ITEM_PROVISION_FAILED_FUNDS_RELEASED'))!.detail).toBe(
      'No se pudo entregar el ítem. Te devolvimos las monedas.',
    );
  });

  it('describes REJECTED and SETTLED_UNCREDITED as final, not busy', () => {
    const rejected = describeOrderStatus({ ...BASE_EVENT, status: 'REJECTED' })!;
    const uncredited = describeOrderStatus({ ...BASE_EVENT, status: 'SETTLED_UNCREDITED' })!;

    expect(rejected.busy).toBe(false);
    expect(rejected.badgeTone).toBe('danger');
    expect(rejected.calloutTone).toBe('danger');
    expect(uncredited.busy).toBe(false);
    expect(uncredited.badgeTone).toBe('danger');
    expect(uncredited.detail).not.toContain('No se te cobró nada');
  });

  it('marks every in-progress status as busy', () => {
    const inProgress = [
      'PROCESSING',
      'HOLD_REQUESTED',
      'HOLD_GRANTED',
      'ITEM_PROVISION_REQUESTED',
      'ITEM_PROVISIONED',
    ] as const;

    for (const status of inProgress) {
      expect(describeOrderStatus({ ...BASE_EVENT, status })!.busy).toBe(true);
    }
  });

  it('marks final failure statuses as not busy', () => {
    expect(describeOrderStatus(failed())!.busy).toBe(false);
  });

  it('returns null for confirmed status so no inline tracking card is shown', () => {
    expect(describeOrderStatus(CONFIRMED)).toBeNull();
  });

  it('describes CANCELLED with CANCELLED_BY_STUDENT with its dedicated view', () => {
    const byStudent = describeOrderStatus({
      ...BASE_EVENT,
      status: 'CANCELLED',
      reason: 'CANCELLED_BY_STUDENT',
    })!;
    expect(byStudent.label).toBe('Cancelada');
    expect(byStudent.title).toBe('La compra fue cancelada');
    expect(byStudent.detail).toBe(
      'Cancelaste la compra. Las monedas reservadas vuelven a tu saldo.',
    );
    expect(byStudent.badgeTone).toBe('danger');
    expect(byStudent.calloutTone).toBe('danger');
    expect(byStudent.busy).toBe(false);

    const byMessageOnly = describeOrderStatus({
      ...BASE_EVENT,
      status: 'CANCELLED',
      message: 'CANCELLED_BY_STUDENT',
    })!;
    expect(byMessageOnly.detail).toBe('La compra no se pudo completar. Podés intentar de nuevo.');
  });

  it('describes CANCELLED with HOLD_NOT_SETTLED indicating no coins were deducted', () => {
    const byReason = describeOrderStatus({
      ...BASE_EVENT,
      status: 'CANCELLED',
      reason: 'HOLD_NOT_SETTLED',
    })!;
    expect(byReason.label).toBe('Cancelada');
    expect(byReason.title).toBe('La compra fue cancelada');
    expect(byReason.detail).toBe('La compra no se completó y no se descontaron monedas.');
    expect(byReason.badgeTone).toBe('danger');
    expect(byReason.calloutTone).toBe('danger');
    expect(byReason.busy).toBe(false);

    const byMessage = describeOrderStatus({
      ...BASE_EVENT,
      status: 'CANCELLED',
      message:
        'El ítem ya está en tu inventario. No se pudo completar el cobro, por lo que no se descontaron monedas de tu saldo.',
    })!;
    expect(byMessage.detail).toBe('La compra no se completó y no se descontaron monedas.');
  });

  it('describes CANCELLED with ITEM_PROVISION_FAILED indicating coins were refunded', () => {
    const byReason = describeOrderStatus({
      ...BASE_EVENT,
      status: 'CANCELLED',
      reason: 'ITEM_PROVISION_FAILED',
    })!;
    expect(byReason.label).toBe('Cancelada');
    expect(byReason.title).toBe('La compra fue cancelada');
    expect(byReason.detail).toBe('No se pudo entregar el ítem. Te devolvimos las monedas.');

    const byReasonFundsReleased = describeOrderStatus({
      ...BASE_EVENT,
      status: 'CANCELLED',
      reason: 'ITEM_PROVISION_FAILED_FUNDS_RELEASED',
    })!;
    expect(byReasonFundsReleased.detail).toBe(
      'No se pudo entregar el ítem. Te devolvimos las monedas.',
    );

    const byMessage = describeOrderStatus({
      ...BASE_EVENT,
      status: 'CANCELLED',
      message: 'No se pudo acreditar el ítem en tu inventario; se te devolvieron las monedas.',
    })!;
    expect(byMessage.detail).toBe('No se pudo entregar el ítem. Te devolvimos las monedas.');
  });

  it('describes CANCELLED without recognized reason with a neutral explanation without promising a refund', () => {
    const defaultCancelled = describeOrderStatus({ ...BASE_EVENT, status: 'CANCELLED' })!;
    expect(defaultCancelled.label).toBe('Cancelada');
    expect(defaultCancelled.title).toBe('La compra fue cancelada');
    expect(defaultCancelled.detail).toBe(
      'La compra no se pudo completar. Podés intentar de nuevo.',
    );
    expect(defaultCancelled.detail).not.toContain('devolvimos');

    const unknownReason = describeOrderStatus({
      ...BASE_EVENT,
      status: 'CANCELLED',
      reason: 'UNKNOWN_CUSTOM_REASON',
    })!;
    expect(unknownReason.detail).toBe('La compra no se pudo completar. Podés intentar de nuevo.');
  });

  it('describes EXPIRED orders with their own specific explanation', () => {
    const expired = describeOrderStatus({ ...BASE_EVENT, status: 'EXPIRED' })!;
    expect(expired.label).toBe('Expirada');
    expect(expired.title).toBe('La reserva expiró');
    expect(expired.detail).toBe(
      'La reserva de monedas expiró. No se te cobró nada, intentá de nuevo.',
    );
    expect(expired.badgeTone).toBe('danger');
    expect(expired.calloutTone).toBe('danger');
    expect(expired.busy).toBe(false);
  });

  it('describes EXPIRED orders with outcome code MARKET_HOLD_EXPIRED from backend', () => {
    const expired = describeOrderStatus({
      ...BASE_EVENT,
      status: 'EXPIRED',
      reason: 'MARKET_HOLD_EXPIRED',
      message: 'La reserva de monedas expiró',
    })!;
    expect(expired.label).toBe('Expirada');
    expect(expired.title).toBe('La reserva expiró');
    expect(expired.detail).toBe(
      'La reserva de monedas expiró. No se te cobró nada, intentá de nuevo.',
    );
    expect(expired.busy).toBe(false);
  });

  it('does not fall back to inherited object keys for unknown reasons', () => {
    expect(describeOrderStatus(failed('toString'))!.detail).toBe(GENERIC_FAILURE_DETAIL);
    expect(describeOrderStatus(failed('__proto__'))!.detail).toBe(GENERIC_FAILURE_DETAIL);
  });
});

describe('additional backend terminal outcomes', () => {
  it('distinguishes charged but uncredited settlement from successful inventory delivery', () => {
    const view = describeOrderStatus({ ...BASE_EVENT, status: 'SETTLED_UNCREDITED' })!;
    expect(view.busy).toBe(false);
    expect(view.title).not.toBe('Compra confirmada');
    expect(view.detail).not.toContain('El ítem ya está en tu inventario');
  });
  it('treats the generic backend REJECTED status as terminal', () => {
    expect(describeOrderStatus({ ...BASE_EVENT, status: 'REJECTED' })!.busy).toBe(false);
  });
});

describe('OrderStatusComponent translated rendering', () => {
  it('uses the core i18n port for visible and live status text', async () => {
    await TestBed.configureTestingModule({
      imports: [OrderStatusComponent],
      providers: [
        provideFakeI18n({
          'marketplace.orderStatus.processingLabel': 'In progress',
          'marketplace.orderStatus.processingTitle': 'Order in progress!',
          'marketplace.orderStatus.processingDetail': 'Your purchase is in progress.',
        }),
      ],
    }).compileComponents();
    const fixture = TestBed.createComponent(OrderStatusComponent);
    fixture.componentRef.setInput('event', PROCESSING);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('Order in progress!');
    expect(host.querySelector('.visually-hidden')?.textContent).toContain(
      'Your purchase is in progress.',
    );
    expect(host.textContent).not.toContain('Compra en proceso');
  });
});
