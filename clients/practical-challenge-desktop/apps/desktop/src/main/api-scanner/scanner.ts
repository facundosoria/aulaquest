import { extractCSharpRoutes, type ParsedCSharp } from './csharp-extractor';
import type { GrammarLoader, SourceLanguage } from './grammar';
import { extractJavaRoutes } from './java-extractor';
import type { ScanResult, ScannedRoute, SkippedFile, SourceFile } from './route-types';

export interface RouteScanner {
  scan(files: readonly SourceFile[]): Promise<ScanResult>;
}

export interface ScanLimits {
  readonly maxFiles: number;
  readonly maxFileBytes: number;
  readonly maxTotalBytes: number;
  /** Tiempo total del escaneo; al agotarse, los archivos que faltan quedan registrados. */
  readonly budgetMs: number;
}

export const DEFAULT_SCAN_LIMITS: ScanLimits = {
  maxFiles: 400,
  maxFileBytes: 256 * 1024,
  maxTotalBytes: 4 * 1024 * 1024,
  budgetMs: 5_000,
};

/** Carpetas que nunca son el backend del alumno: pruebas, salidas de build y el front. */
const IGNORED_SEGMENTS: ReadonlySet<string> = new Set([
  'test',
  'tests',
  'visible',
  'bin',
  'obj',
  'target',
  'node_modules',
  'frontend',
  '.git',
]);

const LANGUAGE_OF_EXTENSION: Readonly<Record<string, SourceLanguage | undefined>> = {
  '.java': 'java',
  '.cs': 'csharp',
};

function languageOf(path: string): SourceLanguage | undefined {
  const dot = path.lastIndexOf('.');
  return dot === -1 ? undefined : LANGUAGE_OF_EXTENSION[path.slice(dot).toLowerCase()];
}

export function isScannable(path: string): boolean {
  const segments = path.split('/').slice(0, -1);
  return (
    languageOf(path) !== undefined &&
    !segments.some((segment) => IGNORED_SEGMENTS.has(segment.toLowerCase()))
  );
}

function byPlace(a: ScannedRoute, b: ScannedRoute): number {
  return a.file === b.file ? a.line - b.line : a.file.localeCompare(b.file);
}

/**
 * Escáner de código fuente para Java y C#: tree-sitter parsea cada archivo y los extractores leen el
 * árbol (nunca el texto con expresiones regulares). Puro respecto del disco: recibe los archivos.
 * Un archivo que no parsea se saltea y queda registrado; hay límites de cantidad, tamaño y tiempo.
 */
export function createRouteScanner(
  grammar: GrammarLoader,
  limits: ScanLimits = DEFAULT_SCAN_LIMITS,
  clock: () => number = () => Date.now(),
): RouteScanner {
  return {
    async scan(files) {
      const started = clock();
      const skipped: SkippedFile[] = [];
      const java: SourceFile[] = [];
      const csharp: SourceFile[] = [];
      let total = 0;
      const candidates = files
        .filter((file) => isScannable(file.path))
        .sort((a, b) => a.path.localeCompare(b.path));
      for (const file of candidates) {
        const size = Buffer.byteLength(file.content);
        if (size > limits.maxFileBytes) {
          skipped.push({ file: file.path, reason: 'too-large' });
        } else if (
          java.length + csharp.length >= limits.maxFiles ||
          total + size > limits.maxTotalBytes
        ) {
          skipped.push({ file: file.path, reason: 'limit' });
        } else {
          total += size;
          (languageOf(file.path) === 'java' ? java : csharp).push(file);
        }
      }
      const routes: ScannedRoute[] = [];
      const parsedCSharp: ParsedCSharp[] = [];
      const trees: { delete(): void }[] = [];
      try {
        for (const [language, group] of [
          ['java', java],
          ['csharp', csharp],
        ] as const) {
          for (const file of group) {
            if (clock() - started > limits.budgetMs) {
              skipped.push({ file: file.path, reason: 'limit' });
              continue;
            }
            const tree = await grammar.parse(language, file.content);
            trees.push(tree);
            if (tree.rootNode.hasError) {
              skipped.push({ file: file.path, reason: 'parse-error' });
            } else if (language === 'java') {
              routes.push(...extractJavaRoutes(tree.rootNode, file.path));
            } else {
              parsedCSharp.push({ file: file.path, root: tree.rootNode });
            }
          }
        }
        routes.push(...extractCSharpRoutes(parsedCSharp));
      } finally {
        for (const tree of trees) tree.delete();
      }
      return { routes: routes.sort(byPlace), skipped };
    },
  };
}
