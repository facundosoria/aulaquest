import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { of, throwError } from 'rxjs';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { OrganizationScopedStorageService } from '../../../../core/organization/organization-scoped-storage.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { UserCapabilitiesService } from '../../../../core/services/user-capabilities.service';
import { OrganizationDomainsService } from '../../data-access/organization-domains.service';
import { OrganizationDomainsPageComponent } from './organization-domains-page.component';

describe('OrganizationDomainsPageComponent', () => {
  let fixture: ComponentFixture<OrganizationDomainsPageComponent>;
  /** How many times the page asked for the policy while it was being opened. */
  let readsOnOpen = 0;
  const resource = {
    value: signal<{ organizationId: string; allowedEmailDomains: readonly string[] } | undefined>(
      undefined,
    ),
    error: signal<unknown>(null),
    hasValue: signal(false),
    reload: vi.fn(),
  };
  const canRead = signal(true);
  const canWrite = signal(false);
  const scope = signal('tpi:o:org-a:u:ana:');
  const toast = { success: vi.fn(), error: vi.fn(), info: vi.fn() };
  const updateDomains = vi.fn(() => of(undefined));

  beforeEach(() => {
    resource.value.set(undefined);
    resource.error.set(null);
    resource.hasValue.set(false);
    resource.reload.mockClear();
    canRead.set(true);
    canWrite.set(false);
    scope.set('tpi:o:org-a:u:ana:');
    toast.success.mockClear();
    toast.error.mockClear();
    toast.info.mockClear();
    updateDomains.mockClear();
    updateDomains.mockImplementation(() => of(undefined));
    TestBed.configureTestingModule({
      imports: [OrganizationDomainsPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: OrganizationScopedStorageService, useValue: { scope: scope.asReadonly() } },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean =>
              capability === 'readOrganizationEmailDomains'
                ? canRead()
                : capability === 'manageOrganizationEmailDomains' && canWrite(),
          },
        },
        { provide: ToastService, useValue: toast },
        { provide: UserCapabilitiesService, useValue: { state: (): 'ready' => 'ready' } },
        {
          provide: OrganizationDomainsService,
          useValue: {
            currentOrganization: vi.fn(() => resource),
            updateCurrentOrganization: updateDomains,
          },
        },
      ],
    });
    fixture = TestBed.createComponent(OrganizationDomainsPageComponent);
    // Opening the page reads the policy again; later counts only see what the tests do.
    readsOnOpen = resource.reload.mock.calls.length;
    resource.reload.mockClear();
  });

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function submitForm(): void {
    root()
      .querySelector('form')
      ?.dispatchEvent(new Event('submit', { cancelable: true }));
    fixture.detectChanges();
  }

  function removeDomainChip(): void {
    const remove = root().querySelector<HTMLElement>('app-allowed-domain-list generic-button');
    remove?.dispatchEvent(new Event('click', { bubbles: true }));
    fixture.detectChanges();
  }

  function clickByText(parent: ParentNode, selector: string, text: string): void {
    const control = Array.from(parent.querySelectorAll<HTMLElement>(selector)).find(element =>
      element.textContent?.includes(text),
    );
    control?.dispatchEvent(new Event('click', { bubbles: true }));
    fixture.detectChanges();
  }

  it('reads the policy again every time the tab opens, so a failed first read does not stay', () => {
    expect(readsOnOpen).toBe(1);
  });

  it('keeps the domain policy read-only without the settings write grant (backoffice.settings.write)', () => {
    resource.value.set({ organizationId: 'org-1', allowedEmailDomains: ['frc.utn.edu.ar'] });
    resource.hasValue.set(true);
    fixture.detectChanges();

    expect(root().textContent).toContain('Dominios de email permitidos');
    expect(root().textContent).toContain('frc.utn.edu.ar');
    expect(root().querySelector('generic-textarea')).toBeNull();
    expect(root().querySelector('app-allowed-domain-list generic-button')).toBeNull();
  });

  it('saves a domain as soon as it is added and clears the input', () => {
    canWrite.set(true);
    resource.value.set({ organizationId: 'org-1', allowedEmailDomains: [] });
    resource.hasValue.set(true);
    fixture.detectChanges();

    fixture.componentInstance.domainInput.set('FRC.UTN.EDU.AR');
    fixture.detectChanges();
    submitForm();

    expect(updateDomains).toHaveBeenCalledWith(['frc.utn.edu.ar']);
    expect(resource.reload).toHaveBeenCalledOnce();
    expect(toast.success).toHaveBeenCalledOnce();
    expect(fixture.componentInstance.domainInput()).toBe('');
  });

  it('removes a domain as soon as it is removed from the list', () => {
    canWrite.set(true);
    resource.value.set({ organizationId: 'org-1', allowedEmailDomains: ['a.edu', 'b.edu'] });
    resource.hasValue.set(true);
    fixture.detectChanges();

    (
      fixture.componentInstance as unknown as { removeDomain: (domain: string) => void }
    ).removeDomain('a.edu');

    expect(updateDomains).toHaveBeenCalledWith(['b.edu']);
    expect(toast.success).toHaveBeenCalledOnce();
  });

  it('shows client validation beside the domain field and preserves the input', () => {
    canWrite.set(true);
    resource.value.set({ organizationId: 'org-1', allowedEmailDomains: [] });
    resource.hasValue.set(true);
    fixture.detectChanges();

    fixture.componentInstance.domainInput.set('https://invalid.example');
    fixture.detectChanges();
    submitForm();

    expect(root().textContent).toContain('Ingresá dominios válidos');
    expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('Ingresá dominios válidos'));
    expect(updateDomains).not.toHaveBeenCalled();
    expect(fixture.componentInstance.domainInput()).toBe('https://invalid.example');
  });

  it('maps server field errors to the validation message', () => {
    canWrite.set(true);
    resource.value.set({ organizationId: 'org-1', allowedEmailDomains: [] });
    resource.hasValue.set(true);
    updateDomains.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 400,
            error: { errors: [{ field: 'domains[0]', code: 'VALIDATION_INVALID_FORMAT' }] },
          }),
      ),
    );
    fixture.detectChanges();

    fixture.componentInstance.domainInput.set('example.edu');
    fixture.detectChanges();
    submitForm();

    expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('Ingresá dominios válidos'));
    expect(fixture.componentInstance.domainInput()).toBe('example.edu');
  });

  it('explains unrestricted policies and offers retry after a read error', () => {
    resource.value.set({ organizationId: 'org-1', allowedEmailDomains: [] });
    resource.hasValue.set(true);
    fixture.detectChanges();
    expect(root().textContent).toContain('Se aceptan emails de cualquier dominio.');

    resource.error.set(new Error('network'));
    fixture.detectChanges();
    clickByText(root(), 'generic-button', 'Reintentar');
    expect(root().textContent).toContain('No pudimos cargar los dominios permitidos');
    expect(resource.reload).toHaveBeenCalledOnce();
  });

  it('saves an empty list: removing the last domain lifts the restriction', () => {
    canWrite.set(true);
    resource.value.set({ organizationId: 'org-1', allowedEmailDomains: ['frc.utn.edu.ar'] });
    resource.hasValue.set(true);
    fixture.detectChanges();

    removeDomainChip();

    expect(updateDomains).toHaveBeenCalledWith([]);
    expect(resource.reload).toHaveBeenCalledOnce();
    expect(toast.success).toHaveBeenCalledOnce();
  });

  it('drops the input typed for organization A when the scope changes to B', () => {
    canWrite.set(true);
    resource.value.set({ organizationId: 'org-a', allowedEmailDomains: ['a.edu'] });
    resource.hasValue.set(true);
    fixture.detectChanges();

    fixture.componentInstance.domainInput.set('https://typed-for-a.example');
    submitForm();
    expect(root().textContent).toContain('Ingresá dominios válidos');

    resource.value.set({ organizationId: 'org-b', allowedEmailDomains: ['b.edu'] });
    scope.set('tpi:o:org-b:u:ana:');
    fixture.detectChanges();
    TestBed.tick();
    fixture.detectChanges();

    expect(fixture.componentInstance.domainInput()).toBe('');
    expect(root().textContent).not.toContain('Ingresá dominios válidos');
    expect(root().textContent).toContain('b.edu');
    expect(root().textContent).not.toContain('typed-for-a.example');
  });
});
