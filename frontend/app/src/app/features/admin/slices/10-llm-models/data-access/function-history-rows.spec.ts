import { describe, expect, it } from 'vitest';

import type {
  FunctionMode,
  FunctionPolicyAction,
  FunctionPolicyHistoryEntry,
} from './function-models.models';
import {
  functionHistoryRows,
  historyAuthorIds,
  type HistoryTranslate,
} from './function-history-rows';

const t: HistoryTranslate = (key, params) => (params ? `${key}${JSON.stringify(params)}` : key);

const modeLabel = (mode: FunctionMode): string => `mode:${mode}`;

const entry = (
  overrides: Partial<FunctionPolicyHistoryEntry> = {},
): FunctionPolicyHistoryEntry => ({
  action: 'CHANGED',
  mode: 'ORGANIZATION',
  effectiveAt: null,
  fallbackToOrganization: false,
  fallbackCapUsd: null,
  fallbackCapPeriod: null,
  aiHoldHours: 72,
  reason: '',
  changedBy: 'user-1',
  changedAt: '2026-11-10T10:00:00Z',
  ...overrides,
});

describe('functionHistoryRows', () => {
  it('translates every action per scope and falls back for unsupported combinations', () => {
    const generalActions: FunctionPolicyAction[] = [
      'CHANGED',
      'SCHEDULED',
      'APPLIED',
      'CANCELLED',
      'REMOVED',
    ];
    const courseActions: FunctionPolicyAction[] = [
      'CHANGED',
      'SCHEDULED',
      'APPLIED',
      'CANCELLED',
      'REMOVED',
    ];

    const rows = functionHistoryRows({
      general: generalActions.map((action, idx) =>
        entry({ action, changedAt: `2026-11-1${idx + 1}T10:00:00Z` }),
      ),
      course: {
        name: 'Algebra',
        entries: courseActions.map((action, idx) =>
          entry({ action, changedAt: `2026-11-2${idx + 1}T10:00:00Z` }),
        ),
      },
      t,
      modeLabel,
      authorName: () => 'Ada',
    });

    const generalChanges = rows
      .filter(row => row.scope === 'general')
      .map(row => row.change)
      .reverse();
    expect(generalChanges).toEqual([
      'admin.llm.functionPage.historyTable.action.general.CHANGED',
      'admin.llm.functionPage.historyTable.action.general.SCHEDULED',
      'admin.llm.functionPage.historyTable.action.general.APPLIED',
      'admin.llm.functionPage.historyTable.action.general.CANCELLED',
      'admin.llm.policy.history.action.REMOVED',
    ]);

    const courseChanges = rows
      .filter(row => row.scope === 'course')
      .map(row => row.change)
      .reverse();
    expect(courseChanges).toEqual([
      'admin.llm.functionPage.historyTable.action.course.CHANGED',
      'admin.llm.functionPage.historyTable.action.course.SCHEDULED',
      'admin.llm.functionPage.historyTable.action.course.APPLIED',
      'admin.llm.functionPage.historyTable.action.course.CANCELLED',
      'admin.llm.functionPage.historyTable.action.course.REMOVED',
    ]);
  });

  it('builds transitions chronologically per scope without guessing when there is no prior entry', () => {
    const rows = functionHistoryRows({
      general: [
        // Deliberately unsorted input: Nov 12 before Nov 10.
        entry({
          action: 'CHANGED',
          mode: 'TEACHER_KEY_ONLY',
          changedAt: '2026-11-12T10:00:00Z',
        }),
        entry({
          action: 'CHANGED',
          mode: 'ORGANIZATION',
          changedAt: '2026-11-10T10:00:00Z',
        }),
      ],
      course: null,
      t,
      modeLabel,
      authorName: () => 'Ada',
    });

    expect(rows.map(row => row.detail)).toEqual([
      'admin.llm.functionPage.historyTable.transition{"before":"mode:ORGANIZATION","after":"mode:TEACHER_KEY_ONLY"}',
      'mode:ORGANIZATION',
    ]);
  });

  it('keeps mode transitions independent between general and course scopes', () => {
    const rows = functionHistoryRows({
      general: [
        entry({
          mode: 'OFF',
          changedAt: '2026-11-10T10:00:00Z',
        }),
      ],
      course: {
        name: 'Databases · 3K2',
        entries: [
          entry({
            mode: 'TEACHER_KEY_ONLY',
            changedAt: '2026-11-11T10:00:00Z',
          }),
          entry({
            mode: 'ORGANIZATION',
            changedAt: '2026-11-12T10:00:00Z',
          }),
        ],
      },
      t,
      modeLabel,
      authorName: () => 'Ada',
    });

    expect(rows.map(row => [row.scope, row.detail])).toEqual([
      [
        'course',
        'Databases · 3K2 · admin.llm.functionPage.historyTable.transition{"before":"mode:TEACHER_KEY_ONLY","after":"mode:ORGANIZATION"}',
      ],
      ['course', 'Databases · 3K2 · mode:TEACHER_KEY_ONLY'],
      ['general', 'mode:OFF'],
    ]);
  });

  it('skips entries without a mode when tracking prior mode and avoids A -> A transitions', () => {
    const rows = functionHistoryRows({
      general: [],
      course: {
        name: 'Algebra',
        entries: [
          entry({ action: 'CHANGED', mode: 'OFF', changedAt: '2026-11-10T10:00:00Z' }),
          entry({ action: 'REMOVED', mode: null, changedAt: '2026-11-11T10:00:00Z' }),
          entry({ action: 'CHANGED', mode: 'OFF', changedAt: '2026-11-12T10:00:00Z' }),
          entry({
            action: 'CHANGED',
            mode: 'TEACHER_KEY_ONLY',
            changedAt: '2026-11-13T10:00:00Z',
          }),
        ],
      },
      t,
      modeLabel,
      authorName: () => 'Ada',
    });

    expect(rows.map(row => row.detail)).toEqual([
      'Algebra · admin.llm.functionPage.historyTable.transition{"before":"mode:OFF","after":"mode:TEACHER_KEY_ONLY"}',
      'Algebra · mode:OFF',
      'Algebra',
      'Algebra · mode:OFF',
    ]);
  });

  it('ignores SCHEDULED and CANCELLED entries when tracking prior effective mode', () => {
    const rows = functionHistoryRows({
      general: [
        entry({ action: 'CHANGED', mode: 'OFF', changedAt: '2026-11-10T10:00:00Z' }),
        entry({
          action: 'SCHEDULED',
          mode: 'TEACHER_KEY_ONLY',
          effectiveAt: '2026-11-20T10:00:00Z',
          changedAt: '2026-11-11T10:00:00Z',
        }),
        entry({
          action: 'CANCELLED',
          mode: 'TEACHER_KEY_ONLY',
          changedAt: '2026-11-12T10:00:00Z',
        }),
        entry({ action: 'CHANGED', mode: 'ORGANIZATION', changedAt: '2026-11-13T10:00:00Z' }),
      ],
      course: null,
      t,
      modeLabel,
      authorName: () => 'Ada',
    });

    expect(rows.map(row => row.detail)).toEqual([
      'admin.llm.functionPage.historyTable.transition{"before":"mode:OFF","after":"mode:ORGANIZATION"}',
      'admin.llm.functionPage.historyTable.transition{"before":"mode:OFF","after":"mode:TEACHER_KEY_ONLY"}',
      'admin.llm.functionPage.historyTable.transition{"before":"mode:OFF","after":"mode:TEACHER_KEY_ONLY"}',
      'mode:OFF',
    ]);
  });

  it('updates prior effective mode when a scheduled change is APPLIED', () => {
    const rows = functionHistoryRows({
      general: [
        entry({ action: 'CHANGED', mode: 'OFF', changedAt: '2026-11-10T10:00:00Z' }),
        entry({
          action: 'SCHEDULED',
          mode: 'TEACHER_KEY_ONLY',
          effectiveAt: '2026-11-12T10:00:00Z',
          changedAt: '2026-11-11T10:00:00Z',
        }),
        entry({
          action: 'APPLIED',
          mode: 'TEACHER_KEY_ONLY',
          changedAt: '2026-11-12T10:00:00Z',
        }),
        entry({ action: 'CHANGED', mode: 'ORGANIZATION', changedAt: '2026-11-13T10:00:00Z' }),
      ],
      course: null,
      t,
      modeLabel,
      authorName: () => 'Ada',
    });

    expect(rows.map(row => row.detail)).toEqual([
      'admin.llm.functionPage.historyTable.transition{"before":"mode:TEACHER_KEY_ONLY","after":"mode:ORGANIZATION"}',
      'admin.llm.functionPage.historyTable.transition{"before":"mode:OFF","after":"mode:TEACHER_KEY_ONLY"}',
      'admin.llm.functionPage.historyTable.transition{"before":"mode:OFF","after":"mode:TEACHER_KEY_ONLY"}',
      'mode:OFF',
    ]);
  });

  it('resets prior mode on REMOVED in course scope so the next change shows only its new mode', () => {
    const rows = functionHistoryRows({
      general: [],
      course: {
        name: 'Algebra',
        entries: [
          entry({ action: 'CHANGED', mode: 'OFF', changedAt: '2026-11-10T10:00:00Z' }),
          entry({ action: 'REMOVED', mode: null, changedAt: '2026-11-11T10:00:00Z' }),
          entry({ action: 'CHANGED', mode: 'ORGANIZATION', changedAt: '2026-11-12T10:00:00Z' }),
        ],
      },
      t,
      modeLabel,
      authorName: () => 'Ada',
    });

    expect(rows.map(row => row.detail)).toEqual([
      'Algebra · mode:ORGANIZATION',
      'Algebra',
      'Algebra · mode:OFF',
    ]);
  });

  it('exposes effectiveAt only for SCHEDULED entries that carry one', () => {
    const rows = functionHistoryRows({
      general: [
        entry({
          action: 'SCHEDULED',
          mode: 'OFF',
          effectiveAt: '2026-11-25T12:00:00Z',
          changedAt: '2026-11-12T10:00:00Z',
        }),
        entry({
          action: 'APPLIED',
          mode: 'OFF',
          effectiveAt: '2026-11-25T12:00:00Z',
          changedAt: '2026-11-25T12:00:00Z',
        }),
      ],
      course: null,
      t,
      modeLabel,
      authorName: () => 'Ada',
    });

    expect(rows.map(row => row.effectiveAt)).toEqual([null, '2026-11-25T12:00:00Z']);
  });

  it('appends fallback details with or without cap using periodShort keys', () => {
    const rows = functionHistoryRows({
      general: [
        entry({
          mode: 'TEACHER_KEY_ONLY',
          fallbackToOrganization: true,
          fallbackCapUsd: 15,
          fallbackCapPeriod: 'WEEK',
          changedAt: '2026-11-12T10:00:00Z',
        }),
        entry({
          mode: 'TEACHER_KEY_ONLY',
          fallbackToOrganization: true,
          fallbackCapUsd: 50,
          fallbackCapPeriod: 'MONTH',
          changedAt: '2026-11-11T10:00:00Z',
        }),
        entry({
          mode: 'TEACHER_KEY_ONLY',
          fallbackToOrganization: true,
          fallbackCapUsd: 100,
          fallbackCapPeriod: 'COURSE',
          changedAt: '2026-11-10T10:00:00Z',
        }),
        entry({
          mode: 'TEACHER_KEY_ONLY',
          fallbackToOrganization: true,
          fallbackCapUsd: null,
          fallbackCapPeriod: null,
          changedAt: '2026-11-09T10:00:00Z',
        }),
        entry({
          mode: 'TEACHER_KEY_ONLY',
          fallbackToOrganization: false,
          changedAt: '2026-11-08T10:00:00Z',
        }),
      ],
      course: null,
      t,
      modeLabel,
      authorName: () => 'Ada',
    });

    expect(rows[0].detail).toBe(
      'mode:TEACHER_KEY_ONLY · admin.llm.functionPage.historyTable.fallback{"cap":15,"period":"admin.llm.policy.periodShort.WEEK"}',
    );
    expect(rows[1].detail).toBe(
      'mode:TEACHER_KEY_ONLY · admin.llm.functionPage.historyTable.fallback{"cap":50,"period":"admin.llm.policy.periodShort.MONTH"}',
    );
    expect(rows[2].detail).toBe(
      'mode:TEACHER_KEY_ONLY · admin.llm.functionPage.historyTable.fallback{"cap":100,"period":"admin.llm.policy.periodShort.COURSE"}',
    );
    expect(rows[3].detail).toBe(
      'mode:TEACHER_KEY_ONLY · admin.llm.functionPage.historyTable.fallbackNoCap',
    );
    expect(rows[4].detail).toBe('mode:TEACHER_KEY_ONLY');
  });

  it('returns an empty list when general is empty and course is null', () => {
    expect(
      functionHistoryRows({
        general: [],
        course: null,
        t,
        modeLabel,
        authorName: () => null,
      }),
    ).toEqual([]);
  });

  it('resolves system actors, named authors, and the unknown-user fallback when unresolved', () => {
    const rows = functionHistoryRows({
      general: [
        entry({ changedBy: null, changedAt: '2026-11-15T10:00:00Z' }),
        entry({ changedBy: 'SYSTEM', changedAt: '2026-11-14T10:00:00Z' }),
        entry({ changedBy: 'SYSTEM_SEED', changedAt: '2026-11-13T10:00:00Z' }),
        entry({ changedBy: 'user-1', changedAt: '2026-11-12T10:00:00Z' }),
        entry({ changedBy: 'user-blank', changedAt: '2026-11-11T10:00:00Z' }),
        entry({
          changedBy: '550e8400-e29b-41d4-a716-446655440000',
          changedAt: '2026-11-10T10:00:00Z',
        }),
      ],
      course: null,
      t,
      modeLabel,
      authorName: id => {
        if (id === 'user-1') return 'Ada Lovelace';
        if (id === 'user-blank') return '   ';
        return null;
      },
    });

    expect(rows.map(row => row.author)).toEqual([
      'admin.llm.functionPage.historyTable.system',
      'admin.llm.functionPage.historyTable.system',
      'admin.llm.functionPage.historyTable.system',
      'Ada Lovelace',
      'admin.llm.functionPage.historyTable.unknownUser',
      'admin.llm.functionPage.historyTable.unknownUser',
    ]);
    expect(rows.some(row => row.author.includes('550e8400'))).toBe(false);
  });

  it('sorts newest first by changedAt and keeps input order on timestamp ties with stable ids', () => {
    const rows = functionHistoryRows({
      general: [
        entry({ action: 'CHANGED', reason: 'g-first', changedAt: '2026-11-12T10:00:00Z' }),
        entry({ action: 'CHANGED', reason: 'g-second', changedAt: '2026-11-12T10:00:00Z' }),
        entry({ action: 'CHANGED', reason: 'g-oldest', changedAt: '2026-11-09T10:00:00Z' }),
      ],
      course: {
        name: 'Algebra',
        entries: [
          entry({ action: 'APPLIED', reason: 'c-tie', changedAt: '2026-11-12T10:00:00Z' }),
          entry({ action: 'CHANGED', reason: 'c-newest', changedAt: '2026-11-15T10:00:00Z' }),
        ],
      },
      t,
      modeLabel,
      authorName: () => 'Ada',
    });

    expect(rows.map(row => row.reason)).toEqual([
      'c-newest',
      'g-first',
      'g-second',
      'c-tie',
      'g-oldest',
    ]);
    expect(new Set(rows.map(row => row.id)).size).toBe(rows.length);
  });
});

describe('historyAuthorIds', () => {
  it('returns distinct non-system author ids in order of appearance', () => {
    const ids = historyAuthorIds([
      entry({ changedBy: null }),
      entry({ changedBy: 'SYSTEM' }),
      entry({ changedBy: 'SYSTEM_ALIGN' }),
      entry({ changedBy: 'user-1' }),
      entry({ changedBy: 'user-2' }),
      entry({ changedBy: 'user-1' }),
      entry({ changedBy: '   ' }),
    ]);

    expect(ids).toEqual(['user-1', 'user-2']);
  });
});
