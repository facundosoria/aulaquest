import { describe, expect, it } from 'vitest';

import { parseCourseImport, stripCourseImportFence } from './course-import.parser';
import { COURSE_IMPORT_LIMITS } from './course-import.schema';

type Dict = Record<string, unknown>;

/** The course in English keys; every other spelling of it is derived from this one. */
const EN = {
  format: 'tpi.course-create/v1',
  subject: { name: 'Programacion IV', shortName: 'Prog IV', shortDescription: 'Desarrollo web.' },
  cohort: {
    displayName: 'Cohorte 2027',
    startDate: '2027-03-01',
    endDate: '2027-07-15',
    modality: 'PRESENTIAL',
    startTime: '19:00',
    endTime: '22:00',
    maxStudents: 30,
    color: '#1E88E5',
    tags: ['web'],
    visibility: 'PRIVATE',
    aiEnabled: true,
    professors: ['docente@example.edu'],
  },
  units: [
    {
      ref: 'u1',
      name: 'Unidad uno',
      isVisible: true,
      sections: [
        {
          ref: 'u1s1',
          name: 'Componentes',
          isVisible: true,
          materials: [{ ref: 'm1', type: 'LINK', title: 'Guia', url: 'https://angular.dev' }],
          quizzes: [
            {
              ref: 'c1',
              title: 'Repaso',
              questions: [
                {
                  ref: 'qz1',
                  text: 'Cual decorador?',
                  options: [
                    { text: 'Component', correct: true },
                    { text: 'Injectable', correct: false },
                  ],
                },
              ],
            },
          ],
          pendingFiles: [{ name: 'guia.pdf' }],
        },
      ],
      challenges: [
        {
          ref: 'd1',
          type: 'THEORETICAL',
          title: 'Teorico',
          difficulty: 'BASIC',
          retries: 2,
          approvalThreshold: 60,
          questions: [
            { ref: 'tq1', type: 'TRUE_FALSE', statement: 'Angular es un framework', answer: true },
          ],
        },
      ],
    },
  ],
};

const ES_KEYS: Record<string, string> = {
  format: 'formato',
  subject: 'materia',
  name: 'nombre',
  shortName: 'nombreCorto',
  shortDescription: 'descripcionCorta',
  cohort: 'cursada',
  displayName: 'nombreVisible',
  startDate: 'fechaInicio',
  endDate: 'fechaFin',
  modality: 'modalidad',
  startTime: 'horaInicio',
  endTime: 'horaFin',
  maxStudents: 'cupoMaximo',
  color: 'color',
  tags: 'etiquetas',
  visibility: 'visibilidad',
  aiEnabled: 'iaHabilitada',
  professors: 'profesores',
  units: 'unidades',
  ref: 'ref',
  description: 'descripcion',
  isVisible: 'visible',
  sections: 'secciones',
  materials: 'materiales',
  quizzes: 'cuestionarios',
  pendingFiles: 'archivosPendientes',
  type: 'tipo',
  title: 'titulo',
  url: 'url',
  challenges: 'desafios',
  difficulty: 'dificultad',
  retries: 'reintentos',
  approvalThreshold: 'umbralAprobacion',
  statement: 'enunciado',
  questions: 'preguntas',
  answer: 'respuesta',
  text: 'texto',
  options: 'opciones',
  correct: 'correcta',
};

const PT_KEYS: Record<string, string> = {
  format: 'formato',
  subject: 'disciplina',
  name: 'nome',
  shortName: 'nomeCurto',
  shortDescription: 'descricaoCurta',
  cohort: 'turma',
  displayName: 'nomeExibicao',
  startDate: 'dataInicio',
  endDate: 'dataFim',
  modality: 'modalidade',
  startTime: 'horaInicio',
  endTime: 'horaFim',
  maxStudents: 'vagasMaximas',
  color: 'cor',
  tags: 'etiquetas',
  visibility: 'visibilidade',
  aiEnabled: 'iaHabilitada',
  professors: 'professores',
  units: 'unidades',
  ref: 'ref',
  description: 'descricao',
  isVisible: 'visivel',
  sections: 'secoes',
  materials: 'materiais',
  quizzes: 'questionarios',
  pendingFiles: 'arquivosPendentes',
  type: 'tipo',
  title: 'titulo',
  url: 'url',
  challenges: 'desafios',
  difficulty: 'dificuldade',
  retries: 'tentativas',
  approvalThreshold: 'limiarAprovacao',
  statement: 'enunciado',
  questions: 'perguntas',
  answer: 'resposta',
  text: 'texto',
  options: 'opcoes',
  correct: 'correta',
};

/** Renames every key of the value, at any depth, with the given table. */
function rename(value: unknown, table: Record<string, string>): unknown {
  if (Array.isArray(value)) return value.map(item => rename(item, table));
  if (typeof value !== 'object' || value === null) return value;
  return Object.fromEntries(
    Object.entries(value).map(([key, item]) => [table[key] ?? key, rename(item, table)]),
  );
}

function parseObject(value: unknown): ReturnType<typeof parseCourseImport> {
  return parseCourseImport(JSON.stringify(value));
}

/** The English course with one practical challenge (Java, no frontend) that `fields` override. */
function practicalDoc(fields: Dict): unknown {
  const doc = JSON.parse(JSON.stringify(EN)) as Dict;
  (doc['units'] as Dict[])[0]['challenges'] = [
    {
      ref: 'p1',
      type: 'PRACTICAL',
      title: 'API',
      difficulty: 'MEDIUM',
      retries: 0,
      approvalThreshold: 50,
      statement: 'Enunciado.',
      language: 'JAVA',
      technologies: ['java'],
      ...fields,
    },
  ];
  return doc;
}

function issueCodes(issues: readonly { readonly code: string }[]): string[] {
  return issues.map(issue => issue.code);
}

describe('parseCourseImport', () => {
  it('reads Spanish, English, Portuguese and mixed keys into the same document', () => {
    const english = parseObject(EN);
    expect(english.ok).toBe(true);
    expect(english.errors).toEqual([]);

    const spanish = parseObject(rename(EN, ES_KEYS));
    const portuguese = parseObject(rename(EN, PT_KEYS));
    const mixed = parseObject({
      formato: EN.format,
      materia: rename(EN.subject, ES_KEYS),
      turma: rename(EN.cohort, PT_KEYS),
      units: EN.units,
    });

    for (const result of [spanish, portuguese, mixed]) {
      expect(result.ok).toBe(true);
      expect(result.errors).toEqual([]);
      expect(result.warnings).toEqual([]);
      expect(result.document).toEqual(english.document);
    }
  });

  it('reads the materials and pending files of a unit in any language, and defaults them to none', () => {
    const withUnitContent = {
      ...EN,
      units: [
        {
          ...EN.units[0],
          materials: [{ ref: 'mu1', type: 'LINK', title: 'Programa', url: 'https://angular.dev' }],
          pendingFiles: [{ name: 'programa.pdf' }],
        },
      ],
    };
    const english = parseObject(withUnitContent);
    expect(english.errors).toEqual([]);
    expect(english.document?.units[0].materials.map(material => material.ref)).toEqual(['mu1']);
    expect(english.document?.units[0].pendingFiles.map(file => file.name)).toEqual([
      'programa.pdf',
    ]);

    const spanish = parseObject(rename(withUnitContent, ES_KEYS));
    expect(spanish.errors).toEqual([]);
    expect(spanish.document).toEqual(english.document);

    const plain = parseObject(EN);
    expect(plain.document?.units[0].materials).toEqual([]);
    expect(plain.document?.units[0].pendingFiles).toEqual([]);
  });

  it('ignores accents and case in keys', () => {
    const result = parseObject({
      FORMATO: EN.format,
      Materia: { NOMBRE: 'Programacion IV', DescripciónCorta: 'Desarrollo web.' },
      cursada: rename(EN.cohort, ES_KEYS),
      unidades: EN.units,
    });
    expect(result.errors).toEqual([]);
    expect(result.document?.subject).toEqual({
      name: 'Programacion IV',
      shortDescription: 'Desarrollo web.',
    });
  });

  it('accepts enum values in Spanish, Portuguese and with accents and case', () => {
    const doc = rename(EN, ES_KEYS) as Dict;
    const cohort = doc['cursada'] as Dict;
    cohort['modalidad'] = 'presencial';
    cohort['visibilidad'] = 'Pública';
    const unit = (doc['unidades'] as Dict[])[0];
    const section = (unit['secciones'] as Dict[])[0];
    const material = (section['materiales'] as Dict[])[0];
    material['tipo'] = 'Enlace';
    const challenge = (unit['desafios'] as Dict[])[0];
    challenge['tipo'] = 'teorico';
    challenge['dificultad'] = 'Básica';
    const question = (challenge['preguntas'] as Dict[])[0];
    question['tipo'] = 'verdadero_falso';

    const result = parseObject(doc);
    expect(result.errors).toEqual([]);
    expect(result.document?.cohort.modality).toBe('PRESENTIAL');
    expect(result.document?.cohort.visibility).toBe('PUBLIC');
    expect(result.document?.units[0].sections[0].materials[0].type).toBe('LINK');
    expect(result.document?.units[0].challenges[0].type).toBe('THEORETICAL');
    expect(result.document?.units[0].challenges[0].difficulty).toBe('BASIC');
    expect(result.document?.units[0].challenges[0]).toMatchObject({
      questions: [{ type: 'TRUE_FALSE' }],
    });
  });

  it('reports a key written twice in the same object, with its path', () => {
    const result = parseCourseImport(
      '{"format": "tpi.course-create/v1", "units": [{"ref": "u1", "ref": "u2"}]}',
    );
    expect(result.ok).toBe(false);
    expect(result.document).toBeNull();
    expect(result.errors).toEqual([
      { path: 'units[0].ref', code: 'DUPLICATE_KEY', params: { key: 'ref' } },
    ]);
  });

  it('reports two keys with the same meaning in different languages, even with the same value', () => {
    const result = parseObject({
      ...EN,
      subject: { name: 'Programacion IV', nombre: 'Programacion IV' },
    });
    expect(result.ok).toBe(false);
    expect(result.errors).toEqual([
      expect.objectContaining({ path: 'subject.nombre', code: 'LANGUAGE_CONFLICT' }),
    ]);
  });

  it('reads the practical modality under each key name, in any spelling', () => {
    const practical = (key: string, value: string): Dict => ({
      ref: 'p1',
      type: 'PRACTICAL',
      title: 'API',
      difficulty: 'MEDIUM',
      retries: 0,
      approvalThreshold: 50,
      statement: 'Enunciado.',
      language: 'JAVA',
      technologies: ['java'],
      [key]: value,
    });
    const withChallenge = (challenge: Dict): unknown => {
      const doc = JSON.parse(JSON.stringify(EN)) as Dict;
      (doc['units'] as Dict[])[0]['challenges'] = [challenge];
      return doc;
    };

    const english = parseObject(withChallenge(practical('practicalType', 'sql_query')));
    const spanish = parseObject(withChallenge(practical('tipoPractico', 'Refactoring')));
    const portuguese = parseObject(withChallenge(practical('tipoPratico', 'timed_hackathon')));

    expect(english.errors).toEqual([]);
    expect(english.document?.units[0].challenges[0]).toMatchObject({ practicalType: 'SQL_QUERY' });
    expect(spanish.document?.units[0].challenges[0]).toMatchObject({
      practicalType: 'REFACTORING',
    });
    // The hackathon modality is not importable: the backend refuses to create it.
    expect(portuguese.ok).toBe(false);
    expect(portuguese.errors).toEqual([
      expect.objectContaining({ path: 'units[0].challenges[0].tipoPratico', code: 'INVALID_ENUM' }),
    ]);
  });

  it('refuses the AI block: an ai or ia key at the root is an unknown key', () => {
    const english = parseObject({ ...EN, ai: { enabled: true } });
    expect(english.errors).toEqual([{ path: 'ai', code: 'UNKNOWN_KEY' }]);

    const spanish = parseObject({
      ...(rename(EN, ES_KEYS) as Dict),
      ia: { enabled: true },
    });
    expect(spanish.errors).toEqual([{ path: 'ia', code: 'UNKNOWN_KEY' }]);
  });

  it('reads the practical catalog values in any case and with the language aliases', () => {
    const result = parseObject(
      practicalDoc({
        language: 'c#',
        technologies: ['CSharp'],
        stack: 'ASPNET-CORE',
        frontend: 'Angular',
        persistence: 'none',
      }),
    );
    expect(result.errors).toEqual([]);
    expect(result.document?.units[0].challenges[0]).toMatchObject({
      language: 'CSHARP',
      technologies: ['csharp'],
      stack: 'aspnet-core',
      frontend: 'ANGULAR',
      persistence: 'NONE',
    });

    const alias = parseObject(practicalDoc({ language: 'TS', technologies: ['typescript'] }));
    expect(alias.errors).toEqual([]);
    expect(alias.document?.units[0].challenges[0]).toMatchObject({ language: 'TYPESCRIPT' });
  });

  it('refuses values outside the practical catalog with INVALID_ENUM at their path', () => {
    const challenge = 'units[0].challenges[0]';
    expect(parseObject(practicalDoc({ language: 'PYTHON' })).errors).toEqual([
      { path: `${challenge}.language`, code: 'INVALID_ENUM', params: { value: 'PYTHON' } },
    ]);
    expect(parseObject(practicalDoc({ technologies: ['java', 'cobol'] })).errors).toEqual([
      {
        path: `${challenge}.technologies[1]`,
        code: 'INVALID_ENUM',
        params: { value: 'cobol' },
      },
    ]);
    expect(parseObject(practicalDoc({ stack: 'spring-boot-rest' })).errors).toEqual([
      { path: `${challenge}.stack`, code: 'INVALID_ENUM', params: { value: 'spring-boot-rest' } },
    ]);
    expect(parseObject(practicalDoc({ persistence: 'postgres' })).errors).toEqual([
      { path: `${challenge}.persistence`, code: 'INVALID_ENUM', params: { value: 'POSTGRES' } },
    ]);
  });

  describe('challenge lives policy', () => {
    const withPolicy = (value: unknown): unknown => {
      const doc = JSON.parse(JSON.stringify(EN)) as Dict;
      const challenge = (doc['units'] as Dict[])[0]['challenges'] as Dict[];
      challenge[0]['livesPolicy'] = value;
      return doc;
    };
    const policyOf = (result: ReturnType<typeof parseCourseImport>): unknown =>
      result.document?.units[0].challenges[0].livesPolicy;

    it('keeps the canonical values', () => {
      for (const value of ['STANDARD', 'LLM']) {
        const result = parseObject(withPolicy(value));
        expect(result.errors).toEqual([]);
        expect(policyOf(result)).toBe(value);
      }
    });

    it('refuses a life recovery challenge: the roadmap generates those itself', () => {
      expect(parseObject(withPolicy('RECOVERY')).errors).toEqual([
        { path: 'units[0].challenges[0].livesPolicy', code: 'RECOVERY_SYSTEM_MANAGED' },
      ]);
    });

    it('reads the Spanish key and the Spanish names of the values, and still refuses recovery', () => {
      const doc = JSON.parse(JSON.stringify(withPolicy('x'))) as Dict;
      const challenge = (doc['units'] as Dict[])[0]['challenges'] as Dict[];
      delete challenge[0]['livesPolicy'];
      challenge[0]['politicaVidas'] = 'Recuperación de vida';
      // The path names the key as the teacher wrote it.
      expect(parseObject(doc).errors).toEqual([
        { path: 'units[0].challenges[0].politicaVidas', code: 'RECOVERY_SYSTEM_MANAGED' },
      ]);
      challenge[0]['politicaVidas'] = 'Estándar';
      const result = parseObject(doc);
      expect(result.errors).toEqual([]);
      expect(policyOf(result)).toBe('STANDARD');
    });

    it('is optional, and a value outside the enum is INVALID_ENUM at its path', () => {
      expect(policyOf(parseObject(EN))).toBeUndefined();
      expect(parseObject(withPolicy('PREMIUM')).errors).toEqual([
        {
          path: 'units[0].challenges[0].livesPolicy',
          code: 'INVALID_ENUM',
          params: { value: 'PREMIUM' },
        },
      ]);
    });

    it('does not require a recovery challenge in every unit', () => {
      expect(parseObject(EN).errors).toEqual([]);
    });
  });

  describe('cohort biomes', () => {
    const withBiomes = (biomes: unknown): unknown => ({
      ...EN,
      cohort: { ...EN.cohort, biomes },
    });
    const ALL = [
      'MEADOW',
      'DESERT',
      'SNOW',
      'LAVA',
      'SPACE',
      'JAPAN',
      'ZOMBIE',
      'CYBERPUNK',
      'CEMETERY',
      'PIRATE_ISLAND',
    ];

    it('keeps a valid list of canonical biomes', () => {
      const result = parseObject(withBiomes(ALL));
      expect(result.errors).toEqual([]);
      expect(result.document?.cohort.biomes).toEqual(ALL);
    });

    it('reads the Spanish key and the Spanish names, tolerating case, accents and spaces', () => {
      const doc = rename(
        withBiomes([
          'Bosque',
          'desierto',
          ' NIEVE ',
          'Lava',
          'Espacio',
          'Japón',
          'Zombie',
          'Cyberpunk',
          'Cementerio',
          'Isla  pirata',
        ]),
        { ...ES_KEYS, biomes: 'biomas' },
      );
      const result = parseObject(doc);
      expect(result.errors).toEqual([]);
      expect(result.warnings).toEqual([]);
      expect(result.document?.cohort.biomes).toEqual(ALL);
    });

    it('leaves the field out of the document when it is not written', () => {
      const result = parseObject(EN);
      expect(result.ok).toBe(true);
      expect(result.document?.cohort).not.toHaveProperty('biomes');
    });

    it('refuses an unknown biome, "Nodos" included, with INVALID_ENUM at its item', () => {
      expect(parseObject(withBiomes(['DESERT', 'Nodos'])).errors).toEqual([
        { path: 'cohort.biomes[1]', code: 'INVALID_ENUM', params: { value: 'NODOS' } },
      ]);
    });

    it('refuses a repeated biome, also when written with an alias', () => {
      expect(parseObject(withBiomes(['SNOW', 'Nieve'])).errors).toEqual([
        { path: 'cohort.biomes[1]', code: 'DUPLICATE_VALUE' },
      ]);
    });

    it('refuses an empty list and a value that is not a list', () => {
      expect(parseObject(withBiomes([])).errors).toEqual([
        { path: 'cohort.biomes', code: 'BLANK' },
      ]);
      expect(parseObject(withBiomes('DESERT')).errors).toEqual([
        { path: 'cohort.biomes', code: 'INVALID_TYPE' },
      ]);
    });
  });

  it('refuses the pairings the catalog does not allow, at the field that is wrong', () => {
    const challenge = 'units[0].challenges[0]';
    // A frontend other than none is only allowed with JAVA or CSHARP.
    expect(
      parseObject(
        practicalDoc({ language: 'SQL', technologies: ['sql-query'], frontend: 'angular' }),
      ).errors,
    ).toEqual([
      {
        path: `${challenge}.frontend`,
        code: 'INCOMPATIBLE_PRACTICAL_SETUP',
        params: { field: 'frontend' },
      },
    ]);
    // A Spring Boot stack is JAVA with the java technology.
    expect(
      parseObject(
        practicalDoc({ language: 'CSHARP', technologies: ['csharp'], stack: 'spring-boot' }),
      ).errors,
    ).toEqual([
      {
        path: `${challenge}.language`,
        code: 'INCOMPATIBLE_PRACTICAL_SETUP',
        params: { field: 'language' },
      },
      {
        path: `${challenge}.technologies`,
        code: 'INCOMPATIBLE_PRACTICAL_SETUP',
        params: { field: 'technologies' },
      },
    ]);
    // H2 persistence only with the spring-boot-jpa-h2 stack.
    expect(
      parseObject(
        practicalDoc({ technologies: ['java', 'h2'], stack: 'spring-boot', persistence: 'h2' }),
      ).errors,
    ).toEqual([
      {
        path: `${challenge}.persistence`,
        code: 'INCOMPATIBLE_PRACTICAL_SETUP',
        params: { field: 'persistence' },
      },
    ]);
  });

  it('refuses an unknown key with the path the teacher wrote, instead of dropping it', () => {
    const doc = rename(EN, ES_KEYS) as Dict;
    const challenge = ((doc['unidades'] as Dict[])[0]['desafios'] as Dict[])[0];
    challenge['enunciado'] = 'Solo sirve en un desafio practico.';

    const result = parseObject(doc);
    expect(result.ok).toBe(false);
    expect(result.document).toBeNull();
    expect(result.errors).toEqual([
      { path: 'unidades[0].desafios[0].enunciado', code: 'UNKNOWN_KEY' },
    ]);
    expect(result.warnings).toEqual([]);
  });

  it('refuses credential keys at any level, including unknown ones', () => {
    const cohortToken = parseObject({ ...EN, cohort: { ...EN.cohort, token: 'abc' } });
    expect(cohortToken.errors).toEqual([
      expect.objectContaining({ path: 'cohort.token', code: 'FORBIDDEN_FIELD' }),
    ]);

    const nested = parseObject({ ...EN, extra: { deep: { PASSWORD: 'x' } } });
    expect(nested.ok).toBe(false);
    expect(nested.errors).toEqual([
      expect.objectContaining({ path: 'extra.deep.PASSWORD', code: 'FORBIDDEN_FIELD' }),
      { path: 'extra', code: 'UNKNOWN_KEY' },
    ]);

    const repository = parseObject({ ...EN, subject: { ...EN.subject, repositoryToken: 'x' } });
    expect(issueCodes(repository.errors)).toEqual(['FORBIDDEN_FIELD']);
  });

  it('refuses a secret key with its path', () => {
    const result = parseObject({ ...EN, cohort: { ...EN.cohort, secret: 'abc' } });
    expect(result.ok).toBe(false);
    expect(result.errors).toEqual([
      expect.objectContaining({ path: 'cohort.secret', code: 'FORBIDDEN_FIELD' }),
    ]);
  });

  it('strips a Markdown code fence around the JSON', () => {
    const fenced = '```json\n' + JSON.stringify(EN, null, 2) + '\n```';
    const result = parseCourseImport(fenced);
    expect(result.errors).toEqual([]);
    expect(result.ok).toBe(true);
  });

  it('accepts the legacy schemaVersion 1 in place of format', () => {
    const { format: _format, ...rest } = EN;
    const result = parseObject({ schemaVersion: 1, ...rest });
    expect(result.errors).toEqual([]);
    expect(result.document?.format).toBe('tpi.course-create/v1');
  });

  it('reports invalid JSON', () => {
    const result = parseCourseImport('{"format": ');
    expect(result.ok).toBe(false);
    expect(result.errors).toEqual([{ path: '', code: 'INVALID_JSON' }]);
  });

  it('refuses a document larger than the size limit', () => {
    const result = parseCourseImport(' '.repeat(COURSE_IMPORT_LIMITS.maxBytes + 1));
    expect(result.ok).toBe(false);
    expect(result.errors).toEqual([{ path: '', code: 'DOCUMENT_TOO_LARGE' }]);
  });

  it('refuses a document nested deeper than the depth limit', () => {
    const tooDeep =
      '{"a":'.repeat(COURSE_IMPORT_LIMITS.maxDepth + 1) +
      '1' +
      '}'.repeat(COURSE_IMPORT_LIMITS.maxDepth + 1);
    const result = parseCourseImport(tooDeep);
    expect(result.ok).toBe(false);
    expect(result.errors).toEqual([{ path: '', code: 'TOO_DEEP' }]);
  });

  it('names a missing key with its path, in the language the document is written in', () => {
    const es = rename(EN, ES_KEYS) as Dict;
    const cohort = { ...(es['cursada'] as Dict) };
    delete cohort['fechaInicio'];
    const result = parseObject({ ...es, cursada: cohort });
    expect(result.errors).toEqual([
      expect.objectContaining({ path: 'cursada.fechaInicio', code: 'REQUIRED' }),
    ]);
  });

  it('names a missing key with its English name when the document is in English', () => {
    const cohort = { ...EN.cohort } as Dict;
    delete cohort['startDate'];
    const result = parseObject({ ...EN, cohort });
    expect(result.errors).toEqual([
      expect.objectContaining({ path: 'cohort.startDate', code: 'REQUIRED' }),
    ]);
  });

  it('gives the line and column of invalid JSON when the engine reports a position', () => {
    const result = parseCourseImport('{\n  "format": "x",\n}');
    expect(result.errors).toEqual([
      expect.objectContaining({ code: 'INVALID_JSON_AT', params: { line: 3, column: 1 } }),
    ]);
  });

  it('takes the fenced JSON out of the prose an AI assistant writes around it', () => {
    const text =
      'Aqui tenes el curso:\n```json\n' + JSON.stringify(EN, null, 2) + '\n```\nSaludos.';
    const result = parseCourseImport(text);
    expect(result.errors).toEqual([]);
    expect(result.ok).toBe(true);
  });

  it('refuses two fenced blocks with MULTIPLE_DOCUMENTS and their count, applying nothing', () => {
    const block = '```json\n' + JSON.stringify(EN, null, 2) + '\n```';
    const result = parseCourseImport(`${block}\n\nY el segundo:\n${block}`);
    expect(result.ok).toBe(false);
    expect(result.document).toBeNull();
    expect(result.errors).toEqual([{ path: '', code: 'MULTIPLE_DOCUMENTS', params: { count: 2 } }]);
  });

  it('counts every fenced block of the text', () => {
    const block = '```json\n' + JSON.stringify(EN, null, 2) + '\n```';
    const result = parseCourseImport([block, block, block].join('\n'));
    expect(result.errors).toEqual([{ path: '', code: 'MULTIPLE_DOCUMENTS', params: { count: 3 } }]);
  });

  it('keeps a Markdown code sample inside a string, in plain JSON and in a fenced block', () => {
    const withCode = {
      ...EN,
      subject: { ...EN.subject, shortDescription: 'Ejemplo:\n```java\nint x = 1;\n```\nFin.' },
    };
    const json = JSON.stringify(withCode, null, 2);
    const plain = parseCourseImport(json);
    expect(plain.errors).toEqual([]);
    expect(plain.ok).toBe(true);
    const fenced = parseCourseImport('Aqui va:\n```json\n' + json + '\n```\nListo.');
    expect(fenced.errors).toEqual([]);
    expect(fenced.ok).toBe(true);
  });

  it('refuses an array with two course documents, with their count', () => {
    const result = parseCourseImport(JSON.stringify([EN, EN]));
    expect(result.ok).toBe(false);
    expect(result.errors).toEqual([{ path: '', code: 'MULTIPLE_DOCUMENTS', params: { count: 2 } }]);
  });

  it('keeps the generic type error for an array with one course document or none', () => {
    expect(parseCourseImport(JSON.stringify([EN]))).toMatchObject({
      ok: false,
      errors: [{ path: '', code: 'INVALID_TYPE' }],
    });
    expect(parseCourseImport(JSON.stringify([{ name: 'x' }, { name: 'y' }]))).toMatchObject({
      ok: false,
      errors: [{ path: '', code: 'INVALID_TYPE' }],
    });
  });
});

describe('stripCourseImportFence', () => {
  it('removes a json fence and keeps the content', () => {
    expect(stripCourseImportFence('```json\n{"a": 1}\n```')).toBe('{"a": 1}');
  });

  it('removes a plain fence and trims the text', () => {
    expect(stripCourseImportFence('  ```\n{"a": 1}\n```  ')).toBe('{"a": 1}');
  });

  it('leaves text without a fence as it is, trimmed', () => {
    expect(stripCourseImportFence('  {"a": 1}  ')).toBe('{"a": 1}');
  });
});

describe('practical template', () => {
  const STARTER = 'package ar.edu.utn;\n\npublic class Sumar {\n    // TODO\n}\n';
  const HIDDEN =
    'package ar.edu.utn.hidden;\n\nclass SumarHiddenTest {\n    @Test\n    void suma() {}\n}\n';
  const STARTER_PATH = 'src/main/java/ar/edu/utn/Sumar.java';
  const HIDDEN_PATH = 'tests/src/test/java/ar/edu/utn/hidden/SumarHiddenTest.java';

  /** The English course, with its units replaced by the given ones. */
  const withUnits = (units: Dict[]): Dict => {
    const doc = JSON.parse(JSON.stringify(EN)) as Dict;
    doc['units'] = units;
    return doc;
  };

  /** A course whose unit is written in Spanish, with one practical challenge of the given keys. */
  const withSpanishPractical = (challenge: Dict): Dict => {
    const doc = JSON.parse(JSON.stringify(EN)) as Dict;
    delete doc['units'];
    doc['unidades'] = [{ ref: 'u1', nombre: 'Unidad uno', desafios: [challenge] }];
    return doc;
  };

  /** The practical challenge of the first unit of a parsed document. */
  const challengeOf = (result: ReturnType<typeof parseCourseImport>): Dict =>
    result.document?.units[0].challenges[0] as unknown as Dict;

  it('reads the template in English keys into the canonical document', () => {
    const result = parseObject(
      withUnits([
        {
          ref: 'u1',
          name: 'Unidad uno',
          isVisible: true,
          challenges: [
            {
              ref: 'p1',
              type: 'PRACTICAL',
              title: 'Sumar',
              difficulty: 'BASIC',
              retries: 0,
              approvalThreshold: 50,
              statement: 'Enunciado.',
              language: 'JAVA',
              technologies: ['java'],
              template: {
                starterFiles: [{ path: STARTER_PATH, content: STARTER }],
                visibleTests: [],
                hiddenTests: [{ path: HIDDEN_PATH, content: HIDDEN }],
              },
            },
          ],
        },
      ]),
    );
    expect(result.errors).toEqual([]);
    expect(result.ok).toBe(true);
    expect(challengeOf(result)['template']).toEqual({
      starterFiles: [{ path: STARTER_PATH, content: STARTER }],
      visibleTests: [],
      hiddenTests: [{ path: HIDDEN_PATH, content: HIDDEN }],
    });
  });

  it('reads the template in Spanish keys: plantilla, codigoBase, testsOcultos, ruta, contenido', () => {
    const result = parseObject(
      withSpanishPractical({
        ref: 'p1',
        tipo: 'PRACTICO',
        titulo: 'Sumar',
        dificultad: 'BASICA',
        reintentos: 0,
        umbralAprobacion: 50,
        enunciado: 'Enunciado.',
        lenguaje: 'JAVA',
        tecnologias: ['java'],
        plantilla: {
          codigoBase: [{ ruta: STARTER_PATH, contenido: STARTER }],
          testsOcultos: [{ ruta: HIDDEN_PATH, contenido: HIDDEN }],
        },
      }),
    );
    expect(result.errors).toEqual([]);
    expect(challengeOf(result)['template']).toEqual({
      starterFiles: [{ path: STARTER_PATH, content: STARTER }],
      hiddenTests: [{ path: HIDDEN_PATH, content: HIDDEN }],
    });
  });

  it('reads the template in Portuguese keys: modelo, testesVisiveis, caminho, conteudo', () => {
    const visible = 'package ar.edu.utn.visible;\n\n@Test\nclass SumarVisibleTest {}\n';
    const result = parseObject(
      withSpanishPractical({
        ref: 'p1',
        tipo: 'PRATICO',
        titulo: 'Sumar',
        dificuldade: 'BASICA',
        tentativas: 0,
        limiarAprovacao: 50,
        enunciado: 'Enunciado.',
        linguagem: 'JAVA',
        tecnologias: ['java'],
        modelo: {
          codigoBase: [{ caminho: STARTER_PATH, conteudo: STARTER }],
          testesVisiveis: [
            {
              caminho: 'src/test/java/ar/edu/utn/visible/SumarVisibleTest.java',
              conteudo: visible,
            },
          ],
          testesOcultos: [{ caminho: HIDDEN_PATH, conteudo: HIDDEN }],
        },
      }),
    );
    expect(result.errors).toEqual([]);
    expect(challengeOf(result)['template']).toEqual({
      starterFiles: [{ path: STARTER_PATH, content: STARTER }],
      visibleTests: [
        { path: 'src/test/java/ar/edu/utn/visible/SumarVisibleTest.java', content: visible },
      ],
      hiddenTests: [{ path: HIDDEN_PATH, content: HIDDEN }],
    });
  });

  it('refuses an unknown key inside a template file with UNKNOWN_KEY at its path', () => {
    const result = parseObject(
      withUnits([
        {
          ref: 'u1',
          name: 'Unidad uno',
          isVisible: true,
          challenges: [
            {
              ref: 'p1',
              type: 'PRACTICAL',
              title: 'Sumar',
              difficulty: 'BASIC',
              retries: 0,
              approvalThreshold: 50,
              statement: 'Enunciado.',
              language: 'JAVA',
              technologies: ['java'],
              template: {
                starterFiles: [{ path: STARTER_PATH, content: STARTER, extra: 1 }],
                hiddenTests: [{ path: HIDDEN_PATH, content: HIDDEN }],
              },
            },
          ],
        },
      ]),
    );
    expect(result.ok).toBe(false);
    expect(result.errors).toEqual([
      expect.objectContaining({
        path: 'units[0].challenges[0].template.starterFiles[0].extra',
        code: 'UNKNOWN_KEY',
      }),
    ]);
  });

  it('refuses a template in a theoretical challenge with UNKNOWN_KEY', () => {
    const doc = JSON.parse(JSON.stringify(EN)) as Dict;
    const theoretical = ((doc['units'] as Dict[])[0]['challenges'] as Dict[])[0];
    theoretical['template'] = { hiddenTests: [] };
    const result = parseObject(doc);
    expect(result.errors).toEqual([
      expect.objectContaining({ path: 'units[0].challenges[0].template', code: 'UNKNOWN_KEY' }),
    ]);
  });

  it('reports a missing hidden test list with its own code, at the teacher key', () => {
    const result = parseObject(
      withSpanishPractical({
        ref: 'p1',
        tipo: 'PRACTICO',
        titulo: 'Sumar',
        dificultad: 'BASICA',
        reintentos: 0,
        umbralAprobacion: 50,
        enunciado: 'Enunciado.',
        lenguaje: 'JAVA',
        tecnologias: ['java'],
        plantilla: { codigoBase: [{ ruta: STARTER_PATH, contenido: STARTER }] },
      }),
    );
    expect(result.errors).toHaveLength(1);
    expect(result.errors[0]).toMatchObject({ code: 'PRACTICAL_TEMPLATE_HIDDEN_TESTS_REQUIRED' });
    expect(result.errors[0]?.path).toMatch(
      /^unidades\[0\]\.desafios\[0\]\.plantilla\.(testsOcultos|hiddenTests)$/,
    );
  });
});
