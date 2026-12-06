/**
 * La respuesta de un ejercicio SQL es un archivo del repositorio del alumno (`answer_path`). Este módulo decide
 * cuándo hay cambios sin guardar, qué es "guardar" (commit + push, nunca un push forzado) y qué es "entregar"
 * (guardar, empujar y pedirle a Practical que congele el último commit). No habla con Git ni con la red: recibe
 * esos puertos, así que se prueba entero con dobles.
 */

/** Resultado de llevar el archivo de la respuesta al repositorio remoto. */
export type SqlPushOutcome =
  | { readonly kind: 'saved'; readonly commitSha: string }
  | { readonly kind: 'up-to-date'; readonly commitSha: string }
  /** El remoto avanzó (no fast-forward): no se pisa nada, el alumno elige. Si se pudo leer, trae el texto del remoto. */
  | { readonly kind: 'conflict'; readonly remoteText?: string }
  /** No se pudo confirmar el push (sin red, sesión caída): el commit local sigue ahí. */
  | { readonly kind: 'unreachable' };

/** Cómo salir de un conflicto de push. Ninguna de las dos reescribe la historia del remoto. */
export type SqlConflictChoice = 'keep-mine' | 'take-remote';

/** El árbol de trabajo del repositorio del intento, visto solo a través del archivo de la respuesta. */
export interface SqlAnswerWorkspace {
  /** El texto actual del archivo (el starter si todavía no existe). */
  read(): Promise<string>;
  /** Guarda el borrador en el árbol de trabajo, sin commit. */
  writeDraft(text: string): Promise<void>;
  /** Hace commit del archivo si cambió y empuja sin forzar. */
  commitAndPush(): Promise<SqlPushOutcome>;
  /**
   * Resuelve un conflicto: `keep-mine` integra el remoto conservando el texto del alumno y vuelve a
   * empujar; `take-remote` descarta el borrador y deja el texto del remoto. Devuelve el texto resultante.
   */
  resolveConflict(
    choice: SqlConflictChoice,
  ): Promise<{ readonly text: string; readonly push: SqlPushOutcome }>;
}

/** Lo que Practical contesta al congelar el intento. */
export interface SqlSubmitReceipt {
  readonly submittedSha: string | undefined;
  readonly alreadyFrozen: boolean;
}

export type SqlSaveResult =
  | { readonly kind: 'saved'; readonly commitSha: string }
  | { readonly kind: 'conflict'; readonly remoteText?: string }
  | { readonly kind: 'unreachable' }
  | { readonly kind: 'closed' };

export type SqlSubmitResult =
  | { readonly kind: 'submitted'; readonly commitSha: string; readonly alreadyFrozen: boolean }
  /** Practical congeló un commit distinto del que el alumno guardó: se muestra el que quedó fijado. */
  | {
      readonly kind: 'submitted-other-commit';
      readonly commitSha: string;
      readonly savedSha: string;
    }
  | {
      readonly kind: 'not-saved';
      readonly reason: 'conflict' | 'unreachable' | 'closed';
      readonly remoteText?: string;
    }
  /** El servidor no congeló: la respuesta y los commits siguen intactos y se puede reintentar. */
  | { readonly kind: 'failed' };

export interface SqlAnswerSessionDeps {
  readonly workspace: SqlAnswerWorkspace;
  readonly submitToServer: () => Promise<SqlSubmitReceipt>;
  /** El intento ya no acepta cambios (entregado o vencido): lo decide el que llama con el estado del intento. */
  readonly isClosed: () => boolean;
}

export interface SqlAnswerSession {
  /** Hay texto en el editor que todavía no es un commit empujado. */
  hasUnsavedChanges(): boolean;
  /** El texto con el que arranca el editor. */
  open(): Promise<string>;
  /** El alumno editó: queda guardado en el árbol de trabajo y marcado como sin guardar. */
  edit(text: string): Promise<void>;
  /** Commit + push del texto actual. */
  save(): Promise<SqlSaveResult>;
  /** Guardar, empujar y congelar. */
  submit(): Promise<SqlSubmitResult>;
  /** Salida explícita de un conflicto de push. */
  resolveConflict(
    choice: SqlConflictChoice,
  ): Promise<{ readonly text: string; readonly saved: SqlSaveResult }>;
  /** El último commit empujado que el alumno vio como guardado. */
  lastSavedSha(): string | undefined;
}

export function createSqlAnswerSession(deps: SqlAnswerSessionDeps): SqlAnswerSession {
  let dirty = false;
  let savedSha: string | undefined;
  // Cada edición sube la revisión: un guardado solo limpia "sin guardar" si no hubo ediciones mientras corría.
  let revision = 0;
  let inFlight: { readonly promise: Promise<SqlSaveResult>; readonly at: number } | undefined;

  const toSave = (outcome: SqlPushOutcome): SqlSaveResult => {
    if (outcome.kind === 'conflict') {
      return outcome.remoteText === undefined
        ? { kind: 'conflict' }
        : { kind: 'conflict', remoteText: outcome.remoteText };
    }
    if (outcome.kind === 'unreachable') return { kind: 'unreachable' };
    savedSha = outcome.commitSha;
    return { kind: 'saved', commitSha: outcome.commitSha };
  };

  async function pushNow(at: number): Promise<SqlSaveResult> {
    if (deps.isClosed()) return { kind: 'closed' };
    const outcome = await deps.workspace.commitAndPush();
    const result = toSave(outcome);
    // Lo empujado es el texto de la revisión `at`: si el alumno siguió escribiendo, lo nuevo sigue sin guardar.
    if (result.kind === 'saved' && revision === at) dirty = false;
    return result;
  }

  // Un guardado a la vez: dos clics seguidos comparten el mismo commit + push. Si hubo ediciones después de que
  // empezó, el segundo pedido espera a que termine y hace otra ronda con el texto nuevo.
  function save(): Promise<SqlSaveResult> {
    if (inFlight !== undefined) {
      if (inFlight.at === revision) return inFlight.promise;
      return inFlight.promise.then(() => save());
    }
    const at = revision;
    const promise: Promise<SqlSaveResult> = pushNow(at).finally(() => {
      if (inFlight?.promise === promise) inFlight = undefined;
    });
    inFlight = { promise, at };
    return promise;
  }

  return {
    hasUnsavedChanges: () => dirty,
    lastSavedSha: () => savedSha,

    async open() {
      return deps.workspace.read();
    },

    async edit(text) {
      if (deps.isClosed()) return;
      revision += 1;
      dirty = true;
      await deps.workspace.writeDraft(text);
    },

    save,

    async submit() {
      const saved = await save();
      if (saved.kind === 'conflict' && saved.remoteText !== undefined) {
        return { kind: 'not-saved', reason: 'conflict', remoteText: saved.remoteText };
      }
      if (saved.kind !== 'saved') return { kind: 'not-saved', reason: saved.kind };
      let receipt: SqlSubmitReceipt;
      try {
        receipt = await deps.submitToServer();
      } catch {
        return { kind: 'failed' };
      }
      const frozen = receipt.submittedSha;
      if (frozen === undefined) return { kind: 'failed' };
      return frozen === saved.commitSha
        ? { kind: 'submitted', commitSha: frozen, alreadyFrozen: receipt.alreadyFrozen }
        : { kind: 'submitted-other-commit', commitSha: frozen, savedSha: saved.commitSha };
    },

    async resolveConflict(choice) {
      // Un intento cerrado no acepta cambios: ni integrar lo del remoto, ni reemplazar el borrador por el suyo.
      if (deps.isClosed()) return { text: await deps.workspace.read(), saved: { kind: 'closed' } };
      const at = revision;
      const resolved = await deps.workspace.resolveConflict(choice);
      const saved = toSave(resolved.push);
      if (saved.kind === 'saved' && revision === at) dirty = false;
      return { text: resolved.text, saved };
    },
  };
}
