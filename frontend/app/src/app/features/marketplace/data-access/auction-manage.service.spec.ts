import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, Injector, runInInjectionContext, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { expect } from 'vitest';
import { firstValueFrom } from 'rxjs';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { AuctionManageService } from './auction-manage.service';
import { AuctionLaunchRequest } from './auction-manage.models';

const BASE = '/api/market/courses/C%201/auctions';

const launch: AuctionLaunchRequest = {
  mode: 'VISIBLE',
  durationMinutes: 4320,
  finalPhaseMinutes: 30,
  minIncrement: 10,
  baseAmount: 120,
  lot: {
    templateId: 'shield',
    name: 'Escudo del final',
    configuration: { charges: 2, applicableChallenges: 'THEORETICAL_ONLY' },
  },
};

describe('AuctionManageService', () => {
  let service: AuctionManageService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(AuctionManageService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function inContext<T>(build: () => T): T {
    return runInInjectionContext(TestBed.inject(Injector), build);
  }

  describe('queries', () => {
    it('reads one page of every auction of the course, filters left off until set', async () => {
      const status = signal<'ENDED' | undefined>(undefined);
      const list = inContext(() =>
        service.manageList(() => 'C 1', {
          status,
          mode: () => 'BLIND',
          q: () => '  escudo ',
          sort: () => 'updated_desc',
          page: () => 1,
          size: () => 8,
        }),
      );
      TestBed.tick();

      const all = http.expectOne(request => request.url === `${BASE}/manage`);
      expect(all.request.method).toBe('GET');
      expect(all.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(all.request.params.get('page')).toBe('1');
      expect(all.request.params.get('size')).toBe('8');
      expect(all.request.params.get('sort')).toBe('updated_desc');
      expect(all.request.params.get('mode')).toBe('BLIND');
      expect(all.request.params.get('q')).toBe('escudo');
      expect(all.request.params.has('status')).toBe(false);
      all.flush({
        content: [{ id: 'a1', status: 'OPEN', mode: 'BLIND' }],
        page: { size: 8, number: 1, total_elements: 9, total_pages: 2 },
      });
      await TestBed.inject(ApplicationRef).whenStable();
      expect(list.value()?.content).toHaveLength(1);

      status.set('ENDED');
      TestBed.tick();
      const ended = http.expectOne(request => request.url === `${BASE}/manage`);
      expect(ended.request.params.get('status')).toBe('ENDED');
      ended.flush({ content: [], page: { size: 8, number: 0, total_elements: 0, total_pages: 0 } });
    });

    it('stays idle while there is no course', () => {
      inContext(() => service.manageList(() => undefined));
      TestBed.tick();
      http.expectNone(() => true);
    });

    it('reads one auction for the detail and the staff copy with its version', () => {
      inContext(() =>
        service.detail(
          () => 'C 1',
          () => 'a 1',
        ),
      );
      inContext(() =>
        service.auction(
          () => 'C 1',
          () => 'a 1',
        ),
      );
      TestBed.tick();

      http.expectOne(`${BASE}/a%201/detail`).flush({ id: 'a 1' });
      http.expectOne(`${BASE}/a%201`).flush({ id: 'a 1', version: 3 });
    });
  });

  describe('commands', () => {
    it('launches an auction right away with the swagger body', async () => {
      const done = firstValueFrom(service.launch('C 1', launch));
      const request = http.expectOne(BASE);
      expect(request.request.method).toBe('POST');
      expect(request.request.body).toEqual(launch);
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush({ id: 'a1', status: 'OPEN', mode: 'VISIBLE' });
      expect(await done).toEqual({ id: 'a1', status: 'OPEN', mode: 'VISIBLE' });
    });

    it('saves a draft', async () => {
      const done = firstValueFrom(service.createDraft('C 1', launch));
      const request = http.expectOne(`${BASE}/drafts`);
      expect(request.request.method).toBe('POST');
      expect(request.request.body).toEqual(launch);
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush({ id: 'a1', status: 'DRAFT', version: 0 });
      await done;
    });

    it('edits a draft as a merge patch carrying the version last read', async () => {
      const done = firstValueFrom(
        service.update('C 1', 'a1', { version: 2, baseAmount: null, mode: 'BLIND' }),
      );
      const request = http.expectOne(`${BASE}/a1`);
      expect(request.request.method).toBe('PATCH');
      expect(request.request.body).toEqual({ version: 2, baseAmount: null, mode: 'BLIND' });
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush({ id: 'a1', version: 3 });
      await done;
    });

    it('schedules and cancels with the version last read', async () => {
      const scheduled = firstValueFrom(
        service.schedule('C 1', 'a1', { scheduledStartAt: '2026-10-28T09:00:00', version: 1 }),
      );
      const schedule = http.expectOne(`${BASE}/a1/schedule`);
      expect(schedule.request.method).toBe('POST');
      expect(schedule.request.body).toEqual({
        scheduledStartAt: '2026-10-28T09:00:00',
        version: 1,
      });
      expect(schedule.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      schedule.flush({ id: 'a1', status: 'SCHEDULED', version: 2 });
      await scheduled;

      const cancelled = firstValueFrom(service.cancel('C 1', 'a1', { version: 2 }));
      const cancel = http.expectOne(`${BASE}/a1/cancel`);
      expect(cancel.request.body).toEqual({ version: 2 });
      expect(cancel.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      cancel.flush({ id: 'a1', status: 'CANCELLED', version: 3 });
      await cancelled;
    });

    it('closes an open auction now with the version last read', async () => {
      const closed = firstValueFrom(service.close('C 1', 'a1', { version: 4 }));
      const request = http.expectOne(`${BASE}/a1/close`);
      expect(request.request.method).toBe('POST');
      expect(request.request.body).toEqual({ version: 4 });
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush({ id: 'a1', status: 'EVALUATING_WINNER', version: 5 });
      expect((await closed).status).toBe('EVALUATING_WINNER');
    });

    it('opens a draft now on the endpoint the backend still lacks', async () => {
      const opened = firstValueFrom(service.openNow('C 1', 'a1', { version: 4 }));
      const request = http.expectOne(`${BASE}/a1/open`);
      expect(request.request.method).toBe('POST');
      expect(request.request.body).toEqual({ version: 4 });
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush({ id: 'a1', status: 'OPEN', version: 5 });
      await opened;
    });

    it('uses the version in hand without reading the auction again', async () => {
      expect(await firstValueFrom(service.versionOf('C 1', 'a1', 0))).toBe(0);
      http.expectNone(() => true);
    });

    it('reads the version from the auction when the copy in hand lacks it', async () => {
      const version = firstValueFrom(service.versionOf('C 1', 'a1', undefined));
      const request = http.expectOne(`${BASE}/a1`);
      expect(request.request.method).toBe('GET');
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush({ id: 'a1', status: 'DRAFT', version: 6 });
      expect(await version).toBe(6);
    });

    it('fails instead of guessing when the auction has no version or cannot be read', async () => {
      const missing = firstValueFrom(service.versionOf('C 1', 'a1', null));
      http.expectOne(`${BASE}/a1`).flush({ id: 'a1', status: 'DRAFT' });
      await expect(missing).rejects.toThrow('without a version');

      const failed = firstValueFrom(service.versionOf('C 1', 'a2'));
      http.expectOne(`${BASE}/a2`).flush({}, { status: 500, statusText: 'Error' });
      await expect(failed).rejects.toBeTruthy();
    });
  });
});
