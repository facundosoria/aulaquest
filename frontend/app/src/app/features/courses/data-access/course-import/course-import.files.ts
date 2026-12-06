import {
  Observable,
  catchError,
  concat,
  concatMap,
  from,
  map,
  of,
  scan,
  switchMap,
  throwError,
  timer,
} from 'rxjs';

import {
  CONTENT_DESCRIPTION_MAX_LENGTH,
  CONTENT_TITLE_MAX_LENGTH,
  CourseContent,
  validateContentFile,
} from '../course-content.models';
import type { CourseContentService } from '../course-content.service';

import type { CourseImportDocument, ImportPendingFile } from './course-import.schema';

/**
 * Where a pending file is declared: on the unit itself (`UNIT`, its `sectionRef` is the unit's ref,
 * which Courses maps to the unit's section) or on one of its subsections (`SECTION`).
 */
export type ImportFileLevel = 'UNIT' | 'SECTION';

/** A file the teacher delivered together with the JSON, matched to a pending file of the document. */
export interface ImportFileMatch {
  readonly level: ImportFileLevel;
  readonly unitRef: string;
  readonly sectionRef: string;
  readonly pending: ImportPendingFile;
  readonly file: File;
}

/** A pending file of the document that no delivered file matches. */
export interface ImportFileMissing {
  readonly level: ImportFileLevel;
  readonly unitRef: string;
  readonly sectionRef: string;
  readonly pending: ImportPendingFile;
}

/** A delivered file that the platform does not accept, and why. */
export interface ImportFileRejection {
  readonly file: File;
  readonly reason: 'TOO_LARGE' | 'TYPE_NOT_ALLOWED' | 'EMPTY';
}

/** How the delivered files fit the document. */
export interface ImportFilesPlan {
  readonly matched: readonly ImportFileMatch[];
  /** Declared in the document and not delivered (or delivered but rejected). */
  readonly missing: readonly ImportFileMissing[];
  /** Delivered, accepted, and not declared in the document. */
  readonly extra: readonly File[];
  readonly rejected: readonly ImportFileRejection[];
}

/** A matched file that could not be uploaded, with the i18n key of the reason. */
export interface ImportFileFailure {
  readonly file: string;
  readonly sectionRef: string;
  readonly messageKey: string;
}

/**
 * Progress of the upload of the matched files. `done` counts the files already in their section,
 * the ones uploaded now included; `uploaded` lists them so the caller can drop them from the pending
 * list. `current` is the file being sent, when one is.
 */
export interface ImportFileUploadState {
  readonly total: number;
  readonly done: number;
  readonly failed: readonly ImportFileFailure[];
  readonly uploaded: readonly ImportFileMatch[];
  /** The Courses content of each file in its section, the uploaded ones and the ones already there. */
  readonly contents: readonly ImportFileContent[];
  readonly current?: string;
}

/** A file of the import with the Courses content it is in its section as. */
export interface ImportFileContent {
  readonly match: ImportFileMatch;
  readonly contentId: string;
}

/** The part of the content service the upload uses; a test can give a fake of it. */
export type ImportFileUploadService = Pick<
  CourseContentService,
  'publish' | 'readContentsBySection' | 'updateContent'
>;

export const IMPORT_FILE_SECTION_MISSING_KEY = 'courses.import.run.files.errors.section';
export const IMPORT_FILE_UPLOAD_FAILED_KEY = 'courses.import.run.files.errors.upload';

/** Wait before the one retry of a file that failed on the network or on a gateway error. */
export const IMPORT_FILE_RETRY_DELAY_MS = 1500;

/** Gateway answers that mean the request did not reach the service and can go again. */
const RETRYABLE_STATUSES: ReadonlySet<number> = new Set([502, 503, 504]);

interface DeclaredFile {
  readonly level: ImportFileLevel;
  readonly unitRef: string;
  readonly sectionRef: string;
  readonly pending: ImportPendingFile;
}

/**
 * Comparable form of a file name: case, surrounding spaces and repeated spaces do not count, so
 * `Diagrama  Clases.PDF ` matches `diagrama clases.pdf`.
 */
export function normalizeFileName(name: string): string {
  return name.trim().replace(/\s+/g, ' ').toLowerCase();
}

/** Title the material gets from its file: the name without its extension. */
export function importFileTitle(fileName: string): string {
  const dot = fileName.lastIndexOf('.');
  const base = dot > 0 ? fileName.slice(0, dot) : fileName;
  return base.trim().slice(0, CONTENT_TITLE_MAX_LENGTH);
}

/**
 * Matches the files delivered with the JSON against the pending files the document declares.
 *
 * A file matches a pending file with the same name (see {@link normalizeFileName}). When several
 * pending files share a name they take the delivered files of that name in order, and the rest of
 * them are missing; delivered files left over are extra. A file the platform rejects (too large,
 * a type not accepted, empty) never matches, so its pending file is missing.
 *
 * @param doc The validated document with its pending files.
 * @param files The files the teacher delivered.
 */
export function planImportFiles(
  doc: CourseImportDocument,
  files: readonly File[],
): ImportFilesPlan {
  const rejected: ImportFileRejection[] = [];
  const candidates = new Map<string, File[]>();
  for (const file of files) {
    const reason = rejectionOf(file);
    if (reason) {
      rejected.push({ file, reason });
      continue;
    }
    const key = normalizeFileName(file.name);
    candidates.set(key, [...(candidates.get(key) ?? []), file]);
  }

  const used = new Map<string, number>();
  const matched: ImportFileMatch[] = [];
  const missing: ImportFileMissing[] = [];
  for (const declared of declaredFilesOf(doc)) {
    const key = normalizeFileName(declared.pending.name);
    const index = used.get(key) ?? 0;
    used.set(key, index + 1);
    const file = candidates.get(key)?.[index];
    if (file) {
      matched.push({ ...declared, file });
    } else {
      missing.push(declared);
    }
  }

  const extra = [...candidates].flatMap(([key, list]) => list.slice(used.get(key) ?? 0));
  return { matched, missing, extra, rejected };
}

/**
 * Uploads the matched files one after another, each into the section it was declared in, as a
 * `FILE` content titled after the file name. A failure does not stop the others. A file already in
 * its section with the same title is not uploaded again and counts as uploaded.
 *
 * The state is emitted before each file starts and after each one ends, so the caller can show the
 * progress. The description of the pending file, when it has one, is set on the uploaded content.
 *
 * @param service The content service that publishes the files.
 * @param cohortId The cohort the course was created in.
 * @param sectionIds Document section refs mapped to the course section ids; a match whose section is
 * not mapped fails with {@link IMPORT_FILE_SECTION_MISSING_KEY}.
 * @param matched The files to upload, from {@link planImportFiles}.
 * @param retryDelayMs Wait before the one retry of a file that failed on the network or with a 502,
 * 503 or 504; other failures are not retried.
 */
export function uploadImportFiles(
  service: ImportFileUploadService,
  cohortId: string,
  sectionIds: Readonly<Partial<Record<string, string>>>,
  matched: readonly ImportFileMatch[],
  retryDelayMs: number = IMPORT_FILE_RETRY_DELAY_MS,
): Observable<ImportFileUploadState> {
  const initial: ImportFileUploadState = {
    total: matched.length,
    done: 0,
    failed: [],
    uploaded: [],
    contents: [],
  };
  if (matched.length === 0) {
    return of(initial);
  }
  const sections = [...new Set(matched.map(match => sectionIds[match.sectionRef]))].filter(
    (id): id is string => id !== undefined,
  );
  // Without the contents the duplicates cannot be seen: the upload goes on and the backend decides.
  const existing$ = sections.length
    ? service
        .readContentsBySection(cohortId, sections)
        .pipe(catchError(() => of({} as Record<string, CourseContent[]>)))
    : of({} as Record<string, CourseContent[]>);

  return existing$.pipe(
    switchMap(existing => {
      const steps$ = from(matched).pipe(
        concatMap(match =>
          concat(
            of<Step>({ match, finished: false }),
            uploadOne(
              service,
              cohortId,
              sectionIds[match.sectionRef],
              match,
              existing,
              retryDelayMs,
            ).pipe(
              map((outcome): Step => ({
                match,
                finished: true,
                messageKey: outcome.messageKey,
                contentId: outcome.contentId,
              })),
            ),
          ),
        ),
      );
      return concat(
        of(initial),
        steps$.pipe(scan((state, step) => reduceStep(state, step), initial)),
      );
    }),
  );
}

/** One change of the upload: a file starts, or it ends (with the reason when it failed). */
interface Step {
  readonly match: ImportFileMatch;
  readonly finished: boolean;
  readonly messageKey?: string;
  readonly contentId?: string;
}

/** How one file ended: its content id when it is in its section, or the i18n key of the failure. */
interface UploadOutcome {
  readonly messageKey?: string;
  readonly contentId?: string;
}

function reduceStep(state: ImportFileUploadState, step: Step): ImportFileUploadState {
  const { match } = step;
  if (!step.finished) {
    return { ...state, current: match.file.name };
  }
  if (step.messageKey) {
    const failure: ImportFileFailure = {
      file: match.file.name,
      sectionRef: match.sectionRef,
      messageKey: step.messageKey,
    };
    return { ...state, failed: [...state.failed, failure], current: undefined };
  }
  const contents = step.contentId
    ? [...state.contents, { match, contentId: step.contentId }]
    : state.contents;
  return {
    ...state,
    done: state.done + 1,
    uploaded: [...state.uploaded, match],
    contents,
    current: undefined,
  };
}

/** Emits the outcome of the file: its content id when it is in its section, or the failure key. */
function uploadOne(
  service: ImportFileUploadService,
  cohortId: string,
  sectionId: string | undefined,
  match: ImportFileMatch,
  existing: Record<string, CourseContent[]>,
  retryDelayMs: number,
): Observable<UploadOutcome> {
  if (!sectionId) {
    return of({ messageKey: IMPORT_FILE_SECTION_MISSING_KEY });
  }
  const title = importFileTitle(match.file.name);
  const present = (existing[sectionId] ?? []).find(
    content => normalizeFileName(content.title) === normalizeFileName(title),
  );
  if (present) {
    return of({ contentId: present.id });
  }
  const description = match.pending.description?.trim().slice(0, CONTENT_DESCRIPTION_MAX_LENGTH);
  const draft = { type: 'FILE' as const, title, file: match.file };
  return publishWithRetry(service, cohortId, draft, sectionId, retryDelayMs).pipe(
    switchMap(content =>
      description && content.rowVersion !== undefined
        ? service
            .updateContent(content.id, { description }, content.rowVersion)
            // The file is already in its section: a description that does not save is not a failure.
            .pipe(catchError(() => of(content)))
        : of(content),
    ),
    map((content): UploadOutcome => ({ contentId: content.id })),
    catchError(() => of({ messageKey: IMPORT_FILE_UPLOAD_FAILED_KEY })),
  );
}

/**
 * Publishes the file; when it fails on the network or with a 502, 503 or 504, publishes it once more
 * after `retryDelayMs`. The second attempt starts the whole flow again (create, upload, confirm), and
 * its failure is the failure of the file. A file whose create never answered may already exist on
 * the backend, so a retry can duplicate it: the backend is the one that knows.
 */
function publishWithRetry(
  service: ImportFileUploadService,
  cohortId: string,
  draft: { type: 'FILE'; title: string; file: File },
  sectionId: string,
  retryDelayMs: number,
): Observable<CourseContent> {
  return service
    .publish(cohortId, draft, sectionId)
    .pipe(
      catchError((error: unknown) =>
        isRetryableUploadError(error)
          ? timer(retryDelayMs).pipe(switchMap(() => service.publish(cohortId, draft, sectionId)))
          : throwError(() => error),
      ),
    );
}

/**
 * A network cut (status 0) or a 502, 503 or 504. An error without an HTTP status is not a network
 * cut (it is a local failure, such as a file type the publish refuses), so it is not retried.
 */
function isRetryableUploadError(error: unknown): boolean {
  const status = statusOf(error);
  return status !== null && (status === 0 || RETRYABLE_STATUSES.has(status));
}

function statusOf(error: unknown): number | null {
  if (typeof error !== 'object' || error === null || !('status' in error)) return null;
  const status = (error as { status?: unknown }).status;
  return typeof status === 'number' ? status : null;
}

/**
 * The pending files of the document, unit by unit: the unit's own first, then its subsections'. A
 * unit-level file takes the unit's ref as its section ref, as Courses maps the unit to a section.
 */
function declaredFilesOf(doc: CourseImportDocument): DeclaredFile[] {
  return doc.units.flatMap(unit => [
    ...unit.pendingFiles.map(pending => ({
      level: 'UNIT' as const,
      unitRef: unit.ref,
      sectionRef: unit.ref,
      pending,
    })),
    ...unit.sections.flatMap(section =>
      section.pendingFiles.map(pending => ({
        level: 'SECTION' as const,
        unitRef: unit.ref,
        sectionRef: section.ref,
        pending,
      })),
    ),
  ]);
}

/** Where a file goes, by the names of the unit and, for a subsection, of the subsection too. */
export interface ImportFilePlace {
  readonly unit: string;
  readonly section?: string;
}

/** Place of each section ref: a unit ref is the unit itself, a subsection ref is its unit and it. */
export function importPlacesOf(doc: CourseImportDocument): ReadonlyMap<string, ImportFilePlace> {
  const places = new Map<string, ImportFilePlace>();
  for (const unit of doc.units) {
    places.set(unit.ref, { unit: unit.name });
    for (const section of unit.sections) {
      places.set(section.ref, { unit: unit.name, section: section.name });
    }
  }
  return places;
}

/**
 * The place of a file in words, with the i18n translator the screen uses. Keys:
 * `courses.import.run.files.place.unit` and `courses.import.run.files.place.section`.
 */
export function importPlaceText(
  place: ImportFilePlace | undefined,
  translate: (key: string, params: Record<string, string>) => string,
): string {
  if (!place) return '';
  return place.section === undefined
    ? translate('courses.import.run.files.place.unit', { unit: place.unit })
    : translate('courses.import.run.files.place.section', {
        unit: place.unit,
        section: place.section,
      });
}

/** Why the platform does not take the file, or null when it does. */
function rejectionOf(file: File): ImportFileRejection['reason'] | null {
  switch (validateContentFile(file)) {
    case 'courses.content.errors.emptyFile':
      return 'EMPTY';
    case 'courses.content.errors.fileType':
      return 'TYPE_NOT_ALLOWED';
    case 'courses.content.errors.fileTooLarge':
      return 'TOO_LARGE';
    default:
      return null;
  }
}
