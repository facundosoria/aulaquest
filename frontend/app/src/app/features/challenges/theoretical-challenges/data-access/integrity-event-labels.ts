import type { IntegrityEventType } from './integrity-telemetry.service';

/**
 * The i18n key that describes each telemetry event in the professor's timeline (HU115). Some types pick a
 * more precise variant from their data (an internal paste, a copy of the statement); this is the default.
 * Typed over every `IntegrityEventType`, so a new type does not compile without its label.
 */
export const INTEGRITY_EVENT_LABEL_KEYS = {
  VISIBILITY_HIDDEN: 'integrity.events.leftTab',
  VISIBILITY_VISIBLE: 'integrity.events.VISIBILITY_VISIBLE',
  WINDOW_BLUR: 'integrity.events.leftTab',
  WINDOW_FOCUS: 'integrity.events.WINDOW_FOCUS',
  PASTE: 'integrity.events.paste',
  COPY: 'integrity.events.copyText',
  INPUT_DELTA: 'integrity.events.input',
  ANSWER_SNAPSHOT: 'integrity.events.answerSnapshot',
} as const satisfies Record<IntegrityEventType, string>;

/** What the timeline says for a type the front does not know yet, instead of a raw key. */
export const UNKNOWN_INTEGRITY_EVENT_KEY = 'integrity.events.unknown';

/**
 * Event types left out of the timeline. The text snapshots are shown by the playback ("Evolución del
 * texto"); listing each one as a line only buried the events that explain an alert.
 */
export const HIDDEN_TIMELINE_EVENTS: ReadonlySet<string> = new Set<IntegrityEventType>([
  'ANSWER_SNAPSHOT',
]);

/**
 * The default label key of an event type, as the back sends it.
 * @param type the event type, possibly one the front does not know
 * @returns its key, or the generic one for an unknown type
 */
export function integrityEventLabelKey(type: string): string {
  return (
    (INTEGRITY_EVENT_LABEL_KEYS as Readonly<Record<string, string>>)[type] ??
    UNKNOWN_INTEGRITY_EVENT_KEY
  );
}
