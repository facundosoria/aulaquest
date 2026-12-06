import type { GenericIconName } from '@2026-p4-fe/ui';

import type { I18nParams } from '../../../../../../core/i18n/i18n.models';
import type { I18nPort } from '../../../../../../core/i18n/i18n.port';
import type {
  EvidenceMoment,
  EvidenceMomentActor,
  EvidencePhase,
} from '../../data-access/evidence-moments.models';
import { evidenceEventText, evidencePreviewDetailText } from '../../evidence-catalog';
import type { TimelineItem } from '../../evidence-panel.models';

const LIST = 'evidencePanel.explorer.list';
const DURATION = 'evidencePanel.process.stats.duration';

/** A focus loss shorter than this is told as a momentary window switch. */
const MOMENTARY_FOCUS_MS = 2000;

/** Time away from the app that a phase description mentions. */
const AWAY_MENTION_MS = 60_000;

/** A piece of text and whether the search matched it. */
export interface EvidenceTextPart {
  readonly text: string;
  readonly match: boolean;
}

/** A file path split in its folder (with the trailing slash) and its file name. */
export function splitPath(path: string): { readonly dir: string; readonly name: string } {
  const slash = path.lastIndexOf('/');
  return slash < 0
    ? { dir: '', name: path }
    : { dir: path.slice(0, slash + 1), name: path.slice(slash + 1) };
}

/**
 * Splits a text around the first match of the search, so the template can wrap it in `<mark>`.
 * @param text the text to show
 * @param query the search text, in any case
 */
export function highlightParts(text: string, query: string): readonly EvidenceTextPart[] {
  const needle = query.trim().toLowerCase();
  const at = needle ? text.toLowerCase().indexOf(needle) : -1;
  if (at < 0) return [{ text, match: false }];
  const parts: EvidenceTextPart[] = [];
  if (at > 0) parts.push({ text: text.slice(0, at), match: false });
  parts.push({ text: text.slice(at, at + needle.length), match: true });
  if (at + needle.length < text.length) {
    parts.push({ text: text.slice(at + needle.length), match: false });
  }
  return parts;
}

/** Translates the `One` / `Many` variant of a key for a count; `{{ count }}` is always filled. */
export function pluralText(
  i18n: I18nPort,
  base: string,
  count: number,
  params: I18nParams = {},
): string {
  return i18n.t(`${base}${count === 1 ? 'One' : 'Many'}`, { ...params, count });
}

/** A length of time as a person says it: "7 min 52 s", "15 s", "1 h 3 min". */
export function formatMomentDuration(i18n: I18nPort, ms: number): string {
  if (ms < 1000) return i18n.t(`${LIST}.duration.underSecond`);
  const total = Math.round(ms / 1000);
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  const seconds = total % 60;
  if (hours > 0) return i18n.t(`${DURATION}.hours`, { hours, minutes });
  if (minutes > 0) return i18n.t(`${DURATION}.minutes`, { minutes, seconds });
  return i18n.t(`${DURATION}.seconds`, { seconds });
}

/** Who did what the moment tells, as the professor reads it. */
export function momentActorLabel(i18n: I18nPort, actor: EvidenceMomentActor): string {
  return i18n.t(`${LIST}.actors.${actor}`);
}

/** The icon of a moment: its kind decides, and a few event types refine it. */
export function momentIcon(moment: EvidenceMoment): GenericIconName {
  const type = moment.primary?.type ?? '';
  if (type === 'ATTEMPT_FROZEN' || type === 'EGRESS_BLOCKED' || type === 'AI_POLICY_DENIED') {
    return 'lock';
  }
  if (type === 'IDE_AI_SETTINGS_CHANGED') return 'sliders';
  switch (moment.kind) {
    case 'turn':
      return 'chat';
    case 'aiEvent':
      return 'bot';
    case 'agentReads':
      return 'eye';
    case 'agentEdit':
      return 'edit';
    case 'fileChange':
    case 'starterLoad':
      return 'folder';
    case 'editorInput':
    case 'fileSnapshot':
      return 'copy';
    case 'command':
      return 'terminal';
    case 'preview':
      return 'globe';
    case 'focusAway':
    case 'focusEvent':
      return 'logout';
    case 'push':
      return 'upload';
    case 'gap':
    case 'heartbeats':
      return 'clock';
    case 'session':
      return 'play';
  }
}

/** The duration a focus moment lasted, from its facts or its bounds. */
function awayMs(moment: EvidenceMoment): number {
  return moment.facts.durationMs ?? Math.max(0, moment.endMs - moment.startMs);
}

/** What kind of moment it is: "Pedido 2 al agente", "Edición del agente", the event name... */
export function momentKindLabel(i18n: I18nPort, moment: EvidenceMoment): string {
  const kinds = `${LIST}.kinds`;
  const named = (): string =>
    moment.primary
      ? evidenceEventText(i18n, moment.primary.type)
      : i18n.t(`${kinds}.${moment.kind}`);
  switch (moment.kind) {
    case 'turn':
      return i18n.t(`${kinds}.turn`, { n: moment.turnNumber ?? '' });
    case 'aiEvent':
    case 'editorInput':
    case 'preview':
    case 'focusEvent':
    case 'session':
      return named();
    case 'command': {
      const byAgent =
        moment.facts.launchedBy === 'AGENT' ||
        (moment.facts.launchedBy === null && moment.actor === 'agent');
      const run = moment.facts.runKind;
      return run
        ? i18n.t(`${kinds}.${byAgent ? 'runByAgent' : 'runByStudent'}`, {
            run: evidencePreviewDetailText(i18n, run),
          })
        : i18n.t(`${kinds}.${byAgent ? 'commandAgent' : 'commandStudent'}`);
    }
    default:
      return i18n.t(`${kinds}.${moment.kind}`);
  }
}

/** The file name of a moment that is about a file, else null. */
function fileNameOf(moment: EvidenceMoment): string | null {
  const fileKinds = ['agentEdit', 'fileChange', 'fileSnapshot'];
  return fileKinds.includes(moment.kind) && moment.subject ? splitPath(moment.subject).name : null;
}

/**
 * The title of a moment as plain text: the file name of a file, the command of a command, the
 * question of a turn between quotes, the duration of an absence, or the event name.
 */
export function momentTitle(i18n: I18nPort, moment: EvidenceMoment): string {
  const titles = `${LIST}.titles`;
  switch (moment.kind) {
    case 'turn':
      return moment.subject ? `“${moment.subject}”` : momentKindLabel(i18n, moment);
    case 'agentEdit':
    case 'fileChange':
    case 'fileSnapshot':
      return fileNameOf(moment) ?? momentKindLabel(i18n, moment);
    case 'command':
      return moment.subject ?? momentKindLabel(i18n, moment);
    case 'focusAway': {
      const ms = awayMs(moment);
      return ms < MOMENTARY_FOCUS_MS
        ? i18n.t(`${titles}.focusBrief`)
        : i18n.t(`${titles}.focusAway`, { duration: formatMomentDuration(i18n, ms) });
    }
    case 'agentReads':
      return pluralText(i18n, `${titles}.agentReads`, moment.facts.count ?? moment.events.length);
    case 'starterLoad':
      return i18n.t(`${titles}.starterLoad`);
    case 'gap':
      return i18n.t(`${titles}.gap`, {
        duration: formatMomentDuration(i18n, Math.max(0, moment.endMs - moment.startMs)),
      });
    case 'heartbeats':
      return i18n.t(`${titles}.heartbeats`);
    default:
      return moment.primary
        ? evidenceEventText(i18n, moment.primary.type)
        : momentKindLabel(i18n, moment);
  }
}

/** The folder line shown under a title, in monospace; null when there is none. */
export function momentFolder(moment: EvidenceMoment): string | null {
  if (!moment.subject) return null;
  if (fileNameOf(moment) !== null) return splitPath(moment.subject).dir || null;
  return moment.kind === 'editorInput' ? moment.subject : null;
}

/** Whether the event has anything the professor can open (an erased one still has its notice). */
export function isDetailOpenable(item: TimelineItem): boolean {
  return item.payloadErased || item.payloadAvailable;
}

/** The name of a stretch of the attempt. */
export function phaseTitle(i18n: I18nPort, phase: EvidencePhase): string {
  return i18n.t(`${LIST}.phases.${phase.kind}`, { n: phase.turnNumber ?? '' });
}

/**
 * What happened in a stretch, told from its moments: the accepted edits, the runs, how the
 * request ended; or how long it lasted with no edits or runs, and the time spent outside the app.
 */
export function describePhase(
  i18n: I18nPort,
  phase: EvidencePhase,
  moments: readonly EvidenceMoment[],
): string {
  const desc = `${LIST}.desc`;
  if (phase.kind === 'start') return i18n.t(`${desc}.start`);
  if (phase.kind === 'delivery') return i18n.t(`${desc}.delivery`);
  const inside = moments.filter(moment => moment.phaseId === phase.id);
  const runs = inside.filter(moment => moment.kind === 'command').length;
  const turn = inside.find(moment => moment.kind === 'turn');
  if (phase.kind === 'turn' && turn) {
    const edits = inside.filter(
      moment => moment.kind === 'agentEdit' && moment.facts.resolution === 'ACCEPTED',
    ).length;
    const reads =
      turn.facts.reads ??
      inside
        .filter(moment => moment.kind === 'agentReads')
        .reduce((sum, moment) => sum + (moment.facts.count ?? moment.events.length), 0);
    const did: string[] = [];
    if (edits > 0) did.push(pluralText(i18n, `${desc}.edits`, edits));
    if (runs > 0) did.push(pluralText(i18n, `${desc}.runs`, runs));
    if (did.length === 0) {
      did.push(
        reads > 0 ? pluralText(i18n, `${desc}.readOnly`, reads) : i18n.t(`${desc}.noActions`),
      );
    }
    const endings: Readonly<Record<string, string>> = {
      end: 'ended',
      error: 'endedError',
      cap: 'endedCap',
      cancelled: 'endedCancelled',
    };
    const ending = turn.facts.turnReason ? endings[turn.facts.turnReason] : undefined;
    if (ending) did.push(i18n.t(`${desc}.${ending}`));
    return `${did.join(' · ')}.`;
  }
  const edits = inside.filter(moment =>
    ['agentEdit', 'fileChange', 'editorInput'].includes(moment.kind),
  ).length;
  const away = inside
    .filter(moment => moment.kind === 'focusAway')
    .reduce((sum, moment) => sum + awayMs(moment), 0);
  const parts = [
    i18n.t(`${desc}.${edits + runs === 0 ? 'idle' : 'active'}`, {
      duration: formatMomentDuration(i18n, Math.max(0, phase.endMs - phase.startMs)),
    }),
  ];
  if (away > AWAY_MENTION_MS) {
    parts.push(i18n.t(`${desc}.away`, { duration: formatMomentDuration(i18n, away) }));
  }
  return `${parts.join(' · ')}.`;
}
