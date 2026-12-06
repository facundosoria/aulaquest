import { HttpErrorResponse, HttpResourceRef, provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { I18nPort } from '../../../../../../core/i18n';
import { provideSwitchableI18n } from '../../../../../../core/i18n/i18n-testing';
import { SKIP_ERROR_TOAST } from '../../../../../../core/interceptors/auth.interceptor';
import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';

import { ParameterHistoryEntry } from '../../data-access/parameter-history.model';
import { ParameterHistoryService } from '../../data-access/parameter-history.service';
import { AdminUser } from '../../../../data-access/admin-users.model';
import { ParameterHistoryPageComponent } from './parameter-history-page.component';
import { GlobalParameter } from '../../../01-parameters-catalog/data-access/global-parameter.model';
import { ParametersService } from '../../../01-parameters-catalog/data-access/parameters.service';
import { tooltipOf } from '../../../../../../testing/tooltip.testing';

interface FakeResource<T> {
  value: () => T | undefined;
  isLoading: () => boolean;
  error: () => unknown;
  reload: () => boolean;
  reloadCalls: number;
  hasValue?: () => boolean;
}

/** users-service lookup of one account; the history never reads the whole directory. */
const PROFILE_URL = '/api/users/profile/';
const USERS_URL = '/api/users';

const entry: ParameterHistoryEntry = {
  version: 2,
  value: 12,
  previousValue: 10,
  reason: 'Ajuste por calibración',
  changedBy: 'usr-admin-1',
  changedAt: '2026-09-26T10:00:00Z',
};

describe('ParameterHistoryPageComponent', () => {
  let fixture: ComponentFixture<ParameterHistoryPageComponent>;
  let resource: FakeResource<ParameterHistoryEntry[]>;
  let http: HttpTestingController;
  /** Every author lookup the page sent, in order. */
  let lookups: TestRequest[];
  let capturedKey: (() => string) | undefined;

  async function createFixture(state: {
    value?: ParameterHistoryEntry[];
    isLoading?: boolean;
    error?: unknown;
    users?: AdminUser[];
    /** Leaves the author lookups unanswered. */
    usersLoading?: boolean;
    /** Makes every author lookup fail. */
    usersError?: boolean;
    /** The catalog the page names the parameter from; omitted, it has not answered. */
    catalog?: Pick<GlobalParameter, 'key' | 'name'>[];
    /** Key of the route; `PAR-13` by default. */
    key?: string;
  }): Promise<void> {
    resource = {
      value: (): ParameterHistoryEntry[] | undefined => state.value,
      isLoading: (): boolean => state.isLoading ?? false,
      error: (): unknown => state.error,
      reload: (): boolean => {
        resource.reloadCalls++;
        return true;
      },
      reloadCalls: 0,
      hasValue: (): boolean => state.value !== undefined,
    };
    await TestBed.configureTestingModule({
      imports: [ParameterHistoryPageComponent],
      providers: [
        {
          provide: ParameterHistoryService,
          useValue: {
            historyResource: (
              key: () => string,
            ): HttpResourceRef<ParameterHistoryEntry[] | undefined> => {
              capturedKey = key;
              return resource as unknown as HttpResourceRef<ParameterHistoryEntry[] | undefined>;
            },
          },
        },
        {
          provide: ParametersService,
          useValue: {
            parametersResource: (): {
              hasValue: () => boolean;
              value: () => GlobalParameter[] | undefined;
            } => ({
              hasValue: (): boolean => state.catalog !== undefined,
              value: (): GlobalParameter[] | undefined =>
                state.catalog as GlobalParameter[] | undefined,
            }),
          },
        },
        provideSwitchableI18n(),
        provideSystemSettingsTesting(),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    lookups = [];
    fixture = TestBed.createComponent(ParameterHistoryPageComponent);
    fixture.componentRef.setInput('key', state.key ?? 'PAR-13');
    fixture.detectChanges();
    if (!state.usersLoading) {
      answerLookups(state.usersError ? 500 : (state.users ?? []));
    }
  }

  /**
   * Answers every author lookup that is open: with the account of that id, with a 404 when
   * `users` does not have it, or with the given error status for all of them.
   */
  function answerLookups(users: AdminUser[] | number): void {
    let open = http.match(request => request.url.startsWith(PROFILE_URL));
    while (open.length > 0) {
      for (const request of open) {
        lookups.push(request);
        const user =
          typeof users === 'number'
            ? undefined
            : users.find(candidate => request.request.url === PROFILE_URL + candidate.id);
        if (user) {
          request.flush(user);
        } else {
          const status = typeof users === 'number' ? users : 404;
          request.flush({ message: 'x' }, { status, statusText: 'x' });
        }
      }
      open = http.match(request => request.url.startsWith(PROFILE_URL));
    }
    fixture.detectChanges();
  }

  const lookedUpUrls = (): string[] => lookups.map(request => request.request.url);

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function authorName(): HTMLElement | null {
    return element().querySelector<HTMLElement>('.version-actor strong');
  }

  it('should query the history of the key from the route and follow its changes', async () => {
    await createFixture({ value: [entry] });
    expect(capturedKey?.()).toBe('PAR-13');

    fixture.componentRef.setInput('key', 'PAR-01');

    expect(capturedKey?.()).toBe('PAR-01');
  });

  it('should render the history entries', async () => {
    await createFixture({ value: [entry] });

    expect(element().textContent).toContain('Ajuste por calibración');
    expect(element().textContent).toContain('PAR-13');
  });

  it('should show the previous and the new value with the unit of the parameter', async () => {
    await createFixture({ value: [entry] });

    expect(element().querySelector('.change .before')?.textContent?.trim()).toBe('10 intentos');
    expect(element().querySelector('.change .after')?.textContent?.trim()).toBe('12 intentos');
  });

  it('should show object values as labelled values instead of JSON', async () => {
    await createFixture({
      value: [
        {
          ...entry,
          value: { easy: 100, hard: 500, medium: 250 },
          previousValue: { easy: 80, hard: 400, medium: 200 },
        },
      ],
    });
    fixture.componentRef.setInput('key', 'PAR-01');
    fixture.detectChanges();

    const labels = Array.from(element().querySelectorAll('.change-label'), node =>
      node.textContent?.trim(),
    );
    expect(labels).toEqual(['Fácil', 'Medio', 'Difícil']);
    expect(element().querySelector('.changes')?.textContent).not.toContain('{');
    expect(element().querySelector('pre')).toBeNull();
  });

  it('should show only the initial value for the first version', async () => {
    await createFixture({ value: [{ ...entry, version: 1, previousValue: null }] });

    expect(element().querySelector('.before')).toBeNull();
    expect(element().querySelectorAll('.after').length).toBe(1);
  });

  it('should mark the first version as the initial value also when its value is a list', async () => {
    // GIVEN a parameter whose value is a list (like PAR-26), which the list cannot compare
    await createFixture({
      value: [
        {
          ...entry,
          version: 2,
          value: ['frc.utn.edu.ar', 'utn.edu.ar'],
          previousValue: ['frc.utn.edu.ar'],
        },
        { ...entry, version: 1, value: ['frc.utn.edu.ar'], previousValue: null },
      ],
    });

    // WHEN
    const items = Array.from(element().querySelectorAll('ol.version-list > li'));

    // THEN only the first version is the initial value, as the help says
    expect(items[1].textContent).toContain('Valor inicial');
    expect(items[0].textContent).not.toContain('Valor inicial');
  });

  it('should explain a missing parameter without the backend message, and reload on retry (ERR-078)', async () => {
    await createFixture({
      error: new HttpErrorResponse({
        status: 404,
        error: {
          code: 'BACKOFFICE_PARAMETER_NOT_FOUND',
          params: {},
          message: 'Parameter not found',
        },
      }),
    });

    expect(element().textContent).toContain('No se pudo cargar el historial');
    expect(element().textContent).toContain('El parámetro ya no existe.');
    expect(element().textContent).not.toContain('Parameter not found');
    element().querySelector<HTMLElement>('generic-callout generic-button')?.click();

    expect(resource.reloadCalls).toBe(1);
  });

  it('should explain an empty history with an empty state, not an info callout', async () => {
    await createFixture({ value: [] });

    const empty = element().querySelector('generic-empty-state');

    expect(empty?.textContent).toContain('Sin historial');
    expect(empty?.textContent).toContain('No se registran cambios históricos adicionales');
    expect(element().querySelector('generic-callout')).toBeNull();
  });

  it('should have no back link: the breadcrumb goes up to the catalog', async () => {
    await createFixture({ value: [] });

    expect(element().querySelector('generic-back-link')).toBeNull();
  });

  it('should list the newest version first and mark it as the one in force', async () => {
    await createFixture({ value: [{ ...entry, version: 1, previousValue: null }, entry] });

    const items = Array.from(element().querySelectorAll('ol.version-list > li'));

    expect(items.length).toBe(2);
    expect(items[0].textContent).toContain('v2');
    expect(items[0].textContent).toContain('Vigente');
    expect(items[1].textContent).toContain('v1');
    expect(items[1].textContent).toContain('Valor inicial');
    expect(items[1].textContent).not.toContain('Vigente');
  });

  it('should render "Sin motivo" when a history entry has an empty reason', async () => {
    await createFixture({ value: [{ ...entry, reason: '' }] });

    const reasonEl = element().querySelector('.version-reason');
    expect(reasonEl?.textContent?.trim()).toBe('Sin motivo');
    expect(reasonEl?.classList.contains('is-empty')).toBe(true);
  });

  it('should render "Sin motivo" safely when reason is null, undefined, or only spaces', async () => {
    await createFixture({
      value: [
        { ...entry, version: 3, reason: null as unknown as string },
        { ...entry, version: 2, reason: undefined as unknown as string },
        { ...entry, version: 1, reason: '   ' },
      ],
    });

    const reasons = element().querySelectorAll('.version-reason');
    expect(reasons.length).toBe(3);
    for (const el of Array.from(reasons)) {
      expect(el.textContent?.trim()).toBe('Sin motivo');
      expect(el.classList.contains('is-empty')).toBe(true);
    }
  });

  it('should show only the options that changed and name the ones that did not', async () => {
    await createFixture({
      value: [
        {
          ...entry,
          value: { easy: 100, hard: 500, medium: 250 },
          previousValue: { easy: 80, hard: 500, medium: 250 },
        },
      ],
    });
    fixture.componentRef.setInput('key', 'PAR-01');
    fixture.detectChanges();

    expect(element().querySelectorAll('.change').length).toBe(1);
    expect(element().querySelector('.unchanged')?.textContent).toContain('Medio, Difícil');
  });

  it('should call a parameter of a micro by its catalog name, never by its technical key', async () => {
    // GIVEN: the route of a dynamic parameter, which the catalog names
    await createFixture({
      key: 't08.coin_grants.max_amount',
      value: [],
      catalog: [{ key: 't08.coin_grants.max_amount', name: 'Tope de monedas por ajuste' }],
    });

    // THEN: the title and the empty state use the name; a dynamic key is not a code, so no badge
    const title = element().querySelector('generic-title [role="heading"]');
    expect(title?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
      'Historial de «Tope de monedas por ajuste»',
    );
    expect(title?.querySelector('generic-badge')).toBeNull();
    expect(element().querySelector('generic-empty-state')?.textContent).toContain(
      '«Tope de monedas por ajuste»',
    );
    expect(element().textContent).not.toContain('t08.coin_grants.max_amount');
  });

  it('should keep the code beside the catalog name of a PAR- parameter', async () => {
    await createFixture({
      value: [entry],
      catalog: [{ key: 'PAR-13', name: 'Multiplicador de XP' }],
    });

    const title = element().querySelector('generic-title [role="heading"]');
    expect(title?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
      'PAR-13 Historial de «Multiplicador de XP»',
    );
  });

  it('should name the page with a visible level 1 heading and explain it beside it', async () => {
    // GIVEN / WHEN
    await createFixture({ value: [entry] });

    // THEN: the page owns the only h1 under the Backoffice tabs (AD-07)
    const title = element().querySelector('generic-title [role="heading"]');
    expect(title?.getAttribute('aria-level')).toBe('1');
    expect(title?.textContent?.replace(/\s+/g, ' ').trim()).toBe('PAR-13 Historial de «PAR-13»');
    expect(element().querySelectorAll('[aria-level="1"]').length).toBe(1);

    // AND the help replaces the line that described the screen
    const triggers = Array.from(
      element().querySelectorAll<HTMLButtonElement>(
        '.title-row app-help-hint button[aria-haspopup]',
      ),
    );
    expect(triggers.map(button => button.getAttribute('aria-label'))).toEqual([
      'Ayuda: Historial de versiones',
    ]);
    expect(triggers[0].closest('h1, h2, h3, [role="heading"]')).toBeNull();
    expect(element().textContent).not.toContain('el historial no se puede editar');
  });

  it('should follow a language change in the title and in the words of each version', async () => {
    // GIVEN the version in force with no reason and the first version
    await createFixture({
      value: [
        { ...entry, reason: '' },
        { ...entry, version: 1, previousValue: null },
      ],
    });

    // WHEN
    await TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();

    // THEN the words the help quotes are the ones on screen
    const text = element().textContent?.replace(/\s+/g, ' ') ?? '';
    expect(text).toContain('PAR-13 History');
    expect(text).toContain('Current');
    expect(text).toContain('Initial value');
    expect(text).toContain('Loaded by');
    expect(text).toContain('No reason');
    expect(text).not.toContain('Vigente');
  });

  it('should render the author full name and email when users-service knows the account', async () => {
    await createFixture({
      value: [entry],
      users: [
        {
          id: 'usr-admin-1',
          firstNames: 'Luciano',
          lastNames: 'Paz',
          email: 'lpaz@example.com',
          role: 'ADMIN',
          accountStatus: 'ACTIVE',
        },
      ],
    });

    const meta = element().querySelector('.version-actor');
    expect(meta?.textContent).toContain('Luciano Paz');
    expect(meta?.textContent).toContain('(lpaz@example.com)');
    expect(authorName()?.textContent?.trim()).toBe('Luciano Paz');
  });

  describe('author tooltip', () => {
    const adminUser: AdminUser = {
      id: 'usr-admin-1',
      firstNames: 'Luciano',
      lastNames: 'Paz',
      email: 'lpaz@example.com',
      role: 'ADMIN',
      accountStatus: 'ACTIVE',
    };
    const systemEntry = { ...entry, changedBy: 'SYSTEM_SEED' };

    it('should never show the account id of a user, not even in a tooltip', async () => {
      await createFixture({ value: [entry], users: [adminUser] });
      const name = authorName();

      name?.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
      fixture.detectChanges();

      expect(element().querySelector('generic-tooltip')).toBeNull();
      expect(document.querySelector('[role="tooltip"]')).toBeNull();
      expect(name?.hasAttribute('tabindex')).toBe(false);
      expect(element().textContent).not.toContain('usr-admin-1');
    });

    it('should not rely on the native title attribute, which keyboard and touch cannot reach', async () => {
      await createFixture({ value: [systemEntry] });

      expect(authorName()?.hasAttribute('title')).toBe(false);
    });

    it('should keep the job hidden until the author is hovered or focused', async () => {
      await createFixture({ value: [systemEntry] });

      expect(document.querySelector('[role="tooltip"]')).toBeNull();
      expect(authorName()?.hasAttribute('aria-describedby')).toBe(false);
    });

    it('should show the job of a platform write when the author name receives keyboard focus', async () => {
      await createFixture({ value: [systemEntry] });
      const name = authorName();

      name?.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
      fixture.detectChanges();

      const tooltip = tooltipOf(name);
      expect(name?.getAttribute('tabindex')).toBe('0');
      expect(tooltip?.textContent?.trim()).toBe('SYSTEM_SEED');
      expect(name?.getAttribute('aria-describedby')).toBe(tooltip?.id);
    });

    it('should show the job of a platform write on mouse hover', async () => {
      await createFixture({ value: [systemEntry] });

      element()
        .querySelector('generic-tooltip')
        ?.dispatchEvent(new MouseEvent('mouseenter', { bubbles: false }));
      fixture.detectChanges();

      expect(tooltipOf(element().querySelector('generic-tooltip'))?.textContent?.trim()).toBe(
        'SYSTEM_SEED',
      );
    });

    it('should hide the job again when the focus leaves the author name', async () => {
      await createFixture({ value: [systemEntry] });
      const name = authorName();
      name?.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
      fixture.detectChanges();

      name?.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
      fixture.detectChanges();

      expect(document.querySelector('[role="tooltip"]')).toBeNull();
      expect(name?.hasAttribute('aria-describedby')).toBe(false);
    });

    it('should keep SYSTEM_SEED apart from SYSTEM in the tooltip', async () => {
      await createFixture({ value: [{ ...entry, changedBy: 'SYSTEM_SEED' }] });

      authorName()?.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
      fixture.detectChanges();

      expect(authorName()?.textContent?.trim()).toBe('Sistema');
      expect(tooltipOf(authorName())?.textContent?.trim()).toBe('SYSTEM_SEED');
    });
  });

  it('should resolve every author of the history once the lookups answer', async () => {
    await createFixture({
      value: [entry, { ...entry, version: 1, previousValue: null, changedBy: 'SYSTEM_SEED' }],
      users: [
        {
          id: 'usr-admin-1',
          firstNames: 'Luciano',
          lastNames: 'Paz',
          email: 'lpaz@example.com',
          role: 'ADMIN',
          accountStatus: 'ACTIVE',
        },
      ],
    });

    const names = Array.from(element().querySelectorAll('.version-actor strong'), node =>
      node.textContent?.trim(),
    );
    expect(names).toEqual(['Luciano Paz', 'Sistema']);
  });

  it('should name an author users-service does not know as an unnamed user, never by its id', async () => {
    await createFixture({
      value: [entry],
      users: [],
    });

    const meta = element().querySelector('.version-actor');
    expect(meta?.textContent).toContain('Usuario sin nombre');
    expect(element().textContent).not.toContain('usr-admin-1');
  });

  it('should show a loading label instead of the raw identifier while the author is looked up', async () => {
    await createFixture({ value: [entry], users: undefined, usersLoading: true });

    expect(element().querySelector('.version-actor')?.textContent).toContain('Cargando autor…');
    expect(element().querySelector('.version-actor')?.textContent).not.toContain('usr-admin-1');
  });

  it('should name the author as an unnamed user and show no error when the lookup fails', async () => {
    await createFixture({
      value: [entry],
      users: undefined,
      usersError: true,
    });

    expect(element().querySelector('.version-actor')?.textContent).toContain('Usuario sin nombre');
    expect(element().textContent).not.toContain('usr-admin-1');
    expect(element().querySelector('generic-callout')).toBeNull();
    expect(element().textContent).toContain('Ajuste por calibración');
  });

  describe('author lookups', () => {
    const luciano: AdminUser = {
      id: 'usr-admin-1',
      firstNames: 'Luciano',
      lastNames: 'Paz',
      email: 'lpaz@example.com',
      role: 'ADMIN',
      accountStatus: 'ACTIVE',
    };
    const mateo: AdminUser = { ...luciano, id: 'usr-admin-2', firstNames: 'Mateo', lastNames: 'C' };

    const authorNames = (): (string | undefined)[] =>
      Array.from(element().querySelectorAll('.version-actor strong'), node =>
        node.textContent?.trim(),
      );

    it('should ask users-service only for the authors of the history, never for the directory', async () => {
      await createFixture({
        value: [
          { ...entry, version: 2, changedBy: 'usr-admin-2' },
          { ...entry, version: 1, changedBy: 'usr-admin-1' },
        ],
        users: [luciano, mateo],
      });

      expect(lookedUpUrls().sort()).toEqual([
        `${PROFILE_URL}usr-admin-1`,
        `${PROFILE_URL}usr-admin-2`,
      ]);
      expect(lookups.every(request => request.request.method === 'GET')).toBe(true);
      http.expectNone(USERS_URL);
      expect(authorNames()).toEqual(['Mateo C', 'Luciano Paz']);
    });

    it('should ask once for an author who wrote several versions', async () => {
      await createFixture({
        value: [
          { ...entry, version: 3 },
          { ...entry, version: 2 },
          { ...entry, version: 1 },
        ],
        users: [luciano],
      });

      expect(lookedUpUrls()).toEqual([`${PROFILE_URL}usr-admin-1`]);
      expect(authorNames()).toEqual(['Luciano Paz', 'Luciano Paz', 'Luciano Paz']);
    });

    it('should not ask users-service for system actors', async () => {
      await createFixture({
        value: [
          { ...entry, version: 3, changedBy: 'SYSTEM_ALIGN' },
          { ...entry, version: 2, changedBy: 'SYSTEM_SEED' },
          { ...entry, version: 1, changedBy: 'SYSTEM' },
        ],
      });

      expect(lookedUpUrls()).toEqual([]);
      http.expectNone(() => true);
      expect(authorNames()).toEqual(['Sistema', 'Sistema', 'Sistema']);
    });

    it('should mark every lookup as optional so a failure raises no global toast', async () => {
      await createFixture({
        value: [entry, { ...entry, version: 1, changedBy: 'usr-admin-2' }],
        users: [luciano, mateo],
      });

      expect(lookups.length).toBe(2);
      expect(lookups.every(request => request.request.context.get(SKIP_ERROR_TOAST))).toBe(true);
    });

    it('should name an author whose lookup fails as an unnamed user and still name the others', async () => {
      await createFixture({
        value: [entry, { ...entry, version: 1, changedBy: 'usr-gone-9' }],
        users: [luciano],
      });

      expect(authorNames()).toEqual(['Luciano Paz', 'Usuario sin nombre']);
      expect(element().querySelector('generic-callout')).toBeNull();
    });

    it('should name each author as its own lookup answers, without waiting for the rest', async () => {
      await createFixture({
        value: [entry, { ...entry, version: 1, changedBy: 'usr-admin-2' }],
        usersLoading: true,
      });
      expect(authorNames()).toEqual(['Cargando autor…', 'Cargando autor…']);

      http.expectOne(`${PROFILE_URL}usr-admin-1`).flush(luciano);
      fixture.detectChanges();

      expect(authorNames()).toEqual(['Luciano Paz', 'Cargando autor…']);
      http.expectOne(`${PROFILE_URL}usr-admin-2`).flush({}, { status: 403, statusText: 'x' });
      fixture.detectChanges();
      expect(authorNames()).toEqual(['Luciano Paz', 'Usuario sin nombre']);
    });

    it('should name an author whose account comes back with its id in another letter case', async () => {
      await createFixture({ value: [entry], usersLoading: true });

      // users-service normalizes the id: the answer does not carry the one that was asked for.
      http.expectOne(`${PROFILE_URL}usr-admin-1`).flush({ ...luciano, id: 'USR-ADMIN-1' });
      fixture.detectChanges();

      expect(authorNames()).toEqual(['Luciano Paz']);
    });

    it('should ask again for the authors whose lookup failed when the history is reloaded', async () => {
      await createFixture({
        value: [entry, { ...entry, version: 1, changedBy: 'usr-admin-2' }],
        usersLoading: true,
      });
      http.expectOne(`${PROFILE_URL}usr-admin-1`).flush(luciano);
      http.expectOne(`${PROFILE_URL}usr-admin-2`).flush({}, { status: 503, statusText: 'x' });
      fixture.detectChanges();
      expect(authorNames()).toEqual(['Luciano Paz', 'Usuario sin nombre']);

      fixture.componentInstance.reload();
      fixture.detectChanges();

      // Only the failed author is asked for again; the resolved one keeps its name.
      expect(resource.reloadCalls).toBe(1);
      http.expectNone(`${PROFILE_URL}usr-admin-1`);
      expect(authorNames()).toEqual(['Luciano Paz', 'Cargando autor…']);
      http.expectOne(`${PROFILE_URL}usr-admin-2`).flush(mateo);
      fixture.detectChanges();
      expect(authorNames()).toEqual(['Luciano Paz', 'Mateo C']);
    });

    it('should not ask again for an author users-service does not know when the history is reloaded', async () => {
      await createFixture({ value: [entry], users: [] });
      expect(authorNames()).toEqual(['Usuario sin nombre']);

      fixture.componentInstance.reload();
      fixture.detectChanges();

      http.expectNone(request => request.url.startsWith(PROFILE_URL));
      expect(authorNames()).toEqual(['Usuario sin nombre']);
    });

    it('should encode an author identifier that is not a plain id', async () => {
      await createFixture({ value: [{ ...entry, changedBy: 'a/b c' }] });

      expect(lookedUpUrls()).toEqual([`${PROFILE_URL}a%2Fb%20c`]);
    });
  });

  it('should display Sistema when changedBy is SYSTEM or SYSTEM_SEED', async () => {
    await createFixture({
      value: [{ ...entry, changedBy: 'SYSTEM_SEED' }],
    });

    const meta = element().querySelector('.version-actor');
    expect(meta?.textContent).toContain('Sistema');
  });
});
