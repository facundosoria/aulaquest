import { DecimalUsd } from './decimal-usd';

/**
 * Models of the AI consumption screens (Backoffice, Backoffice), as the llm-service (Servicio de LLM / Inteligencia Artificial) answers
 * them under `/api/llm/admin/**`. The contract is aligned with `llm-service.openapi.yaml` 4.27.0:
 * summary, providers, domains, timeseries and the per-credential keys [4.17.0]. `GET
 * /consumption/providers` is a `ProviderBalanceList`: one row per provider with the sum of its keys
 * (`keys`, `withoutKeyUsd`), not one row per vault key. `balance.undeclaredProviders` came in 4.24.0;
 * the 4.26.0 change (decision models) does not touch consumption. Users and course budget remain
 * 3.7.0 (not merged yet).
 *
 * The wire is snake_case; `caseConverterInterceptor` turns the keys of every body into camelCase,
 * so these models are camelCase. Values are not converted: domain names, enums and dates arrive as
 * the service sends them. Amounts are always `DecimalUsd` strings and percentages are strings too.
 * A version in brackets names the contract version that introduced that endpoint or field, not the
 * current one.
 */

/** A percentage as the service sends it, with two decimals (`"25.00"`). */
export type PercentString = string;

/** Domains the service measures (closed list). `unattributed` groups calls without a domain. */
export const AI_DOMAINS = [
  'tutor',
  'agent',
  'personalized_challenge',
  'evaluator',
  'rag',
  'moderation',
  'generator',
  'authoring',
  'open_answer_grader',
  'practical_grader',
  'calibration_copilot',
  'assistant',
  'platform',
  'unattributed',
] as const;

/** One of the domains the service measures. */
export type AiDomain = (typeof AI_DOMAINS)[number];

/**
 * Domains shown only when they have calls: `unattributed` is the bucket of calls that came without
 * a functionality, `personalized_challenge` has no caller in llm-service yet, and `moderation` (the
 * chat moderation) does not reach the AI Gateway while the chat uses its local classifier.
 */
const ON_USE_DOMAINS: ReadonlySet<AiDomain> = new Set<AiDomain>([
  'unattributed',
  'personalized_challenge',
  'moderation',
]);

/** The domains a screen lists even without usage. */
export const LISTED_DOMAINS: readonly AiDomain[] = AI_DOMAINS.filter(
  domain => !ON_USE_DOMAINS.has(domain),
);

/**
 * Whether a value is one of the domains the service measures.
 *
 * @param value value to check, for example a route parameter.
 * @returns true when it belongs to the closed list.
 */
export function isAiDomain(value: unknown): value is AiDomain {
  return typeof value === 'string' && (AI_DOMAINS as readonly string[]).includes(value);
}

/** Size of the periods of the timeseries. A week is ISO (Monday to Sunday); everything is UTC. */
export type Granularity = 'day' | 'week' | 'month';

/** Role whose consumption the users screen lists. */
export type ConsumptionRole = 'PROFESSOR' | 'STUDENT';

/** Filters most consumption queries share. */
export interface ConsumptionFilters {
  /** First day of the range (`YYYY-MM-DD`, UTC, inclusive); the service defaults to day 1 of the month. */
  from?: string;
  /** Last day of the range (`YYYY-MM-DD`, UTC, inclusive); the service defaults to today. */
  to?: string;
  /** Whether courses without AI are counted; false by default. */
  includeNonAi: boolean;
}

/**
 * Normalizes consumption filters ensuring `from <= to`. If `from > to`, `to` is clamped to `from`.
 *
 * @param filters raw consumption filters.
 * @returns normalized consumption filters.
 */
export function normalizeConsumptionFilters(filters: ConsumptionFilters): ConsumptionFilters {
  const { from, to, includeNonAi } = filters;
  const validTo = from && to && from > to ? from : to;
  return {
    from,
    to: validTo,
    includeNonAi,
  };
}

/** Range the service measured. */
export interface ConsumptionPeriod {
  from: string;
  to: string;
}

/** Month the summary measures: the one that contains `to`. */
export interface MonthConsumption {
  /** Month as `YYYY-MM`. */
  month: string;
  costUsd: DecimalUsd;
  calls: number;
  tokensIn: number;
  tokensOut: number;
  ceilingUsd: DecimalUsd;
  ceilingUsedPct: PercentString;
  /** Linear projection of the cost at the end of the month. */
  projectedCloseUsd: DecimalUsd;
  /** True while the month has not ended. */
  isPartial: boolean;
}

/** Money of the providers with usage, added up. */
export interface FundsBalance {
  fundedUsd: DecimalUsd;
  consumedUsd: DecimalUsd;
  remainingUsd: DecimalUsd;
  /**
   * Providers with usage that never had their funds declared [4.24.0]. Optional: a service older
   * than 4.24.0 does not send it, and an absent value means none.
   */
  undeclaredProviders?: number;
}

/** `GET /api/llm/admin/consumption/summary` [3.6.0]. */
export interface ConsumptionSummary {
  period: ConsumptionPeriod;
  includeNonAi: boolean;
  month: MonthConsumption;
  balance: FundsBalance;
  estimated: boolean;
}

/** Whether the balance of a provider is the one the admin declared or one read from the provider. */
export type LiveStatus = 'DECLARED_ONLY' | 'LIVE';

/** Balance read from the provider; only present when `liveStatus` is `LIVE` (never today). */
export interface LiveCredit {
  remainingUsd: DecimalUsd;
  checkedAt: string;
}

/** Last time the admin declared the funds of a provider. */
export interface FundsUpdate {
  /** UUID of the admin; names come from Identity, not from this service. */
  by: string;
  at: string;
}

/**
 * One provider with usage. Since 4.17.0 its money is the sum of its global and course keys: the
 * balance is kept per key, so a provider with no keys has no balance.
 */
export interface ProviderConsumption extends FundsBalance {
  providerKey: string;
  displayName: string;
  liveStatus: LiveStatus;
  liveCredit: LiveCredit | null;
  lastFundsUpdate: FundsUpdate | null;
  /** How many keys it adds up [4.17.0]. */
  keys?: number;
  /** Usage recorded without a key (older calls, keys from the environment): it has no balance. */
  withoutKeyUsd?: DecimalUsd;
  /** What its keys spent in the period asked for [4.17.0]. */
  periodSpentUsd?: DecimalUsd;
  /** What it spent without a key in that period [4.17.0]. */
  periodWithoutKeyUsd?: DecimalUsd;
}

/** `SET` fixes the balance of a key and its usage counts from then; `TOP_UP` adds an amount. */
export type KeyFundsMovementKind = 'SET' | 'TOP_UP';

/** The last load of a key's balance. */
export interface KeyFundsMovement {
  kind: KeyFundsMovementKind;
  amountUsd: DecimalUsd;
  /** UUID of whoever loaded it. */
  by: string;
  at: string;
}

/**
 * Approximate balance of one key [4.17.0]: what was loaded since its last correction minus the
 * cost of the tokens its calls used since then. Informative only, it never blocks a call.
 */
export interface KeyFunds {
  fundedUsd: DecimalUsd;
  consumedUsd: DecimalUsd;
  /** Negative when more was spent than loaded. */
  remainingUsd: DecimalUsd;
  /** Usage counts from here; null when it was never loaded (then all its usage counts). */
  since: string | null;
  lastMovement: KeyFundsMovement | null;
}

/** Where a key lives, as llm-service names it. */
export type KeyScope = 'GLOBAL' | 'COURSE' | 'USER';

/** One key in `GET /api/llm/admin/consumption/credentials`, and the answer of a load. */
export interface CredentialFunds extends KeyFunds {
  credentialId: string;
  providerKey: string;
  displayName: string;
  scope: KeyScope;
  courseCohortId: string | null;
  /** What the key spent in the period asked for; only in the listing [4.17.0]. */
  periodSpentUsd?: DecimalUsd;
}

/** `GET /api/llm/admin/consumption/credentials` [4.17.0]: global and course keys. */
export interface CredentialsConsumption {
  /** Period the spending was asked for [4.17.0]. */
  period?: ConsumptionPeriod;
  items: CredentialFunds[];
  /** Present when the admin query requested server-side paging. */
  page?: { number: number; size: number; totalItems: number; totalPages: number };
}

/** Server-side filter, ordering and page for admin credential balances. */
export interface CredentialsQuery extends ConsumptionFilters {
  page: number;
  size: number;
  q: string;
  sort: string;
}

/** `GET /api/llm/admin/consumption/providers` [3.6.0]. Providers without usage are left out. */
export interface ProvidersConsumption {
  estimated: boolean;
  /** Period the spending was asked for [4.17.0]; the balances do not depend on it. */
  period?: ConsumptionPeriod;
  items: ProviderConsumption[];
}

/** Body of `PUT /api/llm/admin/consumption/providers/{provider_key}/funds` [3.6.0]. */
export interface ProviderFundsRequest {
  /** Total funded so far, not an increment. */
  amountUsd: DecimalUsd;
  /** Mandatory, up to 500 characters. */
  reason: string;
}

/** Consumption of one domain in the period. */
export interface DomainConsumption {
  domain: AiDomain;
  calls: number;
  tokensIn: number;
  tokensOut: number;
  costUsd: DecimalUsd;
  avgCostPerCallUsd: DecimalUsd;
  errors: number;
  errorRatePct: PercentString;
}

/** `GET /api/llm/admin/consumption/domains` [3.6.0]. Items come sorted by cost, highest first. */
export interface DomainsConsumption {
  period: ConsumptionPeriod;
  includeNonAi: boolean;
  estimated: boolean;
  items: DomainConsumption[];
}

/**
 * The ranking with every functionality of the closed list: the service only sends the domains with
 * calls, so the missing ones are added in zero, after the ones that came and in the order of the
 * list. The domains outside `LISTED_DOMAINS` show only when they have calls.
 *
 * @param items domains as the service sent them, sorted by cost.
 * @returns the same items followed by the domains without usage.
 */
export function withAllDomains(items: readonly DomainConsumption[]): DomainConsumption[] {
  const present = new Set(items.map(item => item.domain));
  const missing = LISTED_DOMAINS.filter(domain => !present.has(domain)).map(domain => ({
    domain,
    calls: 0,
    tokensIn: 0,
    tokensOut: 0,
    costUsd: '0.0000',
    avgCostPerCallUsd: '0.0000',
    errors: 0,
    errorRatePct: '0.00',
  }));
  return [...items, ...missing];
}

/** Latency of the calls of a domain, in milliseconds. */
export interface LatencyMs {
  p50: number;
  p95: number;
}

/** Consumption of one model inside a domain. */
export interface ModelConsumption {
  providerKey: string;
  model: string;
  calls: number;
  tokensIn: number;
  tokensOut: number;
  costUsd: DecimalUsd;
  errors: number;
}

/** `GET /api/llm/admin/consumption/domains/{domain}` [3.6.0]. */
export interface DomainDetail extends DomainConsumption {
  period: ConsumptionPeriod;
  includeNonAi: boolean;
  estimated: boolean;
  latencyMs: LatencyMs;
  models: ModelConsumption[];
}

/** Query of the timeseries. */
export interface TimeseriesQuery extends ConsumptionFilters {
  /** Mandatory: the service answers 422 without it. */
  granularity: Granularity;
  /** One domain, or every domain when it is left out. */
  domain?: AiDomain;
}

/** One period of the timeseries. Periods without usage come too, in zero. */
export interface TimeseriesPoint {
  periodStart: string;
  periodEnd: string;
  costUsd: DecimalUsd;
  calls: number;
  tokensIn: number;
  tokensOut: number;
  /** True for the period in progress. */
  isPartial: boolean;
}

/** `GET /api/llm/admin/consumption/timeseries` [3.6.0]. The range is at most 12 months. */
export interface ConsumptionTimeseries {
  granularity: Granularity;
  /** Always `UTC`. */
  timezone: string;
  /** Domain filtered, or null for every domain. */
  domain: AiDomain | null;
  period: ConsumptionPeriod;
  includeNonAi: boolean;
  estimated: boolean;
  points: TimeseriesPoint[];
}

/** Query of the users screen. It does not take `from` nor `to`. */
export interface UsersQuery {
  role: ConsumptionRole;
  courseCohortId?: string;
  includeNonAi: boolean;
  page: number;
  /** At most `USERS_MAX_PAGE_SIZE`. */
  size: number;
}

/** Query for the course breakdown of a single professor. */
export type AllUsersQuery = Omit<UsersQuery, 'page' | 'size'> & { userId?: string };

/** Highest page size the users endpoint accepts. */
export const USERS_MAX_PAGE_SIZE = 100;

/** One user in one course. Professors bring allocated and remaining in `0.0000`. */
export interface UserConsumption {
  userId: string;
  courseCohortId: string;
  allocatedUsd: DecimalUsd;
  consumedUsd: DecimalUsd;
  remainingUsd: DecimalUsd;
  calls: number;
  tokens: number;
}

/** Money of a course that the admin sets and the professor shares out. */
export interface CoursePool {
  courseCohortId: string;
  totalUsd: DecimalUsd;
  allocatedUsd: DecimalUsd;
  availableUsd: DecimalUsd;
}

/**
 * Pagination of the users screen, as llm-service answers it (`total_items`, not `total_elements`).
 * The total counts the rows in the backend after applying the filters.
 */
export interface UsersPage {
  number: number;
  size: number;
  totalItems: number;
  totalPages: number;
}

/** `GET /api/llm/admin/consumption/users` [3.7.0, not merged yet]. */
export interface UsersConsumption {
  role: ConsumptionRole;
  includeNonAi: boolean;
  estimated: boolean;
  items: UserConsumption[];
  coursePools: CoursePool[];
  page: UsersPage;
}

/** Body of `PUT /api/llm/admin/courses/{course_cohort_id}/ai-budget` (3.7.0). */
export interface CourseBudgetRequest {
  totalUsd: DecimalUsd;
  /** Mandatory. */
  reason: string;
}

/** Budget of a course after the admin sets its total. The total is versioned. */
export interface CourseBudget {
  totalUsd: DecimalUsd;
  allocatedUsd: DecimalUsd;
  availableUsd: DecimalUsd;
  consumedUsd: DecimalUsd;
  version: number;
}
