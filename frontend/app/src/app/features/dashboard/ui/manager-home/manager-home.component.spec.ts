import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AdminUsersService } from '../../../admin/data-access/admin-users.service';
import {
  WhitelistRequestPageResponse,
  WhitelistRequestStatus,
} from '../../../admin/data-access/admin-users.model';
import { DashboardService } from '../../data-access/dashboard.service';
import { ManagerHomeComponent } from './manager-home.component';

const COUNTS: Record<string, number> = { PENDING_EMAIL: 3, PENDING_COURSE: 2 };

function setUp(count: (status: string, options?: { quiet?: boolean }) => Observable<number>): {
  host: HTMLElement;
  listUsers: ReturnType<typeof vi.fn>;
  pageRequests: {
    status?: WhitelistRequestStatus;
    page?: number;
    size?: number;
    quiet?: boolean;
  }[];
  fullQueueRequested: () => boolean;
  fixture: ReturnType<typeof TestBed.createComponent<ManagerHomeComponent>>;
} {
  const listUsers = vi.fn(() => of([]));
  const pageRequests: {
    status?: WhitelistRequestStatus;
    page?: number;
    size?: number;
    quiet?: boolean;
  }[] = [];
  let fullQueueRequested = false;
  TestBed.configureTestingModule({
    imports: [ManagerHomeComponent],
    providers: [
      provideRouter([]),
      provideSpanishI18n(),
      {
        provide: AdminUsersService,
        useValue: {
          listUsers,
          countUsersByStatus: count,
          listWhitelistRequests: (): Observable<never[]> => {
            fullQueueRequested = true;
            return of([]);
          },
          listWhitelistRequestsPage: (options: {
            status?: WhitelistRequestStatus;
            page?: number;
            size?: number;
            quiet?: boolean;
          }): Observable<WhitelistRequestPageResponse> => {
            pageRequests.push(options);
            return of({
              content: [{ id: 'r1', email: 'prof@example.test', status: 'PENDING' }],
              page: 0,
              size: 3,
              totalElements: 42,
              totalPages: 14,
            });
          },
        },
      },
      {
        provide: DashboardService,
        useValue: {
          activeCohorts: (): unknown => ({
            value: signal({
              content: [{ id: 'c1', courseBaseName: 'Programación IV' }],
              totalElements: 1,
            }),
            isLoading: signal(false),
            error: signal(undefined),
            hasValue: (): boolean => true,
          }),
        },
      },
    ],
  });
  const fixture = TestBed.createComponent(ManagerHomeComponent);
  return {
    host: fixture.nativeElement as HTMLElement,
    listUsers,
    pageRequests,
    fullQueueRequested: () => fullQueueRequested,
    fixture,
  };
}

/** The count badges of the accounts card; the page has other badges (request states). */
function accountBadges(host: HTMLElement): (string | undefined)[] {
  return Array.from(
    host.querySelectorAll('[aria-labelledby="accounts-heading"] generic-badge'),
  ).map(badge => badge.textContent?.trim());
}

/** What the pending accounts tile shows: it is the second stat of the summary strip. */
function pendingAccountsTile(host: HTMLElement): string | undefined {
  return host.querySelectorAll('generic-stat')[1]?.querySelector('.tpi-v')?.textContent?.trim();
}

async function settle(fixture: { detectChanges(): void }): Promise<void> {
  fixture.detectChanges();
  await new Promise<void>(resolve => setTimeout(resolve));
  fixture.detectChanges();
}

describe('ManagerHomeComponent', () => {
  it('summarizes only the gestor-accessible queues and cohorts', async () => {
    const { host, fixture, pageRequests, fullQueueRequested } = setUp(status => of(COUNTS[status]));
    await settle(fixture);

    expect(host.textContent).toContain('prof@example.test');
    // The stat counts the whole pending queue from the page total, not from the preview rows.
    expect(host.querySelector('generic-stat')?.textContent).toContain('42');
    // Quiet: the card shows its own error and retry.
    expect(pageRequests).toEqual([{ status: 'PENDING', size: 3, quiet: true }]);
    expect(fullQueueRequested()).toBe(false);
    expect(host.textContent).toContain('Programación IV');
    expect(host.querySelectorAll('generic-stat').length).toBe(3);
    expect(host.querySelector('a[href="/admin/whitelist"]')).not.toBeNull();
  });

  it('shows the pending accounts counted by the server, without downloading the directory', async () => {
    const { host, fixture, listUsers } = setUp(status => of(COUNTS[status]));
    await settle(fixture);

    expect(accountBadges(host)).toEqual(['3', '2']);
    // The summary tile is the sum of both states.
    expect(pendingAccountsTile(host)).toBe('5');
    expect(listUsers).not.toHaveBeenCalled();
  });

  it('asks for the counts without the error toast, since the card shows its own error', async () => {
    const count = vi.fn((status: string, _options?: { quiet?: boolean }) => of(COUNTS[status]));
    const { fixture } = setUp(count);
    await settle(fixture);

    expect(count).toHaveBeenCalledWith('PENDING_EMAIL', { quiet: true });
    expect(count).toHaveBeenCalledWith('PENDING_COURSE', { quiet: true });
  });

  it('shows a dash and a retry when a count fails, and counts again on retry', async () => {
    let failing = true;
    const { host, fixture } = setUp(status =>
      failing ? throwError(() => new Error('down')) : of(COUNTS[status]),
    );
    await settle(fixture);
    expect(pendingAccountsTile(host)).toBe('—');
    expect(accountBadges(host)).toEqual([]);

    failing = false;
    const retry = Array.from(host.querySelectorAll('button')).find(b =>
      b.textContent?.includes('Reintentar'),
    );
    expect(retry).toBeDefined();
    retry?.click();
    await settle(fixture);

    expect(accountBadges(host)).toEqual(['3', '2']);
    expect(pendingAccountsTile(host)).toBe('5');
  });

  it('shows no partial total when only one of the counts fails', async () => {
    let courseFails = true;
    const { host, fixture } = setUp(status =>
      status === 'PENDING_COURSE' && courseFails
        ? throwError(() => new Error('down'))
        : of(COUNTS[status]),
    );
    await settle(fixture);

    // The count that did load is not shown on its own or summed as if the other were zero.
    expect(pendingAccountsTile(host)).toBe('—');
    expect(accountBadges(host)).toEqual([]);

    courseFails = false;
    const retry = Array.from(host.querySelectorAll('button')).find(b =>
      b.textContent?.includes('Reintentar'),
    );
    expect(retry).toBeDefined();
    retry?.click();
    await settle(fixture);

    expect(accountBadges(host)).toEqual(['3', '2']);
    expect(pendingAccountsTile(host)).toBe('5');
  });
});
