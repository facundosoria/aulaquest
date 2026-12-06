import { PurchaseIntentRegistry } from './purchase-intent';

describe('PurchaseIntentRegistry', () => {
  it('retains a key for retries of exactly the same course and offer', () => {
    const registry = new PurchaseIntentRegistry();
    expect(registry.acquire('course:1', 7, () => 'first')).toBe('first');
    expect(registry.acquire('course:1', 7, () => 'replacement')).toBe('first');
    expect(registry.acquire('course:2', 7, () => 'other')).toBe('other');
    expect(registry.acquire('course:1', 8, () => 'another')).toBe('another');
  });
  it('starts a new intent after acceptance or a definitive rejection', () => {
    const registry = new PurchaseIntentRegistry();
    const key = registry.acquire('c-1', 7, () => 'first');
    registry.release('c-1', 7, key);
    expect(registry.acquire('c-1', 7, () => 'second')).toBe('second');
  });
  it('never lets a late completion erase a newer purchase intent', () => {
    const registry = new PurchaseIntentRegistry();
    registry.acquire('c-1', 7, () => 'first');
    registry.release('c-1', 7, 'first');
    registry.acquire('c-1', 7, () => 'second');
    registry.release('c-1', 7, 'first');
    expect(registry.acquire('c-1', 7, () => 'third')).toBe('second');
  });
});
