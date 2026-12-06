import { GenericStatusTone, Tone } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../core/i18n';
import { OrderStatusEvent, isAwaitingAiCredits, isFinalOrderStatus } from './order-status.models';

/** Student-facing description of an order status, ready to render. */
export interface OrderStatusView {
  /** Kit tone of the status badge. */
  readonly badgeTone: Extract<Tone, 'primary' | 'success' | 'danger'>;
  /** Kit tone of the callout. */
  readonly calloutTone: Extract<GenericStatusTone, 'info' | 'success' | 'danger'>;
  /** Short badge text. */
  readonly label: string;
  /** Callout title. */
  readonly title: string;
  /** Plain-language explanation of what happened with the purchase. */
  readonly detail: string;
  /** True while the order is still being processed. */
  readonly busy: boolean;
}

/** Market only debits coins on confirmation, so no failed order was ever charged. */
const GENERIC_FAILURE_DETAIL = 'No pudimos completar la compra. No se te cobró nada.';

const PROCESSING_VIEW: OrderStatusView = {
  badgeTone: 'primary',
  calloutTone: 'info',
  label: 'En proceso',
  title: 'Compra en proceso',
  detail: 'Tu compra está en proceso…',
  busy: true,
};

/** Rejected, cancelled and expired orders all end without the purchase being completed. */
const REJECTED_VIEW: OrderStatusView = {
  badgeTone: 'danger',
  calloutTone: 'danger',
  label: 'Rechazada',
  title: 'La compra fue rechazada',
  detail: GENERIC_FAILURE_DETAIL,
  busy: false,
};

const EXPIRED_VIEW: OrderStatusView = {
  badgeTone: 'danger',
  calloutTone: 'danger',
  label: 'Expirada',
  title: 'La reserva expiró',
  detail: 'La reserva de monedas expiró. No se te cobró nada, intentá de nuevo.',
  busy: false,
};

const CANCELLED_BY_STUDENT_VIEW: OrderStatusView = {
  badgeTone: 'danger',
  calloutTone: 'danger',
  label: 'Cancelada',
  title: 'La compra fue cancelada',
  detail: 'Cancelaste la compra. Las monedas reservadas vuelven a tu saldo.',
  busy: false,
};

const CANCELLED_HOLD_NOT_SETTLED_VIEW: OrderStatusView = {
  badgeTone: 'danger',
  calloutTone: 'danger',
  label: 'Cancelada',
  title: 'La compra fue cancelada',
  detail: 'La compra no se completó y no se descontaron monedas.',
  busy: false,
};

const CANCELLED_PROVISION_FAILED_VIEW: OrderStatusView = {
  badgeTone: 'danger',
  calloutTone: 'danger',
  label: 'Cancelada',
  title: 'La compra fue cancelada',
  detail: 'No se pudo entregar el ítem. Te devolvimos las monedas.',
  busy: false,
};

const CANCELLED_GENERIC_VIEW: OrderStatusView = {
  badgeTone: 'danger',
  calloutTone: 'danger',
  label: 'Cancelada',
  title: 'La compra fue cancelada',
  detail: 'La compra no se pudo completar. Podés intentar de nuevo.',
  busy: false,
};

/** Coins were debited but the item was not credited, so the "nothing charged" copy would be false. */
const SETTLED_UNCREDITED_VIEW: OrderStatusView = {
  badgeTone: 'danger',
  calloutTone: 'danger',
  label: 'Cobrada sin ítem',
  title: 'No pudimos entregarte el ítem',
  detail:
    'Se descontaron las monedas pero el ítem no se pudo acreditar. Contactá a un docente. No vuelvas a comprar el mismo ítem.',
  busy: false,
};

/** Texts of the AI credits views are dictionary keys already (no Spanish source string). */
const AI_KEY = 'marketplace.orderStatus.aiCredits';

/** Coins charged; LLM is adding the credits in the background (B8). */
const AI_CREDITS_DELIVERING_VIEW: OrderStatusView = {
  badgeTone: 'primary',
  calloutTone: 'info',
  label: `${AI_KEY}.deliveringLabel`,
  title: `${AI_KEY}.deliveringTitle`,
  detail: `${AI_KEY}.deliveringDetail`,
  busy: true,
};

/**
 * Coins charged and Mercado gave up delivering the credits. The refund needs LLM to close the order
 * first (tpi-llm#434), so the copy promises a review, never an automatic refund.
 */
const AI_CREDITS_FAILED_VIEW: OrderStatusView = {
  badgeTone: 'danger',
  calloutTone: 'danger',
  label: `${AI_KEY}.failedLabel`,
  title: `${AI_KEY}.failedTitle`,
  detail: `${AI_KEY}.failedDetail`,
  busy: false,
};

const STATUS_TEXT_KEYS: Record<string, string> = {
  'En proceso': 'marketplace.orderStatus.processingLabel',
  'Compra en proceso': 'marketplace.orderStatus.processingTitle',
  'Tu compra está en proceso…': 'marketplace.orderStatus.processingDetail',
  Rechazada: 'marketplace.orderStatus.rejectedLabel',
  'La compra fue rechazada': 'marketplace.orderStatus.rejectedTitle',
  'No pudimos completar la compra. No se te cobró nada.': 'marketplace.orderStatus.genericFailure',
  Expirada: 'marketplace.orderStatus.expiredLabel',
  'La reserva expiró': 'marketplace.orderStatus.expiredTitle',
  'La reserva de monedas expiró. No se te cobró nada, intentá de nuevo.':
    'marketplace.orderStatus.expiredDetail',
  Cancelada: 'marketplace.orderStatus.cancelledLabel',
  'La compra fue cancelada': 'marketplace.orderStatus.cancelledTitle',
  'Cancelaste la compra. Las monedas reservadas vuelven a tu saldo.':
    'marketplace.orderStatus.cancelledByStudentDetail',
  'La compra no se completó y no se descontaron monedas.': 'marketplace.orderStatus.notCharged',
  'No se pudo entregar el ítem. Te devolvimos las monedas.': 'marketplace.orderStatus.refunded',
  'La compra no se pudo completar. Podés intentar de nuevo.':
    'marketplace.orderStatus.cancelledDetail',
  'Cobrada sin ítem': 'marketplace.orderStatus.uncreditedLabel',
  'No pudimos entregarte el ítem': 'marketplace.orderStatus.uncreditedTitle',
  'Se descontaron las monedas pero el ítem no se pudo acreditar. Contactá a un docente. No vuelvas a comprar el mismo ítem.':
    'marketplace.orderStatus.uncreditedDetail',
  'No te alcanzan las monedas. No se te cobró nada.': 'marketplace.orderStatus.insufficient',
};

const FAILURE_DETAILS: Record<string, string> = {
  INSUFFICIENT_FUNDS: 'No te alcanzan las monedas. No se te cobró nada.',
  ITEM_PROVISION_FAILED: 'No se pudo entregar el ítem. Te devolvimos las monedas.',
  ITEM_PROVISION_FAILED_FUNDS_RELEASED: 'No se pudo entregar el ítem. Te devolvimos las monedas.',
  HOLD_NOT_SETTLED: 'La compra no se completó y no se descontaron monedas.',
  AI_CREDITS_UNAVAILABLE: `${AI_KEY}.unavailableDetail`,
};

function failureDetail(reason: string | undefined): string {
  return reason !== undefined && Object.hasOwn(FAILURE_DETAILS, reason)
    ? FAILURE_DETAILS[reason]
    : GENERIC_FAILURE_DETAIL;
}

/**
 * Translates an order status event into student-facing texts.
 *
 * The texts are written for students: the backend `message` and the raw `reason`
 * code are never shown, and unknown reasons fall back to a generic explanation.
 * The texts are Spanish source strings; `translateOrderStatus` returns them in the
 * active language.
 */
export function describeOrderStatus(event: OrderStatusEvent): OrderStatusView | null {
  if (isAwaitingAiCredits(event)) {
    return AI_CREDITS_DELIVERING_VIEW;
  }
  if (
    event.status === 'CONFIRMED' &&
    event.awaitsAiCredits &&
    event.aiCreditsDelivery === 'FAILED'
  ) {
    return AI_CREDITS_FAILED_VIEW;
  }
  if (event.status === 'CONFIRMED') {
    return null;
  }
  if (event.status === 'SETTLED_UNCREDITED') {
    return SETTLED_UNCREDITED_VIEW;
  }
  if (!isFinalOrderStatus(event.status)) {
    return PROCESSING_VIEW;
  }
  if (event.status === 'EXPIRED') {
    return EXPIRED_VIEW;
  }
  if (event.status === 'CANCELLED') {
    if (event.reason === 'CANCELLED_BY_STUDENT') {
      return CANCELLED_BY_STUDENT_VIEW;
    }

    const isHoldNotSettled =
      event.reason === 'HOLD_NOT_SETTLED' ||
      (event.message != null &&
        (event.message.includes('no se descontaron monedas') ||
          event.message.includes('HOLD_NOT_SETTLED')));
    if (isHoldNotSettled) {
      return CANCELLED_HOLD_NOT_SETTLED_VIEW;
    }

    const isProvisionFailed =
      event.reason === 'ITEM_PROVISION_FAILED' ||
      event.reason === 'ITEM_PROVISION_FAILED_FUNDS_RELEASED' ||
      (event.message != null &&
        (event.message.includes('devolvieron las monedas') ||
          event.message.includes('ITEM_PROVISION_FAILED')));
    if (isProvisionFailed) {
      return CANCELLED_PROVISION_FAILED_VIEW;
    }

    return CANCELLED_GENERIC_VIEW;
  }
  return { ...REJECTED_VIEW, detail: failureDetail(event.reason) };
}

/**
 * Student-facing texts of an order status in the active language, for the order status
 * banner (`app-order-status`).
 * @param i18n translation port, read in the active language
 * @param event the order status event
 * @param includeConfirmed whether the purchase history also needs the successful status
 * @returns the translated view, or null if the status is not shown
 */
export function translateOrderStatus(
  i18n: I18nPort,
  event: OrderStatusEvent,
  includeConfirmed = false,
): OrderStatusView | null {
  if (includeConfirmed && event.status === 'CONFIRMED' && !describeOrderStatus(event)) {
    return {
      badgeTone: 'success',
      calloutTone: 'success',
      label: i18n.t('marketplace.orderStatus.confirmedLabel'),
      title: i18n.t('marketplace.orderStatus.confirmedTitle'),
      detail: i18n.t(
        event.awaitsAiCredits
          ? `${AI_KEY}.confirmedDetail`
          : 'marketplace.orderStatus.confirmedDetail',
      ),
      busy: false,
    };
  }
  const view = describeOrderStatus(event);
  if (!view) {
    return null;
  }
  const translate = (text: string): string =>
    Object.hasOwn(STATUS_TEXT_KEYS, text)
      ? i18n.t(STATUS_TEXT_KEYS[text])
      : text.startsWith(`${AI_KEY}.`)
        ? i18n.t(text)
        : text;
  return {
    ...view,
    label: translate(view.label),
    title: translate(view.title),
    detail: translate(view.detail),
  };
}
