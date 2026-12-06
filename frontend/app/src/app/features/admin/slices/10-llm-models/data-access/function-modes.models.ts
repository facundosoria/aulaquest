export type FunctionModeValue = 'ORGANIZATION' | 'TEACHER_KEY_ONLY' | 'OFF';
export type GatedFunction = 'tutor' | 'agent' | 'code_agent' | 'moderator';

/** How a function is offered platform-wide: on, only with a teacher's key, or off. */
export interface FunctionMode {
  readonly function: GatedFunction;
  readonly mode: FunctionModeValue;
  readonly updatedAt: string | null;
  readonly updatedBy: string | null;
}

/**
 * The moderator never runs on a person's key, so it has no TEACHER_KEY_ONLY.
 *
 * @param fn the function
 * @returns the modes the ADMIN may pick for it
 */
export function modesFor(fn: GatedFunction): readonly FunctionModeValue[] {
  return fn === 'moderator' ? ['ORGANIZATION', 'OFF'] : ['ORGANIZATION', 'TEACHER_KEY_ONLY', 'OFF'];
}

/**
 * @param key the key of an LLM function card
 * @returns the gated function it maps to, or null when it has no mode
 */
export function gatedFunctionOf(key: string): GatedFunction | null {
  switch (key) {
    case 'TUTOR':
      return 'tutor';
    case 'AGENT':
      return 'agent';
    case 'CODE_AGENT':
      return 'code_agent';
    case 'MODERATOR':
      return 'moderator';
    default:
      return null;
  }
}

/** A list answer: the bare array or llm-service's `{ items }` envelope. */
export type ModeList =
  | readonly FunctionMode[]
  | { readonly items: readonly FunctionMode[] }
  | { readonly functions: readonly FunctionMode[] };

/**
 * @param raw the list answer, if any: the bare array or llm-service's `{ items }` or `{ functions }` envelope
 * @returns the modes it carries, never undefined
 */
export function modeListOf(raw: ModeList | null | undefined): readonly FunctionMode[] {
  if (!raw) {
    return [];
  }
  if (Array.isArray(raw)) {
    return raw as readonly FunctionMode[];
  }
  const envelope = raw as { items?: readonly FunctionMode[]; functions?: readonly FunctionMode[] };
  return envelope.items ?? envelope.functions ?? [];
}
