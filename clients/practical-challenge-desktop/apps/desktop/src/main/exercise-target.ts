import type { ExchangeResponse } from '@tpi/contracts';

/**
 * Qué se abre después de aparear: el flujo de workspace de siempre o la pantalla SQL. El tipo lo dice el
 * servidor (`exercise_kind`); una sesión guardada antes de que existiera el campo es un workspace.
 */
export type ExerciseTarget =
  | { readonly kind: 'workspace' }
  | { readonly kind: 'sql'; readonly attemptId: string; readonly answerPath: string }
  /** Es SQL pero falta lo que hace falta para abrirlo: no se abre nada, ni se lo trata como workspace. */
  | { readonly kind: 'unavailable'; readonly reason: 'missing-attempt-id' | 'missing-answer-path' };

export function exerciseTargetOf(
  session: Pick<ExchangeResponse, 'exerciseKind' | 'answerPath' | 'attemptId'> | undefined,
): ExerciseTarget {
  if (session === undefined || (session.exerciseKind as string | undefined) !== 'SQL') {
    return { kind: 'workspace' };
  }
  if (session.attemptId === undefined) return { kind: 'unavailable', reason: 'missing-attempt-id' };
  if (session.answerPath === undefined)
    return { kind: 'unavailable', reason: 'missing-answer-path' };
  return { kind: 'sql', attemptId: session.attemptId, answerPath: session.answerPath };
}

/** Qué muestra la ventana del editor: code-server siempre, salvo que la sesión sea SQL. */
export type EditorWindowMode = 'code-server' | 'sql';

/**
 * La única condición que cambia la cara del editor es una sesión SQL que se puede abrir (`exerciseKind === 'SQL'`
 * con intento y `answer_path`), la misma que decide `exerciseTargetOf`. Una sesión SQL a la que le falta algo
 * no abre la vista SQL: la ventana queda con code-server en vez de un área vacía.
 */
export function editorWindowModeOf(
  session: Pick<ExchangeResponse, 'exerciseKind' | 'answerPath' | 'attemptId'> | undefined,
): EditorWindowMode {
  return exerciseTargetOf(session).kind === 'sql' ? 'sql' : 'code-server';
}
