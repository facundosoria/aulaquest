import type { IdeStatus } from '../shared/ipc';
import { t, type MessageKey } from './i18n';

export type StatusTone = 'neutral' | 'busy' | 'ok' | 'fail';

export interface IdeView {
  readonly tone: StatusTone;
  readonly title: string;
  readonly detail: string;
  /** One or two words for the "Editor" tile. */
  readonly tile: string;
  /** Which controls are usable in this state. */
  readonly actions: {
    readonly open: boolean;
    readonly stop: boolean;
    readonly resume: boolean;
    readonly close: boolean;
  };
  /** Replaces the label of the resume control (default "Reanudar"). */
  readonly resumeLabel?: string;
}

const NONE = { open: false, stop: false, resume: false, close: false };

const STEP_KEYS: Readonly<Record<string, MessageKey>> = {
  image: 'ide.step.image',
  workspace: 'ide.step.workspace',
  container: 'ide.step.container',
  waiting: 'ide.step.waiting',
  resuming: 'ide.step.resuming',
};

/** What broke, in words for the student, and what they can do about it. */
function unhealthyView(
  failing: 'editor' | 'editor-gateway' | 'ide-proxy' | 'git-relay' | undefined,
): IdeView {
  const actions = { ...NONE, open: true, stop: true, close: true };
  const tile = t('ide.tile.unhealthy');
  switch (failing) {
    case 'editor-gateway':
      return {
        tone: 'fail',
        title: t('ide.gateway.title'),
        detail: t('ide.gateway.detail'),
        tile,
        actions,
      };
    case 'ide-proxy':
      return {
        tone: 'fail',
        title: t('ide.proxy.title'),
        detail: t('ide.proxy.detail'),
        tile,
        actions,
      };
    case 'git-relay':
      return {
        tone: 'fail',
        title: t('ide.relay.title'),
        detail: t('ide.relay.detail'),
        tile,
        actions,
      };
    default:
      return {
        tone: 'fail',
        title: t('ide.unhealthy.title'),
        detail: t('ide.unhealthy.detail'),
        tile,
        actions,
      };
  }
}

/** How the student reaches the editor from this screen. */
export type IdeAccess =
  | { readonly kind: 'native' }
  | { readonly kind: 'none' }
  | { readonly kind: 'link'; readonly href: string; readonly label: string };

/**
 * In the desktop app the main process opens the editor window. Served to a browser there is no
 * window: a real link to `/ide/open` (a user gesture, so no popup blocker) takes the student there.
 */
export function describeIdeAccess(status: IdeStatus, web: boolean): IdeAccess {
  if (!web) return { kind: 'native' };
  if (status.state !== 'running') return { kind: 'none' };
  return { kind: 'link', href: '/ide/open', label: t('resolve.openEditor') };
}

/** Pure mapping from the main process status to what the screen shows. */
export function describeIdeStatus(status: IdeStatus, web = false): IdeView {
  switch (status.state) {
    case 'idle':
      return {
        tone: 'neutral',
        title: t('ide.idle.title'),
        detail: t('ide.idle.detail'),
        tile: t('ide.tile.idle'),
        actions: NONE,
      };
    case 'starting': {
      const key = STEP_KEYS[status.step];
      return {
        tone: 'busy',
        title: t('ide.starting.title'),
        detail: key === undefined ? t('prepare.detail.working') : t(key),
        tile: t('ide.tile.starting'),
        actions: NONE,
      };
    }
    case 'running': {
      const view =
        status.health === 'unhealthy'
          ? unhealthyView(status.failing)
          : ({
              tone: 'ok',
              title: t('ide.running.title'),
              detail: web ? t('ide.running.web') : t('ide.running.native'),
              tile: t('ide.tile.running'),
              actions: { ...NONE, open: true, stop: true, close: true },
            } satisfies IdeView);
      // A standing advisory is never hidden by a healthy state: it says why something will not work.
      return status.notice === undefined
        ? view
        : { ...view, detail: `${view.detail} ${status.notice}` };
    }
    case 'degraded':
      return {
        tone: status.phase === 'recovering' ? 'busy' : 'fail',
        title: status.title,
        detail: status.detail,
        tile: status.phase === 'recovering' ? t('ide.tile.recovering') : t('ide.tile.degraded'),
        // Waiting and recovering are the app's job; after the budget the student restarts it.
        actions:
          status.phase === 'failed'
            ? { ...NONE, resume: true, close: true }
            : { ...NONE, close: true },
        ...(status.phase === 'failed' ? { resumeLabel: t('resolve.restart') } : {}),
      };
    case 'stopped':
      return {
        tone: 'neutral',
        title: t('ide.stopped.title'),
        detail: t('ide.stopped.detail'),
        tile: t('ide.tile.stopped'),
        // No Resume here: a stopped editor starts again through "Start servers", which brings the
        // whole composition up. Keeping a dead Resume button only confused the student.
        actions: { ...NONE, close: true },
      };
    case 'closing':
      return {
        tone: 'busy',
        title: t('ide.closing.title'),
        detail: t('ide.closing.detail'),
        tile: t('ide.tile.closing'),
        actions: NONE,
      };
    case 'error':
      return {
        tone: 'fail',
        title: t('ide.error.title'),
        detail: status.message,
        tile: t('ide.tile.error'),
        actions: { ...NONE, close: true },
      };
  }
}
