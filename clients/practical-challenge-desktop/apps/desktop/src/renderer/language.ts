// The language of the window: restoring the saved choice, the selector in the header, and the
// fixed texts of the page (the ones that live in `index.html` and are written from the catalog).
// The cards, the drawer tables and the screens that are built from state are drawn again by
// `main.ts` when the language changes.
import {
  LOCALES,
  LOCALE_NAMES,
  getLocale,
  onLocaleChange,
  readSavedLocale,
  saveLocale,
  setLocale,
  t,
  type Locale,
  type LocaleStorage,
} from './i18n';

/** The renderer's own storage, or `undefined` when the browser refuses even to hand it over. */
export function browserLocaleStorage(): LocaleStorage | undefined {
  try {
    return window.localStorage;
  } catch {
    return undefined;
  }
}

/** Makes the saved language the current one. Call it before anything is drawn. */
export function restoreLocale(storage: Pick<LocaleStorage, 'getItem'> | undefined): Locale {
  const saved = readSavedLocale(storage);
  if (saved !== undefined) setLocale(saved);
  return getLocale();
}

function setLabel(id: string, label: string): void {
  document.getElementById(id)?.setAttribute('aria-label', label);
}

function setText(id: string, text: string): void {
  const element = document.getElementById(id);
  if (element !== null) element.textContent = text;
}

/** The note next to the selector: the code editor has no Portuguese and changes language when the app restarts. */
function applyMonacoNote(): void {
  const button = document.getElementById('language-info');
  const tip = document.getElementById('language-info-tip');
  if (button === null || tip === null) return;
  tip.textContent = t('lang.monacoInfo');
  button.setAttribute('aria-label', t('lang.monacoInfo.label'));
}

/**
 * The note is about the code editor, so it is only there while an editor is open: the SQL screen shows it when
 * it draws its editor and hides it when it goes away. Every other screen (the Java IDE included) has no note.
 */
export function showMonacoNote(visible: boolean): void {
  const box = document.getElementById('language-info-box');
  if (box !== null) box.hidden = !visible;
}

/** Writes the fixed texts of the page in the current language. Safe to call as often as needed. */
export function applyStaticTexts(): void {
  document.documentElement.lang = getLocale();
  setLabel('progress-nav', t('app.progress'));
  setLabel('language-controls', t('lang.group'));
  applyMonacoNote();
  setLabel('appearance-controls', t('appearance.group'));
  setLabel('appearance-experience', t('appearance.experience'));
  setText('weblink-copy', t('action.copy'));
  setText('weblink-close', t('storage.closeLink'));
  setText('removal-title', t('removal.title'));
  setText('removal-lead', t('removal.lead'));
  setText('removal-workspaces-title', t('removal.workspaces.title'));
  setText('removal-workspaces-hint', t('removal.workspaces.hint'));
  setText('data-removal-run', t('removal.run'));
  setText('data-removal-back', t('action.back'));
  setText('data-removal-finish', t('removal.finish'));
}

/** Marks the button of the current language and words each one in the language it switches to. */
function syncSelector(buttons: readonly HTMLButtonElement[]): void {
  for (const button of buttons) {
    const locale = button.dataset['locale'] as Locale;
    const { short, name } = LOCALE_NAMES[locale];
    button.textContent = short;
    button.setAttribute('aria-pressed', String(locale === getLocale()));
    const label = t('lang.switch', { language: name });
    button.setAttribute('aria-label', label);
    button.title = label;
  }
}

/**
 * Wires the selector of the header. A press changes the language, saves it and tells `onChange`
 * (after the page's own texts are already in the new language). Returns the function that stops it.
 */
export function initLanguageSelector(
  storage: Pick<LocaleStorage, 'setItem'> | undefined,
  onChange: (locale: Locale) => void,
): () => void {
  const buttons = LOCALES.map((locale) => document.getElementById(`language-${locale}`)).filter(
    (button): button is HTMLButtonElement => button instanceof HTMLButtonElement,
  );
  for (const button of buttons) {
    button.addEventListener('click', () => {
      setLocale(button.dataset['locale'] as Locale);
    });
  }
  // The note closes with Escape, so it never traps the focus or covers the screen.
  const info = document.getElementById('language-info');
  info?.addEventListener('keydown', (event) => {
    if (event.key === 'Escape') info.blur();
  });
  applyStaticTexts();
  syncSelector(buttons);
  return onLocaleChange((locale) => {
    saveLocale(storage, locale);
    applyStaticTexts();
    syncSelector(buttons);
    onChange(locale);
  });
}
