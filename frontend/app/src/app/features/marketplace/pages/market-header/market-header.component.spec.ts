import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, Component, signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from 'vitest';
import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { MarketHeaderDataService } from '../../data-access/market-header-data.service';
import { provideMarketHeaderTesting } from '../../../../testing/market-header.testing';
import { BackendAccountState } from '../../../accounting/data-access/accounting-http/backend-accounting.dto';
import { MARKET_BALANCE_POLL_MS, MarketHeaderComponent } from './market-header.component';

@Component({ template: '' })
class Blank {}

const ACCOUNT_URL = '/api/accounting/courses/c-1/accounts/me';

function account(availableBalance: number, reservedBalance: number): Record<string, number> {
  return { availableBalance, reservedBalance, currentLives: 3, maxLives: 5 };
}

describe('shared market header', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [MarketHeaderComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        provideRouter([{ path: '**', component: Blank }]),
        { provide: AuthService, useValue: { currentUser: signal({ id: 'u-1' }) } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function settle(fixture: ComponentFixture<MarketHeaderComponent>): Promise<void> {
    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();
  }

  async function render(
    section: string,
    showInventory = true,
    accountResponse: 'ok' | 'error' = 'ok',
  ): Promise<{ fixture: ComponentFixture<MarketHeaderComponent>; element: HTMLElement }> {
    await TestBed.inject(Router).navigateByUrl(
      '/courses/c-1/market' + (section ? '/' + section : ''),
    );
    const fixture = TestBed.createComponent(MarketHeaderComponent);
    fixture.componentRef.setInput('courseId', 'c-1');
    fixture.componentRef.setInput('courseName', 'Curso real');
    fixture.componentRef.setInput('showInventory', showInventory);
    fixture.detectChanges();
    http
      .expectOne('/api/course/course-cohorts/me?page=0&size=100&status=ACTIVE')
      .flush({ content: [], totalPages: 1 });
    if (showInventory) {
      const request = http.expectOne(ACCOUNT_URL);
      if (accountResponse === 'ok') {
        request.flush(account(75, 20));
      } else {
        request.flush(null, { status: 500, statusText: 'Server Error' });
      }
    }
    await settle(fixture);
    return { fixture, element: fixture.nativeElement as HTMLElement };
  }

  it.each(['', 'catalog', 'orders', 'goals', 'auctions', 'chests'])(
    'shows only the reserved coins, the available ones live in the topbar (A20), on the %s tab',
    async section => {
      const { fixture, element } = await render(section);
      expect(element.querySelector('.wallet')?.textContent).not.toContain('75');
      expect(element.querySelector('.reserved')?.textContent).toContain('20');
      expect(element.querySelector('a.wallet')?.getAttribute('href')).toBe('/accounting');
      expect(
        Array.from(element.querySelectorAll('nav.tpi-tabs a')).map(link =>
          link.getAttribute('href'),
        ),
      ).toEqual([
        '/courses/c-1/market',
        '/courses/c-1/market/catalog',
        '/courses/c-1/market/auctions',
        '/courses/c-1/market/goals',
        '/courses/c-1/market/chests',
      ]);

      // The shop reloads this very account after a final order status: the header follows.
      TestBed.inject(MarketHeaderDataService).reloadAccount();
      TestBed.tick();
      http.expectOne(ACCOUNT_URL).flush(account(60, 0));
      await settle(fixture);
      expect(element.querySelector('.wallet')).toBeNull();
      expect(element.querySelector('.reserved')).toBeNull();
    },
  );

  it('reads the account of the course once, whoever shows it', async () => {
    await render('');
    const data = TestBed.inject(MarketHeaderDataService);
    expect(data.walletOf('c-1')).toEqual({ available: 75, reserved: 20 });
    expect(data.walletOf('c-2')).toBeUndefined();
    http.expectNone(ACCOUNT_URL);
  });

  it('shows no wallet to staff and never asks Accounting', async () => {
    const { element } = await render('', false);
    expect(element.querySelector('.wallet')).toBeNull();
    http.expectNone(request => request.url.includes('/accounting/'));
  });

  it('hides the wallet and offers no retry when the account fails', async () => {
    const { element } = await render('', true, 'error');
    expect(element.querySelector('.wallet')).toBeNull();
    expect(element.querySelector('generic-button')).toBeNull();
    expect(TestBed.inject(MarketHeaderDataService).walletOf('c-1')).toBeNull();
  });
});

describe('balance freshness and polling', () => {
  let reloadAccount: Mock<() => void>;
  let accountValue: WritableSignal<BackendAccountState | undefined>;
  let accountLoading: WritableSignal<boolean>;

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    reloadAccount = vi.fn();
    accountValue = signal(undefined);
    accountLoading = signal(false);

    TestBed.configureTestingModule({
      imports: [MarketHeaderComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        provideRouter([{ path: '**', component: Blank }]),
        { provide: AuthService, useValue: { currentUser: signal({ id: 'u-1' }) } },
        provideMarketHeaderTesting(signal(undefined), reloadAccount, {
          value: accountValue,
          isLoading: accountLoading,
          error: signal(undefined),
        }),
      ],
    });
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  function createHeader(showInventory = true): ComponentFixture<MarketHeaderComponent> {
    const fixture = TestBed.createComponent(MarketHeaderComponent);
    fixture.componentRef.setInput('courseId', 'c-1');
    fixture.componentRef.setInput('courseName', 'Curso real');
    fixture.componentRef.setInput('showInventory', showInventory);
    fixture.detectChanges();
    return fixture;
  }

  it('reloads once when created with the account already loaded', () => {
    TestBed.inject(MarketHeaderDataService).openAccount('c-1');
    accountValue.set({
      availableBalance: 75,
      reservedBalance: 20,
    } as unknown as BackendAccountState);

    createHeader(true);

    expect(reloadAccount).toHaveBeenCalledTimes(1);
  });

  it('does not reload on first creation when not loaded', () => {
    createHeader(true);

    expect(reloadAccount).not.toHaveBeenCalled();
  });

  it('reloads every 15 s for a student', () => {
    createHeader(true);
    expect(reloadAccount).not.toHaveBeenCalled();

    vi.advanceTimersByTime(MARKET_BALANCE_POLL_MS);
    expect(reloadAccount).toHaveBeenCalledTimes(1);

    vi.advanceTimersByTime(MARKET_BALANCE_POLL_MS);
    expect(reloadAccount).toHaveBeenCalledTimes(2);
  });

  it('skips reloading while account is still loading', () => {
    accountLoading.set(true);
    createHeader(true);

    vi.advanceTimersByTime(MARKET_BALANCE_POLL_MS);
    expect(reloadAccount).not.toHaveBeenCalled();

    accountLoading.set(false);
    vi.advanceTimersByTime(MARKET_BALANCE_POLL_MS);
    expect(reloadAccount).toHaveBeenCalledTimes(1);
  });

  it('never for showInventory=false', () => {
    TestBed.inject(MarketHeaderDataService).openAccount('c-1');
    accountValue.set({
      availableBalance: 75,
      reservedBalance: 20,
    } as unknown as BackendAccountState);

    createHeader(false);
    expect(reloadAccount).not.toHaveBeenCalled();

    vi.advanceTimersByTime(MARKET_BALANCE_POLL_MS * 3);
    expect(reloadAccount).not.toHaveBeenCalled();
  });
});
