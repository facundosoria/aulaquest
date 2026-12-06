import { describe, expect, it } from 'vitest';

import en from '../../../assets/i18n/en.json';
import es from '../../../assets/i18n/es.json';

/**
 * The `code`s of the users service (`UsersErrorCode`) that carry their own user-facing text.
 *
 * Left out on purpose: the generic codes (`FORBIDDEN`, `CONFLICT`, ...) and `VALIDATION_*`, which
 * the status texts cover; the field codes `USERS_PASSWORD_TOO_COMMON`, `USERS_PASSWORD_MISMATCH` and
 * `USERS_CONTAINS_HTML`, whose texts live in `errors.validation.byCode`; and `USERS_REPLACEMENT_REQUIRED` and
 * `USERS_GOOGLE_UNLINK_REQUIRED`, client-side confirmation flags the person cannot act on.
 */
const USERS_CODES_WITH_TEXT = [
  'USERS_TERMS_VERSION_NOT_FOUND',
  'USERS_TERMS_VERSION_NOT_DRAFT',
  'USERS_TERMS_VERSION_NOT_SCHEDULED',
  'USERS_TERMS_VERSION_NOT_DELETABLE',
  'USERS_TERMS_VERSION_ALREADY_SCHEDULED',
  'USERS_TERMS_COOLDOWN_NOT_ELAPSED',
  'USERS_TERMS_VERSION_CODE_REGRESSIVE',
  'USERS_WHITELIST_REQUEST_EXPIRED',
  'USERS_INVALID_CREDENTIALS',
  'USERS_SESSION_CLOSED',
  'USERS_SESSION_SUPERSEDED',
  'USERS_PENDING_ACCOUNT',
  'USERS_PASSWORD_CHANGE_REQUIRED',
  'USERS_ONBOARDING_PENDING',
  'USERS_EMAIL_NOT_WHITELISTED',
  'USERS_ENDPOINT_REMOVED',
  'USERS_LAST_ADMIN',
  'USERS_INVALID_TRANSITION',
  'USERS_DUPLICATE_EMAIL',
  'USERS_ALREADY_REGISTERED',
  'USERS_ALREADY_REGISTERED_OTHER_ROLE',
  'USERS_DUPLICATE_LEGAJO',
  'USERS_INVALID_CODE',
  'USERS_INVALID_LINK',
  'USERS_TOO_MANY_ATTEMPTS',
  'USERS_PROVIDER_NOT_SUPPORTED',
  'USERS_INVALID_LINK_STATE',
  'USERS_LINK_USER_MISMATCH',
  'USERS_PROVIDER_ALREADY_LINKED',
  'USERS_PROVIDER_ACCOUNT_TAKEN',
  'USERS_PROVIDER_NOT_LINKED',
  'USERS_PROVIDER_INVALID_IDENTITY',
  'USERS_GITHUB_EMAIL_UNAVAILABLE',
  'USERS_GITHUB_EMAIL_PERMISSION_REQUIRED',
  'USERS_GITHUB_EMAIL_MISMATCH',
  'USERS_INVALID_AVATAR',
  'USERS_AVATAR_NOT_UPLOADED',
  'USERS_AVATAR_CONFLICT',
  'USERS_INVALID_BANNER',
  'USERS_BANNER_NOT_UPLOADED',
  'USERS_BANNER_CONFLICT',
  'USERS_INVALID_ASSET',
  'USERS_ASSET_NOT_UPLOADED',
  'USERS_ASSET_NOT_FOUND',
  'USERS_USER_NOT_FOUND',
  'USERS_ASSET_BUSY',
  'USERS_STORAGE_QUOTA_EXCEEDED',
  'USERS_INVALID_INVITATION',
  'USERS_INVITATION_LOCKED',
  'USERS_SECONDARY_EMAIL_TAKEN',
  'USERS_INSTITUTIONAL_EMAIL',
  'USERS_SAME_AS_MAIN_EMAIL',
  'USERS_SECONDARY_ALREADY_VERIFIED',
  'USERS_SECONDARY_NOT_FOUND',
  'USERS_PENDING_MISMATCH',
  'USERS_SECONDARY_NOT_VERIFIED',
  'USERS_GOOGLE_ALREADY_LINKED',
  'USERS_GOOGLE_SUBJECT_TAKEN',
  'USERS_INVALID_GOOGLE_CREDENTIAL',
  'USERS_GOOGLE_NOT_LINKED',
  'USERS_GOOGLE_EMAIL_UNUSABLE',
  'USERS_TOTP_ALREADY_ACTIVE',
  'USERS_TOTP_NOT_ACTIVE',
  'USERS_TOTP_SETUP_REQUIRED',
  'USERS_TOTP_SETUP_CONFLICT',
  'USERS_INVALID_PASSWORD',
  'USERS_TRUSTED_DEVICE_NOT_FOUND',
  'USERS_TERMS_VERSION_OUTDATED',
  'USERS_CANNOT_DEACTIVATE_SELF',
  'USERS_CANNOT_CHANGE_OWN_ROLE',
  'USERS_CANNOT_CLOSE_CURRENT_SESSION',
  'USERS_ONBOARDING_TOUR_INCOMPLETE',
  'USERS_EMAIL_ALREADY_WHITELISTED',
  'USERS_EMAIL_WHITELISTED_UNDER_OTHER_ROLE',
  'USERS_WHITELIST_REQUEST_ALREADY_RESOLVED',
  'USERS_TERMS_PENDING',
  'USERS_TERMS_VERSION_NOT_ACCEPTABLE',
] as const;

interface Dictionary {
  errors: { byCode: Record<string, string> };
}

function usersEntries(dictionary: unknown): Record<string, string> {
  const byCode = (dictionary as Dictionary).errors.byCode;
  return Object.fromEntries(Object.entries(byCode).filter(([code]) => code.startsWith('USERS_')));
}

describe('users error codes in the dictionaries', () => {
  it.each(USERS_CODES_WITH_TEXT)('%s has a text in Spanish and in English', code => {
    expect(usersEntries(es)[code]?.trim()).toBeTruthy();
    expect(usersEntries(en)[code]?.trim()).toBeTruthy();
  });

  it('has the same USERS_ codes in both languages and no code outside the list', () => {
    const expected = [...USERS_CODES_WITH_TEXT].sort();
    expect(Object.keys(usersEntries(es)).sort()).toEqual(expected);
    expect(Object.keys(usersEntries(en)).sort()).toEqual(expected);
  });

  it('interpolates the wait of the throttled codes in both languages', () => {
    for (const code of ['USERS_TOO_MANY_ATTEMPTS', 'USERS_ASSET_BUSY']) {
      expect(usersEntries(es)[code]).toContain('{{ retryAfterSeconds }}');
      expect(usersEntries(en)[code]).toContain('{{ retryAfterSeconds }}');
    }
  });
});
