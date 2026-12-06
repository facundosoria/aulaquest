/**
 * Helper to parse a User-Agent string into a readable "Browser · OS" or device label.
 * Used by the access history panel to show readable sign-in devices without raw strings.
 */

/**
 * Formats a User-Agent string into a human-readable "Browser · OS" device label.
 * Returns `unknownLabel` if the user agent is null, empty, or unparseable.
 */
export function formatDevice(userAgent: string | null | undefined, unknownLabel: string): string {
  if (!userAgent?.trim()) {
    return unknownLabel;
  }

  const ua = userAgent.trim();
  const browser = detectBrowser(ua);
  const os = detectOs(ua);

  if (browser && os) {
    return `${browser} · ${os}`;
  }

  if (browser) {
    return browser;
  }

  if (os) {
    return os;
  }

  return unknownLabel;
}

function detectBrowser(ua: string): string | null {
  if (/Edg(?:e|A|iOS)?\//i.test(ua)) {
    return 'Edge';
  }
  if (/OPR\/|Opera\//i.test(ua)) {
    return 'Opera';
  }
  if (/SamsungBrowser\//i.test(ua)) {
    return 'Samsung Internet';
  }
  if (/Chrome\/|CriOS\/|HeadlessChrome\//i.test(ua)) {
    return 'Chrome';
  }
  if (/Firefox\/|FxiOS\//i.test(ua)) {
    return 'Firefox';
  }
  if (/Safari\//i.test(ua) && !/Chrome\/|CriOS\//i.test(ua)) {
    return 'Safari';
  }
  return null;
}

function detectOs(ua: string): string | null {
  if (/iPhone/i.test(ua)) {
    return 'iPhone';
  }
  if (/iPad/i.test(ua)) {
    return 'iPad';
  }
  if (/iPod/i.test(ua)) {
    return 'iPod';
  }
  if (/Android/i.test(ua)) {
    return 'Android';
  }
  if (/Windows|Win32|Win64/i.test(ua)) {
    return 'Windows';
  }
  if (/Macintosh|Mac OS X/i.test(ua)) {
    return 'macOS';
  }
  if (/CrOS/i.test(ua)) {
    return 'Chrome OS';
  }
  if (/Linux|X11/i.test(ua)) {
    return 'Linux';
  }
  return null;
}
