/**
 * Models and pure helpers for the academic content of a cohort (tpi-course):
 * files, links, external videos and public GitHub repositories, in the cohort itself
 * or in one of its sections.
 *
 * The backend speaks snake_case; the global case converter interceptor translates
 * the fields to and from the camelCase names used here.
 */

/**
 * Kind of content: a file stored in the object storage, an external address, or a public
 * GitHub repository pinned to one commit.
 */
export type CourseContentType =
  'FILE' | 'HTML_INTERACTIVE' | 'LINK' | 'VIDEO_EXTERNAL' | 'GITHUB_REPO';

/** The commit a GITHUB_REPO content is pinned to; what students browse is that commit. */
export interface CourseContentRepository {
  owner: string;
  name: string;
  /** Branch, tag or commit the teacher published; a refresh follows it. */
  ref: string;
  commitSha: string;
  description: string | null;
  /** True when GitHub returned the tree cut or the backend kept only part of it. */
  treeTruncated: boolean;
  /** PRIVATE when it was published with a teacher's token: its files live only in the platform. */
  visibility?: 'PUBLIC' | 'PRIVATE';
}

/** PENDING while the file is being uploaded; READY once it is available. */
export type CourseContentStatus = 'PENDING' | 'READY';

/**
 * Whether the AI tutor can use a content: PENDING while llm-service prepares it, INDEXED once it
 * can, FAILED when it could not.
 */
export type CourseContentIndexingStatus = 'PENDING' | 'INDEXED' | 'FAILED';

/** Content as returned by GET /course-cohorts/{id}/contents. */
export interface CourseContent {
  id: string;
  courseCohortId: string;
  /** Null when the content belongs to the cohort itself. */
  courseSectionId: string | null;
  type: CourseContentType;
  title: string;
  /** For LINK and VIDEO_EXTERNAL; for GITHUB_REPO, the repository at its pinned commit. */
  externalUrl: string | null;
  /** Only for GITHUB_REPO. */
  repository?: CourseContentRepository | null;
  /** Only for FILE. */
  fileName: string | null;
  /** Only for FILE. */
  contentType: string | null;
  /** Only for FILE, in bytes. */
  size: number | null;
  status: CourseContentStatus;
  createdDatetime: string;
  /** Absent or null when the content is not announced to the AI tutor (it does not apply). */
  indexingStatus?: CourseContentIndexingStatus | null;
  /** Only with FAILED: the code llm-service reported, e.g. `INVALID_FILE`. */
  indexingFailureReason?: string | null;
  /** Optional note the teacher writes about the content. */
  description?: string | null;
  /** Revision of the content, sent back as the quoted `If-Match` of an edit. */
  rowVersion?: number;
}

/** Payload of PATCH /course-contents/{id}: the title and the description, without replacing anything. */
export interface UpdateCourseContentRequest {
  title?: string;
  description?: string;
}

/** Payload of POST /course-cohorts/{id}/contents. */
export interface CreateCourseContentRequest {
  type: CourseContentType;
  title: string;
  courseSectionId?: string;
  /** Required for LINK, VIDEO_EXTERNAL and GITHUB_REPO. */
  externalUrl?: string;
  /** Required for FILE. */
  fileName?: string;
  /** Required for FILE. */
  contentType?: string;
  /** Required for FILE, in bytes. */
  size?: number;
  /** Only for GITHUB_REPO, to publish a private one: the backend uses it once and never keeps it. */
  repositoryToken?: string;
  /** Only for GITHUB_REPO: files or folders to publish; absent for the whole repository. */
  includePaths?: string[];
}

/** Where and how the browser uploads the bytes of a file. */
export interface CourseContentUpload {
  uploadUrl: string;
  /** The exact Content-Type the PUT must send: it is part of the signature. */
  contentType: string;
  expiresAt: string;
}

/** Answer of the publish endpoint; `upload` is only present for a FILE. */
export interface CourseContentCreated {
  content: CourseContent;
  upload?: CourseContentUpload | null;
}

/** Short-lived signed URL to read a file. */
export interface CourseContentDownload {
  url: string;
  expiresAt: string;
}

/** What the publish form hands over: the file or the address, not both. */
export interface CourseContentDraft {
  type: CourseContentType;
  title: string;
  file?: File;
  url?: string;
  /** GitHub token of a private repository; sent once, never stored here either. */
  repositoryToken?: string;
  /** Files or folders of a repository to publish; absent or empty for all of it. */
  includePaths?: string[];
}

/** Content and destination selected in a presentation component and handled by its container. */
export interface SectionContentPublishRequest {
  draft: CourseContentDraft;
  courseSectionId: string;
}

/**
 * Body of `POST /course-contents/{id}/replace`: a new version of a published content, under the
 * same id. A file sends `fileName`, `contentType` and `size`; a link or an external video sends
 * `externalUrl`. `title` is optional and keeps the current one when omitted.
 */
export interface ReplaceCourseContentRequest {
  title?: string;
  externalUrl?: string;
  /** Only for an external video. */
  transcriptUrl?: string;
  fileName?: string;
  contentType?: string;
  size?: number;
}

/**
 * Where a file replacement is: asking for the upload URL, sending the bytes, or confirming them.
 * The last event carries the content with its new version.
 */
export type ContentReplaceProgress =
  | { readonly stage: 'preparing' | 'uploading' | 'confirming' }
  | { readonly stage: 'done'; readonly content: CourseContent };

/** Largest file the backend accepts, in bytes. */
export const MAX_CONTENT_FILE_BYTES = 20 * 1024 * 1024;

/** Largest file the backend accepts, in megabytes, for messages and the kit. */
export const MAX_CONTENT_FILE_MB = 20;

/** Maximum lengths accepted by the backend. */
export const CONTENT_TITLE_MAX_LENGTH = 200;
export const CONTENT_DESCRIPTION_MAX_LENGTH = 2000;
export const CONTENT_URL_MAX_LENGTH = 2048;

/** Accepted files: the MIME type each extension is sent under. */
const FILE_TYPES: readonly { mime: string; extensions: readonly string[] }[] = [
  { mime: 'application/pdf', extensions: ['pdf'] },
  {
    mime: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    extensions: ['docx'],
  },
  {
    mime: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    extensions: ['xlsx'],
  },
  {
    mime: 'application/vnd.openxmlformats-officedocument.presentationml.presentation',
    extensions: ['pptx'],
  },
  { mime: 'text/csv', extensions: ['csv'] },
  { mime: 'text/plain', extensions: ['txt'] },
  { mime: 'text/markdown', extensions: ['md', 'markdown'] },
  { mime: 'image/png', extensions: ['png'] },
  { mime: 'image/jpeg', extensions: ['jpg', 'jpeg'] },
  { mime: 'image/webp', extensions: ['webp'] },
];

/** Value for the `accept` attribute of a file picker. */
export const CONTENT_FILE_ACCEPT = FILE_TYPES.flatMap(type =>
  type.extensions.map(extension => `.${extension}`),
).join(',');

/** Lower-case extension of a file name, or an empty string when it has none. */
export function extensionOf(fileName: string): string {
  const dot = fileName.lastIndexOf('.');
  return dot < 0 || dot === fileName.length - 1 ? '' : fileName.slice(dot + 1).toLowerCase();
}

/**
 * MIME type to declare for a file name, or null when the type is not accepted.
 * It comes from the extension and not from `File.type` on purpose: browsers on
 * Windows report a CSV as `application/vnd.ms-excel`, which the backend rejects,
 * and the same value must be declared, signed and sent in the upload.
 */
export function mimeTypeFor(fileName: string): string | null {
  const extension = extensionOf(fileName);
  return FILE_TYPES.find(type => type.extensions.includes(extension))?.mime ?? null;
}

/**
 * Checks a file before asking for the upload URL. This is only for UX: the
 * backend is the authority and validates everything again.
 *
 * @returns the i18n key of an error message (it takes the `maxMb` param), or an empty
 * string when the file can be uploaded
 */
export function validateContentFile(file: File): string {
  if (file.size < 1) {
    return 'courses.content.errors.emptyFile';
  }
  if (mimeTypeFor(file.name) === null) {
    return 'courses.content.errors.fileType';
  }
  if (file.size > MAX_CONTENT_FILE_BYTES) {
    return 'courses.content.errors.fileTooLarge';
  }
  return '';
}

const GITHUB_HOSTS = new Set(['github.com', 'www.github.com']);

/**
 * Checks the address of a GitHub repository: a web address on github.com with an owner and a
 * repository (`https://github.com/{owner}/{repo}`, optionally `/tree/{ref}`). This is only for
 * UX: the backend parses it again, resolves it and rejects private or missing repositories.
 *
 * @returns the i18n key of an error message (it takes the `maxLength` param), or an empty
 * string when the address looks like a repository
 */
export function validateGithubRepositoryUrl(raw: string): string {
  const urlError = validateExternalUrl(raw);
  if (urlError) {
    return urlError;
  }
  const url = new URL(raw.trim());
  const [owner, repository] = url.pathname.split('/').filter(Boolean);
  if (!GITHUB_HOSTS.has(url.host.toLowerCase()) || !owner || !repository) {
    return 'courses.content.errors.repositoryUrl';
  }
  return '';
}

/**
 * Checks the address of a link or an external video. Only plain web addresses
 * are accepted: anything else (for example `javascript:`) would run in the
 * browser of whoever opens it.
 *
 * @returns the i18n key of an error message (it takes the `maxLength` param), or an empty
 * string when the address is valid
 */
export function validateExternalUrl(raw: string): string {
  const value = raw.trim();
  if (!value) {
    return 'courses.content.errors.urlRequired';
  }
  if (value.length > CONTENT_URL_MAX_LENGTH) {
    return 'courses.content.errors.urlTooLong';
  }
  if (/\s/.test(value)) {
    return 'courses.content.errors.urlSpaces';
  }
  let url: URL;
  try {
    url = new URL(value);
  } catch {
    return 'courses.content.errors.urlInvalid';
  }
  if (url.protocol !== 'http:' && url.protocol !== 'https:') {
    return 'courses.content.errors.urlProtocol';
  }
  if (url.username || url.password) {
    return 'courses.content.errors.urlCredentials';
  }
  return '';
}

/** i18n key of the label of a content type, for the user. */
export function contentTypeLabel(type: CourseContentType): string {
  return `courses.content.types.${type}`;
}

/** Icon of a content item: a PDF, a video, a link or a generic file. */
export function contentIconName(item: CourseContent): 'pdf' | 'video' | 'link' | 'folder' {
  switch (item.type) {
    case 'VIDEO_EXTERNAL':
      return 'video';
    case 'LINK':
      return 'link';
    // The kit has no repository icon: a repository reads as a folder of files.
    case 'GITHUB_REPO':
      return 'folder';
    case 'FILE':
      return item.contentType === 'application/pdf' ? 'pdf' : 'folder';
    case 'HTML_INTERACTIVE':
      return 'folder';
  }
}

/** Human readable size: `850 B`, `12,5 KB` or `3,2 MB`. */
export function formatFileSize(bytes: number): string {
  const kilobyte = 1024;
  const megabyte = kilobyte * kilobyte;
  if (bytes < kilobyte) {
    return `${bytes} B`;
  }
  const format = (value: number): string => value.toFixed(1).replace('.', ',');
  return bytes < megabyte ? `${format(bytes / kilobyte)} KB` : `${format(bytes / megabyte)} MB`;
}

/** `owner/name` of a published repository, or null when the content is not one. */
/** A fine-grained or a classic GitHub personal access token, as the backend accepts it. */
const GITHUB_TOKEN = /^(github_pat_\w{22,240}|ghp_[A-Za-z0-9]{36,240})$/;

/**
 * Checks the token pasted for a private repository. Blank is valid: a public repository needs none.
 *
 * @returns An i18n key with the error, or '' when it can be sent.
 */
export function validateGithubToken(raw: string): string {
  const value = raw.trim();
  return !value || GITHUB_TOKEN.test(value) ? '' : 'courses.content.errors.repositoryToken';
}

/** True for a repository published with a token, whose files only the platform keeps. */
export function isPrivateRepository(content: CourseContent): boolean {
  return content.type === 'GITHUB_REPO' && content.repository?.visibility === 'PRIVATE';
}

export function repositoryName(content: CourseContent): string | null {
  const repository = content.repository;
  return content.type === 'GITHUB_REPO' && repository
    ? `${repository.owner}/${repository.name}`
    : null;
}

/** Host of an external address, to show next to its title; the whole value if it is not parseable. */
export function externalHost(rawUrl: string): string {
  try {
    return new URL(rawUrl).host;
  } catch {
    return rawUrl;
  }
}
