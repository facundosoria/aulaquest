import { HttpResourceRequest } from '@angular/common/http';
import { Injector, runInInjectionContext, signal } from '@angular/core';
import { Observable, of } from 'rxjs';
import { describe, expect, it } from 'vitest';

import { HttpGenericService, RequestOptions } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { AgentChatService } from './agent-chat.service';

class HttpStub {
  requestFn: (() => string | HttpResourceRequest | undefined) | undefined;
  posted: { url: string; body: unknown; options?: RequestOptions } | undefined;

  resource(fn: () => string | HttpResourceRequest | undefined): object {
    this.requestFn = fn;
    return {};
  }

  post(url: string, body: unknown, options?: RequestOptions): Observable<object> {
    this.posted = { url, body, options };
    return of({});
  }
}

function setup(): { http: HttpStub; service: AgentChatService } {
  const http = new HttpStub();
  const injector = Injector.create({
    providers: [{ provide: HttpGenericService, useValue: http }, AgentChatService],
  });
  const service = runInInjectionContext(injector, () => injector.get(AgentChatService));
  return { http, service };
}

describe('AgentChatService', () => {
  it('reads the chat of the course quietly, and stays idle without a course', () => {
    const { http, service } = setup();
    const cohortId = signal<string | undefined>(undefined);
    service.chat(cohortId);

    expect(http.requestFn?.()).toBeUndefined();
    cohortId.set('c 1');
    const request = http.requestFn?.() as HttpResourceRequest;
    expect(request.url).toBe('/llm/courses/c%201/agent/chat');
    expect(request.context!.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('asks with the idempotency key and no toast', () => {
    const { http, service } = setup();
    service.ask('c1', 'Hola', 'key-1').subscribe();

    expect(http.posted?.url).toBe('/llm/courses/c1/agent/chat/messages');
    expect(http.posted?.body).toEqual({ text: 'Hola' });
    expect(http.posted?.options?.headers).toEqual({ 'Idempotency-Key': 'key-1' });
    expect(http.posted!.options!.context!.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('reads the sources of the course quietly, and stays idle without a course', () => {
    const { http, service } = setup();
    const cohortId = signal<string | undefined>(undefined);
    service.sources(cohortId);

    expect(http.requestFn?.()).toBeUndefined();
    cohortId.set('c 1');
    const request = http.requestFn?.() as HttpResourceRequest;
    expect(request.url).toBe('/llm/courses/c%201/agent/chat/materials');
    expect(request.context!.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('asks from the chosen sources only when it gets them', () => {
    const { http, service } = setup();
    service.ask('c1', 'Hola', 'key-1', ['d1', 'd2']).subscribe();
    expect(http.posted?.body).toEqual({ text: 'Hola', documentIds: ['d1', 'd2'] });

    service.ask('c1', 'Hola', 'key-2', undefined).subscribe();
    expect(http.posted?.body).toEqual({ text: 'Hola' });
  });
});
