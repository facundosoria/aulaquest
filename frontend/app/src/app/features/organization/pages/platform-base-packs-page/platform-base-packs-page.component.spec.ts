import { WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';

import { of } from 'rxjs';
import { Mock, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { UserCapabilitiesService } from '../../../../core/services/user-capabilities.service';
import {
  BasePackHistoryEntry,
  PermissionCatalogueItem,
  PermissionPack,
} from '../../data-access/access-admin.models';
import { BasePacksService } from '../../data-access/base-packs.service';
import { PlatformBasePacksPageComponent } from './platform-base-packs-page.component';

function pack(key: string, holderKind: string, permissions: readonly string[]): PermissionPack {
  return {
    id: `pack-${key}`,
    key,
    name: key,
    description: null,
    kind: 'SYSTEM',
    holderKind,
    organizationId: null,
    copiedFromPackId: null,
    permissions,
  };
}

function item(code: string, label: string, scope = 'organization'): PermissionCatalogueItem {
  return { code, label, description: `${label} description`, scope, service: 'any-service' };
}

interface FakeResource<T> {
  readonly value: WritableSignal<T | undefined>;
  readonly error: WritableSignal<unknown>;
  readonly hasValue: WritableSignal<boolean>;
  readonly isLoading: WritableSignal<boolean>;
  readonly reload: Mock;
}

function resourceOf<T>(value: T): FakeResource<T> {
  return {
    value: signal<T | undefined>(value),
    error: signal<unknown>(null),
    hasValue: signal(true),
    isLoading: signal(false),
    reload: vi.fn(),
  };
}

describe('PlatformBasePacksPageComponent', () => {
  const packs = resourceOf<readonly PermissionPack[]>([]);
  const catalogue = resourceOf<readonly PermissionCatalogueItem[]>([]);
  const history = resourceOf<readonly BasePackHistoryEntry[]>([]);
  const canManage = signal(true);
  const service = {
    packs: vi.fn(() => packs),
    catalogue: vi.fn(() => catalogue),
    history: vi.fn(() => history),
    addPermission: vi.fn(() => of(undefined)),
    removePermission: vi.fn(() => of(undefined)),
  };

  beforeEach(() => {
    packs.value.set([
      pack('STUDENT', 'ORGANIZATION', ['course.surveys.respond']),
      pack('ADMIN', 'ORGANIZATION', ['users.pack.write', 'course.stats.read']),
      pack('ORG_ADMIN', 'ORGANIZATION', ['users.pack.write', 'course.stats.read']),
      pack('PLATFORM_SUPER_ADMIN', 'PLATFORM', ['platform.base-packs.write']),
    ]);
    catalogue.value.set([
      item('course.surveys.respond', 'Encuestas: responder'),
      item('course.stats.read', 'Estadísticas de cursos: ver'),
      item('users.pack.write', 'Packs: editar'),
      item('platform.base-packs.write', 'Paquetes base: editar', 'platform'),
    ]);
    history.value.set([
      {
        id: 'entry-1',
        packKey: 'STUDENT',
        code: 'course.surveys.respond',
        action: 'SEEDED',
        actorId: null,
        actorName: null,
        createdAt: '2026-10-25T12:00:00Z',
      },
    ]);
    canManage.set(true);
    packs.reload.mockClear();
    history.reload.mockClear();
    service.addPermission.mockClear();
    service.removePermission.mockClear();

    TestBed.configureTestingModule({
      imports: [PlatformBasePacksPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: UserCapabilitiesService, useValue: { state: (): 'ready' => 'ready' } },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean =>
              capability === 'readPlatformAccess' ||
              (capability === 'manageBasePacks' && canManage()),
          },
        },
        { provide: BasePacksService, useValue: service },
      ],
    });
  });

  function render(view?: string): ComponentFixture<PlatformBasePacksPageComponent> {
    if (view) {
      const queryParamMap = convertToParamMap({ view });
      TestBed.overrideProvider(ActivatedRoute, {
        useValue: {
          snapshot: { data: {}, paramMap: convertToParamMap({}), queryParamMap },
          paramMap: of(convertToParamMap({})),
          queryParamMap: of(queryParamMap),
          pathFromRoot: [],
        },
      });
    }
    const fixture = TestBed.createComponent(PlatformBasePacksPageComponent);
    fixture.detectChanges();
    return fixture;
  }

  it('groups the selected pack by service with the registry labels', () => {
    const root = render().nativeElement as HTMLElement;

    expect(root.textContent).toContain('Packs base de organizaciones');
    expect(root.textContent).toContain('Cursos');
    expect(root.textContent).toContain('Encuestas: responder');
    expect(root.textContent).not.toContain('Registro de servicios');
  });

  it('lists the history in its own view', () => {
    const root = render('history').nativeElement as HTMLElement;

    expect(root.textContent).toContain('Agregado por el registro');
    expect(root.textContent).toContain('Registro de servicios');
    expect(root.querySelector('app-permission-browser')).toBeNull();
  });

  it('hides ORG_ADMIN, which changes together with ADMIN', () => {
    const fixture = render();
    const component = fixture.componentInstance as unknown as {
      packOptions: () => { value: string }[];
    };

    expect(component.packOptions().map(option => option.value)).toEqual([
      'STUDENT',
      'ADMIN',
      'PLATFORM_SUPER_ADMIN',
    ]);
  });

  it('keeps a change as a draft until the review is applied', () => {
    const fixture = render();
    const component = fixture.componentInstance as unknown as {
      toggle: (change: { code: string; checked: boolean }) => void;
      review: () => void;
      apply: () => void;
      confirmationOpen: () => boolean;
      changes: () => { action: string; packKey: string; code: string }[];
    };

    component.toggle({ code: 'course.surveys.respond', checked: false });
    fixture.detectChanges();

    expect(component.changes()).toEqual([
      { action: 'remove', packKey: 'STUDENT', code: 'course.surveys.respond' },
    ]);
    expect(service.removePermission).not.toHaveBeenCalled();

    component.review();
    expect(component.confirmationOpen()).toBe(true);
    expect(service.removePermission).not.toHaveBeenCalled();

    component.apply();
    expect(service.removePermission).toHaveBeenCalledWith('STUDENT', 'course.surveys.respond');
    expect(packs.reload).toHaveBeenCalled();
    expect(history.reload).toHaveBeenCalled();
  });

  it('adds a permission to the pack when the draft is applied', () => {
    const fixture = render();
    const component = fixture.componentInstance as unknown as {
      toggle: (change: { code: string; checked: boolean }) => void;
      apply: () => void;
    };

    component.toggle({ code: 'course.stats.read', checked: true });
    component.apply();

    expect(service.addPermission).toHaveBeenCalledWith('STUDENT', 'course.stats.read');
  });

  it('drops the draft of a pack when it goes back to what is saved', () => {
    const fixture = render();
    const component = fixture.componentInstance as unknown as {
      toggle: (change: { code: string; checked: boolean }) => void;
      changes: () => unknown[];
    };

    component.toggle({ code: 'course.surveys.respond', checked: false });
    component.toggle({ code: 'course.surveys.respond', checked: true });

    expect(component.changes()).toEqual([]);
  });

  it('never drafts a change on the codes the backend keeps', () => {
    const fixture = render();
    fixture.componentInstance.selectedKey.set('PLATFORM_SUPER_ADMIN');
    fixture.detectChanges();
    const component = fixture.componentInstance as unknown as {
      toggle: (change: { code: string; checked: boolean }) => void;
      changes: () => unknown[];
    };

    component.toggle({ code: 'platform.base-packs.write', checked: false });

    expect(component.changes()).toEqual([]);
  });

  it('shows the permissions without checkboxes to a reader without the base pack permission', () => {
    canManage.set(false);
    const root = render().nativeElement as HTMLElement;

    expect(root.textContent).toContain('Encuestas: responder');
    expect(root.querySelector('generic-checkbox')).toBeNull();
  });
});
