import { describe, expect, it } from 'vitest';

import { formatDevice } from './user-agent.parser';

describe('formatDevice', () => {
  const UNKNOWN = 'Desconocido';

  it('returns unknown label when user agent is null, undefined, or empty', () => {
    expect(formatDevice(null, UNKNOWN)).toBe(UNKNOWN);
    expect(formatDevice(undefined, UNKNOWN)).toBe(UNKNOWN);
    expect(formatDevice('', UNKNOWN)).toBe(UNKNOWN);
    expect(formatDevice('   ', UNKNOWN)).toBe(UNKNOWN);
  });

  it('returns unknown label when user agent contains no recognized browser or os', () => {
    expect(formatDevice('Mozilla/5.0', UNKNOWN)).toBe(UNKNOWN);
    expect(formatDevice('curl/8.4.0', UNKNOWN)).toBe(UNKNOWN);
  });

  it('detects Chrome on Windows', () => {
    const ua =
      'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36';
    expect(formatDevice(ua, UNKNOWN)).toBe('Chrome · Windows');
  });

  it('detects Safari on iPhone', () => {
    const ua =
      'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1';
    expect(formatDevice(ua, UNKNOWN)).toBe('Safari · iPhone');
  });

  it('detects Safari on iPad', () => {
    const ua =
      'Mozilla/5.0 (iPad; CPU OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1';
    expect(formatDevice(ua, UNKNOWN)).toBe('Safari · iPad');
  });

  it('detects Safari on macOS', () => {
    const ua =
      'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15';
    expect(formatDevice(ua, UNKNOWN)).toBe('Safari · macOS');
  });

  it('detects Chrome on macOS', () => {
    const ua =
      'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36';
    expect(formatDevice(ua, UNKNOWN)).toBe('Chrome · macOS');
  });

  it('detects Edge on Windows', () => {
    const ua =
      'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36 Edg/120.0.0.0';
    expect(formatDevice(ua, UNKNOWN)).toBe('Edge · Windows');
  });

  it('detects Edge on Android and iOS', () => {
    const android =
      'Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36 EdgA/120.0.0.0';
    const ios =
      'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 EdgiOS/120.0.0.0 Mobile/15E148 Safari/605.1.15';
    expect(formatDevice(android, UNKNOWN)).toBe('Edge · Android');
    expect(formatDevice(ios, UNKNOWN)).toBe('Edge · iPhone');
  });

  it('detects Firefox on Linux', () => {
    const ua = 'Mozilla/5.0 (X11; Linux x86_64; rv:109.0) Gecko/20100101 Firefox/119.0';
    expect(formatDevice(ua, UNKNOWN)).toBe('Firefox · Linux');
  });

  it('detects Firefox on Windows', () => {
    const ua = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:109.0) Gecko/20100101 Firefox/119.0';
    expect(formatDevice(ua, UNKNOWN)).toBe('Firefox · Windows');
  });

  it('detects Chrome on Android', () => {
    const ua =
      'Mozilla/5.0 (Linux; Android 14; SM-S918B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36';
    expect(formatDevice(ua, UNKNOWN)).toBe('Chrome · Android');
  });

  it('detects Opera', () => {
    const ua =
      'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36 OPR/106.0.0.0';
    expect(formatDevice(ua, UNKNOWN)).toBe('Opera · Windows');
  });

  it('detects Samsung Internet on Android', () => {
    const ua =
      'Mozilla/5.0 (Linux; Android 14; SAMSUNG SM-G991B) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/23.0 Chrome/115.0.0.0 Mobile Safari/537.36';
    expect(formatDevice(ua, UNKNOWN)).toBe('Samsung Internet · Android');
  });

  it('returns only OS if browser is not identified', () => {
    expect(formatDevice('CustomApp/1.0 (Windows NT 10.0)', UNKNOWN)).toBe('Windows');
  });

  it('returns only browser if OS is not identified', () => {
    expect(formatDevice('Chrome/120.0.0.0', UNKNOWN)).toBe('Chrome');
  });
});
