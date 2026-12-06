import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericDisclosure,
  GenericDrawer,
  GenericDropdown,
  GenericEmptyState,
  GenericFilterChips,
  GenericInput,
  GenericListItem,
  GenericRadioGroup,
  GenericSearchField,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
} from '@2026-p4-fe/ui';
import type {
  GenericMenuItem,
  GenericRadioOption,
  GenericFilterChipOption,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { LocalDateTimePipe } from '../../../../core/format/local-date.pipes';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { HelpHintBesideTitleDirective } from '../../../../core/ui/help-hint/help-hint-beside-title.directive';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { ApiError, httpStatusOf } from '../../../../core/models/problem-details.model';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { UserCapabilitiesService } from '../../../../core/services/user-capabilities.service';
import { latched } from '../../data-access/latched-permission';
import {
  PermissionPack,
  PlatformAccount,
  PlatformAccountInvitation,
} from '../../data-access/access-admin.models';
import { AccessAdminService } from '../../data-access/access-admin.service';
import { isIncomplete } from '../../data-access/read-all-items';
import { PlatformAccountsService } from '../../data-access/platform-accounts.service';

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
/** Same limit as `PlatformAccountInviteRequest` in Users. */
const EMAIL_MAX_LENGTH = 255;
/** The two packs an invitation chooses between, the one that only looks first. */
const INVITE_PACK_KEYS = ['PLATFORM_VIEWER', 'PLATFORM_SUPER_ADMIN'] as const;

function inviteErrorKey(error: unknown): string {
  if (!(error instanceof ApiError)) return 'organization.platformAccounts.inviteError';
  switch (error.slug) {
    case 'duplicate-email':
    case 'already-registered':
      return 'organization.platformAccounts.duplicateEmail';
    case 'access-denied':
      return 'organization.platform.forbiddenDescription';
    default:
      return 'organization.platformAccounts.inviteError';
  }
}

/** Resending or revoking fails on its own terms: the invitation may have been used, revoked or expired. */
function invitationErrorKey(error: unknown, action: 'resend' | 'revoke'): string {
  if (error instanceof ApiError && error.slug === 'access-denied') {
    return 'organization.platform.forbiddenDescription';
  }
  const status = httpStatusOf(error);
  if (status === 404 || status === 409 || status === 410) {
    return 'organization.platformAccounts.invitations.gone';
  }
  return action === 'resend'
    ? 'organization.platformAccounts.invitations.resendError'
    : 'organization.platformAccounts.invitations.revokeError';
}

function lifecycleErrorKey(error: unknown): string {
  if (!(error instanceof ApiError)) return 'organization.platformAccounts.lifecycleError';
  switch (error.slug) {
    case 'last-admin':
      return 'organization.platformAccounts.lastAdmin';
    case 'access-denied':
      return 'organization.platform.forbiddenDescription';
    default:
      return 'organization.platformAccounts.lifecycleError';
  }
}

/** Platform account directory, invitations to register and lifecycle controls. */
@Component({
  selector: 'app-platform-accounts-page',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericDisclosure,
    GenericDrawer,
    GenericDropdown,
    GenericEmptyState,
    GenericSearchField,
    GenericFilterChips,
    GenericInput,
    GenericListItem,
    GenericRadioGroup,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    HelpHintBesideTitleDirective,
    HelpHintComponent,
    LocalDateTimePipe,
    PageComponent,
    TPipe,
    OverlayFocusDirective,
  ],
  templateUrl: './platform-accounts-page.component.html',
  styleUrl: './platform-accounts-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlatformAccountsPageComponent {
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly permissions = inject(PermissionsService);
  private readonly accountsService = inject(PlatformAccountsService);
  private readonly accessAdmin = inject(AccessAdminService);
  private readonly capabilities = inject(UserCapabilitiesService);
  private readonly toast = inject(ToastService);

  readonly pageSize = persistedPageSize(PAGE_SIZE.list);
  readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;
  readonly inviteOpen = signal(false);
  readonly email = signal('');
  /** What the operator chose; until then the read-only pack is the one in force. */
  readonly selectedPackId = signal<string | null>(null);
  readonly formSubmitted = signal(false);
  readonly inviting = signal(false);
  readonly mutatingInvitationId = signal<string | null>(null);
  readonly mutatingAccountId = signal<string | null>(null);
  readonly suspendTarget = signal<PlatformAccount | null>(null);
  readonly suspendConfirmationOpen = signal(false);

  protected readonly canRead = latched(() => this.permissions.can('readPlatformAccounts'));
  protected readonly canManage = latched(() => this.permissions.can('managePlatformAccounts'));
  protected readonly canReadAccess = latched(() => this.permissions.can('readPlatformAccess'));
  /** Giving a pack needs this permission in the backend; reading the packs alone is not enough. */
  protected readonly canManageAccess = latched(() => this.permissions.can('managePlatformAccess'));
  protected readonly emailError = computed(() => {
    const email = this.email().trim();
    if (!email) return this.i18n.t('organization.platformAccounts.emailInvalid');
    if (email.length > EMAIL_MAX_LENGTH) {
      return this.i18n.t('organization.platformAccounts.emailTooLong');
    }
    return EMAIL_PATTERN.test(email)
      ? ''
      : this.i18n.t('organization.platformAccounts.emailInvalid');
  });
  /**
   * Platform packs the invitation can carry. Only who can change access picks one; anyone else
   * invites without a pack and the backend gives the new account the read-only one. A failed read
   * shows a callout with a retry and holds the invitation (packsFailed).
   */
  protected readonly packs = this.accessAdmin.packs(() =>
    this.canReadAccess() && this.canManageAccess() ? 'platform' : undefined,
  );
  protected readonly platformPacks = computed(() =>
    (this.packs.value() ?? []).filter(pack => (pack.holderKind ?? '').toUpperCase() === 'PLATFORM'),
  );
  /** The packs the invitation offers: look only, or everything. */
  protected readonly invitePacks = computed(() =>
    INVITE_PACK_KEYS.flatMap(key => this.platformPacks().filter(pack => pack.key === key)),
  );
  /** The read-only pack first; a pack the operator cannot give is never picked for them. */
  protected readonly effectivePackId = computed(
    () => this.selectedPackId() ?? this.invitePacks().find(pack => this.canGive(pack))?.id ?? null,
  );
  /** While the packs load or after they fail, sending would silently fall back to the read-only one. */
  protected readonly packsLoading = computed(
    () => this.canReadAccess() && this.canManageAccess() && this.packs.isLoading(),
  );
  protected readonly packsFailed = computed(
    () => this.canReadAccess() && this.canManageAccess() && this.packs.error() != null,
  );
  protected readonly selectedPack = computed(
    () => this.invitePacks().find(pack => pack.id === this.effectivePackId()) ?? null,
  );
  protected readonly packOptions = computed<GenericRadioOption[]>(() =>
    this.invitePacks().map(pack => ({
      value: pack.id,
      label: this.packName(pack),
      disabled: !this.canGive(pack),
    })),
  );
  /** Names the permissions a pack includes, so the picker says what each pack gives. */
  protected readonly catalogue = this.accessAdmin.catalogue(() =>
    this.canReadAccess() && this.canManageAccess() ? 'platform' : undefined,
  );
  private readonly permissionNames = computed(() => {
    const english = this.i18n.lang() === 'en';
    return new Map(
      (this.catalogue.value() ?? []).map(item => {
        const labelEn = english ? item.labelEn?.trim() : undefined;
        return [item.code, labelEn?.length ? labelEn : item.label] as const;
      }),
    );
  });
  protected readonly invitationsResource = this.accountsService.invitations(() => this.canRead());
  protected readonly invitations = computed(() => this.invitationsResource.value() ?? []);
  /** Quiet: the page shows a failed read in its own error state, with a retry. */
  protected readonly page = this.accountsService.all(() => this.canRead(), { quiet: true });
  protected readonly items = computed(() => this.page.value()?.items ?? []);
  /** More rows exist than the screen could read: it says so instead of showing a partial list as whole. */
  protected readonly incomplete = computed(() => isIncomplete(this.page.value()));
  protected readonly incompleteDescription = computed(() =>
    this.i18n.t('organization.platform.incompleteDescription', {
      shown: this.items().length,
      total: this.page.value()?.totalElements ?? 0,
    }),
  );
  protected readonly query = signal('');
  protected readonly statusFilter = signal<string[]>([]);
  protected readonly statusOptions = computed<GenericFilterChipOption[]>(() => [
    { value: 'ACTIVE', label: this.i18n.t('organization.platform.filters.active') },
    { value: 'SUSPENDED', label: this.i18n.t('organization.platform.filters.suspended') },
  ]);
  /** Search and status filter run here, over every row read: the API filters nothing. */
  private readonly visibleItems = computed(() => {
    const text = this.query().trim().toLowerCase();
    const status = this.statusFilter();
    return this.items().filter(
      account =>
        (status.length === 0 || status.includes(account.status)) &&
        (!text || account.email.toLowerCase().includes(text)),
    );
  });

  protected readonly columns = computed<GenericTableColumn[]>(() => [
    {
      key: 'email',
      header: this.i18n.t('organization.platformAccounts.table.email'),
      sortable: true,
    },
    {
      key: 'status',
      header: this.i18n.t('organization.platformAccounts.table.status'),
      sortable: true,
    },
    {
      key: 'createdAt',
      header: this.i18n.t('organization.platformAccounts.table.createdAt'),
      sortable: true,
    },
    {
      key: 'actions',
      header: this.i18n.t('organization.permissions.table.actions'),
      align: 'right',
    },
  ]);
  protected readonly rows = computed<GenericTableRow[]>(() =>
    this.visibleItems().map(account => ({
      id: account.id,
      email: account.email,
      status: this.statusLabel(account),
      active: account.status === 'ACTIVE',
      createdAt: account.createdAt,
      actions: '',
    })),
  );
  protected readonly suspendTitle = computed(() =>
    this.i18n.t('organization.platformAccounts.suspendConfirmTitle', {
      name: this.suspendTarget()?.email ?? '',
    }),
  );

  protected accountFromRow(row: GenericTableRow): PlatformAccount | null {
    const id = row['id'];
    return this.items().find(account => account.id === id) ?? null;
  }

  protected menuItems(account: PlatformAccount): GenericMenuItem[] {
    const items: GenericMenuItem[] = [];
    if (this.canReadAccess()) {
      items.push({
        id: 'access',
        label: this.i18n.t('organization.platformAccounts.manageAccess'),
      });
    }
    if (this.canManage()) {
      const active = account.status === 'ACTIVE';
      items.push({
        id: 'status',
        label: this.i18n.t(
          active
            ? 'organization.platformAccounts.suspendAction'
            : 'organization.platformAccounts.reactivateAction',
        ),
        danger: active,
        disabled: this.mutatingAccountId() !== null,
      });
    }
    return items;
  }

  protected invitationMenuItems(): GenericMenuItem[] {
    const disabled = this.mutatingInvitationId() !== null;
    return [
      {
        id: 'resend',
        label: this.i18n.t('organization.platformAccounts.invitations.resend'),
        disabled,
      },
      {
        id: 'revoke',
        label: this.i18n.t('organization.platformAccounts.invitations.revoke'),
        danger: true,
        disabled,
      },
    ];
  }

  protected invitationMenuLabel(invitation: PlatformAccountInvitation): string {
    return this.i18n.t('organization.permissions.view.actionsFor', { name: invitation.email });
  }

  protected runInvitationMenu(invitation: PlatformAccountInvitation, item: GenericMenuItem): void {
    if (item.id === 'resend') this.resendInvitation(invitation);
    else if (item.id === 'revoke') this.revokeInvitation(invitation);
  }

  protected menuLabel(account: PlatformAccount): string {
    return this.i18n.t('organization.permissions.view.actionsFor', { name: account.email });
  }

  protected runMenu(account: PlatformAccount, item: GenericMenuItem): void {
    if (item.id === 'access') {
      void this.router.navigate(['/platform/accounts', account.id, 'access']);
    } else if (item.id === 'status') {
      this.requestStatusChange(account);
    }
  }

  protected openInvite(): void {
    this.formSubmitted.set(false);
    this.touchedFields.set([]);
    this.email.set('');
    this.selectedPackId.set(null);
    this.inviteOpen.set(true);
  }

  protected closeInvite(open: boolean): void {
    if (open) return;
    this.inviteOpen.set(false);
  }

  protected invite(event?: Event): void {
    event?.preventDefault();
    this.formSubmitted.set(true);
    const email = this.email().trim();
    if (
      email.length > EMAIL_MAX_LENGTH ||
      !EMAIL_PATTERN.test(email) ||
      !this.canManage() ||
      this.inviting() ||
      this.packsLoading() ||
      this.packsFailed()
    ) {
      return;
    }

    this.inviting.set(true);
    const packId = this.canManageAccess() ? this.effectivePackId() : null;
    this.accountsService.invite({ email, packIds: packId ? [packId] : [] }).subscribe({
      next: invitation => {
        this.inviting.set(false);
        this.inviteOpen.set(false);
        this.toast.success(
          this.i18n.t('organization.platformAccounts.invitedToast', { email: invitation.email }),
        );
        this.invitationsResource.reload();
      },
      error: (error: unknown) => {
        this.inviting.set(false);
        this.toast.error(this.i18n.t(inviteErrorKey(error)));
      },
    });
  }

  /** Nobody gives more than they hold; the backend refuses it too. */
  private canGive(pack: PermissionPack): boolean {
    return pack.permissions.every(code => this.capabilities.has(code));
  }

  protected packName(pack: PermissionPack): string {
    const localized = this.i18n.lang() === 'en' ? pack.nameEn?.trim() : pack.nameEs?.trim();
    if (localized?.length) return localized;
    const name = pack.name.trim();
    return name.length ? name : this.i18n.t('organization.permissions.packNameUnavailable');
  }

  /** What a pack is for, in the language of the screen. */
  protected packDescription(pack: PermissionPack): string {
    const localized =
      this.i18n.lang() === 'en' ? pack.descriptionEn?.trim() : pack.descriptionEs?.trim();
    return localized?.length ? localized : (pack.description?.trim() ?? '');
  }

  /** The catalogue name of a permission; the code itself while the catalogue is not there. */
  protected permissionLabel(code: string): string {
    return this.permissionNames().get(code) ?? code;
  }

  protected resendInvitation(invitation: PlatformAccountInvitation): void {
    this.mutateInvitation(
      invitation,
      this.accountsService.resendInvitation(invitation.id),
      'organization.platformAccounts.invitations.resent',
      'resend',
    );
  }

  protected revokeInvitation(invitation: PlatformAccountInvitation): void {
    this.mutateInvitation(
      invitation,
      this.accountsService.revokeInvitation(invitation.id),
      'organization.platformAccounts.invitations.revoked',
      'revoke',
    );
  }

  private mutateInvitation(
    invitation: PlatformAccountInvitation,
    action: ReturnType<PlatformAccountsService['resendInvitation']>,
    successKey: string,
    kind: 'resend' | 'revoke',
  ): void {
    if (!this.canManage() || this.mutatingInvitationId()) return;
    this.mutatingInvitationId.set(invitation.id);
    action.subscribe({
      next: () => {
        this.mutatingInvitationId.set(null);
        this.toast.success(this.i18n.t(successKey, { email: invitation.email }));
        this.invitationsResource.reload();
      },
      error: (error: unknown) => {
        this.mutatingInvitationId.set(null);
        this.toast.error(this.i18n.t(invitationErrorKey(error, kind)));
        this.invitationsResource.reload();
      },
    });
  }

  /** Suspending revokes access, so it asks first; reactivating is harmless and applies at once. */
  protected requestStatusChange(account: PlatformAccount): void {
    if (account.status !== 'ACTIVE') {
      this.changeStatus(account);
      return;
    }
    this.suspendTarget.set(account);
    this.suspendConfirmationOpen.set(true);
  }

  protected confirmSuspend(): void {
    const account = this.suspendTarget();
    this.suspendConfirmationOpen.set(false);
    this.suspendTarget.set(null);
    if (account) this.changeStatus(account);
  }

  protected changeStatus(account: PlatformAccount): void {
    if (!this.canManage() || this.mutatingAccountId()) return;
    const isActive = account.status === 'ACTIVE';
    this.mutatingAccountId.set(account.id);
    const action = isActive
      ? this.accountsService.suspend(account.id)
      : this.accountsService.reactivate(account.id);
    action.subscribe({
      next: () => {
        this.mutatingAccountId.set(null);
        this.toast.success(
          this.i18n.t(
            isActive
              ? 'organization.platformAccounts.suspendSuccess'
              : 'organization.platformAccounts.reactivateSuccess',
          ),
        );
        this.page.reload();
      },
      error: (error: unknown) => {
        this.mutatingAccountId.set(null);
        this.toast.error(this.i18n.t(lifecycleErrorKey(error)));
      },
    });
  }

  protected statusLabel(account: PlatformAccount): string {
    return this.i18n.t(
      account.status === 'ACTIVE'
        ? 'organization.platformAccounts.status.active'
        : 'organization.platformAccounts.status.suspended',
    );
  }

  private readonly touchedFields = signal<readonly string[]>([]);

  /** A field reports its error once it was left, or after the first save attempt. */
  protected shows(field: string): boolean {
    return this.formSubmitted() || this.touchedFields().includes(field);
  }

  protected touch(field: string): void {
    if (!this.touchedFields().includes(field)) this.touchedFields.update(list => [...list, field]);
  }

  protected readonly hasFilters = computed(
    () => this.query().trim() !== '' || this.statusFilter().length > 0,
  );

  protected clearFilters(): void {
    this.query.set('');
    this.statusFilter.set([]);
  }

  protected retry(): void {
    this.page.reload();
  }
}
