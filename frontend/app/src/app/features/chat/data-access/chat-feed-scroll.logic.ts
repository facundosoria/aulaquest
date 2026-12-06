/**
 * Which messages a chat shows, in order: what makes the feed jump to its newest message.
 *
 * A message list is rebuilt for many reasons that add no message: a voice note that starts
 * downloading or finishes, a vote in a poll, a delivery status. Following those would pull the
 * person to the bottom while they read or listen higher up, so only a new, removed or replaced
 * message changes this key.
 */
export function chatFeedKey(messages: readonly { readonly id: string }[]): string {
  return messages.map(message => message.id).join('\n');
}
