// What a course professor says in the 3D world. The default greeting is never stored: a professor
// with no lines of their own has an empty list and the greeting is translated when shown. Older
// versions did store it already translated ("Hello, I am Marta"), so a student reading in another
// language got the line in the language the professor had when saving. Those stored defaults are
// recognised here (exactly, never a line the professor wrote) and shown in the active language.

import type { I18nPort } from '../../../../core/i18n';

/**
 * The bare default greeting as every dictionary (es, en, pt) rendered it, and the one the first
 * version stored (`Hola`). Kept only to recognise lines stored by older versions: what is shown
 * always comes from the dictionary.
 */
// i18n-exempt: pattern that recognises stored legacy text, never displayed
const BARE_GREETING = /^(¡?hola!?|hello!?|olá!?)$/i;

/**
 * The start of the default greeting with the professor's name, in every dictionary. The name must
 * follow it exactly: "Hola, soy Marta y hoy repasamos recursión" is a line the professor wrote.
 */
// i18n-exempt: pattern that recognises stored legacy text, never displayed
const NAMED_GREETING_START = /^(hola, soy|hello, i am|olá, eu sou)\s+/i;

const normalize = (text: string): string => text.trim().replace(/\s+/g, ' ').toLowerCase();

/**
 * Whether a stored line is just the default greeting, in any supported language.
 * @param line the stored line
 * @param professorName the professor's name: the greeting with a name counts only with this one
 */
export function isDefaultProfessorGreeting(line: string, professorName?: string | null): boolean {
  const text = line.trim().replace(/\s+/g, ' ');
  if (BARE_GREETING.test(text)) return true;
  const name = professorName ? normalize(professorName) : '';
  const start = NAMED_GREETING_START.exec(text);
  return name !== '' && start !== null && normalize(text.slice(start[0].length)) === name;
}

/** The default greeting in the active language. */
export function defaultProfessorGreeting(i18n: I18nPort, professorName?: string | null): string {
  const name = professorName?.trim();
  return name
    ? i18n.t('courses.harbor.hud.defaultGreetingWithName', { name })
    : i18n.t('courses.harbor.hud.defaultGreeting');
}

/** The lines the professor wrote, without blanks nor stored default greetings. */
export function customProfessorLines(
  dialogues: readonly string[] | null | undefined,
  professorName?: string | null,
): string[] {
  return (dialogues ?? []).filter(
    d => d.trim() !== '' && !isDefaultProfessorGreeting(d, professorName),
  );
}

/**
 * The lines to show (or edit), with every stored default greeting translated into the active
 * language. Empty input gives just the default greeting.
 */
export function localizedProfessorLines(
  i18n: I18nPort,
  dialogues: readonly string[] | null | undefined,
  professorName?: string | null,
): string[] {
  const lines = (dialogues ?? [])
    .filter(d => d.trim() !== '')
    .map(d =>
      isDefaultProfessorGreeting(d, professorName)
        ? defaultProfessorGreeting(i18n, professorName)
        : d,
    );
  return lines.length > 0 ? [...new Set(lines)] : [defaultProfessorGreeting(i18n, professorName)];
}
