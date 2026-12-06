// Preview window of reviewer mode: the front and backends of the submission in their own loopback
// iframes, plus the Postman-style API client of the backend. The window has one narrow preload
// (`window.reviewPreview` and `window.reviewPreviewApi`): no review token, no platform session and
// no file tree reach this renderer.
import { mountApiClientView } from './api-client-view';
import { setLocale, type Locale } from './i18n';
import { reviewPreviewMarkup, reviewPreviewTitles } from './review-preview-markup';
import type { EditorShellApiClient } from '../preload/editor-shell';
import type { ReviewPreviewTabs } from '../shared/review-preview';

declare global {
  interface Window {
    readonly reviewPreview: { tabs(): Promise<ReviewPreviewTabs> };
    readonly reviewPreviewApi: EditorShellApiClient;
  }
}

const localeOf = (value: string | null): Locale =>
  value === 'en' || value === 'pt' ? value : 'es';

const locale = localeOf(new URLSearchParams(window.location.search).get('locale'));
setLocale(locale);
document.documentElement.lang = locale;

const titles = reviewPreviewTitles(locale);
document.title = titles.title;

const root = document.getElementById('review-preview-root');
if (root === null) throw new Error('the preview page has no root');
const shell = root;

const PREVIEW_ERRORS = {
  es: 'No se pudo abrir la vista previa.',
  en: 'The preview could not be opened.',
  pt: 'Não foi possível abrir a prévia.',
} as const;

function showError(): void {
  const message = document.createElement('p');
  message.className = 'review-preview__error';
  message.setAttribute('role', 'alert');
  message.textContent = PREVIEW_ERRORS[locale];
  shell.replaceChildren(message);
}

async function start(): Promise<void> {
  const state = await window.reviewPreview.tabs();
  shell.innerHTML = reviewPreviewMarkup(state.tabs, locale, { api: state.api });

  const tabs = [...shell.querySelectorAll<HTMLButtonElement>('[role="tab"]')];
  const panels = [...shell.querySelectorAll<HTMLElement>('[role="tabpanel"]')];
  if (tabs.length !== panels.length) throw new Error('the preview tabs and panels do not match');

  const select = (index: number): void => {
    tabs.forEach((tab, at) => {
      const selected = at === index;
      tab.setAttribute('aria-selected', selected ? 'true' : 'false');
      tab.tabIndex = selected ? 0 : -1;
      const panel = panels[at];
      if (panel !== undefined) panel.hidden = !selected;
    });
    tabs[index]?.focus();
  };

  tabs.forEach((tab, index) => {
    tab.addEventListener('click', () => {
      select(index);
    });
    tab.addEventListener('keydown', (event) => {
      if (event.key !== 'ArrowRight' && event.key !== 'ArrowLeft') return;
      event.preventDefault();
      const next =
        event.key === 'ArrowRight'
          ? (index + 1) % tabs.length
          : (index - 1 + tabs.length) % tabs.length;
      select(next);
    });
  });

  if (state.api) {
    mountApiClientView(document, window.reviewPreviewApi);
  }
}

void start().catch(() => {
  showError();
});
