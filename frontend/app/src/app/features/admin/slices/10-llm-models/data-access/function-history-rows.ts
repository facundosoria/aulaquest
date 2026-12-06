import { isSystemActor } from '../../../data-access/system-actor';

import {
  fallbackCapOf,
  type FunctionMode,
  type FunctionPolicyAction,
  type FunctionPolicyHistoryEntry,
} from './function-models.models';

/** Scope a policy history entry belongs to. */
export type FunctionHistoryScope = 'general' | 'course';

/** Display-ready policy history row for the function history table. */
export interface FunctionHistoryRow {
  readonly id: string;
  readonly changedAt: string;
  readonly effectiveAt: string | null;
  readonly change: string;
  readonly detail: string;
  readonly reason: string;
  readonly scope: FunctionHistoryScope;
  readonly author: string;
}

/** Translation callback supplied by the presentation layer. */
export type HistoryTranslate = (key: string, params?: Record<string, unknown>) => string;

const HISTORY_TABLE_KEY = 'admin.llm.functionPage.historyTable';
const POLICY_ACTION_FALLBACK_KEY = 'admin.llm.policy.history.action';
const PERIOD_KEY = 'admin.llm.policy.periodShort';

const GENERAL_ACTIONS: ReadonlySet<FunctionPolicyAction> = new Set([
  'CHANGED',
  'SCHEDULED',
  'APPLIED',
  'CANCELLED',
]);

const COURSE_ACTIONS: ReadonlySet<FunctionPolicyAction> = new Set([
  'CHANGED',
  'SCHEDULED',
  'APPLIED',
  'CANCELLED',
  'REMOVED',
]);

interface ScopedItem {
  readonly entry: FunctionPolicyHistoryEntry;
  readonly scope: FunctionHistoryScope;
  readonly scopeIndex: number;
  readonly inputOrder: number;
}

function timestampOf(iso: string): number {
  const ms = Date.parse(iso);
  return Number.isNaN(ms) ? 0 : ms;
}

function isSupportedAction(scope: FunctionHistoryScope, action: FunctionPolicyAction): boolean {
  return scope === 'general' ? GENERAL_ACTIONS.has(action) : COURSE_ACTIONS.has(action);
}

function translateAction(
  scope: FunctionHistoryScope,
  action: FunctionPolicyAction,
  t: HistoryTranslate,
): string {
  return isSupportedAction(scope, action)
    ? t(`${HISTORY_TABLE_KEY}.action.${scope}.${action}`)
    : t(`${POLICY_ACTION_FALLBACK_KEY}.${action}`);
}

function translateAuthor(
  changedBy: string | null | undefined,
  t: HistoryTranslate,
  authorName: (userId: string) => string | null,
): string {
  const id = changedBy?.trim() ?? '';
  if (!id || isSystemActor(id)) {
    return t(`${HISTORY_TABLE_KEY}.system`);
  }
  const resolved = authorName(id)?.trim();
  if (resolved) {
    return resolved;
  }
  return t(`${HISTORY_TABLE_KEY}.unknownUser`);
}

function formatFallback(entry: FunctionPolicyHistoryEntry, t: HistoryTranslate): string | null {
  if (!entry.fallbackToOrganization) {
    return null;
  }
  const cap = fallbackCapOf(entry.fallbackCapUsd, entry.fallbackCapPeriod);
  if (cap) {
    return t(`${HISTORY_TABLE_KEY}.fallback`, {
      cap: cap.amount,
      period: t(`${PERIOD_KEY}.${cap.period}`),
    });
  }
  return t(`${HISTORY_TABLE_KEY}.fallbackNoCap`);
}

function buildDetail(
  entry: FunctionPolicyHistoryEntry,
  beforeMode: FunctionMode | null,
  courseName: string,
  t: HistoryTranslate,
  modeLabel: (mode: FunctionMode) => string,
): string {
  const parts: string[] = [];
  if (courseName) {
    parts.push(courseName);
  }
  if (entry.mode) {
    const afterLabel = modeLabel(entry.mode);
    parts.push(
      beforeMode && beforeMode !== entry.mode
        ? t(`${HISTORY_TABLE_KEY}.transition`, {
            before: modeLabel(beforeMode),
            after: afterLabel,
          })
        : afterLabel,
    );
  }
  const fallback = formatFallback(entry, t);
  if (fallback) {
    parts.push(fallback);
  }
  return parts.join(' · ');
}

function mapScope(
  entries: readonly FunctionPolicyHistoryEntry[],
  scope: FunctionHistoryScope,
  courseName: string,
  orderOffset: number,
  t: HistoryTranslate,
  modeLabel: (mode: FunctionMode) => string,
  authorName: (userId: string) => string | null,
): { readonly row: FunctionHistoryRow; readonly order: number }[] {
  const items: ScopedItem[] = entries.map((entry, scopeIndex) => ({
    entry,
    scope,
    scopeIndex,
    inputOrder: orderOffset + scopeIndex,
  }));

  // Walk chronologically within the same scope so each transition uses only prior entries of that scope.
  const chronological = [...items].sort(
    (a, b) =>
      timestampOf(a.entry.changedAt) - timestampOf(b.entry.changedAt) ||
      a.scopeIndex - b.scopeIndex,
  );

  const beforeByIndex = new Map<number, FunctionMode | null>();
  let previousMode: FunctionMode | null = null;
  for (const item of chronological) {
    beforeByIndex.set(item.scopeIndex, previousMode);
    if (item.entry.action === 'REMOVED') {
      previousMode = null;
    } else if (
      (item.entry.action === 'CHANGED' || item.entry.action === 'APPLIED') &&
      item.entry.mode
    ) {
      previousMode = item.entry.mode;
    }
  }

  return items.map(item => {
    const { entry, scopeIndex, inputOrder } = item;
    const beforeMode = beforeByIndex.get(scopeIndex) ?? null;
    return {
      order: inputOrder,
      row: {
        id: `${scope}:${entry.changedAt}:${entry.action}:${scopeIndex}`,
        changedAt: entry.changedAt,
        effectiveAt: entry.action === 'SCHEDULED' && entry.effectiveAt ? entry.effectiveAt : null,
        change: translateAction(scope, entry.action, t),
        detail: buildDetail(entry, beforeMode, courseName, t, modeLabel),
        reason: entry.reason?.trim() ?? '',
        scope,
        author: translateAuthor(entry.changedBy, t, authorName),
      },
    };
  });
}

/**
 * Combines organization and optional course history entries into rows sorted newest first.
 * Mode transitions are inferred strictly from chronologically earlier entries of the same scope.
 * Only `CHANGED` and `APPLIED` entries with a mode update the tracked prior mode (`SCHEDULED` and
 * `CANCELLED` leave it unchanged, and `REMOVED` resets it to `null`).
 *
 * @param input general entries, optional course entries with course name, and formatting callbacks
 * @returns table-ready rows sorted newest first by `changedAt`, preserving input order on ties
 */
export function functionHistoryRows(input: {
  general: readonly FunctionPolicyHistoryEntry[];
  course: { name: string; entries: readonly FunctionPolicyHistoryEntry[] } | null;
  t: HistoryTranslate;
  modeLabel: (mode: FunctionMode) => string;
  authorName: (userId: string) => string | null;
}): FunctionHistoryRow[] {
  const generalRows = mapScope(
    input.general,
    'general',
    '',
    0,
    input.t,
    input.modeLabel,
    input.authorName,
  );
  const courseRows = input.course
    ? mapScope(
        input.course.entries,
        'course',
        input.course.name,
        input.general.length,
        input.t,
        input.modeLabel,
        input.authorName,
      )
    : [];

  return [...generalRows, ...courseRows]
    .sort(
      (a, b) => timestampOf(b.row.changedAt) - timestampOf(a.row.changedAt) || a.order - b.order,
    )
    .map(item => item.row);
}

/**
 * Collects distinct user account identifiers to resolve for a history list, skipping system actors
 * and empty identifiers.
 *
 * @param entries policy history entries from one or more scopes
 * @returns distinct non-system author identifiers in order of first appearance
 */
export function historyAuthorIds(entries: readonly FunctionPolicyHistoryEntry[]): string[] {
  const ids = new Set<string>();
  for (const entry of entries) {
    const id = entry.changedBy?.trim();
    if (id && !isSystemActor(id)) {
      ids.add(id);
    }
  }
  return [...ids];
}
