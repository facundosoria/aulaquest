import {
  gitCredentialActivityActionKey,
  gitCredentialActivityOutcomeKey,
  gitCredentialActivityReasonKey,
} from './git-credentials.models';

describe('git credential activity labels', () => {
  it('maps every contract action to its translation key', () => {
    expect(gitCredentialActivityActionKey('GIT_WRITE')).toBe(
      'profile.gitCredentials.activity.actions.gitWrite',
    );
    expect(gitCredentialActivityActionKey('GROUP_RENAMED')).toBe(
      'profile.gitCredentials.activity.actions.groupRenamed',
    );
  });

  it('falls back to a localized unknown label for a value from a newer backend', () => {
    expect(gitCredentialActivityActionKey('GIT_SOMETHING_NEW')).toBe(
      'profile.gitCredentials.activity.actions.unknown',
    );
    expect(gitCredentialActivityOutcomeKey('PARTIAL')).toBe(
      'profile.gitCredentials.activity.outcomes.unknown',
    );
    expect(gitCredentialActivityReasonKey(null)).toBe(
      'profile.gitCredentials.activity.reasons.unknown',
    );
  });

  it('maps outcomes and reason codes, keeping technical failure distinct from rejection', () => {
    expect(gitCredentialActivityOutcomeKey('FAILED')).toBe(
      'profile.gitCredentials.activity.outcomes.failed',
    );
    expect(gitCredentialActivityOutcomeKey('REJECTED')).toBe(
      'profile.gitCredentials.activity.outcomes.rejected',
    );
    expect(gitCredentialActivityReasonKey('READ_ONLY')).toBe(
      'profile.gitCredentials.activity.reasons.readOnly',
    );
  });
});
