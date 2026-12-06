import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { RegionalFormatService } from '../../../../core/format';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { AccessHistoryPanelComponent } from './access-history-panel.component';

const URL_PAGE_0 = '/api/users/me/access-history?page=0&size=20';
const URL_PAGE_1 = '/api/users/me/access-history?page=1&size=20';

/** What users-service sends on the wire; the interceptor turns it into camelCase. */
const PAGE_0 = {
  content: [
    {
      logged_in_at: '2026-10-07T12:00:00Z',
      ip_address: '190.1.2.3',
      user_agent:
        'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36',
      country: 'AR',
      city: 'Rosario',
    },
    {
      logged_in_at: '2026-10-06T09:30:00Z',
      ip_address: '10.0.0.1',
      user_agent: null,
      country: null,
      city: null,
    },
  ],
  page: 0,
  size: 20,
  total_elements: 32,
  total_pages: 2,
  retention_days: 30,
};

describe('AccessHistoryPanelComponent', () => {
  let fixture: ComponentFixture<AccessHistoryPanelComponent>;
  let http: HttpTestingController;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  /** Runs the pending effects (which fire the resource request) and renders the result. */
  async function settle(): Promise<void> {
    fixture.detectChanges();
    TestBed.tick();
    await new Promise(resolve => setTimeout(resolve));
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AccessHistoryPanelComponent],
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideFakeI18n({
          'profile.accessHistory.retention': 'Kept {{ days }} days',
          'profile.accessHistory.retentionOne': 'Kept {{ days }} day',
        }),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AccessHistoryPanelComponent);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('lists the first page with place and device, and "unknown" when it could not be located or parsed', async () => {
    await settle();
    http.expectOne(URL_PAGE_0).flush(PAGE_0);
    await settle();

    const text = host().textContent ?? '';
    expect(text).toContain('Rosario, AR');
    expect(text).toContain('Chrome · Windows');
    expect(text).toContain('profile.accessHistory.unknownDevice');
    expect(text).toContain('profile.accessHistory.unknownPlace');
    expect(text).not.toContain('190.1.2.3');
    expect(text).not.toContain('10.0.0.1');
  });

  it('asks for the next page from a keyboard-reachable button', async () => {
    await settle();
    http.expectOne(URL_PAGE_0).flush(PAGE_0);
    await settle();

    const next = host().querySelector<HTMLButtonElement>(
      'button[aria-label="profile.accessHistory.next"]',
    );
    expect(next).not.toBeNull();
    expect(next?.tagName).toBe('BUTTON');
    expect(next?.disabled).toBe(false);
    next?.click();
    await settle();

    http.expectOne(URL_PAGE_1).flush({ ...PAGE_0, page: 1 });
  });

  it('keeps the rows and the pager mounted while the next page loads', async () => {
    await settle();
    http.expectOne(URL_PAGE_0).flush(PAGE_0);
    await settle();

    host()
      .querySelector<HTMLButtonElement>('button[aria-label="profile.accessHistory.next"]')
      ?.click();
    await settle();

    // The request is still pending: the button that had the focus must not be replaced.
    expect(host().querySelector('button[aria-label="profile.accessHistory.next"]')).not.toBeNull();
    expect(host().textContent).toContain('Rosario, AR');
    http.expectOne(URL_PAGE_1).flush({ ...PAGE_0, page: 1 });
  });

  it('lets the user retry after a failed request', async () => {
    await settle();
    http.expectOne(URL_PAGE_0).flush(null, { status: 500, statusText: 'Server Error' });
    await settle();

    host().querySelector<HTMLElement>('generic-button')?.click();
    await settle();

    http.expectOne(URL_PAGE_0).flush(PAGE_0);
    await settle();
    expect(host().textContent).toContain('Rosario, AR');
  });

  it('shows the retention the backend reports, also when the history is empty', async () => {
    await settle();
    http
      .expectOne(URL_PAGE_0)
      .flush({ ...PAGE_0, content: [], total_elements: 0, total_pages: 0, retention_days: 7 });
    await settle();

    expect(host().textContent).toContain('Kept 7 days');
  });

  it('does not claim a retention while loading or when the request fails', async () => {
    await settle();
    expect(host().textContent).not.toContain('Kept');

    http.expectOne(URL_PAGE_0).flush(null, { status: 500, statusText: 'Server Error' });
    await settle();

    expect(host().textContent).not.toContain('Kept');
  });

  it('shows the empty state when there are no logins', async () => {
    await settle();
    http.expectOne(URL_PAGE_0).flush({ ...PAGE_0, content: [], total_elements: 0, total_pages: 0 });
    await settle();

    expect(host().textContent).toContain('profile.accessHistory.empty');
  });

  it('shows an error state when the request fails', async () => {
    await settle();
    http.expectOne(URL_PAGE_0).flush(null, { status: 500, statusText: 'Server Error' });
    await settle();

    expect(host().textContent).toContain('profile.accessHistory.errorTitle');
  });

  describe('a page that stops existing', () => {
    const SHRUNK = { ...PAGE_0, total_elements: 4, total_pages: 1 };
    const OUT_OF_RANGE = {
      type: 'https://api.example/errors/validation',
      title: 'Bad Request',
      status: 400,
      detail: 'Requested page is out of range.',
      instance: '/api/users/me/access-history',
    };

    async function openSecondPage(): Promise<void> {
      await settle();
      http.expectOne(URL_PAGE_0).flush(PAGE_0);
      await settle();
      host()
        .querySelector<HTMLButtonElement>('button[aria-label="profile.accessHistory.next"]')
        ?.click();
      await settle();
    }

    it('goes back to the first page instead of failing when the history shrank', async () => {
      await openSecondPage();

      http.expectOne(URL_PAGE_1).flush(OUT_OF_RANGE, { status: 400, statusText: 'Bad Request' });
      await settle();
      expect(host().textContent).not.toContain('profile.accessHistory.errorTitle');

      http.expectOne(URL_PAGE_0).flush(SHRUNK);
      await settle();
      expect(host().textContent).toContain('Rosario, AR');
      expect(host().textContent).not.toContain('profile.accessHistory.errorTitle');
    });

    it('also recovers when an older backend answers an empty page instead of a 400', async () => {
      await openSecondPage();

      http.expectOne(URL_PAGE_1).flush({ ...PAGE_0, page: 1, content: [] });
      await settle();

      http.expectOne(URL_PAGE_0).flush(SHRUNK);
      await settle();
      expect(host().textContent).toContain('Rosario, AR');
    });

    it('shows the error, without looping, when the first page itself is rejected', async () => {
      await settle();
      http.expectOne(URL_PAGE_0).flush(OUT_OF_RANGE, { status: 400, statusText: 'Bad Request' });
      await settle();

      expect(host().textContent).toContain('profile.accessHistory.errorTitle');
      http.expectNone(URL_PAGE_0);
    });

    it('retries the same page after a transient failure on a later page', async () => {
      await openSecondPage();
      http.expectOne(URL_PAGE_1).flush(null, { status: 500, statusText: 'Server Error' });
      await settle();

      expect(host().textContent).toContain('profile.accessHistory.errorTitle');
      host().querySelector<HTMLElement>('generic-button')?.click();
      await settle();

      http.expectOne(URL_PAGE_1).flush({ ...PAGE_0, page: 1 });
    });
  });

  describe('keyboard focus in the pager', () => {
    const THREE_PAGES = { ...PAGE_0, total_elements: 45, total_pages: 3 };
    const arrow = (name: 'next' | 'previous'): HTMLButtonElement =>
      host().querySelector<HTMLButtonElement>(
        `button[aria-label="profile.accessHistory.${name}"]`,
      )!;
    const currentPage = (): HTMLElement | null => host().querySelector('[aria-current="page"]');

    async function openFirstPage(body: object): Promise<void> {
      await settle();
      http.expectOne(URL_PAGE_0).flush(body);
      await settle();
    }

    it('hands the focus to the current page when the next arrow is disabled at the last page', async () => {
      await openFirstPage(PAGE_0);
      arrow('next').focus();
      expect(document.activeElement).toBe(arrow('next'));

      arrow('next').click();
      await settle();

      expect(arrow('next').disabled).toBe(true);
      expect(document.activeElement).toBe(currentPage());
      expect(currentPage()?.getAttribute('aria-label')).toBe('profile.accessHistory.page 2');

      http.expectOne(URL_PAGE_1).flush({ ...PAGE_0, page: 1 });
      await settle();
      expect(document.activeElement).toBe(currentPage());
    });

    it('does the same when the previous arrow is disabled at the first page', async () => {
      await openFirstPage(PAGE_0);
      arrow('next').click();
      await settle();
      http.expectOne(URL_PAGE_1).flush({ ...PAGE_0, page: 1 });
      await settle();

      arrow('previous').focus();
      arrow('previous').click();
      await settle();

      expect(arrow('previous').disabled).toBe(true);
      expect(document.activeElement).toBe(currentPage());
      expect(currentPage()?.getAttribute('aria-label')).toBe('profile.accessHistory.page 1');
      http.expectOne(URL_PAGE_0).flush(PAGE_0);
    });

    it('leaves the focus where it is while the pressed arrow stays enabled', async () => {
      await openFirstPage(THREE_PAGES);
      arrow('next').focus();

      arrow('next').click();
      await settle();

      expect(arrow('next').disabled).toBe(false);
      expect(document.activeElement).toBe(arrow('next'));
      http.expectOne(URL_PAGE_1).flush({ ...THREE_PAGES, page: 1 });
    });
  });

  describe('rows while the next page loads', () => {
    it('marks the rows as busy until the new page arrives', async () => {
      await settle();
      http.expectOne(URL_PAGE_0).flush(PAGE_0);
      await settle();
      expect(host().querySelector('[aria-busy="true"]')).toBeNull();

      host()
        .querySelector<HTMLButtonElement>('button[aria-label="profile.accessHistory.next"]')
        ?.click();
      await settle();
      expect(host().querySelector('[aria-busy="true"]')).not.toBeNull();

      http.expectOne(URL_PAGE_1).flush({ ...PAGE_0, page: 1 });
      await settle();
      expect(host().querySelector('[aria-busy="true"]')).toBeNull();
    });
  });

  describe('what is shown for each access', () => {
    async function openWith(body: object): Promise<void> {
      await settle();
      http.expectOne(URL_PAGE_0).flush(body);
      await settle();
    }

    it('formats the date with a short, locale-aware style', async () => {
      await openWith(PAGE_0);

      const expected = TestBed.inject(RegionalFormatService).dateTime('2026-10-07T12:00:00Z');
      expect(host().textContent).toContain(expected);
    });

    it('does not print "Invalid Date" when an entry has no usable date', async () => {
      await openWith({
        ...PAGE_0,
        content: [
          { ...PAGE_0.content[0], logged_in_at: 'not-a-date' },
          { ...PAGE_0.content[1], logged_in_at: null },
        ],
      });

      expect(host().textContent).not.toContain('Invalid Date');
      expect(host().textContent).toContain('profile.accessHistory.unknownDate');
    });

    it('says "day", not "days", when the backend keeps the history for one day', async () => {
      await openWith({ ...PAGE_0, retention_days: 1 });

      expect(host().textContent).toContain('Kept 1 day');
      expect(host().textContent).not.toContain('Kept 1 days');
    });

    it('shows no retention line when an older backend leaves it out', async () => {
      const { retention_days: omitted, ...withoutRetention } = PAGE_0;
      expect(omitted).toBe(30);

      await openWith(withoutRetention);

      expect(host().textContent).not.toContain('Kept');
      expect(host().textContent).toContain('Rosario, AR');
    });

    it('displays the parsed device and does not render IP addresses', async () => {
      await openWith(PAGE_0);

      const text = host().textContent ?? '';
      expect(text).toContain('Chrome · Windows');
      expect(text).toContain('profile.accessHistory.unknownDevice');
      expect(text).not.toContain('190.1.2.3');
      expect(text).not.toContain('10.0.0.1');
    });

    it('uses the shared empty state, announced politely, when there are no logins', async () => {
      await openWith({ ...PAGE_0, content: [], total_elements: 0, total_pages: 0 });

      const status = host().querySelector('[role="status"]');
      expect(status?.querySelector('generic-empty-state')).not.toBeNull();
      expect(status?.textContent).toContain('profile.accessHistory.empty');
    });
  });
});
