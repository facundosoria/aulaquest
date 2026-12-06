import { describe, expect, it } from 'vitest';
import { parseUserAgent } from './user-agent';

const UA = {
  chromeWin:
    'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.6367.60 Safari/537.36',
  edgeWin:
    'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36 Edg/124.0.2478.51',
  firefoxLinux: 'Mozilla/5.0 (X11; Ubuntu; Linux x86_64; rv:125.0) Gecko/20100101 Firefox/125.0',
  safariMac:
    'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Safari/605.1.15',
  safariIphone:
    'Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1',
  chromeIphone:
    'Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) CriOS/124.0.6367.88 Mobile/15E148 Safari/604.1',
  safariIpad:
    'Mozilla/5.0 (iPad; CPU OS 16_6 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.6 Mobile/15E148 Safari/604.1',
  chromeAndroid:
    'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.6367.82 Mobile Safari/537.36',
  chromeAndroidTablet:
    'Mozilla/5.0 (Linux; Android 13; SM-X700) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36',
  samsung:
    'Mozilla/5.0 (Linux; Android 14; SAMSUNG SM-S918B) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/24.0 Chrome/117.0.0.0 Mobile Safari/537.36',
  operaWin:
    'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36 OPR/110.0.0.0',
  ie11: 'Mozilla/5.0 (Windows NT 6.1; WOW64; Trident/7.0; AS; rv:11.0) like Gecko',
  ie9: 'Mozilla/5.0 (compatible; MSIE 9.0; Windows NT 6.1; Trident/5.0)',
  chromeOs:
    'Mozilla/5.0 (X11; CrOS x86_64 14541.0.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36',
  googlebot: 'Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)',
  googlebotMobile:
    'Mozilla/5.0 (Linux; Android 6.0.1; Nexus 5X) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)',
  curl: 'curl/8.4.0',
  winPhone:
    'Mozilla/5.0 (Windows Phone 10.0; Android 6.0.1; Microsoft; Lumia 950) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/52.0.2743.116 Mobile Safari/537.36 Edge/15.15254',
};

describe('parseUserAgent', () => {
  it('returns empty values for empty, nullish and non-string input', () => {
    const empty = {
      browser: { name: '', version: '' },
      os: { name: '', version: '' },
      device: { type: 'unknown' },
    };
    expect(parseUserAgent('')).toEqual(empty);
    expect(parseUserAgent('   ')).toEqual(empty);
    expect(parseUserAgent(null)).toEqual(empty);
    expect(parseUserAgent(undefined)).toEqual(empty);
    expect(parseUserAgent(42 as never)).toEqual(empty);
  });

  it('never throws on malformed or hostile strings', () => {
    for (const ua of [
      'Mozilla/5.0 (',
      'Chrome/',
      'Windows NT',
      ')))(((',
      '\u0000\u0001',
      'a'.repeat(100_000),
      'Mozilla/5.0 (Windows NT '.repeat(1000),
    ]) {
      expect(() => parseUserAgent(ua)).not.toThrow();
    }
  });

  it('returns unknown values for unrecognised strings', () => {
    expect(parseUserAgent('SomeCustomClient/1.0')).toEqual({
      browser: { name: '', version: '' },
      os: { name: '', version: '' },
      device: { type: 'unknown' },
    });
  });

  it('parses Chrome on Windows', () => {
    expect(parseUserAgent(UA.chromeWin)).toEqual({
      browser: { name: 'Chrome', version: '124.0.6367.60' },
      os: { name: 'Windows', version: '10' },
      device: { type: 'desktop' },
    });
  });

  it('detects Edge and Opera before Chrome', () => {
    expect(parseUserAgent(UA.edgeWin).browser).toEqual({ name: 'Edge', version: '124.0.2478.51' });
    expect(parseUserAgent(UA.operaWin).browser).toEqual({ name: 'Opera', version: '110.0.0.0' });
    expect(parseUserAgent(UA.samsung).browser).toEqual({
      name: 'Samsung Internet',
      version: '24.0',
    });
  });

  it('parses Firefox on Linux', () => {
    expect(parseUserAgent(UA.firefoxLinux)).toEqual({
      browser: { name: 'Firefox', version: '125.0' },
      os: { name: 'Linux', version: '' },
      device: { type: 'desktop' },
    });
  });

  it('parses Safari on macOS with dotted version', () => {
    expect(parseUserAgent(UA.safariMac)).toEqual({
      browser: { name: 'Safari', version: '17.4' },
      os: { name: 'macOS', version: '10.15.7' },
      device: { type: 'desktop' },
    });
  });

  it('parses iPhone, iPad and Chrome on iOS', () => {
    expect(parseUserAgent(UA.safariIphone)).toEqual({
      browser: { name: 'Safari', version: '17.4' },
      os: { name: 'iOS', version: '17.4' },
      device: { type: 'mobile' },
    });
    expect(parseUserAgent(UA.chromeIphone).browser).toEqual({
      name: 'Chrome',
      version: '124.0.6367.88',
    });
    expect(parseUserAgent(UA.safariIpad)).toEqual({
      browser: { name: 'Safari', version: '16.6' },
      os: { name: 'iOS', version: '16.6' },
      device: { type: 'tablet' },
    });
  });

  it('tells Android phones from tablets by the Mobile token', () => {
    expect(parseUserAgent(UA.chromeAndroid)).toEqual({
      browser: { name: 'Chrome', version: '124.0.6367.82' },
      os: { name: 'Android', version: '14' },
      device: { type: 'mobile' },
    });
    expect(parseUserAgent(UA.chromeAndroidTablet).device.type).toBe('tablet');
  });

  it('parses Internet Explorer 9 and 11', () => {
    expect(parseUserAgent(UA.ie9)).toEqual({
      browser: { name: 'Internet Explorer', version: '9.0' },
      os: { name: 'Windows', version: '7' },
      device: { type: 'desktop' },
    });
    expect(parseUserAgent(UA.ie11).browser).toEqual({
      name: 'Internet Explorer',
      version: '11.0',
    });
  });

  it('maps Windows NT versions and keeps unknown ones verbatim', () => {
    expect(parseUserAgent('Mozilla/5.0 (Windows NT 6.3)').os.version).toBe('8.1');
    expect(parseUserAgent('Mozilla/5.0 (Windows NT 5.1)').os.version).toBe('XP');
    expect(parseUserAgent('Mozilla/5.0 (Windows NT 99.0)').os.version).toBe('99.0');
  });

  it('parses Chrome OS', () => {
    expect(parseUserAgent(UA.chromeOs).os).toEqual({ name: 'Chrome OS', version: '' });
    expect(parseUserAgent(UA.chromeOs).device.type).toBe('desktop');
  });

  it('classifies bots first, even when they mimic a mobile browser', () => {
    expect(parseUserAgent(UA.googlebot).device.type).toBe('bot');
    expect(parseUserAgent(UA.googlebotMobile).device.type).toBe('bot');
    expect(parseUserAgent(UA.curl).device.type).toBe('bot');
  });

  it('parses Windows Phone as mobile', () => {
    const parsed = parseUserAgent(UA.winPhone);
    expect(parsed.os).toEqual({ name: 'Windows Phone', version: '10.0' });
    expect(parsed.device.type).toBe('mobile');
    expect(parsed.browser.name).toBe('Edge');
  });

  it('is deterministic and does not mutate shared state', () => {
    const first = parseUserAgent(UA.chromeWin);
    const second = parseUserAgent(UA.chromeWin);
    expect(second).toEqual(first);
    expect(parseUserAgent('').browser).toEqual({ name: '', version: '' });
  });
});
