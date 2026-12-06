/**
 * How an LLM provider may keep what it receives through a key. It comes from llm-service for each
 * provider and model, so the screens never decide it by provider name.
 */
export type RetentionClass =
  'FORCED_NO_STORE' | 'NOT_VISIBLE_TO_OWNER' | 'OWNER_VISIBLE_POSSIBLE' | 'UNKNOWN';

/** Every retention class, from the most to the least favorable. */
export const RETENTION_CLASSES: readonly RetentionClass[] = [
  'FORCED_NO_STORE',
  'NOT_VISIBLE_TO_OWNER',
  'OWNER_VISIBLE_POSSIBLE',
  'UNKNOWN',
];

/** How the admin verifies a student's key: listing the models or one token of chat. */
export type ProbeMode = 'MODELS' | 'CHAT_1_TOKEN';

export const PROBE_MODES: readonly ProbeMode[] = ['MODELS', 'CHAT_1_TOKEN'];

/**
 * @param value the retention class the backend sent, possibly missing or new
 * @returns a known class; anything else is treated as the least favorable one
 */
export function retentionClassOf(value: string | null | undefined): RetentionClass {
  return (RETENTION_CLASSES as readonly string[]).includes(value ?? '')
    ? (value as RetentionClass)
    : 'UNKNOWN';
}
