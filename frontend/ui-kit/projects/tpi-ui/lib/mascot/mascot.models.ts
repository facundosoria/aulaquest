/**
 * Every mood of a mascot, for a selector or a demo: idle, covering its eyes, happy or startled by
 * an error. `thinking` (waiting for an LLM answer) and `offline` (AI turned off) are the two LLM
 * moods. They are lower case because they are the names of the states the stylesheet draws; a
 * `kind`, in contrast, is a value that other services store.
 */
export const GENERIC_MASCOT_MOODS = [
  'idle',
  'shy',
  'happy',
  'oops',
  'thinking',
  'offline',
] as const;

/** One of the moods in `GENERIC_MASCOT_MOODS`. */
export type GenericMascotMood = (typeof GENERIC_MASCOT_MOODS)[number];

/**
 * Identifier of a mascot drawing. The values are the strings an organization stores when it picks
 * a mascot (upper case, like the enum of the service that keeps it), so a drawing is never renamed
 * once it is published. `generic-mascot` accepts the letter case loosely, but the stored value is
 * always upper case.
 */
export type GenericMascotKind =
  | 'ROBOT'
  | 'DEV'
  | 'BOOK'
  | 'GRAD'
  | 'LAPTOP'
  | 'TERMINAL'
  | 'PENCIL'
  | 'MUG'
  | 'DOCKER'
  | 'DATABASE';

/** A mascot the kit can draw, as a selector lists it. */
export interface GenericMascotOption {
  readonly kind: GenericMascotKind;
  /**
   * Default name, in Spanish, to show in a selector. A consumer that is translated can look the
   * name up by `kind` and use this one only when it has no translation. It is in Spanish on
   * purpose, an exception to the English-only rule for source: it is copy shown to people as it
   * is, like the default texts of the other components of the kit.
   */
  readonly label: string;
}

/**
 * Every mascot `generic-mascot` can draw, in the order a selector should list them. A new drawing
 * is added here and as a `@case` of the component template; nothing else needs to change.
 */
export const GENERIC_MASCOTS: readonly GenericMascotOption[] = [
  { kind: 'ROBOT', label: 'Robot' },
  { kind: 'DEV', label: 'Desarrollador' },
  { kind: 'BOOK', label: 'Libro' },
  { kind: 'GRAD', label: 'Birrete' },
  { kind: 'LAPTOP', label: 'Laptop' },
  { kind: 'TERMINAL', label: 'Terminal' },
  { kind: 'PENCIL', label: 'Lápiz' },
  { kind: 'MUG', label: 'Taza de café' },
  { kind: 'DOCKER', label: 'Docker' },
  { kind: 'DATABASE', label: 'Base de datos' },
];
