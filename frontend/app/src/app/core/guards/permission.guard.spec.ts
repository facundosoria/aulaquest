import { TestBed } from '@angular/core/testing';
import { PartialMatchRouteSnapshot, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { permissionGuard } from './permission.guard';
import { PermissionsService } from '../services/permissions.service';
import { I18nPort } from '../i18n';
import { ToastService } from '../services/toast.service';
import { TokenStoreService } from '../services/token-store.service';
import { UserCapabilitiesService } from '../services/user-capabilities.service';

/** La ruta de manuales de ayuda solo existe en la consola de plataforma (sin organización). */
const GUARDED_CAPABILITY = 'manageHelpManuals';
const GUARDED_SNAPSHOT = {} as PartialMatchRouteSnapshot;

describe('permissionGuard para manageHelpManuals', () => {
  beforeEach(() => TestBed.resetTestingModule());

  function setup(authenticated: boolean, can: boolean, organizationId: string | null = null): void {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: TokenStoreService,
          useValue: {
            isAuthenticated: (): boolean => authenticated,
            organizationId: (): typeof organizationId => organizationId,
          },
        },
        {
          provide: UserCapabilitiesService,
          useValue: { state: (): string => 'ready', has: (): boolean => can },
        },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean =>
              // Una capacidad de plataforma solo se concede fuera de una organización.
              capability === GUARDED_CAPABILITY ? can && organizationId === null : false,
          },
        },
      ],
    });
  }

  it('habilita la ruta cuando la sesión tiene los permisos de plataforma de ayuda', () => {
    setup(true, true);
    const result = TestBed.runInInjectionContext(() =>
      permissionGuard(GUARDED_CAPABILITY, '/platform/access-denied')({}, [], GUARDED_SNAPSHOT),
    );
    expect(result).toBe(true);
  });

  it('redirige a access-denied cuando la sesión no los tiene', () => {
    setup(true, false);
    const result = TestBed.runInInjectionContext(() =>
      permissionGuard(GUARDED_CAPABILITY, '/platform/access-denied')({}, [], GUARDED_SNAPSHOT),
    );
    expect((result as { toString: () => string }).toString()).toBe('/platform/access-denied');
  });

  it('no rechaza al visitante anónimo: esa decisión le corresponde a authGuard', () => {
    setup(false, true);
    const result = TestBed.runInInjectionContext(() =>
      permissionGuard(GUARDED_CAPABILITY, '/platform/access-denied')({}, [], GUARDED_SNAPSHOT),
    );
    expect(result).toBe(true);
  });

  it('no abre la ruta a una sesión de organización (fail closed de las capacidades de plataforma)', () => {
    setup(true, true, 'org-1');
    const result = TestBed.runInInjectionContext(() =>
      permissionGuard(GUARDED_CAPABILITY, '/platform/access-denied')({}, [], GUARDED_SNAPSHOT),
    );
    expect((result as { toString: () => string }).toString()).toBe('/platform/access-denied');
  });
});

describe('permissionGuard: aviso al rechazar', () => {
  beforeEach(() => TestBed.resetTestingModule());

  function setupDenied(): { info: ReturnType<typeof vi.fn> } {
    const info = vi.fn();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: TokenStoreService,
          useValue: { isAuthenticated: (): boolean => true, organizationId: (): string => 'org-1' },
        },
        {
          provide: UserCapabilitiesService,
          useValue: { state: (): string => 'ready', has: (): boolean => false },
        },
        { provide: PermissionsService, useValue: { can: (): boolean => false } },
        { provide: ToastService, useValue: { info } },
        {
          provide: I18nPort,
          useValue: { has: (): boolean => true, t: (key: string): string => key },
        },
      ],
    });
    return { info };
  }

  it('avisa que no hay acceso cuando manda a la pantalla de inicio', () => {
    const { info } = setupDenied();
    TestBed.runInInjectionContext(() =>
      permissionGuard('authorChallenges')({}, [], GUARDED_SNAPSHOT),
    );
    expect(info).toHaveBeenCalledWith('guards.noAccessToScreen');
  });

  it('avisa una sola vez por ráfaga y de nuevo pasado el plazo (reloj falso)', () => {
    vi.useFakeTimers();
    try {
      vi.setSystemTime(new Date('2026-01-01T00:00:00Z'));
      const { info } = setupDenied();
      const run = (): void => {
        TestBed.runInInjectionContext(() =>
          permissionGuard('authorChallenges')({}, [], GUARDED_SNAPSHOT),
        );
      };
      run();
      vi.advanceTimersByTime(1_000);
      run();
      expect(info).toHaveBeenCalledTimes(1);
      vi.advanceTimersByTime(1_500);
      run();
      expect(info).toHaveBeenCalledTimes(2);
    } finally {
      vi.useRealTimers();
    }
  });

  it('el plazo no se comparte entre instancias de la app', () => {
    const first = setupDenied();
    TestBed.runInInjectionContext(() =>
      permissionGuard('authorChallenges')({}, [], GUARDED_SNAPSHOT),
    );
    TestBed.resetTestingModule();
    const second = setupDenied();
    TestBed.runInInjectionContext(() =>
      permissionGuard('authorChallenges')({}, [], GUARDED_SNAPSHOT),
    );
    expect(first.info).toHaveBeenCalledTimes(1);
    expect(second.info).toHaveBeenCalledTimes(1);
  });
});
