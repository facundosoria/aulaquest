import { Injectable, signal } from '@angular/core';
import {
  GenericToastAction,
  GenericToastData,
  GenericToastTone,
  toToastKind,
} from './toast.models';

const DEFAULT_DURATION = 4000;

/**
 * Holds the queue of active toast notifications.
 *
 * Pair it with a single `<generic-toast>` outlet placed once in the app shell.
 *
 * @example
 * ```ts
 * private readonly toast = inject(ToastService);
 * this.toast.show('Saved', { tone: 'success' });
 * ```
 */
@Injectable({ providedIn: 'root' })
export class ToastService {
  /** Toasts currently displayed, oldest first. */
  readonly toasts = signal<GenericToastData[]>([]);

  /** Auto-dismiss timers; `handle` is unset while paused, `remaining` is what is left then. */
  private readonly timers = new Map<
    string,
    { handle?: ReturnType<typeof setTimeout>; remaining: number; startedAt: number }
  >();
  private paused = false;

  /**
   * Shows a toast.
   * @param message Text to display.
   * @param options `tone` (default `neutral`), `duration` in ms (default 4000, or `0` when an
   *   `action` is given so keyboard and screen reader users can reach it; `0` keeps the toast
   *   until dismissed), an optional `title`, an optional `action` button and an optional
   *   `dedupeKey`: showing again with the key of a toast that is still displayed replaces its
   *   content in place and restarts its countdown instead of stacking a repeat.
   * @returns The id of the created (or refreshed) toast, usable with {@link dismiss}.
   */
  show(
    message: string,
    options: {
      tone?: GenericToastTone;
      duration?: number;
      title?: string;
      action?: GenericToastAction;
      dedupeKey?: string;
    } = {},
  ): string {
    const duration = options.duration ?? (options.action ? 0 : DEFAULT_DURATION);
    const existing = options.dedupeKey
      ? this.toasts().find(item => item.dedupeKey === options.dedupeKey)
      : undefined;
    const id = existing?.id ?? `toast-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
    const toast: GenericToastData = {
      id,
      message,
      tone: toToastKind(options.tone ?? 'neutral'),
      duration,
      ...(options.title ? { title: options.title } : {}),
      ...(options.action ? { action: options.action } : {}),
      ...(options.dedupeKey ? { dedupeKey: options.dedupeKey } : {}),
    };

    if (existing) {
      this.clearTimer(id);
      this.toasts.update(list => list.map(item => (item.id === id ? toast : item)));
    } else {
      this.toasts.update(list => [...list, toast]);
    }

    if (duration > 0 && typeof window !== 'undefined') {
      this.timers.set(id, { remaining: duration, startedAt: 0 });
      if (!this.paused) this.start(id);
    }

    return id;
  }

  /**
   * Removes a toast and cancels its pending auto-dismiss timer.
   * @param id Id returned by {@link show}.
   */
  dismiss(id: string): void {
    this.clearTimer(id);
    this.toasts.update(list => list.filter(toast => toast.id !== id));
  }

  /**
   * Holds every auto-dismiss countdown (WCAG 2.2.1), e.g. while the pointer or the focus is on
   * the toasts. Toasts shown meanwhile wait too.
   */
  pause(): void {
    if (this.paused) return;
    this.paused = true;
    for (const timer of this.timers.values()) {
      if (timer.handle === undefined) continue;
      clearTimeout(timer.handle);
      timer.handle = undefined;
      timer.remaining -= Date.now() - timer.startedAt;
    }
  }

  /** Restarts the countdowns held by {@link pause} with the time each one had left. */
  resume(): void {
    if (!this.paused) return;
    this.paused = false;
    for (const id of this.timers.keys()) this.start(id);
  }

  /** Removes every toast and cancels all pending timers. */
  clear(): void {
    for (const id of this.timers.keys()) this.clearTimer(id);
    this.toasts.set([]);
  }

  private start(id: string): void {
    const timer = this.timers.get(id);
    if (!timer) return;
    timer.startedAt = Date.now();
    timer.handle = setTimeout(() => this.dismiss(id), Math.max(0, timer.remaining));
  }

  private clearTimer(id: string): void {
    const timer = this.timers.get(id);
    if (timer === undefined) return;
    if (timer.handle !== undefined) clearTimeout(timer.handle);
    this.timers.delete(id);
  }
}
