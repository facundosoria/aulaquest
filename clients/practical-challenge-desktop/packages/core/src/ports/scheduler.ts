/**
 * Runs `callback` once after `delayMs` and returns a function that cancels it. Injected so timers are
 * driven by a fake in tests (the core has no `setTimeout`).
 */
export type Schedule = (callback: () => void, delayMs: number) => () => void;
