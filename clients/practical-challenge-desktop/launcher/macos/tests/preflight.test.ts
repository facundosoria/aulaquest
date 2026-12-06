import { describe, it, expect } from 'vitest';
import {
  runMacosPreflight,
  assertPreflightOk,
  parseDarwinMajorVersion,
  MacosPreflightError,
  availableMemoryFromVmStat,
  WRONG_BUILD_MESSAGE,
} from '../src/preflight.js';
import type { SystemInspector } from '../src/types.js';

class MockSystemInspector implements SystemInspector {
  constructor(
    private readonly mock: {
      platform?: string;
      arch?: string;
      release?: string;
      totalmem?: number;
      freemem?: number;
      cpus?: number;
      hvSupport?: boolean | Error;
      translated?: boolean;
    } = {},
  ) {}

  platform(): string {
    return this.mock.platform ?? 'darwin';
  }

  arch(): string {
    return this.mock.arch ?? 'arm64';
  }

  release(): string {
    return this.mock.release ?? '23.4.0'; // Darwin 23 is macOS 14 Sonoma
  }

  totalmem(): number {
    return this.mock.totalmem ?? 16 * 1024 * 1024 * 1024; // 16 GiB
  }

  freemem(): number {
    return this.mock.freemem ?? 8 * 1024 * 1024 * 1024; // 8 GiB
  }

  cpus(): number {
    return this.mock.cpus ?? 8;
  }

  checkHvSupport(): Promise<boolean> {
    if (this.mock.hvSupport instanceof Error) {
      return Promise.reject(this.mock.hvSupport);
    }
    return Promise.resolve(this.mock.hvSupport ?? true);
  }

  runsTranslated(): Promise<boolean> {
    return Promise.resolve(this.mock.translated ?? false);
  }
}

describe('preflight (Apple Virtualization & RAM checks)', () => {
  it('DefaultSystemInspector reads system metrics and hardware status', async () => {
    const { DefaultSystemInspector } = await import('../src/preflight.js');
    const defaultInspector = new DefaultSystemInspector();

    expect(typeof defaultInspector.platform()).toBe('string');
    expect(typeof defaultInspector.arch()).toBe('string');
    expect(typeof defaultInspector.release()).toBe('string');
    expect(defaultInspector.totalmem()).toBeGreaterThan(0);
    expect(defaultInspector.freemem()).toBeGreaterThan(0);
    expect(defaultInspector.cpus()).toBeGreaterThan(0);
    expect(typeof (await defaultInspector.checkHvSupport())).toBe('boolean');
  });

  it('parses Darwin kernel version correctly', () => {
    expect(parseDarwinMajorVersion('22.6.0')).toBe(22);
    expect(parseDarwinMajorVersion('23.4.0')).toBe(23);
    expect(parseDarwinMajorVersion('24.0.0')).toBe(24);
    expect(parseDarwinMajorVersion('unknown')).toBe(0);
  });

  it('succeeds when all requirements are met on a supported macOS host', async () => {
    const inspector = new MockSystemInspector();
    const report = await runMacosPreflight(inspector);

    expect(report.ok).toBe(true);
    expect(report.platform).toBe('darwin');
    expect(report.arch).toBe('arm64');
    expect(report.darwinMajorVersion).toBe(23);
    expect(report.hvSupported).toBe(true);
    expect(report.errors).toHaveLength(0);
    expect(() => {
      assertPreflightOk(report);
    }).not.toThrow();
  });

  it('fails closed when running on non-Darwin OS (e.g. linux)', async () => {
    const inspector = new MockSystemInspector({ platform: 'linux' });
    const report = await runMacosPreflight(inspector);

    expect(report.ok).toBe(false);
    expect(report.errors.some((e) => e.includes('Invalid platform'))).toBe(true);
    expect(() => {
      assertPreflightOk(report);
    }).toThrow(MacosPreflightError);
  });

  it('fails closed when architecture is unsupported', async () => {
    const inspector = new MockSystemInspector({ arch: 'ia32' });
    const report = await runMacosPreflight(inspector);

    expect(report.ok).toBe(false);
    expect(report.errors.some((e) => e.includes('Unsupported architecture'))).toBe(true);
    expect(() => {
      assertPreflightOk(report);
    }).toThrow(MacosPreflightError);
  });

  it('fails closed when macOS version is below minimum (e.g. Darwin 21 / macOS 12 Monterey)', async () => {
    const inspector = new MockSystemInspector({ release: '21.6.0' });
    const report = await runMacosPreflight(inspector);

    expect(report.ok).toBe(false);
    expect(report.errors.some((e) => e.includes('macOS 13 Ventura or newer'))).toBe(true);
    expect(() => {
      assertPreflightOk(report);
    }).toThrow(MacosPreflightError);
  });

  it('fails closed when Apple virtualization is disabled or not supported', async () => {
    const inspector = new MockSystemInspector({ hvSupport: false });
    const report = await runMacosPreflight(inspector);

    expect(report.ok).toBe(false);
    expect(report.hvSupported).toBe(false);
    expect(report.errors.some((e) => e.includes('Apple virtualization'))).toBe(true);
    expect(() => {
      assertPreflightOk(report);
    }).toThrow(MacosPreflightError);
  });

  it('fails closed when hardware virtualization check throws an error', async () => {
    const inspector = new MockSystemInspector({
      hvSupport: new Error('sysctl command failed'),
    });
    const report = await runMacosPreflight(inspector);

    expect(report.ok).toBe(false);
    expect(
      report.errors.some((e) => e.includes('Failed to verify hardware virtualization support')),
    ).toBe(true);
    expect(() => {
      assertPreflightOk(report);
    }).toThrow(MacosPreflightError);
  });

  it('fails closed when total system RAM is below minimum threshold (< 4 GiB)', async () => {
    const inspector = new MockSystemInspector({
      totalmem: 2 * 1024 * 1024 * 1024, // 2 GiB
    });
    const report = await runMacosPreflight(inspector);

    expect(report.ok).toBe(false);
    expect(report.errors.some((e) => e.includes('Insufficient total memory'))).toBe(true);
    expect(() => {
      assertPreflightOk(report);
    }).toThrow(MacosPreflightError);
  });

  it('fails closed when free/available RAM is below minimum threshold (< 1.5 GiB)', async () => {
    const inspector = new MockSystemInspector({
      freemem: 512 * 1024 * 1024, // 512 MiB
    });
    const report = await runMacosPreflight(inspector);

    expect(report.ok).toBe(false);
    expect(report.errors.some((e) => e.includes('Insufficient available memory'))).toBe(true);
    expect(() => {
      assertPreflightOk(report);
    }).toThrow(MacosPreflightError);
  });

  it('fails closed when CPU cores are fewer than 2', async () => {
    const inspector = new MockSystemInspector({ cpus: 1 });
    const report = await runMacosPreflight(inspector);

    expect(report.ok).toBe(false);
    expect(report.errors.some((e) => e.includes('Insufficient CPU cores'))).toBe(true);
    expect(() => {
      assertPreflightOk(report);
    }).toThrow(MacosPreflightError);
  });
});

describe('availableMemoryFromVmStat', () => {
  it('counts free, inactive, speculative and purgeable pages as available', () => {
    const text = [
      'Mach Virtual Memory Statistics: (page size of 16384 bytes)',
      'Pages free:                                    11959.',
      'Pages active:                                 254220.',
      'Pages inactive:                               252611.',
      'Pages speculative:                               946.',
      'Pages wired down:                             175820.',
      'Pages purgeable:                               16581.',
    ].join('\n');
    expect(availableMemoryFromVmStat(text)).toBe((11959 + 252611 + 946 + 16581) * 16384);
  });

  it('returns undefined when the page size is missing', () => {
    expect(availableMemoryFromVmStat('Pages free: 10.')).toBeUndefined();
  });
});

describe('preflight (the build matches the Mac)', () => {
  it('stops the Intel build running through Rosetta on an Apple chip', async () => {
    const report = await runMacosPreflight(
      new MockSystemInspector({ arch: 'x64', translated: true }),
    );

    expect(report.ok).toBe(false);
    expect(report.errors).toContain(WRONG_BUILD_MESSAGE);
  });

  it('accepts a native build on either chip', async () => {
    for (const arch of ['arm64', 'x64']) {
      const report = await runMacosPreflight(new MockSystemInspector({ arch, translated: false }));
      expect(report.errors).not.toContain(WRONG_BUILD_MESSAGE);
    }
  });
});
