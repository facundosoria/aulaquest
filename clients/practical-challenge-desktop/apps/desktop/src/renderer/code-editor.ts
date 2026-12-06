// Editor de código (Monaco) del starter. Se bundlea LOCAL: no hay CDN ni `fetch` (connect-src
// 'none'). Solo se importan el núcleo, las contribuciones que un editor de Java necesita y el
// resaltado de Java, no `editor.main` entero (trae todos los lenguajes y los servicios de
// TypeScript/CSS/HTML/JSON). El worker del editor va inline y se crea desde un `blob:` (por eso la
// CSP tiene `worker-src blob:`); los estilos que Monaco inyecta en `<style>` son la razón de
// `style-src 'unsafe-inline'` y la tipografía de los íconos, la de `font-src 'self'`.
// First: it decides the language of Monaco's own texts before Monaco's modules read them.
import './monaco-nls';
import * as monaco from 'monaco-editor/editor/editor.api.js';
import 'monaco-editor/editor/browser/coreCommands.js';
import 'monaco-editor/editor/browser/widget/codeEditor/codeEditorWidget.js';
import 'monaco-editor/editor/contrib/bracketMatching/browser/bracketMatching.js';
import 'monaco-editor/editor/contrib/clipboard/browser/clipboard.js';
import 'monaco-editor/editor/contrib/comment/browser/comment.js';
import 'monaco-editor/editor/contrib/contextmenu/browser/contextmenu.js';
import 'monaco-editor/editor/contrib/cursorUndo/browser/cursorUndo.js';
import 'monaco-editor/editor/contrib/find/browser/findController.js';
import 'monaco-editor/editor/contrib/folding/browser/folding.js';
import 'monaco-editor/editor/contrib/indentation/browser/indentation.js';
import 'monaco-editor/editor/contrib/linesOperations/browser/linesOperations.js';
import 'monaco-editor/editor/contrib/multicursor/browser/multicursor.js';
import 'monaco-editor/editor/contrib/smartSelect/browser/smartSelect.js';
import 'monaco-editor/editor/contrib/tokenization/browser/tokenization.js';
import 'monaco-editor/editor/contrib/wordHighlighter/browser/wordHighlighter.js';
import 'monaco-editor/editor/contrib/wordOperations/browser/wordOperations.js';
import 'monaco-editor/editor/common/standaloneStrings.js';
import 'monaco-editor/features/codicon/register.js';
import 'monaco-editor/features/find/register.js';
import 'monaco-editor/languages/definitions/java/register.js';
// SQL se registra del mismo modo, local y solo el resaltado: sin servicios de lenguaje, así sigue sin red.
import 'monaco-editor/languages/definitions/sql/register.js';
import EditorWorker from 'monaco-editor/editor/editor.worker.js?worker&inline';

export interface CodeEditor {
  getValue(): string;
  /** El texto seleccionado, o '' cuando no hay selección (Ejecutar corre la selección o todo). */
  getSelection(): string;
  /** Rango de líneas seleccionado o la línea del cursor, para comentarios de review. */
  getSelectionRange(): { readonly startLine: number; readonly endLine: number } | null;
  /** Lleva una línea al centro del editor, para abrir un comentario existente. */
  revealLine(line: number): void;
  setValue(value: string): void;
  /** Cambia el resaltado para el archivo abierto. */
  setLanguage(language: 'java' | 'sql' | 'plaintext'): void;
  /** Se llama en cada edición del contenido (también cuando se lo reemplaza con `setValue`). */
  onChange(listener: () => void): void;
  setReadOnly(readOnly: boolean): void;
  /** El nombre que leen los lectores de pantalla: cambia con el idioma. */
  setAriaLabel(label: string): void;
  focus(): void;
  /** Marca la posición de un error (línea y columna desde 1), la deja visible y le da el foco al editor. */
  goToError(line: number, column: number, message: string): void;
  /** Quita la marca de error; también se quita sola con la próxima edición. */
  clearError(): void;
}

export interface CodeEditorOptions {
  readonly ariaLabel: string;
  /** Lenguaje del resaltado; sin indicarlo es Java, como hasta ahora. */
  readonly language?: 'java' | 'sql' | 'plaintext';
}

/** Monaco pide un worker por etiqueta de lenguaje: con Java solo hace falta el del editor. */
self.MonacoEnvironment = {
  getWorker: () => new EditorWorker(),
};

const THEME = 'tpi';
const ERROR_OWNER = 'tpi-sql-error';

/** Un token de `styles/tokens.css` (`--surface`, ...) como color, o `fallback` si no está definido. */
function token(name: string, fallback: string): string {
  const value = getComputedStyle(document.documentElement).getPropertyValue(name).trim();
  return value === '' ? fallback : value;
}

/** `#rrggbb` + transparencia (`#rrggbbaa`); cualquier otro formato queda como está. */
function withAlpha(color: string, alpha: string): string {
  return /^#[0-9a-f]{6}$/i.test(color) ? `${color}${alpha}` : color;
}

/**
 * El tema sale de los tokens de `styles/tokens.css`, así el editor es parte de la misma app. La app es siempre
 * oscura; los valores de respaldo son los de la paleta oscura del UI Kit.
 */
function applyTheme(): void {
  const surface = token('--surface', '#1e1f21');
  const accent = token('--accent', '#c47a68');
  monaco.editor.defineTheme(THEME, {
    base: document.documentElement.dataset.theme === 'light' ? 'vs' : 'vs-dark',
    inherit: true,
    rules: [],
    colors: {
      'editor.background': surface,
      'editor.foreground': token('--fg', '#e4e2dc'),
      'editorGutter.background': surface,
      'editorLineNumber.foreground': token('--muted', '#8f918e'),
      'editorLineNumber.activeForeground': token('--fg', '#e4e2dc'),
      'editor.lineHighlightBackground': withAlpha(token('--divider', '#3a3b3e'), '66'),
      'editor.selectionBackground': withAlpha(accent, '40'),
      'editor.inactiveSelectionBackground': withAlpha(accent, '22'),
      'editorCursor.foreground': accent,
      'editorWidget.background': surface,
      'editorWidget.border': token('--divider', '#3a3b3e'),
      focusBorder: accent,
    },
  });
  monaco.editor.setTheme(THEME);
}

document.documentElement.addEventListener('appearancechange', applyTheme);

export function createCodeEditor(container: HTMLElement, options: CodeEditorOptions): CodeEditor {
  applyTheme();

  const editor = monaco.editor.create(container, {
    value: '',
    language: options.language ?? 'java',
    theme: THEME,
    ariaLabel: options.ariaLabel,
    automaticLayout: true,
    minimap: { enabled: false },
    scrollBeyondLastLine: false,
    fontSize: 13,
    fontFamily: "ui-monospace, 'Cascadia Code', Consolas, monospace",
    tabSize: 4,
    insertSpaces: true,
    lineNumbersMinChars: 3,
    padding: { top: 10, bottom: 10 },
    bracketPairColorization: { enabled: true },
    stickyScroll: { enabled: false },
    // Sin servicios de lenguaje: no hay sugerencias ni ayudas que dependan de un servidor.
    quickSuggestions: false,
    suggestOnTriggerCharacters: false,
    wordBasedSuggestions: 'off',
    parameterHints: { enabled: false },
    hover: { enabled: 'off' },
  });

  const clearError = (): void => {
    const model = editor.getModel();
    if (model !== null) monaco.editor.setModelMarkers(model, ERROR_OWNER, []);
  };
  editor.onDidChangeModelContent(clearError);

  return {
    getValue: () => editor.getValue(),
    getSelection: () => {
      const selection = editor.getSelection();
      const model = editor.getModel();
      return selection === null || model === null ? '' : model.getValueInRange(selection);
    },
    getSelectionRange: () => {
      const selection = editor.getSelection();
      if (selection === null) return null;
      const startLine = Math.min(selection.startLineNumber, selection.endLineNumber);
      const endLine = Math.max(selection.startLineNumber, selection.endLineNumber);
      return { startLine, endLine };
    },
    revealLine: (line) => {
      const model = editor.getModel();
      if (model === null) return;
      const target = Math.min(Math.max(line, 1), model.getLineCount());
      editor.revealLineInCenter(target);
      editor.setPosition({ lineNumber: target, column: 1 });
    },
    setValue: (value) => {
      editor.setValue(value);
    },
    setLanguage: (language) => {
      const model = editor.getModel();
      if (model !== null) monaco.editor.setModelLanguage(model, language);
    },
    onChange: (listener) => {
      editor.onDidChangeModelContent(() => {
        listener();
      });
    },
    setReadOnly: (readOnly) => {
      editor.updateOptions({ readOnly });
    },
    setAriaLabel: (label) => {
      editor.updateOptions({ ariaLabel: label });
    },
    focus: () => {
      editor.focus();
    },
    goToError: (line, column, message) => {
      const model = editor.getModel();
      if (model === null) return;
      const lineNumber = Math.min(Math.max(line, 1), model.getLineCount());
      const start = Math.min(Math.max(column, 1), model.getLineMaxColumn(lineNumber));
      monaco.editor.setModelMarkers(model, ERROR_OWNER, [
        {
          severity: monaco.MarkerSeverity.Error,
          message,
          startLineNumber: lineNumber,
          startColumn: start,
          endLineNumber: lineNumber,
          endColumn: model.getLineMaxColumn(lineNumber),
        },
      ]);
      editor.revealLineInCenter(lineNumber);
      editor.setPosition({ lineNumber, column: start });
      editor.focus();
    },
    clearError,
  };
}
