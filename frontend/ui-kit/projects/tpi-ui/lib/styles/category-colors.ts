/** One of the theme's eight numeric category tokens. */
export type ThemeCategory = 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8;

/** Whether a value is one of the integer category indices backed by the theme. */
export function isThemeCategory(category: unknown): category is ThemeCategory {
  return (
    typeof category === 'number' && Number.isInteger(category) && category >= 1 && category <= 8
  );
}

/** Returns the CSS variable for a supported category index, or `null` for every other value. */
export function categoryVar(category: unknown): string | null {
  return isThemeCategory(category) ? `var(--category-${category})` : null;
}
