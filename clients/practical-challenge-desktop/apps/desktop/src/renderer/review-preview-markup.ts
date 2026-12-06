import type { ReviewPreviewTab } from '../shared/review-preview';

const TITLES = {
  es: { title: 'Vista previa del intento', heading: 'Vista previa' },
  en: { title: 'Submission preview', heading: 'Preview' },
  pt: { title: 'Prévia da entrega', heading: 'Prévia' },
} as const;

export type PreviewLocale = keyof typeof TITLES;

/** The window title and heading of the shell, in the locale the review window opened with. */
export function reviewPreviewTitles(locale: PreviewLocale): (typeof TITLES)[PreviewLocale] {
  return TITLES[locale];
}

const escapeHtml = (value: string): string =>
  value.replace(
    /[&<>"']/g,
    (character) =>
      ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[character] ??
      character,
  );

/**
 * The shell of the review preview: a tab bar with the front and one tab per backend, each one an
 * iframe of its own published loopback origin, plus the API tab of the reviewed backend. The API
 * panel is empty here: the renderer mounts the same Postman client the student attempt uses, with
 * the preview preload as its transport.
 */
export function reviewPreviewMarkup(
  tabs: readonly ReviewPreviewTab[],
  locale: PreviewLocale = 'en',
  options: { readonly api?: boolean } = {},
): string {
  const api = options.api === true;
  const buttons =
    tabs
      .map(
        (tab, index) =>
          `<button type="button" role="tab" id="tab-${index}" aria-controls="panel-${index}" aria-selected="${index === 0 ? 'true' : 'false'}" tabindex="${index === 0 ? '0' : '-1'}">${escapeHtml(tab.label)}</button>`,
      )
      .join('') +
    (api
      ? '<button type="button" role="tab" id="tab-api" aria-controls="panel-api" aria-selected="false" tabindex="-1">API</button>'
      : '');
  const panels =
    tabs
      .map(
        (tab, index) =>
          `<section id="panel-${index}" class="review-preview__panel" role="tabpanel" aria-labelledby="tab-${index}" ${index === 0 ? '' : 'hidden'}><iframe title="${escapeHtml(tab.label)}" src="${escapeHtml(tab.origin + tab.path)}" sandbox="allow-scripts allow-same-origin allow-forms"></iframe></section>`,
      )
      .join('') +
    (api
      ? '<section id="panel-api" class="review-preview__panel" role="tabpanel" aria-labelledby="tab-api" hidden><div id="api-panel" class="review-code__api"></div></section>'
      : '');

  return `<header class="review-code__header">
  <div class="review-code__identity"><h1>${TITLES[locale].heading}</h1></div>
  <div class="review-code__tabs" role="tablist" aria-label="Preview targets">${buttons}</div>
</header>
<main class="review-preview__main">${panels}</main>`;
}
