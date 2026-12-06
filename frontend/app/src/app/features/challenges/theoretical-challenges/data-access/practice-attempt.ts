/**
 * The practice quiz (five questions, shipped to production): the id, the check and the loader.
 *
 * Unlike the test attempts (the development module), it has no development gate: it is a real quiz
 * that anyone can play in production. Its questions and key live in `practice-attempt.data.ts`,
 * which is loaded with `import()` only when the student opens it, so the key does not sit in
 * the main bundle. This file must never import the test attempts.
 */

/** The id of the practice quiz, as the route carries it. */
export const PRACTICE_ATTEMPT_ID = 'practica';

/**
 * Whether the attempt is the practice quiz.
 * @param id the attempt from the route
 * @returns true only for the exact practice id
 */
export const isPracticeAttempt = (id: string): boolean => id === PRACTICE_ATTEMPT_ID;

/** The module with the practice quiz and its key, once it was loaded. */
export type PracticeAttemptData = typeof import('./practice-attempt.data');

let loaded: PracticeAttemptData | null = null;

/**
 * The practice quiz, if it was loaded already.
 * @returns the module, or null when {@link loadPractice} has not finished
 */
export const loadedPractice = (): PracticeAttemptData | null => loaded;

/**
 * Loads the practice quiz, with its answer key.
 * @returns the module, loaded once
 */
export const loadPractice = async (): Promise<PracticeAttemptData> => {
  loaded ??= await import('./practice-attempt.data');
  return loaded;
};
