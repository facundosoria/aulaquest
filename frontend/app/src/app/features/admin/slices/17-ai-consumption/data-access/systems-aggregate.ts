import { AiDomain, DomainDetail, ModelConsumption } from './ai-consumption.models';
import { sumUsd } from './decimal-usd';

/** Shown instead of a cost when one of the amounts it adds up cannot be read. */
export const UNREADABLE_COST = '—';

/** Answer of the detail of one domain: the detail, or the failure of its request. */
export type DomainDetailOutcome =
  | { readonly domain: AiDomain; readonly detail: DomainDetail }
  | { readonly domain: AiDomain; readonly error: unknown };

/** Tokens of one provider, added up over the models of every domain that loaded. */
export interface ProviderTokens {
  readonly providerKey: string;
  readonly calls: number;
  readonly tokensIn: number;
  readonly tokensOut: number;
  /** Tokens in plus tokens out. */
  readonly tokens: number;
}

/** Latency percentiles of one domain with calls in the period. */
export interface DomainLatency {
  readonly domain: AiDomain;
  readonly calls: number;
  readonly p50: number;
  readonly p95: number;
}

/** Technical metrics of the "Systems" tab. Nothing about users, students or courses. */
export interface SystemsOverview {
  /** Providers, most tokens first. */
  readonly providers: readonly ProviderTokens[];
  /** One row per provider and model, grouped in the order of `providers`, most tokens first. */
  readonly models: readonly ModelConsumption[];
  /** Domains with calls, in the order of the closed list. */
  readonly latency: readonly DomainLatency[];
  /** Domains whose detail did not load. */
  readonly failedDomains: readonly AiDomain[];
  /** Failure of the first domain that did not load; null when every domain loaded. */
  readonly firstError: unknown;
}

/**
 * Joins the detail of every domain into the metrics of the "Systems" tab: the tokens per provider
 * and per model (the models of each domain added up by provider and model) and the p50 / p95
 * latency of each domain. A domain without calls has no latency (the service answers it in zero),
 * so it is left out. A domain that failed is only listed in `failedDomains`.
 *
 * @param outcomes answer of each domain, in the order of the closed list.
 * @returns the metrics of what loaded.
 */
export function aggregateSystems(outcomes: readonly DomainDetailOutcome[]): SystemsOverview {
  const details = outcomes.flatMap(outcome => ('detail' in outcome ? [outcome.detail] : []));
  const failed = outcomes.flatMap(outcome => ('error' in outcome ? [outcome] : []));
  const models = mergeModels(details.flatMap(detail => detail.models));
  const providers = providerTotals(models);
  const rank = new Map(providers.map((provider, index) => [provider.providerKey, index]));
  return {
    providers,
    models: [...models].sort(
      (a, b) =>
        (rank.get(a.providerKey) ?? 0) - (rank.get(b.providerKey) ?? 0) ||
        tokensOf(b) - tokensOf(a) ||
        a.model.localeCompare(b.model),
    ),
    latency: details
      .filter(detail => detail.calls > 0)
      .map(detail => ({
        domain: detail.domain,
        calls: detail.calls,
        p50: detail.latencyMs.p50,
        p95: detail.latencyMs.p95,
      })),
    failedDomains: failed.map(outcome => outcome.domain),
    firstError: failed[0]?.error ?? null,
  };
}

/** Tokens in plus tokens out of a model. */
function tokensOf(model: ModelConsumption): number {
  return model.tokensIn + model.tokensOut;
}

/** The same provider and model in several domains becomes one row. */
function mergeModels(models: readonly ModelConsumption[]): ModelConsumption[] {
  const byKey = new Map<string, ModelConsumption[]>();
  for (const model of models) {
    const key = `${model.providerKey}\u0000${model.model}`;
    byKey.set(key, [...(byKey.get(key) ?? []), model]);
  }
  return [...byKey.values()].map(group => ({
    providerKey: group[0].providerKey,
    model: group[0].model,
    calls: sum(group, model => model.calls),
    tokensIn: sum(group, model => model.tokensIn),
    tokensOut: sum(group, model => model.tokensOut),
    costUsd: sumUsd(group.map(model => model.costUsd)) ?? UNREADABLE_COST,
    errors: sum(group, model => model.errors),
  }));
}

/** Totals of each provider, most tokens first (then by key, so the order is stable). */
function providerTotals(models: readonly ModelConsumption[]): ProviderTokens[] {
  const keys = [...new Set(models.map(model => model.providerKey))];
  return keys
    .map(providerKey => {
      const own = models.filter(model => model.providerKey === providerKey);
      const tokensIn = sum(own, model => model.tokensIn);
      const tokensOut = sum(own, model => model.tokensOut);
      return {
        providerKey,
        calls: sum(own, model => model.calls),
        tokensIn,
        tokensOut,
        tokens: tokensIn + tokensOut,
      };
    })
    .sort((a, b) => b.tokens - a.tokens || a.providerKey.localeCompare(b.providerKey));
}

function sum<T>(items: readonly T[], value: (item: T) => number): number {
  return items.reduce((total, item) => total + value(item), 0);
}
