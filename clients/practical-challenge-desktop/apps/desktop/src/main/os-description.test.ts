import { describe, expect, it } from 'vitest';
import { describeOs } from './os-description';

describe('describeOs', () => {
  it.each([
    ['win32', '10.0.19045', 'Windows 10 (build 19045)'],
    ['win32', '10.0.22631', 'Windows 11 (build 22631)'],
    ['win32', 'weird', 'Windows 10'],
    ['darwin', '23.4.0', 'macOS (Darwin 23.4.0)'],
    ['linux', '6.8.0-45-generic', 'Linux 6.8.0-45-generic'],
    ['freebsd', '14.0', 'freebsd 14.0'],
  ])('describes %s %s as %s', (platform, release, expected) => {
    expect(describeOs(platform, release)).toBe(expected);
  });

  it('never exceeds what the backend stores', () => {
    expect(describeOs('linux', 'x'.repeat(500))).toHaveLength(100);
  });
});
