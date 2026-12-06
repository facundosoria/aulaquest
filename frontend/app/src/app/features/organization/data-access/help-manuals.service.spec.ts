import { HttpErrorResponse } from '@angular/common/http';
import { of } from 'rxjs';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../core/http';
import { HelpManual } from './help-manuals.models';
import { HelpManualsService } from './help-manuals.service';

/** Minimal stand-in of `XMLHttpRequest`: records what is sent and lets the test answer. */
class MockXhr {
  static last: MockXhr;
  method = '';
  url = '';
  withCredentials = false;
  status = 0;
  responseText = '';
  body: unknown = null;
  aborted = false;
  readonly headers = new Map<string, string>();
  upload: { onprogress: ((event: unknown) => void) | null } = { onprogress: null };
  onload: (() => void) | null = null;
  onerror: (() => void) | null = null;
  onabort: (() => void) | null = null;

  constructor() {
    MockXhr.last = this;
  }
  open(method: string, url: string): void {
    this.method = method;
    this.url = url;
  }
  setRequestHeader(name: string, value: string): void {
    this.headers.set(name, value);
  }
  send(body: unknown): void {
    this.body = body;
  }
  abort(): void {
    this.aborted = true;
  }
  progress(loaded: number, total: number): void {
    this.upload.onprogress?.({ lengthComputable: true, loaded, total });
  }
  answer(status: number, body: unknown): void {
    this.status = status;
    this.responseText = typeof body === 'string' ? body : JSON.stringify(body);
    this.onload?.();
  }
}

const http = { get: vi.fn(() => of({})) };

describe('HelpManualsService.upload', () => {
  let service: HelpManualsService;
  const router = { url: '/platform/help-manuals' };

  beforeEach(() => {
    vi.stubGlobal('XMLHttpRequest', MockXhr);
    http.get.mockClear();
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: http },
        { provide: Router, useValue: router },
      ],
    });
    service = TestBed.inject(HelpManualsService);
  });

  afterEach(() => vi.unstubAllGlobals());

  const zip = (): File => new File(['PK'], 'manual.zip', { type: 'application/zip' });

  it('sends the package and the audience as multipart with the session cookie', () => {
    service.upload({ file: zip(), audience: 'STUDENT' }).subscribe();
    const xhr = MockXhr.last;

    expect(xhr.method).toBe('POST');
    expect(xhr.url).toContain('/api/llm/v1/help/manuals');
    expect(xhr.withCredentials).toBe(true);
    const body = xhr.body as FormData;
    expect((body.get('file') as File).name).toBe('manual.zip');
    expect(body.get('audience')).toBe('STUDENT');
  });

  it('reports the bytes sent and 100 once the backend answers, then adapts the manual', () => {
    const progress = vi.fn<(percent: number) => void>();
    let manual: HelpManual | undefined;
    service
      .upload({ file: zip(), audience: 'STUDENT' }, progress)
      .subscribe(value => (manual = value));
    const xhr = MockXhr.last;

    xhr.progress(50, 200);
    xhr.progress(200, 200);
    xhr.answer(202, {
      id: 'm1',
      audience: 'STUDENT',
      version: 3,
      status: 'INDEXING',
      file_name: 'manual.zip',
      file_size_bytes: 2,
      source_format: 'MARKDOWN',
      report: { published_features: 49, skipped_features: 1, image_count: 9, warning_count: 0 },
    });

    expect(progress.mock.calls.map((call: number[]) => call[0])).toEqual([25, 99, 100]);
    expect(manual?.version).toBe('v3');
    expect(manual?.sourceFormat).toBe('MARKDOWN');
    expect(manual?.report?.publishedFeatures).toBe(49);
    expect(manual?.file).toEqual({ name: 'manual.zip', size: 2 });
  });

  it('raises the problem body as an HttpErrorResponse on a 400', () => {
    let error: unknown;
    service.upload({ file: zip(), audience: 'STUDENT' }).subscribe({
      error: (e: unknown) => {
        error = e;
      },
    });

    MockXhr.last.answer(400, { status: 400, detail: 'El paquete trae el HTML sin convertir.' });

    expect(error).toBeInstanceOf(HttpErrorResponse);
    expect((error as HttpErrorResponse).status).toBe(400);
    expect(((error as HttpErrorResponse).error as { detail: string }).detail).toBe(
      'El paquete trae el HTML sin convertir.',
    );
  });

  it('raises status 0 on a network failure', () => {
    let error: unknown;
    service.upload({ file: zip(), audience: 'STUDENT' }).subscribe({
      error: (e: unknown) => {
        error = e;
      },
    });

    MockXhr.last.onerror?.();

    expect((error as HttpErrorResponse).status).toBe(0);
  });

  it('aborts the request when the caller unsubscribes before it finishes', () => {
    const subscription = service.upload({ file: zip(), audience: 'STUDENT' }).subscribe();
    subscription.unsubscribe();
    expect(MockXhr.last.aborted).toBe(true);
  });

  it('sends the platform session namespace header on a platform route', () => {
    router.url = '/platform/help-manuals';
    service.upload({ file: zip(), audience: 'STUDENT' }).subscribe();
    expect(MockXhr.last.headers.get('X-Session-Namespace')).toBe('platform');
  });

  it('does not send the namespace header outside the platform routes', () => {
    router.url = '/courses';
    service.upload({ file: zip(), audience: 'STUDENT' }).subscribe();
    expect(MockXhr.last.headers.has('X-Session-Namespace')).toBe(false);
    router.url = '/platform/help-manuals';
  });

  it('raises a 401 as an HttpErrorResponse so the screen can tell the session expired', () => {
    let error: unknown;
    service.upload({ file: zip(), audience: 'STUDENT' }).subscribe({
      error: (e: unknown) => {
        error = e;
      },
    });
    MockXhr.last.answer(401, { status: 401 });
    expect((error as HttpErrorResponse).status).toBe(401);
    // The interceptors never saw the XHR: a call through the HTTP client lets them handle the 401.
    expect(http.get).toHaveBeenCalledTimes(1);
  });

  it('does not ask for the session again after another failure', () => {
    service.upload({ file: zip(), audience: 'STUDENT' }).subscribe({ error: () => undefined });
    MockXhr.last.answer(500, { status: 500 });
    expect(http.get).not.toHaveBeenCalled();
  });
});
