/** Canonical key names of the import model. The English name is always accepted. */
export type CourseImportKey =
  | 'format'
  | 'schemaVersion'
  | 'subject'
  | 'name'
  | 'shortName'
  | 'shortDescription'
  | 'longDescription'
  | 'cohort'
  | 'displayName'
  | 'startDate'
  | 'endDate'
  | 'modality'
  | 'startTime'
  | 'endTime'
  | 'classroom'
  | 'maxStudents'
  | 'enrollmentStartDate'
  | 'enrollmentDeadline'
  | 'color'
  | 'tags'
  | 'visibility'
  | 'gitOrganization'
  | 'aiEnabled'
  | 'biomes'
  | 'professors'
  | 'units'
  | 'sections'
  | 'description'
  | 'isVisible'
  | 'materials'
  | 'quizzes'
  | 'pendingFiles'
  | 'type'
  | 'title'
  | 'url'
  | 'challenges'
  | 'difficulty'
  | 'retries'
  | 'approvalThreshold'
  | 'statement'
  | 'language'
  | 'technologies'
  | 'stack'
  | 'frontend'
  | 'persistence'
  | 'practicalType'
  | 'template'
  | 'starterFiles'
  | 'visibleTests'
  | 'hiddenTests'
  | 'path'
  | 'content'
  | 'livesPolicy'
  | 'questions'
  | 'options'
  | 'text'
  | 'correct'
  | 'answer'
  | 'tolerance'
  | 'rubric'
  | 'ref';

/** Spanish and Portuguese aliases of every canonical key. Compared without accents and case. */
export const COURSE_IMPORT_KEY_ALIASES: Readonly<Record<CourseImportKey, readonly string[]>> = {
  format: ['formato'],
  schemaVersion: ['versionEsquema', 'versaoEsquema'],
  subject: ['materia', 'disciplina'],
  name: ['nombre', 'nome'],
  shortName: ['nombreCorto', 'nomeCurto'],
  shortDescription: ['descripcionCorta', 'descricaoCurta'],
  longDescription: ['descripcionLarga', 'descricaoLonga'],
  cohort: ['cursada', 'turma'],
  displayName: ['nombreVisible', 'nomeExibicao'],
  startDate: ['fechaInicio', 'dataInicio'],
  endDate: ['fechaFin', 'dataFim'],
  modality: ['modalidad', 'modalidade'],
  startTime: ['horaInicio'],
  endTime: ['horaFin', 'horaFim'],
  classroom: ['aula', 'sala'],
  maxStudents: ['cupoMaximo', 'vagasMaximas'],
  enrollmentStartDate: ['inicioInscripcion', 'inicioInscricao'],
  enrollmentDeadline: ['cierreInscripcion', 'fimInscricao'],
  color: ['cor'],
  tags: ['etiquetas'],
  visibility: ['visibilidad', 'visibilidade'],
  gitOrganization: ['organizacionGit', 'organizacaoGit'],
  aiEnabled: ['iaHabilitada'],
  biomes: ['biomas'],
  professors: ['profesores', 'professores'],
  units: ['unidades'],
  sections: ['secciones', 'secoes'],
  description: ['descripcion', 'descricao'],
  isVisible: ['visible', 'visivel'],
  materials: ['materiales', 'materiais'],
  quizzes: ['cuestionarios', 'questionarios'],
  pendingFiles: ['archivosPendientes', 'arquivosPendentes'],
  type: ['tipo'],
  title: ['titulo'],
  url: [],
  challenges: ['desafios'],
  difficulty: ['dificultad', 'dificuldade'],
  retries: ['reintentos', 'tentativas'],
  approvalThreshold: ['umbralAprobacion', 'limiarAprovacao'],
  statement: ['enunciado'],
  language: ['lenguaje', 'linguagem'],
  technologies: ['tecnologias'],
  stack: [],
  frontend: [],
  persistence: ['persistencia'],
  practicalType: ['tipoPractico', 'tipoPratico'],
  template: ['plantilla', 'modelo'],
  starterFiles: ['codigoBase'],
  visibleTests: ['testsVisibles', 'testesVisiveis'],
  hiddenTests: ['testsOcultos', 'testesOcultos'],
  path: ['ruta', 'caminho'],
  content: ['contenido', 'conteudo'],
  livesPolicy: ['politicaVidas', 'politicaDasVidas'],
  questions: ['preguntas', 'perguntas'],
  options: ['opciones', 'opcoes'],
  text: ['texto'],
  correct: ['correcta', 'correta'],
  answer: ['respuesta', 'resposta'],
  tolerance: ['tolerancia'],
  rubric: ['rubrica'],
  ref: [],
};

/** Removes accents and case, so `Descripción`, `DESCRIPCION` and `descripcion` compare equal. */
export function normalizeImportKey(raw: string): string {
  return raw.normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();
}

const KEY_BY_NAME = new Map<string, CourseImportKey>();
for (const key of Object.keys(COURSE_IMPORT_KEY_ALIASES) as CourseImportKey[]) {
  for (const name of [key, ...COURSE_IMPORT_KEY_ALIASES[key]]) {
    KEY_BY_NAME.set(normalizeImportKey(name), key);
  }
}

/** Canonical key of a raw key of any language, or undefined when no alias matches. */
export function courseImportKeyOf(raw: string): CourseImportKey | undefined {
  return KEY_BY_NAME.get(normalizeImportKey(raw));
}

/**
 * Keys that must never reach the import: credentials. They are refused anywhere in the document,
 * including inside keys the import does not know.
 */
export const FORBIDDEN_FIELD_KEYS: ReadonlySet<string> = new Set([
  'repositorytoken',
  'token',
  'password',
  'secret',
]);

export type CourseImportEnumName =
  | 'modality'
  | 'visibility'
  | 'materialType'
  | 'challengeType'
  | 'difficulty'
  | 'questionType'
  | 'practicalType'
  | 'language'
  | 'frontend'
  | 'persistence'
  | 'biome'
  | 'livesPolicy';

/**
 * Canonical enum value -> accepted aliases, stored upper case without accents. The keys are the
 * canonical values; the validator accepts only those.
 */
const ENUM_ALIASES: Readonly<
  Record<CourseImportEnumName, Readonly<Record<string, readonly string[]>>>
> = {
  modality: { PRESENTIAL: ['PRESENCIAL'], VIRTUAL: [], HYBRID: ['HIBRIDA', 'HIBRIDO'] },
  visibility: { PUBLIC: ['PUBLICA', 'PUBLICO'], PRIVATE: ['PRIVADA', 'PRIVADO'] },
  materialType: {
    LINK: ['ENLACE'],
    VIDEO_EXTERNAL: ['VIDEO'],
    GITHUB_REPO: ['REPOSITORIO_GITHUB'],
  },
  challengeType: { THEORETICAL: ['TEORICO'], PRACTICAL: ['PRACTICO', 'PRATICO'] },
  difficulty: {
    BASIC: ['BASICA', 'BASICO'],
    MEDIUM: ['MEDIA', 'MEDIO'],
    ADVANCED: ['AVANZADA', 'AVANZADO', 'AVANCADO'],
  },
  questionType: {
    MULTIPLE_CHOICE: ['OPCION_MULTIPLE', 'MULTIPLA_ESCOLHA'],
    TRUE_FALSE: ['VERDADERO_FALSO', 'VERDADEIRO_FALSO'],
    SHORT_ANSWER: ['RESPUESTA_CORTA', 'RESPOSTA_CURTA'],
    NUMERIC: ['NUMERICA'],
    OPEN_ANSWER: ['RESPUESTA_ABIERTA', 'RESPOSTA_ABERTA'],
  },
  practicalType: {
    ALGORITHMS_WITH_AUTOMATIC_TESTS: [],
    REFACTORING: [],
    ARCHITECTURE_AND_MICROSERVICES_MODELING: [],
    CODE_COMPLETION: [],
    BUG_HUNTING: [],
    BUG_FIXING: [],
    VIRTUAL_PEER_CODE_REVIEW: [],
    SOKOBAN_CODE_GATES: [],
    SQL_QUERY: [],
  },
  language: {
    JAVA: [],
    JAVASCRIPT: ['JS'],
    TYPESCRIPT: ['TS'],
    SQL: [],
    CSHARP: ['C#'],
  },
  frontend: { NONE: [], ANGULAR: [], TYPESCRIPT: [], JAVASCRIPT: [] },
  persistence: { NONE: [], H2: [] },
  // Lives policy of a roadmap node (`LivesPolicy` of tpi-roadmap).
  livesPolicy: {
    STANDARD: ['ESTANDAR', 'NORMAL', 'COMUN', 'PADRAO'],
    RECOVERY: ['RECUPERACION', 'RECUPERACAO', 'RECUPERACION DE VIDA', 'RECUPERACAO DE VIDA'],
    LLM: ['SIN CONSUMO', 'SEM CONSUMO', 'SIN_CONSUMO', 'SEM_CONSUMO'],
  },
  // "Nodos" is not a biome of the backend: it stays out, so it is reported as INVALID_ENUM.
  biome: {
    MEADOW: ['BOSQUE', 'PRADERA', 'PRADARIA'],
    DESERT: ['DESIERTO', 'DESERTO'],
    SNOW: ['NIEVE', 'NEVE'],
    LAVA: [],
    SPACE: ['ESPACIO', 'ESPACO'],
    JAPAN: ['JAPON', 'JAPAO'],
    ZOMBIE: ['ZOMBI', 'ZUMBI'],
    CYBERPUNK: [],
    CEMETERY: ['CEMENTERIO', 'CEMITERIO'],
    PIRATE_ISLAND: ['ISLA PIRATA', 'ISLA_PIRATA', 'ILHA PIRATA', 'ILHA_PIRATA'],
  },
};

/** Stacks the backend provisions for a practical challenge (lower case ids). */
export const COURSE_IMPORT_STACKS: readonly string[] = [
  'spring-boot',
  'spring-boot-jpa-h2',
  'aspnet-core',
  'aspnet-core-efcore-sqlite',
];

/** Technology ids a practical challenge may list (lower case). */
export const COURSE_IMPORT_TECHNOLOGIES: readonly string[] = [
  'java',
  'javascript',
  'typescript',
  'sql-query',
  'csharp',
  'angular',
  'h2',
];

/** Trimmed, lower case id: stacks and technologies are written and compared this way. */
export function canonicalIdValue(raw: string): string {
  return raw.trim().toLowerCase();
}

/** Canonical values of each enum, read by the validator. */
export const COURSE_IMPORT_ENUM_VALUES: Readonly<Record<CourseImportEnumName, readonly string[]>> =
  {
    modality: Object.keys(ENUM_ALIASES.modality),
    visibility: Object.keys(ENUM_ALIASES.visibility),
    materialType: Object.keys(ENUM_ALIASES.materialType),
    challengeType: Object.keys(ENUM_ALIASES.challengeType),
    difficulty: Object.keys(ENUM_ALIASES.difficulty),
    questionType: Object.keys(ENUM_ALIASES.questionType),
    practicalType: Object.keys(ENUM_ALIASES.practicalType),
    language: Object.keys(ENUM_ALIASES.language),
    frontend: Object.keys(ENUM_ALIASES.frontend),
    persistence: Object.keys(ENUM_ALIASES.persistence),
    biome: Object.keys(ENUM_ALIASES.biome),
    livesPolicy: Object.keys(ENUM_ALIASES.livesPolicy),
  };

/**
 * Maps an enum value of any accepted spelling to its canonical value. Values that match nothing
 * come back upper-cased and unchanged, so the validator can report them.
 */
export function canonicalEnumValue(name: CourseImportEnumName, raw: string): string {
  const value = raw.normalize('NFD').replace(/[̀-ͯ]/g, '').trim().replace(/\s+/g, ' ').toUpperCase();
  const table = ENUM_ALIASES[name];
  for (const canonical of Object.keys(table)) {
    if (canonical === value || table[canonical].includes(value)) return canonical;
  }
  return value;
}

/** Language the teacher wrote an object's keys in: Spanish or Portuguese aliases, if any. */
export type CourseImportKeyLanguage = 'es' | 'pt';

/**
 * Language of the keys of one object, from its raw keys: the first alias of a key is Spanish, the
 * second Portuguese. Undefined when the keys are the canonical English names or none is an alias.
 */
export function courseImportLanguageOf(
  rawKeys: readonly string[],
): CourseImportKeyLanguage | undefined {
  let language: CourseImportKeyLanguage | undefined;
  for (const rawKey of rawKeys) {
    const key = courseImportKeyOf(rawKey);
    if (key === undefined) continue;
    const index = COURSE_IMPORT_KEY_ALIASES[key].indexOf(normalizeImportKey(rawKey));
    if (index === 0) return 'es';
    if (index === 1) language ??= 'pt';
  }
  return language;
}

/**
 * The name a key has in the teacher's language, for a message about a key the teacher did not
 * write (a missing one). Falls back to the canonical name when the language has no alias.
 */
export function courseImportDisplayKey(
  key: string,
  language: CourseImportKeyLanguage | undefined,
): string {
  if (language === undefined || !(key in COURSE_IMPORT_KEY_ALIASES)) return key;
  const alias = COURSE_IMPORT_KEY_ALIASES[key as CourseImportKey][language === 'es' ? 0 : 1];
  return alias ?? key;
}

/**
 * A path the server reports (`payload.cohort.start_date`, `units[0].sections[1]`) in the teacher's
 * own keys: the `payload.` prefix goes, each snake_case segment becomes its canonical key and then
 * the name the teacher wrote for it, per object (`keyLanguages`, keyed by canonical path). Array
 * indices stay. A segment that is not a known key stays as the server wrote it.
 * @param path the server path
 * @param keyLanguages the language of each object of the document, by canonical path
 * @returns the path in the teacher's keys
 */
export function courseImportServerPath(
  path: string,
  keyLanguages: Readonly<Record<string, CourseImportKeyLanguage>>,
): string {
  const body = path.startsWith('payload.') ? path.slice('payload.'.length) : path;
  let shown = '';
  let canonical = '';
  for (const match of body.matchAll(/\[(\d+)\]|([^.[\]]+)/g)) {
    if (match[1] !== undefined) {
      shown += `[${match[1]}]`;
      canonical += `[${match[1]}]`;
      continue;
    }
    const name = match[2] ?? '';
    const key = name.replace(/_([a-z])/g, (_, letter: string) => letter.toUpperCase());
    const known = Object.prototype.hasOwnProperty.call(COURSE_IMPORT_KEY_ALIASES, key);
    const label = known ? courseImportDisplayKey(key, keyLanguages[canonical]) : name;
    shown = shown === '' ? label : `${shown}.${label}`;
    canonical = canonical === '' ? key : `${canonical}.${key}`;
  }
  return shown === '' ? path : shown;
}
