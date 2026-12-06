import type { HelpSources } from '../../core/ui/help-hint/help-hint.models';
import type { PROFILE_HELP_TOPICS } from './help-topics';

/** The profile owner approved the help copy, including the expanded explanations. */
const OWNER = 'defined by the module team (Profile), 2026-10-19';

/**
 * Evidence behind the text of each help. Only the spec and the documentation read this file, so
 * nothing here travels in the bundle.
 */
export const PROFILE_HELP_SOURCES: Readonly<Record<keyof typeof PROFILE_HELP_TOPICS, HelpSources>> =
  {
    password: [OWNER],
    google: [OWNER],
    secondaryEmail: [OWNER],
    totp: [OWNER],
    sessions: [OWNER],
    colorblind: [OWNER],
    dyslexia: [
      'profile.appearance.dyslexiaHint in src/assets/i18n/es.json and src/assets/i18n/en.json',
      OWNER,
    ],
    signOut: [OWNER],
    trustedDevices: ['defined by the module team (Users), 2026-10-19'],
    whitelistRequest: [
      'profile.professor.lead and profile.whitelistRequest.sent in src/assets/i18n/es.json',
      'profile.whitelistRequest.errors.institutional in src/assets/i18n/es.json',
    ],
    gitCredentials: [
      'profile.gitCredentials.intro in src/assets/i18n/es.json',
      'approved by user in .orch/context.md',
    ],
  };
