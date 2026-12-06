import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of } from 'rxjs';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { ActiveSession } from '../../data-access/active-sessions.models';
import { ActiveSessionsService } from '../../data-access/active-sessions.service';
import { ActiveSessionsPageComponent, PROFILE_RETURN_URL } from './active-sessions-page.component';

const sessions: ActiveSession[] = [
  {
    id: 'sid-current',
    device: 'Windows',
    browser: 'Chrome',
    ipAddress: '192.0.2.10',
    country: 'AR',
    city: 'Rosario',
    startedAt: '2026-10-06T12:00:00Z',
    lastUsedAt: '2026-10-06T12:30:00Z',
    current: true,
  },
  {
    id: 'sid-phone',
    device: 'Android',
    browser: 'Chrome',
    ipAddress: '192.0.2.20',
    country: 'AR',
    city: 'Córdoba',
    startedAt: '2026-10-06T11:00:00Z',
    lastUsedAt: '2026-10-06T12:15:00Z',
    current: false,
  },
];

describe('ActiveSessionsPageComponent', () => {
  let fixture: ComponentFixture<ActiveSessionsPageComponent>;
  let host: HTMLElement;
  let closeSession: ReturnType<typeof vi.fn>;
  let closeOtherSessions: ReturnType<typeof vi.fn>;
  let reload: ReturnType<typeof vi.fn>;
  let isLoading: ReturnType<typeof signal<boolean>>;
  let hasValue: ReturnType<typeof signal<boolean>>;
  let resourceError: ReturnType<typeof signal<unknown>>;
  let resourceValue: ReturnType<typeof signal<ActiveSession[]>>;

  beforeEach(() => {
    closeSession = vi.fn((): Observable<void> => of(undefined));
    closeOtherSessions = vi.fn((): Observable<void> => of(undefined));
    reload = vi.fn();
    isLoading = signal(false);
    hasValue = signal(true);
    resourceError = signal<unknown>(null);
    resourceValue = signal(sessions);

    TestBed.configureTestingModule({
      imports: [ActiveSessionsPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: ActiveSessionsService,
          useValue: {
            activeSessionsResource: (): object => ({
              value: (): ActiveSession[] => {
                if (!hasValue()) throw new Error('Resource value is unavailable');
                return resourceValue();
              },
              isLoading,
              hasValue,
              error: resourceError,
              reload,
            }),
            closeSession,
            closeOtherSessions,
          },
        },
        {
          provide: ToastService,
          useValue: { success: vi.fn(), error: vi.fn() },
        },
      ],
    });

    fixture = TestBed.createComponent(ActiveSessionsPageComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  /** The ⋮ button of a remote session's row; the kit names it after the device. */
  function rowMenuButton(device: string): HTMLButtonElement | undefined {
    return Array.from(host.querySelectorAll<HTMLButtonElement>('generic-table button')).find(
      button => button.getAttribute('aria-label')?.includes(device),
    );
  }

  /** Opens the row menu of a device and clicks its Close entry. */
  function closeFromMenu(device: string): void {
    rowMenuButton(device)?.click();
    fixture.detectChanges();
    Array.from(document.body.querySelectorAll<HTMLElement>('[role="menuitem"]'))
      .find(item => item.textContent?.trim() === 'Cerrar')
      ?.click();
    fixture.detectChanges();
  }

  it('identifies the current session and gives remote sessions an accessible actions menu', () => {
    expect(host.textContent).toContain('Sesión actual');
    expect(rowMenuButton('Android · Chrome')).toBeDefined();
    expect(rowMenuButton('Windows · Chrome')).toBeUndefined();
  });

  it('names the search above the table from the dictionary', () => {
    const search = host.querySelector<HTMLInputElement>('generic-search-field input');

    expect(search?.placeholder).toBe('Buscar sesión');
    expect(search?.getAttribute('aria-label')).toBe('Buscar sesión');
  });

  it('filters the table with the search above it', () => {
    const search = host.querySelector<HTMLInputElement>('generic-search-field input');
    search!.value = 'no-such-device';
    search!.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    expect(rowMenuButton('Android · Chrome')).toBeUndefined();
  });

  it('pins the current session above a table of the others, most recently used first', () => {
    resourceValue.set([
      ...sessions,
      {
        ...sessions[1],
        id: 'sid-old',
        device: 'Linux',
        browser: 'Firefox',
        lastUsedAt: '2026-10-01T09:00:00Z',
      },
      {
        ...sessions[1],
        id: 'sid-new',
        device: 'macOS',
        browser: 'Safari',
        lastUsedAt: '2026-10-06T12:20:00Z',
      },
    ]);
    fixture.detectChanges();

    expect(host.querySelector('.current-card')?.textContent).toContain('Windows · Chrome');
    const rows = Array.from(host.querySelectorAll('generic-table tbody tr'));
    expect(rows.map(row => row.querySelector('td')?.textContent?.trim())).toEqual([
      'macOS · Safari',
      'Android · Chrome',
      'Linux · Firefox',
    ]);
  });

  it('pages the other sessions 10 at a time', () => {
    resourceValue.set([
      sessions[0],
      ...Array.from({ length: 25 }, (_, i) => ({ ...sessions[1], id: `sid-${i}` })),
    ]);
    fixture.detectChanges();

    expect(host.querySelectorAll('generic-table tbody tr')).toHaveLength(10);
  });

  it('does not show IP addresses', () => {
    expect(host.textContent).not.toContain('192.0.2');
  });

  it('keeps the current sessions visible while reloading', () => {
    isLoading.set(true);
    fixture.detectChanges();

    expect(host.textContent).toContain('Android · Chrome');
    expect(host.querySelector('.loading')).toBeNull();
  });

  it('shows skeletons, not a spinner, on the first load, and says it is loading', () => {
    hasValue.set(false);
    isLoading.set(true);
    fixture.detectChanges();

    const region = host.querySelector('.loading');
    expect(region?.getAttribute('aria-busy')).toBe('true');
    expect(region?.querySelector('[role="status"]')?.textContent).toContain(
      'Cargando sesiones activas',
    );
    expect(region?.querySelectorAll('generic-skeleton').length).toBeGreaterThan(1);
    expect(host.querySelector('generic-spinner')).toBeNull();
    expect(host.querySelector('generic-table')).toBeNull();
  });

  it('offers Close from the row menu as a danger entry, and keeps the main danger action', () => {
    rowMenuButton('Android · Chrome')?.click();
    fixture.detectChanges();
    const closeEntry = Array.from(
      document.body.querySelectorAll<HTMLElement>('[role="menuitem"]'),
    ).find(item => item.textContent?.trim() === 'Cerrar');
    const closeAll = Array.from(host.querySelectorAll<HTMLButtonElement>('button')).find(button =>
      button.textContent?.includes('Cerrar todas las demás'),
    );

    expect(closeEntry).toBeDefined();
    expect(closeAll?.classList.contains('tpi-btn-danger')).toBe(true);
  });

  it('shows no data for epoch dates', () => {
    const component = fixture.componentInstance as unknown as {
      formatDateTime(value: string): string;
    };

    expect(component.formatDateTime('1970-01-01T00:00:00Z')).toBe('Sin datos');
  });

  it('shows the retry state without reading a missing resource value', () => {
    hasValue.set(false);
    resourceError.set(new Error('Request failed'));

    expect(() => fixture.detectChanges()).not.toThrow();
    expect(host.querySelector('generic-callout')).not.toBeNull();
    expect(host.textContent).toContain('Reintentar');
  });

  it('links back to the security tab of the profile inside the app', () => {
    const backLink = host.querySelector<HTMLAnchorElement>('.page-header a');

    expect(backLink?.getAttribute('href')).toBe(PROFILE_RETURN_URL);
  });

  it('confirms one remote session and restores focus to the page heading', async () => {
    closeFromMenu('Android · Chrome');

    const dialog = host.querySelector('[role="alertdialog"]');
    expect(dialog?.textContent).toContain('Android · Chrome');
    Array.from(dialog?.querySelectorAll('button') ?? [])
      .find(button => button.textContent?.trim() === 'Confirmar')
      ?.click();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(closeSession).toHaveBeenCalledWith('sid-phone');
    expect(reload).toHaveBeenCalledTimes(1);
    expect(document.activeElement).toBe(host.querySelector('generic-title'));
  });

  it('confirms and closes all other sessions', () => {
    const closeAllButton = Array.from(host.querySelectorAll<HTMLButtonElement>('button')).find(
      button => button.textContent?.includes('Cerrar todas las demás'),
    );
    closeAllButton?.click();
    fixture.detectChanges();

    const dialog = host.querySelector('[role="alertdialog"]');
    Array.from(dialog?.querySelectorAll('button') ?? [])
      .find(button => button.textContent?.trim() === 'Confirmar')
      ?.click();
    fixture.detectChanges();

    expect(closeOtherSessions).toHaveBeenCalledTimes(1);
  });
});
