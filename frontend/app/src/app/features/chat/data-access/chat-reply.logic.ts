import { ChatReplyReference, LocalChatMessage } from './chat.models';

/** Longest text of the answered message a reply carries, in characters (the backend cuts at the same). */
export const REPLY_PREVIEW_LENGTH = 140;

/** What the quote of a bubble needs to be drawn, with the author already resolved to a name. */
export interface ReplyQuote {
  /** Name of who wrote the answered message; null when it is not known or not available. */
  readonly authorName: string | null;
  /** First words of the answered message; null when it is not available. */
  readonly text: string | null;
  readonly available: boolean;
}

/** How to put a name to the author of an answered message. */
export interface ReplyQuoteContext {
  readonly viewerId: string | null;
  /** What the viewer reads when they wrote the answered message. */
  readonly youLabel: string;
  readonly nameOf: (userId: string) => string | null;
}

/** First {@link REPLY_PREVIEW_LENGTH} characters of a text, never splitting a character made of two units. */
export function previewOf(text: string): string {
  const characters = [...text];
  return characters.length <= REPLY_PREVIEW_LENGTH
    ? text
    : characters.slice(0, REPLY_PREVIEW_LENGTH).join('');
}

/** The quote a reply to this message carries until the server confirms its own. */
export function referenceTo(parent: LocalChatMessage): ChatReplyReference {
  return {
    messageId: parent.id,
    type: 'QUOTE',
    authorId: parent.authorId,
    content: previewOf(parent.text),
    available: true,
  };
}

/** Turns the reference a message carries into what its quote shows. */
export function quoteOf(reference: ChatReplyReference, context: ReplyQuoteContext): ReplyQuote {
  if (!reference.available || reference.authorId === null) {
    return { authorName: null, text: null, available: false };
  }
  const authorName =
    reference.authorId === context.viewerId ? context.youLabel : context.nameOf(reference.authorId);
  return { authorName, text: reference.content, available: true };
}
