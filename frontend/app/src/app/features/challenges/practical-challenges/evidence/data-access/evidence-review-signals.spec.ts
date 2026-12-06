import { EvidenceFlag } from '../evidence-panel.models';
import {
  evidenceReviewSignals,
  evidenceReviewSignalTone,
  evidenceSignalCategory,
  evidenceSignalSections,
} from './evidence-review-signals';

describe('evidenceReviewSignals', () => {
  it('uses neutral information up to one signal, warning from two and danger above five', () => {
    for (const count of [0, 1]) expect(evidenceReviewSignalTone(count)).toBe('info');
    for (const count of [2, 3, 5]) expect(evidenceReviewSignalTone(count)).toBe('warning');
    for (const count of [6, 10, 100]) expect(evidenceReviewSignalTone(count)).toBe('danger');
  });
  const flag = (code: string, evidenceEventIds: string[]): EvidenceFlag => ({
    code,
    severity: 'REVIEW',
    evidenceEventIds,
    detail: null,
  });

  it('counts signals by type and deduplicates events within and across types', () => {
    const result = evidenceReviewSignals([
      flag('PASTE_BURST_VS_AI', ['a', 'b', 'a']),
      flag('PASTE_BURST_VS_AI', ['b', 'c']),
      flag('CLOCK_SKEW', ['c']),
      flag('UNEXPLAINED_GAP', []),
    ]);
    expect(result.count).toBe(4);
    expect(result.eventCount).toBe(3);
    expect(
      result.groups.map(({ code, labelKey, count, eventCount, eventIds }) => ({
        code,
        labelKey,
        count,
        eventCount,
        eventIds,
      })),
    ).toEqual([
      {
        code: 'PASTE_BURST_VS_AI',
        labelKey: 'pasteBurstVsAi',
        count: 2,
        eventCount: 3,
        eventIds: ['a', 'b', 'c'],
      },
      { code: 'CLOCK_SKEW', labelKey: 'clockSkew', count: 1, eventCount: 1, eventIds: ['c'] },
      {
        code: 'UNEXPLAINED_GAP',
        labelKey: 'unexplainedGap',
        count: 1,
        eventCount: 0,
        eventIds: [],
      },
    ]);
    expect(result.groups[0].flags.length).toBe(2);
  });

  it('does not invent suspicion and gives unknown signals a human fallback', () => {
    expect(evidenceReviewSignals([])).toEqual({ count: 0, eventCount: 0, groups: [] });
    expect(evidenceReviewSignals([flag('FUTURE_SIGNAL', [])]).groups[0].labelKey).toBe('unknown');
  });

  it('keeps connection and integrity notes out of the behavior signals that set the priority', () => {
    const sections = evidenceSignalSections([
      flag('EXTERNAL_PASTE', ['a']),
      flag('SUDDEN_COMPLETION', ['b']),
      flag('UNEXPLAINED_GAP', []),
      flag('CLOCK_SKEW', ['c']),
      flag('EGRESS_BLOCKED', ['d']),
      flag('CHAIN_BREAK', ['e']),
    ]);
    expect(sections.review.groups.map(group => group.code)).toEqual([
      'EXTERNAL_PASTE',
      'SUDDEN_COMPLETION',
    ]);
    expect(sections.integrity.groups.map(group => group.code)).toEqual(['CHAIN_BREAK']);
    expect(sections.technical.groups.map(group => group.code)).toEqual([
      'UNEXPLAINED_GAP',
      'CLOCK_SKEW',
      'EGRESS_BLOCKED',
    ]);
  });

  it('treats a changed device as a behavior signal and counts every new integrity signal as one', () => {
    const sections = evidenceSignalSections([
      flag('DEVICE_CHANGED', ['a']),
      flag('EGRESS_TO_WATCHED_HOST', ['b']),
      flag('LARGE_INSERTION', ['c']),
      flag('CUMULATIVE_EXTERNAL_PASTE', ['d']),
      flag('SHARED_EXTERNAL_PASTE', ['e']),
      flag('SHARED_DEVICE', []),
      flag('LINEAR_AUTHORSHIP', ['f']),
      flag('FIRST_RUN_SUCCESS', ['g']),
      flag('RETURN_THEN_BURST', ['h']),
    ]);
    expect(sections.review.groups.map(group => group.code)).toEqual([
      'DEVICE_CHANGED',
      'EGRESS_TO_WATCHED_HOST',
      'LARGE_INSERTION',
      'CUMULATIVE_EXTERNAL_PASTE',
      'SHARED_EXTERNAL_PASTE',
      'SHARED_DEVICE',
      'LINEAR_AUTHORSHIP',
      'FIRST_RUN_SUCCESS',
      'RETURN_THEN_BURST',
    ]);
    expect(sections.review.groups.some(group => group.labelKey === 'unknown')).toBe(false);
    expect(sections.technical.groups).toEqual([]);
  });

  it('trusts the category the backend sends and falls back to the code, then to a review signal', () => {
    expect(evidenceSignalCategory({ ...flag('CLOCK_SKEW', []), category: 'REVIEW_SIGNAL' })).toBe(
      'REVIEW_SIGNAL',
    );
    expect(evidenceSignalCategory(flag('CLOCK_SKEW', []))).toBe('TECHNICAL_NOTE');
    expect(evidenceSignalCategory(flag('FUTURE_SIGNAL', []))).toBe('REVIEW_SIGNAL');
    expect(evidenceSignalCategory({ ...flag('CLOCK_SKEW', []), category: 'NOPE' })).toBe(
      'TECHNICAL_NOTE',
    );
  });
});
