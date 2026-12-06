import { AUTHORING_LIMITS, type ChallengeType } from '@tpi/contracts';
import {
  ARCHIVE_LIMITS,
  type ArchiveRejection,
  type AuthoringFailure,
  type PublishStep,
  type TemplateIssue,
  type TemplateSummary,
} from '@tpi/core';
import type { AuthoringView, StarterFileView, StarterPick, ZipPick } from '../shared/ipc';
import type { StatusTone } from './ide-status';

/** Igual que los tonos del IDE, más `warn` (el borde ámbar que ya define `styles.css`). */
export type ProfessorTone = StatusTone | 'warn';

/** Lo que dejó publicar: el desafío creado y el commit del template. */
export interface PublishedChallenge {
  readonly challengeId: string;
  readonly commitSha: string;
  readonly branch: string;
  readonly committedAt: string;
  readonly summary: TemplateSummary;
}

/** Estado de la publicación del contenido (un solo POST: el sync del template) en la pantalla. */
export type ProfessorState =
  | { readonly state: 'idle' }
  /** La validación del formulario falló: nada se envió. */
  | { readonly state: 'invalid'; readonly problems: readonly string[] }
  | { readonly state: 'sending'; readonly challengeId?: string }
  | { readonly state: 'ok'; readonly title: string; readonly result: PublishedChallenge }
  | { readonly state: 'error'; readonly failure: AuthoringFailure; readonly step?: PublishStep };

export interface ProfessorView {
  readonly tone: ProfessorTone;
  readonly title: string;
  readonly detail: string;
  /** Una lista bajo el detalle: los puntos a corregir o el resumen de lo publicado. */
  readonly items: readonly string[];
  /** Qué controles se pueden usar en este estado. */
  readonly actions: {
    readonly submit: boolean;
    readonly clear: boolean;
    readonly pickStarter: boolean;
    readonly editCases: boolean;
  };
}

/**
 * A pick that loaded something makes the problems of an earlier failed pick obsolete (for example
 * "Choose a .java file." after a valid zip), so they are cleared. Other states are kept as they are.
 */
export function stateAfterSuccessfulPick(state: ProfessorState): ProfessorState {
  return state.state === 'invalid' ? { state: 'idle' } : state;
}

const ALL = { submit: true, clear: true, pickStarter: true, editCases: true };
const NONE = { submit: false, clear: false, pickStarter: false, editCases: false };

const kb = (bytes: number): number => Math.round(bytes / 1024);
const MB = 1024 * 1024;
const plural = (count: number, word: string): string => `${count} ${word}${count === 1 ? '' : 's'}`;

/** Texto para el profesor según el `type` (slug) del problem+json que devolvió el back. */
const SLUG_TEXT: Readonly<Record<string, string>> = {
  // TODO: Etapa 2: el create de metadata lo hace la web/Motor; si el equipo decide que lo haga la app,
  // re-agregar el hand-off (challengeId+courseId). Hoy la app solo sube contenido a un desafío que
  // ya existe.
  'challenge-not-found':
    'The backend does not know this challenge: it was not created yet. This app only uploads the content; the challenge itself is created by the web or Motor.',
  'template-incomplete':
    'The backend says the content is incomplete: it needs the statement, a starter file and a public test case.',
  'template-invalid': 'The backend rejected the files of the challenge.',
  'authoring-token-invalid':
    'The professor session is not valid anymore. Open a professor link again.',
  'authoring-code-invalid': 'This professor link is not valid. Ask for a new one.',
  'authoring-code-used': 'This professor link was already used. Ask for a new one.',
  'authoring-code-expired': 'This professor link expired. Ask for a new one.',
  'unsupported-contract-version': 'This version of the app is not supported by the server.',
  'malformed-request-body': 'The server could not read the request. Try again.',
};

const CONTENT_ISSUE_TEXT: Readonly<Record<TemplateIssue, string>> = {
  'statement-missing': 'the statement is empty',
  'starter-missing': 'the starter code is empty',
  'starter-path-unsafe': 'a starter file has a path outside the project',
  'starter-path-duplicate': 'two starter files have the same path',
  'public-case-missing': 'there is no public test case',
  'case-incomplete': 'a test case has no name or no expected output',
  'template-too-many-files': 'there are too many files',
  'template-too-large': `the content is larger than ${AUTHORING_LIMITS.maxTemplateBytes / MB} MB`,
};

function describeProblem(failure: Extract<AuthoringFailure, { reason: 'problem' }>): string {
  const known = failure.slug === undefined ? undefined : SLUG_TEXT[failure.slug];
  if (known !== undefined) {
    return known;
  }
  if (failure.status === 429) {
    return failure.retryAfterSec === undefined
      ? 'Too many requests. Wait a moment and try again.'
      : `Too many requests. Try again in ${failure.retryAfterSec} seconds.`;
  }
  if (failure.status === 401 || failure.status === 403) {
    return 'The server did not allow this action. Open a professor link again.';
  }
  return failure.status >= 500
    ? `The server failed (HTTP ${failure.status}). Try again later.`
    : `The server refused the request (HTTP ${failure.status}).`;
}

/** Pure mapping from a failure of the authoring flow to a sentence for the professor. */
export function describeAuthoringFailure(failure: AuthoringFailure): string {
  switch (failure.reason) {
    case 'invalid-code':
      return 'The professor link is not valid. Ask for a new one.';
    case 'no-session':
      return 'There is no professor session. Open a professor link again.';
    case 'session-expired':
      return 'The professor session expired. Open a professor link again.';
    case 'invalid-input':
      return 'The challenge data is not valid. Check the form.';
    case 'invalid-content':
      return `The content is not complete: ${failure.issues.map((issue) => CONTENT_ISSUE_TEXT[issue]).join('; ')}.`;
    case 'request-too-large':
      return `The challenge is too large to send (limit ${kb(failure.maxBytes)} KB). Shorten the statement, the starter code or the test cases.`;
    case 'network':
      return failure.timedOut
        ? 'The server took too long to answer. Try again.'
        : 'The server could not be reached. Check your connection and try again.';
    case 'invalid-response':
      return 'The server answered in a way this app does not understand.';
    case 'problem':
      return describeProblem(failure);
  }
}

const shortSha = (sha: string): string => sha.slice(0, 7);

/** El resumen de lo que quedó publicado, línea por línea. */
function describePublished(result: PublishedChallenge): string[] {
  const { summary } = result;
  return [
    `Challenge id: ${result.challengeId}`,
    `Commit ${shortSha(result.commitSha)} on ${result.branch}`,
    `Complete: consigna.md, ${plural(summary.starterFiles, 'starter file')}, ${plural(summary.publicCases, 'public case')} and ${plural(summary.privateCases, 'private case')}`,
  ];
}

/** Pure mapping from the publish state to what the screen shows. */
export function describeProfessorState(state: ProfessorState): ProfessorView {
  switch (state.state) {
    case 'idle':
      return {
        tone: 'neutral',
        title: 'Ready to publish',
        detail:
          'Write the statement, the starter code and the tests, then press "Publish content". The metadata of the challenge comes from Motor and cannot be edited here.',
        items: [],
        actions: ALL,
      };
    case 'invalid':
      return {
        tone: 'warn',
        title: 'Check the form',
        detail: 'Fix these points before publishing:',
        items: state.problems,
        actions: ALL,
      };
    case 'sending':
      return {
        tone: 'busy',
        title: 'Publishing content…',
        detail: `Uploading the statement, the starter code and the tests${state.challengeId === undefined ? '' : ` to challenge ${state.challengeId}`}.`,
        items: [],
        actions: NONE,
      };
    case 'ok':
      return {
        tone: 'ok',
        title: 'Content published',
        detail: `The content of "${state.title}" is uploaded.`,
        items: describePublished(state.result),
        actions: ALL,
      };
    case 'error':
      return {
        tone: 'fail',
        title: 'The content was not published',
        detail: describeAuthoringFailure(state.failure),
        items: [],
        actions: ALL,
      };
  }
}

export interface AuthoringSessionScreen {
  readonly tone: ProfessorTone;
  readonly title: string;
  readonly detail: string;
  /** El formulario solo se muestra con una sesión de autoría activa. */
  readonly showForm: boolean;
}

/** `2026-10-03T13:00:00Z` -> `2026-10-03 13:00 UTC` (sin depender del idioma del sistema). */
function formatInstant(iso: string): string {
  const ms = Date.parse(iso);
  return Number.isNaN(ms)
    ? iso
    : `${new Date(ms).toISOString().slice(0, 16).replace('T', ' ')} UTC`;
}

/** Pure mapping from the authoring session (deep link or dev entry) to the top of the screen. */
export function describeAuthoringSession(view: AuthoringView): AuthoringSessionScreen {
  switch (view.kind) {
    case 'none':
      return {
        tone: 'neutral',
        title: 'Professor mode is off',
        detail: 'Open a professor link to create challenges.',
        showForm: false,
      };
    case 'launching':
      return {
        tone: 'busy',
        title: 'Connecting your professor session...',
        detail: 'Checking the professor link with the server.',
        showForm: false,
      };
    case 'active':
      return {
        tone: 'ok',
        title: 'Professor session active',
        detail: `You can create challenges until ${formatInstant(view.expiresAt)}.`,
        showForm: true,
      };
    case 'failed':
      return {
        tone: 'fail',
        title: 'The professor session could not start',
        detail: describeAuthoringFailure(view.failure),
        showForm: false,
      };
  }
}

/**
 * What the starter card must tell the professor about the type of the challenge; `undefined` when
 * the type needs nothing beyond the general hint. A bug-fixing challenge is graded against a run of
 * its hidden tests on the starter, so the starter is the code WITH the bug.
 */
export function describeStarterForType(type: ChallengeType): string | undefined {
  return type === 'BUG_FIXING'
    ? 'Bug fixing: upload the code with the bug planted in it. The platform runs the hidden tests ' +
        'against this code: the ones that fail are what the student must fix, and attempts open only ' +
        'when at least one of them fails.'
    : undefined;
}

/** What to tell the professor about the file dialog result; `undefined` when nothing is needed. */
export function describeStarterPick(pick: StarterPick): string | undefined {
  switch (pick.kind) {
    case 'picked':
    case 'canceled':
      return undefined;
    case 'too-large':
      return `That file is larger than ${kb(pick.maxBytes)} KB. The limit for a starter file is ${kb(AUTHORING_LIMITS.maxStarterBytes)} KB.`;
    case 'invalid':
      return pick.reason === 'not-java'
        ? 'Choose a .java file.'
        : pick.reason === 'not-text'
          ? 'That file is not a text file.'
          : 'The file could not be read.';
  }
}

/** Qué hacer con la respuesta de abrir un proyecto .zip. */
export type ZipOutcome =
  | {
      readonly kind: 'load';
      readonly files: readonly StarterFileView[];
      readonly note: string;
    }
  | { readonly kind: 'message'; readonly text: string }
  | { readonly kind: 'none' };

const ZIP_REJECTION_TEXT: Readonly<Record<ArchiveRejection | 'unreadable', string>> = {
  'not-a-zip': 'That file is not a valid .zip.',
  unsupported: 'That zip uses a format this app does not support (zip64 or split archives).',
  'archive-too-large': `The zip is larger than ${ARCHIVE_LIMITS.maxArchiveBytes / MB} MB.`,
  'too-many-entries': `The zip has more than ${ARCHIVE_LIMITS.maxEntries} entries.`,
  'uncompressed-too-large': `The zip expands to more than ${ARCHIVE_LIMITS.maxTotalBytes / MB} MB.`,
  'unsafe-path': 'The zip has paths that point outside the project, so it was refused.',
  symlink: 'The zip has symbolic links, so it was refused.',
  encrypted: 'The zip has encrypted files, which are not supported.',
  'too-many-files': `The project has more than ${ARCHIVE_LIMITS.maxProjectFiles} files.`,
  'project-too-large': `The text files of the project add up to more than ${ARCHIVE_LIMITS.maxProjectBytes / MB} MB.`,
  'no-java': 'No .java file was found in the zip.',
  unreadable: 'The zip could not be read.',
};

/**
 * Pure mapping from the zip answer to what the screen does: replace the starter project with the
 * tree of the zip, show why it was refused, or nothing (the dialog was canceled).
 */
export function describeZipPick(pick: ZipPick): ZipOutcome {
  switch (pick.kind) {
    case 'project': {
      const left =
        pick.skipped === 0
          ? ''
          : ` ${plural(pick.skipped, 'file')} left out (binary or too large).`;
      return {
        kind: 'load',
        files: pick.files,
        note: `Loaded ${plural(pick.files.length, 'file')} from ${pick.archive}.${left}`,
      };
    }
    case 'rejected':
      return { kind: 'message', text: ZIP_REJECTION_TEXT[pick.reason] };
    case 'canceled':
      return { kind: 'none' };
  }
}

/**
 * Which file the editor opens first in a project: `Main.java` (at the root or in a folder), else the
 * first `.java`, else the first file. Pure; `undefined` for an empty project.
 */
export function pickInitialFile(paths: readonly string[]): string | undefined {
  return (
    paths.find((path) => path === 'Main.java') ??
    paths.find((path) => path.endsWith('/Main.java')) ??
    paths.find((path) => path.toLowerCase().endsWith('.java')) ??
    paths[0]
  );
}
