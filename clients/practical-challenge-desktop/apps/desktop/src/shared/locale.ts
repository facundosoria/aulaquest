// The languages of the app. Shared by the renderer (which words the screens), the main process
// (which tells the IDE and the editor window) and the IDE image (which has the same three).

export const LOCALES = ['es', 'en', 'pt'] as const;
export type Locale = (typeof LOCALES)[number];

/** The course is in Spanish: that is what the app speaks until the student picks another language. */
export const DEFAULT_LOCALE: Locale = 'es';

export function isLocale(value: unknown): value is Locale {
  return typeof value === 'string' && (LOCALES as readonly string[]).includes(value);
}

/** The language of the IDE (VS Code) for each language of the app: it names Portuguese `pt-br`. */
export const IDE_LANGUAGE = { es: 'es', en: 'en', pt: 'pt-br' } as const satisfies Record<
  Locale,
  string
>;

export type IdeLanguage = (typeof IDE_LANGUAGE)[Locale];

/** The app language an IDE language stands for; `undefined` for anything else. */
export function localeOfIdeLanguage(language: string | undefined): Locale | undefined {
  return LOCALES.find((locale) => IDE_LANGUAGE[locale] === language);
}
