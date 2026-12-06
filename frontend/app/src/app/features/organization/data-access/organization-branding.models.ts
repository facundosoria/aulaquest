/** Same limit as the Users branding contract. */
export const DISPLAY_NAME_MAX_LENGTH = 160;

/** Same rule as `OrganizationBranding.COLOR_PATTERN` in Users: `#rgb` or `#rrggbb`. */
const PRIMARY_COLOR_PATTERN = /^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$/;

/** Whether `color` is empty (no colour) or a hex the branding contract accepts. */
export function isValidPrimaryColor(color: string | null): boolean {
  return color === null || PRIMARY_COLOR_PATTERN.test(color);
}
