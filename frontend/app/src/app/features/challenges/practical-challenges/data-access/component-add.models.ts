/** The function a component executes as inside the challenge composition. */
export type ComponentFunction = 'BACKEND' | 'FRONTEND';

/** A technology the author may add as a component, exactly as the capability model publishes it. */
export interface ComponentAddTechnology {
  /** Stable catalog id; the only technology value the dialog ever sends. */
  readonly id: string;
  readonly name: string;
  /** Functions the capability model allows this technology to execute as. */
  readonly functions: readonly ComponentFunction[];
  readonly available: boolean;
  /** Text already prepared for the author while the technology is unavailable. */
  readonly reason: string | null;
}

/** A component already in the composition: ids and roots a new one must not collide with. */
export interface ExistingComponentRef {
  readonly id: string;
  readonly rootPath: string;
  /** Readable name the composition already holds for it; absent when it has none. */
  readonly displayName?: string;
  /**
   * Whether the component runs as an HTTP service (a backend with a stack). Absent when it is not or
   * when the backend did not say, so an older composition read counts none.
   */
  readonly httpService?: boolean;
}

/** HTTP services among the components: the count the composition limit is measured against. */
export function countHttpServices(components: readonly ExistingComponentRef[]): number {
  return components.filter(component => component.httpService === true).length;
}

/** What the author asked for. The owner of the draft decides what files and refs follow from it. */
export interface ComponentAddIntent {
  readonly technologyId: string;
  readonly function: ComponentFunction;
  readonly name: string;
  readonly rootPath: string;
  /**
   * Readable name the student sees for the component (for example "Students API"); absent when
   * the author left it empty, so it is never sent as null or blank.
   */
  readonly displayName?: string;
  /**
   * Web stack the author chose for this component, or absent when none: the stack already names its
   * language and persistence, so it is never sent as a second value.
   */
  readonly stackId?: string;
  /**
   * Whether the scaffold should also copy the example endpoints the template stages. Authoring
   * only: it never enters the composition document, so an unasked request leaves it out.
   */
  readonly includeExamples?: boolean;
}

/**
 * The component an accepted intent adds to the draft, as the next intents must see it before the save:
 * its id and root, the readable name when the author gave one, and, for a backend with a stack, that
 * it is an HTTP service that counts against the composition limit.
 * @param intent the intent the owner of the draft accepted
 * @returns the pending component
 */
export function toPendingComponent(intent: ComponentAddIntent): ExistingComponentRef {
  return {
    id: intent.name,
    rootPath: intent.rootPath,
    ...(intent.displayName ? { displayName: intent.displayName } : {}),
    ...(intent.stackId ? { httpService: true } : {}),
  };
}

export type ComponentAddField = 'technology' | 'function' | 'name' | 'rootPath' | 'displayName';

/** A rejection of the intent, reported by whoever owns the composition. */
export interface ComponentAddDiagnostic {
  readonly code: string;
  readonly field: ComponentAddField | null;
}

const ROOT_BASE: Readonly<Record<ComponentFunction, string>> = {
  BACKEND: 'api',
  FRONTEND: 'web',
};

const NAME_PATTERN = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;
/** Longest readable name of a component. */
export const DISPLAY_NAME_MAX_LENGTH = 60;

// eslint-disable-next-line no-control-regex
const CONTROL_CHARS = /[\u0000-\u001f\u007f-\u009f]/;
const ROOT_SEGMENT = /^[a-z0-9._-]+$/i;

/** Lowercase kebab-case, the shape a component id takes. */
export function toComponentSlug(value: string): string {
  return value
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '');
}

function firstFree(base: string, taken: ReadonlySet<string>): string {
  if (!taken.has(base)) return base;
  let suffix = 2;
  while (taken.has(`${base}-${suffix}`)) suffix += 1;
  return `${base}-${suffix}`;
}

/** An id for a new component that no existing component uses; repeating a pair gets `-2`, `-3`... */
export function suggestComponentName(
  technologyId: string,
  fn: ComponentFunction,
  existing: readonly ExistingComponentRef[],
): string {
  const base = toComponentSlug(`${technologyId}-${fn}`);
  return firstFree(base, new Set(existing.map(component => component.id)));
}

/** A root folder that no existing component occupies or contains. */
export function suggestRootPath(
  fn: ComponentFunction,
  existing: readonly ExistingComponentRef[],
): string {
  const taken = new Set<string>();
  for (const component of existing) {
    const top = normalizeRootPath(component.rootPath).split('/')[0];
    if (top) taken.add(top);
  }
  return firstFree(ROOT_BASE[fn], taken);
}

/** Trims, unifies separators and drops leading and trailing slashes. */
export function normalizeRootPath(value: string): string {
  return value
    .trim()
    .replace(/\\/g, '/')
    .replace(/\/{2,}/g, '/')
    .replace(/^\/+|\/+$/g, '');
}

export function isValidComponentName(value: string): boolean {
  return NAME_PATTERN.test(value);
}

/** A relative path of plain segments: no absolute path, no `.` or `..`. */
export function isValidRootPath(value: string): boolean {
  const path = normalizeRootPath(value);
  return (
    !/^[/\\]/.test(value.trim()) &&
    path.length > 0 &&
    path
      .split('/')
      .every(segment => segment !== '.' && segment !== '..' && ROOT_SEGMENT.test(segment))
  );
}

/** Two roots collide when they are equal or one contains the other. */
export function rootsOverlap(a: string, b: string): boolean {
  const left = normalizeRootPath(a);
  const right = normalizeRootPath(b);
  return left === right || left.startsWith(`${right}/`) || right.startsWith(`${left}/`);
}

/** Trims the readable name; blank answers an empty string, which means "no name". */
export function normalizeDisplayName(value: string): string {
  return value.trim();
}

/** Whether the text contains control characters (tabs, line breaks, escapes...). */
export function hasControlChars(value: string): boolean {
  return CONTROL_CHARS.test(value);
}

/**
 * Validates the optional readable name after trimming it. An empty name is valid (it is simply
 * omitted); a long one or one with control characters is not.
 * @param value text typed by the author
 * @returns the i18n error key suffix, or null when the name is acceptable
 */
export function displayNameError(
  value: string,
): 'displayNameTooLong' | 'displayNameInvalid' | null {
  const name = normalizeDisplayName(value);
  if (hasControlChars(name)) return 'displayNameInvalid';
  return name.length > DISPLAY_NAME_MAX_LENGTH ? 'displayNameTooLong' : null;
}
