import {
  codeOriginShares,
  evidenceAiTurnEndpoint,
  evidenceAiUsageEndpoint,
  hasAiActivity,
  ratioPercent,
} from './evidence-ai-usage';

describe('evidence AI usage helpers', () => {
  it('builds the contract 09 read paths', () => {
    expect(evidenceAiUsageEndpoint('a1')).toBe(
      '/practical-challenge/assessment/attempts/a1/evidence/ai-usage',
    );
    expect(evidenceAiTurnEndpoint('a1', 't1')).toBe(
      '/practical-challenge/assessment/attempts/a1/evidence/ai-turns/t1',
    );
  });

  it('splits the final code by origin and never divides by zero', () => {
    const shares = codeOriginShares({
      humanLines: 140,
      aiPastedLines: 12,
      unknownLines: 3,
    });
    expect(shares.map(share => share.key)).toEqual([
      'human',
      'agentApplied',
      'agentAppliedThenEdited',
      'aiPasted',
      'unknown',
    ]);
    expect(shares.map(share => share.percent)).toEqual([90, 0, 0, 8, 2]);
    expect(codeOriginShares(null).every(share => share.percent === 0)).toBe(true);
    expect(codeOriginShares({ humanLines: -4 }).every(share => share.lines === 0)).toBe(true);
  });

  it('detects whether the attempt has any AI activity', () => {
    expect(hasAiActivity(null)).toBe(false);
    expect(hasAiActivity({ messagesByProfile: { tutor: 0, ask: 0, agent: 0 } })).toBe(false);
    expect(hasAiActivity({ messagesByProfile: { ask: 2 } })).toBe(true);
    expect(hasAiActivity({ turns: [{ turnId: 't' }] })).toBe(true);
    expect(hasAiActivity({ codeOriginBreakdown: { aiPastedLines: 1 } })).toBe(true);
  });

  it('turns a ratio into a clamped whole percent', () => {
    expect(ratioPercent(0.21)).toBe(21);
    expect(ratioPercent(1.7)).toBe(100);
    expect(ratioPercent(null)).toBeNull();
  });
});
