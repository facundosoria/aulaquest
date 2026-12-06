import { MAX_RESPONSE_BODY_BYTES, REQUEST_TIMEOUT_MS, capUtf8 } from './api-request-policy';
import type { ApiPair } from '../shared/api';

export interface ApiHttpInit {
  readonly method: string;
  readonly headers: readonly ApiPair[];
  readonly body: string | null;
  readonly signal?: AbortSignal;
}

/** Una respuesta HTTP ya acotada: el body nunca supera el límite de la política. */
export interface ApiHttpResponse {
  readonly status: number;
  readonly statusText: string;
  readonly headers: readonly ApiPair[];
  readonly body: string;
  readonly truncated: boolean;
}

export type ApiHttp = (url: string, init: ApiHttpInit) => Promise<ApiHttpResponse>;

/**
 * El plazo de la política (15 s) corre siempre: si el caller pasa su propia señal (cancelar, cambio de
 * asociación) se combinan, y lo que ocurra primero corta el request, incluida la lectura del body.
 */
function withTimeout(signal: AbortSignal | undefined): AbortSignal {
  const timeout = AbortSignal.timeout(REQUEST_TIMEOUT_MS);
  return signal === undefined ? timeout : AbortSignal.any([signal, timeout]);
}

/**
 * Adaptador HTTP real del controller. Lee el body de a chunks y corta al llegar al límite (2 MiB),
 * avisando el truncamiento; nunca sigue un redirect a otro origen (`redirect: 'manual'`).
 */
export const httpRequest: ApiHttp = async (url, init) => {
  const requestHeaders: Record<string, string> = {};
  for (const pair of init.headers) requestHeaders[pair.name] = pair.value;
  const response = await fetch(url, {
    method: init.method,
    headers: requestHeaders,
    ...(init.body === null ? {} : { body: init.body }),
    redirect: 'manual',
    signal: withTimeout(init.signal),
  });
  const responseHeaders: ApiPair[] = [];
  response.headers.forEach((value, name) => {
    responseHeaders.push({ name, value });
  });
  const empty = {
    status: response.status,
    statusText: response.statusText,
    headers: responseHeaders,
  };
  if (response.body === null) return { ...empty, body: '', truncated: false };

  const reader = response.body.getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;
  let truncated = false;
  for (;;) {
    const part = await reader.read();
    if (part.done) break;
    const value = part.value;
    const remaining = MAX_RESPONSE_BODY_BYTES - total;
    if (value.byteLength > remaining) {
      if (remaining > 0) chunks.push(value.subarray(0, remaining));
      truncated = true;
      break;
    }
    total += value.byteLength;
    chunks.push(value);
  }
  if (truncated) await reader.cancel().catch(() => undefined);
  const combined = new Uint8Array(chunks.reduce((size, chunk) => size + chunk.byteLength, 0));
  let offset = 0;
  for (const chunk of chunks) {
    combined.set(chunk, offset);
    offset += chunk.byteLength;
  }
  const capped = capUtf8(new TextDecoder().decode(combined), MAX_RESPONSE_BODY_BYTES);
  return { ...empty, body: capped.body, truncated: truncated || capped.truncated };
};
