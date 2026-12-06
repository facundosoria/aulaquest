/**
 * Domain models and DTO contracts for chat message reporting with AI moderation.
 * Conforms to RF-CHT-12 opacity guidelines and Spring Boot backend contracts.
 */

/** Closed catalog of violation reasons for user message reporting (HU 5/3 - T03, RF-CHT-14). */
export type ReportReasonCategory =
  'HARASSMENT' | 'INAPPROPRIATE_CONTENT' | 'HATE_SPEECH' | 'SPAM' | 'VIOLENCE' | 'OTHER';

/** Lifecycle status of a message report incident. */
export type ReportStatus = 'PENDING' | 'ACCEPTED' | 'REJECTED' | 'ABIERTO' | 'RESUELTO';

/**
 * Request payload for creating a message report.
 * POST /api/notifications/chat/messages/{messageId}/report
 */
export interface CreateChatReportPayload {
  readonly reason: ReportReasonCategory;
  readonly comment?: string;
}

/**
 * Summary response returned upon reporting a chat message (HU 5/3 - T03).
 * Strictly adheres to RF-CHT-12 opacity rules by omitting reporter identity and internal LLM classifications.
 */
export interface ChatReportCreatedResponse {
  readonly reportId?: string;
  readonly incidentId?: string;
  readonly id?: string;
  readonly messageId: string;
  readonly status: ReportStatus;
  readonly reason: ReportReasonCategory;
  readonly reportedAt?: string;
  readonly createdAt?: string;
}

/**
 * WebSocket broadcast event pushed to /topic/channels/{channelId} when moderation changes a
 * published message:
 * - `PENDING`: a report put it in review; `displayMessage` is the in-review copy.
 * - `BLOCKED`: the verdict took it down; `displayMessage` is the removal copy.
 * - `ALLOWED`: the verdict cleared it; `displayMessage` is the original text again.
 */
export interface ChatMessageModeratedEvent {
  readonly eventType: 'MESSAGE_MODERATED';
  readonly messageId: string;
  readonly channelId: string;
  readonly deliveryStatus: 'BLOCKED' | 'PENDING' | 'DELIVERED';
  readonly moderationStatus: 'BLOCKED' | 'PENDING' | 'ALLOWED';
  readonly displayMessage: string;
  readonly timestamp: string;
}

/** Room kinds where a member can report a message; the backend refuses the report anywhere else. */
const REPORTABLE_ROOM_KINDS: ReadonlySet<string> = new Set(['GROUP', 'STUDENT_TEACHER']);

/**
 * Whether messages of a room kind can be reported: the course group and the student-teacher room,
 * both bound to a course. Student pairs, requested directs, social groups, staff and support rooms
 * cannot. An unknown kind (the access is still loading) is not reportable yet.
 */
export function isReportableRoomKind(kind: string | null | undefined): boolean {
  return kind != null && REPORTABLE_ROOM_KINDS.has(kind);
}
