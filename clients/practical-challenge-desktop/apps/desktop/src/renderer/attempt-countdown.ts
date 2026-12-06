// The attempt countdown of the editor bar (DSK-006) and its warnings at 15 and 5 minutes.
//
// The main process sends the time left measured against the server's clock; between two snapshots
// this counts it down with a MONOTONIC clock (`performance.now()` in the shell), so moving the PC
// clock does not change the time left. It never pauses or extends the attempt: it only shows it.
// The student can hide the time (the eye button, like a password field); the warnings still show,
// they are what must not be missed.
import { t } from './i18n';

/** The marks that warn the student, in minutes before the deadline (DSK-006). */
export type WarningMark = 15 | 5;
export type CountdownLevel = 'normal' | 'warn' | 'danger' | 'over' | 'late';

const MINUTE_MS = 60_000;
const TICK_MS = 1_000;

/**
 * The time left as `H:MM:SS`. Seconds round UP, so `0:00:00` shows only once the deadline passed,
 * and the hours always show, so the text keeps one width while it runs.
 */
export function formatRemaining(ms: number): string {
  const total = Math.max(0, Math.ceil(ms / 1000));
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  const seconds = total % 60;
  return `${String(hours)}:${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`;
}

/** How urgent the time left is: amber from 15 minutes, red from 5, `over` once it ran out. */
export function levelOf(ms: number): CountdownLevel {
  if (ms <= 0) return 'over';
  if (ms <= 5 * MINUTE_MS) return 'danger';
  if (ms <= 15 * MINUTE_MS) return 'warn';
  return 'normal';
}

/** The smallest mark the time left is under; none above 15 minutes or once the deadline passed. */
export function markOf(ms: number): WarningMark | undefined {
  if (ms <= 0) return undefined;
  if (ms <= 5 * MINUTE_MS) return 5;
  if (ms <= 15 * MINUTE_MS) return 15;
  return undefined;
}

export interface CountdownElements {
  /** The whole countdown; hidden while there is no deadline. */
  readonly root: HTMLElement;
  readonly label: HTMLElement;
  readonly time: HTMLElement;
  /** The warning shown when a mark is crossed (an alert region). */
  readonly warning: HTMLElement;
  readonly warningText: HTMLElement;
  readonly dismiss: HTMLButtonElement;
  /** The eye button that hides and shows the time. */
  readonly toggle: HTMLButtonElement;
  /** The open eye, shown while the time is hidden ("show it"). */
  readonly showIcon: HTMLElement;
  /** The crossed-out eye, shown while the time is visible ("hide it"). */
  readonly hideIcon: HTMLElement;
}

export interface CountdownDeps {
  /** Monotonic milliseconds. */
  readonly now: () => number;
  readonly every: (callback: () => void, delayMs: number) => unknown;
  readonly cancel: (handle: unknown) => void;
  /** The student pressed the eye: the owner keeps the choice and sends it back with `update`. */
  readonly onConceal?: (hidden: boolean) => void;
}

export interface AttemptCountdown {
  /**
   * A snapshot arrived: the time left at this moment (`undefined` when there is no deadline),
   * whether the student hid it, and whether the attempt accepts a late delivery (MARK_LATE): then,
   * once the time runs out, the countdown says "late delivery" instead of "time over".
   */
  update(remainingMs: number | undefined, hidden?: boolean, lateDelivery?: boolean): void;
  /** The language changed: words the countdown and the open warning again. */
  relabel(): void;
  dispose(): void;
}

export function createAttemptCountdown(
  elements: CountdownElements,
  deps: CountdownDeps,
): AttemptCountdown {
  const { root, label, time, warning, warningText, dismiss, toggle, showIcon, hideIcon } = elements;
  // The time left the last snapshot carried and the monotonic instant it arrived.
  let base: { readonly remainingMs: number; readonly at: number } | undefined;
  // The last mark announced: each mark warns once, and a later (smaller) one warns again.
  let warned: WarningMark | undefined;
  let ticker: unknown;
  let concealed = false;
  let acceptsLate = false;

  const left = (): number => (base === undefined ? 0 : base.remainingMs - (deps.now() - base.at));

  function wordWarning(): void {
    if (warned !== undefined) warningText.textContent = t('shell.countdown.warning', { m: warned });
  }

  function hideWarning(): void {
    warning.hidden = true;
  }

  /** Shows or hides the time; the eye button and the root stay, so nothing moves on the right. */
  function renderConcealed(): void {
    label.hidden = concealed;
    time.hidden = concealed;
    showIcon.hidden = !concealed;
    hideIcon.hidden = concealed;
    root.dataset['concealed'] = String(concealed);
    const action = concealed ? t('shell.countdown.show') : t('shell.countdown.hide');
    toggle.setAttribute('aria-label', action);
    toggle.title = action;
    toggle.setAttribute('aria-pressed', String(concealed));
  }

  function render(): void {
    if (base === undefined) {
      root.hidden = true;
      hideWarning();
      return;
    }
    const ms = left();
    const over = levelOf(ms) === 'over';
    // Past the deadline of an attempt that accepts a late delivery: no time, only the notice.
    const level: CountdownLevel = over && acceptsLate ? 'late' : levelOf(ms);
    root.hidden = false;
    root.dataset['level'] = level;
    // The warning takes the countdown's colour: amber under 15 minutes, red under 5.
    warning.dataset['level'] = level;
    time.textContent = over
      ? t(level === 'late' ? 'shell.countdown.late' : 'shell.countdown.over')
      : formatRemaining(ms);
    const mark = markOf(ms);
    if (mark === undefined) {
      // Back above 15 minutes (a new deadline) the marks warn again; past the deadline there is
      // nothing left to do in time, and the countdown itself says so.
      if (level === 'normal') warned = undefined;
      hideWarning();
    } else if (warned === undefined || mark < warned) {
      warned = mark;
      wordWarning();
      warning.hidden = false;
    }
  }

  function stopTicking(): void {
    if (ticker !== undefined) deps.cancel(ticker);
    ticker = undefined;
  }

  function relabel(): void {
    label.textContent = t('shell.countdown.label');
    dismiss.textContent = t('shell.countdown.dismiss');
    renderConcealed();
    wordWarning();
    render();
  }

  const onDismiss = (): void => {
    hideWarning();
  };
  const onToggle = (): void => {
    // Answer the click at once; the owner's next snapshot confirms it.
    concealed = !concealed;
    renderConcealed();
    deps.onConceal?.(concealed);
  };
  dismiss.addEventListener('click', onDismiss);
  toggle.addEventListener('click', onToggle);
  relabel();

  return {
    update(remainingMs, hidden = false, lateDelivery = false) {
      acceptsLate = lateDelivery;
      if (hidden !== concealed) {
        concealed = hidden;
        renderConcealed();
      }
      base =
        remainingMs === undefined || !Number.isFinite(remainingMs)
          ? undefined
          : { remainingMs, at: deps.now() };
      render();
      if (base === undefined) stopTicking();
      else ticker ??= deps.every(render, TICK_MS);
    },
    relabel,
    dispose() {
      stopTicking();
      dismiss.removeEventListener('click', onDismiss);
      toggle.removeEventListener('click', onToggle);
    },
  };
}
