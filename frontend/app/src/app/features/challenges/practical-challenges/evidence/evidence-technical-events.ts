import type { TimelineItem } from './evidence-panel.models';

/**
 * Event types that say the capture was working, not what the student did: they fill the chronology and
 * hide the facts that matter. They are hidden by default in the list and one switch shows them; nothing
 * is removed from the evidence.
 */
export const TECHNICAL_EVENT_TYPES: ReadonlySet<string> = new Set([
  'HEARTBEAT',
  'FILE_SNAPSHOT',
  'REDACTION_APPLIED',
  'BUFFER_RESUMED',
  'GIT_FETCH',
]);

/** The trigger of a push the client made on its own schedule, not because the student asked. */
export const AUTO_PERIODIC_TRIGGER = 'AUTO_PERIODIC';

/**
 * Milliseconds after a session opens in which a `CREATE` of a file is the starter of the challenge being
 * loaded, not something the student did. The backend treats those first seconds as the baseline of the
 * session too.
 */
export const STARTER_LOAD_WINDOW_MS = 30_000;

/** The moment each session opened, by session id, to tell the starter being loaded from the work. */
export type SessionStarts = ReadonlyMap<string, number>;

/** Whether the row is a file of the starter loaded when its session opened. */
export function isStarterLoad(
  item: Pick<TimelineItem, 'type' | 'preview' | 'sessionId' | 'serverTs'>,
  starts: SessionStarts,
): boolean {
  if (item.type !== 'FILE_CHANGED' || item.preview?.detail !== 'CREATE') return false;
  const started = starts.get(item.sessionId);
  if (started === undefined) return false;
  const elapsed = Date.parse(item.serverTs) - started;
  return elapsed >= 0 && elapsed <= STARTER_LOAD_WINDOW_MS;
}

/**
 * Whether the row is capture bookkeeping: a technical type, a push the client made by itself or the starter
 * being loaded. Without the session starts the starter cannot be told apart, so it stays visible.
 */
export function isTechnicalEvent(
  item: Pick<TimelineItem, 'type' | 'preview'> &
    Partial<Pick<TimelineItem, 'sessionId' | 'serverTs'>>,
  starts: SessionStarts = new Map(),
): boolean {
  if (TECHNICAL_EVENT_TYPES.has(item.type)) return true;
  if (item.type === 'GIT_PUSH_ACCEPTED' && item.preview?.detail === AUTO_PERIODIC_TRIGGER) {
    return true;
  }
  return item.sessionId !== undefined && item.serverTs !== undefined
    ? isStarterLoad({ ...item, sessionId: item.sessionId, serverTs: item.serverTs }, starts)
    : false;
}
