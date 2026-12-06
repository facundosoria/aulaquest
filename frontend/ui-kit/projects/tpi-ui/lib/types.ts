/** Semantic colour of a component, matching the redesign mock's accent tokens. */
export type Tone = 'primary' | 'secondary' | 'gold' | 'success' | 'danger' | 'neutral';
/** @deprecated Colour names used before 0.5.0. Use the `Tone` names instead. */
export type LegacyTone = 'cyan' | 'magenta' | 'green' | 'red';
/**
 * Every tone a consumer may pass: the current `Tone` names plus the legacy ones, which the
 * components map to their current equivalent (`cyan` → `primary`, `magenta` → `secondary`,
 * `green` → `success`, `red` → `danger`). Prefer `Tone` in new code.
 */
export type ArcadeTone = Tone | LegacyTone;
export type ArcadeSize = 'sm' | 'md' | 'lg';
export type ThemeName = 'light' | 'dark';
export type AppearanceName = 'arcade' | 'sober';
/**
 * Accent palette of the arcade appearance. `electric` is the cyan default; `neon`
 * is the magenta alternative. Fabio (`sober`) keeps its own palette and ignores this.
 */
export type PaletteName = 'electric' | 'neon';

/**
 * Closed list of user-selectable widget accent names.
 * Status hues (red, pink, orange, yellow, green) are intentionally excluded so alerts never
 * collide with primary actions.
 */
export type WidgetAccentName = 'blue' | 'indigo' | 'violet' | 'sky' | 'teal';

/** Every supported user-selectable widget accent, with `'blue'` as the default. */
export const WIDGET_ACCENT_NAMES: readonly WidgetAccentName[] = [
  'blue',
  'indigo',
  'violet',
  'sky',
  'teal',
];

/** Categorical course colour roles assigned in enrolment order. */
export type CourseColorName = 'lila' | 'petroleo' | 'rosa' | 'menta' | 'lima' | 'pizarra';

/** Ordered list of the six categorical course colours. */
export const COURSE_COLOR_NAMES: readonly CourseColorName[] = [
  'lila',
  'petroleo',
  'rosa',
  'menta',
  'lima',
  'pizarra',
];

const LEGACY_TONES: Record<LegacyTone, Tone> = {
  cyan: 'primary',
  magenta: 'secondary',
  green: 'success',
  red: 'danger',
};

/** Maps a legacy tone name to the current one; current names pass through. */
export function toTone(value: ArcadeTone): Tone {
  return value in LEGACY_TONES ? LEGACY_TONES[value as LegacyTone] : (value as Tone);
}

/** Same as {@link toTone} for inputs that exclude `neutral`. */
export function toColorTone(value: Exclude<ArcadeTone, 'neutral'>): Exclude<Tone, 'neutral'> {
  return toTone(value) as Exclude<Tone, 'neutral'>;
}
