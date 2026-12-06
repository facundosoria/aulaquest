import en from '../../../assets/i18n/en.json';
import es from '../../../assets/i18n/es.json';

const KEYS = [
  'profile.secondaryEmail.add',
  'profile.secondaryEmail.resend',
  'profile.secondaryEmail.errors.taken',
  'profile.secondaryEmail.errors.institutional',
  'profile.secondaryEmail.errors.sameAsMain',
  'profile.secondaryEmail.errors.notVerified',
  'profile.secondaryEmail.errors.alreadyVerified',
  'profile.secondaryEmail.errors.notFound',
  'profile.secondaryEmail.errors.mismatch',
  'profile.secondaryEmail.errors.invalidCode',
  'profile.secondaryEmail.errors.tooManyAttempts',
  'auth.verify.noPrimaryAccess',
  'auth.verify.sentToSecondary',
  'auth.verify.sendSecondary',
  'auth.verify.sendInstitutional',
  'auth.verify.errors.secondaryNotVerified',
  'auth.passwordReset.noPrimaryAccess',
  'auth.passwordReset.sendSecondary',
  'auth.passwordReset.noAlternate',
  'auth.secondaryEmailLink.invalid',
  'auth.secondaryEmailLink.backToPlatform',
  'profile.secondaryEmail.sentNoticeText',
  'profile.secondaryEmail.savedFromGoogle',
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

describe('secondary email copy', () => {
  const spanish = flat(es);
  const english = flat(en);

  it('keeps the new keys in es.json and en.json', () => {
    for (const key of KEYS) {
      expect(spanish[key]).toBeTruthy();
      expect(english[key]).toBeTruthy();
    }
  });
});
