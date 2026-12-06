import type { TimelineItem } from '../../evidence-panel.models';

/** What one row stands for when it gathers several events of one action of the agent. */
export type TimelineAction = 'agentEdit' | 'agentCommand' | 'agentReads';

/** What a collapsed agent turn did, counted over every loaded event of the turn. */
export interface TurnSummary {
  readonly turnId: string;
  readonly expanded: boolean;
  /** Rows under the header when the turn is open. */
  readonly members: number;
  /** Answers of the model (one per step). */
  readonly steps: number;
  readonly toolCalls: number;
  readonly edits: number;
  readonly commands: number;
}

/**
 * One row of the list. `folded` are the events this row also stands for: the proposal, the resolution,
 * the application, the terminal command and the file change of the same tool call, or the reads of one
 * step. They stay one click away in the inspector; nothing is removed from the evidence.
 */
export interface TimelineEntry {
  readonly item: TimelineItem;
  readonly folded: readonly TimelineItem[];
  readonly action: TimelineAction | null;
  /** Present on the first row of an agent turn that has more rows. */
  readonly turn: TurnSummary | null;
  /** 1 for the rows of an open turn under its header. */
  readonly depth: 0 | 1;
}

/** The events of a tool call shown inside the row of the call itself. */
const FOLDED_INTO_CALL: ReadonlySet<string> = new Set([
  'AGENT_EDIT_PROPOSED',
  'AGENT_EDIT_RESOLVED',
  'AGENT_EDIT_APPLIED',
  'PTY_COMMAND',
]);
const EDIT_TYPES: ReadonlySet<string> = new Set([
  'AGENT_EDIT_PROPOSED',
  'AGENT_EDIT_RESOLVED',
  'AGENT_EDIT_APPLIED',
]);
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
/** How far from its resolution the file change an accepted edit wrote may land. */
export const EDIT_FILE_CHANGE_WINDOW_MS = 10_000;
const REJECTED = 'REJECTED';

interface MutableEntry {
  readonly item: TimelineItem;
  readonly folded: TimelineItem[];
  action: TimelineAction | null;
  readonly turnId: string | null;
  reads: boolean;
}

function toolKind(item: TimelineItem): string | null {
  if (item.type !== 'AI_TOOL_CALL') return null;
  const kind = item.preview?.toolKind;
  if (kind) return kind;
  const tool = item.preview?.detail ?? '';
  if (READ_TOOLS.has(tool)) return 'READ';
  return null;
}

function isRead(item: TimelineItem): boolean {
  const kind = toolKind(item);
  return kind !== null && READ_KINDS.has(kind);
}

function actionOf(item: TimelineItem, folded: readonly TimelineItem[]): TimelineAction | null {
  const kind = toolKind(item);
  if (
    kind === 'EDIT' ||
    EDIT_TYPES.has(item.type) ||
    folded.some(event => EDIT_TYPES.has(event.type))
  ) {
    return 'agentEdit';
  }
  if (kind === 'COMMAND' || folded.some(event => event.type === 'PTY_COMMAND')) {
    return 'agentCommand';
  }
  return null;
}

/** The row each tool call is shown in: the call itself, or its first loaded event. */
function primaries(items: readonly TimelineItem[]): Map<string, TimelineItem> {
  const byCall = new Map<string, TimelineItem>();
  for (const item of items) {
    const call = item.preview?.toolCallId;
    if (!call) continue;
    const current = byCall.get(call);
    if (!current || (item.type === 'AI_TOOL_CALL' && current.type !== 'AI_TOOL_CALL')) {
      byCall.set(call, item);
    }
  }
  return byCall;
}

/**
 * Gathers the events of one action of the agent into one row and an agent turn under its request.
 *
 * - The proposal, resolution, application and terminal command of a tool call go into the row of the
 *   call (same `toolCallId`).
 * - The file change an accepted edit wrote (same path, within {@link EDIT_FILE_CHANGE_WINDOW_MS} of the
 *   resolution) goes into the same row.
 * - The reads one after the other within a turn become one row.
 * - A turn is one row: its request, with what the turn did. Its conversation opens in the detail of that
 *   row, so the other events of the turn are not listed under it.
 * - A request without a turn (the web tutor) and the answers that follow it, up to the next request, are
 *   one row too.
 *
 * `reveal` (a flag's evidence) is never folded and its turn is shown open, so a jump to it always finds a
 * row.
 * @param items the loaded events, in chronological order
 * @param reveal an event that must keep its own visible row, or null
 * @returns the rows, in chronological order
 */
export function groupTimeline(
  items: readonly TimelineItem[],
  reveal: string | null = null,
): TimelineEntry[] {
  const byCall = primaries(items);
  const foldedInto = new Map<string, string>();
  const folds = new Map<string, TimelineItem[]>();
  const fold = (primary: TimelineItem, item: TimelineItem): void => {
    if (item.eventId === reveal || item.eventId === primary.eventId) return;
    foldedInto.set(item.eventId, primary.eventId);
    folds.set(primary.eventId, [...(folds.get(primary.eventId) ?? []), item]);
  };
  for (const item of items) {
    const primary = item.preview?.toolCallId ? byCall.get(item.preview.toolCallId) : undefined;
    if (primary && FOLDED_INTO_CALL.has(item.type)) fold(primary, item);
  }
  for (const resolved of items) {
    const call = resolved.preview?.toolCallId;
    if (resolved.type !== 'AGENT_EDIT_RESOLVED' || !call || resolved.preview?.detail === REJECTED) {
      continue;
    }
    const change = writtenChange(items, resolved, foldedInto);
    const primary = byCall.get(call);
    if (change && primary) fold(primary, change);
  }
  // A request without a turn keeps the answers that follow it until another request starts.
  let openRequest: TimelineItem | null = null;
  for (const item of items) {
    if (item.type === 'AI_REQUEST') {
      openRequest = item.preview?.turnId ? null : item;
    } else if (item.type === 'AI_RESPONSE' && !item.preview?.turnId && openRequest) {
      fold(openRequest, item);
    }
  }

  const entries: MutableEntry[] = [];
  const lastByTurn = new Map<string, MutableEntry>();
  for (const item of items) {
    if (foldedInto.has(item.eventId)) continue;
    const turnId = item.preview?.turnId ?? null;
    const last = turnId ? lastByTurn.get(turnId) : undefined;
    if (last?.reads && isRead(item) && item.eventId !== reveal && last.item.eventId !== reveal) {
      last.folded.push(item);
      last.action = 'agentReads';
      continue;
    }
    const folded = folds.get(item.eventId) ?? [];
    const entry: MutableEntry = {
      item,
      folded: [...folded],
      action: actionOf(item, folded),
      turnId,
      reads: isRead(item),
    };
    entries.push(entry);
    if (turnId) lastByTurn.set(turnId, entry);
  }
  return withTurns(entries, items, foldedInto, reveal);
}

/** The file change an accepted edit wrote: same path, closest to its resolution, not taken yet. */
function writtenChange(
  items: readonly TimelineItem[],
  resolved: TimelineItem,
  taken: ReadonlyMap<string, string>,
): TimelineItem | null {
  const at = Date.parse(resolved.serverTs);
  const path = resolved.preview?.subject;
  let best: { change: TimelineItem; distance: number } | null = null;
  for (const change of items) {
    if (change.type !== 'FILE_CHANGED' || taken.has(change.eventId)) continue;
    if (!path || change.preview?.subject !== path) continue;
    const distance = Math.abs(Date.parse(change.serverTs) - at);
    if (distance <= EDIT_FILE_CHANGE_WINDOW_MS && (!best || distance < best.distance)) {
      best = { change, distance };
    }
  }
  return best?.change ?? null;
}

function withTurns(
  entries: readonly MutableEntry[],
  items: readonly TimelineItem[],
  foldedInto: ReadonlyMap<string, string>,
  reveal: string | null,
): TimelineEntry[] {
  const byTurn = new Map<string, MutableEntry[]>();
  for (const entry of entries) {
    if (entry.turnId) byTurn.set(entry.turnId, [...(byTurn.get(entry.turnId) ?? []), entry]);
  }
  const headers = new Map<string, MutableEntry>();
  for (const [turnId, members] of byTurn) {
    if (members.length < 2) continue;
    headers.set(turnId, members.find(entry => entry.item.type === 'AI_REQUEST') ?? members[0]);
  }
  const revealedTurn = turnOfReveal(items, foldedInto, reveal);
  const rows: TimelineEntry[] = [];
  for (const entry of entries) {
    const header = entry.turnId ? headers.get(entry.turnId) : undefined;
    const base = { item: entry.item, folded: entry.folded, action: entry.action };
    if (!header || !entry.turnId) {
      rows.push({ ...base, turn: null, depth: 0 });
      continue;
    }
    const expanded = revealedTurn === entry.turnId;
    if (header === entry) {
      const members = byTurn.get(entry.turnId) ?? [];
      rows.push({ ...base, turn: summary(entry.turnId, expanded, members), depth: 0 });
    } else if (expanded) {
      rows.push({ ...base, turn: null, depth: 1 });
    }
  }
  return rows;
}

function turnOfReveal(
  items: readonly TimelineItem[],
  foldedInto: ReadonlyMap<string, string>,
  reveal: string | null,
): string | null {
  if (!reveal) return null;
  const id = foldedInto.get(reveal) ?? reveal;
  return items.find(item => item.eventId === id)?.preview?.turnId ?? null;
}

function summary(turnId: string, expanded: boolean, members: readonly MutableEntry[]): TurnSummary {
  const events = members.flatMap(entry => [entry.item, ...entry.folded]);
  return {
    turnId,
    expanded,
    members: members.length - 1,
    steps: events.filter(event => event.type === 'AI_RESPONSE').length,
    toolCalls: events.filter(event => event.type === 'AI_TOOL_CALL').length,
    edits: members.filter(entry => entry.action === 'agentEdit').length,
    commands: members.filter(entry => entry.action === 'agentCommand').length,
  };
}

/** Every event a row stands for, its own first. */
export function entryEvents(entry: TimelineEntry): readonly TimelineItem[] {
  return [entry.item, ...entry.folded];
}
