import { HttpErrorResponse } from '@angular/common/http';
import { Observable, of, throwError } from 'rxjs';
import { describe, expect, it } from 'vitest';

import { HelpChatApi, HelpChatConversation } from './help-chat.conversation';
import { HelpChatResponse } from './help-chat.models';

type Reply = () => Observable<HelpChatResponse>;

const failing =
  (status: number): Reply =>
  (): Observable<never> =>
    throwError(() => new HttpErrorResponse({ status }));

const answering =
  (sessionId: string, reply: string): Reply =>
  (): Observable<HelpChatResponse> =>
    of({ sessionId, reply });

const never: Reply = (): Observable<HelpChatResponse> => new Observable<HelpChatResponse>();

class ApiStub implements HelpChatApi {
  readonly asked: { message: string; sessionId: string | undefined }[] = [];
  readonly closed: string[] = [];
  replies: Reply[] = [];

  ask(message: string, sessionId?: string): Observable<HelpChatResponse> {
    this.asked.push({ message, sessionId });
    const next = this.replies.shift();
    return next ? next() : of({ sessionId: 's1', reply: 'ok' });
  }

  close(sessionId: string): Observable<void> {
    this.closed.push(sessionId);
    return of(undefined);
  }
}

function setup(): { api: ApiStub; chat: HelpChatConversation } {
  const api = new ApiStub();
  return { api, chat: new HelpChatConversation(api) };
}

describe('HelpChatConversation', () => {
  it('opens the session with the first message and keeps its id for the next', () => {
    const { api, chat } = setup();
    chat.setDraft('  ¿Cómo canjeo monedas?  ');
    chat.send();
    chat.setDraft('seguir');
    chat.send();

    expect(api.asked).toEqual([
      { message: '¿Cómo canjeo monedas?', sessionId: undefined },
      { message: 'seguir', sessionId: 's1' },
    ]);
    expect(chat.messages().map(m => m.role)).toEqual(['student', 'help', 'student', 'help']);
    expect(chat.messages()[1].text).toBe('ok');
    expect(chat.draft()).toBe('');
    expect(chat.sending()).toBe(false);
  });

  it('does not send a blank draft nor a second message while one is awaited', () => {
    const { api, chat } = setup();
    chat.setDraft('   ');
    chat.send();
    expect(api.asked).toEqual([]);

    api.replies = [never];
    chat.setDraft('hola');
    chat.send();
    expect(chat.sending()).toBe(true);
    expect(chat.pending()).toBe('hola');
    chat.setDraft('otra');
    expect(chat.canSend()).toBe(false);
    chat.send();
    expect(api.asked.length).toBe(1);
  });

  it('keeps the draft on a failure, so sending again is the retry', () => {
    const { api, chat } = setup();
    api.replies = [failing(500)];
    chat.setDraft('hola');
    chat.send();

    expect(chat.failure()).toBe('failed');
    expect(chat.draft()).toBe('hola');
    expect(chat.messages()).toEqual([]);
    expect(chat.sending()).toBe(false);

    chat.send();
    expect(chat.failure()).toBeNull();
    expect(chat.messages().length).toBe(2);
  });

  it('maps 403 and 400, a 401 to "failed" and a 404 with no session to "unavailable"', () => {
    for (const [status, expected] of [
      [403, 'forbidden'],
      [401, 'failed'],
      [400, 'blocked'],
      [404, 'unavailable'],
    ] as const) {
      const { api, chat } = setup();
      api.replies = [failing(status)];
      chat.setDraft('hola');
      chat.send();
      expect(chat.failure()).toBe(expected);
    }
  });

  it('sends the turn again in a new session when the session expired', () => {
    const { api, chat } = setup();
    chat.setDraft('uno');
    chat.send();
    api.replies = [failing(404), answering('s2', 'again')];
    chat.setDraft('dos');
    chat.send();

    expect(api.asked.slice(1)).toEqual([
      { message: 'dos', sessionId: 's1' },
      { message: 'dos', sessionId: undefined },
    ]);
    expect(chat.failure()).toBeNull();
    expect(chat.messages().at(-1)?.text).toBe('again');
    chat.setDraft('tres');
    chat.send();
    expect(api.asked.at(-1)?.sessionId).toBe('s2');
  });

  it('gives up with a failure if the new session is refused too', () => {
    const { api, chat } = setup();
    chat.setDraft('uno');
    chat.send();
    api.replies = [failing(404), failing(404)];
    chat.setDraft('dos');
    chat.send();

    expect(chat.failure()).toBe('unavailable');
    expect(chat.sending()).toBe(false);
  });

  it('dismisses a failure when the text is edited', () => {
    const { api, chat } = setup();
    api.replies = [failing(400)];
    chat.setDraft('hola');
    chat.send();
    expect(chat.failure()).toBe('blocked');
    chat.setDraft('hola!');
    expect(chat.failure()).toBeNull();
  });

  it('closes the server session on reset and starts clean', () => {
    const { api, chat } = setup();
    chat.setDraft('hola');
    chat.send();

    chat.reset();
    expect(api.closed).toEqual(['s1']);
    expect(chat.messages()).toEqual([]);

    chat.setDraft('de nuevo');
    chat.send();
    expect(api.asked.at(-1)?.sessionId).toBeUndefined();
  });

  it('cancels the retry of an expired session when the conversation is reset', () => {
    const { api, chat } = setup();
    chat.setDraft('uno');
    chat.send();
    let cancelled = false;
    const hanging: Reply = (): Observable<HelpChatResponse> =>
      new Observable<HelpChatResponse>(() => () => {
        cancelled = true;
      });
    // The 404 arrives at once, so the retry starts inside the first request's own error handler.
    api.replies = [failing(404), hanging];
    chat.setDraft('dos');
    chat.send();
    expect(chat.sending()).toBe(true);

    chat.reset();
    expect(cancelled).toBe(true);
  });

  it('does not call the server on reset when there is no session', () => {
    const { api, chat } = setup();
    chat.reset();
    expect(api.closed).toEqual([]);
  });

  it('keeps the guide of an answer in its message, and none in one without', () => {
    const { api, chat } = setup();
    const guide = {
      featureNumber: '1.2',
      title: 'Redeem coins',
      stepCount: 0,
      location: [],
      steps: [],
      suggestions: [],
    };
    api.replies = [
      (): Observable<HelpChatResponse> => of({ sessionId: 's1', reply: 'Here', guide }),
    ];
    chat.setDraft('uno');
    chat.send();
    chat.setDraft('dos');
    chat.send();

    expect(chat.messages()[1].guide).toBe(guide);
    expect(chat.messages()[3].guide).toBeUndefined();
  });
});
