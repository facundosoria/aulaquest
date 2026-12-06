import { AgentChatSource } from '../../data-access/agent-chat.models';

/** The sources of one unit, as the panel lists them; `unit` is `null` for those without one. */
export interface AgentChatSourceGroup {
  readonly unit: string | null;
  readonly sources: readonly AgentChatSource[];
}

const UNSELECTED_KEY = 'agent-chat-sources-unselected';

/** How long a question waits for the sources: past it, it asks with all the material and says so. */
export const SOURCES_WAIT_MS = 8000;

/**
 * Groups the sources by unit, in the order each unit first shows up (the server sends them by
 * unit in course order, then by name). A unit that comes back later joins its group, so no unit
 * is ever listed twice.
 */
export function groupSourcesByUnit(sources: readonly AgentChatSource[]): AgentChatSourceGroup[] {
  const groups = new Map<string | null, AgentChatSource[]>();
  for (const source of sources) {
    // The server may leave out a missing unit: it is the same as `null`.
    const unit = source.unit ?? null;
    const group = groups.get(unit);
    if (group) group.push(source);
    else groups.set(unit, [source]);
  }
  return [...groups].map(([unit, list]) => ({ unit, sources: list }));
}

/** The sources the student unticked in a course, so a reload does not tick them again. */
export function loadUnselectedSources(
  cohortId: string,
  storage?: Pick<Storage, 'getItem'>,
): string[] {
  try {
    const raw = (storage ?? localStorage).getItem(`${UNSELECTED_KEY}:${cohortId}`);
    const ids: unknown = raw === null ? [] : JSON.parse(raw);
    return Array.isArray(ids) ? ids.filter((id): id is string => typeof id === 'string') : [];
  } catch {
    // Blocked storage (private window) or a damaged value: every source starts ticked.
    return [];
  }
}

export function saveUnselectedSources(
  cohortId: string,
  ids: Iterable<string>,
  storage?: Pick<Storage, 'setItem' | 'removeItem'>,
): void {
  const key = `${UNSELECTED_KEY}:${cohortId}`;
  const list = [...ids];
  try {
    if (list.length === 0) (storage ?? localStorage).removeItem(key);
    else (storage ?? localStorage).setItem(key, JSON.stringify(list));
  } catch {
    // Storage can be blocked (private window): the choice then lasts until reload.
  }
}
