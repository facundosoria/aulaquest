import type { CourseBaseResponse } from '../course-base.models';
import type { CohortModality, CreateCourseCohortRequest } from '../course-cohort.models';
import type {
  ComposeContentRequest,
  LevelKind,
} from '../../../challenges/theoretical-challenges/data-access/content-catalog.models';
import { ChallengeType as PracticalModality } from '../../../challenges/practical-challenges/data-access/practical-challenges.models';
import type { CreateChallengeRequest } from '../../../challenges/types/challenge-response';
import type { TheoryItemRequest } from '../../../challenges/theoretical-challenges/data-access/theory-bank.models';
import { frontNodeTypeToBackend } from '../../../roadmap/data-access/roadmap-http/roadmap-mapper';
import type { BackendNodeType } from '../../../roadmap/data-access/roadmap-http/backend-roadmap.dto';

import type {
  CourseImportCohortPayload,
  CourseImportCreateRequest,
  CourseImportElementKind,
  CourseImportPayload,
  CourseImportPayloadUnit,
  CourseImportSubjectRef,
} from './course-import.api.models';
import { ROADMAP_SYNC_STEP_KEY, stepKeys } from './course-import.api.models';
import {
  COURSE_IMPORT_FORMAT,
  type CohortModalityCanonical,
  type CohortVisibilityCanonical,
  type CourseImportDocument,
  type ImportChallenge,
  type ImportCohort,
  type ImportDifficulty,
  type ImportLivesPolicy,
  type ImportPracticalChallenge,
  type ImportQuestionType,
  type ImportSection,
  type ImportSubject,
  type ImportTheoreticalChallenge,
  type ImportTheoryQuestion,
  type ImportUnit,
} from './course-import.schema';

/* ------------------------------------------------------------------------------------------------
 * Document -> cohort form
 * ---------------------------------------------------------------------------------------------- */

/**
 * The cohort form fields a document fills. Names and value formats are the ones of the cohort
 * modal's signals: dates are ISO (`yyyy-mm-dd`), `maxStudents` is text, `tags` a comma-separated text.
 */
export interface CourseImportFormPatch {
  /** The chosen subject; empty unless the subject matched exactly one. */
  readonly courseBaseId: string;
  /** Professor emails as the document wrote them; resolved against the professors list by `mapDocumentToForm`. */
  readonly assignedProfessorEmails: readonly string[];
  readonly displayName: string;
  /** Short description of the course (the modal's `description`). */
  readonly description: string;
  readonly longDescription: string;
  readonly color: string;
  readonly tags: string;
  readonly visibility: 'PUBLIC' | 'PRIVATE';
  readonly gitOrganization: string;
  readonly startDate: string;
  readonly endDate: string;
  readonly modality: CohortModality;
  readonly startTime: string;
  readonly endTime: string;
  readonly classroom: string;
  readonly enrollmentStartDate: string;
  readonly maxStudents: string;
  readonly enrollmentDeadline: string;
  readonly aiEnabled: boolean;
}

/** A subject the course base list offers: the same shape the cohort modal receives. */
export type CourseImportSubjectOption = CourseBaseResponse;

/** A professor the picker offers. Structural: the cohort modal's `ProfessorOption` fits. */
export interface CourseImportProfessorOption {
  readonly id: string;
  readonly name: string;
  readonly email?: string;
  readonly role?: string;
}

/** Which subject the document refers to, among the subjects the user can pick. */
export type CourseImportSubjectMatch =
  | { readonly kind: 'single'; readonly id: string }
  | { readonly kind: 'multiple'; readonly candidateIds: readonly string[] }
  | { readonly kind: 'none' };

/** What the cohort form shows after reading a document. */
export interface CourseImportFormMapping {
  readonly patch: CourseImportFormPatch;
  readonly subject: CourseImportSubjectMatch;
  /** Professors found by email, in the document's order. */
  readonly professors: readonly CourseImportProfessorOption[];
  /** Professor emails with no professor in the list. The user chooses them, or they are left out. */
  readonly unresolvedProfessorEmails: readonly string[];
  /** Fields of `patch` that hold a value (not an empty text or list). */
  readonly filledFieldCount: number;
}

/**
 * Lower case, without accents and with single spaces, so names compare the way a person reads them.
 * @param value the text
 * @returns the comparable text
 */
export function normalizeComparableText(value: string): string {
  return value
    .normalize('NFD')
    .replace(/\p{Diacritic}/gu, '')
    .toLowerCase()
    .replace(/\s+/g, ' ')
    .trim();
}

/**
 * Subject of the document among the given course bases: a base matches when its name or its short
 * name equals the document's name or short name, ignoring accents and case.
 */
function matchSubject(
  subject: ImportSubject,
  courseBases: readonly CourseImportSubjectOption[],
): CourseImportSubjectMatch {
  const wanted = new Set(
    [subject.name, subject.shortName ?? '']
      .map(normalizeComparableText)
      .filter(text => text !== ''),
  );
  const ids = [
    ...new Set(
      courseBases
        .filter(base =>
          [base.name, base.shortName ?? ''].some(
            value => value !== '' && wanted.has(normalizeComparableText(value)),
          ),
        )
        .map(base => base.id),
    ),
  ];
  if (ids.length === 0) return { kind: 'none' };
  if (ids.length === 1) return { kind: 'single', id: ids[0] };
  return { kind: 'multiple', candidateIds: ids };
}

/**
 * Reads a document into the values of the cohort form, and resolves its subject and professors
 * against what the user can pick. Nothing is created here.
 * @param doc the canonical document
 * @param ctx the subjects and professors the form offers
 * @returns the form values, the subject and professor matches, and the count of filled fields
 */
export function mapDocumentToForm(
  doc: CourseImportDocument,
  ctx: {
    readonly courseBases: readonly CourseImportSubjectOption[];
    readonly professors: readonly CourseImportProfessorOption[];
  },
): CourseImportFormMapping {
  const cohort = doc.cohort;
  const subject = matchSubject(doc.subject, ctx.courseBases);

  const byEmail = new Map<string, CourseImportProfessorOption>();
  for (const professor of ctx.professors) {
    if (professor.email) byEmail.set(normalizeComparableText(professor.email), professor);
  }
  const professors: CourseImportProfessorOption[] = [];
  const unresolved = new Set<string>();
  for (const email of cohort.professors) {
    const found = byEmail.get(normalizeComparableText(email));
    if (found) {
      if (!professors.includes(found)) professors.push(found);
    } else {
      unresolved.add(email);
    }
  }

  const patch: CourseImportFormPatch = {
    courseBaseId: subject.kind === 'single' ? subject.id : '',
    assignedProfessorEmails: [...cohort.professors],
    displayName: cohort.displayName,
    description: cohort.shortDescription ?? '',
    longDescription: cohort.longDescription ?? '',
    color: cohort.color ?? '',
    tags: cohort.tags.join(', '),
    visibility: cohort.visibility,
    gitOrganization: cohort.gitOrganization ?? '',
    startDate: cohort.startDate,
    endDate: cohort.endDate,
    modality: cohort.modality,
    startTime: cohort.startTime ?? '',
    endTime: cohort.endTime ?? '',
    classroom: cohort.classroom ?? '',
    enrollmentStartDate: cohort.enrollmentStartDate ?? '',
    maxStudents: cohort.maxStudents === undefined ? '' : String(cohort.maxStudents),
    enrollmentDeadline: cohort.enrollmentDeadline ?? '',
    aiEnabled: cohort.aiEnabled,
  };
  const filledFieldCount = Object.values(patch).filter(value =>
    Array.isArray(value) ? value.length > 0 : value !== '',
  ).length;

  return {
    patch,
    subject,
    professors,
    unresolvedProfessorEmails: [...unresolved],
    filledFieldCount,
  };
}

/* ------------------------------------------------------------------------------------------------
 * Document -> Courses payload, stored payload -> document, and the plan of remote steps
 * ---------------------------------------------------------------------------------------------- */

/** Arguments of {@link buildCourseImportRequest}: the cohort is the one the modal's submit produced. */
export interface CourseImportRequestArgs {
  readonly importId: string;
  readonly subject: CourseImportSubjectRef;
  /** The modal's own cohort payload: the values the teacher reviewed, which override the document. */
  readonly cohort: CreateCourseCohortRequest;
}

/** Drops the keys whose value is undefined, so the body carries only what the document has. */
function dropUndefined<T extends object>(value: T): T {
  return Object.fromEntries(Object.entries(value).filter(([, entry]) => entry !== undefined)) as T;
}

/** A text of the modal's settings: the trimmed value, or undefined when the teacher left it empty. */
function settingText(settings: Readonly<Record<string, unknown>>, key: string): string | undefined {
  const value = settings[key];
  return typeof value === 'string' && value.trim() !== '' ? value.trim() : undefined;
}

/** Emails of the professors the modal's settings carry (the ones with an account). */
function settingProfessorEmails(settings: Readonly<Record<string, unknown>>): string[] {
  const professors = settings['professors'];
  if (!Array.isArray(professors)) return [];
  return professors.flatMap((professor: unknown) => {
    const email = (professor as { email?: unknown } | null)?.email;
    return typeof email === 'string' && email !== '' ? [email] : [];
  });
}

/**
 * Cohort of the payload: the canonical cohort, overridden by the values the teacher reviewed in the
 * form. The form drops the fields left empty, so an optional field the form does not carry is sent
 * as empty, not as the document's value: the teacher's last word counts. The dates, the modality and
 * the AI switch always come from the form.
 * @param canonical the cohort of the document
 * @param form the cohort payload the modal built
 * @returns the cohort payload of the import
 */
export function cohortPayloadOf(
  canonical: ImportCohort,
  form: CreateCourseCohortRequest,
): CourseImportCohortPayload {
  const settings: Readonly<Record<string, unknown>> = form.settings ?? {};
  const tags = settings['tags'];
  const maxStudents = settings['maxStudents'];
  return dropUndefined({
    displayName: settingText(settings, 'displayName') ?? canonical.displayName,
    shortDescription: settingText(settings, 'shortDescription'),
    longDescription: settingText(settings, 'longDescription'),
    startDate: form.startDate,
    endDate: form.endDate,
    modality: (settingText(settings, 'modality') ?? canonical.modality) as CohortModalityCanonical,
    startTime: settingText(settings, 'startTime'),
    endTime: settingText(settings, 'endTime'),
    classroom: settingText(settings, 'classroom'),
    maxStudents: typeof maxStudents === 'number' ? maxStudents : undefined,
    enrollmentStartDate: settingText(settings, 'enrollmentStartDate'),
    enrollmentDeadline: settingText(settings, 'enrollmentDeadline'),
    color: settingText(settings, 'color'),
    tags: Array.isArray(tags)
      ? tags.filter((tag): tag is string => typeof tag === 'string' && tag !== '')
      : [],
    visibility: (settingText(settings, 'visibility') ??
      canonical.visibility) as CohortVisibilityCanonical,
    gitOrganization: settingText(settings, 'gitOrganization') ?? form.organization,
    aiEnabled: form.aiEnabled ?? canonical.aiEnabled,
    // The form has no biome picker: the document's list goes as written. Absent means all biomes.
    biomes: canonical.biomes ? [...canonical.biomes] : undefined,
    professors: settingProfessorEmails(settings),
    professorIds: [...(form.professorIds ?? [])],
  });
}

/** A section of the payload: its materials, quizzes and pending files, without challenges. */
function sectionPayload(section: ImportSection): ImportSection {
  return dropUndefined<ImportSection>({
    ref: section.ref,
    name: section.name,
    description: section.description,
    isVisible: section.isVisible,
    materials: section.materials.map(material =>
      dropUndefined({
        ref: material.ref,
        type: material.type,
        title: material.title,
        url: material.url,
        description: material.description,
      }),
    ),
    quizzes: section.quizzes.map(quiz =>
      dropUndefined({
        ref: quiz.ref,
        title: quiz.title,
        description: quiz.description,
        questions: quiz.questions.map(question => ({
          ref: question.ref,
          text: question.text,
          options: question.options.map(option => ({ text: option.text, correct: option.correct })),
        })),
      }),
    ),
    pendingFiles: section.pendingFiles.map(file =>
      dropUndefined({ name: file.name, description: file.description }),
    ),
  });
}

/** A challenge of the payload: the fields of its type, with its theory questions when it has them. */
function challengePayload(challenge: ImportChallenge): ImportChallenge {
  const base = {
    ref: challenge.ref,
    title: challenge.title,
    description: challenge.description,
    difficulty: challenge.difficulty,
    retries: challenge.retries,
    approvalThreshold: challenge.approvalThreshold,
    livesPolicy: challenge.livesPolicy,
  };
  if (challenge.type === 'THEORETICAL') {
    return dropUndefined<ImportTheoreticalChallenge>({
      ...base,
      type: 'THEORETICAL',
      questions: challenge.questions.map(question =>
        dropUndefined({
          ref: question.ref,
          type: question.type,
          statement: question.statement,
          options: question.options?.map(option => ({
            text: option.text,
            correct: option.correct,
          })),
          answer: question.answer,
          tolerance: question.tolerance,
          rubric: question.rubric,
        }),
      ),
    });
  }
  return dropUndefined<ImportPracticalChallenge>({
    ...base,
    type: 'PRACTICAL',
    statement: challenge.statement,
    language: challenge.language,
    technologies: [...challenge.technologies],
    stack: challenge.stack,
    frontend: challenge.frontend,
    persistence: challenge.persistence,
    practicalType: challenge.practicalType,
    template: challenge.template,
  });
}

/**
 * A unit of the payload, with its sections and its challenges. The unit's own materials and pending
 * files are left out: Courses does not know them, the front creates them after the import.
 */
function unitPayload(unit: ImportUnit): CourseImportPayloadUnit {
  return dropUndefined<CourseImportPayloadUnit>({
    ref: unit.ref,
    name: unit.name,
    description: unit.description,
    isVisible: unit.isVisible,
    sections: unit.sections.map(sectionPayload),
    challenges: unit.challenges.map(challengePayload),
  });
}

/**
 * Body of `POST /course/course-imports` for a document: `{ importId, payload }`. The payload is the
 * canonical document, with the cohort overridden by the modal's form and the subject the modal
 * resolved. Nothing that is not part of the payload is sent (no plan, no expected steps, no flags).
 * @param doc the canonical document
 * @param args the import UUID, the subject and the cohort the form built
 * @returns the request body
 */
export function buildCourseImportRequest(
  doc: CourseImportDocument,
  args: CourseImportRequestArgs,
): CourseImportCreateRequest {
  return {
    importId: args.importId,
    payload: dropUndefined({
      format: COURSE_IMPORT_FORMAT,
      subject: args.subject,
      cohort: cohortPayloadOf(doc.cohort, args.cohort),
      units: doc.units.map(unitPayload),
    }),
  };
}

/** What an import document creates, counted for the summary of an import an agent prepared. */
export interface CourseImportDocumentCounts {
  readonly units: number;
  readonly sections: number;
  readonly theoreticalChallenges: number;
  readonly practicalChallenges: number;
}

/**
 * Counts the units, sections and challenges of a document, by challenge type.
 * @param doc the document, from a payload or from the teacher's file
 * @returns the counts the summary shows
 */
export function documentCounts(doc: CourseImportDocument): CourseImportDocumentCounts {
  const challenges = doc.units.flatMap(unit => unit.challenges);
  return {
    units: doc.units.length,
    sections: doc.units.reduce((total, unit) => total + unit.sections.length, 0),
    theoreticalChallenges: challenges.filter(challenge => challenge.type === 'THEORETICAL').length,
    practicalChallenges: challenges.filter(challenge => challenge.type === 'PRACTICAL').length,
  };
}

/**
 * The canonical document of a payload Courses stored. The payload is the same shape, so this only
 * fills what the document model requires: the subject name (empty when the import referred to an
 * existing course base) and the cohort lists.
 * @param payload the payload of an import read back from Courses
 * @returns the canonical document
 */
export function documentOfPayload(payload: CourseImportPayload): CourseImportDocument {
  const { professorIds: _professorIds, ...cohort } = payload.cohort;
  return {
    format: COURSE_IMPORT_FORMAT,
    subject: 'create' in payload.subject ? { ...payload.subject.create } : { name: '' },
    cohort: { ...cohort, tags: cohort.tags ?? [], professors: cohort.professors ?? [] },
    units: payload.units.map(unit => ({
      ...unit,
      isVisible: unit.isVisible ?? true,
      // Courses does not keep the unit's own materials or pending files: they are not in the payload.
      materials: [],
      pendingFiles: [],
      challenges: unit.challenges ?? [],
      sections: (unit.sections ?? []).map(section => ({
        ...section,
        isVisible: section.isVisible ?? true,
        materials: section.materials ?? [],
        quizzes: section.quizzes ?? [],
        pendingFiles: section.pendingFiles ?? [],
      })),
    })),
  };
}

/**
 * One remote step of the plan. `ref` is the document element the step is about; the optional refs
 * link a step to the challenge, unit or section it depends on.
 */
export interface CourseImportPlanStep {
  readonly stepKey: string;
  readonly kind: Exclude<CourseImportElementKind, 'course'>;
  readonly ref: string;
  /** Challenge the step belongs to (its own challenge for the challenge step). */
  readonly challengeRef?: string;
  /** Unit a challenge is placed in: the roadmap node goes to its roadmap section. */
  readonly unitRef?: string;
  /** Section a material or quiz is published in. */
  readonly sectionRef?: string;
}

/**
 * Whether Courses expects the step (it is in the backend's `expectedSteps`). The roadmap sync is not
 * one: the front calls it and never records it.
 * @param step the step of the plan
 * @returns true when the step must be resolved to complete the import
 */
export function isExpectedStep(step: CourseImportPlanStep): boolean {
  return step.kind !== 'roadmap-sync';
}

/**
 * The steps of a document, in execution order: per section its materials (GitHub repositories
 * included) and quizzes, then the roadmap sync, then per challenge in document order (challenge, its
 * theory items and content or its practical, its roadmap node, its publication). Only the steps the document asks
 * for are listed.
 * @param doc the canonical document
 * @returns the steps
 */
export function buildCourseImportPlan(doc: CourseImportDocument): readonly CourseImportPlanStep[] {
  const steps: CourseImportPlanStep[] = [];
  for (const unit of doc.units) {
    for (const section of unit.sections) {
      for (const material of section.materials) {
        steps.push(
          material.type === 'GITHUB_REPO'
            ? {
                stepKey: stepKeys.github(material.ref),
                kind: 'github',
                ref: material.ref,
                sectionRef: section.ref,
              }
            : {
                stepKey: stepKeys.material(material.ref),
                kind: 'material',
                ref: material.ref,
                sectionRef: section.ref,
              },
        );
      }
      for (const quiz of section.quizzes) {
        steps.push({
          stepKey: stepKeys.quiz(quiz.ref),
          kind: 'quiz',
          ref: quiz.ref,
          sectionRef: section.ref,
        });
      }
    }
  }
  steps.push({ stepKey: ROADMAP_SYNC_STEP_KEY, kind: 'roadmap-sync', ref: '' });
  for (const unit of doc.units) {
    for (const challenge of unit.challenges) {
      steps.push(...challengeSteps(challenge, unit.ref));
    }
  }
  return steps;
}

/** The steps of one challenge, in the order they run. */
function challengeSteps(challenge: ImportChallenge, unitRef: string): CourseImportPlanStep[] {
  const ref = challenge.ref;
  const steps: CourseImportPlanStep[] = [
    { stepKey: stepKeys.challenge(ref), kind: 'challenge', ref, challengeRef: ref, unitRef },
  ];
  if (challenge.type === 'THEORETICAL') {
    for (const question of challenge.questions) {
      steps.push({
        stepKey: stepKeys.theoryItem(question.ref),
        kind: 'theory-item',
        ref: question.ref,
        challengeRef: ref,
      });
    }
    steps.push({
      stepKey: stepKeys.theoryContent(ref),
      kind: 'theory-content',
      ref,
      challengeRef: ref,
    });
  } else {
    steps.push({ stepKey: stepKeys.practical(ref), kind: 'practical', ref, challengeRef: ref });
    if (challenge.template !== undefined) {
      steps.push({ stepKey: stepKeys.template(ref), kind: 'template', ref, challengeRef: ref });
    }
  }
  steps.push({
    stepKey: stepKeys.roadmapNode(ref),
    kind: 'roadmap-node',
    ref,
    challengeRef: ref,
    unitRef,
  });
  steps.push({ stepKey: stepKeys.publish(ref), kind: 'publish', ref, challengeRef: ref });
  return steps;
}

/**
 * Step keys Courses expects for a document, in execution order (its `expectedSteps`). The roadmap
 * sync is left out, since Courses does not know it.
 * @param doc the canonical document
 * @returns the keys
 */
export function buildExpectedSteps(doc: CourseImportDocument): string[] {
  return buildCourseImportPlan(doc)
    .filter(isExpectedStep)
    .map(step => step.stepKey);
}

/* ------------------------------------------------------------------------------------------------
 * Question, challenge and content mappers (the bodies of the Motor, Theoretical and Roadmap calls)
 * ---------------------------------------------------------------------------------------------- */

/** Options of {@link mapTheoryQuestion}. */
export interface TheoryQuestionMapOptions {
  /**
   * Open answers only: whether the AI proposes the correction. Left out, the backend keeps its
   * default for a creation (off). The orchestrator passes the cohort's AI switch.
   */
  readonly aiCorrection?: boolean;
}

/**
 * Body of `POST /theoretical-challenge/items` for one question, as the theory item editor builds it
 * (`buildRequest` of the item form). Mapped types:
 * - MULTIPLE_CHOICE: one correct option is `criterion.correctIndex`; several are `multipleAnswers` with
 *   the ALL_OR_NOTHING scoring the editor uses.
 * - TRUE_FALSE: `criterion.correctValue`.
 * - SHORT_ANSWER: `criterion.answers`, with the answer as the only accepted text.
 * - NUMERIC: `criterion.expected_value` and `criterion.tolerance` (snake_case, as the editor sends them).
 * - OPEN_ANSWER: the statement is the prompt (`payload` is empty, as the editor sends it when no
 *   instructions are written); the answer becomes the professor's `rubric` when there is one.
 * @param question the question of the document
 * @param options open-answer AI correction switch
 * @returns the item body
 * @throws Error for a question type the document model does not know
 */
export function mapTheoryQuestion(
  question: ImportTheoryQuestion,
  options: TheoryQuestionMapOptions = {},
): TheoryItemRequest {
  const statement = question.statement;
  switch (question.type) {
    case 'MULTIPLE_CHOICE': {
      const correct = (question.options ?? []).flatMap((option, index) =>
        option.correct ? [index] : [],
      );
      const texts = (question.options ?? []).map(option => option.text.trim());
      if (correct.length > 1) {
        return {
          statement,
          type: 'MULTIPLE_CHOICE',
          payload: { options: texts, multipleAnswers: true },
          criterion: {
            correctIndex: correct[0],
            correctIndexes: correct,
            scoring: { mode: 'ALL_OR_NOTHING', floor: 0 },
          },
        };
      }
      return {
        statement,
        type: 'MULTIPLE_CHOICE',
        payload: { options: texts },
        criterion: { correctIndex: correct[0] ?? 0 },
      };
    }
    case 'TRUE_FALSE':
      return {
        statement,
        type: 'TRUE_FALSE',
        payload: {},
        criterion: { correctValue: question.answer === true },
      };
    case 'SHORT_ANSWER': {
      const answer = String(question.answer ?? '').trim();
      return {
        statement,
        type: 'SHORT_ANSWER',
        payload: {},
        criterion: { answers: answer === '' ? [] : [answer] },
      };
    }
    case 'NUMERIC':
      return {
        statement,
        type: 'NUMERIC',
        payload: {},
        criterion: {
          expected_value: Number(question.answer),
          tolerance: question.tolerance ?? 0,
        },
      };
    case 'OPEN_ANSWER': {
      const rubric = question.rubric?.trim() ?? '';
      return {
        statement,
        type: 'OPEN_ANSWER',
        payload: {},
        ...(rubric ? { criterion: { rubric } } : {}),
        ...(options.aiCorrection !== undefined ? { aiCorrection: options.aiCorrection } : {}),
      };
    }
    default:
      return unsupportedQuestion(question.type);
  }
}

function unsupportedQuestion(type: ImportQuestionType): never {
  throw new Error(`Unsupported theory question type: ${type}`);
}

/**
 * Points of the questions of one quiz: they add up to exactly 100, split in cents, with the extra
 * cents given to the first questions.
 * @param count how many questions the quiz has
 * @returns the points of each question, in order
 */
export function splitTheoryPoints(count: number): number[] {
  if (count <= 0) return [];
  const totalCents = 10000;
  const base = Math.floor(totalCents / count);
  const extra = totalCents - base * count;
  return Array.from({ length: count }, (_, index) => (base + (index < extra ? 1 : 0)) / 100);
}

/** Motor body of a challenge: always with `autoPublish: false` (`auto_publish` on the wire) and the cohort. */
export type CourseImportMotorBody = CreateChallengeRequest & { readonly autoPublish: false };

/**
 * Body of `POST /engine-challenge/challenges` for a challenge of the document. A practical challenge
 * has no description of its own in the Motor, so its statement is sent there.
 * @param challenge the challenge of the document
 * @returns the Motor body, never published
 */
export function mapChallengeToMotor(
  challenge: ImportChallenge,
  cohortId: string,
): CourseImportMotorBody {
  const description =
    challenge.description ?? (challenge.type === 'PRACTICAL' ? challenge.statement : '');
  return {
    title: challenge.title,
    description,
    type: challenge.type,
    difficulty: challenge.difficulty,
    retries: challenge.retries,
    approvalThreshold: challenge.approvalThreshold,
    autoPublish: false,
    courseCohortId: cohortId,
  };
}

/** Body of the practical provisioning, the same fields the practical create flow sends. */
export interface PracticalChallengeCreateBody {
  readonly challengeId: string;
  readonly courseId: string;
  readonly courseCohortId: string;
  readonly type: PracticalModality;
  readonly title: string;
  readonly statement: string;
  readonly difficulty: ImportDifficulty;
  readonly language: string;
  /** Upper case, as the backend's enum; left out when the challenge has no frontend. */
  readonly frontendKind?: string;
  /** Lower case technology ids. */
  readonly technologies: readonly string[];
  readonly stackId?: string;
  /** Upper case (`H2`); left out when the challenge has no persistence. */
  readonly persistenceKind?: string;
}

/** Inputs of {@link mapPracticalRequest} that the document does not carry. */
export interface PracticalRequestContext {
  /** Id of the Motor challenge the practical belongs to. */
  readonly challengeId: string;
  /** Course base (subject) of the cohort. */
  readonly courseId: string;
  readonly courseCohortId: string;
}

/**
 * Body of the practical provisioning for a practical challenge of the document. It mirrors the body
 * of `ensureFromMotor`: enum values in upper case, `persistenceKind` as the backend writes it
 * (`H2`). The modality is `practicalType` of the document, or ALGORITHMS_WITH_AUTOMATIC_TESTS when
 * the document leaves it out.
 * @param challenge the practical challenge of the document
 * @param context the identifiers the document does not carry
 * @returns the body
 */
export function mapPracticalRequest(
  challenge: ImportPracticalChallenge,
  context: PracticalRequestContext,
): PracticalChallengeCreateBody {
  const frontend = challenge.frontend?.trim().toUpperCase() ?? '';
  const persistence = challenge.persistence?.trim().toUpperCase() ?? '';
  return {
    challengeId: context.challengeId,
    courseId: context.courseId,
    courseCohortId: context.courseCohortId,
    type: challenge.practicalType ?? PracticalModality.AlgorithmsWithAutomaticTests,
    title: challenge.title,
    statement: challenge.statement,
    difficulty: challenge.difficulty,
    language: challenge.language.trim().toUpperCase(),
    ...(frontend && frontend !== 'NONE' ? { frontendKind: frontend } : {}),
    technologies: challenge.technologies.map(technology => technology.trim().toLowerCase()),
    ...(challenge.stack ? { stackId: challenge.stack } : {}),
    ...(persistence && persistence !== 'NONE' ? { persistenceKind: persistence } : {}),
  };
}

/** Body of `POST /roadmap/sections/{id}/nodes` for a challenge. */
export interface RoadmapNodeCreateBody {
  readonly type: BackendNodeType;
  readonly name: string;
  readonly sortOrder: number;
  readonly mandatory: boolean;
  readonly challengeId: string;
  /** Sent only when the challenge says it; absent is the backend default (STANDARD). */
  readonly livesPolicy?: ImportLivesPolicy;
  /** Always true: the node waits on its own until its challenge is published. */
  readonly available: true;
}

/**
 * Body of a roadmap node for a challenge. Nodes are mandatory: the document has no field for it. They
 * are created on and wait for the publication of their challenge.
 * @param challenge the challenge of the document
 * @param challengeId the Motor id of the challenge
 * @param sortOrder 1-based position among the challenges of its unit
 * @returns the body
 */
export function mapRoadmapNode(
  challenge: ImportChallenge,
  challengeId: string,
  sortOrder: number,
): RoadmapNodeCreateBody {
  return {
    type: frontNodeTypeToBackend(
      challenge.type === 'THEORETICAL' ? 'theoretical-challenge' : 'practical-challenge',
    ),
    name: challenge.title,
    sortOrder,
    mandatory: true,
    challengeId,
    ...(challenge.livesPolicy ? { livesPolicy: challenge.livesPolicy } : {}),
    available: true,
  };
}

/** Inputs of {@link mapTheoryContent}: the quiz of one Motor challenge. */
export interface TheoryContentMapInput {
  readonly challengeId: string;
  readonly courseCohortId: string;
  /** Item versions of the quiz, in the document's order. */
  readonly itemVersionIds: readonly number[];
}

/**
 * Body of `POST /theoretical-challenge/contents` for the quiz of a challenge. Points add up to 100;
 * the presentation, navigation and level are the composer's defaults.
 * @param input the challenge, the course and the item versions in order
 * @returns the composition body
 */
export function mapTheoryContent(input: TheoryContentMapInput): ComposeContentRequest {
  const levelKind: LevelKind = 'WALKWAY';
  const points = splitTheoryPoints(input.itemVersionIds.length);
  return {
    challengeId: input.challengeId,
    items: input.itemVersionIds.map((itemVersionId, index) => ({
      itemVersionId,
      order: index + 1,
      points: points[index],
    })),
    presentationMode: 'CLASSIC',
    navigation: 'FREE',
    levelKind,
    courseCohortId: input.courseCohortId,
    shuffleQuestions: false,
  };
}
