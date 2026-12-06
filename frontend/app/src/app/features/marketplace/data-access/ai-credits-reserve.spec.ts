import {
  aiCreditsBlockOf,
  aiCreditsPackagesOf,
  aiCreditsPoolView,
  aiCreditsReserveOf,
} from './ai-credits-reserve';

describe('aiCreditsPoolView', () => {
  it('reads the distributable credits from the string with an integer', () => {
    expect(aiCreditsPoolView({ distributableCredits: '500000' }).distributable).toBe(500000);
    expect(aiCreditsPoolView({ distributableCredits: '0' }).distributable).toBe(0);
  });

  it('leaves it unknown for anything that is not a whole non-negative number', () => {
    for (const value of ['-10', '1.5', '', 'abc', undefined, null]) {
      expect(aiCreditsPoolView({ distributableCredits: value }).distributable).toBeNull();
    }
    expect(aiCreditsPoolView(undefined).distributable).toBeNull();
  });

  it('reads the sales flag, and keeps a missing one unknown instead of false', () => {
    expect(aiCreditsPoolView({ marketSalesEnabled: true }).salesEnabled).toBe(true);
    expect(aiCreditsPoolView({ marketSalesEnabled: false }).salesEnabled).toBe(false);
    expect(aiCreditsPoolView({}).salesEnabled).toBeUndefined();
    expect(aiCreditsPoolView({ marketSalesEnabled: null }).salesEnabled).toBeUndefined();
  });
});

describe('aiCreditsPackagesOf', () => {
  it('accepts whole numbers from 1 to 100.000', () => {
    expect(aiCreditsPackagesOf('1')).toBe(1);
    expect(aiCreditsPackagesOf(' 40 ')).toBe(40);
    expect(aiCreditsPackagesOf('100000')).toBe(100000);
  });

  it('refuses empty, zero, decimals, signs, exponents and anything above the ceiling', () => {
    for (const value of ['', '0', '1.5', '-1', '1e2', '100001', '1000000', 'abc']) {
      expect(aiCreditsPackagesOf(value)).toBeNull();
    }
  });
});

describe('aiCreditsReserveOf', () => {
  it('multiplies the package size by the packages', () => {
    expect(aiCreditsReserveOf(5000, 40)).toBe(200000);
  });

  it('is unknown while either amount is not valid', () => {
    expect(aiCreditsReserveOf(null, 40)).toBeNull();
    expect(aiCreditsReserveOf(5000, null)).toBeNull();
  });
});

describe('aiCreditsBlockOf', () => {
  const pool = { distributable: 500000, salesEnabled: true };

  it('blocks a reserve above what the course has, not one that equals it', () => {
    expect(aiCreditsBlockOf(pool, 600000)).toBe('exceeds');
    expect(aiCreditsBlockOf(pool, 500001)).toBe('exceeds');
    expect(aiCreditsBlockOf(pool, 500000)).toBeNull();
    expect(aiCreditsBlockOf(pool, 1)).toBeNull();
  });

  it('blocks everything when the course has nothing left', () => {
    expect(aiCreditsBlockOf({ ...pool, distributable: 0 }, 10)).toBe('exceeds');
  });

  it('blocks the type when the course may not sell credits, before anything else', () => {
    expect(aiCreditsBlockOf({ ...pool, salesEnabled: false }, 10)).toBe('salesDisabled');
    expect(aiCreditsBlockOf({ ...pool, salesEnabled: false }, null)).toBe('salesDisabled');
  });

  it('blocks nothing while the pool or the amounts are unknown', () => {
    expect(aiCreditsBlockOf({ distributable: null, salesEnabled: undefined }, 600000)).toBeNull();
    expect(aiCreditsBlockOf(pool, null)).toBeNull();
    expect(aiCreditsBlockOf({ ...pool, salesEnabled: undefined }, 10)).toBeNull();
  });
});
