import { Injector, runInInjectionContext } from '@angular/core';
import { Observable, of } from 'rxjs';
import { describe, expect, it } from 'vitest';

import { HttpGenericService, RequestOptions } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { HelpChatService } from './help-chat.service';

class HttpStub {
  posted: { url: string; body: unknown; options?: RequestOptions } | undefined;
  deleted: { url: string; options?: RequestOptions } | undefined;

  post(url: string, body: unknown, options?: RequestOptions): Observable<object> {
    this.posted = { url, body, options };
    return of({});
  }

  delete(url: string, options?: RequestOptions): Observable<void> {
    this.deleted = { url, options };
    return of(undefined);
  }
}

function setup(): { http: HttpStub; service: HelpChatService } {
  const http = new HttpStub();
  const injector = Injector.create({
    providers: [{ provide: HttpGenericService, useValue: http }, HelpChatService],
  });
  return { http, service: runInInjectionContext(injector, () => injector.get(HelpChatService)) };
}

describe('HelpChatService', () => {
  it('opens a session without a session_id, quietly', () => {
    const { http, service } = setup();
    service.ask('Hola').subscribe();

    expect(http.posted?.url).toMatch(/\/api\/llm\/v1\/help\/chat$/);
    expect(http.posted?.body).toEqual({ message: 'Hola' });
    expect(http.posted!.options!.context!.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('continues a session with its session_id', () => {
    const { http, service } = setup();
    service.ask('seguir', 's 1').subscribe();

    expect(http.posted?.body).toEqual({ session_id: 's 1', message: 'seguir' });
  });

  it('closes a session by its id, quietly', () => {
    const { http, service } = setup();
    service.close('s 1').subscribe();

    expect(http.deleted?.url).toMatch(/\/api\/llm\/v1\/help\/chat\/s%201$/);
    expect(http.deleted!.options!.context!.get(SKIP_ERROR_TOAST)).toBe(true);
  });
});
