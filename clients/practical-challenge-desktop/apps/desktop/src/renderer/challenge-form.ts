import { AUTHORING_LIMITS, templateContentSchema, type TemplateContent } from '@tpi/contracts';
import { buildTemplateFiles, type TemplateIssue } from '@tpi/core';

/** Un caso de test del formulario, tal como está escrito (todo texto). La visibilidad la da el grupo. */
export interface CaseRow {
  readonly name: string;
  readonly input: string;
  readonly expectedOutput: string;
}

/** Un archivo del proyecto starter (un solo `Main.java` si se escribió en el editor). */
export interface StarterFileRow {
  readonly path: string;
  readonly content: string;
}

/**
 * Lo que el profesor escribe: SOLO contenido. La metadata (id, curso, título, dificultad, tipo,
 * lenguaje) llega de Motor en el canje, se muestra de solo lectura y no es parte del formulario.
 */
export interface ChallengeFormValues {
  readonly statement: string;
  readonly starterFiles: readonly StarterFileRow[];
  readonly publicCases: readonly CaseRow[];
  readonly privateCases: readonly CaseRow[];
}

export type CaseGroup = 'public' | 'private';

/** El campo del formulario al que apunta un problema: `public.<n>.<campo>` es el caso n (desde 0). */
export type FormField =
  | 'statement'
  | 'starterCode'
  | 'publicCases'
  | 'privateCases'
  | `${CaseGroup}.${number}.${'name' | 'input' | 'expectedOutput'}`;

export interface FormIssue {
  readonly field: FormField;
  readonly message: string;
}

export type FormValidation =
  /** Lo que se publica: el contenido que el core convierte en los archivos del template. */
  | { readonly ok: true; readonly content: TemplateContent }
  | {
      readonly ok: false;
      /** Los mismos mensajes de `issues`, para la lista del panel de estado. */
      readonly problems: readonly string[];
      /** Un problema por campo, para marcar cada campo en pantalla. */
      readonly issues: readonly FormIssue[];
    };

const kb = (bytes: number): number => Math.round(bytes / 1024);
const mb = (bytes: number): number => Math.round(bytes / (1024 * 1024));

function statementIssues(statement: string): FormIssue[] {
  if (statement.trim() === '') {
    return [{ field: 'statement', message: 'The statement is required.' }];
  }
  return statement.trim().length > AUTHORING_LIMITS.maxStatementLength
    ? [
        {
          field: 'statement',
          message: `The statement is longer than ${AUTHORING_LIMITS.maxStatementLength} characters.`,
        },
      ]
    : [];
}

function starterIssues(files: readonly StarterFileRow[]): FormIssue[] {
  if (!files.some((file) => file.content.trim() !== '')) {
    return [{ field: 'starterCode', message: 'The starter code is required.' }];
  }
  const encoder = new TextEncoder();
  if (files.some((file) => encoder.encode(file.content).length > AUTHORING_LIMITS.maxFileBytes)) {
    return [
      {
        field: 'starterCode',
        message: `A starter file is larger than ${kb(AUTHORING_LIMITS.maxFileBytes)} KB.`,
      },
    ];
  }
  return [];
}

function caseIssues(group: CaseGroup, rows: readonly CaseRow[]): FormIssue[] {
  const noun = group === 'public' ? 'Public' : 'Private';
  const issues: FormIssue[] = [];
  if (group === 'public' && rows.length === 0) {
    issues.push({ field: 'publicCases', message: 'Add at least one public case.' });
  }
  if (rows.length > AUTHORING_LIMITS.maxCasesPerGroup) {
    issues.push({
      field: group === 'public' ? 'publicCases' : 'privateCases',
      message: `There are more than ${AUTHORING_LIMITS.maxCasesPerGroup} ${group} cases.`,
    });
  }
  rows.forEach((row, index) => {
    const label = `${noun} case ${index + 1}`;
    if (row.name.trim() === '') {
      issues.push({ field: `${group}.${index}.name`, message: `${label}: the name is required.` });
    }
    if (row.expectedOutput === '') {
      issues.push({
        field: `${group}.${index}.expectedOutput`,
        message: `${label}: the expected output is required.`,
      });
    }
    const limit = `${label}: the input and the output are limited to ${AUTHORING_LIMITS.maxCaseTextLength} characters.`;
    if (row.input.length > AUTHORING_LIMITS.maxCaseTextLength) {
      issues.push({ field: `${group}.${index}.input`, message: limit });
    }
    if (row.expectedOutput.length > AUTHORING_LIMITS.maxCaseTextLength) {
      issues.push({ field: `${group}.${index}.expectedOutput`, message: limit });
    }
  });
  return issues;
}

/** Lo que el armado del template (core) objeta y las reglas por campo no vieron. */
const TEMPLATE_ISSUE: Readonly<Record<TemplateIssue, FormIssue>> = {
  'statement-missing': { field: 'statement', message: 'The statement is required.' },
  'starter-missing': { field: 'starterCode', message: 'The starter code is required.' },
  'starter-path-unsafe': {
    field: 'starterCode',
    message: 'A starter file has a path that points outside the project.',
  },
  'starter-path-duplicate': {
    field: 'starterCode',
    message: 'Two starter files have the same path.',
  },
  'public-case-missing': { field: 'publicCases', message: 'Add at least one public case.' },
  'case-incomplete': {
    field: 'publicCases',
    message: 'A test case is missing its name or output.',
  },
  'template-too-many-files': {
    field: 'starterCode',
    message: `The challenge has more than ${AUTHORING_LIMITS.maxTemplateFiles} files.`,
  },
  'template-too-large': {
    field: 'starterCode',
    message: `The challenge content is larger than ${mb(AUTHORING_LIMITS.maxTemplateBytes)} MB.`,
  },
};

const failure = (issues: readonly FormIssue[]): FormValidation => ({
  ok: false,
  problems: issues.map((issue) => issue.message),
  issues,
});

/**
 * Valida el contenido antes de publicar. Los textos de error son para el profesor; la última palabra
 * la tienen el schema del contrato y el armado del template (`buildTemplateFiles`), que el main vuelve
 * a aplicar.
 * TODO: i18n de los textos de pantalla.
 */
export function validateChallengeForm(values: ChallengeFormValues): FormValidation {
  const issues = [
    ...statementIssues(values.statement),
    ...starterIssues(values.starterFiles),
    ...caseIssues('public', values.publicCases),
    ...caseIssues('private', values.privateCases),
  ];
  if (issues.length > 0) {
    return failure(issues);
  }
  const content = templateContentSchema.safeParse({
    statement: values.statement,
    starterFiles: values.starterFiles.map(({ path, content }) => ({ path, content })),
    publicCases: values.publicCases.map(({ name, input, expectedOutput }) => ({
      name,
      input,
      expectedOutput,
    })),
    privateCases: values.privateCases.map(({ name, input, expectedOutput }) => ({
      name,
      input,
      expectedOutput,
    })),
  });
  if (!content.success) {
    return failure([{ field: 'statement', message: 'Some values are not valid. Check the form.' }]);
  }
  const built = buildTemplateFiles(content.data);
  if (!built.ok) {
    return failure(built.error.map((issue) => TEMPLATE_ISSUE[issue]));
  }
  return { ok: true, content: content.data };
}
