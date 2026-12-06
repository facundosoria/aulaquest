import { describe, expect, it } from 'vitest';
import { PortError } from './errors';
import { NetworkIsolationError, assertNetworkIsolation } from './network-isolation';
import type { NetworkInfo } from './ports/container-engine';

const info = (overrides: Partial<NetworkInfo> = {}): NetworkInfo => ({
  id: 'abc',
  name: 'tpi-egi-s1',
  internal: true,
  hostIsolated: true,
  labels: {},
  ...overrides,
});

const wanted = { name: 'tpi-egi-s1', internal: true, hostIsolated: true } as const;

describe('assertNetworkIsolation (IDE-009, fail closed)', () => {
  it('accepts a network that is internal and host-isolated as asked', () => {
    expect(() => {
      assertNetworkIsolation(wanted, info());
    }).not.toThrow();
  });

  it('refuses a network that is not internal although it was asked to be', () => {
    let error: unknown;
    try {
      assertNetworkIsolation(wanted, info({ internal: false }));
    } catch (caught) {
      error = caught;
    }
    expect(error).toBeInstanceOf(PortError);
    expect(error).toMatchObject({ code: 'denied' });
    expect((error as Error).message).toMatch(/not internal/);
  });

  it('refuses a network that lacks inhibit_ipv4 and says what to do about it', () => {
    let error: unknown;
    try {
      assertNetworkIsolation(wanted, info({ hostIsolated: false }));
    } catch (caught) {
      error = caught;
    }
    expect(error).toMatchObject({ code: 'denied' });
    expect((error as Error).message).toMatch(/inhibit_ipv4/);
    expect((error as Error).message).toMatch(/Update Docker/);
  });

  it('does not ask for isolation of a network that was not meant to have it', () => {
    expect(() => {
      assertNetworkIsolation(
        { name: 'tpi-ego-s1', internal: false },
        info({ internal: false, hostIsolated: false }),
      );
    }).not.toThrow();
    // ...but an "internal" network without the host-isolation flag is fine only if it was not asked.
    expect(() => {
      assertNetworkIsolation({ name: 'tpi-egi-s1', internal: true }, info({ hostIsolated: false }));
    }).not.toThrow();
  });

  it('refuses a network that is internal when a regular one was asked for (wrong network reused)', () => {
    expect(() => {
      assertNetworkIsolation({ name: 'tpi-ego-s1', internal: false }, info({ internal: true }));
    }).toThrow(/internal/);
  });
});

describe('NetworkIsolationError', () => {
  it('is a denied PortError of its own kind, for every way the isolation can be missing', () => {
    for (const actual of [info({ internal: false }), info({ hostIsolated: false })]) {
      let error: unknown;
      try {
        assertNetworkIsolation(wanted, actual);
      } catch (caught) {
        error = caught;
      }
      expect(error).toBeInstanceOf(NetworkIsolationError);
      expect(error).toBeInstanceOf(PortError);
      expect(error).toMatchObject({ code: 'denied', name: 'NetworkIsolationError' });
    }
  });
});
