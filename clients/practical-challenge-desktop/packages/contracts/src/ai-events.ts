/**
 * Client events of the levelled AI assistance (contract 3.8). They are signed client events like the
 * insertion ones and are only emitted for a session whose consent discloses them: version
 * `AI_EVENTS_CONSENT_VERSION` onward.
 *
 * Payload keys keep the camelCase event convention. No event carries file text, only sizes, paths and
 * hashes.
 */

/**
 * A watched setting of the IDE user configuration changed. Only hashes travel, never the values; the
 * hash of a setting with few possible values (a boolean) can still be matched by trying them.
 */
export const IDE_AI_SETTINGS_CHANGED = 'IDE_AI_SETTINGS_CHANGED';
/** Lines of an agent edit were removed again (undo or by hand). */
export const AGENT_EDIT_REVERTED = 'AGENT_EDIT_REVERTED';
/** Plan B: the assistant extension showed a diff of an agent edit. */
export const AGENT_EDIT_PROPOSED = 'AGENT_EDIT_PROPOSED';
/** Plan B: the student accepted, rejected or modified a proposed agent edit. */
export const AGENT_EDIT_RESOLVED = 'AGENT_EDIT_RESOLVED';

export const AI_CLIENT_EVENT_TYPES = [
  IDE_AI_SETTINGS_CHANGED,
  AGENT_EDIT_REVERTED,
  AGENT_EDIT_PROPOSED,
  AGENT_EDIT_RESOLVED,
] as const;
export type AiClientEventType = (typeof AI_CLIENT_EVENT_TYPES)[number];

/**
 * First consent version that discloses the AI client events (and the `launchedBy` of `RUN_STARTED`).
 * It is 6, not 5: the published text of version 5 only adds the console messages of the preview, so a
 * session paired under version 5 never records these events. `INSERTION_CONSENT_VERSION` stays 4 and
 * `PREVIEW_CONSOLE_LOG_CONSENT_VERSION` stays 5: those captures keep working for the older sessions.
 */
export const AI_EVENTS_CONSENT_VERSION = 6;

/**
 * True when the consent the student accepted discloses the AI client events. Same reading of the
 * version as `consentCoversInsertion`: plain integers only; a legacy label or an absent value is not.
 */
export function consentCoversAiEvents(consentVersion: string | undefined): boolean {
  if (consentVersion === undefined || !/^\d{1,9}$/.test(consentVersion)) return false;
  return Number(consentVersion) >= AI_EVENTS_CONSENT_VERSION;
}

export interface IdeAiSettingsChangedPayload {
  readonly settingKey: string;
  readonly oldValueHash: string;
  readonly newValueHash: string;
  readonly scope: 'user';
  /**
   * Present (and `true`) only when the watched file named by `settingKey` exists but could not be
   * read: its content is unknown from this event on. Additive; absent in every other event.
   */
  readonly unreadable?: true;
}

export interface AgentEditRevertedPayload {
  readonly path: string;
  readonly fingerprint: string;
  readonly linesRemoved: number;
  readonly via: 'undo' | 'manual';
}

export interface AgentEditProposedPayload {
  readonly turnId: string;
  readonly stepId: string;
  readonly toolCallId: string;
  readonly toolName: string;
  readonly path: string;
  readonly patchSha256: string;
  readonly linesAdded: number;
  readonly linesRemoved: number;
  readonly fingerprints: readonly string[];
}

export const AGENT_EDIT_RESOLUTIONS = ['ACCEPTED', 'REJECTED', 'MODIFIED'] as const;
export type AgentEditResolution = (typeof AGENT_EDIT_RESOLUTIONS)[number];

export interface AgentEditResolvedPayload {
  readonly turnId: string;
  readonly toolCallId: string;
  readonly path: string;
  readonly resolution: AgentEditResolution;
  readonly finalSha256: string;
  readonly linesKept: number;
  readonly hunksAccepted: number;
  readonly hunksRejected: number;
}

/** Who started a run: the student's terminal or the agent's (contract 3.8 `RUN_STARTED.launchedBy`). */
export const RUN_LAUNCHERS = ['STUDENT', 'AGENT'] as const;
export type RunLauncher = (typeof RUN_LAUNCHERS)[number];

/** Unknown or absent origin is the student: the variable is a client hint, never trusted upward. */
export function parseRunLauncher(value: unknown): RunLauncher {
  return RUN_LAUNCHERS.find((launcher) => launcher === value) ?? 'STUDENT';
}
