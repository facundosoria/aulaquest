import { Signal, computed, inject } from '@angular/core';

import { Observable, tap, throwError } from 'rxjs';

import { inlineErrors } from '../../data-access/challenge-error-message';
import { ChallengesService } from '../../data-access/challenges.service';
import {
  Challenge,
  ChallengeCatalog,
  ChallengeOpening,
  ChallengeVersion,
  UpdateChallengeRequest,
} from '../../types/challenge-response';
import { ChallengeGradingMode, resolveChallengeSettings } from '../../types/challenge-settings';

/** Raised when the definition cannot be sent because a read it needs failed or is still running. */
export class ChallengeDefinitionUnavailableError extends Error {
  constructor() {
    super('The challenge definition is not loaded: it cannot be saved yet.');
    this.name = 'ChallengeDefinitionUnavailableError';
  }
}

/** Reads the name of a challenge from the engine and saves a new one. */
export interface ChallengeTitleEditor {
  /** Name of the latest version, once the engine answered; undefined until then. */
  readonly title: Signal<string | undefined>;
  /**
   * Saves a new name. The engine replaces the whole definition, so the rest of it travels as the
   * latest version has it, with the opening date it holds.
   * @param title the new name
   * @returns the updated challenge
   */
  rename(title: string): Observable<Challenge>;
}

/**
 * Reads the grading mode of a challenge and writes a new one, the way the engine takes a whole
 * definition back rather than a single field.
 */
export interface ChallengeGradingModeEditor {
  /**
   * Grading mode of the latest version; undefined until the engine answers, so a caller never reads
   * a default back as the mode the challenge was saved with.
   */
  readonly gradingMode: Signal<ChallengeGradingMode | undefined>;
  /**
   * Saves the grading mode. The engine replaces the whole definition, so the rest of it travels as
   * the latest version has it, with the opening date it holds.
   * @param gradingMode the new mode
   * @returns the updated challenge
   */
  setGradingMode(gradingMode: ChallengeGradingMode): Observable<Challenge>;
}

/** What a whole-definition edit is built from, once every read it needs has answered. */
interface DefinitionRead {
  readonly id: string;
  readonly identity: ChallengeCatalog;
  readonly version: ChallengeVersion;
  readonly opening: ChallengeOpening | undefined;
}

/** The reads a whole-definition edit sends back, and the writes built on them. */
interface DefinitionWrites {
  readonly latest: Signal<ChallengeVersion | undefined>;
  readonly write: (overrides: Partial<UpdateChallengeRequest>) => Observable<Challenge>;
}

/**
 * The reads a whole-definition edit is built from: `GET /challenges/{id}` answers only identity and
 * lifecycle, so the values come from the version history and the opening date.
 * Call it in an injection context.
 * @param idFn the challenge id; undefined reads nothing
 * @returns the latest version, and the way to send the definition back
 */
function injectDefinitionReads(idFn: () => string | undefined): DefinitionWrites {
  const service = inject(ChallengesService);
  const catalog = service.getChallengeResource(idFn);
  const versions = service.getChallengeVersionsResource(idFn, inlineErrors());
  const opening = service.getChallengeOpeningResource(idFn);

  const latest = computed<ChallengeVersion | undefined>(() =>
    versions.hasValue() && !versions.error() ? versions.value()?.[0] : undefined,
  );

  /** The values to send back, or null while a read they need is still running or has failed. */
  const read = (): DefinitionRead | null => {
    const id = idFn();
    const version = latest();
    if (!id || !version || opening.isLoading() || opening.error() || catalog.isLoading()) {
      return null;
    }
    const identity = catalog.hasValue() && !catalog.error() ? catalog.value() : undefined;
    return identity ? { id, identity, version, opening: opening.value() } : null;
  };

  /** Sends the definition back with `overrides` applied over what the latest version holds. */
  const write = (overrides: Partial<UpdateChallengeRequest>): Observable<Challenge> => {
    const current = read();
    if (!current) return throwError(() => new ChallengeDefinitionUnavailableError());
    const payload: UpdateChallengeRequest = {
      title: current.version.title,
      description: current.version.description ?? '',
      difficulty: current.version.difficulty,
      retries: current.version.retries,
      approvalThreshold: current.version.approvalThreshold,
      dueDate: current.version.dueDate ?? null,
      opensAt: current.opening?.opensAt ?? null,
      settings: resolveChallengeSettings(current.version.settings),
      baseVersion: current.identity.currentVersion ?? current.version.versionNumber,
      ...overrides,
    };
    return service.updateChallenge(current.id, payload, { context: inlineErrors() }).pipe(
      tap(() => {
        versions.reload();
        catalog.reload();
      }),
    );
  };

  return { latest, write };
}

/**
 * Edits the name of a challenge from a screen that does not edit the rest of its definition, such
 * as the SQL setup. Call it in an injection context.
 * @param idFn the challenge id; undefined reads nothing
 * @returns the name and the way to change it
 */
export function injectChallengeTitleEditor(idFn: () => string | undefined): ChallengeTitleEditor {
  const { latest, write } = injectDefinitionReads(idFn);
  return {
    title: computed(() => latest()?.title),
    rename: (title: string) => write({ title }),
  };
}

/**
 * Reads and writes the grading mode from a screen that does not edit the rest of the definition,
 * such as the grading plan, which needs the automatic one for an active plan to be published.
 * Call it in an injection context.
 * @param idFn the challenge id; undefined reads nothing
 * @returns the mode and the way to change it
 */
export function injectChallengeGradingModeEditor(
  idFn: () => string | undefined,
): ChallengeGradingModeEditor {
  const { latest, write } = injectDefinitionReads(idFn);
  return {
    gradingMode: computed(() => {
      const version = latest();
      return version ? resolveChallengeSettings(version.settings).gradingMode : undefined;
    }),
    setGradingMode: (gradingMode: ChallengeGradingMode) =>
      write({
        settings: { ...resolveChallengeSettings(latest()?.settings), gradingMode },
      }),
  };
}
