/**
 * Name of each team (Tema) of the platform as the Backoffice screens show it, keyed by its code
 * (`sourceTeam`). One map for every screen (the data monitor, the report builder, the home), so a
 * team is never named two ways. Internal codes (T03, Motor de desafíos) never reach the screen.
 */
export const TEAM_NAMES: Readonly<Partial<Record<string, string>>> = {
  T01: 'Usuarios',
  T02: 'Cursos',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  T03: 'Desafíos',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  T05: 'Prácticos',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  T07: 'Evaluación con IA',
  T08: 'Banco',
  T10: 'Roadmap',
  T12: 'Backoffice',
};

/** Turns a dictionary key into the text of the active language (`I18nPort.t` fits). */
export type NameTranslator = (key: string) => string;

/**
 * Name of a team, or undefined for a code with no name yet. Only the map's own entries count, so a
 * code named like a prototype member (`toString`) has none.
 *
 * @param code `sourceTeam` code as the backend sends it.
 * @param translate dictionary lookup of the active language; without it, or when the dictionary
 * has no entry (the lookup echoes the key back), the Spanish name is used.
 */
export function knownTeamName(code: string, translate?: NameTranslator): string | undefined {
  if (!Object.hasOwn(TEAM_NAMES, code)) return undefined;
  const key = `admin.teamNames.${code}`;
  const translated = translate?.(key);
  return translated && translated !== key ? translated : TEAM_NAMES[code];
}

/** Name of a team, or its code as the backend sent it when it has no name yet. */
export function teamName(code: string, translate?: NameTranslator): string {
  return knownTeamName(code, translate) ?? code;
}
