import { describe, expect, it } from 'vitest';

import en from '../../../assets/i18n/en.json';
import es from '../../../assets/i18n/es.json';

const KEYS = [
  'profile.googleAccount.title',
  'profile.googleAccount.link',
  'profile.googleAccount.unlink',
  'profile.googleAccount.unlinkText',
  'profile.googleAccount.replaceText',
  'profile.googleAccount.replaceAccept',
  'profile.googleAccount.linkedToast',
  'profile.googleAccount.unlinkedToast',
  'profile.googleAccount.errors.alreadyLinked',
  'profile.googleAccount.errors.subjectTaken',
  'profile.googleAccount.errors.invalidCredential',
  'profile.googleAccount.errors.unavailable',
  'profile.googleAccount.errors.notLinked',
  'profile.secondaryEmail.unlinkNoticeTitle',
  'profile.secondaryEmail.unlinkNoticeText',
  'profile.secondaryEmail.unlinkNoticeAccept',
  'auth.google.or',
  'auth.google.continue',
  'auth.google.errors.notLinked',
  'auth.google.errors.invalidCredential',
  'auth.google.errors.unavailable',
  'auth.google.errors.emailUnusable',
  'auth.google.errors.unknown',
];

function flat(value: unknown, prefix = ''): Record<string, string> {
  if (value !== null && typeof value === 'object' && !Array.isArray(value)) {
    return Object.entries(value as Record<string, unknown>).reduce(
      (acc, [key, child]) => ({ ...acc, ...flat(child, prefix ? `${prefix}.${key}` : key) }),
      {},
    );
  }
  return { [prefix]: String(value) };
}

describe('Google account copy', () => {
  const spanish = flat(es);
  const english = flat(en);

  it('keeps the new keys in es.json and en.json', () => {
    for (const key of KEYS) {
      expect(spanish[key], key).toBeTruthy();
      expect(english[key], key).toBeTruthy();
    }
  });

  it('has the same Google keys in both languages', () => {
    const only = (a: Record<string, string>, b: Record<string, string>): string[] =>
      Object.keys(a).filter(
        key => /googleAccount|\.google\.|fromGoogle|unlinkNotice/.test(key) && !(key in b),
      );
    expect(only(spanish, english)).toEqual([]);
    expect(only(english, spanish)).toEqual([]);
  });
});
