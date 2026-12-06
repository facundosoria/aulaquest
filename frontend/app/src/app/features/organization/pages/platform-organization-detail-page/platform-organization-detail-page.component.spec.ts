import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { signal } from '@angular/core';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { Observable, Subject, of, throwError } from 'rxjs';

import { GenericInput } from '@2026-p4-fe/ui';

import { ApiError } from '../../../../core/models/problem-details.model';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { UserCapabilitiesService } from '../../../../core/services/user-capabilities.service';
import { PlatformOrganization } from '../../data-access/platform-organizations.models';
import { OrganizationLogoPickerComponent } from '../../ui/organization-logo-picker/organization-logo-picker.component';
import { PlatformOrganizationsService } from '../../data-access/platform-organizations.service';
import { PlatformOrganizationPeriodReportSectionComponent } from '../platform-organization-period-report-section/platform-organization-period-report-section.component';
import { PlatformOrganizationDetailPageComponent } from './platform-organization-detail-page.component';

const activeOrganization: PlatformOrganization = {
  id: 'org-1',
  slug: 'engineering',
  name: 'Engineering',
  status: 'ACTIVE',
  createdAt: '2026-10-01T00:00:00Z',
  updatedAt: '2026-10-02T00:00:00Z',
  initialAdminInvitationId: 'inv-1',
  initialAdminInvitation: {
    id: 'inv-1',
    email: 'admin@example.com',
    role: 'ADMIN',
    state: 'ISSUED',
    expiresAt: '2026-10-08T00:00:00Z',
  },
  allowedEmailDomains: ['example.com'],
};

describe('PlatformOrganizationDetailPageComponent', () => {
  let fixture: ComponentFixture<PlatformOrganizationDetailPageComponent>;
  let suspend: ReturnType<typeof vi.fn>;
  let reactivate: ReturnType<typeof vi.fn>;
  const suspendPermission = signal(true);
  const domainPermission = signal(false);
  const brandPermission = signal(false);
  const exportPermission = signal(false);
  let updateBranding: ReturnType<typeof vi.fn>;
  let updateGitLinkRequired: ReturnType<typeof vi.fn>;
  let uploadLogo: ReturnType<typeof vi.fn>;
  let deleteLogo: ReturnType<typeof vi.fn>;
  const toast = { success: vi.fn(), error: vi.fn(), info: vi.fn() };
  const resource = {
    value: signal<PlatformOrganization | undefined>(activeOrganization),
    error: signal<unknown>(null),
    hasValue: signal(true),
    isLoading: signal(false),
    reload: vi.fn(),
    set: vi.fn((value: PlatformOrganization) => resource.value.set(value)),
    update: vi.fn(
      (fn: (value: PlatformOrganization | undefined) => PlatformOrganization | undefined) =>
        resource.value.set(fn(resource.value())),
    ),
  };

  const gitLinkResource = {
    value: signal<{ gitLinkRequired: boolean } | undefined>({ gitLinkRequired: true }),
    reload: vi.fn(),
  };

  beforeEach(() => {
    gitLinkResource.value.set({ gitLinkRequired: true });
    gitLinkResource.reload.mockClear();
    resource.value.set(activeOrganization);
    resource.error.set(null);
    resource.hasValue.set(true);
    resource.isLoading.set(false);
    resource.reload.mockClear();
    resource.set.mockClear();
    resource.update.mockClear();
    toast.success.mockClear();
    toast.error.mockClear();
    suspendPermission.set(true);
    domainPermission.set(false);
    brandPermission.set(false);
    exportPermission.set(false);
    updateBranding = vi.fn((): Observable<void> => of(undefined));
    updateGitLinkRequired = vi.fn((): Observable<void> => of(undefined));
    uploadLogo = vi.fn((): Observable<PlatformOrganization> =>
      of({ ...activeOrganization, logoUrl: '/logo/2' }),
    );
    deleteLogo = vi.fn((): Observable<void> => of(undefined));
    suspend = vi.fn((): Observable<void> => of(undefined));
    reactivate = vi.fn((): Observable<void> => of(undefined));
    const updateAllowedEmailDomains = vi.fn((): Observable<void> => of(undefined));

    TestBed.configureTestingModule({
      imports: [PlatformOrganizationDetailPageComponent],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        { provide: ToastService, useValue: toast },
        { provide: UserCapabilitiesService, useValue: { state: (): 'ready' => 'ready' } },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean =>
              capability === 'suspendPlatformOrganization'
                ? suspendPermission()
                : capability === 'createPlatformOrganization'
                  ? brandPermission()
                  : capability === 'exportPlatformOrganizationSummary'
                    ? exportPermission()
                    : capability === 'managePlatformOrganizationDomains' && domainPermission(),
          },
        },
        {
          provide: PlatformOrganizationsService,
          useValue: {
            organization: vi.fn(() => resource),
            gitLinkRequired: vi.fn(() => gitLinkResource),
            updateGitLinkRequired,
            suspend,
            reactivate,
            updateAllowedEmailDomains,
            updateBranding,
            uploadLogo,
            deleteLogo,
          },
        },
      ],
    });
    fixture = TestBed.createComponent(PlatformOrganizationDetailPageComponent);
    fixture.componentRef.setInput('organizationId', 'org-1');
    fixture.detectChanges();
  });

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function clickAction(label: string): void {
    const action = Array.from(root().querySelectorAll('generic-button')).find(button =>
      button.textContent?.includes(label),
    );
    action?.dispatchEvent(new Event('click', { bubbles: true }));
    fixture.detectChanges();
  }

  interface Internals {
    startEdit: () => void;
    cancelEdit: () => void;
    save: () => void;
    addAllowedDomain: () => void;
    removeAllowedDomain: (domain: string) => void;
    openSuspendConfirmation: () => void;
    confirmSuspend: () => void;
    removeLogo: () => void;
    updatePrimaryColor: (hex: string | null) => void;
  }

  function internals(): Internals {
    return fixture.componentInstance as unknown as Internals;
  }

  it('renders the organization detail and exposes lifecycle actions only with suspend permission', () => {
    expect(root().textContent).toContain('Engineering');
    expect(root().textContent).toContain('admin@example.com');
    expect(root().textContent).toContain('Activa');
    expect(root().textContent).toContain('example.com');
    expect(root().textContent).toContain('Suspender organización');

    suspendPermission.set(false);
    fixture.detectChanges();
    expect(root().textContent).not.toContain('Suspender organización');
  });

  it('offers editing only to those who can write the organization', () => {
    expect(root().textContent).not.toContain('Editar');

    domainPermission.set(true);
    fixture.detectChanges();
    expect(root().textContent).toContain('Editar');
  });

  it('shows the allowed domains read-only, even while editing: no entry field, no remove buttons', () => {
    domainPermission.set(true);
    fixture.detectChanges();
    internals().startEdit();
    fixture.detectChanges();

    const section = root().querySelector('[aria-labelledby="allowed-domains-title"]');
    expect(section?.textContent).toContain('example.com');
    expect(section?.querySelector('generic-input')).toBeNull();
    expect(section?.querySelector('app-allowed-domain-list generic-button')).toBeNull();
  });

  it('says the domains could not be loaded when the answer carries none, instead of "no restriction"', () => {
    resource.value.set(
      Object.fromEntries(
        Object.entries(activeOrganization).filter(([key]) => key !== 'allowedEmailDomains'),
      ) as unknown as PlatformOrganization,
    );
    fixture.detectChanges();

    const section = root().querySelector('[aria-labelledby="allowed-domains-title"]');
    expect(section?.textContent).toContain('No pudimos cargar los dominios permitidos');
    expect(section?.textContent).not.toContain('Lista vacía');
  });

  it('still says a real empty list means any domain is accepted', () => {
    resource.value.set({ ...activeOrganization, allowedEmailDomains: [] });
    fixture.detectChanges();

    const section = root().querySelector('[aria-labelledby="allowed-domains-title"]');
    expect(section?.textContent).toContain('Lista vacía');
    expect(section?.textContent).not.toContain('No pudimos cargar');
  });

  it('does not ask Users to replace the domains when the organization is saved', () => {
    domainPermission.set(true);
    fixture.detectChanges();
    internals().startEdit();
    fixture.detectChanges();
    internals().save();
    fixture.detectChanges();

    expect(
      TestBed.inject(PlatformOrganizationsService).updateAllowedEmailDomains,
    ).not.toHaveBeenCalled();
  });

  it('discards the changes when the edit is cancelled', () => {
    brandPermission.set(true);
    fixture.detectChanges();
    internals().startEdit();
    fixture.componentInstance.displayName.set('Otro nombre');
    internals().cancelEdit();

    expect(fixture.componentInstance.displayName()).toBe('');
    expect(fixture.componentInstance.editing()).toBe(false);
    expect(updateBranding).not.toHaveBeenCalled();
  });

  it('requires an explicit confirmation before suspending and refreshes after success', () => {
    clickAction('Suspender organización');
    expect(fixture.componentInstance.suspendConfirmationOpen()).toBe(true);
    expect(root().querySelector('generic-confirm-modal')).not.toBeNull();
    expect(suspend).not.toHaveBeenCalled();

    internals().confirmSuspend();
    fixture.detectChanges();

    expect(suspend).toHaveBeenCalledWith('org-1');
    expect(resource.reload).toHaveBeenCalledOnce();
    expect(toast.success).toHaveBeenCalledOnce();
    expect(fixture.componentInstance.suspendConfirmationOpen()).toBe(false);
  });

  it('lets the person cancel the suspension confirmation without sending a request', () => {
    internals().openSuspendConfirmation();
    fixture.detectChanges();
    fixture.componentInstance.suspendConfirmationOpen.set(false);
    fixture.detectChanges();

    expect(suspend).not.toHaveBeenCalled();
    expect(root().querySelector('generic-confirm-modal')).toBeNull();
  });

  it('shows a permission error when suspension returns 403', () => {
    suspend.mockReturnValueOnce(
      throwError(
        () =>
          new ApiError(
            {
              type: '/errors/access-denied',
              title: 'Forbidden',
              status: 403,
              detail: 'denied',
              instance: '/api/users/platform/organizations/org-1/suspend',
              requestId: 'request-1',
            },
            'access-denied',
          ),
      ),
    );
    internals().openSuspendConfirmation();
    internals().confirmSuspend();
    fixture.detectChanges();

    expect(toast.error).toHaveBeenCalledWith(
      expect.stringContaining('Tu cuenta no tiene el permiso necesario.'),
    );
    expect(fixture.componentInstance.suspendConfirmationOpen()).toBe(false);
  });

  it('reactivates a suspended organization and announces that members must sign in again', () => {
    resource.value.set({ ...activeOrganization, status: 'SUSPENDED' });
    fixture.detectChanges();
    clickAction('Reactivar organización');

    expect(reactivate).toHaveBeenCalledWith('org-1');
    expect(resource.reload).toHaveBeenCalledOnce();
    expect(toast.success).toHaveBeenCalledWith(
      expect.stringContaining('Sus integrantes tienen que iniciar sesión de nuevo.'),
    );
  });

  it('shows a loading state while organization details are unavailable', () => {
    resource.value.set(undefined);
    resource.hasValue.set(false);
    resource.isLoading.set(true);
    fixture.detectChanges();

    expect(root().querySelector('.loading[aria-busy="true"]')).not.toBeNull();
    expect(root().querySelector('generic-skeleton')).not.toBeNull();
  });

  it('shows a neutral not-found state for a 404 detail response', () => {
    resource.error.set(new HttpErrorResponse({ status: 404, statusText: 'Not Found' }));
    fixture.detectChanges();

    expect(root().textContent).toContain('No encontramos esta organización');
    expect(root().textContent).not.toContain('Not Found');
  });

  it('shows the current brand read-only without write permission', () => {
    resource.value.set({ ...activeOrganization, displayName: 'Ingeniería UTN' });
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('app-organization-brand-preview')?.textContent).toContain(
      'Ingeniería UTN',
    );
    expect(element.querySelector('app-organization-logo-picker')).toBeNull();
  });

  it('saves the display name without sending the logo', () => {
    brandPermission.set(true);
    resource.value.set({ ...activeOrganization, primaryColor: '#123456' });
    fixture.detectChanges();
    internals().startEdit();
    fixture.componentInstance.displayName.set(' Ingeniería ');
    fixture.detectChanges();
    internals().save();
    fixture.detectChanges();

    expect(updateBranding).toHaveBeenCalledWith('org-1', {
      displayName: 'Ingeniería',
      primaryColor: '#123456',
    });
    expect(updateBranding.mock.calls[0][1]).not.toHaveProperty('logoUrl');
    expect(resource.reload).toHaveBeenCalled();
    expect(toast.success).toHaveBeenCalledOnce();
  });

  it('saves the colour picked in edit mode instead of the stored one', () => {
    brandPermission.set(true);
    resource.value.set({ ...activeOrganization, primaryColor: '#123456' });
    fixture.detectChanges();
    internals().startEdit();
    internals().updatePrimaryColor('#0b7285');
    internals().save();

    expect(updateBranding).toHaveBeenCalledWith('org-1', {
      displayName: null,
      primaryColor: '#0b7285',
    });
  });

  it('sends null to clear the colour', () => {
    brandPermission.set(true);
    resource.value.set({ ...activeOrganization, primaryColor: '#123456' });
    fixture.detectChanges();
    internals().startEdit();
    internals().updatePrimaryColor(null);
    internals().save();

    expect(updateBranding).toHaveBeenCalledWith('org-1', { displayName: null, primaryColor: null });
  });

  function gitLinkSwitch(): HTMLInputElement {
    return root().querySelector<HTMLInputElement>('generic-switch input')!;
  }

  it('shows the Git link requirement as a switch that is only editable while editing', () => {
    brandPermission.set(true);
    fixture.detectChanges();

    expect(gitLinkSwitch().checked).toBe(true);
    expect(gitLinkSwitch().disabled).toBe(true);

    internals().startEdit();
    fixture.detectChanges();
    expect(gitLinkSwitch().disabled).toBe(false);
  });

  it('keeps the Git link switch locked for someone who cannot edit the brand', () => {
    domainPermission.set(true);
    fixture.detectChanges();
    internals().startEdit();
    fixture.detectChanges();

    expect(gitLinkSwitch().disabled).toBe(true);
  });

  it('shows the switch off when the organization does not require the Git link', () => {
    gitLinkResource.value.set({ gitLinkRequired: false });
    fixture.detectChanges();

    expect(gitLinkSwitch().checked).toBe(false);
  });

  it('does not draw the switch until the requirement has been read', () => {
    gitLinkResource.value.set(undefined);
    fixture.detectChanges();

    expect(root().querySelector('generic-switch')).toBeNull();
  });

  it('saves a changed Git link requirement and reads it again', () => {
    brandPermission.set(true);
    fixture.detectChanges();
    internals().startEdit();
    fixture.componentInstance.gitLinkRequired.set(false);
    internals().save();

    expect(updateGitLinkRequired).toHaveBeenCalledWith('org-1', false);
    expect(updateBranding).not.toHaveBeenCalled();
    expect(gitLinkResource.reload).toHaveBeenCalled();
    expect(toast.success).toHaveBeenCalledOnce();
  });

  it('does not send the Git link requirement when it did not change', () => {
    brandPermission.set(true);
    fixture.detectChanges();
    internals().startEdit();
    internals().save();

    expect(updateGitLinkRequired).not.toHaveBeenCalled();
  });

  it('restores the saved Git link requirement when the edit is cancelled', () => {
    brandPermission.set(true);
    fixture.detectChanges();
    internals().startEdit();
    fixture.componentInstance.gitLinkRequired.set(false);
    internals().cancelEdit();

    expect(fixture.componentInstance.gitLinkRequired()).toBe(true);
    expect(updateGitLinkRequired).not.toHaveBeenCalled();
  });

  function colourSwatch(): HTMLElement | null {
    return root().querySelector<HTMLElement>('.color-chip .color-swatch');
  }

  it('shows the organization colour as a small square in the data card', () => {
    resource.value.set({ ...activeOrganization, primaryColor: '#10b981' });
    fixture.detectChanges();

    expect(colourSwatch()?.getAttribute('role')).toBe('img');
    expect(colourSwatch()?.getAttribute('aria-label')).toBe('#10B981');
    expect(root().querySelector('.color-chip')?.textContent).toContain('Color');
  });

  it('draws no colour square when the organization has no colour', () => {
    expect(colourSwatch()).toBeNull();
  });

  it('follows the colour picked while editing', () => {
    brandPermission.set(true);
    resource.value.set({ ...activeOrganization, primaryColor: '#10b981' });
    fixture.detectChanges();
    internals().startEdit();
    internals().updatePrimaryColor('#0b7285');
    fixture.detectChanges();

    expect(colourSwatch()?.getAttribute('aria-label')).toBe('#0B7285');
  });

  it('does not save an invalid colour', () => {
    brandPermission.set(true);
    fixture.detectChanges();
    internals().startEdit();
    internals().updatePrimaryColor('#12345');
    internals().save();

    expect(updateBranding).not.toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalledOnce();
  });

  it('keeps what was typed when a save fails and the organization is read again', () => {
    brandPermission.set(true);
    fixture.detectChanges();
    updateBranding.mockReturnValueOnce(throwError(() => new Error('boom')));
    internals().startEdit();
    fixture.componentInstance.displayName.set('Ingeniería');
    internals().save();
    resource.value.set({ ...activeOrganization });
    fixture.detectChanges();

    expect(toast.error).toHaveBeenCalledOnce();
    expect(fixture.componentInstance.editing()).toBe(true);
    expect(fixture.componentInstance.displayName()).toBe('Ingeniería');
  });

  it('keeps only the part that failed when the other part of a save worked', () => {
    brandPermission.set(true);
    domainPermission.set(true);
    fixture.detectChanges();
    const service = TestBed.inject(PlatformOrganizationsService) as unknown as {
      updateAllowedEmailDomains: ReturnType<typeof vi.fn>;
    };
    service.updateAllowedEmailDomains.mockReturnValueOnce(throwError(() => new Error('boom')));
    internals().startEdit();
    fixture.componentInstance.displayName.set('Ingeniería');
    fixture.componentInstance.allowedDomainDraft.set('example.edu');
    internals().addAllowedDomain();
    internals().save();
    resource.value.set({ ...activeOrganization, displayName: 'Ingeniería' });
    fixture.detectChanges();

    expect(updateBranding).toHaveBeenCalledOnce();
    expect(fixture.componentInstance.editing()).toBe(true);
    expect(fixture.componentInstance.allowedEmailDomains()).toEqual(['example.com', 'example.edu']);

    internals().save();

    expect(updateBranding).toHaveBeenCalledOnce();
    expect(service.updateAllowedEmailDomains).toHaveBeenCalledTimes(2);
  });

  function picker(): OrganizationLogoPickerComponent {
    return fixture.debugElement.query(By.directive(OrganizationLogoPickerComponent))
      .componentInstance as OrganizationLogoPickerComponent;
  }

  function pickLogo(file = new File(['x'], 'logo.png', { type: 'image/png' })): void {
    picker().fileSelected.emit(file);
    fixture.detectChanges();
  }

  it('shows the logo picker only while editing the brand', () => {
    brandPermission.set(true);
    fixture.detectChanges();
    expect(root().querySelector('app-organization-logo-picker')).toBeNull();

    internals().startEdit();
    fixture.detectChanges();
    expect(root().querySelector('app-organization-logo-picker')).not.toBeNull();
  });

  it('uploads the picked logo, confirms it and shows the updated organization', () => {
    brandPermission.set(true);
    fixture.detectChanges();
    internals().startEdit();
    fixture.detectChanges();

    pickLogo();

    expect(uploadLogo).toHaveBeenCalledWith('org-1', expect.any(File));
    expect(resource.value()?.logoUrl).toBe('/logo/2');
    expect(picker().logoUrl()).toBe('/logo/2');
    expect(toast.success).toHaveBeenCalledWith('El logo quedó actualizado.');
  });

  it('only takes the logo from the confirm response, keeping the rest of the organization', () => {
    brandPermission.set(true);
    resource.value.set({ ...activeOrganization, allowedEmailDomains: ['example.com'] });
    uploadLogo.mockReturnValueOnce(of({ logoUrl: '/logo/2' } as PlatformOrganization));
    fixture.detectChanges();
    internals().startEdit();
    fixture.detectChanges();

    pickLogo();

    expect(resource.value()).toEqual(
      expect.objectContaining({ allowedEmailDomains: ['example.com'], logoUrl: '/logo/2' }),
    );
  });

  it('does not enter edit mode while a lifecycle action or a logo change runs', () => {
    brandPermission.set(true);
    fixture.detectChanges();
    fixture.componentInstance.mutationLoading.set(true);
    internals().startEdit();
    expect(fixture.componentInstance.editing()).toBe(false);

    fixture.componentInstance.mutationLoading.set(false);
    fixture.componentInstance.logoUploading.set(true);
    internals().startEdit();
    expect(fixture.componentInstance.editing()).toBe(false);
  });

  it('does not upload or remove a logo while a lifecycle action runs', () => {
    brandPermission.set(true);
    resource.value.set({ ...activeOrganization, logoUrl: '/logo/1' });
    fixture.detectChanges();
    internals().startEdit();
    fixture.componentInstance.mutationLoading.set(true);
    fixture.detectChanges();

    expect(picker().disabled()).toBe(true);
    pickLogo();
    internals().removeLogo();

    expect(uploadLogo).not.toHaveBeenCalled();
    expect(deleteLogo).not.toHaveBeenCalled();
  });

  it('rejects a wrong file type or size without calling the API', () => {
    brandPermission.set(true);
    fixture.detectChanges();
    internals().startEdit();
    fixture.detectChanges();

    pickLogo(new File(['x'], 'logo.svg', { type: 'image/svg+xml' }));
    expect(uploadLogo).not.toHaveBeenCalled();
    expect(root().textContent).toContain('JPG, PNG o WebP');
  });

  it('explains an upload failure and keeps the current logo', () => {
    brandPermission.set(true);
    resource.value.set({ ...activeOrganization, logoUrl: '/logo/1' });
    uploadLogo.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
    fixture.detectChanges();
    internals().startEdit();
    fixture.detectChanges();

    pickLogo();

    expect(root().textContent).toContain('almacenamiento de imágenes no está disponible');
    expect(picker().logoUrl()).toBe('/logo/1');
    expect(resource.set).not.toHaveBeenCalled();
  });

  it('ignores an upload or removal answered after the route changed to another organization', () => {
    brandPermission.set(true);
    resource.value.set({ ...activeOrganization, logoUrl: '/logo/1' });
    const upload = new Subject<PlatformOrganization>();
    const removal = new Subject<void>();
    uploadLogo.mockReturnValueOnce(upload);
    deleteLogo.mockReturnValueOnce(removal);
    fixture.detectChanges();
    internals().startEdit();
    fixture.detectChanges();

    pickLogo();
    fixture.componentRef.setInput('organizationId', 'org-2');
    upload.next({ ...activeOrganization, logoUrl: '/late' });
    expect(resource.set).not.toHaveBeenCalled();
    expect(toast.success).not.toHaveBeenCalled();
    fixture.detectChanges();
    expect(picker().uploading()).toBe(false);

    fixture.componentRef.setInput('organizationId', 'org-1');
    fixture.detectChanges();
    picker().removed.emit();
    fixture.componentRef.setInput('organizationId', 'org-2');
    removal.next();
    expect(resource.set).not.toHaveBeenCalled();
    expect(toast.success).not.toHaveBeenCalled();
  });

  it('ignores a late answer after the page was destroyed', () => {
    brandPermission.set(true);
    const upload = new Subject<PlatformOrganization>();
    uploadLogo.mockReturnValueOnce(upload);
    fixture.detectChanges();
    internals().startEdit();
    fixture.detectChanges();

    pickLogo();
    fixture.destroy();
    upload.next({ ...activeOrganization, logoUrl: '/late' });

    expect(resource.set).not.toHaveBeenCalled();
  });

  it('tells the person the logo is saved right away through the help of the logo, not a loose line', () => {
    brandPermission.set(true);
    fixture.detectChanges();
    internals().startEdit();
    fixture.detectChanges();

    expect(picker().savedNote()).toBe('organization.platform.brand.logoSavedHint');
    expect(root().querySelector('.logo-saved-hint')).toBeNull();
  });

  it('names the brand card "Marca", with its help beside the title', () => {
    const title = root().querySelector('#brand-title');

    expect(title?.textContent?.trim()).toBe('Marca');
    expect(title?.closest('.title-row')?.querySelector('app-help-hint')).not.toBeNull();
  });

  it('keeps the display name field without a visible label while editing', () => {
    brandPermission.set(true);
    fixture.detectChanges();
    internals().startEdit();
    fixture.detectChanges();

    const field = fixture.debugElement
      .queryAll(By.directive(GenericInput))
      .map(element => element.componentInstance as GenericInput)
      .find(input => input.name() === 'displayName');
    expect(field?.labelHidden()).toBe(true);
    expect(field?.placeholder()).toBe('Nombre para mostrar en el login');
  });

  it('puts the Git link switch and the colour on one line of the data card', () => {
    resource.value.set({ ...activeOrganization, primaryColor: '#10b981' });
    fixture.detectChanges();

    const row = root().querySelector('.settings-row');
    expect(row?.querySelector('generic-switch')).not.toBeNull();
    expect(row?.querySelector('.color-chip')).not.toBeNull();
  });

  it('removes the logo and shows the organization without it', () => {
    brandPermission.set(true);
    resource.value.set({ ...activeOrganization, logoUrl: '/logo/1' });
    fixture.detectChanges();
    internals().startEdit();
    fixture.detectChanges();

    picker().removed.emit();
    fixture.detectChanges();

    expect(deleteLogo).toHaveBeenCalledWith('org-1');
    expect(resource.value()?.logoUrl).toBeNull();
    expect(picker().logoUrl()).toBe('');
    expect(toast.success).toHaveBeenCalledWith('El logo se quitó.');
  });

  it('removes the logo from the organization as it is when the answer arrives', () => {
    brandPermission.set(true);
    resource.value.set({ ...activeOrganization, logoUrl: '/logo/1' });
    const removal = new Subject<void>();
    deleteLogo.mockReturnValueOnce(removal);
    fixture.detectChanges();
    internals().startEdit();
    fixture.detectChanges();

    picker().removed.emit();
    resource.value.set({ ...activeOrganization, displayName: 'Newer name', logoUrl: '/logo/1' });
    removal.next();

    expect(resource.value()).toEqual(
      expect.objectContaining({ displayName: 'Newer name', logoUrl: null }),
    );
  });

  it('keeps save and cancel disabled while a logo request runs', () => {
    brandPermission.set(true);
    const upload = new Subject<PlatformOrganization>();
    uploadLogo.mockReturnValueOnce(upload);
    fixture.detectChanges();
    internals().startEdit();
    fixture.detectChanges();

    pickLogo();
    // The colour picker's own save stays enabled: it only changes the local draft.
    const disabledButtons = (): boolean[] =>
      Array.from(root().querySelectorAll<HTMLElement>('generic-button'))
        .filter(b => !b.closest('app-accent-picker'))
        .filter(b => /Guardar|Cancelar/.test(b.textContent ?? ''))
        .map(b => b.querySelector('button')?.disabled ?? false);
    expect(disabledButtons().length).toBeGreaterThan(0);
    expect(disabledButtons().every(Boolean)).toBe(true);

    internals().save();
    internals().cancelEdit();
    expect(updateBranding).not.toHaveBeenCalled();
    expect(fixture.componentInstance.editing()).toBe(true);

    upload.next({ ...activeOrganization, logoUrl: '/logo/2' });
    fixture.detectChanges();
    expect(disabledButtons().some(Boolean)).toBe(false);
  });

  it('clears the logo error when the page moves to another organization', () => {
    brandPermission.set(true);
    uploadLogo.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
    fixture.detectChanges();
    internals().startEdit();
    fixture.detectChanges();
    pickLogo();
    expect(picker().error()).not.toBe('');

    fixture.componentRef.setInput('organizationId', 'org-2');
    fixture.detectChanges();

    expect(picker().error()).toBe('');
  });

  describe('period report', () => {
    it('without the platform permission, offers no form to generate it', () => {
      expect(root().querySelector('app-platform-organization-period-report-section')).toBeNull();
      expect(root().querySelector('input[type="date"]')).toBeNull();
      expect(root().textContent).not.toContain('Generar informe');
    });

    it('with the platform permission, generates it here for the organization of the page', () => {
      exportPermission.set(true);
      fixture.detectChanges();

      const section = fixture.debugElement.query(
        By.css('app-platform-organization-period-report-section'),
      );
      expect(section).not.toBeNull();
      const report = section.componentInstance as PlatformOrganizationPeriodReportSectionComponent;
      expect(report.organizationId()).toBe('org-1');
      expect(root().querySelector('a[href*="/o/engineering/login"]')).toBeNull();
    });

    it('without the platform permission, sends the administrator to the organization sign-in', () => {
      const link = root().querySelector<HTMLAnchorElement>('a[href*="/o/engineering/login"]');

      expect(link).not.toBeNull();
      expect(link?.textContent).toContain('Ir a la organización');
      expect(decodeURIComponent(link?.getAttribute('href') ?? '')).toContain(
        'returnUrl=/o/engineering/admin/settings',
      );
      expect(root().textContent).toContain('iniciá sesión con una cuenta administradora');
    });
  });
});
