// Chooses the language of Monaco. It must be the FIRST import of `code-editor.ts`: imports run in
// order, so the Spanish table sets Monaco's message globals, this module keeps or drops them for the
// language the app was opened in, and only then do Monaco's own modules read them.
import 'monaco-editor/nls/lang/es.js';
import { applyMonacoLanguage, monacoLanguageAtLoad } from './monaco-language';

applyMonacoLanguage(monacoLanguageAtLoad, globalThis);
