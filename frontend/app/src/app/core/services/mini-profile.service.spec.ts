import { TestBed } from '@angular/core/testing';
import { Observable, defer, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService, RequestOptions } from '../http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../interceptors/auth.interceptor';
import { MiniProfile } from '../models/mini-profile.model';
import {
  MINI_PROFILES_BATCH_SIZE,
  MINI_PROFILE_TTL_MS,
  MiniProfileService,
  sameIds,
} from './mini-profile.service';

const CARD: MiniProfile = { id: 'u-1', firstNames: 'Ana', lastNames: 'Torres' };

class HttpGenericServiceStub {
  calls: string[] = [];
  options: RequestOptions[] = [];
  next: () => Observable<unknown> = () => of(CARD);

  get<T>(endpoint: string, options: RequestOptions = {}): Observable<T> {
    return defer(() => {
      this.calls.push(endpoint);
      this.options.push(options);
      return this.next() as Observable<T>;
    });
  }
}

describe('MiniProfileService', () => {
  let service: MiniProfileService;
  let http: HttpGenericServiceStub;

  beforeEach(() => {
    vi.useFakeTimers();
    http = new HttpGenericServiceStub();
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: http }],
    });
    service = TestBed.inject(MiniProfileService);
  });

  afterEach(() => vi.useRealTimers());

  it('asks the mini endpoint of that account', () => {
    service.get('u 1').subscribe();
    expect(http.calls).toHaveLength(1);
    expect(http.calls[0]).toMatch(/\/api\/users\/profile\/u%201\/mini$/);
  });

  it('keeps the global error toast quiet: the card reports its own failure', () => {
    service.get('u-1').subscribe();
    expect(http.options[0].context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('reuses the card while it is fresh', () => {
    service.get('u-1').subscribe();
    service.get('u-1').subscribe();
    expect(http.calls).toHaveLength(1);
  });

  it('keeps one card per account', () => {
    service.get('u-1').subscribe();
    service.get('u-2').subscribe();
    expect(http.calls).toHaveLength(2);
  });

  it('asks again once the card is stale', () => {
    service.get('u-1').subscribe();
    vi.advanceTimersByTime(MINI_PROFILE_TTL_MS + 1);
    service.get('u-1').subscribe();
    expect(http.calls).toHaveLength(2);
  });

  it('forgets a failed request so the next opening retries', () => {
    http.next = (): Observable<never> => throwError(() => new Error('down'));
    service.get('u-1').subscribe({ error: () => undefined });

    http.next = (): Observable<MiniProfile> => of(CARD);
    let card: MiniProfile | undefined;
    service.get('u-1').subscribe(value => (card = value));

    expect(http.calls).toHaveLength(2);
    expect(card).toEqual(CARD);
  });
});

describe('MiniProfileService.names', () => {
  let service: MiniProfileService;
  const post =
    vi.fn<
      (
        endpoint: string,
        body: { userIds: string[] },
        options: RequestOptions,
      ) => Observable<unknown>
    >();

  beforeEach(() => {
    post.mockReset();
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: { post } }],
    });
    service = TestBed.inject(MiniProfileService);
  });

  const names = (ids: string[]): ReadonlyMap<string, string> => {
    let result: ReadonlyMap<string, string> | undefined;
    service.names(ids).subscribe(value => (result = value));
    return result!;
  };

  it('asks for the names of several accounts in one call and skips the ones it cannot find', () => {
    post.mockReturnValue(
      of([
        { id: 'a', found: true, firstNames: 'Ana', lastNames: 'Perez' },
        { id: 'b', found: false },
        { id: 'c', found: true, firstNames: 'Cris', lastNames: null },
      ]),
    );

    const result = names(['a', 'b', 'a', 'c']);

    expect(post).toHaveBeenCalledOnce();
    expect(post.mock.calls[0][1]).toEqual({ userIds: ['a', 'b', 'c'] });
    expect(post.mock.calls[0][2].context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect([...result]).toEqual([
      ['a', 'Ana Perez'],
      ['c', 'Cris'],
    ]);
  });

  it('does not ask again for a name it already has', () => {
    post.mockReturnValue(of([{ id: 'a', found: true, firstNames: 'Ana', lastNames: 'Perez' }]));
    names(['a']);

    const again = names(['a']);

    expect(post).toHaveBeenCalledOnce();
    expect(again.get('a')).toBe('Ana Perez');
  });

  it('does not ask again for an account the back could not find', () => {
    post.mockReturnValue(of([{ id: 'b', found: false }]));
    names(['b']);

    names(['b']);

    expect(post).toHaveBeenCalledOnce();
  });

  it('splits the ids into requests of 200', () => {
    post.mockReturnValue(of([]));

    names(Array.from({ length: MINI_PROFILES_BATCH_SIZE + 1 }, (_, index) => 'id-' + index));

    expect(post.mock.calls.map(call => call[1].userIds.length)).toEqual([
      MINI_PROFILES_BATCH_SIZE,
      1,
    ]);
  });

  it('asks for nothing without ids, and answers with an empty map when the call fails', () => {
    expect(names([]).size).toBe(0);
    expect(post).not.toHaveBeenCalled();

    post.mockReturnValue(throwError(() => new Error('403')));
    expect(names(['a']).size).toBe(0);
  });
});

describe('sameIds', () => {
  it('tells equal lists from different ones, and from none', () => {
    expect(sameIds(['a', 'b'], ['a', 'b'])).toBe(true);
    expect(sameIds(['a'], ['a', 'b'])).toBe(false);
    expect(sameIds(undefined, undefined)).toBe(true);
    expect(sameIds(['a'], undefined)).toBe(false);
  });
});
