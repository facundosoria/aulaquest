import { AiUsageFeedback } from './ai-usage-feedback.models';
import { aiUsageVerdictOf } from './ai-usage-feedback.rules';

const feedbackOf = (...items: [string, string][]): AiUsageFeedback => ({
  feedback: items.map(([code, kind]) => ({ code, kind })),
});

describe('aiUsageVerdictOf', () => {
  it('returns null without feedback', () => {
    expect(aiUsageVerdictOf(null)).toBeNull();
    expect(aiUsageVerdictOf(undefined)).toBeNull();
    expect(aiUsageVerdictOf({ available: false, feedback: [] })).toBeNull();
  });

  it('says none when the attempt had no AI', () => {
    expect(aiUsageVerdictOf(feedbackOf(['NO_AI_USED', 'NOTE']))).toBe('none');
  });

  it('says good when strengths outnumber improvements', () => {
    expect(
      aiUsageVerdictOf(
        feedbackOf(
          ['PLANNED_FIRST', 'STRENGTH'],
          ['GAVE_CONTEXT', 'STRENGTH'],
          ['HIT_LIMITS', 'IMPROVE'],
        ),
      ),
    ).toBe('good');
  });

  it('returns null when there is no strength or improvement to evaluate', () => {
    expect(aiUsageVerdictOf({ feedback: [] })).toBeNull();
    expect(aiUsageVerdictOf({})).toBeNull();
    expect(aiUsageVerdictOf(feedbackOf(['SOME_NOTE', 'NOTE']))).toBeNull();
  });

  it('says improve on a tie or on more improvements', () => {
    expect(
      aiUsageVerdictOf(feedbackOf(['PLANNED_FIRST', 'STRENGTH'], ['HIT_LIMITS', 'IMPROVE'])),
    ).toBe('improve');
    expect(aiUsageVerdictOf(feedbackOf(['HIT_LIMITS', 'IMPROVE']))).toBe('improve');
  });
});
