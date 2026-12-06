import type { ApiPair } from '../../shared/api';

/** La autenticación que el alumno elige para un componente; arma el header, no lo guarda. */
export type AuthSpec =
  | { readonly type: 'none' }
  | { readonly type: 'bearer'; readonly token: string }
  | { readonly type: 'basic'; readonly user: string; readonly password: string }
  | { readonly type: 'apikey'; readonly header: string; readonly value: string };

export const NO_AUTH: AuthSpec = { type: 'none' };

const HEADER_NAME = /^[A-Za-z0-9-]{1,64}$/;

/** Base64 de un texto UTF-8, sin depender de Buffer (el renderer corre en el navegador). */
export function base64Utf8(text: string): string {
  let binary = '';
  for (const byte of new TextEncoder().encode(text)) binary += String.fromCharCode(byte);
  return btoa(binary);
}

/** El header que corresponde a la autenticación, o nada si falta el dato (no se manda a medias). */
export function authHeader(auth: AuthSpec): ApiPair | undefined {
  switch (auth.type) {
    case 'bearer':
      return auth.token.trim() === ''
        ? undefined
        : { name: 'Authorization', value: `Bearer ${auth.token.trim()}` };
    case 'basic':
      return auth.user === ''
        ? undefined
        : { name: 'Authorization', value: `Basic ${base64Utf8(`${auth.user}:${auth.password}`)}` };
    case 'apikey':
      return auth.value.trim() === '' || !HEADER_NAME.test(auth.header.trim())
        ? undefined
        : { name: auth.header.trim(), value: auth.value.trim() };
    default:
      return undefined;
  }
}

/** Suma el header de autenticación sin pisar uno que el alumno ya escribió a mano con ese nombre. */
export function withAuth(headers: readonly ApiPair[], auth: AuthSpec): readonly ApiPair[] {
  const header = authHeader(auth);
  if (header === undefined) return headers;
  const taken = headers.some((pair) => pair.name.toLowerCase() === header.name.toLowerCase());
  return taken ? headers : [...headers, header];
}
