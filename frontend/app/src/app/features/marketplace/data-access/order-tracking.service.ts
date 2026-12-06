import { DOCUMENT } from '@angular/common';
import { DestroyRef, Injectable, Injector, effect, inject, signal, untracked } from '@angular/core';

import { Subscription, take } from 'rxjs';

import { pollEvery } from '../../../core/utils/poll-every';

import { OrderStatusStreamService } from './order-status-stream.service';
import { OrderStatusEvent, isSettledOrder } from './order-status.models';
import { StudentOrdersService } from './student-orders.service';
import { toOrderStatusEvent } from './student-orders.models';

export const ORDER_POLL_INTERVAL_MS = 3000;
export const ORDER_POLL_LIMIT = 60;
/**
 * Early reads, in ms after tracking starts: Mercado settles most orders in under 1 s, so waiting
 * for the first regular tick would show the result up to {@link ORDER_POLL_INTERVAL_MS} late.
 */
export const ORDER_FAST_READS_MS: readonly number[] = [250, 500, 1000];

/**
 * Component-scoped tracker: bounded GET fallback also covers one-shot SSE servers. An AI credits
 * order is followed past `CONFIRMED`, until LLM delivered its credits (or Mercado gave up).
 */
@Injectable()
export class OrderTrackingService {
  private readonly queries = inject(StudentOrdersService);
  private readonly streams = inject(OrderStatusStreamService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly document = inject(DOCUMENT);
  private readonly orderId = signal<string | undefined>(undefined);
  private readonly detail = this.queries.detail(this.orderId);
  private stream?: Subscription;
  private stopPolling?: () => void;
  private fastReads: ReturnType<typeof setTimeout>[] = [];
  private fastReadSkippedHidden = false;
  private stopVisibilityCatchUp?: () => void;
  private attempts = 0;
  readonly event = signal<OrderStatusEvent | null>(null);
  readonly interrupted = signal(false);

  constructor() {
    effect(() => {
      if (this.detail.error()) return;
      const order = this.detail.value();
      const current = untracked(this.event);
      if (
        order &&
        String(order.orderId) === current?.orderId &&
        order.courseId === current?.courseId
      ) {
        untracked(() => this.accept(toOrderStatusEvent(order, order.courseId)));
      }
    });
    this.destroyRef.onDestroy(() => this.stop());
  }

  start(initial: OrderStatusEvent): void {
    this.stop();
    this.event.set(initial);
    this.interrupted.set(false);
    if (isSettledOrder(initial)) return;
    this.orderId.set(initial.orderId);
    this.stream = this.streams
      .watch(initial.orderId)
      .pipe(take(1))
      .subscribe({
        next: event => {
          if (
            String(event.orderId) === initial.orderId &&
            (!event.courseId || event.courseId === initial.courseId) &&
            (!event.offerId || event.offerId === initial.offerId)
          )
            this.accept({ ...initial, ...event, orderId: String(event.orderId) });
        },
        error: () => this.detail.reload(),
      });
    if (isSettledOrder(this.event() ?? initial)) return;
    // A fast read skipped while the tab is hidden runs when it is shown again (pollEvery only
    // catches up on its own ticks); one skipped while a read is pending is retried once.
    const onVisible = (): void => {
      if (this.document.visibilityState === 'visible' && this.fastReadSkippedHidden) {
        this.fastReadSkippedHidden = false;
        if (!this.detail.isLoading()) this.detail.reload();
      }
    };
    this.document.addEventListener('visibilitychange', onVisible);
    this.stopVisibilityCatchUp = (): void =>
      this.document.removeEventListener('visibilitychange', onVisible);
    const fastRead = (canRetry: boolean): void => {
      if (this.document.visibilityState === 'hidden') {
        this.fastReadSkippedHidden = true;
      } else if (this.detail.isLoading()) {
        if (canRetry)
          this.fastReads.push(setTimeout(() => fastRead(false), ORDER_FAST_READS_MS[0]));
      } else {
        this.detail.reload();
      }
    };
    this.fastReads = ORDER_FAST_READS_MS.map(ms => setTimeout(() => fastRead(true), ms));
    // Paused while the tab is hidden, and a tick is skipped while the previous read is pending,
    // so only reads that actually ran count towards the limit.
    this.stopPolling = pollEvery(
      () => {
        if (++this.attempts >= ORDER_POLL_LIMIT) {
          this.stop();
          this.interrupted.set(true);
        } else {
          this.detail.reload();
        }
      },
      {
        intervalMs: ORDER_POLL_INTERVAL_MS,
        isBusy: () => this.detail.isLoading(),
        injector: this.injector,
      },
    );
  }

  retry(): void {
    const current = this.event();
    if (current) this.start(current);
  }

  reset(): void {
    this.stop();
    this.event.set(null);
    this.interrupted.set(false);
  }

  private accept(event: OrderStatusEvent): void {
    const current = this.event();
    if (current?.orderId !== event.orderId || isSettledOrder(current)) return;
    // The stream does not say what the order buys: keep what the start (or the detail) knew.
    this.event.set({
      ...event,
      awaitsAiCredits: event.awaitsAiCredits === true || current.awaitsAiCredits === true,
      aiCreditsDelivery: event.aiCreditsDelivery ?? current.aiCreditsDelivery,
    });
    if (isSettledOrder(this.event() ?? event)) this.stop();
  }

  private stop(): void {
    this.stream?.unsubscribe();
    this.stopPolling?.();
    this.stopPolling = undefined;
    this.fastReads.forEach(clearTimeout);
    this.fastReads = [];
    this.stopVisibilityCatchUp?.();
    this.stopVisibilityCatchUp = undefined;
    this.fastReadSkippedHidden = false;
    this.orderId.set(undefined);
    this.attempts = 0;
  }
}
