/**
 * AI usage mock of the llm-service (Tema 07) for the Backoffice "Consumo de IA" screens (Tema 12).
 * Local development ONLY.
 *
 * Every endpoint is DERIVED from one dataset of raw facts
 * (src/app/features/admin/slices/17-ai-consumption/testing/ai-consumption.dataset.json), so all the
 * screens show the same, consistent numbers: the month cost of the summary is the sum of the
 * domains, the sum of the timeseries points and the usage of the providers.
 *
 * Wire format as the real service: snake_case bodies, amounts as exact decimal strings with four
 * decimals, errors as application/problem+json with the `error` extension and
 * `type: urn:tpi:llm:problem:<slug>`. The app's case converter does the camelCase.
 *
 * Scenarios (env, read at startup):
 *   AI_MOCK_SCENARIO=ok        default, the dataset as it is
 *   AI_MOCK_SCENARIO=empty     no usage at all (empty states)
 *   AI_MOCK_SCENARIO=many      the dataset plus a dozen more providers, keys and users, so every
 *                              list has more than one page
 *   AI_MOCK_SCENARIO=error503  every request answers 503 dependency_unavailable (retry_after 10)
 *   AI_MOCK_SCENARIO=forbidden every request answers 403 forbidden
 *   AI_MOCK_DELAY_MS=400       latency of every answer, to see the loading states (default 400)
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const __dirname = path.dirname(fileURLToPath(import.meta.url));

export const DATASET_PATH = path.join(
  __dirname,
  '../src/app/features/admin/slices/17-ai-consumption/testing/ai-consumption.dataset.json',
);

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
];

const GRANULARITIES = ['day', 'week', 'month'];
const ROLES = ['PROFESSOR', 'STUDENT'];
const REPORT_SORT_FIELDS = ['course', 'allocated', 'consumed', 'remaining', 'calls', 'tokens'];
const MAX_PAGE_SIZE = 100;
const MAX_RANGE_MONTHS = 12;
const MAX_REASON_LENGTH = 500;
const AMOUNT_PATTERN = /^\d+(\.\d{1,4})?$/;
const DATE_PATTERN = /^(\d{4})-(\d{2})-(\d{2})$/;
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const UNITS = 10000n;

// ---------- money: exact, in ten-thousandths ----------

const toUnits = amount => {
  const [whole, fraction = ''] = String(amount).split('.');
  const sign = whole.startsWith('-') ? -1n : 1n;
  return sign * (BigInt(whole.replace('-', '')) * UNITS + BigInt(fraction.padEnd(4, '0')));
};

const fromUnits = units => {
  const sign = units < 0n ? '-' : '';
  const value = units < 0n ? -units : units;
  return `${sign}${value / UNITS}.${String(value % UNITS).padStart(4, '0')}`;
};

const sumUnits = (rows, pick) => rows.reduce((total, row) => total + toUnits(pick(row)), 0n);

/** Percentage with two decimals, as a string. Rounded half up. */
const percent = (part, whole) => {
  if (whole === 0n) return '0.00';
  const hundredths = (part * 10000n * 2n + whole) / (whole * 2n);
  return `${hundredths / 100n}.${String(hundredths % 100n).padStart(2, '0')}`;
};

/** Units divided by a count, rounded half up. */
const divideUnits = (units, count) =>
  count === 0 ? 0n : (units * 2n + BigInt(count)) / (BigInt(count) * 2n);

// ---------- dates (UTC, ISO strings) ----------

const parseDate = text => {
  const match = DATE_PATTERN.exec(text ?? '');
  if (!match) return null;
  const [, year, month, day] = match.map(Number);
  const date = new Date(Date.UTC(year, month - 1, day));
  const valid =
    date.getUTCFullYear() === year &&
    date.getUTCMonth() === month - 1 &&
    year >= 2000 &&
    year <= 2100;
  return valid ? date : null;
};

const isoDate = date => date.toISOString().slice(0, 10);
const addDays = (date, days) => new Date(date.getTime() + days * 86400000);

/** Moves the dataset's `today` and its usage days forward so the last day is today (UTC). */
function shiftDatasetToToday(dataset) {
  const days = Math.round((parseDate(isoDate(new Date())) - parseDate(dataset.today)) / 86400000);
  dataset.today = isoDate(addDays(parseDate(dataset.today), days));
  for (const row of dataset.usage) row.date = isoDate(addDays(parseDate(row.date), days));
}
const monthStart = date => new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth(), 1));
const monthEnd = date => new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth() + 1, 0));
const isoWeekStart = date => addDays(date, -((date.getUTCDay() + 6) % 7));

// ---------- errors ----------

export class LlmProblem extends Error {
  constructor(status, error, extensions = {}) {
    super(error);
    this.status = status;
    this.error = error;
    this.extensions = extensions;
  }
}

const invalidParameter = parameter => new LlmProblem(422, 'invalid_parameter', { parameter });

function reportCoordinates(query, columns) {
  const page = query.page === undefined ? 0 : Number(query.page);
  const size = query.size === undefined ? 20 : Number(query.size);
  if (!Number.isInteger(page) || page < 0) throw invalidParameter('page');
  if (!Number.isInteger(size) || size < 1 || size > MAX_PAGE_SIZE) throw invalidParameter('size');
  const sort = query.sort ?? '';
  if (typeof sort !== 'string') throw invalidParameter('sort');
  const [key, direction, extra] = sort.trim() ? sort.split(',') : ['consumed', 'desc'];
  const column = key.toLowerCase();
  if (extra !== undefined || !columns.includes(column) || !['asc', 'desc'].includes(direction)) {
    throw invalidParameter('sort');
  }
  return { page, size, column, descending: direction === 'desc' };
}

function pageOf(rows, { page, size }) {
  return {
    items: rows.slice(page * size, (page + 1) * size),
    page: {
      number: page,
      size,
      total_items: rows.length,
      total_pages: Math.ceil(rows.length / size),
    },
  };
}

function reportId(text, parameter) {
  if (text === undefined || (typeof text === 'string' && !text.trim())) return undefined;
  if (typeof text !== 'string' || !UUID_PATTERN.test(text.trim()))
    throw invalidParameter(parameter);
  return text.trim().toLowerCase();
}

function compareReportValues(left, right, descending = false) {
  if (left == null) return right == null ? 0 : 1;
  if (right == null) return -1;
  const order =
    typeof left === 'string'
      ? left.localeCompare(right, 'es')
      : Number(left > right) - Number(left < right);
  return descending ? -order : order;
}

// ---------- the API ----------

/**
 * Adds a volume of made-up providers, keys and users to the dataset (scenario `many`), so the
 * lists that paginate have a second page to show. Nothing here is in the shared dataset: the unit
 * tests keep their small, exact numbers.
 */
function addVolume(state) {
  const names = [
    'Mistral',
    'Cohere',
    'DeepSeek',
    'Perplexity',
    'Together AI',
    'Fireworks',
    'Replicate',
    'Hugging Face',
    'Azure OpenAI',
    'AWS Bedrock',
    'Ollama',
    'vLLM',
  ];
  const domains = ['tutor', 'evaluator', 'rag', 'generator', 'agent'];
  const hex = n => n.toString(16).padStart(12, '0');
  names.forEach((name, index) => {
    const providerKey = name.toLowerCase().replace(/[^a-z0-9]+/g, '-');
    state.provider_display_names[providerKey] = name;
    for (const copy of index < 6 ? [1, 2] : [1]) {
      const credentialId = `00000000-0000-4000-8000-${hex(0x200 + index * 2 + copy)}`;
      state.credentials.push({
        credential_id: credentialId,
        provider_key: providerKey,
        display_name: copy === 1 ? `${name} principal` : `${name} respaldo`,
        scope: 'GLOBAL',
        course_cohort_id: null,
        funded_usd: `${10 + index * 5}.0000`,
        consumed_before_month_usd: `${(index % 4) + 0.5}000`,
        last_funds_update: {
          by: '00000000-0000-4000-8000-000000000001',
          at: `2026-09-${String(10 + index).padStart(2, '0')}T10:00:00Z`,
        },
      });
      for (let day = 0; day < 8; day++) {
        const calls = 6 + ((index * 7 + day * 3 + copy) % 25);
        state.usage.push({
          date: isoDate(addDays(parseDate(state.today), -day)),
          domain: domains[(index + day) % domains.length],
          provider_key: providerKey,
          model: `${providerKey}-model`,
          calls,
          tokens_in: calls * 620,
          tokens_out: calls * 140,
          cost_usd: `0.${String(calls * 3 + index).padStart(4, '0')}`,
          errors: day % 5 === 0 ? 1 : 0,
          non_ai: false,
          credential_id: credentialId,
        });
      }
    }
  });
  const courses = state.courses.map(course => course.course_cohort_id);
  for (let n = 0; n < 14; n++) {
    state.users.push({
      user_id: `00000000-0000-4000-8000-${hex(0x300 + n)}`,
      course_cohort_id: courses[n % courses.length],
      role: n % 5 === 0 ? 'PROFESSOR' : 'STUDENT',
      allocated_usd: '2.0000',
      consumed_usd: ((n % 4) * 0.4 + 0.1).toFixed(4),
      calls: 20 + n * 9,
      tokens: 9000 + n * 4100,
    });
  }
}

/**
 * Creates the mock API over a copy of the dataset. Writes (funds, course totals) change that copy
 * only, so they reset when the server restarts.
 *
 * @param {object} dataset raw facts.
 * @param {{ scenario?: string, userName?: (id: string) => string | undefined }} options mock inputs.
 */
export function createAiConsumptionApi(
  dataset,
  { scenario = 'ok', userName = () => undefined } = {},
) {
  const state = structuredClone(dataset);
  if (scenario === 'many') addVolume(state);
  if (scenario === 'empty') {
    state.usage = [];
    state.users = [];
    for (const credential of state.credentials) credential.consumed_before_month_usd = '0.0000';
  }
  const today = parseDate(state.today);
  const idempotency = new Map();
  // The dataset names the key that spent internally, so the credentials endpoint can show per-key
  // spend. The public provider list still aggregates by provider, as ProviderBalanceList does in
  // the contract: one row per provider key with the sum of its keys.
  const keys = state.credentials.map(credential => ({
    credential_id: credential.credential_id,
    provider_key: credential.provider_key,
    display_name: credential.display_name,
    scope: credential.scope ?? 'GLOBAL',
    course_cohort_id: credential.course_cohort_id ?? null,
    consumed_before_month_usd: credential.consumed_before_month_usd ?? '0.0000',
    movements: credential.last_funds_update
      ? [
          {
            kind: 'SET',
            amount_usd: credential.funded_usd,
            ...credential.last_funds_update,
          },
        ]
      : [],
  }));
  const providerKeys = [
    ...new Set([
      ...Object.keys(state.provider_display_names ?? {}),
      ...state.credentials.map(credential => credential.provider_key),
      ...state.usage.map(row => row.provider_key),
    ]),
  ];
  const providerName = key => state.provider_display_names?.[key] ?? key;

  const usageFor = (from, to, includeNonAi) =>
    state.usage.filter(
      row => row.date >= isoDate(from) && row.date <= isoDate(to) && (includeNonAi || !row.non_ai),
    );

  const readFilters = query => {
    const includeNonAi = query.include_non_ai === 'true';
    if (query.include_non_ai !== undefined && !['true', 'false'].includes(query.include_non_ai)) {
      throw invalidParameter('include_non_ai');
    }
    const to = query.to === undefined ? today : parseDate(query.to);
    if (!to) throw invalidParameter('to');
    const from = query.from === undefined ? monthStart(to) : parseDate(query.from);
    if (!from) throw invalidParameter('from');
    if (from > to) throw invalidParameter('from');
    return { from, to, includeNonAi };
  };

  const period = ({ from, to }) => ({ from: isoDate(from), to: isoDate(to) });

  const aggregate = rows => ({
    calls: rows.reduce((total, row) => total + row.calls, 0),
    tokens_in: rows.reduce((total, row) => total + row.tokens_in, 0),
    tokens_out: rows.reduce((total, row) => total + row.tokens_out, 0),
    cost: sumUnits(rows, row => row.cost_usd),
    errors: rows.reduce((total, row) => total + row.errors, 0),
  });

  const domainItem = (domain, rows) => {
    const totals = aggregate(rows);
    return {
      domain,
      calls: totals.calls,
      tokens_in: totals.tokens_in,
      tokens_out: totals.tokens_out,
      cost_usd: fromUnits(totals.cost),
      avg_cost_per_call_usd: fromUnits(divideUnits(totals.cost, totals.calls)),
      errors: totals.errors,
      error_rate_pct: percent(BigInt(totals.errors), BigInt(totals.calls)),
    };
  };

  /** Usage counted against one key: what it spent before this month plus every row that names it. */
  const credentialConsumed = (key, includeNonAi) =>
    toUnits(key.consumed_before_month_usd) +
    sumUnits(
      state.usage.filter(
        row => row.credential_id === key.credential_id && (includeNonAi || !row.non_ai),
      ),
      row => row.cost_usd,
    );

  /** Usage recorded without a key (older calls, keys from the environment): it has no balance. */
  const withoutKeyConsumed = (providerKey, includeNonAi) =>
    sumUnits(
      state.usage.filter(
        row =>
          row.provider_key === providerKey &&
          row.credential_id == null &&
          (includeNonAi || !row.non_ai),
      ),
      row => row.cost_usd,
    );

  /** Balance of a key: the last correction plus the top-ups after it, minus its own usage. */
  const keyItem = (key, includeNonAi) => {
    const lastSet = key.movements.map(movement => movement.kind).lastIndexOf('SET');
    const counted = key.movements.slice(Math.max(lastSet, 0));
    const funded = sumUnits(counted, movement => movement.amount_usd);
    const consumed = credentialConsumed(key, includeNonAi);
    const last = key.movements.at(-1) ?? null;
    return {
      credential_id: key.credential_id,
      provider_key: key.provider_key,
      display_name: key.display_name,
      scope: key.scope,
      course_cohort_id: key.course_cohort_id,
      funded_usd: fromUnits(funded),
      consumed_usd: fromUnits(consumed),
      remaining_usd: fromUnits(funded - consumed),
      since: lastSet >= 0 ? key.movements[lastSet].at : null,
      last_movement: last,
    };
  };

  /** What the usage rows that match a filter spent in the period asked for. */
  const periodSpentWhere = (filters, matches) =>
    fromUnits(
      sumUnits(
        usageFor(filters.from, filters.to, filters.includeNonAi).filter(matches),
        row => row.cost_usd,
      ),
    );

  /** What one credential spent in the period of the filters. */
  const periodSpent = (credentialId, filters) =>
    periodSpentWhere(filters, row => row.credential_id === credentialId);

  /** A provider is the sum of its credentials, plus the usage that has no key. */
  const providerItem = (providerKey, includeNonAi) => {
    const items = keys
      .filter(key => key.provider_key === providerKey)
      .map(key => keyItem(key, includeNonAi));
    const funded = sumUnits(items, item => item.funded_usd);
    const withoutKey = withoutKeyConsumed(providerKey, includeNonAi);
    const consumed = sumUnits(items, item => item.consumed_usd) + withoutKey;
    const last = items
      .map(item => item.last_movement)
      .filter(Boolean)
      .sort((a, b) => a.at.localeCompare(b.at))
      .at(-1);
    return {
      provider_key: providerKey,
      display_name: providerName(providerKey),
      funded_usd: fromUnits(funded),
      consumed_usd: fromUnits(consumed),
      remaining_usd: fromUnits(funded - consumed),
      live_status: 'DECLARED_ONLY',
      live_credit: null,
      last_funds_update: last ? { by: last.by, at: last.at } : null,
      keys: items.length,
      without_key_usd: fromUnits(withoutKey),
    };
  };

  const providersWithUsage = includeNonAi =>
    providerKeys
      .map(providerKey => providerItem(providerKey, includeNonAi))
      .filter(item => toUnits(item.consumed_usd) > 0n);

  const coursePool = courseId => {
    const course = state.courses.find(candidate => candidate.course_cohort_id === courseId);
    const rows = state.users.filter(row => row.course_cohort_id === courseId);
    const allocated = sumUnits(
      rows.filter(row => row.role === 'STUDENT'),
      row => row.allocated_usd,
    );
    const total = course ? toUnits(course.total_usd) : 0n;
    return {
      course_cohort_id: courseId,
      total_usd: fromUnits(total),
      allocated_usd: fromUnits(allocated),
      available_usd: fromUnits(total - allocated),
      consumed_usd: fromUnits(sumUnits(rows, row => row.consumed_usd)),
      version: course?.version ?? 0,
    };
  };

  const courseNames = new Map(
    state.courses.map(course => [course.course_cohort_id, course.display_name]),
  );
  const reportValues = {
    user: row => userName(row.user_id),
    course: row => courseNames.get(row.course_cohort_id),
    allocated: row => toUnits(row.allocated_usd),
    consumed: row => toUnits(row.consumed_usd),
    remaining: row => toUnits(row.remaining_usd),
    calls: row => row.calls,
    tokens: row => row.tokens,
  };

  const orderReport = (rows, { column, descending }) => {
    const value = reportValues[column];
    return rows.sort(
      (a, b) =>
        compareReportValues(value(a), value(b), descending) ||
        compareReportValues(reportValues.consumed(a), reportValues.consumed(b), true) ||
        (a.user_id ?? a.course_cohort_id).localeCompare(b.user_id ?? b.course_cohort_id) ||
        a.course_cohort_id.localeCompare(b.course_cohort_id),
    );
  };

  /** Applies the idempotency rule of the contract: same key + same body = same answer. */
  const once = (key, body, apply) => {
    const fingerprint = JSON.stringify(body);
    const previous = idempotency.get(key);
    if (previous) {
      if (previous.fingerprint !== fingerprint) throw new LlmProblem(409, 'idempotency_conflict');
      return previous.answer;
    }
    const answer = apply();
    idempotency.set(key, { fingerprint, answer });
    return answer;
  };

  return {
    /** GET /api/llm/admin/consumption/summary */
    summary(query) {
      const filters = readFilters(query);
      const from = monthStart(filters.to);
      const end = monthEnd(filters.to);
      const upTo = filters.to < today ? filters.to : today;
      const totals = aggregate(usageFor(from, upTo, filters.includeNonAi));
      const isPartial = today >= from && today < end;
      const elapsedDays = isPartial ? today.getUTCDate() : end.getUTCDate();
      const ceiling = toUnits(state.ceiling_usd);
      const providers = providersWithUsage(filters.includeNonAi);
      return {
        period: period(filters),
        include_non_ai: filters.includeNonAi,
        month: {
          month: isoDate(from).slice(0, 7),
          cost_usd: fromUnits(totals.cost),
          calls: totals.calls,
          tokens_in: totals.tokens_in,
          tokens_out: totals.tokens_out,
          ceiling_usd: state.ceiling_usd,
          ceiling_used_pct: percent(totals.cost, ceiling),
          projected_close_usd: fromUnits(
            divideUnits(totals.cost * BigInt(end.getUTCDate()), elapsedDays),
          ),
          is_partial: isPartial,
        },
        balance: {
          funded_usd: fromUnits(sumUnits(providers, item => item.funded_usd)),
          consumed_usd: fromUnits(sumUnits(providers, item => item.consumed_usd)),
          remaining_usd: fromUnits(sumUnits(providers, item => item.remaining_usd)),
          // No movement on any key: funds were never declared. A declared zero (a SET of 0) still
          // counts as declared, which is why the count does not look at the funded total.
          undeclared_providers: providers.filter(item => item.last_funds_update === null).length,
        },
        estimated: true,
      };
    },

    /** GET /api/llm/admin/consumption/providers, with what the keys spent in the period [4.17.0] */
    providers(query) {
      const filters = readFilters(query);
      return {
        estimated: true,
        period: period(filters),
        items: providersWithUsage(filters.includeNonAi).map(item => ({
          ...item,
          period_spent_usd: periodSpentWhere(
            filters,
            row => row.provider_key === item.provider_key && row.credential_id != null,
          ),
          period_without_key_usd: periodSpentWhere(
            filters,
            row => row.provider_key === item.provider_key && row.credential_id == null,
          ),
        })),
      };
    },

    /** PUT /api/llm/admin/consumption/providers/{provider_key}/funds */
    updateFunds(providerKey, body, idempotencyKey, adminId) {
      if (!UUID_PATTERN.test(idempotencyKey ?? '')) throw invalidParameter('Idempotency-Key');
      const amount = String(body?.amount_usd ?? '');
      if (!AMOUNT_PATTERN.test(amount)) throw new LlmProblem(422, 'invalid_amount');
      const reason = String(body?.reason ?? '').trim();
      if (!reason || reason.length > MAX_REASON_LENGTH) throw invalidParameter('reason');
      // The legacy provider-level endpoint sets the balance of the protocol's first credential;
      // the screens load each key through its own credential endpoint.
      const key = keys.find(candidate => candidate.provider_key === providerKey);
      if (!key) throw new LlmProblem(404, 'not_found');
      return once(idempotencyKey, { providerKey, amount, reason }, () => {
        key.movements = [
          {
            kind: 'SET',
            amount_usd: fromUnits(toUnits(amount)),
            by: adminId,
            at: new Date().toISOString(),
          },
        ];
        return providerItem(providerKey, false);
      });
    },

    /** GET /api/llm/admin/consumption/credentials, with what each key spent in the period [4.17.0] */
    credentials(query = {}) {
      const filters = readFilters(query);
      return {
        period: period(filters),
        items: keys.map(key => ({
          ...keyItem(key, filters.includeNonAi),
          period_spent_usd: periodSpent(key.credential_id, filters),
        })),
      };
    },

    /** PUT .../credentials/{id}/funds (SET) and POST .../credentials/{id}/funds/top-ups (TOP_UP) */
    changeKeyFunds(credentialId, kind, body, idempotencyKey, adminId) {
      if (!UUID_PATTERN.test(idempotencyKey ?? '')) throw invalidParameter('Idempotency-Key');
      const amount = String(body?.amount_usd ?? '');
      if (!AMOUNT_PATTERN.test(amount)) throw new LlmProblem(422, 'invalid_amount');
      if (kind === 'TOP_UP' && toUnits(amount) === 0n) throw invalidParameter('amount_usd');
      const reason = String(body?.reason ?? '').trim();
      if (!reason || reason.length > MAX_REASON_LENGTH) throw invalidParameter('reason');
      const key = keys.find(candidate => candidate.credential_id === credentialId);
      if (!key) throw new LlmProblem(404, 'not_found');
      return once(idempotencyKey, { credentialId, kind, amount, reason }, () => {
        key.movements.push({
          kind,
          amount_usd: fromUnits(toUnits(amount)),
          by: adminId,
          at: new Date().toISOString(),
        });
        return keyItem(key, false);
      });
    },

    /** GET /api/llm/admin/consumption/domains */
    domains(query) {
      const filters = readFilters(query);
      const rows = usageFor(filters.from, filters.to, filters.includeNonAi);
      const items = AI_DOMAINS.map(domain =>
        domainItem(
          domain,
          rows.filter(row => row.domain === domain),
        ),
      )
        .filter(item => item.calls > 0)
        .sort((a, b) => (toUnits(b.cost_usd) > toUnits(a.cost_usd) ? 1 : -1));
      return {
        period: period(filters),
        include_non_ai: filters.includeNonAi,
        estimated: true,
        items,
      };
    },

    /** GET /api/llm/admin/consumption/domains/{domain} */
    domainDetail(domain, query) {
      if (!AI_DOMAINS.includes(domain)) throw new LlmProblem(404, 'not_found');
      const filters = readFilters(query);
      const rows = usageFor(filters.from, filters.to, filters.includeNonAi).filter(
        row => row.domain === domain,
      );
      const models = new Map();
      for (const row of rows) {
        const key = `${row.provider_key}/${row.model}`;
        models.set(key, [...(models.get(key) ?? []), row]);
      }
      return {
        ...domainItem(domain, rows),
        period: period(filters),
        include_non_ai: filters.includeNonAi,
        estimated: true,
        latency_ms: rows.length
          ? (state.latency_ms[domain] ?? { p50: 0, p95: 0 })
          : { p50: 0, p95: 0 },
        models: [...models.values()].map(modelRows => {
          const totals = aggregate(modelRows);
          return {
            provider_key: modelRows[0].provider_key,
            model: modelRows[0].model,
            calls: totals.calls,
            tokens_in: totals.tokens_in,
            tokens_out: totals.tokens_out,
            cost_usd: fromUnits(totals.cost),
            errors: totals.errors,
          };
        }),
      };
    },

    /** GET /api/llm/admin/consumption/timeseries */
    timeseries(query) {
      if (!GRANULARITIES.includes(query.granularity)) throw invalidParameter('granularity');
      if (query.domain !== undefined && !AI_DOMAINS.includes(query.domain)) {
        throw invalidParameter('domain');
      }
      const filters = readFilters(query);
      const limit = new Date(
        Date.UTC(
          filters.from.getUTCFullYear(),
          filters.from.getUTCMonth() + MAX_RANGE_MONTHS,
          filters.from.getUTCDate(),
        ),
      );
      if (filters.to >= limit) throw invalidParameter('to');
      const rows = usageFor(filters.from, filters.to, filters.includeNonAi).filter(
        row => query.domain === undefined || row.domain === query.domain,
      );
      const points = [];
      let start =
        query.granularity === 'day'
          ? filters.from
          : query.granularity === 'week'
            ? isoWeekStart(filters.from)
            : monthStart(filters.from);
      while (start <= filters.to) {
        const end =
          query.granularity === 'day'
            ? start
            : query.granularity === 'week'
              ? addDays(start, 6)
              : monthEnd(start);
        const inPeriod = rows.filter(row => row.date >= isoDate(start) && row.date <= isoDate(end));
        const totals = aggregate(inPeriod);
        points.push({
          period_start: isoDate(start),
          period_end: isoDate(end),
          cost_usd: fromUnits(totals.cost),
          calls: totals.calls,
          tokens_in: totals.tokens_in,
          tokens_out: totals.tokens_out,
          is_partial: today >= start && today < end,
        });
        start = addDays(end, 1);
      }
      return {
        granularity: query.granularity,
        timezone: 'UTC',
        domain: query.domain ?? null,
        period: period(filters),
        include_non_ai: filters.includeNonAi,
        estimated: true,
        points,
      };
    },

    /** GET /api/llm/admin/consumption/users */
    users(query) {
      if (!ROLES.includes(query.role)) throw invalidParameter('role');
      const coordinates = reportCoordinates(query, ['user', ...REPORT_SORT_FIELDS]);
      const courseId = reportId(query.course_cohort_id, 'course_cohort_id');
      const userId = reportId(query.user_id, 'user_id');
      const { includeNonAi } = readFilters({ include_non_ai: query.include_non_ai });
      const professor = query.role === 'PROFESSOR';
      const rows = state.users
        .filter(
          row =>
            row.role === query.role &&
            (!courseId || row.course_cohort_id === courseId) &&
            (!userId || row.user_id === userId),
        )
        .map(({ role: _role, ...row }) => ({
          ...row,
          allocated_usd: professor ? '0.0000' : row.allocated_usd,
          remaining_usd: professor
            ? '0.0000'
            : fromUnits(toUnits(row.allocated_usd) - toUnits(row.consumed_usd)),
        }));
      const { items, page } = pageOf(orderReport(rows, coordinates), coordinates);
      const courseIds = [...new Set(items.map(row => row.course_cohort_id))];
      return {
        role: query.role,
        include_non_ai: includeNonAi,
        estimated: true,
        items,
        course_pools: courseIds.map(courseId => {
          const { consumed_usd: _consumed, version: _version, ...pool } = coursePool(courseId);
          return pool;
        }),
        page,
      };
    },

    /** GET /api/llm/admin/consumption/courses */
    courses(query) {
      const coordinates = reportCoordinates(query, REPORT_SORT_FIELDS);
      const courseId = reportId(query.course_cohort_id, 'course_cohort_id');
      readFilters({ include_non_ai: query.include_non_ai });
      const courses = new Map();
      for (const row of state.users) {
        if (row.role !== 'STUDENT' || (courseId && row.course_cohort_id !== courseId)) continue;
        const totals = courses.get(row.course_cohort_id) ?? {
          allocated: 0n,
          consumed: 0n,
          calls: 0,
          tokens: 0,
        };
        totals.allocated += toUnits(row.allocated_usd);
        totals.consumed += toUnits(row.consumed_usd);
        totals.calls += row.calls;
        totals.tokens += row.tokens;
        courses.set(row.course_cohort_id, totals);
      }
      const rows = [...courses].map(([id, totals]) => ({
        course_cohort_id: id,
        allocated_usd: fromUnits(totals.allocated),
        consumed_usd: fromUnits(totals.consumed),
        remaining_usd: fromUnits(totals.allocated - totals.consumed),
        calls: totals.calls,
        tokens: totals.tokens,
      }));
      return pageOf(orderReport(rows, coordinates), coordinates);
    },

    /** PUT /api/llm/admin/courses/{course_cohort_id}/ai-budget [3.7.0, not merged yet] */
    setCourseBudget(courseId, body) {
      const total = String(body?.total_usd ?? '');
      if (!AMOUNT_PATTERN.test(total)) throw new LlmProblem(422, 'invalid_amount');
      const reason = String(body?.reason ?? '').trim();
      if (!reason || reason.length > MAX_REASON_LENGTH) throw invalidParameter('reason');
      const allocated = toUnits(coursePool(courseId).allocated_usd);
      if (toUnits(total) < allocated) {
        throw new LlmProblem(422, 'invalid_amount', { minimum_usd: fromUnits(allocated) });
      }
      let course = state.courses.find(candidate => candidate.course_cohort_id === courseId);
      if (!course) {
        course = { course_cohort_id: courseId, total_usd: '0.0000', version: 0 };
        state.courses.push(course);
      }
      if (toUnits(course.total_usd) !== toUnits(total) || course.version === 0) {
        course.total_usd = fromUnits(toUnits(total));
        course.version += 1;
      }
      const { course_cohort_id: _id, ...budget } = coursePool(courseId);
      return budget;
    },
  };
}

/** Reads the dataset from disk. */
export function loadDataset() {
  return JSON.parse(readFileSync(DATASET_PATH, 'utf-8'));
}

/**
 * Registers the /api/llm routes on the mock server. They need a mock session (log in first) with
 * the ADMIN role, like the gateway in front of the real service.
 *
 * The answers bypass the server's camelCase middleware on purpose (it only wraps `res.json`): the
 * real llm-service speaks snake_case and the app's case converter must do the work.
 *
 * @param {import('express').Express} app the mock server.
 * @param {{ requireSession: Function, userName?: Function }} helpers session and directory lookups.
 */
export function registerAiConsumptionMock(app, { requireSession, userName }) {
  const scenario = process.env.AI_MOCK_SCENARIO ?? 'ok';
  const delayMs = Number(process.env.AI_MOCK_DELAY_MS ?? 400);
  const dataset = loadDataset();
  // AI_MOCK_LIVE_DATES=1 slides the dataset so its last day is today: the screens that open on the
  // last days (Funcionalidades, Sistemas) show data without picking dates by hand.
  if (process.env.AI_MOCK_LIVE_DATES === '1') shiftDatasetToToday(dataset);
  const api = createAiConsumptionApi(dataset, { scenario, userName });

  const send = (res, status, body, type = 'application/json') =>
    setTimeout(() => res.status(status).type(type).send(JSON.stringify(body)), delayMs);

  const sendProblem = (req, res, problem) => {
    if (problem.status === 503) res.set('Retry-After', String(problem.extensions.retry_after));
    send(
      res,
      problem.status,
      {
        type: `urn:tpi:llm:problem:${problem.error}`,
        title: problem.error,
        status: problem.status,
        detail: `Mock llm-service: ${problem.error}`,
        instance: req.originalUrl,
        error: problem.error,
        ...problem.extensions,
      },
      'application/problem+json',
    );
  };

  const handle =
    (action, status = 200) =>
    (req, res) => {
      const user = requireSession(req, res);
      if (!user) return;
      try {
        if (scenario === 'error503') {
          throw new LlmProblem(503, 'dependency_unavailable', { retry_after: 10 });
        }
        if (scenario === 'forbidden' || user.role !== 'ADMIN')
          throw new LlmProblem(403, 'forbidden');
        send(res, status, action(req, user));
      } catch (error) {
        if (error instanceof LlmProblem) sendProblem(req, res, error);
        else throw error;
      }
    };
  // The keys of the cards live in the keys mock: a key that is not one of these goes on to it.
  const ownKey = handler => (req, res, next) =>
    api.credentials().items.some(item => item.credential_id === req.params.credentialId)
      ? handler(req, res)
      : next();

  const base = '/api/llm/admin/consumption';
  app.get(
    `${base}/summary`,
    handle(req => api.summary(req.query)),
  );
  app.get(
    `${base}/providers`,
    handle(req => api.providers(req.query)),
  );
  app.put(
    `${base}/providers/:providerKey/funds`,
    handle((req, user) =>
      api.updateFunds(req.params.providerKey, req.body, req.get('Idempotency-Key'), user.id),
    ),
  );
  app.get(
    `${base}/credentials`,
    handle(req => api.credentials(req.query)),
  );
  app.put(
    `${base}/credentials/:credentialId/funds`,
    ownKey(
      handle((req, user) =>
        api.changeKeyFunds(
          req.params.credentialId,
          'SET',
          req.body,
          req.get('Idempotency-Key'),
          user.id,
        ),
      ),
    ),
  );
  app.post(
    `${base}/credentials/:credentialId/funds/top-ups`,
    ownKey(
      handle(
        (req, user) =>
          api.changeKeyFunds(
            req.params.credentialId,
            'TOP_UP',
            req.body,
            req.get('Idempotency-Key'),
            user.id,
          ),
        201,
      ),
    ),
  );
  app.get(
    `${base}/domains`,
    handle(req => api.domains(req.query)),
  );
  app.get(
    `${base}/domains/:domain`,
    handle(req => api.domainDetail(req.params.domain, req.query)),
  );
  app.get(
    `${base}/timeseries`,
    handle(req => api.timeseries(req.query)),
  );
  app.get(
    `${base}/users`,
    handle(req => api.users(req.query)),
  );
  app.get(
    `${base}/courses`,
    handle(req => api.courses(req.query)),
  );
  app.put(
    '/api/llm/admin/courses/:courseCohortId/ai-budget',
    handle(req => api.setCourseBudget(req.params.courseCohortId, req.body)),
  );

  console.log(
    `[ai-consumption mock] /api/llm/admin/** ready (scenario: ${scenario}, delay: ${delayMs} ms)`,
  );
}
