import { describe, expect, it } from 'vitest';

import { AiDomain, DomainDetail, ModelConsumption } from './ai-consumption.models';
import { aggregateSystems, DomainDetailOutcome, UNREADABLE_COST } from './systems-aggregate';

function model(overrides: Partial<ModelConsumption>): ModelConsumption {
  return {
    providerKey: 'openai',
    model: 'gpt-4o-mini',
    calls: 1,
    tokensIn: 10,
    tokensOut: 5,
    costUsd: '0.0100',
    errors: 0,
    ...overrides,
  };
}

function detail(domain: AiDomain, models: ModelConsumption[], p50 = 0, p95 = 0): DomainDetail {
  const calls = models.reduce((total, item) => total + item.calls, 0);
  return {
    domain,
    calls,
    tokensIn: 0,
    tokensOut: 0,
    costUsd: '0.0000',
    avgCostPerCallUsd: '0.0000',
    errors: 0,
    errorRatePct: '0.00',
    period: { from: '2026-10-16', to: '2026-10-23' },
    includeNonAi: false,
    estimated: true,
    latencyMs: { p50, p95 },
    models,
  };
}

const loaded = (value: DomainDetail): DomainDetailOutcome => ({
  domain: value.domain,
  detail: value,
});

describe('aggregateSystems', () => {
  it('aggregateSystems_sameModelInSeveralDomains_addsItUpInOneRowAndInItsProvider', () => {
    // GIVEN
    const outcomes = [
      loaded(
        detail('tutor', [
          model({ calls: 2, tokensIn: 100, tokensOut: 40, costUsd: '0.1000', errors: 1 }),
        ]),
      ),
      loaded(detail('rag', [model({ calls: 3, tokensIn: 50, tokensOut: 10, costUsd: '0.0250' })])),
    ];

    // WHEN
    const overview = aggregateSystems(outcomes);

    // THEN
    expect(overview.models).toEqual([
      model({ calls: 5, tokensIn: 150, tokensOut: 50, costUsd: '0.1250', errors: 1 }),
    ]);
    expect(overview.providers).toEqual([
      { providerKey: 'openai', calls: 5, tokensIn: 150, tokensOut: 50, tokens: 200 },
    ]);
  });

  it('aggregateSystems_severalProviders_sortsProvidersByTokensAndGroupsTheirModels', () => {
    // GIVEN
    const outcomes = [
      loaded(
        detail('tutor', [
          model({ providerKey: 'openai', model: 'small', tokensIn: 10, tokensOut: 0 }),
          model({ providerKey: 'anthropic', model: 'haiku', tokensIn: 500, tokensOut: 0 }),
          model({ providerKey: 'openai', model: 'large', tokensIn: 90, tokensOut: 0 }),
        ]),
      ),
    ];

    // WHEN
    const overview = aggregateSystems(outcomes);

    // THEN
    expect(overview.providers.map(provider => provider.providerKey)).toEqual([
      'anthropic',
      'openai',
    ]);
    expect(overview.models.map(row => `${row.providerKey}/${row.model}`)).toEqual([
      'anthropic/haiku',
      'openai/large',
      'openai/small',
    ]);
  });

  it('aggregateSystems_domainWithoutCalls_leavesItOutOfTheLatency', () => {
    // GIVEN
    const outcomes = [
      loaded(detail('tutor', [model({ calls: 4 })], 820, 2400)),
      loaded(detail('moderation', [])),
    ];

    // WHEN
    const overview = aggregateSystems(outcomes);

    // THEN
    expect(overview.latency).toEqual([{ domain: 'tutor', calls: 4, p50: 820, p95: 2400 }]);
  });

  it('aggregateSystems_oneDomainFailed_keepsTheRestAndNamesTheFailedOne', () => {
    // GIVEN
    const failure = new Error('503');
    const outcomes: DomainDetailOutcome[] = [
      loaded(detail('tutor', [model({})], 100, 200)),
      { domain: 'evaluator', error: failure },
      { domain: 'rag', error: new Error('500') },
    ];

    // WHEN
    const overview = aggregateSystems(outcomes);

    // THEN
    expect(overview.failedDomains).toEqual(['evaluator', 'rag']);
    expect(overview.firstError).toBe(failure);
    expect(overview.latency.map(item => item.domain)).toEqual(['tutor']);
    expect(overview.providers.length).toBe(1);
  });

  it('aggregateSystems_everythingLoaded_hasNoFailure', () => {
    // GIVEN / WHEN
    const overview = aggregateSystems([loaded(detail('agent', []))]);

    // THEN
    expect(overview.failedDomains).toEqual([]);
    expect(overview.firstError).toBeNull();
    expect(overview.models).toEqual([]);
    expect(overview.providers).toEqual([]);
  });

  it('aggregateSystems_unreadableCost_marksTheCostInsteadOfShowingAPartialSum', () => {
    // GIVEN
    const outcomes = [
      loaded(detail('tutor', [model({ costUsd: 'oops' })])),
      loaded(detail('rag', [model({ costUsd: '1.0000' })])),
    ];

    // WHEN
    const overview = aggregateSystems(outcomes);

    // THEN
    expect(overview.models[0].costUsd).toBe(UNREADABLE_COST);
  });
});
