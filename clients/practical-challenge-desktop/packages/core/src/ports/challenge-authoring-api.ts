import type {
  AuthoringLaunchRequest,
  AuthoringLaunchResponse,
  TemplateSyncRequest,
  TemplateSyncResponse,
} from '@tpi/contracts';

/**
 * Por qué falló una llamada a la API de autoría. Se decide por `slug` (el `type` del problem+json),
 * nunca por el mensaje (CON-600).
 */
export type ChallengeApiError =
  | {
      readonly kind: 'problem';
      readonly status: number;
      /** El `<slug>` de `https://tpi.utn.frc/errors/<slug>`; ausente si el cuerpo no lo traía. */
      readonly slug?: string;
      readonly retryAfterSec?: number;
    }
  | { readonly kind: 'network'; readonly timedOut: boolean }
  /** La respuesta no tiene la forma esperada. */
  | { readonly kind: 'invalid-response' }
  /** El cuerpo del request supera el límite del cliente: no se envía nada. */
  | { readonly kind: 'request-too-large'; readonly maxBytes: number };

export type ChallengeApiResult<T> =
  | { readonly ok: true; readonly value: T }
  | { readonly ok: false; readonly error: ChallengeApiError };

export interface AuthoringCredentials {
  /** Se manda como `X-Authoring-Token`. NO se loguea. */
  readonly token: string;
}

/**
 * Cliente de la API de autoría del profesor. Toda llamada resuelve: los fallos son valores, un
 * adapter nunca rechaza por un problema HTTP o de red.
 *
 * La app no crea el desafío: llega creado, con su contexto de Motor, en el canje del launch.
 */
export interface ChallengeAuthoringApiPort {
  /**
   * AUTH MOCK: canjea el código del deep link por la sesión de autoría y el contexto de Motor del
   * desafío (id, curso y metadata).
   */
  launch(request: AuthoringLaunchRequest): Promise<ChallengeApiResult<AuthoringLaunchResponse>>;
  /** `POST {base}/challenges/{id}/template/sync`: lo único que escribe la app. */
  syncTemplate(
    credentials: AuthoringCredentials,
    challengeId: string,
    request: TemplateSyncRequest,
  ): Promise<ChallengeApiResult<TemplateSyncResponse>>;
}
