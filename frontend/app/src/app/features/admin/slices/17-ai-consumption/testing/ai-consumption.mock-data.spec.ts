import { AI_DOMAINS } from '../data-access/ai-consumption.models';
import dataset from './ai-consumption.dataset.json';
import responses from './ai-consumption.responses.json';

/**
 * Guards the shared AI usage mock: the dataset only holds valid facts and the generated answers
 * agree with each other, so every screen shows the same numbers. If one fails after editing the
 * dataset, fix the dataset and run `npm run mock:ai-snapshot`.
 *
 * Version 2 follows contract 4.27.0: the provider list aggregates one row per provider with the
 * sum of its keys, while each credential carries its own balance and each usage row names the key
 * that spent internally, so the credentials endpoint can show per-key spend.
 */

const FOUR_DECIMALS = /^-?\d+\.\d{4}$/;
const UNITS = 10000n;

/** Exact ten-thousandths of a four-decimal amount. */
function toUnits(amount: string): bigint {
  const [whole, fraction = ''] = amount.split('.');
  const sign = whole.startsWith('-') ? -1n : 1n;
  return sign * (BigInt(whole.replace('-', '')) * UNITS + BigInt(fraction.padEnd(4, '0')));
}

/** The amount of a number of ten-thousandths, with four decimals. */
function fromUnits(units: bigint): string {
  const sign = units < 0n ? '-' : '';
  const value = units < 0n ? -units : units;
  return `${sign}${value / UNITS}.${String(value % UNITS).padStart(4, '0')}`;
}

/** Adds exact four-decimal amounts. */
function sum(amounts: readonly string[]): string {
  return fromUnits(amounts.reduce((total, amount) => total + toUnits(amount), 0n));
}

const PROVIDER_NAMES = dataset.provider_display_names as Readonly<Record<string, string>>;
const USAGE_PROVIDERS = new Set(dataset.usage.map(row => row.provider_key));

describe('AI usage mock data', () => {
  describe('dataset', () => {
    it('only uses domains of the closed list', () => {
      for (const row of dataset.usage) {
        expect(AI_DOMAINS as readonly string[]).toContain(row.domain);
      }
    });

    it('covers the fourteen domains the service records', () => {
      const domains = new Set(dataset.usage.map(row => row.domain));
      expect([...domains].sort()).toEqual([...AI_DOMAINS].sort());
    });

    it('writes every amount as an exact four-decimal string, as the service does', () => {
      const amounts = [
        dataset.ceiling_usd,
        ...dataset.usage.map(row => row.cost_usd),
        ...dataset.credentials.flatMap(credential => [
          credential.funded_usd,
          credential.consumed_before_month_usd,
        ]),
        ...dataset.courses.map(course => course.total_usd),
        ...dataset.users.flatMap(user => [user.allocated_usd, user.consumed_usd]),
      ];
      for (const amount of amounts) {
        expect(amount).toMatch(FOUR_DECIMALS);
      }
    });

    it('keeps the usage in the month of today and never after it', () => {
      const month = dataset.today.slice(0, 7);
      for (const row of dataset.usage) {
        expect(row.date.startsWith(month)).toBe(true);
        expect(row.date <= dataset.today).toBe(true);
      }
    });

    it('names only credentials and protocols the dataset declares', () => {
      const credentials = new Map(
        dataset.credentials.map(credential => [credential.credential_id, credential]),
      );
      const courses = dataset.courses.map(course => course.course_cohort_id);
      for (const row of dataset.usage) {
        const credential = credentials.get(row.credential_id);
        expect(credential).toBeDefined();
        expect(credential?.provider_key).toBe(row.provider_key);
        expect(credential?.display_name).toBeTruthy();
        expect(PROVIDER_NAMES[row.provider_key]).toBeTruthy();
      }
      for (const user of dataset.users) {
        expect(courses).toContain(user.course_cohort_id);
      }
    });

    it('groups the credentials under a protocol that has a display name', () => {
      for (const credential of dataset.credentials) {
        expect(PROVIDER_NAMES[credential.provider_key]).toBeTruthy();
      }
    });

    it('keeps every credential id unique, so a spend names one balance', () => {
      const ids = dataset.credentials.map(credential => credential.credential_id);
      expect(new Set(ids).size).toBe(ids.length);
    });

    it('leaves a credential with usage and no declared funds, to show the notice', () => {
      const undeclared = dataset.credentials.filter(
        credential =>
          credential.last_funds_update === null &&
          dataset.usage.some(row => row.credential_id === credential.credential_id),
      );
      expect(undeclared.length).toBeGreaterThan(0);
    });

    it('gives professors nothing allocated: they share out, they do not receive', () => {
      for (const user of dataset.users.filter(row => row.role === 'PROFESSOR')) {
        expect(user.allocated_usd).toBe('0.0000');
      }
    });
  });

  describe('generated answers agree with each other', () => {
    it('makes the month cost the sum of the domains', () => {
      expect(sum(responses.domains.items.map(item => item.cost_usd))).toBe(
        responses.summary.month.cost_usd,
      );
    });

    it('makes the month cost the sum of the timeseries, at every granularity', () => {
      for (const series of [
        responses.timeseries_day,
        responses.timeseries_week,
        responses.timeseries_month,
      ]) {
        expect(sum(series.points.map(point => point.cost_usd))).toBe(
          responses.summary.month.cost_usd,
        );
      }
    });

    it('makes the balance of the summary the sum of the providers', () => {
      const items = responses.providers.items;
      expect(responses.summary.balance).toEqual({
        funded_usd: sum(items.map(item => item.funded_usd)),
        consumed_usd: sum(items.map(item => item.consumed_usd)),
        remaining_usd: sum(items.map(item => item.remaining_usd)),
        undeclared_providers: items.filter(item => item.last_funds_update === null).length,
      });
      expect(responses.summary.balance.undeclared_providers).toBeGreaterThan(0);
    });

    it('groups the providers by protocol and names them as the dataset does', () => {
      for (const item of responses.providers.items) {
        expect(PROVIDER_NAMES[item.provider_key]).toBe(item.display_name);
      }
    });

    it('makes each provider the sum of its credentials plus the usage without a key', () => {
      for (const item of responses.providers.items) {
        const keys = responses.credentials.items.filter(
          key => key.provider_key === item.provider_key,
        );
        expect(item.keys).toBe(keys.length);
        expect(sum(keys.map(key => key.consumed_usd))).toBe(
          fromUnits(toUnits(item.consumed_usd) - toUnits(item.without_key_usd)),
        );
        expect(item.funded_usd).toBe(sum(keys.map(key => key.funded_usd)));
      }
    });

    it('keeps each credential balance consistent and gives it its own period spend', () => {
      expect(responses.credentials.items.length).toBe(dataset.credentials.length);
      for (const item of responses.credentials.items) {
        expect(fromUnits(toUnits(item.funded_usd) - toUnits(item.consumed_usd))).toBe(
          item.remaining_usd,
        );
        expect(item.period_spent_usd).toMatch(FOUR_DECIMALS);
      }
    });

    it('makes the provider period spend the sum of its credentials', () => {
      for (const item of responses.providers.items) {
        const keys = responses.credentials.items.filter(
          key => key.provider_key === item.provider_key,
        );
        expect(sum(keys.map(key => key.period_spent_usd))).toBe(item.period_spent_usd);
      }
    });

    it('makes the detail of a domain match its row in the ranking', () => {
      const tutor = responses.domains.items.find(item => item.domain === 'tutor')?.cost_usd ?? '';
      expect(responses.domain_detail_tutor.cost_usd).toBe(tutor);
      expect(sum(responses.domain_detail_tutor.models.map(model => model.cost_usd))).toBe(tutor);
    });

    it('never allocates more than the total of a course', () => {
      for (const pool of responses.users_students.course_pools) {
        expect(pool.available_usd.startsWith('-')).toBe(false);
      }
    });

    it('leaves out the providers without usage', () => {
      expect(USAGE_PROVIDERS.has('gemini')).toBe(false);
      expect(responses.providers.items.map(item => item.provider_key)).not.toContain('gemini');
    });
  });
});
