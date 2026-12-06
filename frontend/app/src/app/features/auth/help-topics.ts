import type { HelpTopic } from '../../core/ui/help-hint/help-hint.models';

/**
 * Help of each concept explained on the auth screens. The texts live in the `auth.help.*`
 * dictionaries. The evidence behind each text is in `help-sources.ts`, which only the spec reads,
 * so it does not travel in the bundle.
 */
export const AUTH_HELP_TOPICS: Readonly<Record<'rememberDevice', HelpTopic>> = {
  rememberDevice: {
    id: 'rememberDevice',
    titleKey: 'auth.help.rememberDevice.title',
    stepKeys: ['auth.help.rememberDevice.step1'],
  },
};
