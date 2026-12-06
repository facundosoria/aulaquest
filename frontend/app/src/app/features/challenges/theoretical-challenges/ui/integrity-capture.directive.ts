import {
  afterNextRender,
  Directive,
  HostListener,
  inject,
  Injector,
  input,
  OnDestroy,
} from '@angular/core';
import { IntegrityTelemetryService } from '../data-access/integrity-telemetry.service';

/** Longest INPUT_DELTA window the telemetry contract accepts. */
const INPUT_WINDOW_MS = 2000;

/** Captures answer-field interactions without changing the form's event flow. */
@Directive({ selector: '[appIntegrityCapture]', standalone: true })
export class IntegrityCaptureDirective implements OnDestroy {
  readonly integrityItemVersionId = input.required<number>();
  readonly integritySnapshot = input<unknown>();
  /**
   * Off for a read-only question (the review of a submitted attempt): nothing done there is an answer,
   * so no event is recorded at all (copy, paste, keystrokes, input deltas or answer snapshots).
   */
  readonly integrityEnabled = input(true);
  private readonly telemetry = inject(IntegrityTelemetryService);
  private readonly injector = inject(Injector);
  private readonly fields = new WeakMap<Element, FieldStats>();
  private readonly activeFields = new Set<FieldStats>();
  private readonly timers = new Set<ReturnType<typeof setTimeout>>();

  @HostListener('copy')
  onCopy(): void {
    if (!this.integrityEnabled()) return;
    const selected = window.getSelection();
    const selection = selected?.toString() ?? '';
    if (!selection) return;
    const anchor = selected?.anchorNode;
    const element = anchor instanceof Element ? anchor : anchor?.parentElement;
    if (!element?.closest('[data-integrity-statement]')) return;
    this.telemetry.record(
      'COPY',
      { length: selection.length, fromStatement: true },
      this.integrityItemVersionId(),
    );
  }

  @HostListener('paste', ['$event'])
  onPaste(event: ClipboardEvent): void {
    if (!this.integrityEnabled()) return;
    const target = event.target;
    if (!(target instanceof HTMLInputElement || target instanceof HTMLTextAreaElement)) return;
    const text = event.clipboardData?.getData('text/plain') ?? '';
    this.telemetry.record(
      'PASTE',
      { length: text.length, internal: this.telemetry.wasCopied(text) },
      this.integrityItemVersionId(),
    );
  }

  @HostListener('keydown', ['$event'])
  onKeydown(event: KeyboardEvent): void {
    if (!this.integrityEnabled()) return;
    const target = this.textField(event.target);
    if (!target) return;
    const stats = this.stats(target);
    if (event.key === 'Backspace' || event.key === 'Delete') stats.keystrokes++;
    else if (event.key.length === 1 && !event.ctrlKey && !event.metaKey && !event.altKey)
      stats.keystrokes++;
  }

  @HostListener('input', ['$event'])
  onInput(event: Event): void {
    if (!this.integrityEnabled()) return;
    const target = this.textField(event.target);
    if (!target) return;
    const stats = this.stats(target);
    const value = target.value;
    const prefix = commonPrefixLength(stats.lastValue, value);
    const suffix = commonSuffixLength(stats.lastValue, value, prefix);
    const inserted = value.length - prefix - suffix;
    const deleted = stats.lastValue.length - prefix - suffix;
    stats.inserted += Math.max(inserted, 0);
    stats.deleted += Math.max(deleted, 0);
    stats.lastLength = value.length;
    stats.lastValue = value;
    stats.changedAt ??= Date.now();
    if (!stats.timer) {
      const timer = setTimeout(() => this.emitDelta(stats, timer), INPUT_WINDOW_MS);
      stats.timer = timer;
      this.timers.add(timer);
    }
    if (!stats.snapshotTimer) {
      const timer = setTimeout(() => {
        stats.snapshotTimer = undefined;
        this.timers.delete(timer);
        const current = this.snapshotText();
        if (current !== stats.lastSnapshot) this.emitSnapshot(stats, current);
      }, 5000);
      stats.snapshotTimer = timer;
      this.timers.add(timer);
    }
    // The input event fires before Angular passes the new answer to `integritySnapshot`, so a big
    // change is read after the next render; reading it here would still see the previous answer.
    if (inserted + deleted > 30) {
      afterNextRender(
        () => {
          const current = this.snapshotText();
          if (current !== stats.lastSnapshot) this.emitSnapshot(stats, current);
        },
        { injector: this.injector },
      );
    }
  }

  ngOnDestroy(): void {
    for (const stats of this.activeFields) {
      if (stats.timer) {
        clearTimeout(stats.timer);
        this.emitDelta(stats, stats.timer);
      }
      if (stats.snapshotTimer) clearTimeout(stats.snapshotTimer);
      const current = this.snapshotText();
      if (current !== stats.lastSnapshot) this.emitSnapshot(stats, current);
    }
    for (const timer of this.timers) clearTimeout(timer);
    this.timers.clear();
  }

  private textField(target: EventTarget | null): HTMLInputElement | HTMLTextAreaElement | null {
    return target instanceof HTMLInputElement || target instanceof HTMLTextAreaElement
      ? target
      : null;
  }

  private stats(target: HTMLInputElement | HTMLTextAreaElement): FieldStats {
    let stats = this.fields.get(target);
    if (!stats) {
      stats = {
        lastLength: target.value.length,
        lastValue: target.value,
        lastSnapshot: this.snapshotText(),
        inserted: 0,
        deleted: 0,
        keystrokes: 0,
      };
      this.fields.set(target, stats);
      this.activeFields.add(stats);
    }
    return stats;
  }

  private emitDelta(stats: FieldStats, timer: ReturnType<typeof setTimeout>): void {
    stats.timer = undefined;
    this.timers.delete(timer);
    const now = Date.now();
    this.telemetry.record(
      'INPUT_DELTA',
      {
        inserted: stats.inserted,
        deleted: stats.deleted,
        keystrokes: stats.keystrokes,
        // A timer always fires a few ms late; the contract caps the window at 2 s and rejects the batch above it.
        windowMs: Math.min(Math.max(now - (stats.changedAt ?? now), 1), INPUT_WINDOW_MS),
      },
      this.integrityItemVersionId(),
    );
    stats.inserted = 0;
    stats.deleted = 0;
    stats.keystrokes = 0;
    stats.changedAt = undefined;
  }

  private emitSnapshot(stats: FieldStats, text: string): void {
    const clipped = text.slice(0, 10_000);
    stats.lastSnapshot = text;
    if (stats.snapshotTimer) {
      clearTimeout(stats.snapshotTimer);
      this.timers.delete(stats.snapshotTimer);
      stats.snapshotTimer = undefined;
    }
    this.telemetry.record('ANSWER_SNAPSHOT', { text: clipped }, this.integrityItemVersionId());
  }

  private snapshotText(): string {
    const value = this.integritySnapshot();
    if (typeof value === 'string') return value;
    try {
      return JSON.stringify(value ?? '') ?? '';
    } catch {
      return '';
    }
  }
}

interface FieldStats {
  lastLength: number;
  lastValue: string;
  lastSnapshot: string;
  inserted: number;
  deleted: number;
  keystrokes: number;
  changedAt?: number;
  timer?: ReturnType<typeof setTimeout>;
  snapshotTimer?: ReturnType<typeof setTimeout>;
}

const commonPrefixLength = (left: string, right: string): number => {
  let index = 0;
  while (index < left.length && index < right.length && left[index] === right[index]) index++;
  return index;
};

const commonSuffixLength = (left: string, right: string, prefixLength: number): number => {
  let count = 0;
  while (
    count < left.length - prefixLength &&
    count < right.length - prefixLength &&
    left[left.length - 1 - count] === right[right.length - 1 - count]
  )
    count++;
  return count;
};
