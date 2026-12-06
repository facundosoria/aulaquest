/** Closed, shell-safe appearance snapshot supplied by the web launch command. */
export interface Appearance {
  readonly theme: 'light' | 'dark';
  readonly view: 'arcade' | 'sober';
  readonly palette: 'electric' | 'neon';
  readonly accent: string | null;
}

export const DEFAULT_APPEARANCE: Appearance = {
  theme: 'dark',
  view: 'sober',
  palette: 'electric',
  accent: null,
};

export const APPEARANCE_PATTERN =
  /^(light|dark):(arcade|sober):(electric|neon):(default|[0-9a-fA-F]{6})$/;

export function isValidAppearance(value: unknown): value is string {
  return (
    typeof value === 'string' &&
    value.length <= 40 &&
    value.trim() === value &&
    APPEARANCE_PATTERN.test(value)
  );
}

export function parseAppearance(value: unknown): Appearance | undefined {
  if (!isValidAppearance(value)) return undefined;
  const match = APPEARANCE_PATTERN.exec(value);
  if (!match) return undefined;
  return {
    theme: match[1] as Appearance['theme'],
    view: match[2] as Appearance['view'],
    palette: match[3] as Appearance['palette'],
    accent: match[4] === 'default' ? null : `#${(match[4] ?? '').toLowerCase()}`,
  };
}
