import { LocalChatMessage } from './chat.models';

/**
 * Review state of a line, for the bubble:
 * - `pending`: a report put it in review (the viewer's own, or someone else's seen live or after a reload).
 * - `cleared`: the viewer reported it and the moderation let it stand.
 * - `undefined`: nothing under review.
 *
 * A held message of its own author has the `PENDING_REVIEW` delivery status instead, and is not a report.
 */
export function reviewOf(
  message: LocalChatMessage,
  reportedIds: ReadonlySet<string>,
  clearedIds: ReadonlySet<string>,
): 'pending' | 'cleared' | undefined {
  const id = message.id || message.clientMessageId;
  if (reportedIds.has(id)) {
    return clearedIds.has(id) ? 'cleared' : 'pending';
  }
  return message.status === 'DELIVERED' && message.moderationStatus === 'PENDING_REVIEW'
    ? 'pending'
    : undefined;
}
