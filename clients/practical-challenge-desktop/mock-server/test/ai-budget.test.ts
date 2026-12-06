import { describe, expect, it } from 'vitest';
import { mockAiBudget } from '../src/ai-budget';

describe('MOCK_AI_BUDGET', () => {
  it('reads used/max as a limited budget', () => {
    expect(mockAiBudget('1/5')).toEqual({ turns_used: 1, turns_max: 5, steps_used: 4 });
    expect(mockAiBudget(' 0/20 ')).toEqual({ turns_used: 0, turns_max: 20, steps_used: 0 });
  });

  it('reads a missing or inf maximum as unlimited consultations', () => {
    expect(mockAiBudget('3')).toEqual({ turns_used: 3, turns_max: null, steps_used: 12 });
    expect(mockAiBudget('3/inf')).toEqual({ turns_used: 3, turns_max: null, steps_used: 12 });
    expect(mockAiBudget('3/')).toEqual({ turns_used: 3, turns_max: null, steps_used: 12 });
  });

  it('means no budget at all when unset or unreadable', () => {
    for (const raw of [undefined, '', 'x', '-1/5', '1/0', '1/x', '1/5/6', '1.5/5']) {
      expect(mockAiBudget(raw)).toBeUndefined();
    }
  });
});
