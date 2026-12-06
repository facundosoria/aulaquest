import type {
  EvidenceFlag,
  EvidenceGap,
  EvidenceSession,
  TimelineItem,
} from '../evidence-panel.models';
import {
  STARTER_LOAD_WINDOW_MS,
  isStarterLoad,
  isTechnicalEvent,
} from '../evidence-technical-events';
import type { SessionStarts } from '../evidence-technical-events';
import type { AiUsage } from './evidence-ai-usage';
import type {
  EvidenceMoment,
  EvidenceMomentActor,
  EvidenceMomentCategory,
  EvidenceMomentCategoryFilter,
  EvidenceMomentCounts,
  EvidenceMomentFacts,
  EvidenceMomentFilters,
  EvidenceMomentKind,
  EvidencePhase,
  EvidenceProcessModel,
  EvidenceProcessStats,
} from './evidence-moments.models';
import { evidenceSignalCategory } from './evidence-review-signals';

/** Everything the process explorer needs to derive its moments, phases and figures. */
export interface EvidenceProcessInput {
  /** The full snapshot, in time order. */
  readonly items: readonly TimelineItem[];
  readonly gaps: readonly EvidenceGap[];
  readonly sessions: readonly EvidenceSession[];
  readonly flags: readonly EvidenceFlag[];
  readonly aiUsage: AiUsage | null;
  /** For an open session. */
  readonly nowMs: number;
}

/** How far from its resolution the file change an accepted edit wrote may land. */
const EDIT_FILE_CHANGE_WINDOW_MS = 10_000;
/** How long after a terminal command the run it started may report its start. */
const RUN_START_WINDOW_MS = 5_000;
const READ_KINDS: ReadonlySet<string> = new Set(['READ', 'LIST', 'SEARCH']);
/** Tool names of the reads recorded before the tool call carried its kind. */
const READ_TOOLS: ReadonlySet<string> = new Set([
  'read_file',
  'list_dir',
  'grep_search',
  'file_search',
  'search_files',
  'semantic_search',
]);
const EDITOR_INPUT_TYPES: ReadonlySet<string> = new Set([
  'EDITOR_PASTE',
  'EDITOR_COPY',
  'EDITOR_INSERTION',
]);
const PREVIEW_PREFIXES: readonly string[] = ['PREVIEW_', 'DEVTOOLS_', 'BROWSER_CONSOLE_'];
/** Events of the AI that belong to no turn: they are listed on their own. */
const STUDENT_AI_EVENT_TYPES: ReadonlySet<string> = new Set(['IDE_AI_SETTINGS_CHANGED']);
const SERVER_AI_EVENT_TYPES: ReadonlySet<string> = new Set(['AI_POLICY_DENIED', 'AI_REJECTED']);
const AGENT_AI_EVENT_TYPES: ReadonlySet<string> = new Set([
  'AI_REQUEST',
  'AI_RESPONSE',
  'AI_TOOL_CALL',
  'AI_TURN_FINISHED',
  'AGENT_EDIT_REVERTED',
  'TUTOR_INTERACTION',
]);
const AGENT_FILE_EVENT_TYPES: ReadonlySet<string> = new Set([
  'AGENT_EDIT_PROPOSED',
  'AGENT_EDIT_RESOLVED',
]);
const ALWAYS_TECHNICAL_SESSION_TYPES: ReadonlySet<string> = new Set([
  'ENV_REPORTED',
  'REDACTION_APPLIED',
]);
const SERVER_SESSION_TYPES: ReadonlySet<string> = new Set([
  'SESSION_CONSENT_RECORDED',
  'SESSION_STARTED',
  'ATTEMPT_FROZEN',
]);
const STUDENT_SESSION_TYPES: ReadonlySet<string> = new Set(['SESSION_REVOKED', 'SESSION_ENDED']);
const REVIEW_CATEGORIES: ReadonlySet<string> = new Set(['REVIEW_SIGNAL', 'EVIDENCE_INTEGRITY']);
const NO_FACTS: EvidenceMomentFacts = {
  addedLines: null,
  removedLines: null,
  durationMs: null,
  operation: null,
  resolution: null,
  launchedBy: null,
  runKind: null,
  finished: null,
  count: null,
  steps: null,
  toolCalls: null,
  edits: null,
  commands: null,
  reads: null,
  turnReason: null,
};

/** One timeline item with its instant and its place in the time order. */
interface Entry {
  readonly item: TimelineItem;
  readonly ms: number;
  readonly ord: number;
}

/** A moment still missing its phase and the figures derived from its events. */
interface Draft {
  readonly kind: EvidenceMomentKind;
  readonly category: EvidenceMomentCategory;
  readonly actor: EvidenceMomentActor;
  readonly events: readonly Entry[];
  readonly primary: Entry | null;
  readonly technical: boolean;
  readonly subject: string | null;
  readonly turnId: string | null;
  readonly turnNumber: number | null;
  readonly child: boolean;
  readonly facts: Partial<EvidenceMomentFacts>;
  readonly id?: string;
  readonly startMs?: number;
  readonly endMs?: number;
  readonly gap?: EvidenceGap;
  readonly flagCodes?: readonly string[];
}

type DraftInit = Pick<Draft, 'kind' | 'category' | 'actor' | 'events'> & Partial<Draft>;

interface Context {
  readonly entries: readonly Entry[];
  readonly byType: ReadonlyMap<string, readonly Entry[]>;
  readonly byCall: ReadonlyMap<string, readonly Entry[]>;
  readonly claimed: Set<Entry>;
  readonly starts: SessionStarts;
  /** Where each session ends: its end, or the current instant while it is still open. */
  readonly ends: ReadonlyMap<string, number>;
  readonly lastMs: number;
}

/** The end of each session; an open one counts up to `nowMs`. */
function sessionEndsOf(
  sessions: readonly EvidenceSession[],
  nowMs: number,
): ReadonlyMap<string, number> {
  const ends = new Map<string, number>();
  for (const session of sessions) {
    const end = session.endedAt === null ? nowMs : Date.parse(session.endedAt);
    if (Number.isFinite(end)) ends.set(session.sessionId, end);
  }
  return ends;
}

/** Where a focus loss still open stops: the last event read, never past the end of its session. */
function openLossEnd(
  lostMs: number,
  session: string,
  ends: ReadonlyMap<string, number>,
  lastMs: number,
): number {
  return Math.max(lostMs, Math.min(lastMs, ends.get(session) ?? lastMs));
}

/** A request to the AI with the events that make its turn. */
interface TurnPlan {
  readonly turnId: string | null;
  readonly events: Entry[];
  readonly calls: Entry[];
  number: number;
}

interface TurnOf {
  readonly turnId: string | null;
  readonly turnNumber: number;
}

const byOrd = (left: Entry, right: Entry): number => left.ord - right.ord;

function draft(init: DraftInit): Draft {
  return {
    primary: init.events[0] ?? null,
    technical: false,
    subject: null,
    turnId: null,
    turnNumber: null,
    child: false,
    facts: {},
    ...init,
  };
}

function toolKindOf(item: TimelineItem): string | null {
  if (item.type !== 'AI_TOOL_CALL') return null;
  const kind = item.preview?.toolKind;
  if (kind) return kind;
  return READ_TOOLS.has(item.preview?.detail ?? '') ? 'READ' : null;
}

function finiteOrNull(value: number | null | undefined): number | null {
  return typeof value === 'number' && Number.isFinite(value) ? value : null;
}

function free(ctx: Context, type: string): Entry[] {
  return (ctx.byType.get(type) ?? []).filter(entry => !ctx.claimed.has(entry));
}

/** Claims the entries for one moment and returns them in time order; claimed ones are skipped. */
function take(ctx: Context, entries: readonly (Entry | null | undefined)[]): Entry[] {
  const taken: Entry[] = [];
  for (const entry of entries) {
    if (entry && !ctx.claimed.has(entry)) {
      ctx.claimed.add(entry);
      taken.push(entry);
    }
  }
  return taken.sort(byOrd);
}

function sameCommand(left: string | null, right: string | null): boolean {
  return !!left && !!right && (left === right || left.includes(right) || right.includes(left));
}

function launcherMatches(entry: Entry, by: string | null): boolean {
  const launched = entry.item.preview?.launchedBy ?? null;
  return by === null || launched === null || launched === by;
}

/** Folds the run a command started: its start, its end and the output that followed. */
function buildCommand(
  ctx: Context,
  call: Entry | null,
  pty: Entry | null,
  turn: TurnOf | null,
): Draft | null {
  const anchor = pty ?? call;
  if (!anchor) return null;
  const subject = pty?.item.preview?.subject ?? call?.item.preview?.subject ?? null;
  const by =
    pty?.item.preview?.launchedBy ??
    call?.item.preview?.launchedBy ??
    (turn !== null ? 'AGENT' : null);
  const candidates = free(ctx, 'RUN_STARTED').filter(
    entry => entry.ms >= anchor.ms && entry.ms <= anchor.ms + RUN_START_WINDOW_MS,
  );
  const started =
    candidates.find(entry => sameCommand(subject, entry.item.preview?.subject ?? null)) ??
    candidates.find(entry => launcherMatches(entry, by)) ??
    null;
  const finished = started ? findRunFinished(ctx, started) : null;
  const nextCommand = pty ? (ctx.byType.get('PTY_COMMAND') ?? []).find(e => e.ord > pty.ord) : null;
  const outputs = pty
    ? free(ctx, 'PTY_OUTPUT').filter(
        entry => entry.ord > pty.ord && (!nextCommand || entry.ord < nextCommand.ord),
      )
    : [];
  const events = take(ctx, [call, pty, started, finished, ...outputs]);
  const launchedBy = pty?.item.preview?.launchedBy ?? started?.item.preview?.launchedBy ?? by;
  return draft({
    kind: 'command',
    category: 'terminal',
    actor: turn !== null || launchedBy === 'AGENT' ? 'agent' : 'student',
    events,
    primary: pty ?? call,
    technical: turn !== null && !pty,
    subject,
    turnId: turn?.turnId ?? null,
    turnNumber: turn?.turnNumber ?? null,
    child: turn !== null,
    facts: {
      launchedBy: pty?.item.preview?.launchedBy ?? call?.item.preview?.launchedBy ?? launchedBy,
      runKind: started?.item.preview?.detail ?? null,
      finished: started ? finished !== null : null,
      durationMs: started && finished ? Math.max(0, finished.ms - started.ms) : null,
    },
  });
}

function findRunFinished(ctx: Context, started: Entry): Entry | null {
  const subject = started.item.preview?.subject ?? null;
  const detail = started.item.preview?.detail ?? null;
  return (
    free(ctx, 'RUN_FINISHED').find(
      entry =>
        entry.ms >= started.ms &&
        (entry.item.preview?.subject ?? null) === subject &&
        (entry.item.preview?.detail ?? null) === detail,
    ) ?? null
  );
}

/** The agent edit: the call with its proposal, its resolution and the file change it wrote. */
function buildEdit(ctx: Context, call: Entry, turn: TurnOf): Draft {
  const callId = call.item.preview?.toolCallId ?? null;
  const related = (callId ? (ctx.byCall.get(callId) ?? []) : []).filter(
    entry => !ctx.claimed.has(entry),
  );
  const proposed = related.find(entry => entry.item.type === 'AGENT_EDIT_PROPOSED') ?? null;
  const resolved = related.find(entry => entry.item.type === 'AGENT_EDIT_RESOLVED') ?? null;
  const path = call.item.preview?.subject ?? resolved?.item.preview?.subject ?? null;
  const resolution = resolved?.item.preview?.detail ?? null;
  const change =
    resolved && path && resolution !== 'REJECTED' ? closestFileChange(ctx, resolved, path) : null;
  const events = take(ctx, [call, proposed, resolved, change]);
  return draft({
    kind: 'agentEdit',
    category: 'files',
    actor: 'agent',
    events,
    primary: call,
    technical: proposed === null,
    subject: path,
    turnId: turn.turnId,
    turnNumber: turn.turnNumber,
    child: true,
    facts: {
      addedLines: finiteOrNull(call.item.preview?.addedLines),
      removedLines: finiteOrNull(call.item.preview?.removedLines),
      resolution,
      operation: change?.item.preview?.detail ?? null,
      durationMs: proposed && resolved ? Math.max(0, resolved.ms - proposed.ms) : null,
    },
  });
}

/** The file change of the same path closest to the resolution, not taken yet. */
function closestFileChange(ctx: Context, resolved: Entry, path: string): Entry | null {
  let best: Entry | null = null;
  let bestDistance = Number.POSITIVE_INFINITY;
  for (const change of free(ctx, 'FILE_CHANGED')) {
    if (change.item.preview?.subject !== path) continue;
    const distance = Math.abs(change.ms - resolved.ms);
    if (distance <= EDIT_FILE_CHANGE_WINDOW_MS && distance < bestDistance) {
      best = change;
      bestDistance = distance;
    }
  }
  return best;
}

function buildTurnPlans(entries: readonly Entry[]): TurnPlan[] {
  const plans: TurnPlan[] = [];
  const byTurnId = new Map<string, TurnPlan>();
  const planFor = (turnId: string): TurnPlan => {
    const known = byTurnId.get(turnId);
    if (known) return known;
    const plan: TurnPlan = { turnId, events: [], calls: [], number: 0 };
    byTurnId.set(turnId, plan);
    plans.push(plan);
    return plan;
  };
  let openTutor: TurnPlan | null = null;
  for (const entry of entries) {
    const type = entry.item.type;
    const turnId = entry.item.preview?.turnId ?? null;
    if (type === 'AI_REQUEST') {
      if (turnId) {
        openTutor = null;
        planFor(turnId).events.push(entry);
      } else {
        openTutor = { turnId: null, events: [entry], calls: [], number: 0 };
        plans.push(openTutor);
      }
    } else if (type === 'AI_RESPONSE' || type === 'AI_TURN_FINISHED') {
      if (turnId) planFor(turnId).events.push(entry);
      else if (type === 'AI_RESPONSE' && openTutor) openTutor.events.push(entry);
    } else if (type === 'AI_TOOL_CALL' && turnId) {
      planFor(turnId).calls.push(entry);
    }
  }
  const startOf = (plan: TurnPlan): Entry => plan.events[0] ?? plan.calls[0];
  plans.sort(
    (left, right) => startOf(left).ms - startOf(right).ms || startOf(left).ord - startOf(right).ord,
  );
  plans.forEach((plan, index) => (plan.number = index + 1));
  return plans;
}

/** Builds every turn with the reads, edits and commands of the agent under it. */
function buildTurns(ctx: Context, usage: AiUsage | null): Draft[] {
  const usageTurns = new Map((usage?.turns ?? []).map(turn => [turn.turnId, turn] as const));
  const drafts: Draft[] = [];
  for (const plan of buildTurnPlans(ctx.entries)) {
    if (plan.events.length === 0) {
      // A turn recorded only through its tool calls: the first call stands for the turn.
      const first = plan.calls.shift();
      if (!first) continue;
      plan.events.push(first);
    }
    const events = take(ctx, plan.events);
    if (events.length === 0) continue;
    const turn: TurnOf = { turnId: plan.turnId, turnNumber: plan.number };
    const first = events[0];
    const finished = events.find(entry => entry.item.type === 'AI_TURN_FINISHED') ?? null;
    const lastMs = finished?.ms ?? events[events.length - 1].ms;
    if (plan.turnId) {
      const rejected = free(ctx, 'AI_REJECTED').filter(
        entry => entry.ms >= first.ms && entry.ms <= lastMs,
      );
      events.push(...take(ctx, rejected));
      events.sort(byOrd);
    }
    const children = buildTurnChildren(ctx, plan, turn);
    const responses = events.filter(entry => entry.item.type === 'AI_RESPONSE').length;
    const usageTurn = plan.turnId ? usageTurns.get(plan.turnId) : undefined;
    drafts.push(
      draft({
        kind: 'turn',
        category: 'ai',
        actor: usageTurn?.initiator === 'AGENT' ? 'agent' : 'student',
        events,
        primary: events.find(entry => entry.item.type === 'AI_REQUEST') ?? events[0],
        subject: usageTurn?.questionPreview ?? null,
        turnId: plan.turnId,
        turnNumber: plan.number,
        facts: {
          steps: responses > 0 ? responses : finiteOrNull(usageTurn?.steps),
          toolCalls: plan.calls.length,
          edits: children.filter(child => child.kind === 'agentEdit').length,
          commands: children.filter(child => child.kind === 'command').length,
          reads: children
            .filter(child => child.kind === 'agentReads')
            .reduce((sum, child) => sum + (child.facts.count ?? 0), 0),
          turnReason: usageTurn?.reason ?? null,
        },
      }),
      ...children,
    );
  }
  return drafts;
}

function buildTurnChildren(ctx: Context, plan: TurnPlan, turn: TurnOf): Draft[] {
  const children: Draft[] = [];
  let reads: Entry[] = [];
  const flushReads = (): void => {
    if (reads.length === 0) return;
    const events = take(ctx, reads);
    children.push(
      draft({
        kind: 'agentReads',
        category: 'ai',
        actor: 'agent',
        events,
        technical: true,
        subject: events[0].item.preview?.subject ?? null,
        turnId: turn.turnId,
        turnNumber: turn.turnNumber,
        child: true,
        facts: { count: events.length },
      }),
    );
    reads = [];
  };
  for (const call of plan.calls) {
    if (ctx.claimed.has(call)) continue;
    const kind = toolKindOf(call.item);
    if (kind !== null && READ_KINDS.has(kind)) {
      reads.push(call);
      continue;
    }
    flushReads();
    if (kind === 'EDIT') {
      children.push(buildEdit(ctx, call, turn));
    } else if (kind === 'COMMAND') {
      const callId = call.item.preview?.toolCallId ?? null;
      const pty =
        (callId ? (ctx.byCall.get(callId) ?? []) : []).find(
          entry => entry.item.type === 'PTY_COMMAND' && !ctx.claimed.has(entry),
        ) ?? null;
      const command = buildCommand(ctx, call, pty, turn);
      if (command) children.push(command);
    } else {
      children.push(
        draft({
          kind: 'aiEvent',
          category: 'ai',
          actor: 'agent',
          events: take(ctx, [call]),
          technical: true,
          subject: call.item.preview?.subject ?? null,
          turnId: turn.turnId,
          turnNumber: turn.turnNumber,
          child: true,
        }),
      );
    }
  }
  flushReads();
  return children;
}

/** The edits the server derives on delivery: consecutive ones become one moment. */
function buildAppliedEdits(ctx: Context): Draft[] {
  const drafts: Draft[] = [];
  let run: Entry[] = [];
  const flush = (): void => {
    if (run.length === 0) return;
    drafts.push(
      draft({
        kind: 'aiEvent',
        category: 'files',
        actor: 'server',
        events: take(ctx, run),
        facts: { count: run.length },
      }),
    );
    run = [];
  };
  for (const entry of ctx.entries) {
    const type = entry.item.type;
    if (type === 'AGENT_EDIT_APPLIED') run.push(entry);
    else if (!isCaptureBookkeeping(type)) flush();
  }
  flush();
  return drafts;
}

function isCaptureBookkeeping(type: string): boolean {
  return isTechnicalEvent({ type, preview: null });
}

function buildStandaloneCommands(ctx: Context): Draft[] {
  const drafts: Draft[] = [];
  for (const pty of free(ctx, 'PTY_COMMAND')) {
    const command = buildCommand(ctx, null, pty, null);
    if (command) drafts.push(command);
  }
  for (const started of free(ctx, 'RUN_STARTED')) {
    const finished = findRunFinished(ctx, started);
    const launchedBy = started.item.preview?.launchedBy ?? null;
    drafts.push(
      draft({
        kind: 'command',
        category: 'terminal',
        actor: launchedBy === 'AGENT' ? 'agent' : 'student',
        events: take(ctx, [started, finished]),
        primary: started,
        subject: started.item.preview?.subject ?? null,
        facts: {
          launchedBy,
          runKind: started.item.preview?.detail ?? null,
          finished: finished !== null,
          durationMs: finished ? Math.max(0, finished.ms - started.ms) : null,
        },
      }),
    );
  }
  for (const finished of free(ctx, 'RUN_FINISHED')) {
    drafts.push(
      draft({
        kind: 'command',
        category: 'terminal',
        actor: 'student',
        events: take(ctx, [finished]),
        subject: finished.item.preview?.subject ?? null,
        facts: { runKind: finished.item.preview?.detail ?? null, finished: true },
      }),
    );
  }
  for (const output of free(ctx, 'PTY_OUTPUT')) {
    drafts.push(
      draft({
        kind: 'command',
        category: 'terminal',
        actor: 'student',
        events: take(ctx, [output]),
        technical: true,
      }),
    );
  }
  return drafts;
}

/** The starter files loaded when a session opened, as one moment per session. */
function buildStarterLoads(ctx: Context): Draft[] {
  const bySession = new Map<string, Entry[]>();
  for (const entry of free(ctx, 'FILE_CHANGED')) {
    if (!isStarterLoad(entry.item, ctx.starts)) continue;
    bySession.set(entry.item.sessionId, [...(bySession.get(entry.item.sessionId) ?? []), entry]);
  }
  return [...bySession.values()].map(group => {
    const events = take(ctx, group);
    return draft({
      kind: 'starterLoad',
      category: 'files',
      actor: 'system',
      events,
      technical: true,
      facts: {
        count: events.length,
        addedLines: events.reduce((sum, entry) => sum + (entry.item.preview?.addedLines ?? 0), 0),
      },
    });
  });
}

/** Pairs each focus loss with the next gain of its session, as the work profile does. */
function buildFocus(ctx: Context): Draft[] {
  const drafts: Draft[] = [];
  const open = new Map<string, Entry>();
  const loose = (entry: Entry): void => {
    drafts.push(
      draft({
        kind: 'focusEvent',
        category: 'focus',
        actor: 'student',
        events: take(ctx, [entry]),
        technical: true,
      }),
    );
  };
  for (const entry of ctx.entries) {
    const type = entry.item.type;
    if (ctx.claimed.has(entry)) continue;
    const session = entry.item.sessionId;
    if (type === 'APP_FOCUS_LOST') {
      if (open.has(session)) loose(entry);
      else open.set(session, entry);
    } else if (type === 'APP_FOCUS_GAINED') {
      const lost = open.get(session);
      if (!lost) {
        loose(entry);
        continue;
      }
      open.delete(session);
      drafts.push(
        draft({
          kind: 'focusAway',
          category: 'focus',
          actor: 'student',
          events: take(ctx, [lost, entry]),
          primary: lost,
          endMs: entry.ms,
          facts: { durationMs: Math.max(0, entry.ms - lost.ms) },
        }),
      );
    }
  }
  for (const lost of open.values()) {
    const endMs = openLossEnd(lost.ms, lost.item.sessionId, ctx.ends, ctx.lastMs);
    drafts.push(
      draft({
        kind: 'focusAway',
        category: 'focus',
        actor: 'student',
        events: take(ctx, [lost]),
        endMs,
        facts: { durationMs: endMs - lost.ms },
      }),
    );
  }
  return drafts;
}

function buildHeartbeats(ctx: Context): Draft[] {
  const bySession = new Map<string, Entry[]>();
  for (const entry of free(ctx, 'HEARTBEAT')) {
    bySession.set(entry.item.sessionId, [...(bySession.get(entry.item.sessionId) ?? []), entry]);
  }
  return [...bySession.entries()].map(([sessionId, group]) => {
    const events = take(ctx, group);
    return draft({
      kind: 'heartbeats',
      category: 'session',
      actor: 'system',
      events,
      technical: true,
      id: `heartbeats:${sessionId}`,
      facts: { count: events.length },
    });
  });
}

function buildGaps(gaps: readonly EvidenceGap[], flags: readonly EvidenceFlag[]): Draft[] {
  const gapFlagged = flags.some(flag => flag.code === 'UNEXPLAINED_GAP');
  const drafts: Draft[] = [];
  gaps.forEach((gap, index) => {
    if (!gap.fromAt || !gap.toAt) return;
    const startMs = Date.parse(gap.fromAt);
    const endMs = Date.parse(gap.toAt);
    if (!Number.isFinite(startMs) || !Number.isFinite(endMs)) return;
    drafts.push(
      draft({
        kind: 'gap',
        category: 'session',
        actor: 'system',
        events: [],
        primary: null,
        id: `gap:${index}`,
        gap,
        startMs,
        endMs: Math.max(startMs, endMs),
        flagCodes: gap.status === 'UNEXPLAINED' && gapFlagged ? ['UNEXPLAINED_GAP'] : [],
        facts: { durationMs: Math.max(0, endMs - startMs) },
      }),
    );
  });
  return drafts;
}

/** Every event left becomes a moment of its own, by what the event is. */
function buildSingles(ctx: Context): Draft[] {
  const drafts: Draft[] = [];
  for (const entry of ctx.entries) {
    if (ctx.claimed.has(entry)) continue;
    const item = entry.item;
    const type = item.type;
    const preview = item.preview ?? null;
    const subject = preview?.subject ?? null;
    const technical = isTechnicalEvent(item, ctx.starts);
    const events = take(ctx, [entry]);
    if (type === 'FILE_CHANGED') {
      drafts.push(
        draft({
          kind: 'fileChange',
          category: 'files',
          actor: 'student',
          events,
          technical,
          subject,
          facts: {
            addedLines: finiteOrNull(preview?.addedLines),
            removedLines: finiteOrNull(preview?.removedLines),
            operation: preview?.detail ?? null,
          },
        }),
      );
    } else if (type === 'FILE_SNAPSHOT') {
      drafts.push(
        draft({
          kind: 'fileSnapshot',
          category: 'files',
          actor: 'system',
          events,
          technical: true,
          subject,
        }),
      );
    } else if (EDITOR_INPUT_TYPES.has(type)) {
      drafts.push(
        draft({
          kind: 'editorInput',
          category: 'files',
          actor: 'student',
          events,
          technical,
          subject,
        }),
      );
    } else if (PREVIEW_PREFIXES.some(prefix => type.startsWith(prefix))) {
      drafts.push(
        draft({
          kind: 'preview',
          category: 'terminal',
          actor: 'student',
          events,
          technical,
          subject,
        }),
      );
    } else if (type === 'GIT_PUSH_ACCEPTED' || type === 'GIT_PUSH_REJECTED') {
      drafts.push(
        draft({
          kind: 'push',
          category: 'session',
          actor: technical ? 'system' : 'student',
          events,
          technical,
          subject,
          facts: {
            addedLines: finiteOrNull(preview?.addedLines),
            removedLines: finiteOrNull(preview?.removedLines),
          },
        }),
      );
    } else if (STUDENT_AI_EVENT_TYPES.has(type)) {
      drafts.push(
        draft({ kind: 'aiEvent', category: 'ai', actor: 'student', events, technical, subject }),
      );
    } else if (SERVER_AI_EVENT_TYPES.has(type)) {
      drafts.push(
        draft({ kind: 'aiEvent', category: 'ai', actor: 'server', events, technical, subject }),
      );
    } else if (AGENT_AI_EVENT_TYPES.has(type)) {
      drafts.push(
        draft({ kind: 'aiEvent', category: 'ai', actor: 'agent', events, technical, subject }),
      );
    } else if (AGENT_FILE_EVENT_TYPES.has(type)) {
      drafts.push(
        draft({ kind: 'aiEvent', category: 'files', actor: 'agent', events, technical, subject }),
      );
    } else {
      drafts.push(
        draft({
          kind: 'session',
          category: 'session',
          actor: SERVER_SESSION_TYPES.has(type)
            ? 'server'
            : STUDENT_SESSION_TYPES.has(type)
              ? 'student'
              : 'system',
          events,
          technical: technical || ALWAYS_TECHNICAL_SESSION_TYPES.has(type),
          subject,
        }),
      );
    }
  }
  return drafts;
}

function reviewCodesOf(
  flags: readonly EvidenceFlag[],
  codes: Iterable<string>,
): ReadonlySet<string> {
  const review = new Set<string>();
  const known = new Set<string>();
  for (const flag of flags) {
    known.add(flag.code);
    if (REVIEW_CATEGORIES.has(evidenceSignalCategory(flag))) review.add(flag.code);
  }
  for (const code of codes) {
    if (known.has(code)) continue;
    const fallback = { code, severity: '', evidenceEventIds: [], detail: null };
    if (REVIEW_CATEGORIES.has(evidenceSignalCategory(fallback))) review.add(code);
  }
  return review;
}

/** Turns the drafts into moments in time order, with their flags split into review and the rest. */
function finalizeMoments(
  drafts: readonly Draft[],
  flags: readonly EvidenceFlag[],
): EvidenceMoment[] {
  const allCodes = new Set<string>();
  const built = drafts.map(d => {
    const events = d.events.map(entry => entry.item);
    const codes = new Set<string>(d.flagCodes ?? []);
    for (const item of events) for (const code of item.flagCodes) codes.add(code);
    codes.forEach(code => allCodes.add(code));
    const startMs = d.startMs ?? d.events.reduce((min, e) => Math.min(min, e.ms), Infinity);
    const endMs = d.endMs ?? d.events.reduce((max, e) => Math.max(max, e.ms), -Infinity);
    const order = d.events.reduce((min, e) => Math.min(min, e.ord), Number.MAX_SAFE_INTEGER);
    const moment: EvidenceMoment = {
      id: d.id ?? d.primary?.item.eventId ?? '',
      kind: d.kind,
      category: d.category,
      actor: d.actor,
      startMs,
      endMs: Math.max(startMs, endMs),
      primary: d.primary?.item ?? null,
      events,
      gap: d.gap ?? null,
      technical: d.technical,
      subject: d.subject,
      flagCodes: [...codes],
      reviewFlagCodes: [],
      turnId: d.turnId,
      turnNumber: d.turnNumber,
      child: d.child,
      facts: { ...NO_FACTS, ...d.facts },
      phaseId: '',
    };
    return { moment, order };
  });
  const review = reviewCodesOf(flags, allCodes);
  built.sort(
    (left, right) => left.moment.startMs - right.moment.startMs || left.order - right.order,
  );
  return built.map(({ moment }) => ({
    ...moment,
    reviewFlagCodes: moment.flagCodes.filter(code => review.has(code)),
  }));
}

interface PhasePlan {
  readonly phases: readonly EvidencePhase[];
  readonly delivery: boolean;
}

/** The stretches of the attempt, with the empty ones still included; the caller drops them. */
function planPhases(
  moments: readonly EvidenceMoment[],
  firstStartMs: number,
  endAllMs: number,
  deliveryStartMs: number | null,
): PhasePlan {
  const turns = moments.filter(moment => moment.kind === 'turn');
  // The start phase never reaches into the first turn: phases do not overlap, so the list keeps
  // the moments in time order from one phase to the next.
  const startEnd = Math.max(
    firstStartMs,
    Math.min(firstStartMs + STARTER_LOAD_WINDOW_MS, turns[0]?.startMs ?? Number.POSITIVE_INFINITY),
  );
  const phases: EvidencePhase[] = [
    {
      id: 'start',
      kind: 'start',
      turnNumber: null,
      startMs: firstStartMs,
      endMs: Math.min(startEnd, endAllMs),
    },
  ];
  const cap = deliveryStartMs ?? Number.POSITIVE_INFINITY;
  if (turns.length > 0) {
    phases.push({
      id: 'beforeAi',
      kind: 'beforeAi',
      turnNumber: null,
      startMs: startEnd,
      endMs: Math.max(startEnd, turns[0].startMs),
    });
    turns.forEach((turn, index) => {
      const next = turns[index + 1];
      const own = moments.filter(m => m.turnNumber === turn.turnNumber);
      const ownEnd = own.reduce((max, m) => Math.max(max, m.endMs), turn.endMs);
      phases.push({
        id: `turn-${turn.turnNumber}`,
        kind: 'turn',
        turnNumber: turn.turnNumber,
        startMs: turn.startMs,
        // A freeze or a submit inside the turn ends it: the delivery phase never overlaps it.
        endMs: Math.max(turn.startMs, Math.min(next ? next.startMs : ownEnd, cap)),
      });
    });
    const last = phases[phases.length - 1];
    const afterStart = Math.min(Math.max(last.endMs, last.startMs), cap);
    phases.push({
      id: 'afterAi',
      kind: 'afterAi',
      turnNumber: null,
      startMs: afterStart,
      endMs: Math.min(cap, endAllMs),
    });
  } else {
    phases.push({
      id: 'work',
      kind: 'work',
      turnNumber: null,
      startMs: startEnd,
      endMs: Math.min(cap, endAllMs),
    });
  }
  if (deliveryStartMs !== null) {
    phases.push({
      id: 'delivery',
      kind: 'delivery',
      turnNumber: null,
      startMs: deliveryStartMs,
      endMs: Math.max(deliveryStartMs, endAllMs),
    });
  }
  return { phases, delivery: deliveryStartMs !== null };
}

function assignPhases(
  moments: readonly EvidenceMoment[],
  plan: PhasePlan,
  deliveryStartMs: number | null,
): { moments: EvidenceMoment[]; phases: EvidencePhase[] } {
  const middle = plan.phases.filter(phase => phase.kind !== 'start' && phase.kind !== 'delivery');
  const startPhase = plan.phases[0];
  const hasTurns = moments.some(moment => moment.kind === 'turn');
  const pick = (moment: EvidenceMoment): string => {
    if (deliveryStartMs !== null && moment.startMs >= deliveryStartMs) return 'delivery';
    if (moment.turnNumber !== null) return `turn-${moment.turnNumber}`;
    const inStart = hasTurns
      ? moment.startMs < startPhase.endMs
      : moment.startMs <= startPhase.startMs + STARTER_LOAD_WINDOW_MS;
    if (inStart) return startPhase.id;
    let chosen = middle[0];
    for (const phase of middle) if (phase.startMs <= moment.startMs) chosen = phase;
    return chosen.id;
  };
  const assigned = moments.map(moment =>
    moment.kind === 'heartbeats' ? moment : { ...moment, phaseId: pick(moment) },
  );
  const used = new Set(assigned.filter(m => m.kind !== 'heartbeats').map(m => m.phaseId));
  const live = plan.phases.filter(phase => used.has(phase.id));
  const home = (live[0] ?? plan.phases[0]).id;
  const result = assigned.map(moment =>
    moment.kind === 'heartbeats' ? { ...moment, phaseId: home } : moment,
  );
  const kept = plan.phases.filter(
    phase => used.has(phase.id) || (phase.id === home && result.some(m => m.phaseId === home)),
  );
  return { moments: result, phases: kept };
}

/**
 * The time away, paired per session as the focus moments are: a loss pairs with the next gain of its
 * own session, and a loss still open is closed at the last event read or at the end of its session,
 * whichever comes first, so it never runs into another session.
 */
function sessionAbsences(
  items: readonly TimelineItem[],
  sessionEnds: ReadonlyMap<string, number>,
): { count: number; ms: number } {
  const focus = items
    .filter(entry => entry.type === 'APP_FOCUS_LOST' || entry.type === 'APP_FOCUS_GAINED')
    .map(entry => ({ entry, ms: Date.parse(entry.serverTs) }))
    .filter(({ ms }) => Number.isFinite(ms))
    .sort((left, right) => left.ms - right.ms);
  const lastMs = items.reduce((max, entry) => {
    const ms = Date.parse(entry.serverTs);
    return Number.isFinite(ms) ? Math.max(max, ms) : max;
  }, Number.NEGATIVE_INFINITY);
  const open = new Map<string, number>();
  let count = 0;
  let ms = 0;
  const close = (session: string, from: number, to: number): void => {
    const end = Math.min(to, sessionEnds.get(session) ?? to);
    count += 1;
    ms += Math.max(0, end - from);
  };
  for (const { entry, ms: at } of focus) {
    const session = entry.sessionId;
    if (entry.type === 'APP_FOCUS_LOST') {
      if (!open.has(session)) open.set(session, at);
    } else {
      const from = open.get(session);
      if (from === undefined) continue;
      open.delete(session);
      close(session, from, at);
    }
  }
  for (const [session, from] of open) {
    close(session, from, openLossEnd(from, session, sessionEnds, lastMs));
  }
  return { count, ms };
}

function buildStats(
  input: EvidenceProcessInput,
  moments: readonly EvidenceMoment[],
  items: readonly TimelineItem[],
  firstItemMs: number | null,
  lastItemMs: number | null,
): EvidenceProcessStats {
  const { sessions, nowMs, aiUsage } = input;
  const starts = sessions.map(session => Date.parse(session.startedAt)).filter(Number.isFinite);
  const ongoing = sessions.some(session => session.endedAt === null);
  let sessionMs = 0;
  let lastEndMs: number | null = null;
  for (const session of sessions) {
    const start = Date.parse(session.startedAt);
    const end = session.endedAt === null ? nowMs : Date.parse(session.endedAt);
    if (!Number.isFinite(start) || !Number.isFinite(end)) continue;
    sessionMs += Math.max(0, end - start);
    lastEndMs = Math.max(lastEndMs ?? end, end);
  }
  const absences = sessionAbsences(items, sessionEndsOf(sessions, nowMs));
  const turns = moments.filter(moment => moment.kind === 'turn');
  const submitted = [...moments]
    .reverse()
    .find(
      moment =>
        moment.kind === 'push' && !moment.technical && moment.primary?.type === 'GIT_PUSH_ACCEPTED',
    );
  const started = items.filter(item => item.type === 'RUN_STARTED');
  const runsOfKind = (kind: string): number =>
    started.filter(item => item.preview?.detail === kind).length;
  const knownSteps = turns
    .map(turn => turn.facts.steps)
    .filter((steps): steps is number => steps !== null && Number.isFinite(steps));
  // Without a single turn that tells its steps, the figure is unknown, not zero.
  const turnSteps =
    knownSteps.length > 0 ? knownSteps.reduce((sum, steps) => sum + steps, 0) : null;
  return {
    sessionMs,
    sessionCount: sessions.length,
    sessionOngoing: ongoing,
    firstStartMs: starts.length > 0 ? Math.min(...starts) : firstItemMs,
    lastEndMs: sessions.length > 0 ? lastEndMs : lastItemMs,
    awayMs: sessions.length > 0 ? Math.min(sessionMs, absences.ms) : absences.ms,
    awayCount: absences.count,
    aiRequests: turns.length,
    aiSteps: finiteOrNull(aiUsage?.steps) ?? turnSteps,
    aiFailedTurns: turns.filter(turn => turn.facts.turnReason === 'error').length,
    submittedAddedLines: submitted ? submitted.facts.addedLines : null,
    submittedRemovedLines: submitted ? submitted.facts.removedLines : null,
    acceptedAgentEdits: moments.filter(
      moment => moment.kind === 'agentEdit' && moment.facts.resolution === 'ACCEPTED',
    ).length,
    humanLines: finiteOrNull(aiUsage?.codeOriginBreakdown?.humanLines),
    runs: started.length,
    runsByAgent: started.filter(item => item.preview?.launchedBy === 'AGENT').length,
    buildRuns: runsOfKind('BUILD'),
    testRuns: runsOfKind('TEST'),
    serverRuns: runsOfKind('RUN'),
  };
}

function emptyStats(input: EvidenceProcessInput): EvidenceProcessStats {
  return buildStats(input, [], [], null, null);
}

/**
 * Turns the evidence of an attempt into the moments the explorer lists, the phases it groups them by and
 * the figures of its reading strip. It reads only the timeline previews, the summary and the AI usage: never
 * the text of an item and never a payload. Every input event belongs to exactly one moment.
 * @param input the full timeline snapshot, the summary parts, the AI usage and the current instant
 * @returns the moments in time order, the non-empty phases and the stats
 */
export function buildEvidenceProcess(input: EvidenceProcessInput): EvidenceProcessModel {
  const entries: Entry[] = input.items
    .map((item, ord) => ({ item, ms: Date.parse(item.serverTs), ord }))
    .sort((left, right) => left.ms - right.ms || left.ord - right.ord)
    .map((entry, ord) => ({ ...entry, ord }));
  if (entries.length === 0 && input.gaps.length === 0) {
    return { moments: [], phases: [], stats: emptyStats(input) };
  }
  const byType = new Map<string, Entry[]>();
  const byCall = new Map<string, Entry[]>();
  for (const entry of entries) {
    byType.set(entry.item.type, [...(byType.get(entry.item.type) ?? []), entry]);
    const callId = entry.item.preview?.toolCallId;
    if (callId) byCall.set(callId, [...(byCall.get(callId) ?? []), entry]);
  }
  const starts: SessionStarts = new Map(
    input.sessions
      .map(session => [session.sessionId, Date.parse(session.startedAt)] as const)
      .filter(([, start]) => Number.isFinite(start)),
  );
  const ctx: Context = {
    entries,
    byType,
    byCall,
    claimed: new Set<Entry>(),
    starts,
    ends: sessionEndsOf(input.sessions, input.nowMs),
    lastMs: entries.length > 0 ? entries[entries.length - 1].ms : 0,
  };
  const drafts: Draft[] = [
    ...buildTurns(ctx, input.aiUsage),
    ...buildAppliedEdits(ctx),
    ...buildStandaloneCommands(ctx),
    ...buildStarterLoads(ctx),
    ...buildFocus(ctx),
    ...buildHeartbeats(ctx),
    ...buildGaps(input.gaps, input.flags),
    ...buildSingles(ctx),
  ];
  const ordered = finalizeMoments(drafts, input.flags);
  const firstItemMs = entries.length > 0 ? entries[0].ms : null;
  const lastItemMs = entries.length > 0 ? ctx.lastMs : null;
  const stats = buildStats(input, ordered, input.items, firstItemMs, lastItemMs);
  const firstStartMs = stats.firstStartMs ?? ordered[0]?.startMs ?? 0;
  const endAllMs = Math.max(
    firstStartMs,
    ...ordered.map(moment => moment.endMs),
    ...input.sessions.map(session => Date.parse(session.endedAt ?? '')).filter(Number.isFinite),
  );
  const frozen = entries.find(entry => entry.item.type === 'ATTEMPT_FROZEN') ?? null;
  const lastPush = [...ordered]
    .reverse()
    .find(
      moment =>
        moment.kind === 'push' && !moment.technical && moment.primary?.type === 'GIT_PUSH_ACCEPTED',
    );
  const deliveryStartMs = lastPush?.startMs ?? frozen?.ms ?? null;
  const plan = planPhases(ordered, firstStartMs, endAllMs, deliveryStartMs);
  const { moments, phases } = assignPhases(ordered, plan, deliveryStartMs);
  return { moments, phases, stats };
}

/**
 * The moment that stands for an event: the one that lists it among its events.
 * @param moments the moments of the attempt
 * @param eventId the id of any recorded event
 * @returns the moment, or null when no moment gathers that event
 */
export function momentOfEvent(
  moments: readonly EvidenceMoment[],
  eventId: string,
): EvidenceMoment | null {
  return moments.find(moment => moment.events.some(event => event.eventId === eventId)) ?? null;
}

/**
 * Whether a moment can be cited in a review mark. A gap has no event to cite, and a tutor record of
 * the web tutor is not a signed assessment event, so the backend would refuse it.
 * @param moment the moment to check, or null when nothing is selected
 * @returns true when the moment stands for a citable assessment event
 */
export function isCitableMoment(moment: EvidenceMoment | null): boolean {
  return (
    !!moment &&
    moment.kind !== 'gap' &&
    !!moment.primary &&
    moment.primary.recordKind !== 'TUTOR_INTERACTION'
  );
}

function matchesQuery(moment: EvidenceMoment, query: string): boolean {
  if (moment.subject?.toLowerCase().includes(query)) return true;
  return moment.events.some(event => event.preview?.subject?.toLowerCase().includes(query));
}

/**
 * Whether a moment passes the filters: bookkeeping stays hidden unless it is switched on or something is
 * searched, the category must match, `signalsOnly` keeps the moments with a review signal, and the search
 * text must appear (ignoring case) in the subject, path, command or question of the moment.
 * @param moment the moment to test
 * @param filters the filters of the explorer
 * @param ignoreCategory leaves the category out, to count what each chip would show
 */
export function momentMatches(
  moment: EvidenceMoment,
  filters: EvidenceMomentFilters,
  ignoreCategory = false,
): boolean {
  const query = filters.query.trim().toLowerCase();
  if (moment.technical && !filters.showTechnical && query === '') return false;
  if (!ignoreCategory && filters.category !== 'all' && moment.category !== filters.category) {
    return false;
  }
  if (filters.signalsOnly && moment.reviewFlagCodes.length === 0) return false;
  return query === '' || matchesQuery(moment, query);
}

/** The moments that pass the filters, in the order they came. */
export function filterMoments(
  moments: readonly EvidenceMoment[],
  filters: EvidenceMomentFilters,
): readonly EvidenceMoment[] {
  return moments.filter(moment => momentMatches(moment, filters));
}

/** How many moments each chip would show with the other filters applied. */
export function momentCounts(
  moments: readonly EvidenceMoment[],
  filters: EvidenceMomentFilters,
): EvidenceMomentCounts {
  const counts: Record<EvidenceMomentCategoryFilter, number> = {
    all: 0,
    ai: 0,
    files: 0,
    terminal: 0,
    focus: 0,
    session: 0,
  };
  for (const moment of moments) {
    if (!momentMatches(moment, filters, true)) continue;
    counts.all++;
    counts[moment.category]++;
  }
  return counts;
}

/**
 * What else was recorded while a moment lasted: the non-technical moments that start inside it, leaving out
 * the focus ones and the moment itself.
 */
export function momentsDuring(
  moments: readonly EvidenceMoment[],
  moment: EvidenceMoment,
): readonly EvidenceMoment[] {
  return moments.filter(
    other =>
      other.id !== moment.id &&
      !other.technical &&
      other.category !== 'focus' &&
      other.startMs >= moment.startMs &&
      other.startMs <= moment.endMs,
  );
}
