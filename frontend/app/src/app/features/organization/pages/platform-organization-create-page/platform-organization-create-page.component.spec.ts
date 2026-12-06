import { HttpErrorResponse } from '@angular/common/http';
import { By } from '@angular/platform-browser';
import { ComponentFixture } from '@angular/core/testing';
import { signal } from '@angular/core';
import { Router, provideRouter } from '@angular/router';
import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { Observable, Subject, of, throwError } from 'rxjs';

import { GenericInput } from '@2026-p4-fe/ui';

import { ApiError } from '../../../../core/models/problem-details.model';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import {
  CreatePlatformOrganizationRequest,
  PlatformOrganization,
} from '../../data-access/platform-organizations.models';
import { AccentPickerComponent } from '../../../../shared/ui/accent-picker/accent-picker.component';
import { PlatformOrganizationsService } from '../../data-access/platform-organizations.service';
import { OrganizationLogoPickerComponent } from '../../ui/organization-logo-picker/organization-logo-picker.component';
import { PlatformOrganizationCreatePageComponent } from './platform-organization-create-page.component';

const createdOrganization: PlatformOrganization = {
  id: 'org-1',
  slug: 'engineering',
  name: 'Engineering',
  status: 'ACTIVE',
  createdAt: '2026-10-01T00:00:00Z',
  updatedAt: '2026-10-01T00:00:00Z',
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

describe('PlatformOrganizationCreatePageComponent', () => {
  let create: ReturnType<typeof vi.fn>;
  let uploadLogoFile: ReturnType<typeof vi.fn>;
  let navigate: ReturnType<typeof vi.spyOn>;
  const toast = { success: vi.fn(), error: vi.fn(), info: vi.fn() };
  let fixture: ComponentFixture<PlatformOrganizationCreatePageComponent>;
  /** The organizations that already exist, as the page reads them to flag a repeated name or slug. */
  const existing = signal<PlatformOrganization[]>([]);

  beforeEach(() => {
    existing.set([]);
    toast.success.mockClear();
    toast.error.mockClear();
    create = vi.fn((_: CreatePlatformOrganizationRequest): Observable<PlatformOrganization> =>
      of(createdOrganization),
    );
    uploadLogoFile = vi.fn((_: File): Observable<string> => of('logos/key-1'));
    URL.createObjectURL = vi.fn(() => 'blob:logo');
    URL.revokeObjectURL = vi.fn();
    TestBed.configureTestingModule({
      imports: [PlatformOrganizationCreatePageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: ToastService, useValue: toast },
        {
          provide: PlatformOrganizationsService,
          useValue: {
            create,
            uploadLogoFile,
            all: (): {
              hasValue: () => boolean;
              value: () => { items: PlatformOrganization[] };
            } => ({
              hasValue: (): boolean => true,
              value: (): { items: PlatformOrganization[] } => ({ items: existing() }),
            }),
          },
        },
      ],
    });
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(PlatformOrganizationCreatePageComponent);
    fixture.detectChanges();
  });

  function fillForm(): void {
    const fields = fixture.debugElement
      .queryAll(By.directive(GenericInput))
      .map(element => element.componentInstance as GenericInput);
    fields[0]?.value.set(' engineering ');
    fields[1]?.value.set(' Engineering ');
    fields[2]?.value.set(' admin@example.com ');
    fixture.componentInstance.allowedDomainDraft.set('');
    fixture.componentInstance.allowedEmailDomains.set([]);
    fixture.detectChanges();
  }

  function submitForm(): void {
    const form = (fixture.nativeElement as HTMLElement).querySelector('form');
    form?.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    fixture.detectChanges();
  }

  it('validates and creates the organization with its first administrator email', () => {
    fillForm();
    submitForm();

    expect(create).toHaveBeenCalledWith({
      slug: 'engineering',
      name: 'Engineering',
      initialAdminEmail: 'admin@example.com',
      allowedEmailDomains: [],
      gitLinkRequired: false,
    });
    expect(toast.success).toHaveBeenCalledWith(expect.stringContaining('quedó registrada'));
    expect(navigate).toHaveBeenCalledWith(['/platform']);
    expect(localStorage.getItem('tpi.invitation.token')).toBeNull();
  });

  it('sends the picked colour as the organization primary colour', () => {
    fillForm();
    fixture.componentInstance.primaryColor.set('#0b7285');
    submitForm();

    expect(create).toHaveBeenCalledWith(expect.objectContaining({ primaryColor: '#0b7285' }));
  });

  it('takes a colour previewed in the picker without pressing its save button', () => {
    fillForm();
    const picker = fixture.debugElement.query(By.directive(AccentPickerComponent));
    (picker.componentInstance as AccentPickerComponent).previewColor.emit('#10b981');
    submitForm();

    expect(create).toHaveBeenCalledWith(expect.objectContaining({ primaryColor: '#10b981' }));
  });

  it('does not require the Git link by default and always sends the choice', () => {
    expect(fixture.componentInstance.gitLinkRequired()).toBe(false);
    fillForm();
    submitForm();

    expect(create).toHaveBeenCalledWith(expect.objectContaining({ gitLinkRequired: false }));

    create.mockClear();
    fixture.componentInstance.gitLinkRequired.set(true);
    submitForm();

    expect(create).toHaveBeenCalledWith(expect.objectContaining({ gitLinkRequired: true }));
  });

  it('keeps the Git link switch with its help inside the organization data card', () => {
    const row = fixture.debugElement.query(By.css('.switch-row'));

    expect(row).not.toBeNull();
    expect(row.query(By.css('generic-switch'))).not.toBeNull();
    expect(row.query(By.css('app-help-hint'))).not.toBeNull();
    expect(
      (row.nativeElement as HTMLElement).closest('[aria-labelledby="data-title"]'),
    ).not.toBeNull();
  });

  it('leaves the primary colour out when none was picked', () => {
    fillForm();
    submitForm();

    expect(create.mock.calls[0][0]).not.toHaveProperty('primaryColor');
  });

  it('does not send an invalid hex colour', () => {
    fillForm();
    fixture.componentInstance.primaryColor.set('#12345');
    submitForm();

    expect(create).not.toHaveBeenCalled();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'El color tiene que ser un HEX válido',
    );
  });

  it('keeps the form and explains a duplicate slug or email conflict', () => {
    create.mockReturnValueOnce(
      throwError(
        () =>
          new ApiError(
            {
              type: '/errors/conflict',
              title: 'Conflict',
              status: 409,
              detail: 'duplicate organization or email',
              instance: '/api/users/platform/organizations',
              requestId: 'request-1',
            },
            null,
          ),
      ),
    );
    fillForm();
    submitForm();

    expect(toast.error).toHaveBeenCalledWith(
      expect.stringContaining('Ese identificador o email ya está en uso.'),
    );
    expect(navigate).not.toHaveBeenCalled();
    expect((fixture.nativeElement as HTMLElement).querySelector('form')).not.toBeNull();
    const fields = fixture.debugElement
      .queryAll(By.directive(GenericInput))
      .map(element => element.componentInstance as GenericInput);
    expect(fields[0]?.value()).toBe(' engineering ');
  });

  it('flags a name and an identifier that another organization already has, and does not create', () => {
    existing.set([{ ...createdOrganization, slug: 'engineering', name: 'ENGINEERING' }]);
    fillForm();
    submitForm();

    expect(create).not.toHaveBeenCalled();
    expect(fieldInputs()[0]?.error()).toBe(
      'Ya existe una organización con ese identificador (URL). Elegí otro.',
    );
    expect(fieldInputs()[1]?.error()).toBe(
      'Ya existe una organización con ese nombre. Elegí otro.',
    );
  });

  it('compares names ignoring case, accents and extra spaces', () => {
    existing.set([{ ...createdOrganization, slug: 'ingenieria', name: 'Ingeniería  Civil' }]);
    fixture.debugElement
      .queryAll(By.directive(GenericInput))[1]
      ?.triggerEventHandler('valueChange', ' ingenieria civil ');
    fixture.detectChanges();

    const page = fixture.componentInstance as unknown as {
      nameTaken: () => boolean;
      slugTaken: () => boolean;
    };
    expect(page.nameTaken()).toBe(true);
    expect(page.slugTaken()).toBe(false);
  });

  it('does not flag a name or identifier that nobody has', () => {
    existing.set([{ ...createdOrganization, slug: 'other', name: 'Other' }]);
    fillForm();
    submitForm();

    expect(create).toHaveBeenCalledTimes(1);
    expect(fieldInputs()[0]?.error()).toBe('');
    expect(fieldInputs()[1]?.error()).toBe('');
  });

  it('puts a 409 about a taken name or identifier on its own field', () => {
    create.mockReturnValueOnce(
      throwError(
        () =>
          new ApiError(
            {
              type: '/errors/organization-name-taken',
              title: 'Organization name taken',
              status: 409,
              detail: 'Another organization already has that name.',
              instance: '/api/users/platform/organizations',
              requestId: 'request-3',
              errors: [{ field: 'name', code: 'USERS_ORGANIZATION_NAME_TAKEN', params: {} }],
            },
            null,
          ),
      ),
    );
    fillForm();
    submitForm();

    expect(fieldInputs()[1]?.error()).toBe(
      'Ya existe una organización con ese nombre. Elegí otro.',
    );
    expect(fieldInputs()[0]?.error()).toBe('');
    expect(toast.error).toHaveBeenCalledWith('Revisá los campos marcados e intentá de nuevo.');
  });

  it('shows a permission message when the create action returns 403', () => {
    create.mockReturnValueOnce(
      throwError(
        () =>
          new ApiError(
            {
              type: '/errors/access-denied',
              title: 'Forbidden',
              status: 403,
              detail: 'denied',
              instance: '/api/users/platform/organizations',
              requestId: 'request-1',
            },
            'access-denied',
          ),
      ),
    );
    fillForm();
    submitForm();

    expect(toast.error).toHaveBeenCalledWith(
      expect.stringContaining('Tu cuenta no tiene el permiso necesario.'),
    );
  });

  it('does not send an invalid email and ties the validation message to the field', () => {
    const fields = fixture.debugElement
      .queryAll(By.directive(GenericInput))
      .map(element => element.componentInstance as GenericInput);
    fields[0]?.value.set('engineering');
    fields[1]?.value.set('Engineering');
    fields[2]?.value.set('not-an-email');
    fixture.detectChanges();
    submitForm();

    expect(create).not.toHaveBeenCalled();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Ingresá un email válido.',
    );
  });

  it('normalizes allowed domains added as individual list items', () => {
    fillForm();
    const addDomain = (): void => {
      Array.from(root().querySelectorAll('generic-button'))
        .find(button => button.textContent?.includes('Agregar dominio'))
        ?.dispatchEvent(new Event('click', { bubbles: true }));
      fixture.detectChanges();
    };
    fixture.componentInstance.allowedDomainDraft.set(' FRC.UTN.EDU.AR ');
    addDomain();
    fixture.componentInstance.allowedDomainDraft.set('engineering.example');
    addDomain();
    fixture.componentInstance.initialAdminEmail.set('usuario52@example.com');

    expect(root().textContent).toContain('frc.utn.edu.ar');
    expect(root().textContent).toContain('engineering.example');
    expect(fixture.componentInstance.allowedEmailDomains()).toEqual([
      'frc.utn.edu.ar',
      'engineering.example',
    ]);

    submitForm();

    expect(create).toHaveBeenCalledWith({
      slug: 'engineering',
      name: 'Engineering',
      initialAdminEmail: 'usuario52@example.com',
      allowedEmailDomains: ['frc.utn.edu.ar', 'engineering.example'],
      gitLinkRequired: false,
    });
  });

  it('rejects malformed and duplicate domain items', () => {
    fillForm();
    const addDomain = (): void => {
      Array.from(root().querySelectorAll('generic-button'))
        .find(button => button.textContent?.includes('Agregar dominio'))
        ?.dispatchEvent(new Event('click', { bubbles: true }));
      fixture.detectChanges();
    };
    fixture.componentInstance.allowedDomainDraft.set('*.example.edu');
    addDomain();

    expect(root().textContent).toContain(
      'Ingresá un dominio DNS válido sin @, por ejemplo frc.utn.edu.ar.',
    );
    fixture.componentInstance.allowedDomainDraft.set('example.edu');
    addDomain();
    fixture.componentInstance.allowedDomainDraft.set('EXAMPLE.EDU');
    addDomain();
    submitForm();

    expect(create).not.toHaveBeenCalled();
    expect(root().textContent).toContain('Ese dominio ya está en la lista.');
  });

  it('removes a domain chip before creation', () => {
    fillForm();
    fixture.componentInstance.allowedEmailDomains.set(['frc.utn.edu.ar']);
    fixture.detectChanges();
    const remove = root().querySelector('app-allowed-domain-list generic-button');
    expect(remove?.textContent?.trim()).toBe('');
    expect(remove?.getAttribute('title')).toContain('Quitar');
    expect(remove?.querySelector('button')?.getAttribute('aria-label')).toContain('Quitar');
    remove?.dispatchEvent(new Event('click', { bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.allowedEmailDomains()).toEqual([]);
    submitForm();

    expect(create).toHaveBeenCalledWith({
      slug: 'engineering',
      name: 'Engineering',
      initialAdminEmail: 'admin@example.com',
      allowedEmailDomains: [],
      gitLinkRequired: false,
    });
  });

  it('requires the first administrator email to match an allowed domain', () => {
    fillForm();
    fixture.componentInstance.allowedEmailDomains.set(['example.com']);
    const fields = fixture.debugElement
      .queryAll(By.directive(GenericInput))
      .map(element => element.componentInstance as GenericInput);
    fields[2]?.value.set('admin@other.example');
    fixture.detectChanges();
    submitForm();

    expect(create).not.toHaveBeenCalled();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'El email de la primera persona administradora debe usar uno de los dominios permitidos.',
    );
  });

  function fieldInputs(): GenericInput[] {
    return fixture.debugElement
      .queryAll(By.directive(GenericInput))
      .map(element => element.componentInstance as GenericInput);
  }

  it('lowercases the identifier while typing and sends it in lowercase', () => {
    fillForm();
    const slug = fixture.debugElement.queryAll(By.directive(GenericInput))[0];
    slug?.triggerEventHandler('valueChange', ' QUA ');
    fixture.detectChanges();
    submitForm();

    expect(create).toHaveBeenCalledWith(expect.objectContaining({ slug: 'qua' }));
  });

  it('validates the identifier with the backend rule and explains it', () => {
    fillForm();
    const slug = fixture.debugElement.queryAll(By.directive(GenericInput))[0];
    for (const invalid of ['ab', '-abc', 'a_bc', 'a'.repeat(41)]) {
      slug?.triggerEventHandler('valueChange', invalid);
      fixture.detectChanges();
      submitForm();
      expect(create).not.toHaveBeenCalled();
      expect(fieldInputs()[0]?.error()).toContain('entre 3 y 40 caracteres');
    }
  });

  it('maps a 400 errors[] item to its field instead of a generic message', () => {
    create.mockReturnValueOnce(
      throwError(
        () =>
          new ApiError(
            {
              type: '/errors/validation',
              title: 'Invalid request',
              status: 400,
              detail: 'slug: must match',
              instance: '/api/users/platform/organizations',
              requestId: 'request-2',
              errors: [
                { field: 'slug', code: 'VALIDATION_INVALID_FORMAT', params: {} },
                { field: 'initial_admin_email', code: 'VALIDATION_INVALID_FORMAT', params: {} },
              ],
            },
            null,
          ),
      ),
    );
    fillForm();
    submitForm();

    expect(fieldInputs()[0]?.error()).toContain('entre 3 y 40 caracteres');
    expect(fieldInputs()[2]?.error()).toBe('Ingresá un email válido.');
    expect(toast.error).toHaveBeenCalledWith('Revisá los campos marcados e intentá de nuevo.');
    fixture.debugElement
      .queryAll(By.directive(GenericInput))[0]
      ?.triggerEventHandler('valueChange', 'other');
    fixture.detectChanges();
    expect(fieldInputs()[0]?.error()).toBe('');
  });

  it('warns once the administrator email field is left outside the allowed domains', () => {
    fillForm();
    fixture.componentInstance.allowedEmailDomains.set(['example.com']);
    fieldInputs()[2]?.value.set('admin@other.example');
    fixture.debugElement
      .queryAll(By.directive(GenericInput))[2]
      ?.triggerEventHandler('focusout', {});
    fixture.detectChanges();

    expect(fieldInputs()[2]?.error()).toContain('debe usar uno de los dominios permitidos');
  });

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function picker(): OrganizationLogoPickerComponent {
    return fixture.debugElement.query(By.directive(OrganizationLogoPickerComponent))
      .componentInstance as OrganizationLogoPickerComponent;
  }

  function pickLogo(file = new File(['x'], 'logo.png', { type: 'image/png' })): void {
    picker().fileSelected.emit(file);
    fixture.detectChanges();
  }

  it('previews the picked logo locally and uploads it only on submit', () => {
    fillForm();
    fixture.componentInstance.displayName.set(' Ingeniería ');
    pickLogo();

    expect(uploadLogoFile).not.toHaveBeenCalled();
    const preview = root().querySelector('app-organization-brand-preview');
    expect(preview?.textContent).toContain('Ingeniería');
    expect(preview?.querySelector('img')?.getAttribute('src')).toBe('blob:logo');

    submitForm();

    expect(uploadLogoFile).toHaveBeenCalledOnce();
    const request = create.mock.calls[0][0] as CreatePlatformOrganizationRequest;
    expect(request.displayName).toBe('Ingeniería');
    expect(request.logoKey).toBe('logos/key-1');
    expect(request).not.toHaveProperty('logoUrl');
  });

  it('never uploads a logo that was replaced or removed before submit', () => {
    fillForm();
    pickLogo(new File(['a'], 'a.png', { type: 'image/png' }));
    const second = new File(['b'], 'b.png', { type: 'image/png' });
    pickLogo(second);
    expect(URL.revokeObjectURL).toHaveBeenCalledOnce();

    submitForm();

    expect(uploadLogoFile).toHaveBeenCalledOnce();
    expect(uploadLogoFile).toHaveBeenCalledWith(second);
  });

  it('omits branding when empty and falls back to the name in the preview', () => {
    fillForm();
    const preview = root().querySelector('app-organization-brand-preview');
    expect(preview?.textContent).toContain('Engineering');
    expect(preview?.querySelector('img')).toBeNull();

    submitForm();

    const request = create.mock.calls[0][0] as CreatePlatformOrganizationRequest;
    expect(request.displayName).toBeUndefined();
    expect(request.logoKey).toBeUndefined();
  });

  it('blocks a second submit while the logo is uploading', () => {
    const pending = new Subject<string>();
    uploadLogoFile.mockReturnValueOnce(pending);
    fillForm();
    pickLogo();
    submitForm();

    expect(picker().uploading()).toBe(true);
    submitForm();
    expect(uploadLogoFile).toHaveBeenCalledOnce();
    expect(create).not.toHaveBeenCalled();

    pending.next('logos/key-2');
    pending.complete();
    fixture.detectChanges();
    expect((create.mock.calls[0][0] as CreatePlatformOrganizationRequest).logoKey).toBe(
      'logos/key-2',
    );
    expect(picker().uploading()).toBe(false);
  });

  it('rejects a file of the wrong type or size without uploading it', () => {
    fillForm();
    pickLogo(new File(['x'], 'logo.svg', { type: 'image/svg+xml' }));
    expect(uploadLogoFile).not.toHaveBeenCalled();
    expect(root().textContent).toContain('JPG, PNG o WebP');

    const big = new File(['x'], 'logo.png', { type: 'image/png' });
    Object.defineProperty(big, 'size', { value: 21 * 1024 * 1024 });
    pickLogo(big);
    expect(uploadLogoFile).not.toHaveBeenCalled();
    expect(root().textContent).toContain('supera los 20 MB');
  });

  it('explains an upload failure at submit, keeps the form and does not create the organization', () => {
    uploadLogoFile.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
    fillForm();
    pickLogo();
    submitForm();
    fixture.detectChanges();

    expect(create).not.toHaveBeenCalled();
    expect(root().textContent).toContain('almacenamiento de imágenes no está disponible');
    expect(picker().uploading()).toBe(false);
    // Shown inline only: a toast would repeat the same message.
    expect(toast.error).not.toHaveBeenCalled();

    submitForm();
    fixture.detectChanges();
    expect(uploadLogoFile).toHaveBeenCalledTimes(2);
    expect(create).toHaveBeenCalledOnce();
    expect(root().textContent).not.toContain('almacenamiento de imágenes no está disponible');
  });

  it('stops reporting the logo as uploading once the upload ends, while the create request runs', () => {
    const creating = new Subject<PlatformOrganization>();
    create.mockReturnValueOnce(creating);
    fillForm();
    pickLogo();
    submitForm();
    fixture.detectChanges();

    expect(create).toHaveBeenCalledOnce();
    expect(picker().uploading()).toBe(false);
  });

  it('reuses the uploaded key when the create request fails and is retried', () => {
    create.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));
    fillForm();
    pickLogo();
    submitForm();
    submitForm();

    expect(uploadLogoFile).toHaveBeenCalledOnce();
    expect(create).toHaveBeenCalledTimes(2);
    expect((create.mock.calls[1][0] as CreatePlatformOrganizationRequest).logoKey).toBe(
      'logos/key-1',
    );
  });

  it('ignores an upload that finishes after the page was destroyed', () => {
    const pending = new Subject<string>();
    uploadLogoFile.mockReturnValueOnce(pending);
    fillForm();
    pickLogo();
    submitForm();
    fixture.destroy();

    pending.next('logos/late');

    expect(create).not.toHaveBeenCalled();
  });

  it('ignores a remove tap while the logo is uploading, so the logo is not re-written after it', () => {
    const pending = new Subject<string>();
    uploadLogoFile.mockReturnValueOnce(pending);
    fillForm();
    pickLogo();
    submitForm();
    picker().removed.emit();
    pending.next('logos/key-3');
    pending.complete();
    fixture.detectChanges();

    expect((create.mock.calls[0][0] as CreatePlatformOrganizationRequest).logoKey).toBe(
      'logos/key-3',
    );
    expect(root().querySelector('app-organization-brand-preview img')).not.toBeNull();
  });

  it('announces a ready logo, not an updated one, when the upload ends before the organization exists', () => {
    const pending = new Subject<string>();
    uploadLogoFile.mockReturnValueOnce(pending);
    create.mockReturnValueOnce(new Subject());
    fillForm();
    pickLogo();
    submitForm();
    pending.next('logos/key-4');
    pending.complete();
    fixture.detectChanges();

    const live = root().querySelector('[role="status"].tpi-sr-only')?.textContent ?? '';
    expect(live).toContain('El logo está listo');
    expect(live).not.toContain('quedó actualizado');
  });

  it('removing the logo drops the key and the preview', () => {
    fillForm();
    pickLogo();
    picker().removed.emit();
    fixture.detectChanges();

    expect(root().querySelector('app-organization-brand-preview img')).toBeNull();
    submitForm();
    expect(uploadLogoFile).not.toHaveBeenCalled();
    expect((create.mock.calls[0][0] as CreatePlatformOrganizationRequest).logoKey).toBeUndefined();
  });

  it('maps a 400 on logo_key to the logo error', () => {
    create.mockReturnValueOnce(
      throwError(
        () =>
          new ApiError(
            {
              type: '/errors/validation',
              title: 'Validation',
              status: 400,
              detail: 'invalid',
              instance: '/api/users/platform/organizations',
              requestId: 'request-2',
              errors: [{ field: 'logo_key', code: 'VALIDATION_INVALID_FORMAT' }],
            } as never,
            null,
          ),
      ),
    );
    fillForm();
    pickLogo();
    submitForm();

    expect(root().textContent).toContain('No pudimos aceptar esa imagen');
  });
});
