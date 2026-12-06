import {
  AI_DOMAINS,
  DomainConsumption,
  isAiDomain,
  LISTED_DOMAINS,
  normalizeConsumptionFilters,
  withAllDomains,
} from './ai-consumption.models';

describe('ai-consumption.models', () => {
  describe('withAllDomains', () => {
    const tutor: DomainConsumption = {
      domain: 'tutor',
      calls: 3,
      tokensIn: 30,
      tokensOut: 10,
      costUsd: '0.0300',
      avgCostPerCallUsd: '0.0100',
      errors: 0,
      errorRatePct: '0.00',
    };

    it('keeps the domains that came first and adds the other functionalities in zero', () => {
      const all = withAllDomains([tutor]);

      expect(all.map(item => item.domain).sort()).toEqual([...LISTED_DOMAINS].sort());
      expect(all[0]).toBe(tutor);
      expect(all.slice(1).every(item => item.calls === 0 && item.costUsd === '0.0000')).toBe(true);
    });

    it('lists every domain in zero when nothing came', () => {
      expect(withAllDomains([]).map(item => item.domain)).toEqual([...LISTED_DOMAINS]);
    });

    it('givenNoCallsWithoutAFunctionality_whenListed_thenThatRowIsNotShown', () => {
      expect(withAllDomains([]).map(item => item.domain)).not.toContain('unattributed');
    });

    it('givenNoChatModerationNorPersonalizedChallenges_whenListed_thenTheyAreNotShown', () => {
      const domains = withAllDomains([]).map(item => item.domain);

      expect(domains).not.toContain('moderation');
      expect(domains).not.toContain('personalized_challenge');
    });

    it('givenCallsWithoutAFunctionality_whenListed_thenThatRowIsShown', () => {
      const unattributed: DomainConsumption = { ...tutor, domain: 'unattributed' };

      expect(withAllDomains([unattributed])[0]).toBe(unattributed);
    });
  });

  it('lists the fourteen domains T07 records, unattributed included, and the calibration copilot', () => {
    expect(AI_DOMAINS.length).toBe(14);
    expect(AI_DOMAINS).toContain('calibration_copilot');
    expect(AI_DOMAINS).toContain('assistant');
    expect(AI_DOMAINS).toContain('authoring');
    expect(AI_DOMAINS).toContain('practical_grader');
    expect(AI_DOMAINS).toContain('assistant');
    expect(AI_DOMAINS).toContain('unattributed');
  });

  it('recognizes every domain of the closed list', () => {
    for (const domain of AI_DOMAINS) {
      expect(isAiDomain(domain)).toBe(true);
    }
  });

  it('rejects a domain outside the list and values that are not text', () => {
    expect(isAiDomain('Tutor')).toBe(false);
    expect(isAiDomain('personalizedChallenge')).toBe(false);
    expect(isAiDomain('')).toBe(false);
    expect(isAiDomain(undefined)).toBe(false);
    expect(isAiDomain(3)).toBe(false);
  });

  describe('normalizeConsumptionFilters', () => {
    it('preserves valid date range when from <= to', () => {
      const filters = normalizeConsumptionFilters({
        from: '2026-04-01',
        to: '2026-04-30',
        includeNonAi: false,
      });
      expect(filters.from).toBe('2026-04-01');
      expect(filters.to).toBe('2026-04-30');
    });

    it('clamps to to from when from > to', () => {
      const filters = normalizeConsumptionFilters({
        from: '2026-04-30',
        to: '2026-04-01',
        includeNonAi: true,
      });
      expect(filters.from).toBe('2026-04-30');
      expect(filters.to).toBe('2026-04-30');
      expect(filters.includeNonAi).toBe(true);
    });

    it('handles undefined or partial dates without error', () => {
      const filtersFromOnly = normalizeConsumptionFilters({
        from: '2026-04-30',
        includeNonAi: false,
      });
      expect(filtersFromOnly.from).toBe('2026-04-30');
      expect(filtersFromOnly.to).toBeUndefined();

      const filtersToOnly = normalizeConsumptionFilters({
        to: '2026-04-01',
        includeNonAi: false,
      });
      expect(filtersToOnly.from).toBeUndefined();
      expect(filtersToOnly.to).toBe('2026-04-01');
    });
  });
});
