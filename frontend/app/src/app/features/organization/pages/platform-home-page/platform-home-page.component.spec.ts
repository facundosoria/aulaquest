import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { provideRouter } from '@angular/router';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { of } from 'rxjs';

import { PlatformOrganizationPage } from '../../data-access/platform-organizations.models';
import { PlatformOrganizationsService } from '../../data-access/platform-organizations.service';
import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { UserCapabilitiesService } from '../../../../core/services/user-capabilities.service';
import { PlatformHomePageComponent } from './platform-home-page.component';

const samplePage: PlatformOrganizationPage = {
  items: [
    {
      id: 'org-1',
      slug: 'engineering',
      name: 'Engineering',
      status: 'ACTIVE',
      createdAt: '2026-10-01T00:00:00Z',
      updatedAt: '2026-10-02T00:00:00Z',
      initialAdminInvitationId: 'inv-1',
      initialAdminInvitation: null,
    },
  ],
  page: 0,
  size: 20,
  totalElements: 1,
  totalPages: 1,
};

/** The review list is a collapsed disclosure: opens it so its rows are on screen. */
function openReview(fixture: ComponentFixture<PlatformHomePageComponent>): HTMLElement | null {
  const root = fixture.nativeElement as HTMLElement;
  root
    .querySelector<HTMLButtonElement>(
      'app-organization-attention-list generic-disclosure button[aria-expanded]',
    )
    ?.click();
  fixture.detectChanges();
  return root.querySelector('app-organization-attention-list');
}

describe('PlatformHomePageComponent', () => {
  const resource = {
    value: signal<PlatformOrganizationPage | undefined>(samplePage),
    error: signal<unknown>(null),
    hasValue: signal(true),
    isLoading: signal(false),
    reload: vi.fn(),
  };
  const readPermission = signal(true);
  const createPermission = signal(false);
  const suspendPermission = signal(false);
  const domainPermission = signal(false);
  const suspend = vi.fn(() => of(undefined));
  const reactivate = vi.fn(() => of(undefined));
  const toast = { success: vi.fn(), error: vi.fn(), info: vi.fn() };

  beforeEach(() => {
    resource.value.set(samplePage);
    resource.error.set(null);
    resource.hasValue.set(true);
    resource.isLoading.set(false);
    resource.reload.mockClear();
    readPermission.set(true);
    createPermission.set(false);
    suspendPermission.set(false);
    domainPermission.set(false);
    suspend.mockClear();
    reactivate.mockClear();
    toast.success.mockClear();
    globalThis.localStorage?.clear();

    TestBed.configureTestingModule({
      imports: [PlatformHomePageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: AuthService,
          useValue: { logout: vi.fn(() => ({ subscribe: vi.fn() })) },
        },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean => {
              if (capability === 'readPlatformOrganizations') return readPermission();
              if (capability === 'createPlatformOrganization') return createPermission();
              if (capability === 'suspendPlatformOrganization') return suspendPermission();
              if (capability === 'managePlatformOrganizationDomains') return domainPermission();
              return false;
            },
          },
        },
        {
          provide: PlatformOrganizationsService,
          useValue: { all: vi.fn(() => resource), suspend, reactivate },
        },
        { provide: ToastService, useValue: toast },
        { provide: UserCapabilitiesService, useValue: { state: (): 'ready' => 'ready' } },
      ],
    });
  });

  it('renders the organization table with an actions menu for readers', () => {
    const fixture = TestBed.createComponent(PlatformHomePageComponent);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.textContent).toContain('Engineering');
    expect(root.textContent).toContain('Activa');
    expect(root.querySelector('generic-table')).not.toBeNull();
    expect(root.querySelector('generic-dropdown')).not.toBeNull();
  });

  it('hides the list from an account without read permission', () => {
    readPermission.set(false);
    createPermission.set(true);
    const fixture = TestBed.createComponent(PlatformHomePageComponent);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.textContent).toContain('No tenés permiso para consultar organizaciones');
    expect(root.textContent).not.toContain('Engineering');
    expect(root.querySelector('generic-table')).toBeNull();
  });

  it('warns when the directory has more organizations than were read', () => {
    resource.value.set({ ...samplePage, totalPages: 60, totalElements: 6000 });
    const fixture = TestBed.createComponent(PlatformHomePageComponent);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Lista incompleta');
  });

  it('does not warn when every organization was read', () => {
    const fixture = TestBed.createComponent(PlatformHomePageComponent);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Lista incompleta');
  });

  it('offers organization creation to those who can create', () => {
    createPermission.set(true);
    const fixture = TestBed.createComponent(PlatformHomePageComponent);
    fixture.detectChanges();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('a[href="/platform/organizations/new"]'),
    ).not.toBeNull();
  });

  it('asks before suspending an organization', () => {
    suspendPermission.set(true);
    const fixture = TestBed.createComponent(PlatformHomePageComponent);
    fixture.detectChanges();
    const component = fixture.componentInstance as unknown as {
      requestStatusChange: (organization: unknown) => void;
      confirmSuspend: () => void;
    };

    component.requestStatusChange(samplePage.items[0]);
    expect(fixture.componentInstance.suspendConfirmationOpen()).toBe(true);
    expect(suspend).not.toHaveBeenCalled();

    component.confirmSuspend();
    expect(suspend).toHaveBeenCalledWith('org-1');
    expect(toast.success).toHaveBeenCalledOnce();
    expect(resource.reload).toHaveBeenCalledOnce();
  });

  it('maps a forbidden list response to a localized permission message', () => {
    resource.error.set(new HttpErrorResponse({ status: 403, statusText: 'Forbidden' }));
    const fixture = TestBed.createComponent(PlatformHomePageComponent);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Tu cuenta no tiene el permiso necesario.',
    );
  });

  it('shows a loading skeleton while the list is loading', () => {
    resource.value.set(undefined);
    resource.hasValue.set(false);
    resource.isLoading.set(true);
    const fixture = TestBed.createComponent(PlatformHomePageComponent);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('.loading')).not.toBeNull();
    expect(root.querySelector('generic-skeleton[variant="text"]')).not.toBeNull();
    expect(root.querySelector('[aria-busy="true"]')).not.toBeNull();
  });

  it('guides a platform reader from the empty list to organization creation', () => {
    resource.value.set({
      items: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
    });
    createPermission.set(true);
    const fixture = TestBed.createComponent(PlatformHomePageComponent);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.textContent).toContain('Todavía no hay organizaciones');
    expect(root.querySelector('a[href="/platform/organizations/new"]')).not.toBeNull();
  });

  it('retries a failed list request', () => {
    resource.error.set(new HttpErrorResponse({ status: 503, statusText: 'Unavailable' }));
    const fixture = TestBed.createComponent(PlatformHomePageComponent);
    fixture.detectChanges();
    const retry = (fixture.nativeElement as HTMLElement).querySelector('generic-button');

    retry?.dispatchEvent(new Event('click'));
    fixture.detectChanges();

    expect(resource.reload).toHaveBeenCalledOnce();
  });

  it('has no subtitle under the title and lists what needs a look in a disclosure above the table', () => {
    createPermission.set(true);
    const fixture = TestBed.createComponent(PlatformHomePageComponent);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('generic-subtitle')).toBeNull();
    const list = root.querySelector('app-organization-attention-list');
    expect(list?.textContent).toContain('Para revisar');
    expect(list?.querySelector('.tpi-count')?.textContent?.trim()).toBe('1');

    openReview(fixture);

    expect(list?.textContent).toContain('Engineering');
    expect(list?.textContent).not.toContain('Marca incompleta');
    const action = list?.querySelector('a[href="/platform/organizations/org-1?edit=1"]');
    expect(action?.getAttribute('aria-label')).toBe('Completar marca de Engineering');
  });

  it('hides the review list when nothing is pending', () => {
    resource.value.set({
      ...samplePage,
      items: [
        {
          ...samplePage.items[0],
          displayName: 'Engineering School',
          logoUrl: 'https://example.edu/logo.png',
        },
      ],
    });
    const fixture = TestBed.createComponent(PlatformHomePageComponent);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('generic-subtitle')).toBeNull();
    expect(root.querySelector('app-organization-attention-list')).toBeNull();
  });

  it('keeps suspended organizations out of the review list', () => {
    resource.value.set({
      ...samplePage,
      items: [{ ...samplePage.items[0], status: 'SUSPENDED' }],
    });
    const fixture = TestBed.createComponent(PlatformHomePageComponent);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('app-organization-attention-list')).toBeNull();
  });

  it('gates each setup action on the permission that can fix it', () => {
    createPermission.set(true);
    const fixture = TestBed.createComponent(PlatformHomePageComponent);
    fixture.detectChanges();
    const inbox = openReview(fixture);
    const links = Array.from(inbox?.querySelectorAll('a') ?? []).map(link => ({
      label: link.getAttribute('aria-label'),
      href: link.getAttribute('href'),
    }));

    expect(links).toEqual([
      { label: 'Completar marca de Engineering', href: '/platform/organizations/org-1?edit=1' },
    ]);
  });

  it('offers only the read-only view to an account that cannot edit', () => {
    const fixture = TestBed.createComponent(PlatformHomePageComponent);
    fixture.detectChanges();
    const inbox = openReview(fixture);

    expect(inbox?.querySelector('a')?.getAttribute('href')).toBe('/platform/organizations/org-1');
    expect(inbox?.querySelector('generic-button')).toBeNull();
  });

  it('shows no summary subtitle either when the directory was read partially', () => {
    resource.value.set({
      ...samplePage,
      items: [
        {
          ...samplePage.items[0],
          displayName: 'Engineering School',
          logoUrl: 'https://example.edu/logo.png',
        },
      ],
      totalPages: 60,
      totalElements: 6000,
    });
    const fixture = TestBed.createComponent(PlatformHomePageComponent);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('generic-subtitle')).toBeNull();
    expect(root.textContent).not.toContain('Todo en orden');
  });
});
