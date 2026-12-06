import type { SqlGitAttemptView } from '@tpi/contracts';
import type { SqlAssessmentHttp } from './adapters/sql-assessment-http';
import { SqlAttemptHttpError } from './adapters/sql-http-error';
import type { SqlIpcResult, SqlTrialResult } from '../shared/ipc';
import type { SqlLocalExercise, SqlLocalRunner } from './adapters/sql-local-runner';
import type { ExerciseTarget } from './exercise-target';
import {
  createSqlAnswerSession,
  type SqlAnswerSession,
  type SqlAnswerWorkspace,
  type SqlConflictChoice,
  type SqlSaveResult,
  type SqlSubmitReceipt,
  type SqlSubmitResult,
} from './sql-answer-session';

export interface SqlExerciseControllerDeps {
  /** Qué abrir tras aparear (`exerciseTargetOf` sobre la sesión guardada). */
  readonly target: () => Promise<ExerciseTarget>;
  readonly http: SqlAssessmentHttp;
  /** La prueba en esta máquina, con la imagen local del runner SQL. Sin Docker no hay otra cosa: no hay fallback. */
  readonly local: SqlLocalRunner;
  /** El archivo de la respuesta; `undefined` mientras el workspace de la sesión no está listo. */
  readonly workspace: () => Promise<SqlAnswerWorkspace | undefined>;
  /** La entrega que ya existe (flush, commit, push, firma y POST); `undefined` si no pudo congelar. */
  readonly submit: () => Promise<SqlSubmitReceipt | undefined>;
}

export interface SqlExerciseController {
  target(): Promise<ExerciseTarget>;
  view(): Promise<SqlIpcResult<SqlGitAttemptView>>;
  /** Prueba local (consultas). */
  run(sql: unknown): Promise<SqlIpcResult<SqlTrialResult>>;
  /** La misma prueba en el servidor (Practical a Sandbox). */
  verify(sql: unknown): Promise<SqlIpcResult<SqlTrialResult>>;
  cancel(): Promise<SqlIpcResult<null>>;
  open(): Promise<SqlIpcResult<string>>;
  edit(text: unknown): Promise<SqlIpcResult<null>>;
  save(): Promise<SqlIpcResult<SqlSaveResult>>;
  submit(): Promise<SqlIpcResult<SqlSubmitResult>>;
  resolveConflict(choice: unknown): Promise<SqlIpcResult<{ text: string; saved: SqlSaveResult }>>;
  /** Hay texto en el editor que todavía no es un commit empujado. */
  hasUnsavedChanges(): boolean;
}

const NOT_READY = 503;

function failureOf(error: unknown): SqlIpcResult<never> {
  if (error instanceof SqlAttemptHttpError) {
    return {
      ok: false,
      status: error.status,
      ...(error.retryAfterSeconds === undefined
        ? {}
        : { retryAfterSeconds: error.retryAfterSeconds }),
    };
  }
  // Un fallo del archivo o de Git no es un HTTP: el renderer lo ve como "sin conexión" y el texto sigue ahí.
  return { ok: false, status: 0 };
}

const isChoice = (value: unknown): value is SqlConflictChoice =>
  value === 'keep-mine' || value === 'take-remote';

export function createSqlExerciseController(
  deps: SqlExerciseControllerDeps,
): SqlExerciseController {
  let closed = false;
  let session: SqlAnswerSession | undefined;
  let sessionWorkspace: SqlAnswerWorkspace | undefined;

  // La sesión de la respuesta se arma sobre el workspace de la sesión apenas existe, y se reusa.
  const answer = async (): Promise<SqlAnswerSession | undefined> => {
    const workspace = await deps.workspace();
    if (workspace === undefined) return undefined;
    if (session === undefined || sessionWorkspace !== workspace) {
      sessionWorkspace = workspace;
      session = createSqlAnswerSession({
        workspace,
        isClosed: () => closed,
        submitToServer: async () => {
          const receipt = await deps.submit();
          if (receipt === undefined) throw new Error('not frozen');
          closed = true;
          return receipt;
        },
      });
    }
    return session;
  };

  // Todo parte del intento de la sesión: el renderer no manda un id, así no puede apuntar a otro intento.
  async function attemptId(): Promise<string> {
    const target = await deps.target();
    if (target.kind !== 'sql') throw new SqlAttemptHttpError(403);
    return target.attemptId;
  }

  // El ejercicio visible (esquema y datos que el servidor ya publica) se pide una vez por sesión.
  let visible: SqlLocalExercise | undefined;
  async function visibleExercise(): Promise<SqlLocalExercise> {
    if (visible === undefined) {
      const view = await deps.http.view(await attemptId());
      visible = {
        kind: view.kind,
        schema: view.schema,
        visibleDataset: { id: view.visible_dataset.id, seed: view.visible_dataset.seed },
      };
    }
    return visible;
  }

  async function guarded<T>(action: () => Promise<T>): Promise<SqlIpcResult<T>> {
    try {
      return { ok: true, value: await action() };
    } catch (error) {
      if (error instanceof SqlAttemptHttpError && error.status === 409) closed = true;
      return failureOf(error);
    }
  }

  const withAnswer = <T>(
    action: (current: SqlAnswerSession) => Promise<T>,
  ): Promise<SqlIpcResult<T>> =>
    guarded(async () => {
      const current = await answer();
      if (current === undefined) throw new SqlAttemptHttpError(NOT_READY);
      return action(current);
    });

  return {
    target: () => deps.target(),
    view: () =>
      guarded(async () => {
        const view = await deps.http.view(await attemptId());
        if (view.status !== 'IN_PROGRESS') closed = true;
        return view;
      }),
    run: (sql) =>
      guarded(async () => {
        if (typeof sql !== 'string') throw new SqlAttemptHttpError(400);
        await attemptId();
        const outcome = await deps.local.run(await visibleExercise(), sql);
        if (outcome.kind === 'result') return { source: 'local', run: outcome.run } as const;
        // Sin fallback: si no se puede acá, se dice por qué y el alumno decide verificar en el servidor.
        return {
          source: 'local',
          unavailable: outcome.kind === 'unavailable' ? outcome.reason : 'failed',
          ...(outcome.kind === 'unavailable' && outcome.detail !== undefined
            ? { detail: outcome.detail }
            : {}),
        } as const;
      }),
    verify: (sql) =>
      guarded(async () => {
        if (typeof sql !== 'string') throw new SqlAttemptHttpError(400);
        return { source: 'server', run: await deps.http.run(await attemptId(), sql) } as const;
      }),
    cancel: () =>
      guarded(async () => {
        // Se corta lo local y se pide cancelar lo del servidor; la pantalla espera a que las dos terminen.
        const id = await attemptId();
        await Promise.all([deps.local.cancel(), deps.http.cancel(id)]);
        return null;
      }),
    open: () => withAnswer((current) => current.open()),
    edit: (text) =>
      withAnswer(async (current) => {
        if (typeof text !== 'string') throw new SqlAttemptHttpError(400);
        await current.edit(text);
        return null;
      }),
    save: () => withAnswer((current) => current.save()),
    submit: () => withAnswer((current) => current.submit()),
    resolveConflict: (choice) =>
      withAnswer(async (current) => {
        if (!isChoice(choice)) throw new SqlAttemptHttpError(400);
        return current.resolveConflict(choice);
      }),
    hasUnsavedChanges: () => session?.hasUnsavedChanges() ?? false,
  };
}
