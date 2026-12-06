/**
 * What a technology can do, read from the catalog entry (never from its id):
 * - `frontend`: executes browser-facing code only (blue).
 * - `backend`: executes server-side code only (red).
 * - `dual`: standalone JavaScript, which the author runs as either function (violet).
 * - `neutral`: a query technology that is neither (SQL).
 * - `persistence`: application persistence next to a Java process (H2); never a language.
 */
export type TechnologyKind = 'frontend' | 'backend' | 'dual' | 'neutral' | 'persistence';

/** Whether creation accepts one (challenge type, frontend) pair of a language right now. */
export interface TechnologyCombination {
  readonly challengeType: string;
  readonly frontendKind: string;
  /** Application persistence of the pair, `none` or `h2`. */
  readonly persistenceKind: string;
  readonly available: boolean;
  /** Free text published by the backend while the pair is not accepted. */
  readonly reason: string | null;
}

/** A selectable entry of the catalog: a language or a framework, with what the backend published. */
export interface TechnologyOption {
  /** Stable catalog id, such as `java` or `sql-query`; the only value sent to the resolver. */
  readonly id: string;
  readonly name: string;
  /** Challenge language code (`JAVA`), null for a framework entry such as Angular. */
  readonly language: string | null;
  /** Framework on top of the language (`angular`); absent or null for a standalone language. */
  readonly framework?: string | null;
  readonly kind: TechnologyKind;
  readonly available: boolean;
  /** Free text published by the backend while the technology is unavailable. */
  readonly reason: string | null;
  /** Per-type availability; empty for a framework and for an unavailable technology. */
  readonly combinations: readonly TechnologyCombination[];
}

export type SelectionStatus = 'RESOLVED' | 'NEEDS_CLARIFICATION' | 'UNSUPPORTED';

/**
 * A web stack the platform offers for the backend of a practical challenge, read from the
 * capability model of the technology catalog. The professor picks at most one; it travels to
 * creation as `stack_id`.
 */
export interface WebStackOption {
  /** Stable stack id; the only value the creation body ever carries. */
  readonly id: string;
  /** Catalog id of the technology the stack backs (`java`); the pick travels only while it is picked. */
  readonly technologyId: string;
  /** Readable name of the stack technology, from the catalog; never the raw catalog id. */
  readonly technology: string;
  /** Framework the stack runs, as the backend names it; null when it publishes none. */
  readonly framework: string | null;
  /** Persistence the stack ships, as the backend names it; null when it has none. */
  readonly persistence: string | null;
  readonly available: boolean;
  /**
   * Code of why the platform does not offer the stack (`STACK_NOT_ENABLED`,
   * `TEMPLATE_PIN_MISSING`, ...); the screen translates it. Null when the backend gave none.
   */
  readonly reasonCode: string | null;
  /**
   * Challenge types (`BUG_FIXING`, `REFACTORING`) the backend says cannot author this stack. Absent
   * when an older backend does not publish it, so the client falls back to its fixed rules.
   */
  readonly unsupportedChallengeTypes?: readonly string[] | null;
}

/** The function a standalone JavaScript challenge executes as. */
export type ExecutionFunction = 'BACKEND' | 'FRONTEND';

export interface SelectionComponent {
  readonly technology: string;
  /** The function the technology executes as; not an actor authorization role. */
  readonly role: string;
  readonly runtime: string;
}

/** Id of the question a standalone JavaScript pick asks; it is answered with `execution_function`. */
export const EXECUTION_FUNCTION_QUESTION = 'execution_function';

export interface SelectionQuestion {
  /** Stable id, also the name of the request field that answers it. */
  readonly id: string;
  readonly technologies: readonly string[];
  readonly options: readonly string[];
  readonly reason: string;
}

/** The backend's authoritative answer for a selection; nothing here is deduced by the client. */
export interface SelectionResolution {
  readonly catalogVersion: number;
  readonly selection: readonly string[];
  readonly status: SelectionStatus;
  readonly language: string | null;
  readonly frontendKind: string | null;
  readonly compositionVersion: number | null;
  readonly executionFunction: ExecutionFunction | null;
  /** Persistence the backend resolved (`H2`), null for none. */
  readonly persistenceKind: string | null;
  readonly components: readonly SelectionComponent[];
  readonly questions: readonly SelectionQuestion[];
  readonly unsupportedReason: string | null;
  readonly message: string | null;
}

/** Body of `POST /technology-catalog/composition`; `technologies` is a set, never an ordered list. */
export interface SelectionRequest {
  readonly technologies: readonly string[];
  readonly challengeType?: string;
  readonly executionFunction?: ExecutionFunction;
  readonly compositionVersion?: number;
  /** Web stack the author chose; the resolver judges the pick with it (`stack_id`). */
  readonly stackId?: string;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isStringArray(value: unknown): value is readonly string[] {
  return Array.isArray(value) && value.every((item: unknown) => typeof item === 'string');
}

function optionalString(value: unknown): string | null {
  return typeof value === 'string' ? value : null;
}

function invalid(detail: string): never {
  throw new Error(`Invalid technology selection: ${detail}`);
}

function isExecutionFunction(value: unknown): value is ExecutionFunction {
  return value === 'BACKEND' || value === 'FRONTEND';
}

/**
 * Reads the capability of a catalog entry from its execution roles. `BOTH` is the catalog's word for
 * "either function"; a query technology has no execution role of its own.
 * @param executionRoles `execution_roles` of the entry
 * @param capabilities `capabilities` of the entry
 * @returns the kind to paint and label
 */
export function technologyKindOf(
  executionRoles: readonly string[],
  capabilities: readonly string[],
): TechnologyKind {
  if (capabilities.includes('PERSISTENCE')) return 'persistence';
  if (executionRoles.includes('BOTH')) return 'dual';
  if (capabilities.includes('SQL_QUERY')) return 'neutral';
  const frontend = executionRoles.includes('FRONTEND');
  const backend = executionRoles.includes('BACKEND');
  if (frontend && backend) return 'dual';
  if (frontend) return 'frontend';
  return backend ? 'backend' : 'neutral';
}

/**
 * Whether a catalog entry is a language a challenge can be written in on its own, as the backend
 * defines it: it has a language and no framework. A framework (Angular) and an application
 * persistence (H2) are not: each needs a host, so it is never the one file a bug hunting or code
 * completion challenge shows.
 * @param option the catalog entry
 * @returns true for a standalone language
 */
export function isStandaloneLanguage(option: TechnologyOption): boolean {
  return option.language !== null && !option.framework && option.kind !== 'persistence';
}

/**
 * Reads the technologies the catalog lists, available or not, in backend order.
 * @param entries the `technologies` array of the camel-cased catalog payload
 * @returns the options; an entry without id or availability rejects the catalog, one without a
 *          display name is labelled by its id
 */
export function parseTechnologyOptions(entries: readonly unknown[]): readonly TechnologyOption[] {
  return entries.map(entry => {
    if (
      !isRecord(entry) ||
      typeof entry['id'] !== 'string' ||
      typeof entry['available'] !== 'boolean'
    ) {
      return invalid('catalog entry without id or availability');
    }
    const roles = isStringArray(entry['executionRoles']) ? entry['executionRoles'] : [];
    const capabilities = isStringArray(entry['capabilities']) ? entry['capabilities'] : [];
    const combinations = Array.isArray(entry['challengeTypes'])
      ? (entry['challengeTypes'] as unknown[])
          .filter(isRecord)
          .map((item): TechnologyCombination => ({
            challengeType: String(item['challengeType']),
            frontendKind: String(item['frontendKind']),
            persistenceKind: optionalString(item['persistenceKind']) ?? 'none',
            available: item['available'] === true,
            reason: optionalString(item['availabilityReason']),
          }))
      : [];
    return {
      id: entry['id'],
      name: typeof entry['displayName'] === 'string' ? entry['displayName'] : entry['id'],
      language: optionalString(entry['language']),
      framework: optionalString(entry['framework']),
      kind: technologyKindOf(roles, capabilities),
      available: entry['available'],
      reason: optionalString(entry['availabilityReason']),
      combinations,
    };
  });
}

/**
 * Why a technology cannot be picked for a challenge type, or null when it can. The answer comes from
 * the published availability: the technology itself first, then the per-type pairs of its language.
 * @param option the catalog entry
 * @param challengeType the type being authored, if one is chosen
 * @returns the backend's reason, an empty string when the backend gave none, or null when selectable
 */
export function disabledReasonOf(
  option: TechnologyOption,
  challengeType: string | undefined,
): string | null {
  if (!option.available) return option.reason ?? '';
  if (!challengeType || option.combinations.length === 0) return null;
  const forType = option.combinations.filter(pair => pair.challengeType === challengeType);
  if (forType.length === 0) return '';
  if (forType.some(pair => pair.available)) return null;
  return forType[0]?.reason ?? '';
}

/**
 * Why a technology cannot be picked at all, whatever the challenge type, or null when it can. The
 * current challenge type never disables a technology and picking one never moves the type: whether
 * the pair works is the resolver's answer, and the author changes whichever of the two is wrong.
 * @param option the catalog entry
 * @returns the backend's reason, an empty string when the backend gave none, or null when selectable
 */
export function unavailableReasonOf(option: TechnologyOption): string | null {
  if (!option.available) return option.reason ?? '';
  if (option.combinations.length === 0 || option.combinations.some(pair => pair.available)) {
    return null;
  }
  return option.combinations[0]?.reason ?? '';
}

/**
 * Challenge types the catalog publishes for a language (`challenge_types` of its entries), whatever
 * their current availability: whether one is accepted for the resolved composition is the
 * resolver's call. Nothing here is decided by the client.
 * @param options the catalog entries
 * @param language the resolved language code
 * @returns the published types, without repetition
 */
export function publishedChallengeTypes(
  options: readonly TechnologyOption[],
  language: string,
): ReadonlySet<string> {
  return new Set(
    options
      .filter(option => option.language === language)
      .flatMap(option => option.combinations.map(pair => pair.challengeType)),
  );
}

/**
 * Reads the camel-cased answer of the resolver. Anything that is not a known status rejects the
 * answer, so a caller never acts on a shape it does not understand.
 * @param value parsed JSON body
 * @returns the resolution
 */
export function parseSelectionResolution(value: unknown): SelectionResolution {
  if (!isRecord(value) || !isStringArray(value['selection'])) return invalid('missing selection');
  const status = value['status'];
  if (status !== 'RESOLVED' && status !== 'NEEDS_CLARIFICATION' && status !== 'UNSUPPORTED') {
    return invalid('unknown status');
  }
  const components = Array.isArray(value['components'])
    ? (value['components'] as unknown[]).filter(isRecord).map((item): SelectionComponent => ({
        technology: String(item['technology']),
        role: String(item['role']),
        runtime: String(item['runtime']),
      }))
    : [];
  const questions = Array.isArray(value['questions'])
    ? (value['questions'] as unknown[]).filter(isRecord).map((item): SelectionQuestion => ({
        id: String(item['id']),
        technologies: isStringArray(item['technologies']) ? item['technologies'] : [],
        options: isStringArray(item['options']) ? item['options'] : [],
        reason: optionalString(item['reason']) ?? '',
      }))
    : [];
  return {
    catalogVersion: typeof value['catalogVersion'] === 'number' ? value['catalogVersion'] : 0,
    selection: value['selection'],
    status,
    language: optionalString(value['language']),
    frontendKind: optionalString(value['frontendKind']),
    compositionVersion:
      typeof value['compositionVersion'] === 'number' ? value['compositionVersion'] : null,
    persistenceKind: optionalString(value['persistenceKind']),
    executionFunction: isExecutionFunction(value['executionFunction'])
      ? value['executionFunction']
      : null,
    components,
    questions,
    unsupportedReason: optionalString(value['unsupportedReason']),
    message: optionalString(value['message']),
  };
}

/**
 * What the backend resolved for a challenge, to send back at creation. The service resolves the
 * technologies again and refuses any language, frontend, version or function that disagrees.
 */
export interface ChallengeComposition {
  readonly technologies: readonly string[];
  readonly compositionVersion: number | null;
  readonly executionFunction: ExecutionFunction | null;
  /** Persistence the backend resolved; sent only when it did. */
  readonly persistenceKind?: string | null;
  /** Web stack chosen for the backend; sent only when the professor chose one. */
  readonly stackId?: string | null;
}

/**
 * The composition the backend resolved, in the shape creation sends it. One builder for every
 * screen that creates a challenge, so the two of them cannot drift apart.
 * @param answer the backend's answer for the current pick
 * @param stackId the web stack the author chose, or null when none
 * @returns the composition; `stack_id` travels only when a stack was chosen
 */
export function toChallengeComposition(
  answer: SelectionResolution,
  stackId: string | null,
): ChallengeComposition {
  return {
    technologies: answer.selection,
    compositionVersion: answer.compositionVersion,
    executionFunction: answer.executionFunction,
    persistenceKind: answer.persistenceKind,
    ...(stackId ? { stackId } : {}),
  };
}

/**
 * Readable name of a technology whose catalog entry is not loaded yet. The screen shows it instead
 * of the raw catalog id (`spring-boot` would read badly next to the catalog names).
 * @param id catalog id, such as `java` or `sql-query`
 * @returns the id with its separators read as spaces, each word capitalized
 */
export function readableTechnologyName(id: string): string {
  const words = id
    .split(/[-_\s]+/)
    .filter(word => word.length > 0)
    .map(word => word.charAt(0).toUpperCase() + word.slice(1).toLowerCase());
  return words.join(' ');
}
