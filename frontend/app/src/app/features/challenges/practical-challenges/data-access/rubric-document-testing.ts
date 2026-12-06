import {
  CriteriaCatalog,
  CriteriaPreset,
  RubricDocument,
  RubricValidationResponse,
} from './rubric-document.models';

/** Catalog with one criterion with parameters, one with a list, and one JavaScript cannot evaluate. */
export const TEST_CATALOG: CriteriaCatalog = {
  categories: [
    {
      id: 'functions',
      name: 'Funciones',
      criteria: [
        {
          id: 'short_functions',
          name: 'Funciones cortas y simples',
          description: 'Cada función tiene que ser corta. Se mide la cantidad de sentencias.',
          defaultImportance: 'HIGH',
          params: [
            {
              id: 'max_statements',
              type: 'INTEGER',
              name: 'Máximo de sentencias por función',
              help: 'Sentencias sin contar comentarios',
              min: 5,
              max: 200,
              default: 25,
            },
          ],
          support: [
            { language: 'JAVA', applicability: 'APPLICABLE' },
            { language: 'JAVASCRIPT', applicability: 'APPLICABLE' },
          ],
        },
        {
          id: 'inheritance_polymorphism',
          name: 'Herencia y polimorfismo',
          description: 'Se cuentan las clases que heredan.',
          defaultImportance: 'LOW',
          params: [],
          support: [
            { language: 'JAVA', applicability: 'APPLICABLE' },
            {
              language: 'JAVASCRIPT',
              applicability: 'NOT_APPLICABLE',
              reason: 'Las interfaces no existen en JavaScript',
            },
          ],
        },
      ],
    },
    {
      id: 'project',
      name: 'Estructura del proyecto',
      criteria: [
        {
          id: 'project_structure',
          name: 'Estructura del proyecto',
          description: 'Revisa los archivos que tiene que tener el proyecto.',
          defaultImportance: 'LOW',
          params: [
            {
              id: 'required_files',
              type: 'TEXT_LIST',
              name: 'Archivos requeridos',
              help: 'Patrones de archivos que tienen que existir',
              min: 0,
              max: 30,
              default: [],
            },
          ],
          support: [
            { language: 'JAVA', applicability: 'APPLICABLE' },
            { language: 'JAVASCRIPT', applicability: 'APPLICABLE' },
          ],
        },
      ],
    },
  ],
};

/** What the backend exports for a challenge that never configured criteria. */
export const TEST_DOCUMENT: RubricDocument = {
  schemaVersion: 1,
  language: 'JAVA',
  base: {
    presetName: 'introductory',
    presetVersion: 1,
    weights: { correctness: 80, performance: 0, complexity: 0, style: 20 },
    correctnessThreshold: 50,
    styleChecks: ['NAMING', 'LONG_METHOD', 'DUPLICATE_LITERAL'],
  },
};

/** Document with the criteria block configured. */
export const TEST_DOCUMENT_WITH_CRITERIA: RubricDocument = {
  ...TEST_DOCUMENT,
  base: {
    ...TEST_DOCUMENT.base,
    weights: { correctness: 60, performance: 0, complexity: 0, style: 0 },
  },
  criteria: {
    blockWeight: 40,
    pendingPolicy: 'HOLD',
    items: [
      {
        criterionId: 'short_functions',
        enabled: true,
        importance: 'HIGH',
        params: { maxStatements: 30 },
      },
    ],
  },
};

/**
 * Validation answer for a document.
 * @param document the document that was validated
 * @returns a valid answer whose effective weights echo the weights of the document
 */
export const validationOf = (document: RubricDocument): RubricValidationResponse => ({
  valid: true,
  rubric: document,
  effectiveWeights: {
    dimensions: { ...document.base.weights, customCriteria: document.criteria?.blockWeight ?? 0 },
    items: (document.criteria?.items ?? []).map(item => ({
      criterionId: item.criterionId,
      enabled: item.enabled ?? true,
      applicability: 'APPLICABLE',
      weightInBlock: 100,
      weightOfTotal: document.criteria?.blockWeight ?? 0,
    })),
  },
  warnings: [],
});

/** Ready-made level that turns on the criterion with its default parameters. */
export const TEST_PRESET: CriteriaPreset = {
  id: 'introductory',
  name: 'Introductorio',
  description: 'Hábitos básicos',
  rubric: validationOf({
    schemaVersion: 1,
    language: 'JAVA',
    base: {
      weights: { correctness: 70, performance: 0, complexity: 0, style: 0 },
      styleChecks: [],
    },
    criteria: {
      blockWeight: 30,
      pendingPolicy: 'HOLD',
      items: [
        {
          criterionId: 'short_functions',
          enabled: true,
          importance: 'HIGH',
          params: { maxStatements: 25 },
        },
      ],
    },
  }),
};
