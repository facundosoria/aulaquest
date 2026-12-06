import { IdempotencyCrypto, generateIdempotencyKey } from './idempotency-key';

const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

describe('generateIdempotencyKey', () => {
  it('uses crypto.randomUUID when the context provides it', () => {
    const cryptoApi: IdempotencyCrypto = {
      randomUUID: () => '3b241101-e2bb-4255-8caf-4136c566a962',
      getRandomValues: array => array,
    };

    expect(generateIdempotencyKey(cryptoApi)).toBe('3b241101-e2bb-4255-8caf-4136c566a962');
  });

  it('builds a valid UUIDv4 from getRandomValues on a non-secure context', () => {
    const cryptoApi: IdempotencyCrypto = {
      getRandomValues: array => array.fill(0xff),
    };

    const key = generateIdempotencyKey(cryptoApi);

    expect(key).toBe('ffffffff-ffff-4fff-bfff-ffffffffffff');
    expect(key).toMatch(UUID_V4);
  });

  it('sets the version and variant bits even when every random byte is zero', () => {
    const cryptoApi: IdempotencyCrypto = { getRandomValues: array => array };

    expect(generateIdempotencyKey(cryptoApi)).toBe('00000000-0000-4000-8000-000000000000');
  });

  it('generates a UUIDv4 with the real Web Crypto API', () => {
    expect(generateIdempotencyKey()).toMatch(UUID_V4);
  });
});
