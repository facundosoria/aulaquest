// Notices of the pairing flow that the renderer itself words (the rest of the step is built by
// `cards.ts`). Pure, so every text is unit tested.
import type { LogoutView } from '../shared/ipc';
import type { Notice } from './cards';
import { t } from './i18n';

/**
 * Shown after the student declined the consent (HU-03): nothing was created and how to go on. It
 * says so plainly, because declining is a valid choice and not an error.
 */
export const declinedNotice = (): Notice => ({
  tone: 'info',
  title: t('pair.declined.title'),
  text: t('pair.declined.text'),
});

/**
 * What to tell after a logout (HU-04, SES-010). A logout without network only wipes this computer:
 * the server keeps the session until it expires or a new pairing replaces it, and the student must
 * not be told otherwise.
 */
export function logoutNotice(result: LogoutView): Notice | undefined {
  if (!result.wiped) {
    return { tone: 'warn', title: t('pair.logout.title'), text: t('pair.logout.wipeFailed') };
  }
  if (!result.backendNotified) {
    return { tone: 'warn', title: t('pair.logout.title'), text: t('pair.logout.offline') };
  }
  return undefined;
}

/** A notice the main process sent as a finished sentence (a launch link that was ignored). */
export function mainNotice(text: string): Notice {
  return { tone: 'info', title: t('pair.notice.title'), text };
}
