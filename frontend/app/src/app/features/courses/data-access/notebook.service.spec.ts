import { HttpResourceRequest } from '@angular/common/http';
import { Injector, runInInjectionContext, signal } from '@angular/core';
import { Observable, of } from 'rxjs';
import { describe, expect, it } from 'vitest';

import { HttpGenericService, RequestOptions } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { NotebookService, notebookTraceHeaders } from './notebook.service';

interface Call {
  method: string;
  url: string;
  body?: unknown;
  options?: RequestOptions;
}

class HttpStub {
  requestFn: (() => string | HttpResourceRequest | undefined) | undefined;
  calls: Call[] = [];

  resource(fn: () => string | HttpResourceRequest | undefined): object {
    this.requestFn = fn;
    return {};
  }
  get(url: string, options?: RequestOptions): Observable<object> {
    this.calls.push({ method: 'GET', url, options });
    return of({});
  }
  getBlob(url: string, options?: RequestOptions): Observable<Blob> {
    this.calls.push({ method: 'GET blob', url, options });
    return of(new Blob());
  }
  post(url: string, body: unknown, options?: RequestOptions): Observable<object> {
    this.calls.push({ method: 'POST', url, body, options });
    return of({});
  }
  put(url: string, body: unknown, options?: RequestOptions): Observable<object> {
    this.calls.push({ method: 'PUT', url, body, options });
    return of({});
  }
  patch(url: string, body: unknown, options?: RequestOptions): Observable<object> {
    this.calls.push({ method: 'PATCH', url, body, options });
    return of({});
  }
  delete(url: string, options?: RequestOptions): Observable<object> {
    this.calls.push({ method: 'DELETE', url, options });
    return of({});
  }
}

function setup(): { http: HttpStub; service: NotebookService } {
  const http = new HttpStub();
  const injector = Injector.create({
    providers: [{ provide: HttpGenericService, useValue: http }, NotebookService],
  });
  return { http, service: runInInjectionContext(injector, () => injector.get(NotebookService)) };
}

describe('NotebookService', () => {
  it('reads the info and the sources quietly, idle without a course', () => {
    const { http, service } = setup();
    const cohortId = signal<string | undefined>(undefined);

    service.info(cohortId);
    expect(http.requestFn?.()).toBeUndefined();
    cohortId.set('c 1');
    const info = http.requestFn?.() as HttpResourceRequest;
    expect(info.url).toBe('/llm/courses/c%201/agent/notebook');
    expect(info.context!.get(SKIP_ERROR_TOAST)).toBe(true);

    service.sources(cohortId);
    const sources = http.requestFn?.() as HttpResourceRequest;
    expect(sources.url).toBe('/llm/courses/c%201/agent/notebook/sources');
    expect(sources.context!.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('sends a file as multipart with its idempotency key', () => {
    const { http, service } = setup();
    const file = new File(['hola'], 'apunte.pdf', { type: 'application/pdf' });
    service.addFile('c1', file, 'key-1').subscribe();

    const call = http.calls[0];
    expect(call.url).toBe('/llm/courses/c1/agent/notebook/sources/files');
    expect((call.body as FormData).get('file')).toBeInstanceOf(File);
    expect(call.options?.headers).toEqual(expect.objectContaining({ 'Idempotency-Key': 'key-1' }));
    expect(call.options!.context!.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('sends a trimmed link with its key', () => {
    const { http, service } = setup();
    service.addLink('c1', '  https://youtu.be/abc  ', 'key-2').subscribe();

    expect(http.calls[0].url).toBe('/llm/courses/c1/agent/notebook/sources/links');
    expect(http.calls[0].body).toEqual({ url: 'https://youtu.be/abc' });
    expect(http.calls[0].options?.headers).toEqual(
      expect.objectContaining({ 'Idempotency-Key': 'key-2' }),
    );
  });

  it('changes, retries and removes an own source quietly', () => {
    const { http, service } = setup();
    service.change('c1', 's 1', { name: 'Resumen', labelIds: ['l1'] }).subscribe();
    service.retry('c1', 's 1').subscribe();
    service.remove('c1', 's 1').subscribe();

    expect(http.calls.map(call => `${call.method} ${call.url}`)).toEqual([
      'PATCH /llm/courses/c1/agent/notebook/sources/s%201',
      'POST /llm/courses/c1/agent/notebook/sources/s%201/retry',
      'DELETE /llm/courses/c1/agent/notebook/sources/s%201',
    ]);
    expect(http.calls[0].body).toEqual({ name: 'Resumen', labelIds: ['l1'] });
    expect(http.calls.every(call => call.options!.context!.get(SKIP_ERROR_TOAST))).toBe(true);
  });

  it('creates and removes labels', () => {
    const { http, service } = setup();
    service.createLabel('c1', '  Parcial ', null).subscribe();
    service.removeLabel('c1', 'l 1').subscribe();

    expect(http.calls[0].url).toBe('/llm/courses/c1/agent/notebook/labels');
    expect(http.calls[0].body).toEqual({ name: 'Parcial', color: null });
    expect(http.calls[1].url).toBe('/llm/courses/c1/agent/notebook/labels/l%201');
  });

  it('asks with the chosen sources and the key, without a mode', () => {
    const { http, service } = setup();
    service
      .ask('c1', 'Qué es un árbol?', 'key-3', { documentIds: ['d1'], ownSourceIds: ['o1'] })
      .subscribe();
    service.ask('c1', 'Hola', 'key-4').subscribe();

    expect(http.calls[0].url).toBe('/llm/courses/c1/agent/notebook/messages');
    expect(http.calls[0].body).toEqual({
      text: 'Qué es un árbol?',
      documentIds: ['d1'],
      ownSourceIds: ['o1'],
    });
    expect(http.calls[0].options?.headers).toEqual(
      expect.objectContaining({ 'Idempotency-Key': 'key-3' }),
    );
    expect(http.calls[1].body).toEqual({ text: 'Hola' });
  });

  it('reads the history of the default or of a given conversation', () => {
    const { http, service } = setup();
    const cohortId = signal<string | undefined>(undefined);
    const conversationId = signal<string | undefined>(undefined);

    service.history(cohortId, conversationId);
    expect(http.requestFn?.()).toBeUndefined();
    cohortId.set('c1');
    const plain = http.requestFn?.() as HttpResourceRequest;
    expect(plain.url).toBe('/llm/courses/c1/agent/notebook/messages');
    expect(plain.params).toBeUndefined();
    conversationId.set('v1');
    expect((http.requestFn?.() as HttpResourceRequest).params).toEqual({ conversation_id: 'v1' });
  });

  it('reads one own source and changes a label', () => {
    const { http, service } = setup();
    service.source('c1', 's 1').subscribe();
    service.changeLabel('c1', 'l 1', { name: 'TP', color: null }).subscribe();

    expect(http.calls[0].method + ' ' + http.calls[0].url).toBe(
      'GET /llm/courses/c1/agent/notebook/sources/s%201',
    );
    expect(http.calls[1].method + ' ' + http.calls[1].url).toBe(
      'PATCH /llm/courses/c1/agent/notebook/labels/l%201',
    );
    expect(http.calls[1].body).toEqual({ name: 'TP', color: null });
  });

  it('writes, opens and edits a note quietly', () => {
    const { http, service } = setup();
    const note = { title: 'Resumen', content: 'x'.repeat(120), format: 'md' as const };

    service.createNote('c1', note).subscribe();
    service.note('c1', 'n 1').subscribe();
    service.updateNote('c1', 'n 1', note).subscribe();

    const base = '/llm/courses/c1/agent/notebook/sources/notes';
    expect(http.calls.map(({ method, url, body }) => ({ method, url, body }))).toEqual([
      { method: 'POST', url: base, body: note },
      { method: 'GET', url: `${base}/n%201`, body: undefined },
      { method: 'PUT', url: `${base}/n%201`, body: note },
    ]);
    expect(http.calls.every(call => call.options?.context?.get(SKIP_ERROR_TOAST))).toBe(true);
  });

  it('pins and unpins a conversation quietly', () => {
    const { service, http } = setup();

    service.pinConversation('c1', 'v 1').subscribe();
    service.unpinConversation('c1', 'v 1').subscribe();

    const url = '/llm/courses/c1/agent/notebook/conversations/v%201/pin';
    expect(http.calls.map(({ method, url: at }) => ({ method, url: at }))).toEqual([
      { method: 'PUT', url },
      { method: 'DELETE', url },
    ]);
    expect(http.calls.every(call => call.options?.context?.get(SKIP_ERROR_TOAST))).toBe(true);
  });

  it('reads the text of an own source quietly', () => {
    const { service, http } = setup();

    service.sourceText('c1', 's 1').subscribe();

    expect(http.calls.map(({ method, url }) => ({ method, url }))).toEqual([
      { method: 'GET', url: '/llm/courses/c1/agent/notebook/sources/s%201/text' },
    ]);
    expect(http.calls[0].options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('sends the trace headers on every call, fresh each time', () => {
    const { http, service } = setup();
    service.remove('c1', 's1').subscribe();
    service.remove('c1', 's1').subscribe();
    const [first, second] = http.calls.map(c => c.options?.headers as Record<string, string>);
    expect(first['traceparent']).toMatch(/^00-[0-9a-f]{32}-[0-9a-f]{16}-01$/);
    expect(first['X-Request-Id']).toMatch(/^[0-9a-f-]{36}$/);
    expect(second['traceparent']).not.toBe(first['traceparent']);
    expect(notebookTraceHeaders({ 'Idempotency-Key': 'k' })['Idempotency-Key']).toBe('k');
  });

  it('cancels a question by its key, clears a chat and saves a summary, quietly', () => {
    const { http, service } = setup();
    service.cancelQuestion('c1', 'key 1').subscribe();
    service.clearChat('c1', 'k1').subscribe();
    service.clearChat('c1').subscribe();
    service.saveSummaryAsNote('c1', 'm1').subscribe();

    expect(http.calls.map(c => `${c.method} ${c.url}`)).toEqual([
      'POST /llm/courses/c1/agent/notebook/questions/key%201/cancel',
      'DELETE /llm/courses/c1/agent/notebook/messages',
      'DELETE /llm/courses/c1/agent/notebook/messages',
      'POST /llm/courses/c1/agent/notebook/messages/m1/save-as-note',
    ]);
    expect(http.calls[1].options?.params).toEqual({ conversation_id: 'k1' });
    expect(http.calls[2].options?.params).toBeUndefined();
    expect(http.calls.every(c => c.options?.context?.get(SKIP_ERROR_TOAST))).toBe(true);
  });

  it('reads the original of an own file as a blob, quietly', () => {
    const { http, service } = setup();
    service.sourceFile('c1', 's 1').subscribe();
    expect(http.calls.map(c => `${c.method} ${c.url}`)).toEqual([
      'GET blob /llm/courses/c1/agent/notebook/sources/s%201/file',
    ]);
    expect(http.calls[0].options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('chooses the key with PUT .../key, quiet and traced', () => {
    const { http, service } = setup();
    service.setKeyChoice('c 1', 'course').subscribe();
    expect(http.calls.map(c => `${c.method} ${c.url}`)).toEqual([
      'PUT /llm/courses/c%201/agent/notebook/key',
    ]);
    expect(http.calls[0].body).toEqual({ source: 'course' });
    const headers = http.calls[0].options?.headers as Record<string, string>;
    expect(headers['traceparent']).toMatch(/^00-/);
    expect(headers['X-Request-Id']).toBeTruthy();
    expect(http.calls[0].options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('reads the models of the own key quietly and traced, idle without a course', () => {
    const { http, service } = setup();
    const cohortId = signal<string | undefined>(undefined);

    service.keyModels(cohortId);
    expect(http.requestFn?.()).toBeUndefined();
    cohortId.set('c 1');
    const request = http.requestFn?.() as HttpResourceRequest;
    expect(request.url).toBe('/llm/courses/c%201/agent/notebook/key/model');
    expect(request.context!.get(SKIP_ERROR_TOAST)).toBe(true);
    const headers = request.headers as Record<string, string>;
    expect(headers['traceparent']).toMatch(/^00-/);
    expect(headers['X-Request-Id']).toBeTruthy();
  });

  it('picks the model of the own key with PUT .../key/model, quiet and traced', () => {
    const { http, service } = setup();
    service.setKeyModel('c 1', 'd-1').subscribe();
    service.setKeyModel('c 1', null).subscribe();
    expect(http.calls.map(c => `${c.method} ${c.url}`)).toEqual([
      'PUT /llm/courses/c%201/agent/notebook/key/model',
      'PUT /llm/courses/c%201/agent/notebook/key/model',
    ]);
    expect(http.calls.map(c => c.body)).toEqual([{ deploymentId: 'd-1' }, { deploymentId: null }]);
    const headers = http.calls[0].options?.headers as Record<string, string>;
    expect(headers['traceparent']).toMatch(/^00-/);
    expect(headers['X-Request-Id']).toBeTruthy();
    expect(http.calls.every(c => c.options?.context?.get(SKIP_ERROR_TOAST))).toBe(true);
  });

  it('reads, saves and resets the default profile or the one of a conversation', () => {
    const { http, service } = setup();
    const conversation = signal<string | undefined>(undefined);
    service.profile(() => 'c1', conversation);
    expect((http.requestFn?.() as HttpResourceRequest).url).toBe(
      '/llm/courses/c1/agent/notebook/profile',
    );
    conversation.set('k1');
    expect((http.requestFn?.() as HttpResourceRequest).url).toBe(
      '/llm/courses/c1/agent/notebook/conversations/k1/profile',
    );

    service.saveProfile('c1', { tone: 'formal', saveAsDefault: true }, 'k1').subscribe();
    service.resetProfile('c1').subscribe();
    expect(http.calls.map(c => `${c.method} ${c.url}`)).toEqual([
      'PUT /llm/courses/c1/agent/notebook/conversations/k1/profile',
      'DELETE /llm/courses/c1/agent/notebook/profile',
    ]);
    expect(http.calls[0].body).toEqual({ tone: 'formal', saveAsDefault: true });
  });

  it('manages summary plans, requests PDF generation and downloads PDF files quietly', () => {
    const { http, service } = setup();
    const planInput = {
      title: 'Plan v1',
      goal: 'Repasar',
      level: 'intermediate' as const,
      sections: [{ id: 's1', title: 'Kafka' }],
      emphasis: ['Kafka'],
      exclude: ['Docker'],
      version: 1,
    };
    const pdfReq = {
      name: 'Resumen',
      pages: 4,
      pageSize: 'a4' as const,
      fontSize: 'normal' as const,
      cover: true,
      toc: true,
      sourcesList: true,
    };

    service.getSummaryPlan('c1', 'm1').subscribe();
    service.updateSummaryPlan('c1', 'm1', planInput).subscribe();
    service.requestPdf('c1', 'm1', pdfReq, 'idem-123').subscribe();
    service.downloadPdf('c1', 's1').subscribe();

    expect(http.calls.map(c => `${c.method} ${c.url}`)).toEqual([
      'GET /llm/courses/c1/agent/notebook/messages/m1/summary-plan',
      'PUT /llm/courses/c1/agent/notebook/messages/m1/summary-plan',
      'POST /llm/courses/c1/agent/notebook/messages/m1/summary-pdf',
      'GET blob /llm/courses/c1/agent/notebook/sources/s1/file',
    ]);
    expect(http.calls[1].body).toEqual(planInput);
    expect(http.calls[2].body).toEqual(pdfReq);
    expect(http.calls[2].options?.headers).toEqual(
      expect.objectContaining({ 'Idempotency-Key': 'idem-123' }),
    );
    expect(http.calls.every(c => c.options?.context?.get(SKIP_ERROR_TOAST))).toBe(true);
  });
});
