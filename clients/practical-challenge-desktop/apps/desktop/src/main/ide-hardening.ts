/**
 * Hides the Extensions view of the embedded code-server, so the student does not reach the buttons
 * that disable an extension. The TPI extensions are built-in (they cannot be uninstalled), but VS Code
 * still lets any extension be disabled from that view or from the running extensions editor.
 *
 * This is a visual barrier, not the guarantee: a disabled capture extension is detected by the
 * telemetry agent, which stops receiving its heartbeat and records `CAPTURE_INTERRUPTED`.
 *
 * The selectors use code-server's class names, not the localized labels (checked on code-server 4.140
 * / VS Code 1.140): the activity bar entry whose icon is `codicon-extensions-view-icon`, the view
 * container `extensions-viewlet`, the extension details editor and the running extensions editor.
 */
export const IDE_HIDDEN_EXTENSIONS_CSS = [
  '.monaco-workbench .activitybar .action-item:has(.codicon-extensions-view-icon),',
  '.monaco-workbench .composite-bar .action-item:has(.codicon-extensions-view-icon),',
  '.monaco-workbench .extensions-viewlet,',
  '.monaco-workbench .extension-editor,',
  '.monaco-workbench .runtime-extensions-editor {',
  '  display: none !important;',
  '}',
].join('\n');

/** The keyboard input Electron hands to `before-input-event`. */
export interface IdeKeyInput {
  readonly type: string;
  readonly key: string;
  readonly control?: boolean;
  readonly meta?: boolean;
  readonly shift?: boolean;
}

/**
 * Whether a key press is the shortcut that opens the Extensions view (Ctrl+Shift+X, or Cmd+Shift+X on
 * macOS), which the app swallows before code-server sees it.
 */
export function isBlockedIdeShortcut(input: IdeKeyInput): boolean {
  return (
    input.type === 'keyDown' &&
    input.key.toLowerCase() === 'x' &&
    input.shift === true &&
    (input.control === true || input.meta === true)
  );
}
