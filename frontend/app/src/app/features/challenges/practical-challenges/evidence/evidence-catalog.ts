import { I18nPort } from '../../../../core/i18n/i18n.port';
import es from '../../../../../assets/i18n/es.json';

import { EvidenceSkippedKey, EvidenceTokenCap, TimelineItem } from './evidence-panel.models';

/** Shared with the telemetry API; wire and signed codes never change. */
export const EVIDENCE_CATALOG_VERSION = '1';
export const EVIDENCE_GROUPS = ['connection', 'workspace', 'execution', 'ai', 'quality'] as const;
export type EvidenceGroup = (typeof EVIDENCE_GROUPS)[number];

/** Shared classification for chart colors, grouped legends and query filters. */
export function evidenceEventGroup(type: string): EvidenceGroup {
  return Object.hasOwn(EVIDENCE_EVENT_CATALOG, type)
    ? EVIDENCE_EVENT_CATALOG[type].group
    : 'quality';
}

/** Current producers plus supported historical evidence types. */
export const EVIDENCE_EVENT_CATALOG: Readonly<
  Record<string, { key: string; group: EvidenceGroup }>
> = {
  CLIENT_LOGOUT: { key: 'clientLogout', group: 'connection' },
  APP_FOCUS_LOST: { key: 'appFocusLost', group: 'workspace' },
  APP_FOCUS_GAINED: { key: 'appFocusGained', group: 'workspace' },
  HEARTBEAT: { key: 'heartbeat', group: 'connection' },
  ENV_REPORTED: { key: 'envReported', group: 'workspace' },
  FILE_CHANGED: { key: 'fileChanged', group: 'workspace' },
  FILE_SNAPSHOT: { key: 'fileSnapshot', group: 'workspace' },
  PTY_COMMAND: { key: 'ptyCommand', group: 'workspace' },
  PTY_OUTPUT: { key: 'ptyOutput', group: 'workspace' },
  RUN_STARTED: { key: 'runStarted', group: 'execution' },
  RUN_FINISHED: { key: 'runFinished', group: 'execution' },
  EGRESS_BLOCKED: { key: 'egressBlocked', group: 'quality' },
  REDACTION_APPLIED: { key: 'redactionApplied', group: 'quality' },
  BUFFER_RESUMED: { key: 'bufferResumed', group: 'quality' },
  CAPTURE_INTERRUPTED: { key: 'captureInterrupted', group: 'quality' },
  CAPTURE_RESUMED: { key: 'captureResumed', group: 'quality' },
  EDITOR_COPY: { key: 'editorCopy', group: 'workspace' },
  EDITOR_PASTE: { key: 'editorPaste', group: 'workspace' },
  EDITOR_INSERTION: { key: 'editorInsertion', group: 'workspace' },
  PREVIEW_WINDOW_OPENED: { key: 'previewWindowOpened', group: 'workspace' },
  PREVIEW_WINDOW_CLOSED: { key: 'previewWindowClosed', group: 'workspace' },
  DEVTOOLS_OPENED: { key: 'devtoolsOpened', group: 'workspace' },
  DEVTOOLS_CLOSED: { key: 'devtoolsClosed', group: 'workspace' },
  BROWSER_CONSOLE_SUMMARY: { key: 'browserConsoleSummary', group: 'execution' },
  BROWSER_CONSOLE_LOG: { key: 'browserConsoleLog', group: 'execution' },
  DEVTOOLS_CONSOLE_COMMAND: { key: 'devtoolsConsoleCommand', group: 'execution' },
  APP_QUIT: { key: 'appQuit', group: 'connection' },
  SESSION_STARTED: { key: 'sessionStarted', group: 'connection' },
  SESSION_SUPERSEDED: { key: 'sessionSuperseded', group: 'connection' },
  SESSION_REVOKED: { key: 'sessionRevoked', group: 'connection' },
  SESSION_ENDED: { key: 'sessionEnded', group: 'connection' },
  SESSION_STATE_CHANGED: { key: 'sessionStateChanged', group: 'connection' },
  SESSION_CONSENT_RECORDED: { key: 'sessionConsentRecorded', group: 'quality' },
  GIT_PUSH_ACCEPTED: { key: 'gitPushAccepted', group: 'execution' },
  GIT_PUSH_REJECTED: { key: 'gitPushRejected', group: 'quality' },
  AI_REQUEST: { key: 'aiRequest', group: 'ai' },
  AI_RESPONSE: { key: 'aiResponse', group: 'ai' },
  AI_REJECTED: { key: 'aiRejected', group: 'quality' },
  ATTEMPT_FROZEN: { key: 'attemptFrozen', group: 'execution' },
  BATCH_REJECTED: { key: 'batchRejected', group: 'quality' },
  PAYLOAD_ERASED: { key: 'payloadErased', group: 'quality' },
  ANCHOR_PUBLISHED: { key: 'anchorPublished', group: 'quality' },
  CHAIN_VERDICT: { key: 'chainVerdict', group: 'quality' },
  GAP_VERDICT: { key: 'gapVerdict', group: 'quality' },
  RUN_OBSERVED: { key: 'runObserved', group: 'execution' },
  PUSH_ACCEPTED: { key: 'pushAccepted', group: 'execution' },
  GIT_FETCH: { key: 'gitFetch', group: 'execution' },
  TUTOR_INTERACTION: { key: 'tutorInteraction', group: 'ai' },
  AI_POLICY_DENIED: { key: 'aiPolicyDenied', group: 'ai' },
  AI_TOOL_CALL: { key: 'aiToolCall', group: 'ai' },
  AI_TURN_FINISHED: { key: 'aiTurnFinished', group: 'ai' },
  AGENT_EDIT_APPLIED: { key: 'agentEditApplied', group: 'ai' },
  AGENT_EDIT_REVERTED: { key: 'agentEditReverted', group: 'ai' },
  AGENT_EDIT_PROPOSED: { key: 'agentEditProposed', group: 'ai' },
  AGENT_EDIT_RESOLVED: { key: 'agentEditResolved', group: 'ai' },
  IDE_AI_SETTINGS_CHANGED: { key: 'ideAiSettingsChanged', group: 'ai' },
  INGESTION_REJECTED: { key: 'ingestionRejected', group: 'quality' },
};

/** The teacher-facing filters of the student's trail, in display order. */
export const EVIDENCE_TRAIL_CATEGORIES = ['files', 'ai', 'terminal', 'other'] as const;
export type EvidenceTrailCategory = (typeof EVIDENCE_TRAIL_CATEGORIES)[number];

const TRAIL_CATEGORY_TYPES: Readonly<
  Record<Exclude<EvidenceTrailCategory, 'other'>, readonly string[]>
> = {
  files: ['FILE_CHANGED', 'FILE_SNAPSHOT'],
  ai: [
    'AI_REQUEST',
    'AI_RESPONSE',
    'AI_REJECTED',
    'TUTOR_INTERACTION',
    'AI_POLICY_DENIED',
    'AI_TOOL_CALL',
    'AI_TURN_FINISHED',
    'AGENT_EDIT_APPLIED',
    'AGENT_EDIT_REVERTED',
    'AGENT_EDIT_PROPOSED',
    'AGENT_EDIT_RESOLVED',
    'IDE_AI_SETTINGS_CHANGED',
  ],
  terminal: [
    'PTY_COMMAND',
    'PTY_OUTPUT',
    'RUN_STARTED',
    'RUN_FINISHED',
    'RUN_OBSERVED',
    'GIT_PUSH_ACCEPTED',
    'GIT_PUSH_REJECTED',
    'PUSH_ACCEPTED',
    'GIT_FETCH',
    'DEVTOOLS_CONSOLE_COMMAND',
  ],
};

/** Which trail filter shows a type; clipboard, connection and unknown types fall under `other`. */
export function evidenceTrailCategory(type: string): EvidenceTrailCategory {
  return (
    (['files', 'ai', 'terminal'] as const).find(category =>
      TRAIL_CATEGORY_TYPES[category].includes(type),
    ) ?? 'other'
  );
}

/** Never render a missing translation key or an unknown wire code as a label. */
export function evidenceText(i18n: I18nPort, key: string): string {
  i18n.lang();
  return i18n.has(key)
    ? i18n.t(key)
    : i18n.t('evidencePanel.catalog.unknown.name') === 'evidencePanel.catalog.unknown.name'
      ? es.evidencePanel.catalog.unknown.name
      : i18n.t('evidencePanel.catalog.unknown.name');
}

export function evidenceEventText(
  i18n: I18nPort,
  type: string,
  part: 'name' | 'help' = 'name',
): string {
  const entry = Object.hasOwn(EVIDENCE_EVENT_CATALOG, type)
    ? EVIDENCE_EVENT_CATALOG[type]
    : undefined;
  const key = `evidencePanel.catalog.events.${entry?.key}.${part}`;
  if (entry && i18n.has(key)) return evidenceText(i18n, key);
  const fallback = `evidencePanel.catalog.unknown.${part}`;
  return i18n.has(fallback) ? i18n.t(fallback) : es.evidencePanel.catalog.unknown[part];
}

/** Structured envelope only: no parsing or replacement of backend English prose. */
export function evidenceEventSummary(i18n: I18nPort, item: TimelineItem): string {
  return evidenceValueText(i18n, 'source', item.source);
}

/**
 * The detail code of a preview, localized: a file operation or a run kind. An unknown
 * code renders verbatim, like every other unknown code of the catalog.
 */
const PREVIEW_DETAIL_KEYS: Readonly<Record<string, string>> = {
  CREATE: 'values.op.create',
  MODIFY: 'values.op.modify',
  DELETE: 'values.op.delete',
  RENAME: 'values.op.rename',
  BUILD: 'values.runKind.build',
  RUN: 'values.runKind.run',
  TEST: 'values.runKind.test',
  TOKEN_CAP: 'values.blockReason.tokenCap',
  ASSISTANT_CLASSIFIER_UNAVAILABLE: 'values.blockReason.classifierUnavailable',
  TURN_CAP: 'values.blockReason.turnCap',
};

export function evidencePreviewDetailText(i18n: I18nPort, code: string): string {
  i18n.lang();
  const suffix = Object.hasOwn(PREVIEW_DETAIL_KEYS, code) ? PREVIEW_DETAIL_KEYS[code] : undefined;
  const key = suffix === undefined ? '' : `evidencePanel.detail.${suffix}`;
  return key !== '' && i18n.has(key) ? i18n.t(key) : code;
}

const CREDENTIAL_SCOPE_KEYS: Readonly<Record<string, string>> = {
  STUDENT: 'student',
  COURSE: 'course',
  SYSTEM: 'system',
};

/**
 * Whose key paid for an AI answer, in words (student, course or platform key). A code the catalog
 * does not know yields `null`, so the screens show nothing instead of a raw wire value.
 */
export function evidenceCredentialScopeText(i18n: I18nPort, scope: string): string | null {
  i18n.lang();
  const suffix = Object.hasOwn(CREDENTIAL_SCOPE_KEYS, scope)
    ? CREDENTIAL_SCOPE_KEYS[scope]
    : undefined;
  const key = suffix === undefined ? '' : `evidencePanel.detail.values.credentialScope.${suffix}`;
  return key !== '' && i18n.has(key) ? i18n.t(key) : null;
}

const SKIPPED_KEY_REASONS: ReadonlySet<string> = new Set([
  'provider_not_admitted',
  'no_model_for_function',
  'suspended',
  'failing',
  'quota_cooldown',
  'retention_not_allowed',
]);

/**
 * One skipped student key in words ("The Gemini key was skipped: the course does not admit that
 * provider"). A reason the catalog does not know leaves the sentence without it. It only ever
 * reads the provider and the reason: never the key nor its mask.
 */
export function evidenceSkippedKeyText(i18n: I18nPort, skipped: EvidenceSkippedKey): string {
  i18n.lang();
  // Provider ids are dynamic (`api-groq-com`): only a plain word is capitalized, an id is shown as is.
  const provider = /^[a-z]+$/.test(skipped.provider)
    ? skipped.provider.charAt(0).toUpperCase() + skipped.provider.slice(1)
    : skipped.provider;
  const reasonKey = `evidencePanel.detail.values.skippedKeyReason.${skipped.reason}`;
  return SKIPPED_KEY_REASONS.has(skipped.reason) && i18n.has(reasonKey)
    ? i18n.t('evidencePanel.timeline.preview.skippedKey', {
        provider,
        reason: i18n.t(reasonKey),
      })
    : i18n.t('evidencePanel.timeline.preview.skippedKeyNoReason', { provider });
}

/**
 * How the intent classifier went, in words, only when it did not go well: UNAVAILABLE ("not
 * classified") and UNREADABLE ("intent unreadable, the filter was applied"). OK, absent or an
 * unknown status yield `null`.
 */
export function evidenceClassifierStatusText(i18n: I18nPort, status: string): string | null {
  i18n.lang();
  const key = `evidencePanel.detail.values.classifierStatus.${status}`;
  return (status === 'UNAVAILABLE' || status === 'UNREADABLE') && i18n.has(key)
    ? i18n.t(key)
    : null;
}

/** The assistance level of a step in words, or the code as the backend sent it when unknown. */
export function evidenceAssistanceText(i18n: I18nPort, assistance: string): string {
  i18n.lang();
  const key = `evidencePanel.detail.values.assistance.${assistance}`;
  return ['SOCRATIC_TUTOR', 'ASSISTED', 'AGENT'].includes(assistance) && i18n.has(key)
    ? i18n.t(key)
    : assistance;
}

/** A token cap block in one line: what was used, the cap and the assistance level. */
export function evidenceTokenCapText(i18n: I18nPort, cap: EvidenceTokenCap): string {
  i18n.lang();
  return i18n.t('evidencePanel.timeline.preview.tokenCap', {
    used: cap.usedTokens,
    cap: cap.capTokens,
    level: evidenceAssistanceText(i18n, cap.assistance),
  });
}

const VALUE_KEYS: Readonly<Record<string, Readonly<Record<string, string>>>> = {
  source: {
    APP: 'app',
    AGENT: 'agent',
    IDE: 'ide',
    RUNNER: 'runner',
    SERVER: 'server',
    GIT_PROXY: 'gitProxy',
    TUTOR: 'tutor',
    AI_PROXY: 'aiProxy',
    RUN_OBSERVER: 'runObserver',
    EVENTS: 'events',
    BATCHES: 'batches',
    GAPS: 'gaps',
    GAP_RECONCILIATIONS: 'gapReconciliations',
    SESSIONS: 'sessions',
    EVIDENCE_STORE: 'evidenceStore',
  },
  chain: { OK: 'ok', BREAK: 'break', UNKNOWN: 'unknown' },
  anchor: { VERIFIED: 'verified', MISMATCH: 'mismatch', UNANCHORED: 'unanchored' },
  session: {
    ACTIVE: 'active',
    ENDED: 'ended',
    EXPIRED: 'expired',
    REVOKED: 'revoked',
    SUPERSEDED: 'superseded',
  },
  capture: { ACTIVE: 'active', INTERRUPTED: 'interrupted' },
  component: {
    AGENT: 'agent',
    IDE: 'editor',
    FS: 'files',
    FILE_WATCHER: 'files',
    FILESYSTEM: 'files',
    PTY: 'terminal',
    EDITOR: 'editor',
    CLIPBOARD: 'clipboard',
    RUNNER: 'runner',
    TERMINAL: 'terminal',
    BUFFER: 'buffer',
  },
  reason: {
    BACKPRESSURE: 'backpressure',
    DISK_FULL: 'diskFull',
    IO_ERROR: 'ioError',
    PERMISSION_DENIED: 'permissionDenied',
    PROCESS_EXITED: 'processExited',
    BUFFER_OVERFLOW: 'bufferOverflow',
    NETWORK_UNAVAILABLE: 'networkUnavailable',
  },
  severity: {
    INFO: 'info',
    REVIEW: 'review',
    LOW: 'low',
    MEDIUM: 'medium',
    HIGH: 'high',
    WARNING: 'warning',
    CRITICAL: 'critical',
  },
  gap: { RECONCILED: 'reconciled', UNEXPLAINED: 'unexplained' },
};

export function evidenceValueText(i18n: I18nPort, family: string, code: string): string {
  const values = Object.hasOwn(VALUE_KEYS, family) ? VALUE_KEYS[family] : undefined;
  const suffix = values && Object.hasOwn(values, code) ? values[code] : undefined;
  return evidenceText(i18n, `evidencePanel.catalog.values.${family}.${suffix ?? 'unknown'}`);
}
