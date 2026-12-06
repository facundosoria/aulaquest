import type { PreviewStatus } from '../shared/ipc';
import { t, tn } from './i18n';

export type StatusTone = 'neutral' | 'busy' | 'ok' | 'fail';

export interface PreviewView {
  readonly tone: StatusTone;
  readonly title: string;
  readonly detail: string;
  /** One or two words for the "Preview" tile. */
  readonly tile: string;
}

/**
 * Pure mapping from the main process preview list to what the screen shows: any error wins and
 * names its component, then any starting; otherwise one entry reads as ready and several count
 * the ready ones. An empty list is "unavailable".
 */
export function aggregatePreviewStatus(status: PreviewStatus): PreviewView {
  const { previews } = status;
  const failed = previews.find((entry) => entry.state === 'error');
  if (failed !== undefined) {
    return {
      tone: 'fail',
      title: t('preview.error.title'),
      detail:
        previews.length === 1
          ? t('preview.error.detail', { message: failed.message ?? '' })
          : t('preview.error.detail.component', {
              component: failed.alias,
              message: failed.message ?? '',
            }),
      tile: t('preview.tile.error'),
    };
  }
  if (previews.some((entry) => entry.state === 'starting')) {
    return {
      tone: 'busy',
      title: t('preview.starting.title'),
      detail: t('preview.starting.detail'),
      tile: t('preview.tile.starting'),
    };
  }
  const first = previews[0];
  if (first === undefined) {
    return {
      tone: 'neutral',
      title: t('preview.unavailable.title'),
      detail: t('preview.unavailable.detail'),
      tile: t('preview.tile.unavailable'),
    };
  }
  const ready = previews.filter((entry) => entry.state === 'ready').length;
  if (ready === 0) {
    return {
      tone: 'neutral',
      title: t('preview.unavailable.title'),
      detail: t('preview.unavailable.detail'),
      tile: t('preview.tile.closed'),
    };
  }
  return {
    tone: 'ok',
    title: t('preview.ready.title'),
    detail: tn('preview.ready.detail.one', 'preview.ready.detail.many', previews.length, { ready }),
    tile:
      previews.length === 1
        ? t('preview.tile.ready')
        : t('preview.tile.readyCount', { ready, total: previews.length }),
  };
}
