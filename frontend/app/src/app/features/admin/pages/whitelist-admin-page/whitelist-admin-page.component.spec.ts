import {
  HttpErrorResponse,
  HttpRequest,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
  TestRequest,
} from '@angular/common/http/testing';
import { OverlayContainer } from '@angular/cdk/overlay';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { throwError } from 'rxjs';
import { vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { API } from '../../../../core/config/api.config';
import { provideEnglishI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { authInterceptor } from '../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { ToastService } from '../../../../core/services/toast.service';
import { AdminUsersService } from '../../data-access/admin-users.service';
import {
  WhitelistEntry,
  WhitelistPageResponse,
  WhitelistRequest,
} from '../../data-access/admin-users.model';
import { SEARCH_DEBOUNCE_MS, WhitelistAdminPageComponent } from './whitelist-admin-page.component';

/** Rows per backend page, as the page requests them. */
const PAGE_SIZE = 10;

function pageResponse(page: number, totalElements = 21): WhitelistPageResponse {
  return {
    content: Array.from(
      { length: Math.min(PAGE_SIZE, Math.max(0, totalElements - page * PAGE_SIZE)) },
      (_, index): WhitelistEntry => ({
        id: `entry-${page * PAGE_SIZE + index}`,
        email: `professor-${page * PAGE_SIZE + index}@example.com`,
        role: 'PROFESSOR',
        createdAt: '2026-09-30T12:00:00Z',
      }),
    ),
    page,
    size: PAGE_SIZE,
    totalElements,
    totalPages: Math.ceil(totalElements / PAGE_SIZE),
  };
}

/** One backend page of the entries a search matched, `totalElements` counting all of them. */
function searchResponse(
  emails: string[],
  page = 0,
  totalElements = emails.length,
): WhitelistPageResponse {
  return {
    content: emails.map((email, index): WhitelistEntry => ({
      id: `match-${page * PAGE_SIZE + index}`,
      email,
      role: 'PROFESSOR',
      createdAt: '2026-09-30T12:00:00Z',
    })),
    page,
    size: PAGE_SIZE,
    totalElements,
    totalPages: Math.ceil(totalElements / PAGE_SIZE),
  };
}

/** Whitelist GETs that carry an email search. */
const isSearch = (request: HttpRequest<unknown>): boolean =>
  request.url === API.whitelist && request.method === 'GET' && request.params.has('email');

const isPendingRequestQueue = (request: HttpRequest<unknown>): boolean =>
  request.url === '/api/users/whitelist/requests/paged' &&
  request.params.get('status') === 'PENDING';

const isRequestQueue = (request: HttpRequest<unknown>): boolean =>
  request.url === '/api/users/whitelist/requests/paged' &&
  request.params.get('status') === 'APPROVED,REJECTED,EXPIRED';

/** One-page answer of the paged review queue, as the page walks it. */
const requestQueuePage = (
  content: unknown[],
  page = 0,
  size = PAGE_SIZE,
  totalElements = content.length,
): object => ({
  content,
  page,
  size,
  totalElements,
  totalPages: Math.max(1, Math.ceil(totalElements / size)),
});

const flushRequestQueues = (http: HttpTestingController, rows: WhitelistRequest[]): void => {
  const pendingRows = rows.filter(row => row.status === 'PENDING');
  http.expectOne(isPendingRequestQueue).flush(requestQueuePage(pendingRows));
  http.expectOne(isRequestQueue).flush(requestQueuePage(rows));
};

const normalize = (text: string | null | undefined): string =>
  (text ?? '').replace(/\s+/g, ' ').trim();

describe('WhitelistAdminPageComponent pagination', () => {
  let fixture: ComponentFixture<WhitelistAdminPageComponent>;
  let http: HttpTestingController;
  let compiled: HTMLElement;
  let errors: string[];
  let successes: string[];
  let information: string[];
  const outOfRangeProblem = {
    type: 'https://tpi.utn.edu.ar/errors/validation',
    title: 'Invalid request',
    status: 400,
    detail: 'Some future backend wording.',
    instance: '/api/users/whitelist',
    requestId: 'test-request',
  };
  const pendingRequest: WhitelistRequest = {
    id: 'request-1',
    email: 'requested@example.com',
    status: 'PENDING',
    reason: 'Course invitation',
  };

  beforeEach(async () => {
    errors = [];
    successes = [];
    information = [];
    vi.spyOn(window, 'scrollTo').mockReturnValue(undefined);
    await TestBed.configureTestingModule({
      imports: [WhitelistAdminPageComponent],
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        { provide: AuthService, useValue: {} },
        {
          provide: ToastService,
          useValue: {
            success: (message: string): void => {
              successes.push(message);
            },
            error: (message: string): void => {
              errors.push(message);
            },
            info: (message: string): void => {
              information.push(message);
            },
          },
        },
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(WhitelistAdminPageComponent);
    compiled = fixture.nativeElement as HTMLElement;
    flushRequestQueues(http, [pendingRequest]);
    fixture.detectChanges();
    // Only the search debounce runs on timers here; everything else stays real.
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
  });

  afterEach(() => {
    fixture.destroy();
    http.verify();
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  function expectPage(page: number): TestRequest {
    const request = http.expectOne(`${API.whitelist}?page=${page}&size=${PAGE_SIZE}`);
    expect(request.request.method).toBe('GET');
    return request;
  }

  function loadPage(page: number, totalElements = 21): void {
    expectPage(page).flush(pageResponse(page, totalElements));
    fixture.detectChanges();
  }

  /** The page opens on Pendientes while a request waits; these tests read the enabled list. */
  function show(label: string): void {
    const option = Array.from(viewChips()).find(item => item.textContent?.trim().startsWith(label));
    expect(option).toBeDefined();
    option!.click();
    fixture.detectChanges();
  }

  /** Buttons of the chips that choose the view; they come first in the toolbar, after the search. */
  function viewChips(): NodeListOf<HTMLButtonElement> {
    return compiled.querySelectorAll<HTMLButtonElement>(
      '.toolbar generic-filter-chips:first-of-type button',
    );
  }

  /** Opens the page with the given requests, as a fresh component, and answers the first page. */
  function openWith(requests: WhitelistRequest[], totalElements = 21): void {
    loadPage(0, totalElements);
    fixture.destroy();
    fixture = TestBed.createComponent(WhitelistAdminPageComponent);
    compiled = fixture.nativeElement as HTMLElement;
    flushRequestQueues(http, requests);
    fixture.detectChanges();
    loadPage(0, totalElements);
  }

  function button(label: string): HTMLButtonElement {
    const result = Array.from(compiled.querySelectorAll<HTMLButtonElement>('button')).find(
      item => item.textContent?.trim() === label,
    );
    expect(result).toBeDefined();
    return result!;
  }

  function click(label: string): void {
    button(label).click();
    fixture.detectChanges();
  }

  function pagerButton(label: string): HTMLButtonElement | null {
    return compiled.querySelector<HTMLButtonElement>(
      `generic-pagination button[aria-label="${label}"]`,
    );
  }

  function goNext(): void {
    pagerButton('Página siguiente')!.click();
    fixture.detectChanges();
  }

  function goPrevious(): void {
    pagerButton('Página anterior')!.click();
    fixture.detectChanges();
  }

  function emitPage(page: number): void {
    fixture.debugElement
      .query(By.css('generic-pagination'))
      .triggerEventHandler('pageChange', page);
    fixture.detectChanges();
  }

  /** Types in the field without pausing, so the debounce has not asked the backend yet. */
  function typeWithoutPause(text: string): void {
    fixture.debugElement
      .query(By.css('generic-search-field'))
      .triggerEventHandler('valueChange', text);
    fixture.detectChanges();
  }

  /** Types in the single field of the page and pauses: it filters and searches the whitelist. */
  function typeQuery(text: string): void {
    typeWithoutPause(text);
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);
    fixture.detectChanges();
  }

  /** The backend search for `email` on `page`, with the regular page size. */
  function expectSearch(email: string, page = 0): TestRequest {
    return http.expectOne(
      item =>
        isSearch(item) &&
        item.params.get('email') === email &&
        item.params.get('page') === String(page) &&
        item.params.get('size') === String(PAGE_SIZE),
    );
  }

  function answerSearch(email: string, response: WhitelistPageResponse): void {
    expectSearch(email, response.page).flush(response);
    fixture.detectChanges();
  }

  /** The dialog buttons, apart from the row buttons that share their labels. */
  function dialogButton(label: string): HTMLButtonElement {
    const result = Array.from(
      compiled.querySelectorAll<HTMLButtonElement>(
        'generic-modal button, generic-confirm-modal button',
      ),
    ).find(item => item.textContent?.trim() === label);
    expect(result).toBeDefined();
    return result!;
  }

  /** Opens the ⋮ menu of a row of the enabled list and picks "Quitar". */
  function askRemove(index = 0): void {
    compiled.querySelectorAll<HTMLButtonElement>('tbody tr generic-dropdown button')[index].click();
    fixture.detectChanges();
    const item = Array.from(
      TestBed.inject(OverlayContainer)
        .getContainerElement()
        .querySelectorAll<HTMLButtonElement>('[role="menuitem"]'),
    ).find(entry => entry.textContent?.trim() === 'Quitar');
    expect(item).toBeDefined();
    item!.click();
    fixture.detectChanges();
  }

  function confirmRemove(): void {
    dialogButton('Quitar').click();
    fixture.detectChanges();
  }

  const status = (): string => normalize(compiled.querySelector('.page-status')?.textContent);
  const summary = (): string =>
    normalize(compiled.querySelector('.tpi-pager-summary')?.textContent);

  it('requests page zero with the page size and renders only its content and totals', () => {
    loadPage(0);
    show('Habilitados');
    expect(compiled.querySelectorAll('tbody tr').length).toBe(PAGE_SIZE);
    expect(compiled.textContent).toContain('professor-0@example.com');
    expect(compiled.textContent).not.toContain('professor-10@example.com');
    expect(summary()).toBe('Mostrando 1–10 de 21 emails');
    expect(status()).toBe('Página 1 de 3 · 21 emails');
    expect(pagerButton('Página anterior')!.disabled).toBe(true);
    expect(pagerButton('Página siguiente')!.disabled).toBe(false);
  });

  it('still shows the pager, with its summary, when exactly one page of emails is enabled', () => {
    loadPage(0, PAGE_SIZE);
    show('Habilitados');
    expect(compiled.querySelectorAll('tbody tr').length).toBe(PAGE_SIZE);
    expect(compiled.querySelector('generic-pagination')).not.toBeNull();
    expect(summary()).toBe('Mostrando 1–10 de 10 emails');
    expect(status()).toBe('Página 1 de 1 · 10 emails');
  });

  it('shows the pager once there is one email more than a page holds', () => {
    loadPage(0, PAGE_SIZE + 1);
    show('Habilitados');
    expect(compiled.querySelector('generic-pagination')).not.toBeNull();
    expect(summary()).toBe('Mostrando 1–10 de 11 emails');
  });

  it('chooses the view with filter chips in the toolbar, counting only what is pending', () => {
    loadPage(0);
    expect(compiled.querySelector('generic-segmented')).toBeNull();
    const labels = Array.from(viewChips()).map(item => normalize(item.textContent));
    expect(labels).toEqual(['Habilitados', 'Pendientes (1)', 'Finalizadas']);
  });

  it('shows no number on Pendientes when nothing waits for review', () => {
    openWith([{ id: 'done-1', email: 'approved@example.com', status: 'APPROVED' }]);

    const labels = Array.from(viewChips()).map(item => normalize(item.textContent));
    expect(labels).toEqual(['Habilitados', 'Pendientes', 'Finalizadas']);
  });

  it('shows the reason of each pending request', () => {
    loadPage(0);

    expect(normalize(compiled.querySelector('thead')?.textContent)).toContain('Motivo');
    expect(normalize(compiled.querySelector('tbody')?.textContent)).toContain('Course invitation');
    expect(compiled.querySelector('tbody .reason')).not.toBeNull();
  });

  it('shows the reason of the resolved requests too', () => {
    openWith([
      {
        id: 'done-1',
        email: 'approved@example.com',
        status: 'APPROVED',
        reason: 'Se suma como docente',
      },
    ]);
    show('Finalizadas');

    expect(normalize(compiled.querySelector('thead')?.textContent)).toContain('Motivo');
    expect(normalize(compiled.querySelector('tbody')?.textContent)).toContain(
      'Se suma como docente',
    );
  });

  it('shows in the enabled list the reason of the approved request for that email', () => {
    openWith([
      {
        id: 'done-1',
        email: 'Professor-0@Example.com',
        status: 'APPROVED',
        reason: 'Cátedra de Programación II',
      },
    ]);
    show('Habilitados');

    expect(normalize(compiled.querySelector('thead')?.textContent)).toContain('Motivo');
    const rows = Array.from(compiled.querySelectorAll('tbody tr')).map(row =>
      normalize(row.textContent),
    );
    expect(rows[0]).toContain('Cátedra de Programación II');
    expect(rows[1]).not.toContain('Cátedra de Programación II');
    expect(rows[1]).toContain('—');
  });

  it('requests the following and previous backend pages when navigating', () => {
    loadPage(0);
    show('Habilitados');
    goNext();
    loadPage(1);
    expect(status()).toBe('Página 2 de 3 · 21 emails');
    expect(compiled.textContent).toContain('professor-10@example.com');
    goPrevious();
    loadPage(0);
    expect(pagerButton('Página anterior')!.disabled).toBe(true);
  });

  it('never requests negative pages or pages beyond the final page even if events are emitted', () => {
    loadPage(0);
    show('Habilitados');
    emitPage(-1);
    http.expectNone(request => request.url === API.whitelist);
    goNext();
    loadPage(1);
    goNext();
    loadPage(2);
    expect(pagerButton('Página siguiente')!.disabled).toBe(true);
    emitPage(3);
    http.expectNone(request => request.url === API.whitelist);
  });

  it('keeps the table mounted and marks it busy while a page is loading', () => {
    loadPage(0);
    show('Habilitados');
    goNext();
    const request = expectPage(1);
    expect(compiled.querySelector('generic-table[aria-busy="true"]')).not.toBeNull();
    expect(compiled.querySelector('generic-skeleton')).toBeNull();
    request.flush(pageResponse(1));
    fixture.detectChanges();
    expect(compiled.querySelector('generic-table[aria-busy="false"]')).not.toBeNull();
  });

  it('shows the pager for a single page too, so the total is always written below the table', () => {
    loadPage(0, 3);
    show('Habilitados');
    expect(compiled.querySelector('generic-pagination')).not.toBeNull();
    expect(summary()).toBe('Mostrando 1–3 de 3 emails');
    expect(status()).toBe('Página 1 de 1 · 3 emails');
  });

  it('shows an empty state and zero totals for an empty whitelist', () => {
    loadPage(0, 0);
    show('Habilitados');
    expect(compiled.querySelector('generic-pagination')).toBeNull();
    expect(compiled.textContent).toContain('Todavía no hay emails habilitados.');
    expect(status()).toBe('Página 0 de 0 · 0 emails');
  });

  it('resets to page zero and reloads after enabling an email from the field', () => {
    loadPage(0);
    show('Habilitados');
    goNext();
    loadPage(1);
    typeQuery('new@example.com');
    answerSearch('new@example.com', searchResponse([]));
    expect(compiled.textContent).toContain('new@example.com');
    expect(compiled.textContent).toContain('no está en la lista');
    click('Habilitar como Profesor');
    const request = http.expectOne(item => item.url === API.whitelist && item.method === 'POST');
    expect(request.request.body).toEqual({ email: 'new@example.com', role: 'PROFESSOR' });
    request.flush({ id: 'new-entry' });
    loadPage(0, 22);
    expect(pagerButton('Página anterior')!.disabled).toBe(true);
    expect(successes.length).toBe(1);
    expect(
      (
        fixture.debugElement.query(By.css('generic-search-field')).componentInstance as {
          value(): string;
        }
      ).value(),
    ).toBe('');
  });

  it('enables a Gestor with the second button', () => {
    loadPage(0);
    show('Habilitados');
    typeQuery('boss@example.com');
    answerSearch('boss@example.com', searchResponse([]));
    click('Habilitar como Gestor');
    const request = http.expectOne(item => item.url === API.whitelist && item.method === 'POST');
    expect(request.request.body).toEqual({ email: 'boss@example.com', role: 'GESTOR' });
    request.flush({ id: 'new-entry' });
    loadPage(0, 22);
  });

  it('says so when the email is already enabled', () => {
    loadPage(0);
    show('Habilitados');
    typeQuery('new@example.com');
    answerSearch('new@example.com', searchResponse([]));
    click('Habilitar como Profesor');
    http
      .expectOne(item => item.url === API.whitelist && item.method === 'POST')
      .flush(
        { type: 'https://tpi.utn.frc/errors/duplicate-email', title: 'Duplicate', status: 409 },
        { status: 409, statusText: 'Conflict' },
      );
    fixture.detectChanges();
    expect(errors).toEqual(['Ese email ya está habilitado.']);
    http.expectNone(request => request.url === API.whitelist && request.method === 'GET');
  });

  describe('search', () => {
    it('asks the backend for the matching emails and pages them like the full list', () => {
      loadPage(0);
      show('Habilitados');
      typeQuery('professor-1');
      const firstPage = Array.from({ length: PAGE_SIZE }, (_, i) => `professor-1${i}@example.com`);
      answerSearch('professor-1', searchResponse(firstPage, 0, 11));
      expect(compiled.querySelectorAll('tbody tr').length).toBe(PAGE_SIZE);
      expect(compiled.querySelector('generic-pagination')).not.toBeNull();
      goNext();
      answerSearch('professor-1', searchResponse(['professor-1@example.com'], 1, 11));
      expect(compiled.querySelectorAll('tbody tr').length).toBe(1);
      expect(status()).toBe('Página 2 de 2 · 11 emails');
    });

    it('finds an email no matter how far down the whitelist it is', () => {
      loadPage(0, 250);
      show('Habilitados');
      typeQuery('professor-240@example.com');
      answerSearch('professor-240@example.com', searchResponse(['professor-240@example.com']));
      expect(compiled.querySelectorAll('tbody tr').length).toBe(1);
      expect(compiled.textContent).toContain('professor-240@example.com');
      expect(compiled.querySelector('.propose')).toBeNull();
      expect(compiled.textContent).not.toContain('Se buscó entre los primeros');
    });

    it('waits for a pause in the typing and searches only the last text', () => {
      loadPage(0);
      show('Habilitados');
      typeWithoutPause('pro');
      vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS - 1);
      typeWithoutPause('prof');
      vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS - 1);
      http.expectNone(isSearch);
      vi.advanceTimersByTime(1);
      answerSearch('prof', searchResponse(['prof@example.com']));
      http.expectNone(isSearch);
    });

    it('does not offer to enable an email that is already on the list', () => {
      loadPage(0);
      show('Habilitados');
      typeQuery('professor-3@example.com');
      answerSearch(
        'professor-3@example.com',
        searchResponse(['PROFESSOR-3@example.com', 'xprofessor-3@example.com']),
      );
      expect(compiled.querySelector('.propose')).toBeNull();
      expect(compiled.querySelectorAll('tbody tr').length).toBe(2);
    });

    it('offers to enable an email only once its own search answered without it', () => {
      loadPage(0);
      show('Habilitados');
      typeWithoutPause('new@example.com');
      expect(compiled.querySelector('.propose')).toBeNull();
      vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);
      fixture.detectChanges();
      expect(compiled.querySelector('.propose')).toBeNull();
      answerSearch('new@example.com', searchResponse([]));
      expect(compiled.querySelector('.propose')).not.toBeNull();
    });

    it('does not offer an email whose matches span more than one page', () => {
      loadPage(0);
      show('Habilitados');
      typeQuery('a@example.com');
      const others = Array.from({ length: PAGE_SIZE }, (_, i) => `x${i}a@example.com`);
      answerSearch('a@example.com', searchResponse(others, 0, 11));
      expect(compiled.querySelector('.propose')).toBeNull();
    });

    it('explains how to enable an email when nothing matches', () => {
      loadPage(0);
      show('Habilitados');
      typeQuery('zzz');
      answerSearch('zzz', searchResponse([]));
      expect(compiled.textContent).toContain('Ningún email habilitado coincide.');
    });

    it('goes back to the full list at once when the field is emptied', () => {
      loadPage(0);
      show('Habilitados');
      typeQuery('professor-1');
      answerSearch('professor-1', searchResponse(['professor-1@example.com']));
      typeWithoutPause('');
      loadPage(0);
      expect(compiled.querySelectorAll('tbody tr').length).toBe(PAGE_SIZE);
      expect(compiled.querySelector('generic-pagination')).not.toBeNull();
    });

    it('asks nothing when the field goes back to the text already searched', () => {
      loadPage(0);
      show('Habilitados');
      typeWithoutPause('pro');
      typeQuery('');
      http.expectNone(request => request.url === API.whitelist);
    });

    it('searches again after the list changed', () => {
      loadPage(0);
      show('Habilitados');
      typeQuery('professor-1');
      answerSearch('professor-1', searchResponse(['professor-1@example.com']));
      askRemove();
      confirmRemove();
      http.expectOne(`${API.whitelist}/match-0`).flush(null);
      answerSearch('professor-1', searchResponse([]));
    });

    it('says the search failed and retries it', () => {
      loadPage(0);
      show('Habilitados');
      typeQuery('professor-1');
      expectSearch('professor-1').flush(null, { status: 500, statusText: 'Server Error' });
      fixture.detectChanges();
      expect(compiled.textContent).toContain('No pudimos buscar en la lista.');
      click('Reintentar');
      answerSearch('professor-1', searchResponse(['professor-1@example.com']));
      expect(compiled.querySelectorAll('tbody tr').length).toBe(1);
    });
  });

  describe('role filter', () => {
    function chooseRoles(roles: string[]): void {
      (fixture.componentInstance as unknown as { setRoles: (value: string[]) => void }).setRoles(
        roles,
      );
      fixture.detectChanges();
    }

    function expectQuery(params: Record<string, string>): TestRequest {
      return http.expectOne(
        item =>
          item.url === API.whitelist &&
          Object.entries(params).every(([key, value]) => item.params.get(key) === value),
      );
    }

    it('does not offer role chips: the toolbar only has the view chips', () => {
      loadPage(0);
      show('Habilitados');
      expect(compiled.querySelectorAll('.toolbar generic-filter-chips').length).toBe(1);
      const chips = Array.from(viewChips()).map(item => normalize(item.textContent));
      expect(chips).not.toContain('Profesor');
      expect(chips).not.toContain('Gestor');
    });

    it('asks the backend for the chosen roles from the first page, keeping the table mounted', () => {
      loadPage(0);
      show('Habilitados');
      goNext();
      loadPage(1);
      chooseRoles(['GESTOR', 'PROFESSOR']);
      expect(compiled.querySelector('generic-skeleton')).toBeNull();
      expectQuery({ page: '0', role: 'GESTOR,PROFESSOR' }).flush(pageResponse(0, 3));
      fixture.detectChanges();
      expect(status()).toBe('Página 1 de 1 · 3 emails');
    });

    it('drops the role from the request when every chip is cleared', () => {
      loadPage(0);
      show('Habilitados');
      chooseRoles(['GESTOR']);
      expectQuery({ role: 'GESTOR' }).flush(pageResponse(0, 3));
      chooseRoles([]);
      const request = expectQuery({ page: '0' });
      expect(request.request.params.has('role')).toBe(false);
      request.flush(pageResponse(0));
    });

    it('does not offer to enable an email that a role filter may be hiding', () => {
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      loadPage(0);
      show('Habilitados');
      chooseRoles(['GESTOR']);
      expectQuery({ role: 'GESTOR' }).flush(pageResponse(0, 3));
      typeQuery('usuario29@example.com');
      expectQuery({ email: 'usuario29@example.com', role: 'GESTOR' }).flush(searchResponse([]));
      fixture.detectChanges();
      expect(compiled.textContent).not.toContain('no está en la lista');
      expect(compiled.textContent).toContain('Ningún email habilitado coincide.');
    });
  });

  describe('order', () => {
    function sortBy(key: string, direction: 'asc' | 'desc'): void {
      fixture.debugElement
        .query(By.css('generic-table'))
        .triggerEventHandler('sortChange', { key, direction });
      fixture.detectChanges();
    }

    it('orders the whole whitelist on the backend, not only the page in view', () => {
      loadPage(0);
      show('Habilitados');
      sortBy('email', 'desc');
      expect(compiled.querySelector('generic-skeleton')).toBeNull();
      http
        .expectOne(`${API.whitelist}?page=0&size=${PAGE_SIZE}&sort=email&direction=desc`)
        .flush(pageResponse(0));
      fixture.detectChanges();
      goNext();
      http
        .expectOne(`${API.whitelist}?page=1&size=${PAGE_SIZE}&sort=email&direction=desc`)
        .flush(pageResponse(1));
    });

    it('goes back to the first page when the order changes', () => {
      loadPage(0);
      show('Habilitados');
      goNext();
      loadPage(1);
      sortBy('createdAt', 'asc');
      http
        .expectOne(`${API.whitelist}?page=0&size=${PAGE_SIZE}&sort=createdAt&direction=asc`)
        .flush(pageResponse(0));
    });

    it('ignores an order on a column the backend cannot sort by', () => {
      loadPage(0);
      show('Habilitados');
      sortBy('role', 'asc');
      http.expectNone(item => item.url === API.whitelist);
    });
  });

  it('filters the resolved requests by result from the page bar, not from a column filter', () => {
    loadPage(0);
    // A page that opens with two resolved requests and nothing pending.
    fixture.destroy();
    fixture = TestBed.createComponent(WhitelistAdminPageComponent);
    compiled = fixture.nativeElement as HTMLElement;
    flushRequestQueues(http, [
      { id: 'done-1', email: 'approved@example.com', status: 'APPROVED' },
      { id: 'done-2', email: 'rejected@example.com', status: 'REJECTED' },
    ]);
    fixture.detectChanges();
    loadPage(0);
    show('Finalizadas');

    // No column filter in the header (the page-size picker of the pager is not one).
    expect(compiled.querySelector('generic-table thead select')).toBeNull();
    const resultChips = compiled.querySelectorAll('generic-filter-chips')[1];
    const chips = Array.from(resultChips.querySelectorAll<HTMLButtonElement>('button')).map(item =>
      normalize(item.textContent),
    );
    expect(chips).toEqual(['Aprobada', 'Rechazada']);

    fixture.debugElement
      .queryAll(By.css('generic-filter-chips'))[1]
      .triggerEventHandler('valueChange', ['REJECTED']);
    fixture.detectChanges();

    const rows = Array.from(compiled.querySelectorAll('tbody tr')).map(row => row.textContent);
    expect(rows.length).toBe(1);
    expect(rows[0]).toContain('rejected@example.com');
  });

  it('resets to page zero after approval and keeps the resolved request in Finalizadas', () => {
    loadPage(0);
    show('Habilitados');
    goNext();
    loadPage(1);
    show('Pendientes');
    click('Aprobar');
    http.expectOne(API.whitelistRequestById(pendingRequest.id)).flush(null);
    const response = pageResponse(0, 22);
    response.content[0].email = pendingRequest.email;
    expectPage(0).flush(response);
    fixture.detectChanges();
    expect(pagerButton('Página anterior')!.disabled).toBe(true);
    expect(compiled.querySelector('tbody tr')?.textContent).toContain(pendingRequest.email);
    http.expectNone(isRequestQueue);
    show('Finalizadas');
    expect(compiled.textContent).toContain('Aprobada');
  });

  it('does not reload entries after rejecting a request', () => {
    loadPage(0);
    click('Rechazar');
    fixture.debugElement
      .query(By.css('generic-textarea'))
      .triggerEventHandler('valueChange', 'Invalid invitation');
    fixture.detectChanges();
    dialogButton('Rechazar').click();
    http.expectOne(API.whitelistRequestById(pendingRequest.id)).flush(null);
    fixture.detectChanges();
    http.expectNone(request => request.url === API.whitelist);
    show('Finalizadas');
    expect(compiled.textContent).toContain('Rechazada');
  });

  it('moves to the previous page after deleting the only row of a non-first page', () => {
    loadPage(0, PAGE_SIZE + 1);
    show('Habilitados');
    goNext();
    loadPage(1, PAGE_SIZE + 1);
    askRemove();
    confirmRemove();
    http.expectOne(`${API.whitelist}/entry-10`).flush(null);
    loadPage(0, PAGE_SIZE);
    expect(summary()).toBe('Mostrando 1–10 de 10 emails');
    expect(status()).toBe('Página 1 de 1 · 10 emails');
  });

  it('stays on the current page after deleting one of several rows', () => {
    loadPage(0);
    show('Habilitados');
    goNext();
    loadPage(1);
    askRemove();
    confirmRemove();
    http.expectOne(`${API.whitelist}/entry-10`).flush(null);
    loadPage(1, 20);
    expect(status()).toBe('Página 2 de 2 · 20 emails');
  });

  it('keeps page zero valid after deleting the final entry', () => {
    loadPage(0, 1);
    show('Habilitados');
    askRemove();
    confirmRemove();
    http.expectOne(`${API.whitelist}/entry-0`).flush(null);
    loadPage(0, 0);
    expect(compiled.textContent).toContain('Todavía no hay emails habilitados.');
  });

  describe('removing an email', () => {
    it('asks first, and says the account that already exists stays active', () => {
      loadPage(0);
      show('Habilitados');
      askRemove();
      const dialog = normalize(
        Array.from(compiled.querySelectorAll('generic-modal, generic-confirm-modal'))
          .map(item => item.textContent)
          .join(' '),
      );
      expect(dialog).toContain('¿Quitar de la whitelist?');
      expect(dialog).toContain('professor-0@example.com');
      expect(dialog).toContain('sigue activa');
      http.expectNone(`${API.whitelist}/entry-0`);
    });

    it('does nothing when the dialog is cancelled', () => {
      loadPage(0);
      show('Habilitados');
      askRemove();
      dialogButton('Cancelar').click();
      fixture.detectChanges();
      expect(compiled.querySelector('generic-confirm-modal [role="alertdialog"]')).toBeNull();
      http.expectNone(`${API.whitelist}/entry-0`);
    });
  });

  it('preserves the error state when a page request fails', () => {
    expectPage(0).flush(
      { detail: 'Requested page is out of range.' },
      { status: 400, statusText: 'Bad Request' },
    );
    fixture.detectChanges();
    show('Habilitados');
    expect(compiled.textContent).toContain('No pudimos cargar la lista blanca.');
    expect(compiled.textContent).toContain(
      'Revisá tu conexión y volvé a intentar en unos segundos.',
    );
    expect(compiled.querySelector('generic-pagination')).toBeNull();
    click('Reintentar');
    loadPage(0);
    expect(pagerButton('Página siguiente')!.disabled).toBe(false);
  });

  it('does not advance the confirmed page after failed navigation and allows retry', () => {
    loadPage(0);
    show('Habilitados');
    goNext();
    expectPage(1).flush(null, { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();
    click('Reintentar');
    loadPage(0);
    expect(status()).toBe('Página 1 de 3 · 21 emails');
    goNext();
    loadPage(1);
  });

  it('recovers once to page zero on validation regardless of the backend detail wording', () => {
    loadPage(0);
    show('Habilitados');
    goNext();
    loadPage(1);
    goNext();
    expectPage(2).flush(outOfRangeProblem, { status: 400, statusText: 'Bad Request' });
    loadPage(0, 16);
    expect(status()).toBe('Página 1 de 2 · 16 emails');
    expect(information).toEqual(['La lista cambió. Volvimos a la primera página.']);
    expect(compiled.textContent).not.toContain('No pudimos cargar la lista blanca.');
    expect(compiled.textContent).not.toContain(outOfRangeProblem.detail);
    expect(pagerButton('Página anterior')!.disabled).toBe(true);
    http.expectNone(request => request.url === API.whitelist);
  });

  it('recovers to page zero when a validation response omits detail', () => {
    loadPage(0);
    show('Habilitados');
    goNext();
    loadPage(1);
    goNext();
    expectPage(2).flush(
      { type: outOfRangeProblem.type, title: outOfRangeProblem.title, status: 400 },
      { status: 400, statusText: 'Bad Request' },
    );
    loadPage(0, 16);
    expect(status()).toBe('Página 1 de 2 · 16 emails');
    expect(compiled.textContent).not.toContain('No pudimos cargar la lista blanca.');
    expect(information.length).toBe(1);
    http.expectNone(request => request.url === API.whitelist);
  });

  it('does not retry a validation error while requesting page zero', () => {
    expectPage(0).flush(outOfRangeProblem, { status: 400, statusText: 'Bad Request' });
    fixture.detectChanges();
    show('Habilitados');
    http.expectNone(request => request.url === API.whitelist);
    expect(compiled.textContent).toContain('No pudimos cargar la lista blanca.');
    expect(compiled.textContent).toContain(
      'La lista cambió mientras la recorrías. Volvé a cargarla.',
    );
    expect(compiled.textContent).not.toContain(outOfRangeProblem.detail);
    expect(information).toEqual([]);
    expect(compiled.querySelector('generic-pagination')).toBeNull();
  });

  it('also handles direct HttpClient range errors without the application interceptor', () => {
    loadPage(0);
    show('Habilitados');
    vi.spyOn(TestBed.inject(AdminUsersService), 'listWhitelist').mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 400, error: outOfRangeProblem })),
    );
    goNext();
    loadPage(0);
    expect(pagerButton('Página siguiente')!.disabled).toBe(false);
    expect(information.length).toBe(1);
  });

  it('does not loop if the page-zero recovery request also fails', () => {
    loadPage(0);
    show('Habilitados');
    goNext();
    expectPage(1).flush(outOfRangeProblem, { status: 400, statusText: 'Bad Request' });
    expectPage(0).flush(outOfRangeProblem, { status: 400, statusText: 'Bad Request' });
    fixture.detectChanges();
    http.expectNone(request => request.url === API.whitelist);
    expect(compiled.textContent).toContain('No pudimos cargar la lista blanca.');
    expect(compiled.textContent).toContain(
      'La lista cambió mientras la recorrías. Volvé a cargarla.',
    );
    expect(compiled.textContent).not.toContain(outOfRangeProblem.detail);
    expect(information.length).toBe(1);
    click('Reintentar');
    loadPage(0);
  });

  it('does not retry non-validation errors on a non-zero page and explains them without their detail', () => {
    loadPage(0);
    show('Habilitados');
    goNext();
    expectPage(1).flush(
      { ...outOfRangeProblem, type: 'https://tpi.utn.edu.ar/errors/access-denied', status: 403 },
      { status: 403, statusText: 'Forbidden' },
    );
    fixture.detectChanges();
    http.expectNone(request => request.url === API.whitelist);
    expect(compiled.textContent).toContain('No pudimos cargar la lista blanca.');
    expect(compiled.textContent).toContain('No tenés permisos para realizar esta acción.');
    expect(compiled.textContent).not.toContain(outOfRangeProblem.detail);
    expect(information).toEqual([]);
    expect(compiled.querySelector('generic-pagination')).toBeNull();
  });

  it('never renders a backend detail that carries a technical identifier', () => {
    const detail = 'User 3fa85f64-5717-4562-b3fc-2c963f66afa6 not found';
    expectPage(0).flush(
      {
        ...outOfRangeProblem,
        type: 'https://tpi.utn.edu.ar/errors/unexpected-error',
        status: 500,
        detail,
      },
      { status: 500, statusText: 'Server Error' },
    );
    fixture.detectChanges();
    show('Habilitados');
    expect(compiled.textContent).not.toContain('3fa85f64-5717-4562-b3fc-2c963f66afa6');
    expect(compiled.textContent).toContain('No pudimos cargar la lista blanca.');
    expect(compiled.textContent).toContain(
      'Revisá tu conexión y volvé a intentar en unos segundos.',
    );
  });

  it('shows the text of a known contract code and no global toast when the list fails', () => {
    expectPage(0).flush(
      {
        ...outOfRangeProblem,
        type: 'https://tpi.utn.edu.ar/errors/conflict',
        status: 409,
        code: 'USERS_EMAIL_NOT_WHITELISTED',
        detail: 'Email 3fa85f64 is not whitelisted.',
      },
      { status: 409, statusText: 'Conflict' },
    );
    fixture.detectChanges();
    show('Habilitados');
    expect(compiled.textContent).toContain('Ese email no está habilitado para usar la plataforma.');
    expect(compiled.textContent).not.toContain('3fa85f64');
    expect(errors).toEqual([]);
  });

  it('keeps the screen text over a generic agreed type and shows no global toast', () => {
    expectPage(0).flush(
      { ...outOfRangeProblem, type: 'https://tpi.utn.edu.ar/errors/unexpected-error', status: 503 },
      { status: 503, statusText: 'Service Unavailable' },
    );
    fixture.detectChanges();
    show('Habilitados');
    expect(compiled.textContent).toContain(
      'Revisá tu conexión y volvé a intentar en unos segundos.',
    );
    expect(compiled.textContent).not.toContain(outOfRangeProblem.detail);
    expect(errors).toEqual([]);
  });

  it('cancels an older navigation request when an enabled email reloads page zero', () => {
    loadPage(0);
    show('Habilitados');
    goNext();
    const older = expectPage(1);
    typeQuery('new@example.com');
    answerSearch('new@example.com', searchResponse([]));
    click('Habilitar como Profesor');
    http
      .expectOne(request => request.url === API.whitelist && request.method === 'POST')
      .flush({ id: 'new-entry' });
    expect(older.cancelled).toBe(true);
    const response = pageResponse(0, 22);
    response.content[0].email = 'new@example.com';
    expectPage(0).flush(response);
    fixture.detectChanges();
    expect(compiled.textContent).toContain('new@example.com');
    expect(status()).toBe('Página 1 de 3 · 22 emails');
  });

  it('cancels older navigation on approval and hides unconfirmed pagination status', () => {
    loadPage(0);
    show('Habilitados');
    goNext();
    const older = expectPage(1);
    show('Pendientes');
    click('Aprobar');
    http.expectOne(API.whitelistRequestById(pendingRequest.id)).flush(null);
    fixture.detectChanges();
    expect(older.cancelled).toBe(true);
    expect(status()).toBe('');
    loadPage(0, 22);
    expect(status()).toBe('Página 1 de 3 · 22 emails');
  });

  it('does not announce previous-page totals during an approval refresh', () => {
    loadPage(0);
    show('Habilitados');
    goNext();
    loadPage(1);
    show('Pendientes');
    click('Aprobar');
    http.expectOne(API.whitelistRequestById(pendingRequest.id)).flush(null);
    fixture.detectChanges();
    expect(status()).toBe('');
    loadPage(0, 22);
    expect(status()).toContain('22 emails');
  });

  it('cancels pending whitelist GET requests when the component is destroyed', () => {
    const request = expectPage(0);
    fixture.destroy();
    expect(request.cancelled).toBe(true);
  });

  for (const action of ['add', 'delete', 'approve']) {
    it(`cancels a pending ${action} request on destruction without starting another whitelist load`, () => {
      loadPage(0);
      let request: TestRequest;
      if (action === 'add') {
        show('Habilitados');
        typeQuery('new@example.com');
        answerSearch('new@example.com', searchResponse([]));
        click('Habilitar como Profesor');
        request = http.expectOne(item => item.url === API.whitelist && item.method === 'POST');
      } else if (action === 'delete') {
        show('Habilitados');
        askRemove();
        confirmRemove();
        request = http.expectOne(`${API.whitelist}/entry-0`);
      } else {
        click('Aprobar');
        request = http.expectOne(API.whitelistRequestById(pendingRequest.id));
      }
      fixture.destroy();
      expect(request.cancelled).toBe(true);
      http.expectNone(item => item.url === API.whitelist);
    });
  }

  it('does not navigate or reload after a failed deletion', () => {
    loadPage(0, 11);
    show('Habilitados');
    goNext();
    loadPage(1, 11);
    askRemove();
    confirmRemove();
    http
      .expectOne(`${API.whitelist}/entry-10`)
      .flush(null, { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();
    http.expectNone(request => request.url === API.whitelist);
    expect(status()).toBe('Página 2 de 2 · 11 emails');
    expect(errors.length).toBe(1);
  });

  it('keeps a persistent live status and native keyboard-accessible pagination buttons', () => {
    loadPage(0);
    show('Habilitados');
    const nav = compiled.querySelector('generic-pagination nav');
    const live = compiled.querySelector('.page-status');
    expect(nav?.getAttribute('aria-label')).toBe('Paginación de emails');
    expect(live?.getAttribute('role')).toBe('status');
    expect(live?.getAttribute('aria-live')).toBe('polite');
    expect(live?.getAttribute('aria-atomic')).toBe('true');
    const next = pagerButton('Página siguiente')!;
    expect(next.tabIndex).toBe(0);
    expect(next.type).toBe('button');
    next.focus();
    expect(document.activeElement).toBe(next);
    goNext();
    loadPage(1);
    expect(compiled.querySelector('.page-status')).toBe(live);
    expect(live?.textContent).toContain('Página 2 de 3');
    const previous = pagerButton('Página anterior')!;
    previous.focus();
    expect(document.activeElement).toBe(previous);
  });

  it('has no inner tabs, no repeated title and no administrators section', () => {
    loadPage(0);
    expect(compiled.querySelector('generic-tabs')).toBeNull();
    expect(compiled.textContent).not.toContain('Accesos');
    expect(compiled.textContent).not.toContain('Administradores');
    http.expectNone(API.users);
  });
});

describe('WhitelistAdminPageComponent · requests', () => {
  let fixture: ComponentFixture<WhitelistAdminPageComponent>;
  let http: HttpTestingController;
  let toast: {
    error: ReturnType<typeof vi.fn>;
    success: ReturnType<typeof vi.fn>;
    info: ReturnType<typeof vi.fn>;
  };

  function request(status: WhitelistRequest['status'], id = 'request-1'): WhitelistRequest {
    return {
      id,
      email: `${id}@utn.edu.ar`,
      status,
      reason: 'Designación de cátedra',
      rejectionReason: status === 'REJECTED' ? 'No corresponde' : undefined,
      createdAt: '2030-01-01T00:00:00Z',
      expiresAt: '2030-01-08T00:00:00Z',
    };
  }

  beforeEach(() => {
    toast = { error: vi.fn(), success: vi.fn(), info: vi.fn() };
    TestBed.configureTestingModule({
      imports: [WhitelistAdminPageComponent],
      providers: [
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        { provide: ToastService, useValue: toast },
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(WhitelistAdminPageComponent);
    http.expectOne(`${API.whitelist}?page=0&size=${PAGE_SIZE}`).flush(pageResponse(0, 0));
    vi.spyOn(window, 'scrollTo').mockImplementation(() => undefined);
    vi.spyOn(window, 'requestAnimationFrame').mockImplementation(callback => {
      callback(0);
      return 0;
    });
  });

  afterEach(() => {
    fixture.destroy();
    http.verify();
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

  function load(rows: WhitelistRequest[]): void {
    flushRequestQueues(http, rows);
    fixture.detectChanges();
  }

  function show(label: string): void {
    const option = Array.from(
      root().querySelectorAll<HTMLButtonElement>(
        '.toolbar generic-filter-chips:first-of-type button',
      ),
    ).find(item => item.textContent?.trim().startsWith(label));
    if (!option) throw new Error(`Missing view ${label}`);
    option.click();
    fixture.detectChanges();
  }

  const pressedView = (): string =>
    normalize(
      root().querySelector(
        '.toolbar generic-filter-chips:first-of-type button[aria-pressed="true"]',
      )?.textContent,
    ).replace(/\s*\(\d+\)$/, '');

  function row(id = 'request-1'): HTMLElement {
    const found = Array.from(root().querySelectorAll<HTMLElement>('tbody tr')).find(
      item => normalize(item.querySelector('td')?.textContent) === `${id}@utn.edu.ar`,
    );
    if (!found) throw new Error(`Missing request row ${id}`);
    return found;
  }

  function clickAction(label: string, id = 'request-1'): void {
    const target = Array.from(row(id).querySelectorAll<HTMLButtonElement>('button')).find(
      item => item.textContent?.trim() === label,
    );
    if (!target) throw new Error(`Missing ${label} action`);
    target.click();
    fixture.detectChanges();
  }

  function dialogButton(label: string): HTMLButtonElement {
    const target = Array.from(
      root().querySelectorAll<HTMLButtonElement>('generic-modal button'),
    ).find(item => item.textContent?.trim() === label);
    if (!target) throw new Error(`Missing dialog button ${label}`);
    return target;
  }

  function writeReason(text: string): void {
    fixture.debugElement.query(By.css('generic-textarea')).triggerEventHandler('valueChange', text);
    fixture.detectChanges();
  }

  function expectExpiredRow(id = 'request-1'): void {
    const found = row(id);
    expect(found.querySelector('generic-badge')?.textContent?.trim()).toBe('Vencida');
    expect(found.textContent).not.toContain('Pendiente');
    expect(found.querySelector('generic-button')).toBeNull();
    expect(found.querySelector('generic-textarea')).toBeNull();
  }

  it('opens on Pendientes when a request is waiting', () => {
    load([request('PENDING')]);
    expect(pressedView()).toBe('Pendientes');
  });

  it('opens on Habilitados when nothing is waiting', () => {
    load([request('APPROVED')]);
    expect(pressedView()).toBe('Habilitados');
  });

  it('keeps the view the user picked when the requests are reloaded', () => {
    load([request('PENDING')]);
    show('Habilitados');
    expect(pressedView()).toBe('Habilitados');
  });

  it('shows explicit Vencida text with no review actions or rejection textarea', () => {
    load([request('EXPIRED')]);
    show('Finalizadas');
    expectExpiredRow();
    expect(row().textContent).toContain('Venció:');
  });

  it('explains once that approving enables a Profesor, instead of repeating it per row', () => {
    load([request('PENDING')]);
    expect(normalize(root().querySelector('.note')?.textContent)).toContain(
      'Al aprobar, el email queda habilitado como Profesor',
    );
    expect(row().textContent).not.toContain('Pide');
  });

  it('offers reject and approve as the same kind of row action', () => {
    load([request('PENDING')]);
    const actions = Array.from(row().querySelectorAll<HTMLButtonElement>('button.action'));
    expect(actions.map(item => normalize(item.textContent))).toEqual(['Rechazar', 'Aprobar']);
    expect(new Set(actions.map(item => item.className)).size).toBe(1);
  });

  it('preserves pending controls, deadline display, and approval behavior', () => {
    load([request('PENDING')]);
    expect(row().querySelector('generic-textarea')).toBeNull();
    expect(row().textContent).toContain('Designación de cátedra');
    expect(row().querySelector('generic-badge')).not.toBeNull();
    expect(root().querySelector('thead')?.textContent).toContain('Vence');
    clickAction('Aprobar');
    const patch = http.expectOne('/api/users/whitelist/requests/request-1');
    expect(patch.request.body).toEqual({ approve: true });
    patch.flush(null);
    http.expectOne(`${API.whitelist}?page=0&size=${PAGE_SIZE}`).flush(pageResponse(0, 0));
    fixture.detectChanges();
    expect(pressedView()).toBe('Habilitados');
    show('Finalizadas');
    expect(row().querySelector('generic-badge')?.textContent?.trim()).toBe('Aprobada');
    expect(toast.success).toHaveBeenCalledWith('Solicitud aprobada');
  });

  it('preserves pending rejection with the existing reason payload', () => {
    load([request('PENDING')]);
    clickAction('Rechazar');
    writeReason('No corresponde');
    dialogButton('Rechazar').click();
    const patch = http.expectOne('/api/users/whitelist/requests/request-1');
    expect(patch.request.body).toEqual({ approve: false, rejection_reason: 'No corresponde' });
    patch.flush(null);
    fixture.detectChanges();
    show('Finalizadas');
    expect(row().textContent).toContain('Rechazada');
    expect(row().textContent).toContain('No corresponde');
    expect(toast.success).toHaveBeenCalledWith('Solicitud rechazada');
  });

  it('asks for a reason before rejecting and does not send an empty one', () => {
    load([request('PENDING')]);
    clickAction('Rechazar');
    expect(root().querySelector('generic-modal generic-textarea')).not.toBeNull();
    dialogButton('Rechazar').click();
    fixture.detectChanges();
    http.expectNone('/api/users/whitelist/requests/request-1');
    // The field says it, once: no toast repeats it.
    expect(toast.error).not.toHaveBeenCalled();
    expect(root().querySelector('generic-modal')?.textContent).toContain(
      'Escribí el motivo del rechazo.',
    );
  });

  it('closes the reason dialog when it is cancelled, without sending anything', () => {
    load([request('PENDING')]);
    clickAction('Rechazar');
    dialogButton('Cancelar').click();
    fixture.detectChanges();
    expect(root().querySelector('generic-textarea')).toBeNull();
    http.expectNone('/api/users/whitelist/requests/request-1');
  });

  it('sends a single review while one is already in flight', () => {
    load([request('PENDING')]);
    clickAction('Aprobar');
    clickAction('Aprobar');
    clickAction('Rechazar');
    http.expectOne('/api/users/whitelist/requests/request-1');
    expect(root().querySelector('generic-modal generic-textarea')).toBeNull();
  });

  it('lists the finished requests with their result and detail', () => {
    load([request('PENDING', 'request-2'), request('REJECTED')]);
    show('Finalizadas');
    const cells = Array.from(row().querySelectorAll('td')).map(cell => normalize(cell.textContent));
    // Email, the reason the person gave, then the result and its detail.
    expect(cells[1]).toBe('Designación de cátedra');
    expect(cells[2]).toBe('Rechazada');
    expect(cells[3]).toBe('No corresponde');
  });

  it('filters the requests with the field of the page', () => {
    load([request('PENDING'), request('PENDING', 'request-2')]);
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    fixture.debugElement
      .query(By.css('generic-search-field'))
      .triggerEventHandler('valueChange', 'request-2');
    fixture.detectChanges();
    // The requests narrow at once, on the client; only the enabled list waits for the backend.
    expect(root().querySelectorAll('tbody tr').length).toBe(1);
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);
    http
      .expectOne(item => item.url === API.whitelist && item.params.get('email') === 'request-2')
      .flush(pageResponse(0, 0));
    fixture.detectChanges();
    expect(root().querySelectorAll('tbody tr').length).toBe(1);
    expect(row('request-2')).toBeTruthy();
  });

  for (const [status, label] of [
    ['APPROVED', 'Aprobada'],
    ['REJECTED', 'Rechazada'],
  ] as const) {
    it(`preserves ${status} rendering without resolution actions`, () => {
      load([request(status)]);
      show('Finalizadas');
      expect(row().querySelector('generic-badge')?.textContent?.trim()).toBe(label);
      expect(row().querySelector('generic-button')).toBeNull();
      expect(row().querySelector('generic-textarea')).toBeNull();
    });
  }

  const callout = (): string => normalize(root().querySelector('generic-callout')?.textContent);

  it('offers a retry when the requests cannot be loaded, without claiming the service is off', () => {
    http.expectOne(isPendingRequestQueue).flush(null, {
      status: 500,
      statusText: 'Server Error',
    });
    http.expectOne(isRequestQueue).flush(requestQueuePage([]));
    fixture.detectChanges();
    show('Pendientes');
    expect(callout()).toContain('No pudimos cargar las solicitudes.');
    expect(callout()).toContain('Revisá tu conexión y volvé a intentar en unos segundos.');
    expect(callout()).not.toContain('servicio');
    Array.from(root().querySelectorAll<HTMLButtonElement>('button'))
      .find(item => item.textContent?.trim() === 'Reintentar')!
      .click();
    http.expectOne(isPendingRequestQueue).flush(requestQueuePage([request('PENDING')]));
    fixture.detectChanges();
    expect(root().querySelector('generic-callout')).toBeNull();
    expect(row().textContent).toContain('usuario30@example.com');
  });

  it('says the service is unavailable only when the backend answers so', () => {
    // The retry waits on an RxJS timer, which schedules with setInterval.
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval'] });
    const unavailable = {
      type: 'https://tpi.utn.edu.ar/errors/service-unavailable',
      title: 'Service unavailable',
      status: 503,
      detail: 'users-service 10.0.0.12 is down',
    };
    const headers = { 'Retry-After': '0' };
    http.expectOne(isPendingRequestQueue).flush(requestQueuePage([]));
    http
      .expectOne(isRequestQueue)
      .flush(unavailable, { status: 503, statusText: 'Service Unavailable', headers });
    // The interceptor retries a 503 once, after the Retry-After delay, before giving up.
    vi.advanceTimersByTime(1);
    http
      .expectOne(isRequestQueue)
      .flush(unavailable, { status: 503, statusText: 'Service Unavailable', headers });
    fixture.detectChanges();
    show('Finalizadas');
    expect(callout()).toContain('No pudimos cargar las solicitudes.');
    expect(callout()).toContain(
      'El servicio no está disponible en este momento. Probá de nuevo en unos minutos.',
    );
    expect(callout()).not.toContain('10.0.0.12');
  });

  for (const returnedStatus of ['EXPIRED', 'PENDING'] as const) {
    it(`handles a stale expired-review error even when reload returns ${returnedStatus}`, () => {
      load([request('PENDING')]);
      clickAction('Aprobar');
      const patch = http.expectOne('/api/users/whitelist/requests/request-1');
      patch.flush(
        {
          type: 'https://tpi.utn.frc/errors/whitelist-request-expired',
          title: 'Whitelist request expired',
          status: 400,
          detail: 'This text may change without changing client behavior.',
          instance: '/api/users/whitelist/requests/request-1',
        },
        { status: 400, statusText: 'Bad Request' },
      );
      expect(toast.error).toHaveBeenCalledTimes(1);
      expect(toast.error).toHaveBeenCalledWith(
        'La solicitud venció y ya no puede aprobarse ni rechazarse.',
      );
      load([request(returnedStatus), request('PENDING', 'request-2')]);
      expect(root().querySelectorAll('tbody tr').length).toBe(1);
      show('Finalizadas');
      expectExpiredRow();
      show('Pendientes');
      clickAction('Aprobar', 'request-2');
      http.expectOne('/api/users/whitelist/requests/request-2').flush(
        {
          type: 'https://tpi.utn.frc/errors/validation',
          status: 400,
          detail: 'Other validation',
        },
        { status: 400, statusText: 'Bad Request' },
      );
    });
  }
});

describe('WhitelistAdminPageComponent in English', () => {
  it('shows the pending requests, their status and the dates in English', async () => {
    await TestBed.configureTestingModule({
      imports: [WhitelistAdminPageComponent],
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideEnglishI18n(),
        { provide: AuthService, useValue: {} },
        { provide: ToastService, useValue: { success: vi.fn(), error: vi.fn(), info: vi.fn() } },
      ],
    }).compileComponents();
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(WhitelistAdminPageComponent);
    flushRequestQueues(http, [
      {
        id: 'request-1',
        email: 'requested@example.com',
        status: 'PENDING',
        reason: 'Course invitation',
        createdAt: '2026-09-30T15:45:00Z',
      },
      { id: 'request-2', email: 'done@example.com', status: 'APPROVED' },
    ]);
    http.expectOne(`${API.whitelist}?page=0&size=${PAGE_SIZE}`).flush(pageResponse(0, 0));
    fixture.detectChanges();
    const text = normalize((fixture.nativeElement as HTMLElement).textContent);

    expect(text).toContain('Pending');
    expect(text).toContain('When approved, the email is enabled as Professor');
    expect(text).toContain('Approve');
    expect(text).not.toContain('Aprobar');
    expect(text).not.toContain('Pendiente');
  });

  it('words the pager of the request tables in English', async () => {
    await TestBed.configureTestingModule({
      imports: [WhitelistAdminPageComponent],
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideEnglishI18n(),
        { provide: AuthService, useValue: {} },
        { provide: ToastService, useValue: { success: vi.fn(), error: vi.fn(), info: vi.fn() } },
      ],
    }).compileComponents();
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(WhitelistAdminPageComponent);
    const pendingItems = Array.from({ length: 10 }, (_, index) => ({
      id: `request-${index}`,
      email: `requested-${index}@example.com`,
      status: 'PENDING' as const,
    }));
    http.expectOne(isPendingRequestQueue).flush(requestQueuePage(pendingItems, 0, PAGE_SIZE, 11));
    http.expectOne(isRequestQueue).flush(requestQueuePage([]));
    http.expectOne(`${API.whitelist}?page=0&size=${PAGE_SIZE}`).flush(pageResponse(0, 0));
    fixture.detectChanges();
    const text = normalize((fixture.nativeElement as HTMLElement).textContent);

    expect(text).toContain('Showing 1–10 of 11 requests');
    expect(text).not.toContain('Mostrando');
  });

  it('paginates pending requests on the server using status=PENDING', async () => {
    // GIVEN
    await TestBed.configureTestingModule({
      imports: [WhitelistAdminPageComponent],
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        { provide: AuthService, useValue: {} },
        { provide: ToastService, useValue: { success: vi.fn(), error: vi.fn(), info: vi.fn() } },
      ],
    }).compileComponents();
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(WhitelistAdminPageComponent);
    const page0Items = Array.from({ length: 10 }, (_, index) => ({
      id: `pending-${index}`,
      email: `pending-${index}@example.com`,
      status: 'PENDING' as const,
    }));
    const page1Items = [
      {
        id: 'pending-10',
        email: 'pending-10@example.com',
        status: 'PENDING' as const,
      },
    ];

    // WHEN
    const req0 = http.expectOne(isPendingRequestQueue);
    expect(req0.request.params.get('page')).toBe('0');
    expect(req0.request.params.get('size')).toBe(String(PAGE_SIZE));
    req0.flush(requestQueuePage(page0Items, 0, PAGE_SIZE, 11));
    http.expectOne(isRequestQueue).flush(requestQueuePage([]));
    http.expectOne(`${API.whitelist}?page=0&size=${PAGE_SIZE}`).flush(pageResponse(0, 0));
    fixture.detectChanges();

    const nextBtn = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
    ).find(item => item.getAttribute('aria-label') === 'Página siguiente');
    expect(nextBtn).toBeDefined();
    nextBtn!.click();
    fixture.detectChanges();

    const req1 = http.expectOne(isPendingRequestQueue);
    expect(req1.request.params.get('page')).toBe('1');
    expect(req1.request.params.get('size')).toBe(String(PAGE_SIZE));
    req1.flush(requestQueuePage(page1Items, 1, PAGE_SIZE, 11));
    fixture.detectChanges();

    // THEN
    const text = normalize((fixture.nativeElement as HTMLElement).textContent);
    expect(text).toContain('pending-10@example.com');
    expect(text).not.toContain('pending-0@example.com');
    http.verify();
  });

  it('paginates resolved requests on the server using status=APPROVED,REJECTED,EXPIRED', async () => {
    // GIVEN
    await TestBed.configureTestingModule({
      imports: [WhitelistAdminPageComponent],
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        { provide: AuthService, useValue: {} },
        { provide: ToastService, useValue: { success: vi.fn(), error: vi.fn(), info: vi.fn() } },
      ],
    }).compileComponents();
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(WhitelistAdminPageComponent);
    const page0Items = Array.from({ length: 10 }, (_, index) => ({
      id: `done-${index}`,
      email: `done-${index}@example.com`,
      status: 'APPROVED' as const,
    }));
    const page1Items = [
      {
        id: 'done-10',
        email: 'done-10@example.com',
        status: 'REJECTED' as const,
        rejectionReason: 'Not staff',
      },
    ];

    // WHEN
    http.expectOne(isPendingRequestQueue).flush(requestQueuePage([]));
    const req0 = http.expectOne(isRequestQueue);
    expect(req0.request.params.get('page')).toBe('0');
    expect(req0.request.params.get('size')).toBe(String(PAGE_SIZE));
    req0.flush(requestQueuePage(page0Items, 0, PAGE_SIZE, 11));
    http.expectOne(`${API.whitelist}?page=0&size=${PAGE_SIZE}`).flush(pageResponse(0, 0));
    fixture.detectChanges();

    const doneTab = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        '.toolbar generic-filter-chips:first-of-type button',
      ),
    ).find(item => item.textContent?.trim().startsWith('Finalizadas'));
    expect(doneTab).toBeDefined();
    doneTab!.click();
    fixture.detectChanges();

    const nextBtn = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
    ).find(item => item.getAttribute('aria-label') === 'Página siguiente');
    expect(nextBtn).toBeDefined();
    nextBtn!.click();
    fixture.detectChanges();

    const req1 = http.expectOne(isRequestQueue);
    expect(req1.request.params.get('page')).toBe('1');
    expect(req1.request.params.get('size')).toBe(String(PAGE_SIZE));
    req1.flush(requestQueuePage(page1Items, 1, PAGE_SIZE, 11));
    fixture.detectChanges();

    // THEN
    const text = normalize((fixture.nativeElement as HTMLElement).textContent);
    expect(text).toContain('done-10@example.com');
    expect(text).not.toContain('done-0@example.com');
    http.verify();
  });
});
