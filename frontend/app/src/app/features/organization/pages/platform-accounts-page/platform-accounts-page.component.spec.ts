import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpErrorResponse } from '@angular/common/http';
import { Observable, of, throwError } from 'rxjs';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { UserCapabilitiesService } from '../../../../core/services/user-capabilities.service';
import {
  PermissionPack,
  PlatformAccount,
  PlatformAccountInvitation,
  PlatformAccountPage,
} from '../../data-access/access-admin.models';
import { AccessAdminService } from '../../data-access/access-admin.service';
import { PlatformAccountsService } from '../../data-access/platform-accounts.service';
import { PlatformAccountsPageComponent } from './platform-accounts-page.component';

const sampleAccount: PlatformAccount = {
  id: 'account-1',
  email: 'operator@example.edu',
  role: 'ADMIN',
  status: 'ACTIVE',
  organizationId: null,
  createdAt: '2026-10-01T00:00:00Z',
};

const samplePage: PlatformAccountPage = {
  items: [sampleAccount],
  page: 0,
  size: 20,
  totalElements: 1,
  totalPages: 1,
};

const viewerPack: PermissionPack = {
  id: 'pack-viewer',
  key: 'PLATFORM_VIEWER',
  name: 'Solo lectura de plataforma',
  description: null,
  kind: 'SYSTEM',
  holderKind: 'PLATFORM',
  organizationId: null,
  copiedFromPackId: null,
  permissions: ['platform.organization.read'],
};

const superPack: PermissionPack = {
  ...viewerPack,
  id: 'pack-super',
  key: 'PLATFORM_SUPER_ADMIN',
  name: 'Superadministrador de plataforma',
  permissions: ['platform.organization.read', 'platform.account.write'],
};

/** A custom pack: the invitation does not offer it. */
const customPack: PermissionPack = {
  ...viewerPack,
  id: 'pack-custom',
  key: 'PLATFORM_SUPPORT',
  name: 'Soporte',
  kind: 'CUSTOM',
};

const sampleInvitation: PlatformAccountInvitation = {
  id: 'invitation-1',
  email: 'pending@example.edu',
  state: 'ISSUED',
  packIds: [],
  expiresAt: '2026-10-08T00:00:00Z',
  createdAt: '2026-10-01T00:00:00Z',
};

interface Internals {
  openInvite: () => void;
  invite: () => void;
  resendInvitation: (invitation: PlatformAccountInvitation) => void;
  revokeInvitation: (invitation: PlatformAccountInvitation) => void;
  runMenu: (account: PlatformAccount, item: { id: string; label: string }) => void;
  invitationMenuItems: () => { id: string; label: string; danger?: boolean; disabled?: boolean }[];
  runInvitationMenu: (
    invitation: PlatformAccountInvitation,
    item: { id: string; label: string },
  ) => void;
  confirmSuspend: () => void;
}

describe('PlatformAccountsPageComponent', () => {
  let fixture: ComponentFixture<PlatformAccountsPageComponent>;
  let invite: ReturnType<typeof vi.fn>;
  let resendInvitation: ReturnType<typeof vi.fn>;
  let revokeInvitation: ReturnType<typeof vi.fn>;
  let suspend: ReturnType<typeof vi.fn>;
  const toast = { success: vi.fn(), error: vi.fn(), info: vi.fn() };
  const canRead = signal(true);
  const canManage = signal(false);
  const canReadAccess = signal(true);
  const canManageAccess = signal(true);
  const resource = {
    value: signal<PlatformAccountPage | undefined>(samplePage),
    error: signal<unknown>(null),
    hasValue: signal(true),
    isLoading: signal(false),
    reload: vi.fn(),
  };
  const invitationsResource = {
    value: signal<readonly PlatformAccountInvitation[] | undefined>([]),
    error: signal<unknown>(null),
    hasValue: signal(true),
    isLoading: signal(false),
    reload: vi.fn(),
  };
  const catalogueResource = {
    value: signal<
      | readonly {
          code: string;
          label: string;
          description: string;
          scope: string;
          service: string;
        }[]
      | undefined
    >([
      {
        code: 'platform.organization.read',
        label: 'Ver organizaciones',
        description: '',
        scope: 'platform',
        service: 'users',
      },
    ]),
    error: signal<unknown>(null),
    hasValue: signal(true),
    isLoading: signal(false),
    reload: vi.fn(),
  };
  /** Permission codes the operator holds: what a pack may give is bounded by them. */
  const grantedCodes = new Set<string>();
  const packsResource = {
    value: signal<readonly PermissionPack[] | undefined>([superPack, viewerPack, customPack]),
    error: signal<unknown>(null),
    hasValue: signal(true),
    isLoading: signal(false),
    reload: vi.fn(),
  };

  beforeEach(() => {
    canRead.set(true);
    canManage.set(false);
    canReadAccess.set(true);
    canManageAccess.set(true);
    resource.value.set(samplePage);
    resource.error.set(null);
    resource.hasValue.set(true);
    resource.isLoading.set(false);
    resource.reload.mockClear();
    invitationsResource.value.set([]);
    invitationsResource.reload.mockClear();
    packsResource.value.set([superPack, viewerPack, customPack]);
    packsResource.error.set(null);
    packsResource.isLoading.set(false);
    packsResource.reload.mockClear();
    grantedCodes.clear();
    for (const pack of [superPack, viewerPack])
      pack.permissions.forEach(code => grantedCodes.add(code));
    toast.success.mockClear();
    toast.error.mockClear();
    invite = vi.fn(
      (body: {
        email: string;
        packIds: readonly string[];
      }): Observable<PlatformAccountInvitation> =>
        of({ ...sampleInvitation, email: body.email, packIds: body.packIds }),
    );
    resendInvitation = vi.fn((): Observable<void> => of(undefined));
    revokeInvitation = vi.fn((): Observable<void> => of(undefined));
    suspend = vi.fn((): Observable<void> => of(undefined));
    TestBed.configureTestingModule({
      imports: [PlatformAccountsPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: ToastService, useValue: toast },
        {
          provide: UserCapabilitiesService,
          useValue: {
            state: (): 'ready' => 'ready',
            has: (code: string): boolean => grantedCodes.has(code),
          },
        },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean =>
              capability === 'readPlatformAccounts'
                ? canRead()
                : capability === 'managePlatformAccounts'
                  ? canManage()
                  : capability === 'readPlatformAccess'
                    ? canReadAccess()
                    : capability === 'managePlatformAccess' && canManageAccess(),
          },
        },
        {
          provide: PlatformAccountsService,
          useValue: {
            all: vi.fn(() => resource),
            invitations: vi.fn(() => invitationsResource),
            invite,
            resendInvitation,
            revokeInvitation,
            suspend,
            reactivate: vi.fn((): Observable<void> => of(undefined)),
          },
        },
        {
          provide: AccessAdminService,
          useValue: {
            packs: vi.fn(() => packsResource),
            catalogue: vi.fn(() => catalogueResource),
          },
        },
      ],
    });
    fixture = TestBed.createComponent(PlatformAccountsPageComponent);
    fixture.detectChanges();
  });

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function internals(): Internals {
    return fixture.componentInstance as unknown as Internals;
  }

  it('renders platform accounts with status and an actions menu', () => {
    expect(root().textContent).toContain('operator@example.edu');
    expect(root().textContent).toContain('Activa');
    expect(root().querySelector('generic-dropdown')).not.toBeNull();
  });

  it('warns when the directory has more accounts than were read', () => {
    resource.value.set({ ...samplePage, totalPages: 60, totalElements: 6000 });
    fixture.detectChanges();

    expect(root().textContent).toContain('Lista incompleta');
  });

  it('does not warn when every account was read', () => {
    expect(root().textContent).not.toContain('Lista incompleta');
  });

  it('does not expose the invitation controls without the account write permission', () => {
    expect(root().querySelector('.toolbar-new')).toBeNull();
    expect(root().textContent).not.toContain('Nuevo usuario');
  });

  it('offers the invitation to those who can manage accounts', () => {
    canManage.set(true);
    fixture.detectChanges();

    expect(root().querySelector('.toolbar-new')).not.toBeNull();
  });

  it('asks for the email and one of two packs, never for a name or a password', () => {
    canManage.set(true);
    fixture.detectChanges();
    internals().openInvite();
    fixture.detectChanges();

    const form = root().ownerDocument.querySelector('#invite-account-form');
    expect(form?.querySelectorAll('generic-input')).toHaveLength(1);
    expect(form?.querySelector('input[type="email"]')).not.toBeNull();
    const radios = root().ownerDocument.querySelectorAll<HTMLInputElement>(
      'generic-radio-group input[type="radio"]',
    );
    expect(radios).toHaveLength(2);
    expect(root().ownerDocument.body.textContent).toContain('Solo lectura de plataforma');
    expect(root().ownerDocument.body.textContent).toContain('Superadministrador de plataforma');
    expect(root().ownerDocument.body.textContent).not.toContain('Soporte');
    expect(root().ownerDocument.body.textContent).not.toContain('Apellido');
  });

  it('starts on the read-only pack, so nobody is invited with nothing chosen', () => {
    canManage.set(true);
    fixture.detectChanges();
    internals().openInvite();
    fixture.detectChanges();

    const checked = root().ownerDocument.querySelector<HTMLInputElement>(
      'generic-radio-group input[type="radio"]:checked',
    );
    expect(fixture.componentInstance.selectedPackId()).toBeNull();
    expect(checked?.value).toBe('pack-viewer');
  });

  it('explains what the chosen pack includes in a collapsible, with the catalogue names', () => {
    canManage.set(true);
    fixture.detectChanges();
    internals().openInvite();
    fixture.detectChanges();

    const form = root().ownerDocument.querySelector('#invite-account-form');
    const disclosure = form?.querySelector('generic-disclosure');
    expect(disclosure).not.toBeNull();
    expect(disclosure?.textContent).toContain('Qué permisos incluye');
    expect(disclosure?.textContent).toContain('Ver organizaciones');
  });

  it('invites with the read-only pack when nothing else is chosen', () => {
    canManage.set(true);
    fixture.detectChanges();
    internals().openInvite();
    fixture.componentInstance.email.set(' new@example.edu ');
    fixture.detectChanges();
    internals().invite();
    fixture.detectChanges();

    expect(invite).toHaveBeenCalledWith({ email: 'new@example.edu', packIds: ['pack-viewer'] });
    expect(fixture.componentInstance.inviteOpen()).toBe(false);
    expect(toast.success).toHaveBeenCalledOnce();
    expect(invitationsResource.reload).toHaveBeenCalledOnce();
  });

  it('invites with the super administrator pack when the operator picks it', () => {
    canManage.set(true);
    fixture.detectChanges();
    internals().openInvite();
    fixture.componentInstance.email.set('new@example.edu');
    fixture.componentInstance.selectedPackId.set('pack-super');
    fixture.detectChanges();
    internals().invite();

    expect(invite).toHaveBeenCalledWith({ email: 'new@example.edu', packIds: ['pack-super'] });
  });

  it('disables the pack the operator could not give away', () => {
    grantedCodes.delete('platform.account.write');
    canManage.set(true);
    fixture.detectChanges();
    internals().openInvite();
    fixture.detectChanges();

    const radios = [
      ...root().ownerDocument.querySelectorAll<HTMLInputElement>(
        'generic-radio-group input[type="radio"]',
      ),
    ];
    expect(radios.find(radio => radio.value === 'pack-super')?.disabled).toBe(true);
    expect(radios.find(radio => radio.value === 'pack-viewer')?.disabled).toBe(false);
  });

  it('never picks for the operator a pack they could not give away', () => {
    grantedCodes.clear();
    canManage.set(true);
    fixture.detectChanges();
    internals().openInvite();
    fixture.componentInstance.email.set('new@example.edu');
    fixture.detectChanges();
    internals().invite();

    expect(invite).toHaveBeenCalledWith({ email: 'new@example.edu', packIds: [] });
  });

  it('does not send while the packs are still loading', () => {
    packsResource.value.set(undefined);
    packsResource.isLoading.set(true);
    canManage.set(true);
    fixture.detectChanges();
    internals().openInvite();
    fixture.componentInstance.email.set('new@example.edu');
    fixture.detectChanges();

    const buttons = root().ownerDocument.querySelectorAll<HTMLButtonElement>('.actions button');
    expect(buttons[buttons.length - 1].disabled).toBe(true);
    internals().invite();
    expect(invite).not.toHaveBeenCalled();
  });

  it('says the packs failed and offers a retry instead of inviting with the read-only one', () => {
    packsResource.value.set(undefined);
    packsResource.error.set(new Error('boom'));
    canManage.set(true);
    fixture.detectChanges();
    internals().openInvite();
    fixture.componentInstance.email.set('new@example.edu');
    fixture.detectChanges();

    const callout = root().ownerDocument.querySelector('generic-callout[tone="danger"]');
    expect(callout?.textContent).toContain('No pudimos cargar los permisos');
    internals().invite();
    expect(invite).not.toHaveBeenCalled();
    callout?.querySelector('button')?.click();
    expect(packsResource.reload).toHaveBeenCalledOnce();
  });

  it('sends no pack when the packs are not there, and the backend gives the read-only one', () => {
    packsResource.value.set(undefined);
    canManage.set(true);
    fixture.detectChanges();
    internals().openInvite();
    fixture.componentInstance.email.set('new@example.edu');
    fixture.detectChanges();
    internals().invite();

    expect(invite).toHaveBeenCalledWith({ email: 'new@example.edu', packIds: [] });
  });

  it('offers no pack to who can read access but not change it, and the backend picks the read-only one', () => {
    canManage.set(true);
    canManageAccess.set(false);
    fixture.detectChanges();
    internals().openInvite();
    fixture.componentInstance.email.set('new@example.edu');
    fixture.detectChanges();

    expect(root().ownerDocument.querySelector('generic-radio-group')).toBeNull();
    internals().invite();

    expect(invite).toHaveBeenCalledWith({ email: 'new@example.edu', packIds: [] });
  });

  it('sends the invitation when the button of the drawer is pressed', () => {
    canManage.set(true);
    fixture.detectChanges();
    internals().openInvite();
    fixture.componentInstance.email.set('new@example.edu');
    fixture.detectChanges();

    const buttons = root().ownerDocument.querySelectorAll<HTMLElement>('.actions button');
    buttons[buttons.length - 1].click();

    expect(invite).toHaveBeenCalledWith({ email: 'new@example.edu', packIds: ['pack-viewer'] });
  });

  it('does not invite with an invalid email', () => {
    canManage.set(true);
    fixture.detectChanges();
    internals().openInvite();
    fixture.componentInstance.email.set('not-an-email');
    internals().invite();

    expect(invite).not.toHaveBeenCalled();
    expect(fixture.componentInstance.formSubmitted()).toBe(true);
  });

  it('starts every invitation on the read-only pack again', () => {
    canManage.set(true);
    fixture.detectChanges();
    internals().openInvite();
    fixture.componentInstance.selectedPackId.set('pack-super');
    internals().openInvite();

    expect(fixture.componentInstance.selectedPackId()).toBeNull();
  });

  it('lists the pending invitations and resends or revokes them', () => {
    canManage.set(true);
    invitationsResource.value.set([sampleInvitation]);
    fixture.detectChanges();

    expect(root().textContent).toContain('pending@example.edu');
    // The kit gives every row its own `listitem` role, so the list is announced with its items.
    expect(root().querySelectorAll('.invitation-list > [role="listitem"]')).toHaveLength(1);
    // The list sits in a card and shows when each invitation was sent and when it expires.
    expect(root().querySelector('.invitations generic-card .invitation-list')).not.toBeNull();
    expect(root().querySelector('.invitation-list')?.textContent).toContain('Enviada:');
    expect(root().querySelector('.invitation-list')?.textContent).toContain('Vence:');

    internals().resendInvitation(sampleInvitation);
    expect(resendInvitation).toHaveBeenCalledWith('invitation-1');
    internals().revokeInvitation(sampleInvitation);
    expect(revokeInvitation).toHaveBeenCalledWith('invitation-1');
    expect(invitationsResource.reload).toHaveBeenCalledTimes(2);
  });

  it('offers resend and revoke in the menu of each invitation, revoke marked as dangerous', () => {
    canManage.set(true);
    invitationsResource.value.set([sampleInvitation]);
    fixture.detectChanges();

    expect(root().querySelectorAll('.invitation-list generic-dropdown')).toHaveLength(1);
    expect(internals().invitationMenuItems()).toEqual([
      { id: 'resend', label: 'Reenviar', disabled: false },
      { id: 'revoke', label: 'Revocar', danger: true, disabled: false },
    ]);

    internals().runInvitationMenu(sampleInvitation, { id: 'resend', label: 'Reenviar' });
    expect(resendInvitation).toHaveBeenCalledWith('invitation-1');
    internals().runInvitationMenu(sampleInvitation, { id: 'revoke', label: 'Revocar' });
    expect(revokeInvitation).toHaveBeenCalledWith('invitation-1');
  });

  it('says an invitation is no longer valid when revoking it finds it used or expired', () => {
    canManage.set(true);
    revokeInvitation.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
    internals().revokeInvitation(sampleInvitation);

    expect(toast.error).toHaveBeenCalledWith(
      'Esta invitación ya no está vigente: se usó, se revocó o venció.',
    );
    expect(invitationsResource.reload).toHaveBeenCalledOnce();
  });

  it('names the failed action instead of the sending error when resending fails', () => {
    canManage.set(true);
    resendInvitation.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
    internals().resendInvitation(sampleInvitation);

    expect(toast.error).toHaveBeenCalledWith(
      'No pudimos reenviar la invitación. Intentá de nuevo en unos minutos.',
    );
  });

  it('hides the pending invitation actions from those who cannot manage accounts', () => {
    invitationsResource.value.set([sampleInvitation]);
    fixture.detectChanges();

    expect(root().textContent).toContain('pending@example.edu');
    expect(root().querySelector('.invitation-list generic-dropdown')).toBeNull();
  });

  it('asks before suspending an account and reloads the directory afterwards', () => {
    canManage.set(true);
    fixture.detectChanges();

    internals().runMenu(sampleAccount, { id: 'status', label: 'Suspender cuenta' });
    fixture.detectChanges();

    expect(fixture.componentInstance.suspendConfirmationOpen()).toBe(true);
    expect(suspend).not.toHaveBeenCalled();

    internals().confirmSuspend();
    fixture.detectChanges();

    expect(suspend).toHaveBeenCalledWith('account-1');
    expect(toast.success).toHaveBeenCalledOnce();
    expect(resource.reload).toHaveBeenCalledOnce();
  });
});
