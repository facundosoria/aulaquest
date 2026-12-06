/** The part of Electron's `nativeTheme` that this app writes. */
export interface ThemeSourceHolder {
  themeSource: 'system' | 'light' | 'dark';
}

/**
 * The app is always dark (see docs/ui-theme.md). Native chrome (menus, dialogs, scrollbars) follows
 * `nativeTheme`, so it must not follow the operating system. Call it before any window is created.
 */
export function forceDarkTheme(nativeTheme: ThemeSourceHolder): void {
  nativeTheme.themeSource = 'dark';
}
