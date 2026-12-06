import type { AppInfo, OpenWebResult } from '../shared/ipc';
import { t } from './i18n';

/** One line, always visible, when the session secrets are not encrypted (container mode, C5). */
export const storageBannerText = (): string => t('notice.storage');

export function storageBanner(info: AppInfo): string | undefined {
  return info.secretStorage === 'unencrypted-volume' ? storageBannerText() : undefined;
}

export interface WebLinkPanel {
  readonly text: string;
  readonly url: string;
}

export type WeblinkCopyPlan =
  { readonly action: 'copy'; readonly text: string } | { readonly action: 'select-manually' };

/** What the Copy button does with the address shown in the panel; an empty one cannot be copied. */
export function planWeblinkCopy(url: string | null | undefined): WeblinkCopyPlan {
  if (url === null || url === undefined || url.trim() === '') return { action: 'select-manually' };
  return { action: 'copy', text: url };
}

/** The address to show (selectable, with a Copy button) when no browser could be opened. */
export function webLinkPanel(result: OpenWebResult, webMode = false): WebLinkPanel | undefined {
  // In web mode the page already runs in the student's browser, on any operating system.
  const text = webMode ? t('notice.openAddress') : t('notice.openAddressWindows');
  return result.kind === 'copy' ? { text, url: result.url } : undefined;
}
