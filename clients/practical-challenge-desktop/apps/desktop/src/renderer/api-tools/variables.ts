import type { ApiPair, ApiRequest } from '../../shared/api';

/** Variables de una pestaña API: nombre → valor. `{{nombre}}` se reemplaza al enviar. */
export type Variables = Readonly<Record<string, string>>;

/** Clave del ámbito de las variables que valen para todos los componentes. */
export const GLOBAL_SCOPE = '*';

const NAME = /^[A-Za-z_][A-Za-z0-9_.-]{0,63}$/;
const TOKEN = /\{\{\s*([A-Za-z_][A-Za-z0-9_.-]{0,63})\s*\}\}/g;
const MAX_VARIABLES = 64;
const MAX_VALUE = 4096;

/** Nombres que suelen guardar credenciales: su valor nunca se persiste. */
const SECRET_NAME = /token|secret|pass(?:word|wd)?|key|auth|bearer|cookie|credential|jwt/i;

export const isValidName = (name: string): boolean => NAME.test(name);
export const looksSecret = (name: string): boolean => SECRET_NAME.test(name);

/** Reemplaza `{{nombre}}`; una variable que no existe se deja como está (se ve en la respuesta). */
export function substitute(text: string, variables: Variables): string {
  return text.replace(TOKEN, (whole, name: string) =>
    Object.hasOwn(variables, name) ? (variables[name] ?? whole) : whole,
  );
}

/** Los nombres que usa un texto y no están definidos. */
export function missingVariables(text: string, variables: Variables): string[] {
  const missing = new Set<string>();
  for (const match of text.matchAll(TOKEN)) {
    const name = match[1];
    if (name !== undefined && !Object.hasOwn(variables, name)) missing.add(name);
  }
  return [...missing];
}

/** Líneas `nombre=valor`; las inválidas se descartan y el último valor de un nombre repetido gana. */
export function parseVariableLines(text: string): Record<string, string> {
  const result: Record<string, string> = {};
  for (const line of text.split('\n')) {
    const equals = line.indexOf('=');
    if (equals === -1) continue;
    const name = line.slice(0, equals).trim();
    const value = line.slice(equals + 1).trim();
    if (!isValidName(name) || value.length > MAX_VALUE) continue;
    if (!Object.hasOwn(result, name) && Object.keys(result).length >= MAX_VARIABLES) break;
    result[name] = value;
  }
  return result;
}

export const formatVariableLines = (variables: Variables): string =>
  Object.entries(variables)
    .map(([name, value]) => `${name}=${value}`)
    .join('\n');

/** Lo que se guarda en disco: los nombres sí; el valor sólo si el nombre no huele a credencial. */
export function persistable(variables: Variables): Record<string, string> {
  return Object.fromEntries(
    Object.entries(variables).map(([name, value]) => [name, looksSecret(name) ? '' : value]),
  );
}

/** Variables de un componente sobre las globales: las del componente ganan. */
export const merged = (global: Variables, own: Variables): Variables => ({ ...global, ...own });

const substitutePair = (pair: ApiPair, variables: Variables): ApiPair => ({
  name: pair.name,
  value: substitute(pair.value, variables),
});

/** Aplica las variables a todo lo que el alumno escribe de un request (nunca al nombre de un header). */
export function applyVariables(request: ApiRequest, variables: Variables): ApiRequest {
  return {
    ...request,
    path: substitute(request.path, variables),
    query: request.query.map((pair) => substitutePair(pair, variables)),
    headers: request.headers.map((pair) => substitutePair(pair, variables)),
    body: substitute(request.body, variables),
  };
}
