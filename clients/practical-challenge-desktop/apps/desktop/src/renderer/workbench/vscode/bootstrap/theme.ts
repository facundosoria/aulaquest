/**
 * UI Token extraction for VS Code theme and color options.
 * Derives colors entirely from TPI design tokens (WBK-006).
 */

export interface TokenThemeColors {
  readonly isLight: boolean;
  readonly surface: string;
  readonly accent: string;
  readonly fg: string;
  readonly muted: string;
  readonly divider: string;
}

export interface TextMateTokenRule {
  readonly scope: readonly string[];
  readonly settings: {
    readonly foreground: string;
    readonly fontStyle?: 'bold';
  };
}

export function getToken(name: string, fallback: string): string {
  if (typeof document === 'undefined') {
    return fallback;
  }
  const value = getComputedStyle(document.documentElement).getPropertyValue(name).trim();
  return value === '' ? fallback : value;
}

export function withAlpha(color: string, alpha: string): string {
  return /^#[0-9a-f]{6}$/i.test(color) ? `${color}${alpha}` : color;
}

export function resolveTokenTheme(): TokenThemeColors {
  const isLight =
    typeof document !== 'undefined' && document.documentElement.dataset.theme === 'light';
  const surface = getToken('--surface', '#1e1f21');
  const accent = getToken('--accent', '#c47a68');
  const fg = getToken('--fg', '#e4e2dc');
  const muted = getToken('--muted', '#8f918e');
  const divider = getToken('--divider', '#3a3b3e');

  return {
    isLight,
    surface,
    accent,
    fg,
    muted,
    divider,
  };
}

export function buildWorkbenchColorMap(tokens: TokenThemeColors): Record<string, string> {
  const { surface, accent, fg, muted, divider } = tokens;
  return {
    'editor.background': surface,
    'editor.foreground': fg,
    'editorGutter.background': surface,
    'editorLineNumber.foreground': muted,
    'editorLineNumber.activeForeground': fg,
    'editor.lineHighlightBackground': withAlpha(divider, '66'),
    'editor.selectionBackground': withAlpha(accent, '40'),
    'editor.inactiveSelectionBackground': withAlpha(accent, '22'),
    'editorCursor.foreground': accent,
    'editorWidget.background': surface,
    'editorWidget.border': divider,
    focusBorder: accent,
    'sideBar.background': surface,
    'sideBar.foreground': fg,
    'sideBar.border': divider,
    'activityBar.background': surface,
    'activityBar.foreground': fg,
    'statusBar.background': surface,
    'statusBar.foreground': fg,
    'titleBar.activeBackground': surface,
    'titleBar.activeForeground': fg,
  };
}

/** TextMate scopes for the grammars shipped with the closed assessment workbench. */
export function buildTokenColorRules(tokens: TokenThemeColors): readonly TextMateTokenRule[] {
  return [
    {
      scope: [
        'markup.heading',
        'markup.heading.markdown',
        'entity.name.section.markdown',
        'punctuation.definition.heading.markdown',
      ],
      settings: { foreground: tokens.accent, fontStyle: 'bold' },
    },
    {
      scope: [
        'markup.inline.raw',
        'markup.inline.raw.markdown',
        'markup.fenced_code',
        'markup.fenced_code.block.markdown',
        'comment',
      ],
      settings: { foreground: tokens.muted },
    },
    {
      scope: [
        'keyword.control.java',
        'keyword.control.python',
        'keyword.control.json',
        'keyword.control.xml',
        'keyword.control.yaml',
        'keyword.control.ts',
        'keyword.control.js',
        'keyword.control.css',
      ],
      settings: { foreground: tokens.accent },
    },
    {
      scope: [
        'storage.type.java',
        'entity.name.type.class.java',
        'storage.type.python',
        'support.type.property-name.json',
        'entity.name.tag.xml',
        'entity.other.attribute-name.xml',
        'entity.name.tag.yaml',
        'entity.other.attribute-name.yaml',
        'storage.type.ts',
        'storage.type.js',
        'entity.name.tag.html',
        'entity.other.attribute-name.html',
        'entity.name.tag.css',
        'support.type.property-name.css',
      ],
      settings: { foreground: tokens.fg },
    },
    {
      scope: ['markup.bold', 'markup.bold.markdown', 'markup.italic', 'markup.italic.markdown'],
      settings: { foreground: tokens.fg, fontStyle: 'bold' },
    },
  ];
}
