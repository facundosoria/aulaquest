import {
  AUTHORING_LIMITS,
  TEMPLATE_PATHS,
  err,
  isSafeRelativePath,
  ok,
  type CaseContent,
  type Result,
  type TemplateContent,
  type WorkspaceFile,
} from '@tpi/contracts';
import { normalizeProjectPath } from './starter-archive';

/** Por qué el contenido del formulario no alcanza para armar un template válido. */
export type TemplateIssue =
  | 'statement-missing'
  | 'starter-missing'
  | 'starter-path-unsafe'
  | 'starter-path-duplicate'
  | 'public-case-missing'
  | 'case-incomplete'
  | 'template-too-many-files'
  | 'template-too-large';

/** Cuántos archivos de cada tipo tiene un template armado. */
export interface TemplateSummary {
  readonly files: number;
  readonly starterFiles: number;
  readonly publicCases: number;
  readonly privateCases: number;
}

/** Bytes UTF-8 de un texto (el core no tiene `TextEncoder`). */
function utf8Length(text: string): number {
  let bytes = 0;
  for (const char of text) {
    const code = char.codePointAt(0) ?? 0;
    bytes += code < 0x80 ? 1 : code < 0x800 ? 2 : code < 0x10000 ? 3 : 4;
  }
  return bytes;
}

/**
 * Nombre de archivo a partir del nombre del caso: minúsculas, sin tildes, solo `a-z0-9` y `-`. Un
 * nombre sin ningún caracter útil queda como `case`.
 */
export function slugify(name: string): string {
  const slug = name
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 60)
    .replace(/-+$/g, '');
  return slug === '' ? 'case' : slug;
}

/** Un archivo `.json` por caso; la visibilidad NO va adentro: la decide la carpeta. */
function caseFiles(dir: string, cases: readonly CaseContent[]): WorkspaceFile[] {
  const used = new Set<string>();
  return cases.map((testCase) => {
    const base = slugify(testCase.name);
    let slug = base;
    for (let n = 2; used.has(slug); n += 1) {
      slug = `${base}-${n}`;
    }
    used.add(slug);
    const body = {
      name: testCase.name.trim(),
      input: testCase.input,
      expectedOutput: testCase.expectedOutput,
    };
    return { path: `${dir}${slug}.json`, content: `${JSON.stringify(body, null, 2)}\n` };
  });
}

const caseIncomplete = (testCase: CaseContent): boolean =>
  testCase.name.trim() === '' || testCase.expectedOutput === '';

/**
 * Arma los archivos del template a partir de lo que escribió el profesor:
 *
 * - `consigna.md`                      <- la consigna
 * - `starter/<ruta del proyecto>`      <- cada archivo del starter (un solo `Main.java` queda en
 *                                          `starter/Main.java`; un proyecto conserva su árbol)
 * - `tests/public/<slug>.json`         <- un archivo por caso público
 * - `tests/private/<slug>.json`        <- un archivo por caso privado
 *
 * Pura: no toca red ni disco. Aplica la validación del back (al menos un caso público) y devuelve
 * TODOS los problemas juntos.
 */
export function buildTemplateFiles(
  content: TemplateContent,
): Result<readonly WorkspaceFile[], readonly TemplateIssue[]> {
  const issues = new Set<TemplateIssue>();

  if (content.statement.trim() === '') {
    issues.add('statement-missing');
  }

  const starter: WorkspaceFile[] = [];
  const seen = new Set<string>();
  for (const file of content.starterFiles) {
    const path = normalizeProjectPath(file.path);
    // Se mira la ruta CRUDA: al normalizar se pierde, por ejemplo, la raíz de una ruta absoluta.
    if (path === '' || !isSafeRelativePath(file.path)) {
      issues.add('starter-path-unsafe');
    } else if (seen.has(path)) {
      issues.add('starter-path-duplicate');
    } else {
      seen.add(path);
      starter.push({ path: `${TEMPLATE_PATHS.starterDir}${path}`, content: file.content });
    }
  }
  if (!content.starterFiles.some((file) => file.content.trim() !== '')) {
    issues.add('starter-missing');
  }

  if (content.publicCases.length === 0) {
    issues.add('public-case-missing');
  }
  if ([...content.publicCases, ...content.privateCases].some(caseIncomplete)) {
    issues.add('case-incomplete');
  }

  const files: WorkspaceFile[] = [
    { path: TEMPLATE_PATHS.statement, content: `${content.statement.trim()}\n` },
    ...starter,
    ...caseFiles(TEMPLATE_PATHS.publicTestsDir, content.publicCases),
    ...caseFiles(TEMPLATE_PATHS.privateTestsDir, content.privateCases),
  ];
  if (files.length > AUTHORING_LIMITS.maxTemplateFiles) {
    issues.add('template-too-many-files');
  }
  if (
    files.reduce((sum, file) => sum + utf8Length(file.content), 0) >
    AUTHORING_LIMITS.maxTemplateBytes
  ) {
    issues.add('template-too-large');
  }
  return issues.size > 0 ? err([...issues]) : ok(files);
}

/** Cuenta los archivos de un template armado por `buildTemplateFiles`. */
export function summarizeTemplate(files: readonly WorkspaceFile[]): TemplateSummary {
  const under = (dir: string): number => files.filter((file) => file.path.startsWith(dir)).length;
  return {
    files: files.length,
    starterFiles: under(TEMPLATE_PATHS.starterDir),
    publicCases: under(TEMPLATE_PATHS.publicTestsDir),
    privateCases: under(TEMPLATE_PATHS.privateTestsDir),
  };
}
