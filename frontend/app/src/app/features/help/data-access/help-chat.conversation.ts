import { computed, signal } from '@angular/core';
import { Observable, Subscription } from 'rxjs';

import {
  HelpChatFailure,
  HelpChatMessage,
  HelpChatResponse,
  helpChatFailure,
} from './help-chat.models';

/** What the conversation needs from the HTTP service; narrowed so a spec can fake it. */
export interface HelpChatApi {
  ask(message: string, sessionId?: string): Observable<HelpChatResponse>;
  close(sessionId: string): Observable<void>;
}

/**
 * One person's conversation with the help chatbot. Signals only, no DI, so its rules are tested
 * on their own:
 *
 * - the server keeps the history, so the `session_id` of the first answer rides on every turn;
 * - a message joins the log only once it is answered, and a failed one stays in the draft, so
 *   "retry" is just sending again;
 * - a 404 on a turn with a session means it expired: the turn is sent once more, with no session,
 *   so the person never sees an error for it.
 */
export class HelpChatConversation {
  readonly messages = signal<readonly HelpChatMessage[]>([]);
  readonly draft = signal('');
  readonly sending = signal(false);
  readonly failure = signal<HelpChatFailure | null>(null);
  /** The message on its way, shown under the log while the answer is awaited. */
  readonly pending = signal<string | null>(null);

  private readonly sessionId = signal<string | undefined>(undefined);
  private inFlight: Subscription | undefined;
  private nextId = 0;

  readonly canSend = computed(() => !this.sending() && this.draft().trim().length > 0);

  constructor(private readonly api: HelpChatApi) {}

  /** Editing the text dismisses a failure about it: editing is the answer to it. */
  setDraft(text: string): void {
    if (text !== this.draft() && this.failure() !== null) this.failure.set(null);
    this.draft.set(text);
  }

  /** Sends the draft. Does nothing while an answer is awaited or when the draft is blank. */
  send(): void {
    const text = this.draft().trim();
    if (!this.canSend()) return;
    this.failure.set(null);
    this.pending.set(text);
    this.sending.set(true);
    this.turn(text, true);
  }

  /** Forgets the conversation, here and on the server. Used when the person leaves the chat. */
  reset(): void {
    this.inFlight?.unsubscribe();
    this.inFlight = undefined;
    const id = this.sessionId();
    this.messages.set([]);
    this.draft.set('');
    this.sending.set(false);
    this.failure.set(null);
    this.pending.set(null);
    this.sessionId.set(undefined);
    if (id) {
      // error-toast-exempt: erasing the history on the server is best effort; the session also expires there.
      this.api.close(id).subscribe({ error: () => undefined });
    }
  }

  private turn(text: string, mayRetryWithoutSession: boolean): void {
    const sessionId = this.sessionId();
    this.inFlight?.unsubscribe();
    // Registered before subscribing: an `ask` that fails at once retries inside this very call,
    // and the retry must stay the request in flight instead of being overwritten on the way out.
    const request = new Subscription();
    this.inFlight = request;
    const subscription = this.api.ask(text, sessionId).subscribe({
      next: answer => this.succeed(text, answer),
      error: (error: unknown) => {
        const failure = helpChatFailure(error, sessionId !== undefined);
        if (failure === 'sessionExpired') {
          this.sessionId.set(undefined);
          // The refused turn changed nothing on the server: send it again in a new session, once.
          if (mayRetryWithoutSession) return this.turn(text, false);
          return this.fail('failed');
        }
        this.fail(failure);
      },
    });
    request.add(subscription);
  }

  private succeed(text: string, answer: HelpChatResponse): void {
    this.sessionId.set(answer.sessionId);
    this.messages.update(messages => [
      ...messages,
      { id: this.id(), role: 'student', text },
      { id: this.id(), role: 'help', text: answer.reply, guide: answer.guide },
    ]);
    this.draft.set('');
    this.pending.set(null);
    this.sending.set(false);
  }

  private fail(failure: HelpChatFailure): void {
    this.pending.set(null);
    this.sending.set(false);
    this.failure.set(failure);
  }

  /** Ids are local: the endpoint returns none, and the log only needs them to track its lines. */
  private id(): string {
    return `help-${++this.nextId}`;
  }
}
