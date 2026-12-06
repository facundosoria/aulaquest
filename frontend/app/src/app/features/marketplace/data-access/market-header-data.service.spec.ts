import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AuthService } from '../../../core/auth/auth.service';
import { resetSessionState } from '../../../core/auth/session-reset';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { BackendAccountState } from '../../accounting/data-access/accounting-http/backend-accounting.dto';
import { AccountingService } from '../../accounting/data-access/accounting.service';
import { MarketHeaderDataService } from './market-header-data.service';

const ACCOUNT_URL = '/api/accounting/courses/c-1/accounts/me';

function accountWith(availableBalance: number): BackendAccountState {
  return {
    availableBalance,
    totalBalance: availableBalance,
    reservedBalance: 0,
    currentLives: 3,
    maxLives: 3,
    reservedLives: 0,
    totalLivesLost: 0,
    isActive: true,
  };
}

describe('market assigned courses', () => {
  const user = signal<{ id: string } | null>(null);
  const reloadUserAccounting = vi.fn();
  const applyAccount = vi.fn();
  let http: HttpTestingController;
  let service: MarketHeaderDataService;
  beforeEach(() => {
    user.set(null);
    reloadUserAccounting.mockClear();
    applyAccount.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { currentUser: user } },
        {
          provide: AccountingService,
          useValue: {
            userAccounting: { reload: reloadUserAccounting },
            applyAccount,
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(MarketHeaderDataService);
  });
  afterEach(() => http.verify());

  async function answerAccount(account: BackendAccountState): Promise<void> {
    TestBed.tick();
    http.expectOne(ACCOUNT_URL).flush(account);
    await TestBed.inject(ApplicationRef).whenStable();
  }

  async function failAccount(status: number): Promise<void> {
    TestBed.tick();
    http.expectOne(ACCOUNT_URL).flush(null, { status, statusText: 'Failure' });
    await TestBed.inject(ApplicationRef).whenStable();
  }

  it('does not query without a session', () => {
    TestBed.tick();
    http.expectNone(() => true);
  });
  it('asks for the courses quietly: the header is on every market screen and must not toast', () => {
    user.set({ id: 'u-1' });
    TestBed.tick();

    const request = http.expectOne('/api/course/course-cohorts/me?page=0&size=100&status=ACTIVE');

    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ content: [], totalPages: 1 });
  });

  it('reads every membership page independently of Accounting', async () => {
    user.set({ id: 'u-1' });
    TestBed.tick();
    http.expectOne('/api/course/course-cohorts/me?page=0&size=100&status=ACTIVE').flush({
      content: [{ id: 'c-1', courseBaseName: 'Primero', status: 'ACTIVE' }],
      totalPages: 2,
    });
    await new Promise(resolve => setTimeout(resolve, 0));
    http.expectOne('/api/course/course-cohorts/me?page=1&size=100&status=ACTIVE').flush({
      content: [{ id: 'c-2', courseBaseName: 'Sin cuenta', status: 'ACTIVE' }],
      totalPages: 2,
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(service.courses().map(course => course.id)).toEqual(['c-1', 'c-2']);
    http.expectNone(request => request.url.includes('/accounting/'));
    user.set(null);
    TestBed.tick();
    expect(service.courses()).toEqual([]);
  });

  it('hands every read of the open account to the all-courses balances the course header reads', async () => {
    const fresh = {
      availableBalance: 40,
      totalBalance: 40,
      reservedBalance: 0,
      currentLives: 3,
      maxLives: 3,
      reservedLives: 0,
      totalLivesLost: 0,
      isActive: true,
    };
    service.openAccount('c-1');
    TestBed.tick();
    http.expectOne('/api/accounting/courses/c-1/accounts/me').flush(fresh);
    await TestBed.inject(ApplicationRef).whenStable();

    expect(applyAccount).toHaveBeenCalledWith('c-1', fresh);
  });

  it('reloads both resources when reloadAccount is called', () => {
    const accountReloadSpy = vi.spyOn(
      (service as unknown as { account: { reload: () => void } }).account,
      'reload',
    );
    service.reloadAccount();
    expect(accountReloadSpy).toHaveBeenCalledOnce();
    expect(reloadUserAccounting).toHaveBeenCalledOnce();
  });

  it('refreshes only the open course account, leaving the all-courses balances alone', () => {
    const accountReloadSpy = vi.spyOn(
      (service as unknown as { account: { reload: () => void } }).account,
      'reload',
    );
    service.refreshOpenAccount();
    expect(accountReloadSpy).toHaveBeenCalledOnce();
    expect(reloadUserAccounting).not.toHaveBeenCalled();
  });

  it.each([404, 503])(
    'gives no account instead of throwing when the read answers %i',
    async status => {
      service.openAccount('c-1');
      await failAccount(status);

      expect(service.accountOf('c-1')).toBeUndefined();
      expect(service.accountErrorOf('c-1')).toBe(true);
    },
  );

  it('gives the account again after a successful retry', async () => {
    service.openAccount('c-1');
    await failAccount(503);

    service.refreshOpenAccount();
    expect(service.accountOf('c-1')).toBeUndefined();
    await answerAccount(accountWith(40));

    expect(service.accountOf('c-1')).toEqual(accountWith(40));
    expect(service.accountErrorOf('c-1')).toBe(false);
  });

  it('forgets the account when the session ends, until the next person reads their own', async () => {
    service.openAccount('c-1');
    await answerAccount(accountWith(40));

    resetSessionState();
    expect(service.accountOf('c-1')).toBeUndefined();
    TestBed.tick();
    http.expectNone(ACCOUNT_URL);

    service.openAccount('c-1');
    TestBed.tick();
    expect(service.accountOf('c-1')).toBeUndefined();

    http.expectOne(ACCOUNT_URL).flush(accountWith(90));
    await TestBed.inject(ApplicationRef).whenStable();
    expect(service.accountOf('c-1')).toEqual(accountWith(90));
  });

  it('sends nothing after the session ended while no course is open, even if the header polls', async () => {
    service.openAccount('c-1');
    await answerAccount(accountWith(40));

    resetSessionState();
    service.refreshOpenAccount();
    TestBed.tick();

    http.expectNone(ACCOUNT_URL);
  });
});
