import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { AgentChat, AgentChatSources, AgentChatTurn } from './agent-chat.models';

/** The widget tells every failure itself, so no call raises the global toast. */
const QUIET = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/** The body of a question; the case interceptor sends `documentIds` as `document_ids`. */
interface AgentChatQuestion {
  readonly text: string;
  readonly documentIds?: readonly string[];
}

const chatPath = (cohortId: string): string =>
  `/llm/courses/${encodeURIComponent(cohortId)}/agent/chat`;

/** A student's private chat with the course agent (llm-service). */
@Injectable({ providedIn: 'root' })
export class AgentChatService {
  private readonly http = inject(HttpGenericService);

  /** The chat of the current student in a course; idle while there is no cohort. */
  chat(cohortId: () => string | undefined): HttpResourceRef<AgentChat | undefined> {
    return this.http.resource<AgentChat>(() => {
      const id = cohortId();
      return id ? { url: chatPath(id), context: QUIET() } : undefined;
    });
  }

  /** The sources the student can pick in a course; idle while there is no cohort. */
  sources(cohortId: () => string | undefined): HttpResourceRef<AgentChatSources | undefined> {
    return this.http.resource<AgentChatSources>(() => {
      const id = cohortId();
      return id ? { url: `${chatPath(id)}/materials`, context: QUIET() } : undefined;
    });
  }

  /**
   * Asks the agent. The same key on a retry replays the stored turn without a new question.
   * `documentIds` are the sources it answers from; without them, all the material available.
   */
  ask(
    cohortId: string,
    text: string,
    idempotencyKey: string,
    documentIds?: readonly string[],
  ): Observable<AgentChatTurn> {
    return this.http.post<AgentChatTurn, AgentChatQuestion>(
      `${chatPath(cohortId)}/messages`,
      documentIds ? { text, documentIds } : { text },
      { context: QUIET(), headers: { 'Idempotency-Key': idempotencyKey } },
    );
  }
}
