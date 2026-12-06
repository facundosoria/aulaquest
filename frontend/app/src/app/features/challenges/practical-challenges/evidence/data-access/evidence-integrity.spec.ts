import {
  CodeProvenance,
  courseIntegrityEndpoint,
  evidenceProvenanceEndpoint,
  evidenceSimilarityEndpoint,
  provenanceShares,
  similarityPercent,
} from './evidence-integrity';

describe('evidence integrity data access', () => {
  it('reads each panel from its own private route', () => {
    expect(evidenceSimilarityEndpoint('a1')).toBe(
      '/practical-challenge/assessment/attempts/a1/similarity',
    );
    expect(evidenceProvenanceEndpoint('a1')).toBe(
      '/practical-challenge/assessment/attempts/a1/evidence/provenance',
    );
    expect(courseIntegrityEndpoint('c1')).toBe(
      '/practical-challenge/courses/c1/attempts/integrity',
    );
  });

  it('turns a similarity score into a clamped whole percent', () => {
    expect(similarityPercent(0.826)).toBe(83);
    expect(similarityPercent(1.4)).toBe(100);
    expect(similarityPercent(-0.2)).toBe(0);
  });

  it('shares the total between the five origins and never divides by zero', () => {
    const provenance: CodeProvenance = {
      attemptId: 'a1',
      estimated: true,
      typedChars: 500,
      pastedChars: 300,
      aiSimilarChars: 100,
      unexplainedChars: 100,
      agentAppliedChars: 0,
      totalChars: 1000,
    };
    expect(provenanceShares(provenance)).toEqual([
      { key: 'typed', chars: 500, percent: 50 },
      { key: 'pasted', chars: 300, percent: 30 },
      { key: 'aiSimilar', chars: 100, percent: 10 },
      { key: 'unexplained', chars: 100, percent: 10 },
      { key: 'agentApplied', chars: 0, percent: 0 },
    ]);
    expect(
      provenanceShares({
        ...provenance,
        typedChars: 0,
        pastedChars: 0,
        aiSimilarChars: 0,
        unexplainedChars: -5,
      }).map(share => share.percent),
    ).toEqual([0, 0, 0, 0, 0]);
  });

  it('counts what an agent applied, which the back reports apart from typing and pastes', () => {
    const provenance: CodeProvenance = {
      attemptId: 'a1',
      estimated: true,
      typedChars: 36,
      pastedChars: 0,
      aiSimilarChars: 0,
      unexplainedChars: 0,
      agentAppliedChars: 64,
      totalChars: 100,
    };
    expect(provenanceShares(provenance).find(share => share.key === 'agentApplied')).toEqual({
      key: 'agentApplied',
      chars: 64,
      percent: 64,
    });
    const { agentAppliedChars: _omitted, ...older } = provenance;
    expect(provenanceShares(older).find(share => share.key === 'agentApplied')?.chars).toBe(0);
  });
});
