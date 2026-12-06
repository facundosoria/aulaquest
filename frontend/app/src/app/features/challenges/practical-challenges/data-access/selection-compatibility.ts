import { ExecutionFunction, TechnologyOption, WebStackOption } from './technology-selection.models';

/**
 * Why a technology cannot be added to the current pick, or null when it can. The rules are the
 * ones the resolver enforces, read from the catalog instead of guessed: a technology that only
 * stands alone joins nothing but the frontends the catalog publishes for it, and a chosen stack
 * names the persistence the project has.
 */
export type TechnologyBlockCode =
  'STANDS_ALONE' | 'STACK_WITHOUT_DATABASE' | 'CHALLENGE_TYPE_UNSUPPORTED';

/** Why a web stack cannot be added to the current pick, or null when it can. */
export type StackBlockCode = 'TECHNOLOGY_REQUIRED' | 'CHALLENGE_TYPE_UNSUPPORTED';

/** What the rules read: the catalog, the pick and the stack already chosen. */
export interface CompatibilityInput {
  readonly options: readonly TechnologyOption[];
  readonly selection: readonly string[];
  /** The stack the author chose, or null when none survived into the pick. */
  readonly chosenStack: WebStackOption | null;
  /**
   * The web stacks the platform publishes, so the database row can tell whether the chosen stack
   * has a twin with the in-process database to switch to. Absent where no stack is offered.
   */
  readonly stacks?: readonly WebStackOption[];
  /**
   * Frontend kinds the catalog publishes for the language that stands alone (C#). C# is a standalone
   * language, but a deployment that pins frontends for it offers them like it does for Java, so this
   * is read instead of assumed.
   */
  readonly standaloneFrontends: ReadonlySet<string>;
  /** Challenge type the screen is authoring, null when it is not chosen yet. */
  readonly challengeType?: string | null;
}

/** Catalog language of the technology that never joins another one (C#). */
export const STANDALONE_LANGUAGE = 'CSHARP';

/** Persistence a stack declares when it carries the in-process H2 the catalog offers. */
const H2_STACK_PERSISTENCE = 'jpa_h2';

/** Persistence a stack declares when it carries the in-process SQLite of ASP.NET Core. */
const SQLITE_STACK_PERSISTENCE = 'efcore_sqlite';

/** Database a stack ships inside itself, so the screen can pin the row that stands for it. */
export type StackDatabase = 'h2' | 'sqlite';

/** Challenge type whose authoring contract does not accept the in-memory Spring stack. */
const REFACTORING_TYPE = 'REFACTORING';

/** Challenge types that cannot author a C# web stack (ASP.NET Core takes no console-scope challenge). */
const CSHARP_UNSUPPORTED_TYPES: ReadonlySet<string> = new Set(['BUG_FIXING', 'REFACTORING']);

/** Technology id of the C# stacks (`aspnet-core`, `aspnet-core-efcore-sqlite`). */
const CSHARP_STACK_TECHNOLOGY = 'csharp';

/** Normalized wire code of a stack persistence, independent of dash/underscore spelling. */
const persistenceCode = (value: string | null | undefined): string =>
  (value ?? '').trim().toLowerCase().replaceAll('-', '_');

/**
 * Whether the challenge type cannot author the stack, whatever the current pick says. The backend
 * publishes the types each stack refuses; when it does not (an older backend) the fixed rules stand
 * in: the in-memory Spring stack is refused by refactoring and the C# stacks by bug fixing and
 * refactoring.
 * @param stack the stack being offered
 * @param challengeType the challenge type being authored
 * @returns true for a stack the type must refuse
 */
export function stackUnsupportedForType(
  stack: WebStackOption,
  challengeType: string | null | undefined,
): boolean {
  const type = (challengeType ?? '').trim().toUpperCase();
  if (!type) return false;
  if (stack.unsupportedChallengeTypes != null) {
    return stack.unsupportedChallengeTypes.some(refused => refused.trim().toUpperCase() === type);
  }
  if (type === REFACTORING_TYPE && persistenceCode(stack.persistence) === H2_STACK_PERSISTENCE) {
    return true;
  }
  return (
    stack.technologyId.trim().toLowerCase() === CSHARP_STACK_TECHNOLOGY &&
    CSHARP_UNSUPPORTED_TYPES.has(type)
  );
}

/**
 * Frontend kind a catalog entry offers, as the deployment names it: the framework it runs or, for a
 * frontend that is a language of its own, its id. It is the same name the hand-off sends as
 * `frontend_kind` and the one the catalog publishes per language.
 * @param option the catalog entry of a frontend
 * @returns the kind, upper-cased (`ANGULAR`, `TYPESCRIPT`)
 */
export function frontendKindOf(option: TechnologyOption): string {
  return (option.framework ?? option.id).toUpperCase();
}

/**
 * The catalog entry of the in-process persistence (H2), when the catalog lists it.
 * @param options the catalog entries
 * @returns the persistence entry, undefined when the catalog publishes none
 */
export function persistenceOption(
  options: readonly TechnologyOption[],
): TechnologyOption | undefined {
  return options.find(option => option.kind === 'persistence');
}

/**
 * The catalog entry of the technology that stands alone (C#), when the catalog lists it.
 * @param options the catalog entries
 * @returns the entry, undefined when the catalog does not publish it
 */
function standaloneOption(options: readonly TechnologyOption[]): TechnologyOption | undefined {
  return options.find(option => option.language === STANDALONE_LANGUAGE);
}

/**
 * The database a stack carries inside itself, as the platform publishes it. The row that stands for
 * that database stays ticked while the stack is chosen: the stack is what brings it.
 * @param stack the stack the author chose, or null when none was
 * @returns `h2` or `sqlite`, null when the stack carries no database of its own
 */
export function stackCarriedDatabase(
  stack: WebStackOption | null | undefined,
): StackDatabase | null {
  const code = persistenceCode(stack?.persistence);
  if (code === H2_STACK_PERSISTENCE) return 'h2';
  return code === SQLITE_STACK_PERSISTENCE ? 'sqlite' : null;
}

/**
 * Ids the pick gains when a stack is chosen: its technology, plus the persistence it carries. The
 * stack already names both, so choosing it is one decision and never a second control.
 * @param stack the stack the author chose
 * @param options the catalog entries
 * @returns the ids to add to the pick, in the order they are added
 */
export function stackImpliedIds(
  stack: WebStackOption,
  options: readonly TechnologyOption[],
): readonly string[] {
  const implied = [stack.technologyId];
  const carried = stackPersistenceId(stack, options);
  if (carried) implied.push(carried);
  return implied;
}

/**
 * Id of the persistence a stack carries inside itself, when it carries the in-process H2. The stack
 * is what the platform builds that database from, so the technology resolver is never asked about
 * it as a technology of its own.
 * @param stack the stack the author chose
 * @param options the catalog entries
 * @returns the catalog id of the persistence, null when the stack carries none
 */
export function stackPersistenceId(
  stack: WebStackOption | null,
  options: readonly TechnologyOption[],
): string | null {
  if (stack?.persistence !== H2_STACK_PERSISTENCE) return null;
  return persistenceOption(options)?.id ?? null;
}

/**
 * The twin of a stack with or without the in-process database: the stack of the same technology
 * (Spring Boot with JPA/H2 for Spring Boot, and the other way round) that the challenge type admits
 * and the platform offers. The database row and the stack select are bound through it.
 * @param stack the stack chosen now
 * @param withDatabase true for the twin that carries the in-process H2, false for the one without
 * @param stacks the stacks the platform publishes
 * @param challengeType the challenge type being authored
 * @returns the twin, null when the platform offers none the type admits
 */
export function databaseTwin(
  stack: WebStackOption,
  withDatabase: boolean,
  stacks: readonly WebStackOption[],
  challengeType: string | null | undefined,
): WebStackOption | null {
  return (
    stacks.find(
      candidate =>
        candidate.id !== stack.id &&
        candidate.available &&
        candidate.technologyId === stack.technologyId &&
        (persistenceCode(candidate.persistence) === H2_STACK_PERSISTENCE) === withDatabase &&
        (withDatabase ||
          !candidate.persistence ||
          persistenceCode(candidate.persistence) === 'none') &&
        !stackUnsupportedForType(candidate, challengeType),
    ) ?? null
  );
}

/**
 * Why the database row cannot be ticked while a stack without the database is chosen: ticking it
 * switches to the stack's twin with the database, so it is blocked only when there is none. The
 * reason says whether the challenge type refuses that twin (refactoring refuses Spring Boot with
 * JPA/H2) or the platform offers none at all.
 * @param chosen the stack chosen now
 * @param input the catalog, the pick, the published stacks and the challenge type
 * @returns the reason code, null when the row can be ticked
 */
function databaseRowBlock(
  chosen: WebStackOption,
  input: CompatibilityInput,
): TechnologyBlockCode | null {
  if (persistenceCode(chosen.persistence) === H2_STACK_PERSISTENCE) return null;
  const stacks = input.stacks ?? [];
  if (databaseTwin(chosen, true, stacks, input.challengeType)) return null;
  const refused = stacks.some(
    candidate =>
      candidate.technologyId === chosen.technologyId &&
      persistenceCode(candidate.persistence) === H2_STACK_PERSISTENCE &&
      stackUnsupportedForType(candidate, input.challengeType),
  );
  return refused ? 'CHALLENGE_TYPE_UNSUPPORTED' : 'STACK_WITHOUT_DATABASE';
}

/**
 * Why a stack cannot be picked with the current selection, or null when it can. A stack whose
 * technology is not picked yet is offered only while the pick is empty. The database is not a
 * reason: the stack and the database row are bound, so choosing a stack without the database
 * unticks it and choosing one with it ticks it.
 * @param stack the stack being offered
 * @param input the catalog, the pick and the stack already chosen
 * @returns the reason code, null when the stack can be picked
 */
export function stackBlockCode(
  stack: WebStackOption,
  input: CompatibilityInput,
): StackBlockCode | null {
  if (stackUnsupportedForType(stack, input.challengeType)) return 'CHALLENGE_TYPE_UNSUPPORTED';
  if (input.chosenStack?.id === stack.id) return null;
  if (input.selection.length === 0) return null;
  if (!input.selection.includes(stack.technologyId)) return 'TECHNOLOGY_REQUIRED';
  return null;
}

/**
 * Why a technology cannot be added to the current pick, or null when it can. A technology that
 * stands alone never joins another one, except the frontend of a deployment that publishes one for
 * it. The persistence row is bound to the chosen stack: ticking it switches to the stack's twin with
 * the database, so it is blocked only while the chosen stack has no such twin the type admits.
 * @param option the catalog entry being offered
 * @param input the catalog, the pick and the stack already chosen
 * @returns the reason code, null when the technology can be picked
 */
export function technologyBlockCode(
  option: TechnologyOption,
  input: CompatibilityInput,
): TechnologyBlockCode | null {
  if (input.selection.includes(option.id)) return null;
  const persistence = persistenceOption(input.options);
  if (option.id === persistence?.id && input.chosenStack != null) {
    return databaseRowBlock(input.chosenStack, input);
  }
  if (option.kind === 'persistence') return null;
  const standalone = standaloneOption(input.options);
  if (!standalone) return null;
  /**
   * Whether a technology can share the pick with the one that stands alone: only a frontend whose
   * kind this deployment publishes for that language. A dual language (JavaScript, TypeScript) is
   * a frontend there too, since beside the standalone backend it can only run as the frontend.
   * Another backend, a query and an unpublished frontend still contradict it.
   */
  const splitsThePick = (id: string): boolean => {
    const other = input.options.find(entry => entry.id === id);
    const canBeFrontend = other?.kind === 'frontend' || other?.kind === 'dual';
    return !(canBeFrontend && input.standaloneFrontends.has(frontendKindOf(other)));
  };
  if (
    input.selection.includes(standalone.id) &&
    option.id !== standalone.id &&
    splitsThePick(option.id)
  ) {
    return 'STANDS_ALONE';
  }
  if (
    option.id === standalone.id &&
    input.selection.some(id => id !== standalone.id && splitsThePick(id))
  ) {
    return 'STANDS_ALONE';
  }
  return null;
}
/**
 * The functions a standalone language cannot take right now, because that half of the composition
 * is already filled by another technology: a backend language already picked leaves only the
 * frontend, and a frontend already picked leaves only the backend. The language the function is
 * being chosen for is left out, so its own halves never block it.
 * @param selection the current pick, the standalone language included
 * @param options the catalog entries
 * @param dualId catalog id of the language the function is being chosen for
 * @returns the functions that would fight the pick, in a stable order
 */
export function blockedFunctions(
  selection: readonly string[],
  options: readonly TechnologyOption[],
  dualId: string,
): readonly ExecutionFunction[] {
  const others = selection.flatMap(id => {
    if (id === dualId) return [];
    const entry = options.find(candidate => candidate.id === id);
    return entry ? [entry] : [];
  });
  const blocked: ExecutionFunction[] = [];
  if (others.some(entry => entry.kind === 'backend')) blocked.push('BACKEND');
  if (others.some(entry => entry.kind === 'frontend')) blocked.push('FRONTEND');
  return blocked;
}
