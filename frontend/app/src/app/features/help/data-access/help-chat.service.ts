import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { API } from '../../../core/config/api.config';
import { HttpGenericService, skipErrorToast } from '../../../core/http';
import { HelpChatRequest, HelpChatResponse } from './help-chat.models';

/**
 * The help chatbot of llm-service: it answers from the manual of the person's audience, with no
 * generative model. The conversation lives on the server, so every turn carries the `session_id`
 * the first answer returned.
 *
 * Both calls are quiet (`skipErrorToast`): the panel tells every failure itself.
 */
@Injectable({ providedIn: 'root' })
export class HelpChatService {
  private readonly http = inject(HttpGenericService);

  /** Sends one message; without a `sessionId` the server opens a new session. */
  ask(message: string, sessionId?: string): Observable<HelpChatResponse> {
    const body: HelpChatRequest = sessionId ? { session_id: sessionId, message } : { message };
    return this.http.post<HelpChatResponse, HelpChatRequest>(API.helpChat, body, {
      context: skipErrorToast(),
    });
  }

  /** Closes the session and erases its history on the server. */
  close(sessionId: string): Observable<void> {
    return this.http.delete<void>(API.helpChatSession(sessionId), {
      context: skipErrorToast(),
    });
  }
}
