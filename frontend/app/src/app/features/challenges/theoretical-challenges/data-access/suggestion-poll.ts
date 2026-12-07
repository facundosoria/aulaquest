/**
 * While an answer's suggestion is on its way (Servicio de LLM / Inteligencia Artificial has not answered, e.g. after the professor
 * adjusted the key terms and the pending answers are corrected again), how often the screen reads
 * the queue again to show the result.
 */
export const SUGGESTION_POLL_MS = 5_000;

/** How long the queue is read that often: past it the professor refreshes by hand. */
export const SUGGESTION_POLL_LIMIT_MS = 180_000;
