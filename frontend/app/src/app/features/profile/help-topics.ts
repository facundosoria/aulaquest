import type { HelpTopic } from '../../core/ui/help-hint/help-hint.models';

/**
 * Help of each concept explained on the profile page. The texts live in the `profile.help.*`
 * dictionaries. The evidence behind each text is in `help-sources.ts`, which only the spec reads,
 * so it does not travel in the bundle.
 */
export const PROFILE_HELP_TOPICS: Readonly<
  Record<
    | 'password'
    | 'google'
    | 'secondaryEmail'
    | 'totp'
    | 'sessions'
    | 'colorblind'
    | 'dyslexia'
    | 'signOut'
    | 'trustedDevices'
    | 'whitelistRequest'
    | 'gitCredentials',
    HelpTopic
  >
> = {
  password: {
    id: 'password',
    titleKey: 'profile.help.password.title',
    stepKeys: [
      'profile.help.password.step1',
      'profile.help.password.step2',
      'profile.help.password.step3',
    ],
    staffKey: 'profile.help.password.staff',
  },
  google: {
    id: 'google',
    titleKey: 'profile.help.google.title',
    stepKeys: [
      'profile.help.google.step1',
      'profile.help.google.step2',
      'profile.help.google.step3',
    ],
    staffKey: 'profile.help.google.staff',
  },
  secondaryEmail: {
    id: 'secondaryEmail',
    titleKey: 'profile.help.secondaryEmail.title',
    stepKeys: [
      'profile.help.secondaryEmail.step1',
      'profile.help.secondaryEmail.step2',
      'profile.help.secondaryEmail.step3',
    ],
    staffKey: 'profile.help.secondaryEmail.staff',
  },
  totp: {
    id: 'totp',
    titleKey: 'profile.help.totp.title',
    stepKeys: ['profile.help.totp.step1', 'profile.help.totp.step2', 'profile.help.totp.step3'],
    staffKey: 'profile.help.totp.staff',
  },
  colorblind: {
    id: 'colorblind',
    titleKey: 'profile.help.colorblind.title',
    stepKeys: ['profile.help.colorblind.step1'],
  },
  dyslexia: {
    id: 'dyslexia',
    titleKey: 'profile.help.dyslexia.title',
    stepKeys: ['profile.help.dyslexia.step1'],
  },
  trustedDevices: {
    id: 'trustedDevices',
    titleKey: 'profile.help.trustedDevices.title',
    stepKeys: ['profile.help.trustedDevices.step1'],
  },
  whitelistRequest: {
    id: 'whitelistRequest',
    titleKey: 'profile.help.whitelistRequest.title',
    stepKeys: ['profile.help.whitelistRequest.step1', 'profile.help.whitelistRequest.step2'],
  },
  signOut: {
    id: 'signOut',
    titleKey: 'profile.help.signOut.title',
    stepKeys: ['profile.help.signOut.step1', 'profile.help.signOut.step2'],
    staffKey: 'profile.help.signOut.staff',
  },
  sessions: {
    id: 'sessions',
    titleKey: 'profile.help.sessions.title',
    stepKeys: ['profile.help.sessions.step1', 'profile.help.sessions.step2'],
  },
  gitCredentials: {
    id: 'gitCredentials',
    titleKey: 'profile.help.gitCredentials.title',
    stepKeys: ['profile.help.gitCredentials.step1', 'profile.help.gitCredentials.step2'],
  },
};
