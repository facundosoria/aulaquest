import { DEV_AUTHORING_CODE } from '@tpi/contracts';
import type { AuthoringFailure, ChallengeAuthoring } from '@tpi/core';
import type { AuthoringView, PublishProgressView, PublishView } from '../shared/ipc';

export interface AuthoringControllerDeps {
  readonly authoring: ChallengeAuthoring;
  /** Si se puede mostrar el botón de dev ("Professor mode"): solo en desarrollo, nunca empaquetado. */
  readonly devEntry: boolean;
}

export interface AuthoringController {
  view(): AuthoringView;
  /** Un deep link `author` válido llegó: canjea el código (AUTH MOCK) y publica el resultado. */
  launch(code: string): Promise<void>;
  /** Un deep link `author` mal formado llegó: se muestra el fallo, no se canjea nada. */
  rejectLink(): void;
  /** Fallback de dev: lo mismo que el deep link, con el código fijo del mock. */
  startDev(): Promise<AuthoringView>;
  end(): AuthoringView;
  /** Sube el contenido al desafío de la sesión (un solo POST), avisando el progreso. */
  publish(input: unknown): Promise<PublishView>;
  onChange(listener: (view: AuthoringView) => void): () => void;
  onPublishProgress(listener: (progress: PublishProgressView) => void): () => void;
}

type State = 'none' | 'launching' | 'active' | { readonly failed: AuthoringFailure };

/**
 * Los casos de uso de la autoría como los necesita el shell de Electron: sin tipos de Electron,
 * completamente testeable. Guarda el estado visible (none / launching / active / failed); el token
 * se queda en el caso de uso del core y nunca llega a una vista; el contexto de Motor del desafío
 * (id, curso, metadata) sí, porque la pantalla lo muestra de solo lectura.
 */
export function createAuthoringController(deps: AuthoringControllerDeps): AuthoringController {
  const { authoring } = deps;
  const listeners = new Set<(view: AuthoringView) => void>();
  const progressListeners = new Set<(progress: PublishProgressView) => void>();
  let state: State = 'none';

  const view = (): AuthoringView => {
    if (state === 'launching') {
      return { kind: 'launching' };
    }
    if (typeof state === 'object') {
      return { kind: 'failed', failure: state.failed };
    }
    const session = authoring.session();
    if (state === 'active' && session !== undefined) {
      return {
        kind: 'active',
        role: session.role,
        expiresAt: session.expiresAt,
        challenge: session.challenge,
      };
    }
    // Una sesión vencida vuelve a "ninguna".
    state = 'none';
    return { kind: 'none', devEntry: deps.devEntry };
  };

  const notify = (): AuthoringView => {
    const current = view();
    for (const listener of [...listeners]) {
      listener(current);
    }
    return current;
  };

  /** Sin sesión vigente el formulario no puede seguir: se vuelve a la pantalla de entrada. */
  const dropIfSessionLost = (failure: AuthoringFailure): void => {
    if (failure.reason === 'session-expired' || failure.reason === 'no-session') {
      state = 'none';
      notify();
    }
  };

  const launch = async (code: string): Promise<void> => {
    state = 'launching';
    notify();
    const result = await authoring.launch(code);
    state = result.ok ? 'active' : { failed: result.error };
    notify();
  };

  return {
    view,
    launch,
    rejectLink() {
      state = { failed: { reason: 'invalid-code' } };
      notify();
    },
    async startDev() {
      if (!deps.devEntry) {
        return view();
      }
      await launch(DEV_AUTHORING_CODE);
      return view();
    },
    end() {
      authoring.end();
      state = 'none';
      return notify();
    },
    async publish(input) {
      const result = await authoring.publish(input, (progress) => {
        for (const listener of [...progressListeners]) {
          listener(progress);
        }
      });
      if (result.ok) {
        const { challengeId, sync, summary } = result.value;
        return {
          ok: true,
          challengeId,
          commitSha: sync.commitSha,
          branch: sync.branch,
          committedAt: sync.committedAt,
          summary,
        };
      }
      dropIfSessionLost(result.error.failure);
      return { ok: false, failure: result.error.failure, step: result.error.step };
    },
    onChange(listener) {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
    onPublishProgress(listener) {
      progressListeners.add(listener);
      return () => {
        progressListeners.delete(listener);
      };
    },
  };
}
