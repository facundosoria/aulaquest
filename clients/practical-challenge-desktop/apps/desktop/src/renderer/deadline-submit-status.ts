// View model of the automatic submission at the academic deadline (Desktop plan, user-visible flow).
// Pure, so every phase and its words are unit tested. It never invents a success: only a `verified`
// view, which the main process emits after the server receipt, is shown as delivered.
import type { DeadlineSubmissionView } from '../shared/ipc';
import { t } from './i18n';

export type DeadlineTone = 'info' | 'ok' | 'warn' | 'bad';

/** What the lock banner or the editor-shell bar shows. */
export interface DeadlineScreen {
  readonly tone: DeadlineTone;
  /** The heading: the lock notice while the work is sealed, else the outcome in short words. */
  readonly title: string;
  /** The phase in one sentence; never presented as a success before `verified`. */
  readonly detail: string;
  readonly live: 'status' | 'alert';
  readonly busy: boolean;
  /** The server confirmed the receipt: the only state the UI may show as delivered. */
  readonly confirmed: boolean;
}

/** The exact notice shown when the deadline ends editing and the app starts sealing. */
export const deadlineLockNotice = (): string => t('submit.auto.notice');

/** From the deadline on, whatever the outcome: editing, running and the manual submit stay shut. */
export const isDeadlineLocked = (view: DeadlineSubmissionView | undefined): boolean =>
  view?.locked === true;

/** The sealed snapshot is being saved, sent or awaited: stopping the runtime could cut it off. */
export const isDeadlineSealing = (view: DeadlineSubmissionView | undefined): boolean =>
  view !== undefined &&
  (view.phase === 'sealing' || view.phase === 'uploading' || view.phase === 'waiting');

/** How the attempt was frozen, as the receipt reported it. */
function deliveryText(view: DeadlineSubmissionView): string {
  const sha = view.submittedSha;
  switch (view.delivery) {
    case 'snapshot':
      return sha === undefined
        ? t('submit.auto.verified.snapshotNoSha')
        : t('submit.auto.verified.snapshot', { sha: sha.slice(0, 7) });
    case 'fallback':
      return t('submit.auto.verified.fallback');
    case 'no-commit':
      return t('submit.auto.verified.noCommit');
    default:
      // The receipt did not say how the attempt was frozen: do not claim the snapshot arrived.
      return sha === undefined
        ? t('submit.auto.verified.unknown')
        : t('submit.auto.verified.snapshot', { sha: sha.slice(0, 7) });
  }
}

/**
 * What to show for the deadline state. `undefined` while nothing is happening (no deadline, or the
 * timer is merely armed): the ordinary countdown already covers that moment.
 */
export function describeDeadlineSubmission(
  view: DeadlineSubmissionView | undefined,
): DeadlineScreen | undefined {
  if (view === undefined || view.phase === 'idle' || view.phase === 'armed') return undefined;
  switch (view.phase) {
    case 'sealing':
      return {
        tone: 'info',
        title: t('submit.auto.notice'),
        detail: t('submit.auto.sealing.text'),
        live: 'status',
        busy: true,
        confirmed: false,
      };
    case 'uploading':
      return {
        tone: 'info',
        title: t('submit.auto.notice'),
        detail: t('submit.auto.uploading.text'),
        live: 'status',
        busy: true,
        confirmed: false,
      };
    case 'waiting':
      return {
        tone: 'info',
        title: t('submit.auto.notice'),
        detail: t('submit.auto.waiting.text'),
        live: 'status',
        busy: true,
        confirmed: false,
      };
    case 'verified':
      return {
        tone: view.delivery === 'no-commit' ? 'warn' : 'ok',
        title:
          view.delivery === 'no-commit'
            ? t('submit.auto.verified.noCommitTitle')
            : t('submit.auto.verified.title'),
        detail: deliveryText(view),
        live: 'status',
        busy: false,
        confirmed: true,
      };
    case 'failed':
      return {
        tone: 'bad',
        title: t('submit.auto.failed.title'),
        detail: t('submit.auto.failed.text'),
        live: 'alert',
        busy: false,
        confirmed: false,
      };
  }
}

/** What assistive technology hears when the deadline state changes. Empty while nothing happens. */
export function deadlineAnnouncement(view: DeadlineSubmissionView | undefined): string {
  const screen = describeDeadlineSubmission(view);
  if (screen === undefined) return '';
  return `${screen.title} ${screen.detail}`.trim();
}
