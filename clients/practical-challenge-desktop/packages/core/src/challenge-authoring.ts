import {
  authoringLaunchRequestSchema,
  err,
  ok,
  publishInputSchema,
  type ChallengeMetadata,
  type Result,
  type TemplateSyncResponse,
} from '@tpi/contracts';
import type { ChallengeApiError, ChallengeAuthoringApiPort } from './ports/challenge-authoring-api';
import {
  buildTemplateFiles,
  summarizeTemplate,
  type TemplateIssue,
  type TemplateSummary,
} from './template-builder';

/**
 * El contexto de Motor del desafío que se autora: llega en el canje, ya creado, y la app no lo edita.
 * `statement` es opcional y precarga la consigna.
 */
export interface ChallengeContext extends Omit<ChallengeMetadata, 'statement'> {
  readonly challengeId: string;
  readonly courseId: string;
  readonly statement?: string;
}

/** Lo que el renderer puede saber de la sesión de autoría: el contexto, nunca el token. */
export interface AuthoringSessionInfo {
  readonly role: 'PROFESSOR';
  readonly expiresAt: string;
  readonly challenge: ChallengeContext;
}

/** Por qué no se pudo lanzar la sesión o publicar el desafío. */
export type AuthoringFailure =
  | { readonly reason: 'no-session' }
  | { readonly reason: 'session-expired' }
  | { readonly reason: 'invalid-input' }
  /** El contenido no alcanza para armar el template (por ejemplo, no hay ningún caso público). */
  | { readonly reason: 'invalid-content'; readonly issues: readonly TemplateIssue[] }
  | { readonly reason: 'invalid-code' }
  | { readonly reason: 'request-too-large'; readonly maxBytes: number }
  | { readonly reason: 'network'; readonly timedOut: boolean }
  | { readonly reason: 'invalid-response' }
  | {
      readonly reason: 'problem';
      readonly status: number;
      readonly slug?: string;
      readonly retryAfterSec?: number;
    };

/** En qué paso de publicar falló algo. */
export type PublishStep = 'validate' | 'publish';

/** Avance de publicar: hay un solo paso, subir el contenido al desafío de la sesión. */
export interface PublishProgress {
  readonly step: 'publishing';
  readonly challengeId: string;
}

export interface PublishSuccess {
  readonly challengeId: string;
  /** El commit que dejó el sync del template. */
  readonly sync: TemplateSyncResponse;
  readonly summary: TemplateSummary;
}

export interface PublishFailure {
  readonly failure: AuthoringFailure;
  readonly step: PublishStep;
}

export interface ChallengeAuthoringDeps {
  readonly api: ChallengeAuthoringApiPort;
  readonly nowMs: () => number;
}

/** Casos de uso de la autoría: lanzar la sesión del profesor y publicar el contenido del desafío. */
export interface ChallengeAuthoring {
  /**
   * AUTH MOCK: canjea el código del deep link por una sesión de autoría y el contexto de Motor del
   * desafío, y los guarda en memoria.
   * TODO: en Etapa 2 esto lo reemplaza el pairing/identidad real de PROFESSOR del back; no hay
   * identidad real todavía.
   */
  launch(code: string): Promise<Result<AuthoringSessionInfo, AuthoringFailure>>;
  /** La sesión vigente, si hay una y no venció. */
  session(): AuthoringSessionInfo | undefined;
  /**
   * Publica el contenido: arma los archivos del template (`buildTemplateFiles`) y los sube al
   * desafío de la sesión con UN solo POST (`template/sync`). El main no confía en el renderer: valida
   * la entrada y arma el template él mismo, y el desafío destino sale de la sesión, no de la entrada.
   *
   * TODO: Etapa 2: el create de metadata lo hace la web/Motor; si el equipo decide que lo haga la
   * app, re-agregar el hand-off (challengeId+courseId) a `POST {base}/challenges`. Si el sync dice
   * que el desafío no existe (`challenge-not-found`), se muestra como error.
   */
  publish(
    input: unknown,
    onProgress?: (progress: PublishProgress) => void,
  ): Promise<Result<PublishSuccess, PublishFailure>>;
  /** Olvida la sesión de autoría. */
  end(): void;
}

function toFailure(error: ChallengeApiError): AuthoringFailure {
  switch (error.kind) {
    case 'problem':
      return {
        reason: 'problem',
        status: error.status,
        ...(error.slug === undefined ? {} : { slug: error.slug }),
        ...(error.retryAfterSec === undefined ? {} : { retryAfterSec: error.retryAfterSec }),
      };
    case 'network':
      return { reason: 'network', timedOut: error.timedOut };
    case 'invalid-response':
      return { reason: 'invalid-response' };
    case 'request-too-large':
      return { reason: 'request-too-large', maxBytes: error.maxBytes };
  }
}

export function createChallengeAuthoring(deps: ChallengeAuthoringDeps): ChallengeAuthoring {
  interface Held {
    readonly token: string;
    readonly expiresAtMs: number;
    readonly info: AuthoringSessionInfo;
  }
  let current: Held | undefined;

  /** La sesión guardada solo cuenta mientras no venció; se conserva para distinguir 'vencida' de 'ninguna'. */
  const live = (): Held | undefined =>
    current !== undefined && current.expiresAtMs > deps.nowMs() ? current : undefined;

  const noSession = (): AuthoringFailure => ({
    reason: current === undefined ? 'no-session' : 'session-expired',
  });

  return {
    async launch(code) {
      const request = authoringLaunchRequestSchema.safeParse({ code });
      if (!request.success) {
        return err({ reason: 'invalid-code' });
      }
      const result = await deps.api.launch(request.data);
      if (!result.ok) {
        return err(toFailure(result.error));
      }
      const { authoringSessionToken, expiresAt, role, challengeId, courseId, metadata } =
        result.value;
      const { statement, ...rest } = metadata;
      const info: AuthoringSessionInfo = {
        role,
        expiresAt,
        challenge: {
          challengeId,
          courseId,
          ...rest,
          ...(statement === undefined ? {} : { statement }),
        },
      };
      current = { token: authoringSessionToken, expiresAtMs: Date.parse(expiresAt), info };
      return live() === undefined ? err({ reason: 'session-expired' }) : ok(info);
    },

    session: () => live()?.info,

    async publish(input, onProgress) {
      const session = live();
      if (session === undefined) {
        return err({ failure: noSession(), step: 'validate' });
      }
      const parsed = publishInputSchema.safeParse(input);
      if (!parsed.success) {
        return err({ failure: { reason: 'invalid-input' }, step: 'validate' });
      }
      const built = buildTemplateFiles(parsed.data.content);
      if (!built.ok) {
        return err({
          failure: { reason: 'invalid-content', issues: built.error },
          step: 'validate',
        });
      }

      // El desafío ya existe (llegó en el canje): solo se sube el contenido.
      const { challengeId } = session.info.challenge;
      onProgress?.({ step: 'publishing', challengeId });
      const synced = await deps.api.syncTemplate({ token: session.token }, challengeId, {
        files: [...built.value],
      });
      if (!synced.ok) {
        return err({ failure: toFailure(synced.error), step: 'publish' });
      }
      return ok({ challengeId, sync: synced.value, summary: summarizeTemplate(built.value) });
    },

    end() {
      current = undefined;
    },
  };
}
