import { z } from 'zod';
import { err, ok, type Result } from './result';
import {
  API_BASE_PATH,
  LAUNCH_SCHEME,
  PAIRING_CODE_PATTERN,
  pairingCodeSchema,
  type LaunchUriError,
} from './pairing';

/**
 * Contratos de la autoría de contenido del profesor (etapa 1, PROVISIONAL).
 *
 * La app NO crea el desafío: el canje del deep link le entrega el contexto de Motor (`challengeId`,
 * `courseId` y la metadata) y lo único que hace es subir el contenido:
 *   `POST {base}/challenges/{id}/template/sync`   -> sube los archivos del template (WorkspaceFile[]).
 * El contenido es file-based. El shape del sync imita el del back; el launch (con su contexto) es MOCK.
 * TODO: Etapa 2: el create de metadata lo hace la web/Motor; si el equipo decide que lo haga la app,
 * re-agregar el hand-off (challengeId+courseId) a `POST {base}/challenges`.
 */

// ---------------------------------------------------------------------------------------------
// Rutas: UN solo lugar para cambiar el base path y los nombres de los endpoints
// ---------------------------------------------------------------------------------------------

/**
 * Base path de la API privada de desafíos (la app puede sobreescribirlo por configuración).
 * PROVISIONAL: el path privado real lo confirma el back; hoy es el mismo de la API de sesión.
 */
export const CHALLENGE_API_BASE_PATH = API_BASE_PATH;

/** Los nombres de los endpoints, relativos al base path. Cambiarlos acá los cambia en todo el repo. */
export const CHALLENGE_ENDPOINTS = {
  /** `POST` crea el desafío. La app NO lo usa (la metadata llega en el canje); lo conserva el mock. */
  createChallenge: '/challenges',
  /** `POST` sube los archivos del template: lo único que hace la app. */
  syncTemplate: (challengeId: string): string =>
    `/challenges/${encodeURIComponent(challengeId)}/template/sync`,
  /** `POST` canjea el código del deep link de autoría por una sesión de autoría (AUTH MOCK). */
  authoringLaunch: '/public/authoring/sessions',
} as const;

export const createChallengePath = (basePath: string = CHALLENGE_API_BASE_PATH): string =>
  `${basePath}${CHALLENGE_ENDPOINTS.createChallenge}`;
export const syncTemplatePath = (
  challengeId: string,
  basePath: string = CHALLENGE_API_BASE_PATH,
): string => `${basePath}${CHALLENGE_ENDPOINTS.syncTemplate(challengeId)}`;
export const authoringLaunchPath = (basePath: string = CHALLENGE_API_BASE_PATH): string =>
  `${basePath}${CHALLENGE_ENDPOINTS.authoringLaunch}`;

/**
 * El token de autoría viaja solo en su header dedicado, sin exposición en URL ni cuerpo compartido.
 * TODO: Etapa 2: reemplazar por identidad de persona con rol PROFESSOR por el gateway (X-User-*),
 * no por el token de assessment.
 */
export const AUTHORING_TOKEN_HEADER = 'X-Authoring-Token';

// ---------------------------------------------------------------------------------------------
// Límites
// ---------------------------------------------------------------------------------------------

/**
 * Límites del lado cliente. El adapter HTTP solo limitaba la RESPUESTA (64 KB); estos acotan lo que
 * se ENVÍA: el cuerpo de cada POST no pasa de 2 MiB (nginx corta en 1 MiB por defecto: el sync del
 * template, que es el grande, se acota además por `maxTemplateBytes`).
 */
export const AUTHORING_LIMITS = {
  maxRequestBytes: 2 * 1024 * 1024,
  /** Un .java escrito en el editor o cargado desde un archivo suelto. */
  maxStarterBytes: 64 * 1024,
  /** Un archivo del proyecto starter (de un .zip). */
  maxFileBytes: 256 * 1024,
  /** Todos los archivos del template juntos (consigna + starter + tests). */
  maxTemplateBytes: 1024 * 1024,
  maxStarterFiles: 200,
  maxTemplateFiles: 400,
  maxCasesPerGroup: 100,
  maxPathLength: 512,
  maxIdLength: 100,
  maxTitleLength: 200,
  maxStatementLength: 20_000,
  maxCaseNameLength: 100,
  maxCaseTextLength: 10_000,
} as const;

// ---------------------------------------------------------------------------------------------
// Enums REALES del back
// ---------------------------------------------------------------------------------------------

export const DIFFICULTIES = ['BASIC', 'MEDIUM', 'ADVANCED'] as const;
export const difficultySchema = z.enum(DIFFICULTIES);
export type Difficulty = z.output<typeof difficultySchema>;

export const CHALLENGE_TYPES = [
  'ALGORITHMS_WITH_AUTOMATIC_TESTS',
  'REFACTORING',
  'TIMED_HACKATHON',
  'ARCHITECTURE_AND_MICROSERVICES_MODELING',
  'CODE_COMPLETION',
  'BUG_HUNTING',
  'BUG_FIXING',
] as const;
export const challengeTypeSchema = z.enum(CHALLENGE_TYPES);
export type ChallengeType = z.output<typeof challengeTypeSchema>;

export const PROGRAMMING_LANGUAGES = ['JAVA'] as const;
export const programmingLanguageSchema = z.enum(PROGRAMMING_LANGUAGES);
export type ProgrammingLanguage = z.output<typeof programmingLanguageSchema>;

// ---------------------------------------------------------------------------------------------
// Rutas relativas seguras (del template y de los zips)
// ---------------------------------------------------------------------------------------------

/**
 * Una ruta es segura si es relativa y no sale de la raíz: sin `..`, sin raíz (`/`, `\`, `C:`), sin
 * NUL ni controles, y no vacía. Se miran las dos barras: los zips hechos en Windows suelen usar `\`.
 */
export function isSafeRelativePath(
  path: string,
  maxLength: number = AUTHORING_LIMITS.maxPathLength,
): boolean {
  if (path === '' || path.length > maxLength) {
    return false;
  }
  // eslint-disable-next-line no-control-regex -- justamente se buscan los caracteres de control
  if (/[\u0000-\u001f\u007f]/.test(path)) {
    return false;
  }
  if (path.startsWith('/') || path.startsWith('\\') || /^[A-Za-z]:/.test(path)) {
    return false;
  }
  // NTFS would reinterpret these on a Windows checkout: alternate data streams (`a:b`), device
  // names (`NUL`, `con.txt`) and names whose trailing dot or space is silently dropped.
  if (path.includes(':')) {
    return false;
  }
  return path.split(/[\\/]/).every(isSafeSegment);
}

const WINDOWS_DEVICE_NAME = /^(?:con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\..*)?$/i;

function isSafeSegment(segment: string): boolean {
  if (segment === '..') {
    return false;
  }
  if (WINDOWS_DEVICE_NAME.test(segment)) {
    return false;
  }
  return segment === '.' || !/[. ]$/.test(segment);
}

// ---------------------------------------------------------------------------------------------
// Metadata del desafío (la entrega el canje, la app no la edita)
// ---------------------------------------------------------------------------------------------

const idSchema = z.string().trim().min(1).max(AUTHORING_LIMITS.maxIdLength);

/** La metadata que Motor entrega junto con el canje; `statement` es opcional y precarga la consigna. */
export const challengeMetadataSchema = z.object({
  title: z.string().trim().min(1).max(AUTHORING_LIMITS.maxTitleLength),
  difficulty: difficultySchema,
  type: challengeTypeSchema,
  language: programmingLanguageSchema,
  statement: z.string().max(AUTHORING_LIMITS.maxStatementLength).optional(),
});
export type ChallengeMetadata = z.output<typeof challengeMetadataSchema>;

// ---------------------------------------------------------------------------------------------
// Sync del template (archivos)
// ---------------------------------------------------------------------------------------------

/** Un archivo del workspace del desafío: ruta relativa y contenido de texto. */
export const workspaceFileSchema = z.object({
  path: z.string().refine((path) => isSafeRelativePath(path), { message: 'Unsafe or empty path' }),
  content: z.string().max(AUTHORING_LIMITS.maxTemplateBytes),
});
export type WorkspaceFile = z.output<typeof workspaceFileSchema>;

export const templateSyncRequestSchema = z.object({
  files: z.array(workspaceFileSchema).min(1).max(AUTHORING_LIMITS.maxTemplateFiles),
  deletedPaths: z
    .array(z.string().refine((path) => isSafeRelativePath(path), { message: 'Unsafe path' }))
    .max(AUTHORING_LIMITS.maxTemplateFiles)
    .optional(),
});
export type TemplateSyncRequest = z.output<typeof templateSyncRequestSchema>;

/** El commit que dejó el sync en el repo del template. */
export const templateSyncResponseSchema = z.looseObject({
  commitSha: z.string().min(1),
  branch: z.string().min(1),
  committedAt: z.string().min(1),
});
export type TemplateSyncResponse = z.output<typeof templateSyncResponseSchema>;

/** Dónde vive cada cosa en el template. La visibilidad de un test la decide la carpeta. */
export const TEMPLATE_PATHS = {
  statement: 'consigna.md',
  starterDir: 'starter/',
  publicTestsDir: 'tests/public/',
  privateTestsDir: 'tests/private/',
} as const;

export type TemplatePart = 'statement' | 'starter' | 'public-tests';

/**
 * Lo que le falta al template para estar completo, según la validación del back: `consigna.md`, al
 * menos un `starter/*` y al menos un `tests/public/*.json`.
 */
export function missingTemplateParts(paths: readonly string[]): TemplatePart[] {
  const missing: TemplatePart[] = [];
  if (!paths.includes(TEMPLATE_PATHS.statement)) {
    missing.push('statement');
  }
  if (!paths.some((path) => path.startsWith(TEMPLATE_PATHS.starterDir))) {
    missing.push('starter');
  }
  if (
    !paths.some((path) => path.startsWith(TEMPLATE_PATHS.publicTestsDir) && path.endsWith('.json'))
  ) {
    missing.push('public-tests');
  }
  return missing;
}

// ---------------------------------------------------------------------------------------------
// Contenido del formulario (lo que arma el template)
// ---------------------------------------------------------------------------------------------

export const caseContentSchema = z.object({
  name: z.string().trim().min(1).max(AUTHORING_LIMITS.maxCaseNameLength),
  input: z.string().max(AUTHORING_LIMITS.maxCaseTextLength),
  expectedOutput: z.string().min(1).max(AUTHORING_LIMITS.maxCaseTextLength),
});
export type CaseContent = z.output<typeof caseContentSchema>;

/** Lo que el profesor escribió y que termina como archivos: consigna, proyecto starter y casos. */
export const templateContentSchema = z.object({
  statement: z.string().max(AUTHORING_LIMITS.maxStatementLength),
  starterFiles: z
    .array(
      z.object({
        path: z.string().max(AUTHORING_LIMITS.maxPathLength),
        content: z.string().max(AUTHORING_LIMITS.maxFileBytes),
      }),
    )
    .max(AUTHORING_LIMITS.maxStarterFiles),
  publicCases: z.array(caseContentSchema).max(AUTHORING_LIMITS.maxCasesPerGroup),
  privateCases: z.array(caseContentSchema).max(AUTHORING_LIMITS.maxCasesPerGroup),
});
export type TemplateContent = z.output<typeof templateContentSchema>;

/**
 * Entrada de "publicar": solo el CONTENIDO. El desafío al que se sube (`challengeId`) no viaja desde
 * el renderer: sale de la sesión de autoría, que lo recibió en el canje.
 */
export const publishInputSchema = z.object({ content: templateContentSchema });
export type PublishInput = z.output<typeof publishInputSchema>;

// ---------------------------------------------------------------------------------------------
// Launch del profesor (AUTH MOCK)
// ---------------------------------------------------------------------------------------------

/**
 * AUTH MOCK: código fijo que el mock acepta siempre; lo usa el botón de dev "Professor mode".
 * TODO: en Etapa 2 desaparece junto con el mock (el back real emite los códigos).
 */
export const DEV_AUTHORING_CODE = 'DEVP-ST22';

export const AUTHOR_LAUNCH_HOST = 'author';

/** `tpi-assessment://author?code=<code>`: mismo esquema y misma forma de código que el `pair`. */
export const buildAuthoringLaunchUri = (code: string): string =>
  `${LAUNCH_SCHEME}://${AUTHOR_LAUNCH_HOST}?code=${code}`;

const AUTHOR_PREFIX = `${LAUNCH_SCHEME}://${AUTHOR_LAUNCH_HOST}`.toLowerCase();

/** ¿El link apunta al host de autoría? Solo clasifica: la validez la decide el parser estricto. */
export const isAuthoringLaunchUri = (input: string): boolean => {
  const lower = input.toLowerCase();
  return (
    lower.startsWith(AUTHOR_PREFIX) &&
    (lower.length === AUTHOR_PREFIX.length || '/?'.includes(lower.charAt(AUTHOR_PREFIX.length)))
  );
};

const MAX_AUTHOR_URI_LENGTH = 64;
const AUTHOR_URI_PATTERN = new RegExp(
  `^${LAUNCH_SCHEME}://${AUTHOR_LAUNCH_HOST}/?\\?code=([^&#\\s]+)$`,
  'i',
);

/**
 * Parser estricto del link de autoría, con la misma convención que el del `pair`: una sola
 * expresión anclada, sin parser de URL, y lo único que se extrae es el código.
 */
export function parseAuthoringLaunchUri(
  input: string,
): Result<{ readonly code: string }, LaunchUriError> {
  if (input.length > MAX_AUTHOR_URI_LENGTH) {
    return err({ reason: 'too-long' });
  }
  const code = AUTHOR_URI_PATTERN.exec(input)?.[1];
  if (code === undefined || !PAIRING_CODE_PATTERN.test(code)) {
    return err({ reason: 'not-a-pairing-link' });
  }
  return ok({ code });
}

export const authoringLaunchRequestSchema = z.object({ code: pairingCodeSchema });
export type AuthoringLaunchRequest = z.output<typeof authoringLaunchRequestSchema>;

/**
 * Lo que devuelve el canje: el token de autoría (AUTH MOCK) y el CONTEXTO de Motor del desafío que se
 * va a autorar: su id, el curso y la metadata. El desafío ya está creado.
 */
export const authoringLaunchResponseSchema = z.object({
  authoringSessionToken: z.string().min(1),
  expiresAt: z.iso.datetime(),
  role: z.literal('PROFESSOR'),
  challengeId: idSchema,
  courseId: idSchema,
  metadata: challengeMetadataSchema,
});
export type AuthoringLaunchResponse = z.output<typeof authoringLaunchResponseSchema>;
