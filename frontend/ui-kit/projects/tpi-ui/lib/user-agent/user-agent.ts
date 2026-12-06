/** Device class inferred from a user-agent string. */
export type UserAgentDeviceType = 'desktop' | 'mobile' | 'tablet' | 'bot' | 'unknown';

/** Name and version of a browser or operating system. Both are `''` when unknown. */
export interface UserAgentProduct {
  readonly name: string;
  readonly version: string;
}

/** Result of {@link parseUserAgent}. */
export interface ParsedUserAgent {
  readonly browser: UserAgentProduct;
  readonly os: UserAgentProduct;
  readonly device: { readonly type: UserAgentDeviceType };
}

const UNKNOWN: UserAgentProduct = { name: '', version: '' };

/** Browser signatures, checked in order: the first match wins (Edge and Opera also say Chrome). */
const BROWSERS: readonly (readonly [name: string, pattern: RegExp])[] = [
  ['Edge', /\b(?:Edg|EdgA|EdgiOS|Edge)\/([\d.]+)/],
  ['Opera', /\b(?:OPR|Opera)\/([\d.]+)/],
  ['Samsung Internet', /\bSamsungBrowser\/([\d.]+)/],
  ['Firefox', /\b(?:Firefox|FxiOS)\/([\d.]+)/],
  ['Internet Explorer', /\bMSIE ([\d.]+)|\bTrident\/.*?rv:([\d.]+)/],
  ['Chrome', /\b(?:Chrome|CriOS|Chromium)\/([\d.]+)/],
  ['Safari', /\bVersion\/([\d.]+).*\bSafari\//],
];

const WINDOWS_VERSIONS: Readonly<Record<string, string>> = {
  '10.0': '10',
  '6.3': '8.1',
  '6.2': '8',
  '6.1': '7',
  '6.0': 'Vista',
  '5.1': 'XP',
};

const BOT_PATTERN =
  /bot|crawl|spider|slurp|curl\/|wget\/|python-requests|headlesschrome|lighthouse/i;

function firstGroup(match: RegExpExecArray): string {
  return match.slice(1).find(group => group !== undefined) ?? '';
}

function parseBrowser(ua: string): UserAgentProduct {
  for (const [name, pattern] of BROWSERS) {
    const match = pattern.exec(ua);
    if (match) return { name, version: firstGroup(match) };
  }
  return UNKNOWN;
}

function parseOs(ua: string): UserAgentProduct {
  let match = /\bWindows NT ([\d.]+)/.exec(ua);
  if (match) return { name: 'Windows', version: WINDOWS_VERSIONS[match[1]] ?? match[1] };
  if (/\bWindows Phone\b/.test(ua)) {
    return { name: 'Windows Phone', version: /Windows Phone (?:OS )?([\d.]+)/.exec(ua)?.[1] ?? '' };
  }
  match = /\b(?:iPhone|CPU) OS ([\d_]+)/.exec(ua) ?? /\biPad.*?OS ([\d_]+)/.exec(ua);
  if (match || /\b(?:iPhone|iPad|iPod)\b/.test(ua)) {
    return { name: 'iOS', version: match ? match[1].replaceAll('_', '.') : '' };
  }
  match = /\bAndroid[ /]?([\d.]+)?/.exec(ua);
  if (match) return { name: 'Android', version: match[1] ?? '' };
  match = /\bMac OS X ([\d_.]+)/.exec(ua);
  if (match) return { name: 'macOS', version: match[1].replaceAll('_', '.') };
  if (/\bMacintosh\b/.test(ua)) return { name: 'macOS', version: '' };
  if (/\bCrOS\b/.test(ua)) return { name: 'Chrome OS', version: '' };
  if (/\bLinux\b|\bX11\b/.test(ua)) return { name: 'Linux', version: '' };
  return UNKNOWN;
}

function parseDeviceType(ua: string, os: UserAgentProduct): UserAgentDeviceType {
  if (BOT_PATTERN.test(ua)) return 'bot';
  if (/\biPad\b|\bTablet\b|\bKindle\b|\bSilk\b/.test(ua)) return 'tablet';
  if (os.name === 'Android') return /\bMobile\b/.test(ua) ? 'mobile' : 'tablet';
  if (/\b(?:iPhone|iPod|Mobile|Windows Phone)\b/.test(ua)) return 'mobile';
  if (
    os.name === 'Windows' ||
    os.name === 'macOS' ||
    os.name === 'Linux' ||
    os.name === 'Chrome OS'
  ) {
    return 'desktop';
  }
  return 'unknown';
}

/**
 * Parses a user-agent string into browser, operating system and device class.
 *
 * Pure and heuristic: it reads only the string it receives (no `navigator`, no I/O), never
 * throws, and returns empty names and `'unknown'` for empty, non-string or unrecognised input.
 * Versions are the full dotted version found in the string. Windows NT versions are mapped to
 * marketing versions (`10.0` becomes `10`; Windows 11 is indistinguishable from 10 in a UA).
 */
export function parseUserAgent(ua: string | null | undefined): ParsedUserAgent {
  const text = typeof ua === 'string' ? ua.trim() : '';
  if (!text) return { browser: UNKNOWN, os: UNKNOWN, device: { type: 'unknown' } };
  const os = parseOs(text);
  return { browser: parseBrowser(text), os, device: { type: parseDeviceType(text, os) } };
}
