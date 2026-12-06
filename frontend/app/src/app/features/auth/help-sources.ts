import type { HelpSources } from '../../core/ui/help-hint/help-hint.models';
import type { AUTH_HELP_TOPICS } from './help-topics';

/** The Users team approved the help copy. */
const OWNER = 'defined by the module team (Users), 2026-10-19';

/**
 * Evidence behind the text of each help. Only the spec and the documentation read this file, so
 * nothing here travels in the bundle.
 */
export const AUTH_HELP_SOURCES: Readonly<Record<keyof typeof AUTH_HELP_TOPICS, HelpSources>> = {
  rememberDevice: [OWNER],
};
