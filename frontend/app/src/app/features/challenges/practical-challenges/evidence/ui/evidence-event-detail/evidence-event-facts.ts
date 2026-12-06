import type { GenericDataItem } from '@2026-p4-fe/ui';

import type { EventDetail } from '../../evidence-event-detail.state';

/** What the facts builder needs from the component: translation and timestamp formatting. */
export interface EventFactsContext {
  /** Translates a key; the caller has already read the language signal. */
  readonly t: (key: string, params?: Record<string, string | number>) => string;
  /** Whether the dictionary has the key. */
  readonly has: (key: string) => boolean;
  /** Formats a backend instant for display. */
  readonly time: (value: string) => string;
}

/** One label and value the professor reads; a fact the payload does not carry has no row. */
export interface EventFactRow {
  readonly label: string;
  readonly value: string;
  /** Whether the value is a path, a command or an identifier, shown in the mono font. */
  readonly mono?: boolean;
}

/** The facts view of one event: its rows, a note and the collapsed technical detail. */
export interface EventFacts {
  readonly rows: readonly EventFactRow[];
  /** Hashes and digests, collapsed by default. */
  readonly technical: GenericDataItem[];
  /** Why the event is not what it looks like, when it needs saying. */
  readonly note?: string;
  /** The turn of the agent this event belongs to, to link its conversation. */
  readonly turnId?: string;
}

const ROOT = 'evidencePanel.detail.families.facts';

/** Characters of a commit or device identifier worth reading. */
const SHORT_ID_LENGTH = 8;

/** Shortens an identifier to what a person can compare. */
const shortId = (value: string): string => value.slice(0, SHORT_ID_LENGTH);

/**
 * Builds the rows of the views that list facts (every kind but the ones with their own template).
 * A kind without facts, such as `fields`, returns null.
 * @param detail the per-type view model
 * @param ctx translation and formatting
 * @returns the facts, or null when the kind has its own template
 */
export function eventFacts(detail: EventDetail, ctx: EventFactsContext): EventFacts | null {
  const label = (key: string): string => ctx.t(`${ROOT}.labels.${key}`);

  /** A value that is an enum code: translated when known, as sent when not. */
  const enumText = (group: string, code: string): string =>
    ctx.has(`${ROOT}.values.${group}.${code}`) ? ctx.t(`${ROOT}.values.${group}.${code}`) : code;

  const yesNo = (value: boolean): string =>
    ctx.t(value ? 'evidencePanel.detail.values.yes' : 'evidencePanel.detail.values.no');

  const duration = (ms: number): string =>
    ctx.t('evidencePanel.detail.values.milliseconds', { value: ms });

  const lines = (added: number | undefined, removed: number | undefined): string | undefined =>
    (added ?? 0) + (removed ?? 0) > 0
      ? ctx.t('evidencePanel.detail.values.linesChanged', {
          added: added ?? 0,
          removed: removed ?? 0,
        })
      : undefined;

  /** Drops the rows whose value the payload does not carry. */
  const present = (
    rows: readonly (readonly [string, string | undefined, boolean?])[],
  ): EventFactRow[] =>
    rows.flatMap(([key, value, mono]): EventFactRow[] =>
      value === undefined || value === ''
        ? []
        : [{ label: label(key), value, ...(mono ? { mono: true } : {}) }],
    );

  const technical = (items: readonly { key: string; value: string }[]): GenericDataItem[] =>
    items.map(item => ({ key: item.key, label: item.key, value: item.value, wide: true }));

  switch (detail.kind) {
    case 'ai-tool-call':
      return {
        rows: present([
          ['tool', detail.toolName, true],
          ['toolKind', detail.toolKind ? enumText('toolKind', detail.toolKind) : undefined],
          ['path', detail.path, true],
          ['command', detail.command, true],
          ['linesChanged', lines(detail.linesAdded, detail.linesRemoved)],
          ['allowed', detail.allowed === undefined ? undefined : yesNo(detail.allowed)],
        ]),
        technical: technical(detail.technical),
        turnId: detail.turnId,
      };
    case 'ai-turn-finished':
      return {
        rows: present([
          ['steps', detail.steps?.toString()],
          ['toolCalls', detail.toolCalls?.toString()],
          ['duration', detail.durationMs === undefined ? undefined : duration(detail.durationMs)],
          ['promptTokens', detail.promptTokens ? detail.promptTokens.toString() : undefined],
          [
            'completionTokens',
            detail.completionTokens ? detail.completionTokens.toString() : undefined,
          ],
          ['reason', detail.reason ? enumText('turnEnd', detail.reason) : undefined],
        ]),
        technical: [],
        turnId: detail.turnId,
      };
    case 'agent-edit':
      return {
        rows: present([
          ['path', detail.path, true],
          ['linesChanged', lines(detail.linesAdded, detail.linesRemoved)],
          ['linesKept', detail.linesKept?.toString()],
          ['resolution', detail.resolution ? enumText('resolution', detail.resolution) : undefined],
          [
            'hunks',
            detail.hunksAccepted === undefined && detail.hunksRejected === undefined
              ? undefined
              : ctx.t(`${ROOT}.values.hunks`, {
                  accepted: detail.hunksAccepted ?? 0,
                  rejected: detail.hunksRejected ?? 0,
                }),
          ],
          [
            'linesRemovedAgain',
            detail.linesRemovedAgain === undefined
              ? undefined
              : detail.linesRemovedAgain.toString(),
          ],
          [
            'revertedVia',
            detail.revertedVia ? enumText('revertVia', detail.revertedVia) : undefined,
          ],
        ]),
        technical: technical(detail.technical),
        turnId: detail.turnId,
      };
    case 'ai-settings':
      return {
        rows: present([
          ['setting', detail.settingKey, true],
          ['scope', detail.scope ? enumText('scope', detail.scope) : undefined],
          ['change', ctx.t(`${ROOT}.values.${detail.changed ? 'changed' : 'unchanged'}`)],
        ]),
        technical: technical(detail.technical),
        note: ctx.t(`${ROOT}.notes.aiSettings`),
      };
    case 'ai-rejected':
      return {
        rows: present([
          ['reason', detail.reasonCode ? enumText('rejectReason', detail.reasonCode) : undefined],
        ]),
        technical: [],
      };
    case 'tutor-interaction':
      return {
        rows: present([
          ['modality', detail.modality],
          ['outcome', detail.outcome],
          ['risk', detail.risk],
        ]),
        technical: [],
      };
    case 'session':
      return {
        rows: present([
          ['os', detail.os],
          ['appVersion', detail.appVersion],
          ['device', detail.deviceKeyId ? shortId(detail.deviceKeyId) : undefined, true],
          ['reason', detail.reason ? enumText('sessionReason', detail.reason) : undefined],
          ['actor', detail.actor, true],
          [
            'previousState',
            detail.previousState ? enumText('liveness', detail.previousState) : undefined,
          ],
          ['newState', detail.newState ? enumText('liveness', detail.newState) : undefined],
          ['during', detail.during ? enumText('quitDuring', detail.during) : undefined],
          ['quitAt', detail.quitAt ? ctx.time(detail.quitAt) : undefined],
          [
            'deviceChanged',
            detail.deviceChanged === undefined ? undefined : yesNo(detail.deviceChanged),
          ],
        ]),
        technical: [],
      };
    case 'heartbeat':
      return {
        rows: present([
          [
            'interval',
            detail.intervalSec === undefined
              ? undefined
              : ctx.t(`${ROOT}.values.seconds`, { value: detail.intervalSec }),
          ],
          ['buffered', detail.bufferedEvents?.toString()],
        ]),
        technical: [],
        note: ctx.t(`${ROOT}.notes.heartbeat`),
      };
    case 'attempt-frozen':
      return {
        rows: present([
          ['mode', detail.mode ? enumText('freezeMode', detail.mode) : undefined],
          ['commit', detail.submittedSha ? shortId(detail.submittedSha) : undefined, true],
          ['frozenAt', detail.frozenAt ? ctx.time(detail.frozenAt) : undefined],
        ]),
        technical: [],
      };
    case 'git-fetch':
      return { rows: [], technical: [], note: ctx.t(`${ROOT}.notes.gitFetch`) };
    case 'consent':
      return {
        rows: present([
          ['consentVersion', detail.consentVersion],
          ['acceptedAt', detail.acceptedAt ? ctx.time(detail.acceptedAt) : undefined],
        ]),
        technical: technical(detail.technical),
      };
    case 'capture-health':
      return {
        rows: present([
          [
            'component',
            detail.component ? enumText('captureComponent', detail.component) : undefined,
          ],
          ['reason', detail.reason ? enumText('captureReason', detail.reason) : undefined],
          ['count', detail.count?.toString()],
          ['outageStart', detail.outageStart ? ctx.time(detail.outageStart) : undefined],
          ['outageEnd', detail.outageEnd ? ctx.time(detail.outageEnd) : undefined],
          ['cause', detail.cause ? enumText('bufferCause', detail.cause) : undefined],
          ['patterns', detail.patternIds?.length ? detail.patternIds.join(', ') : undefined, true],
        ]),
        technical: [],
      };
    case 'integrity-verdict':
      return {
        rows: [
          ...present([
            ['day', detail.day],
            ['gapKind', detail.gapKind ? enumText('gapKind', detail.gapKind) : undefined],
            [
              'verdict',
              detail.verdict
                ? enumText(detail.event === 'gapVerdict' ? 'gapStatus' : 'verdict', detail.verdict)
                : undefined,
            ],
            [
              'reason',
              detail.reason
                ? enumText(
                    detail.event === 'payloadErased' ? 'erasureReason' : 'rejectionReason',
                    detail.reason,
                  )
                : undefined,
            ],
            [
              'seqRange',
              detail.firstSeq !== undefined && detail.lastSeq !== undefined
                ? `${detail.firstSeq}–${detail.lastSeq}`
                : undefined,
            ],
            ['actor', detail.actorId, true],
            ['erasedAt', detail.erasedAt ? ctx.time(detail.erasedAt) : undefined],
            ['erasedCount', detail.erasedCount?.toString()],
          ]),
          ...detail.counts.map(count => ({ label: count.key, value: String(count.value) })),
        ],
        technical: technical(detail.technical),
      };
    case 'focus':
      return {
        rows: detail.gained
          ? present([
              ['leftAt', detail.lostAt ? ctx.time(detail.lostAt) : undefined],
              ['returnedAt', detail.observedAt ? ctx.time(detail.observedAt) : undefined],
              [
                'timeAway',
                detail.durationMs === undefined ? undefined : duration(detail.durationMs),
              ],
            ])
          : present([['leftAt', detail.observedAt ? ctx.time(detail.observedAt) : undefined]]),
        technical: [],
      };
    case 'environment':
      return {
        rows: present([
          ['os', detail.os],
          ['docker', detail.dockerVersion],
          ['appVersion', detail.appVersion],
        ]),
        technical: technical(detail.technical),
      };
    case 'editor-insertion':
      return {
        rows: present([
          ['file', detail.file, true],
          ['lines', detail.lines?.toString()],
          ['characters', detail.characters?.toString()],
        ]),
        technical: [],
      };
    default:
      return null;
  }
}
