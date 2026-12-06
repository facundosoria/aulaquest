import { EvidenceFlag } from '../evidence-panel.models';
import { evidenceFlagFacts } from './evidence-flag-facts';

const flag = (code: string, detail: unknown): EvidenceFlag => ({
  code,
  severity: 'REVIEW',
  evidenceEventIds: [],
  detail,
});

describe('evidenceFlagFacts', () => {
  it('turns the backend detail into the numbers of the sentence', () => {
    expect(
      evidenceFlagFacts(
        flag('PASTE_BURST_VS_AI', { pasteChars: 2500, similarity: 0.756, windowSeconds: 300 }),
      ),
    ).toEqual({ chars: 2500, similarity: 76, window: 300 });
    expect(evidenceFlagFacts(flag('EXTERNAL_PASTE', { chars: 800, file: 'Main.java' }))).toEqual({
      chars: 800,
      file: 'Main.java',
    });
    expect(
      evidenceFlagFacts(
        flag('PASTE_AFTER_FOCUS_LOSS', { chars: 700, absenceSeconds: 45, secondsAfterReturn: 30 }),
      ),
    ).toEqual({ chars: 700, absence: 45, after: 30 });
    expect(evidenceFlagFacts(flag('SUDDEN_COMPLETION', { chars: 900, path: 'a/B.java' }))).toEqual({
      chars: 900,
      file: 'a/B.java',
    });
    expect(
      evidenceFlagFacts(
        flag('TYPING_PACE_EXCEEDED', {
          chars: 600,
          edits: 4,
          charsPerMinute: 600,
          maxCharsPerMinute: 400,
        }),
      ),
    ).toEqual({ chars: 600, edits: 4, rate: 600, max: 400 });
    expect(
      evidenceFlagFacts(
        flag('UNEXPLAINED_DIFF_LINES', { unexplainedAddedLines: 12, unexplainedRemovedLines: 3 }),
      ),
    ).toEqual({ added: 12, removed: 3 });
    expect(evidenceFlagFacts(flag('PUSH_WITHOUT_TELEMETRY', { windowSeconds: 300 }))).toEqual({
      minutes: 5,
    });
    expect(evidenceFlagFacts(flag('EGRESS_BLOCKED', { count: 2, host: 'example.com' }))).toEqual({
      count: 2,
      host: 'example.com',
    });
  });

  it('turns the details of the integrity signals into the numbers of their sentences', () => {
    expect(
      evidenceFlagFacts(flag('EGRESS_TO_WATCHED_HOST', { count: 3, host: 'api.chatgpt.com' })),
    ).toEqual({ count: 3, host: 'api.chatgpt.com' });
    expect(evidenceFlagFacts(flag('LARGE_INSERTION', { chars: 900, file: 'Main.java' }))).toEqual({
      chars: 900,
      file: 'Main.java',
    });
    expect(
      evidenceFlagFacts(flag('CUMULATIVE_EXTERNAL_PASTE', { totalChars: 3200, events: 7 })),
    ).toEqual({ total: 3200, events: 7 });
    expect(
      evidenceFlagFacts(flag('SHARED_EXTERNAL_PASTE', { chars: 500, otherAttempts: 2 })),
    ).toEqual({ chars: 500, others: 2 });
    expect(evidenceFlagFacts(flag('SHARED_DEVICE', { otherAttempts: 1 }))).toEqual({ others: 1 });
    expect(
      evidenceFlagFacts(flag('LINEAR_AUTHORSHIP', { addedChars: 2500, removedChars: 40 })),
    ).toEqual({ added: 2500, removed: 40 });
    expect(evidenceFlagFacts(flag('FIRST_RUN_SUCCESS', { addedChars: 1800 }))).toEqual({
      added: 1800,
    });
    expect(
      evidenceFlagFacts(
        flag('RETURN_THEN_BURST', { chars: 900, windowSeconds: 120, absenceSeconds: 900 }),
      ),
    ).toEqual({ chars: 900, window: 120, absence: 900 });
  });

  it('returns nothing for an integrity signal whose detail lacks what the sentence needs', () => {
    expect(evidenceFlagFacts(flag('SHARED_DEVICE', {}))).toBeNull();
    expect(evidenceFlagFacts(flag('LARGE_INSERTION', { chars: 900 }))).toBeNull();
    expect(evidenceFlagFacts(flag('RETURN_THEN_BURST', null))).toBeNull();
  });

  it('returns nothing when the detail is missing or the code has no sentence', () => {
    expect(evidenceFlagFacts(flag('EXTERNAL_PASTE', null))).toBeNull();
    expect(evidenceFlagFacts(flag('EXTERNAL_PASTE', { chars: 800 }))).toBeNull();
    expect(
      evidenceFlagFacts(flag('UNEXPLAINED_DIFF_LINES', { reason: 'TREE_HASH_CHANGED' })),
    ).toBeNull();
    expect(evidenceFlagFacts(flag('CLOCK_SKEW', { skewMs: 9000 }))).toBeNull();
  });
});
