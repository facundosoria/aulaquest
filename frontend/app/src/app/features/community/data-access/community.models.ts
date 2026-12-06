import { PAGE_SIZE, PAGE_SIZE_OPTIONS } from '../../../core/pagination';
import { AgentCitation } from '../../../shared/agent/agent.models';

/**
 * Community domain models and DTOs according to the backend contracts of tpi-community.
 * Model properties stay camelCase; the caseConverter interceptor maps to snake_case.
 */

export type CohortRole = 'STUDENT' | 'PROFESSOR' | 'PROFESSOR_READ_ONLY' | 'GESTOR' | 'ADMIN';

export type CommunityStatus = 'ACTIVE' | 'READ_ONLY';

/**
 * Provisioned cohort community as returned by GET /api/community/cohorts/{cohortId}.
 */
export interface CohortCommunity {
  id: string;
  cohortId: string;
  courseBaseId: string;
  name: string;
  status: CommunityStatus;
  createdAt: string;
  archivedAt: string | null;
  /**
   * `#RRGGBB` color the teacher chose for the cohort in Courses, for the outline of the cards.
   * The back leaves it out when the cohort has none or Courses does not answer.
   */
  cohortColor?: string | null;
}

/**
 * D8 permission matrix representing the 14 contextual permissions in the cohort.
 */
export interface CohortPermissions {
  canCreatePosts: boolean;
  canReply: boolean;
  canVote: boolean;
  canEditTagsAndTitles: boolean;
  canCloseQuestions: boolean;
  canMarkDuplicates: boolean;
  canHideContent: boolean;
  canManageReports: boolean;
  canValidateOfficially: boolean;
  canLockPosts: boolean;
  canFeaturePosts: boolean;
  canAssignModerators: boolean;
  canViewAudit: boolean;
  canCreateForums: boolean;
}

/**
 * Caller view returned by GET /api/community/cohorts/{cohortId}/me.
 */
export interface CohortMe {
  userId: string;
  cohortId: string;
  cohortRole: CohortRole;
  isCohortModerator: boolean;
  isReadOnly: boolean;
  permissions: CohortPermissions;
}

/**
 * Official forum response returned by GET /api/community/cohorts/{cohortId}/forums.
 */
export interface Forum {
  id: string;
  cohortId: string;
  title: string;
  description: string | null;
  displayOrder: number;
  isOfficial: boolean;
  isArchived: boolean;
  createdByUserId: string;
  createdAt: string;
}

/** Numeric direction of a vote: 1 for upvote, -1 for downvote. */
export type VoteValue = 1 | -1;

/** Current active user vote direction: 1 (upvote), -1 (downvote), or 0 (no active vote). */
export type UserVote = 1 | -1 | 0;

/** Payload sent to cast or toggle a vote. */
export interface VoteRequest {
  value: VoteValue;
}

/** Response received from the backend after casting, changing, or canceling a vote. */
export interface VoteResponse {
  score: number;
  upvotesCount: number;
  downvotesCount: number;
  myVote: UserVote;
}

// --- Posts and resolutions (HU-C2.2, HU-C7.1) ---------------------------------------

/** Types of posts accepted by the community microservice. */
export type PostType = 'QUESTION' | 'CHALLENGE_RESOLUTION';

/** Lifecycle status of a question or resolution post. */
export type PostStatus =
  'OPEN' | 'ANSWERED' | 'SOLVED' | 'CLOSED' | 'LOCKED' | 'DUPLICATE' | 'HIDDEN';

export interface PostAuthor {
  userId: string;
  displayName?: string | null;
  avatarUrl?: string | null;
}
export interface PostTag {
  id: number;
  name: string;
  slug: string;
}

/** Cohort-scoped autocomplete suggestion returned by GET /cohorts/{cohortId}/tags. */
export interface TagResponse {
  id: string;
  name: string;
  normalizedName: string;
  usageCount: number;
}

/**
 * Format of the body of a question, resolution or answer. `contentMarkdown` keeps its name for
 * compatibility; this value says how to read it.
 */
export type PostContentFormat = 'MARKDOWN' | 'HTML';

/** Format of a comment body: `TEXT` for those written before formats existed. */
export type CommentContentFormat = 'MARKDOWN' | 'TEXT';

/** Body of `POST /forums/{forumId}/posts` (HU-C2.2, HU-C7.1). */
export interface CreatePostRequest {
  title: string;
  contentMarkdown: string;
  /** Omitted means `MARKDOWN`. */
  contentFormat?: PostContentFormat;
  tags: string[];
  postType: PostType;
  challengeId?: string | null;
}

/** Newly persisted question or resolution post returned by the creation endpoint. */
export interface PostResponse {
  id: string;
  forumId: string;
  cohortId: string;
  authorUserId: string;
  postType: PostType;
  challengeId: string | null;
  title: string;
  contentMarkdown: string;
  /** Absent or `null` reads as `MARKDOWN`. */
  contentFormat?: PostContentFormat | null;
  status: PostStatus;
  score: number;
  answersCount: number;
  createdAt: string;
  tags: PostTag[];
}

export interface PostAttachment {
  id: string;
  postId?: string;
  answerId?: string | null;
  commentId?: string | null;
  filename: string;
  fileSize: number;
  contentType: string;
  uploadedByUserId: string;
  createdAt?: string;
  /**
   * Presigned GET for one hour, only for images (png, jpg) and text files (java, sql, json, txt);
   * null or missing otherwise, and on the upload answer.
   */
  previewUrl?: string | null;
}

export interface AttachmentDownloadUrl {
  url: string;
  expiresAt: string;
}

/** Request for a short-lived direct upload URL issued by the community API. */
export interface AttachmentUploadUrlRequest {
  filename: string;
  contentType: string;
  size: number;
}

/** Signed storage transfer details returned by POST /posts/{postId}/attachments/upload-url. */
export interface AttachmentUploadUrl {
  uploadId: string;
  uploadUrl: string;
  contentType: string;
  expiresAt: string;
  requiredHeaders?: Record<string, string>;
}

/** Request that makes an uploaded Garage object visible as a post attachment. */
export interface ConfirmAttachmentUploadRequest {
  uploadId: string;
  filename: string;
}

/** UI state for one selected attachment while it is validated, transferred, and confirmed. */
export interface AttachmentUploadItem {
  id: string;
  file: File;
  progress: number;
  status: 'invalid' | 'queued' | 'uploading' | 'confirming' | 'failed';
  errorKey: string | null;
  retryable?: boolean;
}

/** Progress update emitted by the raw storage transfer and confirmation workflow. */
export interface AttachmentUploadProgress {
  phase: 'uploading' | 'confirming';
  percent: number;
}

/**
 * Resolves the display filename from the attachment filename property.
 */
export function getAttachmentDisplayName(attachment: PostAttachment): string {
  return attachment.filename || 'file';
}

/**
 * Comment on a question or an answer (`PostCommentResponse`). `contentText` is `null`
 * when the comment was deleted, or hidden by moderation for a viewer who cannot read it.
 */
export interface PostComment {
  id: string;
  cohortId?: string;
  postId: string;
  /** Answer the comment hangs from, or `null` when it comments the question itself. */
  answerId: string | null;
  authorUserId: string;
  author: PostAuthor;
  contentText: string | null;
  /**
   * How to read `contentText`. `null` when the body is masked; absent or `null` on a visible
   * comment reads as `TEXT` (older comments).
   */
  contentFormat?: CommentContentFormat | null;
  attachments?: PostAttachment[];
  isHidden: boolean;
  isDeleted: boolean;
  createdAt: string;
}

/** Longest comment the backend accepts. */
export const MAX_COMMENT_LENGTH = 1000;

/** Body of `POST /posts/{postId}/comments` and `POST /answers/{answerId}/comments`. */
export interface CreateCommentRequest {
  contentText: string;
  /** Comments are written in Markdown; omitted means `MARKDOWN`. */
  contentFormat?: 'MARKDOWN';
}

/** Body of `PATCH /comments/{commentId}`: the new text of an own comment, 1 to 1000 characters. */
export interface UpdateCommentRequest {
  contentText: string;
  /** Comments are written in Markdown; omitted means `MARKDOWN`. */
  contentFormat?: 'MARKDOWN';
}

export interface ThreadAnswer {
  id: string;
  postId: string;
  authorUserId: string;
  author: PostAuthor;
  contentMarkdown: string | null;
  /** `null` when the body is masked; absent or `null` on a visible answer reads as `MARKDOWN`. */
  contentFormat?: PostContentFormat | null;
  score: number;
  upvotesCount: number;
  downvotesCount: number;
  myVote: UserVote;
  isAccepted: boolean;
  isTeacherValidated: boolean;
  isHidden: boolean;
  isDeleted: boolean;
  createdAt: string;
  updatedAt: string;
  comments?: PostComment[];
  attachments?: PostAttachment[];
}

/** Statuses of a note of the agent, as community stores them (2026-10-22). */
export const AGENT_NOTE_STATUSES = [
  'PENDING',
  'READY',
  'BLOCKED',
  'DISCARDED',
  'LIMITED',
  'FAILED',
] as const;

export type AgentNoteStatus = (typeof AGENT_NOTE_STATUSES)[number];

/**
 * A note of the course @agente in a thread (2026-10-22): its answer to a post, answer or
 * comment that mentioned it. It is not an answer: it cannot be voted or accepted.
 */
export interface AgentNote {
  id: string;
  triggerType: 'POST' | 'ANSWER' | 'COMMENT';
  triggerId: string;
  /** Answer it belongs under; absent for the post and its comments. */
  answerId?: string | null;
  status: AgentNoteStatus;
  contentMarkdown?: string | null;
  citations?: AgentCitation[];
  isHidden?: boolean;
  createdAt: string;
}

/** Id and title of the original question a duplicate points to. */
export interface CanonicalPostRef {
  id: string;
  title: string;
}

/** One question of the cohort feed, as returned by `GET /cohorts/{cohortId}/posts`. */
export interface FeedItem {
  id: string;
  forumId: string;
  postType: PostType;
  title: string;
  status: PostStatus;
  author: PostAuthor;
  tags: PostTag[];
  score: number;
  answersCount: number;
  isFeatured: boolean;
  hasAcceptedAnswer: boolean;
  createdAt: string;
}

/** One page of the cohort feed. */
export interface FeedPage {
  items: FeedItem[];
  page: number;
  size: number;
  total: number;
}

export interface PostDetail {
  id: string;
  cohortId: string;
  forumId: string;
  authorUserId: string;
  author: PostAuthor;
  postType: PostType;
  challengeId?: string | null;
  title: string;
  contentMarkdown: string | null;
  /** `null` when the body is masked; absent or `null` on a visible post reads as `MARKDOWN`. */
  contentFormat?: PostContentFormat | null;
  status: PostStatus;
  canonicalPostId?: string | null;
  /** Original question this one duplicates, or `null`/absent when it is not a duplicate. */
  canonicalPost?: CanonicalPostRef | null;
  score: number;
  upvotesCount: number;
  downvotesCount: number;
  myVote: UserVote;
  answersCount: number;
  viewsCount: number;
  isFeatured: boolean;
  isTeacherValidated: boolean;
  isDeleted: boolean;
  createdAt: string;
  updatedAt: string;
  tags: PostTag[];
  attachments: PostAttachment[];
  comments: PostComment[];
  answers: ThreadAnswer[];
  /** Notes of the course @agente in the thread; absent on older backends. */
  agentNotes?: AgentNote[];
  page: number;
  size: number;
  totalAnswers: number;
  totalPages: number;
}

export interface CreateAnswerRequest {
  contentMarkdown: string;
  /** Omitted means `MARKDOWN`. */
  contentFormat?: PostContentFormat;
}

/** Body of PATCH /api/community/posts/{postId}. */
export interface UpdatePostRequest {
  title?: string;
  tags?: string[];
  contentMarkdown?: string;
  /** Sent with the body, so a new text keeps the format it is written in. */
  contentFormat?: PostContentFormat;
  reason?: string;
}

/** Body of PATCH /api/community/answers/{answerId}. */
export interface UpdateAnswerRequest {
  contentMarkdown?: string;
  /** Sent with the body, so a new text keeps the format it is written in. */
  contentFormat?: PostContentFormat;
  reason?: string;
}

// --- Reports and moderation (HU-C6.1, HU-C6.2) ---------------------------------------

/** Kinds of content that can be reported or moderated. */
export type ReportTargetType = 'POST' | 'ANSWER' | 'COMMENT';

/** Reason a report can carry. */
export type ReportReason = 'SPAM' | 'OFFENSIVE' | 'DUPLICATE' | 'INAPPROPRIATE' | 'OTHER';

/** Lifecycle of a report. */
export type ReportStatus = 'PENDING' | 'RESOLVED' | 'DISMISSED';

/** Moderation action applied to a piece of content. */
export type ModerationAction = 'HIDE' | 'RESTORE' | 'DUPLICATE' | 'FEATURE' | PostModerationAction;

/** Moderation actions that change the state of a question rather than its visibility. */
export type PostModerationAction = 'CLOSE' | 'REOPEN' | 'LOCK' | 'UNLOCK';

/**
 * Action shown in the inline moderation panel of a question.
 */
export type PostModerationPanelAction =
  PostModerationAction | 'FEATURE' | 'UNFEATURE' | 'DUPLICATE';

/** What the moderator wrote: the reason and, for a duplicate, the original question. */
export interface ModerationSubmission {
  readonly reason: string;
  readonly canonicalPostId?: string;
}

/** One statement a report can be resolved with. */
export type ReportResolution = Exclude<ReportStatus, 'PENDING'>;

/** Body of `POST /cohorts/{cohortId}/reports`. */
export interface CreateReportRequest {
  readonly targetType: ReportTargetType;
  readonly targetId: string;
  readonly reason: ReportReason;
  /** Free text detail; the backend answers 422 when `OTHER` leaves it empty. */
  readonly description: string | null;
}

/** Report as returned by the creation endpoint. */
export interface ReportResponse {
  readonly id: string;
  readonly cohortId: string;
  readonly targetType: ReportTargetType;
  readonly targetId: string;
  readonly reason: ReportReason;
  readonly description: string | null;
  readonly status: ReportStatus;
  readonly createdAt: string;
}

/** One report of the moderation tray, with a light summary of the reported content. */
export interface ReportItem extends ReportResponse {
  readonly reporterUserId: string;
  readonly reporterDisplayName: string | null;
  readonly reporterAvatarUrl: string | null;
  readonly reviewedByUserId: string | null;
  /** Name of the moderator who closed the report, or `null` while it is pending. */
  readonly reviewedByDisplayName: string | null;
  readonly reviewedAt: string | null;
  readonly resolutionNotes: string | null;
  /** Instant of the latest moderation action on the reported content, or `null` when there is none. */
  readonly lastModifiedAt: string | null;
  /** Author of the reported content, or `null` when it no longer exists. */
  readonly targetAuthorUserId: string | null;
  readonly targetAuthorDisplayName: string | null;
  readonly targetAuthorAvatarUrl: string | null;
  /** Excerpt of the reported content, or `null` when it no longer exists. */
  readonly targetExcerpt: string | null;
  readonly targetPostId: string | null;
  /**
   * Whether moderation hides the reported content right now, or `null` when it no longer
   * exists. It is not the report status: restoring leaves a resolved report `RESOLVED`.
   */
  readonly targetHidden: boolean | null;
}

/** One page of the moderation tray. */
export interface ReportPage {
  readonly items: readonly ReportItem[];
  /** Zero-based index of this page. */
  readonly page: number;
  readonly size: number;
  /** Reports of the cohort in the requested status. */
  readonly total: number;
}

/** Query of one page of the tray. */
export interface ReportPageQuery {
  readonly cohortId: string;
  readonly status: ReportStatus;
  readonly page: number;
  readonly size: number;
  /**
   * Free-text term the backend matches against the content, its author, the reporter, the
   * reviewer, the reason and the decision notes. Omitted while the moderator types fewer
   * than two characters, unless they confirm the shorter term with Enter.
   */
  readonly search?: string;
}

/** Body of `PATCH /reports/{reportId}`. */
export interface ResolveReportRequest {
  readonly status: ReportResolution;
  readonly resolutionNotes: string;
}

/** Body of `POST /{posts|answers|comments}/{id}/moderation`. */
export interface ModerationActionRequest {
  readonly action: ModerationAction;
  /** Optional for the reversible actions; the backend then records «Sin motivo». */
  readonly reason?: string;
  /** Report the action closes, or `null` when the action is not tied to one. */
  readonly reportId: string | null;
  /** Original question; mandatory for `DUPLICATE`, ignored by the other actions. */
  readonly canonicalPostId?: string;
}

/** Outcome of a moderation action. */
export interface ModerationActionResponse {
  readonly targetType: ReportTargetType;
  readonly targetId: string;
  readonly action: ModerationAction;
  readonly hidden: boolean;
  readonly reportId: string | null;
  readonly reportStatus: ReportStatus | null;
}

/** Longest description the report modal accepts; the backend column is unbounded. */
export const MAX_REPORT_DESCRIPTION_LENGTH = 500;

/** Longest moderation reason the backend accepts. */
export const MAX_MODERATION_REASON_LENGTH = 500;

/** Longest resolution note the backend accepts. */
export const MAX_RESOLUTION_NOTES_LENGTH = 500;

/** Maximum page size accepted by the community service endpoints. */
export const COMMUNITY_MAX_PAGE_SIZE = 50;

/** Reports shown per page of the tray. */
export const MODERATION_PAGE_SIZE: number = PAGE_SIZE.dense;

/** Audit records shown per page of the moderation audit table. */
export const MODERATION_AUDIT_PAGE_SIZE: number = PAGE_SIZE.dense;

/**
 * Sizes the pagers of the moderation tables offer (reports, audit and moderators history),
 * following the kit standard up to the backend cap (50); each table starts on its own default size.
 */
export const COMMUNITY_TABLE_PAGE_SIZES: number[] = PAGE_SIZE_OPTIONS.dense.filter(
  size => size <= COMMUNITY_MAX_PAGE_SIZE,
);

// --- Moderation audit (HU-C6.6) ----------------------------------------------------

/**
 * Moderation actions the backend records in the immutable audit log, with the codes it
 * sends (`ModerationAuditLogEntity.ACTION_*`), in the order the action filter offers them.
 */
export const MODERATION_AUDIT_ACTIONS = [
  'HIDE_CONTENT',
  'RESTORE_CONTENT',
  'CLOSE_POST',
  'REOPEN_POST',
  'LOCK_POST',
  'UNLOCK_POST',
  'MARK_DUPLICATE',
  'FEATURE_POST',
  'EDIT_TITLE',
  'EDIT_BODY',
  'EDIT_TAGS',
  'DISMISS_REPORT',
] as const;

/** One of the audited moderation actions. */
export type ModerationAuditAction = (typeof MODERATION_AUDIT_ACTIONS)[number];

/** Platform roles the backend stores as `moderator_system_role` of an audit entry. */
export const MODERATION_AUDIT_ROLES = [
  'ADMIN',
  'GESTOR',
  'PROFESSOR',
  'PROFESSOR_READ_ONLY',
  'STUDENT',
] as const;

/** One entry in the cohort moderation audit log. */
export interface ModerationAuditItem {
  readonly id: string;
  readonly cohortId?: string;
  readonly createdAt: string;
  readonly moderatorUserId: string;
  readonly moderatorDisplayName?: string | null;
  /** Platform role of the moderator when acting (`moderator_system_role`), not a cohort role. */
  readonly moderatorRole: string | null;
  /** Whether the moderator acted as a student moderator (`is_cohort_moderator_delegation`). */
  readonly isDelegated: boolean;
  /** One of {@link MODERATION_AUDIT_ACTIONS}; kept as a string so unknown codes still render. */
  readonly action: string;
  readonly targetType: ReportTargetType;
  readonly targetId: string;
  readonly targetPostId?: string | null;
  readonly targetExcerpt?: string | null;
  readonly reason: string | null;
}

/** One page of moderation audit records. */
export interface ModerationAuditPage {
  readonly items: readonly ModerationAuditItem[];
  readonly page: number;
  readonly size: number;
  readonly total: number;
}

/** Query parameters for moderation audit logs. */
export interface ModerationAuditQuery {
  readonly cohortId: string;
  readonly action?: string;
  readonly moderatorUserId?: string;
  /** Free-text term matched against any field of an entry; omitted when not searching. */
  readonly search?: string;
  readonly page: number;
  readonly size: number;
}

/**
 * Body of POST /api/community/cohorts/{cohortId}/forums (serialized as snake_case by the
 * case-converter interceptor). The backend appends the new forum at the end of the order; the
 * position is changed afterwards by reordering the forums.
 */
export interface CreateForumRequest {
  /** 1 to 150 characters with some non-whitespace content. */
  title: string;
  /** Optional; blank is stored as null by the backend. */
  description?: string;
}

/**
 * Body of PATCH /api/community/forums/{forumId}. Every field is optional: an absent field keeps
 * its current value, a blank `description` clears it.
 */
export interface UpdateForumRequest {
  title?: string;
  description?: string;
  /** `true` archives the forum, `false` restores it. */
  isArchived?: boolean;
}

/**
 * Body of PUT /api/community/cohorts/{cohortId}/forums/order. It must list every forum of the
 * cohort, archived ones included, exactly once, in the order they should be shown.
 */
export interface ReorderForumsRequest {
  forumIds: readonly string[];
}

/** One moderator assignment of a cohort, active or in the history. */
export interface CohortModerator {
  readonly id: string;
  readonly studentUserId: string;
  /** Display name of the student; absent until the backend sends it. */
  readonly studentName?: string | null;
  readonly assignedByUserId: string;
  readonly assignedAt: string;
  /** End of the assignment, or `null` when it does not expire. */
  readonly expiresAt: string | null;
  readonly revokedAt: string | null;
  readonly revokedByUserId: string | null;
  /** Display name of who assigned; absent from backends that do not send it yet. */
  readonly assignedByName?: string | null;
  /** Display name of who revoked, `null` while not revoked. */
  readonly revokedByName?: string | null;
  readonly reason: string | null;
  readonly revocationReason: string | null;
  readonly active: boolean;
}

/** Status of an assignment as the backend filters it. */
export type ModeratorStatusCode = 'ACTIVE' | 'REVOKED' | 'EXPIRED';

/** Columns the backend can order the moderators history by. */
export type ModeratorSortColumn =
  'ASSIGNED_AT' | 'STUDENT' | 'ASSIGNED_BY' | 'STATUS' | 'EXPIRES_AT' | 'REASON';

/** Query of `GET /cohorts/{cohortId}/moderators`. */
export interface ModeratorQuery {
  readonly status?: ModeratorStatusCode;
  /** Free-text term; the backend matches names, reasons, status and dates as shown. */
  readonly search?: string;
  readonly sort: ModeratorSortColumn;
  readonly direction: 'ASC' | 'DESC';
  readonly page: number;
  readonly size: number;
}

/** One page of the moderators history. */
export interface ModeratorPage {
  readonly items: readonly CohortModerator[];
  readonly page: number;
  readonly size: number;
  readonly total: number;
  /** Students with a valid assignment in the whole cohort, whatever the filters. */
  readonly activeStudentIds: readonly string[];
}

/** Body of `POST /cohorts/{cohortId}/moderators`. */
export interface AssignModeratorRequest {
  readonly studentUserId: string;
  readonly reason?: string;
  readonly expiresAt?: string;
}

/** Body of `DELETE /cohorts/{cohortId}/moderators/{studentUserId}`. */
export interface RevokeModeratorRequest {
  readonly revocationReason: string;
}

/**
 * Activity numbers of a community (`GET /community/cohorts/{id}/summary`, open to any member). The case converter leaves
 * `_7d` as it is, so the active participants arrive as `activeParticipants_7d`.
 */
export interface CohortStats {
  /** Counts are never null from `/summary` (0 when empty); null is tolerated defensively. */
  posts: number | null;
  questionsUnanswered: number | null;
  activeParticipants_7d?: number;
  activeParticipants7d?: number;
  /** Median seconds to the first answer, or null while there is no answer yet. */
  medianFirstResponseSeconds: number | null;
}

/**
 * A published challenge of a cohort, as Roadmap lists it for the resolution picker.
 * `title` is `null` when the challenge engine could not provide it.
 */
export interface CohortChallenge {
  challengeId: string;
  title: string | null;
}
