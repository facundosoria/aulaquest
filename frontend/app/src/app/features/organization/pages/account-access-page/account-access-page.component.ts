import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { toSignal } from '@angular/core/rxjs-interop';

import { concatMap, from, Observable, toArray } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericConfirmModal,
  GenericDropdown,
  GenericEmptyState,
  GenericIcon,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import type { GenericMenuItem } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { ApiError } from '../../../../core/models/problem-details.model';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import type {
  AccessScope,
  PermissionPack,
  PermissionRole,
} from '../../data-access/access-admin.models';
import { SaveBarComponent } from '../../ui/save-bar/save-bar.component';
import { latched } from '../../data-access/latched-permission';
import { AccessAdminService } from '../../data-access/access-admin.service';
import { PlatformAccountsService } from '../../data-access/platform-accounts.service';
import { ORGANIZATION_HELP_TOPICS } from '../../help-topics';
import {
  PermissionBrowserComponent,
  PermissionBrowserItem,
  PermissionToggle,
} from '../../ui/permission-browser/permission-browser.component';

function accessErrorKey(error: unknown): string {
  if (!(error instanceof ApiError)) return 'organization.permissions.errors.generic';
  switch (error.slug) {
    case 'permission-escalation':
      return 'organization.permissions.errors.escalation';
    case 'permission-conflict':
      return 'organization.permissions.errors.conflict';
    case 'permission-wrong-scope':
      return 'organization.permissions.errors.wrongScope';
    case 'unknown-permission':
      return 'organization.permissions.errors.unknownPermission';
    case 'last-org-admin':
      return 'organization.permissions.errors.lastOrgAdmin';
    case 'last-admin':
      return 'organization.permissions.errors.lastAdmin';
    case 'access-denied':
      return 'organization.permissions.errors.denied';
    default:
      return 'organization.permissions.errors.generic';
  }
}

function toCamel(value: string): string {
  return value.replace(/[-_ ]+([a-z0-9])/gi, (_, char: string) => char.toUpperCase());
}

/**
 * Permissions of one account: its packs, and one checkbox per permission. A change that differs
 * from what the packs give is saved at once as a manual exception of this account.
 */
@Component({
  selector: 'app-account-access-page',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericConfirmModal,
    GenericEmptyState,
    GenericIcon,
    GenericDropdown,
    GenericSkeleton,
    HelpHintComponent,
    PageComponent,
    PermissionBrowserComponent,
    SaveBarComponent,
    TPipe,
  ],
  templateUrl: './account-access-page.component.html',
  styleUrl: './account-access-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AccountAccessPageComponent {
  protected readonly help = ORGANIZATION_HELP_TOPICS;
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly permissions = inject(PermissionsService);
  private readonly service = inject(AccessAdminService);
  private readonly platformAccounts = inject(PlatformAccountsService);
  private readonly toast = inject(ToastService);
  private readonly routeParams = toSignal(this.route.paramMap, {
    initialValue: this.route.snapshot.paramMap,
  });

  protected readonly scope: AccessScope =
    this.route.snapshot.data['scope'] === 'platform' ? 'platform' : 'organization';
  protected readonly accountId = computed(
    () => this.routeParams().get('id') ?? this.routeParams().get('accountId') ?? undefined,
  );
  protected readonly onlyExceptions = signal(false);
  protected readonly mutating = signal(false);
  protected readonly removeTarget = signal<PermissionPack | null>(null);
  protected readonly removeConfirmationOpen = signal(false);

  protected readonly canRead = latched(() =>
    this.permissions.can(
      this.scope === 'platform' ? 'readPlatformAccess' : 'readOrganizationAccess',
    ),
  );
  protected readonly canManage = latched(() =>
    this.permissions.can(
      this.scope === 'platform' ? 'managePlatformAccess' : 'manageOrganizationAccess',
    ),
  );
  private readonly canReadAccounts = latched(() => this.permissions.can('readPlatformAccounts'));
  protected readonly access = this.service.accountAccess(
    () => this.scope,
    () => this.accountId(),
  );
  protected readonly effective = this.service.effectivePermissions(
    () => this.scope,
    () => this.accountId(),
  );
  protected readonly catalogue = this.service.catalogue(() => this.scope);
  /** Only feeds «Agregar pack»: a failed read shows a callout with a retry over the editor. */
  protected readonly packs = this.service.packs(() => this.scope);
  /** Role whose base pack the account gets, when that role belongs to this scope. */
  private readonly baseRole = computed(() => {
    const role = this.access.value()?.account?.role;
    return role && this.roleBelongsToScope(role) ? role : undefined;
  });
  /** A failed base pack stops the editor with an error and a retry (loadFailed). */
  protected readonly rolePack = this.service.rolePack(
    () => this.scope,
    () => this.baseRole(),
  );
  /**
   * The editor needs the effective permissions and the base pack as much as the account itself: a
   * missing one would read as an empty list and show or save wrong checkboxes. Until all of them
   * arrive the screen waits, and when one fails it says so instead of editing.
   */
  protected readonly loading = computed(
    () =>
      !this.access.hasValue() ||
      !this.catalogue.hasValue() ||
      !this.effective.hasValue() ||
      (!!this.baseRole() && !this.rolePack.hasValue()),
  );
  protected readonly loadFailed = computed(
    () =>
      !!this.access.error() ||
      !!this.catalogue.error() ||
      !!this.effective.error() ||
      (!!this.baseRole() && !!this.rolePack.error()),
  );
  private readonly platformAccountsPage = this.platformAccounts.all(
    () => this.scope === 'platform' && this.canReadAccounts(),
  );

  protected readonly scopedCatalogue = computed(() =>
    (this.catalogue.value() ?? []).filter(item => item.scope.toLowerCase() === this.scope),
  );
  protected readonly effectiveCodes = computed<ReadonlySet<string>>(
    () => new Set(this.effective.value()?.permissions ?? []),
  );
  protected readonly visiblePacks = computed(() =>
    (this.packs.value() ?? []).filter(pack => this.packIsInScope(pack)),
  );
  protected readonly assignedPacks = computed(() =>
    (this.access.value()?.packs ?? []).filter(pack => this.packIsInScope(pack)),
  );
  /** Packs that can still be assigned, offered in a menu behind an "Agregar pack" button. */
  protected readonly addPackItems = computed<GenericMenuItem[]>(() => {
    const assigned = new Set(this.assignedPacks().map(pack => pack.id));
    return this.visiblePacks()
      .filter(pack => !assigned.has(pack.id) && !this.roleFromPack(pack))
      .map(pack => ({ id: pack.id, label: this.packName(pack) }));
  });

  /** The only active platform account cannot lose permissions: the platform would have no admin. */
  protected readonly lockedAccount = computed(() => {
    if (this.scope !== 'platform') return false;
    const items = this.platformAccountsPage.value()?.items ?? [];
    const active = items.filter(account => account.status === 'ACTIVE');
    return active.length === 1 && active[0].id === this.accountId();
  });
  protected readonly editable = computed(() => this.canManage() && !this.lockedAccount());

  private readonly exceptions = computed<ReadonlyMap<string, 'ALLOW' | 'DENY'>>(() => {
    const access = this.access.value();
    const map = new Map<string, 'ALLOW' | 'DENY'>();
    for (const code of access?.extras ?? []) map.set(code, 'ALLOW');
    for (const code of access?.denials ?? []) map.set(code, 'DENY');
    return map;
  });
  /** What the packs alone give, before any manual exception. */
  private readonly baseline = computed(() => {
    const codes = new Set<string>(this.rolePack.value()?.pack.permissions ?? []);
    for (const pack of this.assignedPacks()) for (const code of pack.permissions) codes.add(code);
    return codes;
  });
  /** Permissions changed on screen and not saved yet: code → the state the person wants. */
  protected readonly drafts = signal<Readonly<Record<string, boolean>>>({});
  protected readonly saving = signal(false);
  /** What is on screen: the saved state with the unsaved changes applied. */
  protected readonly displayCodes = computed<ReadonlySet<string>>(() => {
    const next = new Set(this.effectiveCodes());
    for (const [code, wanted] of Object.entries(this.drafts())) {
      if (wanted) next.add(code);
      else next.delete(code);
    }
    return next;
  });
  /** What saving would do: one request per permission whose wanted state is not the saved one. */
  private readonly pendingChanges = computed(() => {
    const out: { code: string; kind: 'allow' | 'deny' | 'clear' }[] = [];
    for (const [code, wanted] of Object.entries(this.drafts())) {
      const exception = this.exceptions().get(code);
      if (this.baseline().has(code) === wanted) {
        if (exception) out.push({ code, kind: 'clear' });
      } else if (exception !== (wanted ? 'ALLOW' : 'DENY')) {
        out.push({ code, kind: wanted ? 'allow' : 'deny' });
      }
    }
    return out;
  });
  protected readonly pendingCount = computed(() => this.pendingChanges().length);
  protected readonly pendingLabel = computed(() =>
    this.i18n.t(
      this.pendingCount() === 1
        ? 'organization.permissions.account.pendingOne'
        : 'organization.permissions.account.pending',
      { count: this.pendingCount() },
    ),
  );
  protected readonly allItems = computed<PermissionBrowserItem[]>(() =>
    this.scopedCatalogue().map(item => {
      const english = this.i18n.lang() === 'en';
      const labelEn = english ? item.labelEn?.trim() : undefined;
      const descriptionEn = english ? item.descriptionEn?.trim() : undefined;
      const effect = this.exceptions().get(item.code);
      return {
        code: item.code,
        label: labelEn?.length ? labelEn : item.label,
        description: descriptionEn?.length ? descriptionEn : item.description,
        area: item.service,
        areaLabel: this.areaLabel(item.service),
        ...(effect && {
          exception: this.i18n.t(
            effect === 'DENY'
              ? 'organization.permissions.source.directDeny'
              : 'organization.permissions.source.directAllow',
          ),
        }),
      };
    }),
  );
  protected readonly items = computed(() =>
    this.onlyExceptions() ? this.allItems().filter(item => item.exception) : this.allItems(),
  );
  protected readonly summary = computed(() =>
    this.i18n.t('organization.permissions.account.summary', {
      active: this.effectiveCodes().size,
      exceptions: this.exceptions().size,
    }),
  );

  protected readonly accountName = computed(() => {
    const account = this.access.value()?.account;
    const displayName = account?.displayName?.trim();
    if (displayName?.length) return displayName;
    return account?.email ?? this.i18n.t('organization.permissions.accountNameUnavailable');
  });
  protected readonly accountEmail = computed(() => this.access.value()?.account?.email ?? '');
  /** The role pack, unless the same pack is already shown among the assigned ones. */
  protected readonly accountRoleLabel = computed(() => {
    const role = this.access.value()?.account?.role;
    if (!role || !this.roleBelongsToScope(role)) return '';
    const alreadyAssigned = this.assignedPacks().some(pack => this.roleFromPack(pack) === role);
    return alreadyAssigned ? '' : this.roleLabel(role);
  });
  protected readonly removeTitle = computed(() => {
    const pack = this.removeTarget();
    return this.i18n.t('organization.permissions.account.removePackTitle', {
      name: pack ? this.packName(pack) : '',
    });
  });

  protected accountListLink(): string {
    return this.scope === 'platform'
      ? '/platform/accounts'
      : scopeOrganizationPath(organizationPathPrefix(this.router.url), '/admin/users');
  }

  protected accountListLabel(): string {
    return this.i18n.t(
      this.scope === 'platform'
        ? 'organization.permissions.backToAccounts'
        : 'organization.permissions.backToUsers',
    );
  }

  protected packName(pack: PermissionPack): string {
    const role = this.roleFromPack(pack);
    if (role) return this.roleLabel(role);
    const localized = this.i18n.lang() === 'en' ? pack.nameEn?.trim() : pack.nameEs?.trim();
    if (localized?.length) return localized;
    const name = pack.name.trim();
    return name.length ? name : this.i18n.t('organization.permissions.packNameUnavailable');
  }

  protected roleLabel(role: PermissionRole): string {
    const key: Record<PermissionRole, string> = {
      STUDENT: 'organization.permissions.roles.student',
      PROFESSOR: 'organization.permissions.roles.teacher',
      GESTOR: 'organization.permissions.roles.manager',
      ADMIN: 'organization.permissions.roles.admin',
      PLATFORM_SUPER_ADMIN: 'organization.permissions.roles.platformSuperAdmin',
    };
    return this.i18n.t(key[role]);
  }

  protected removePackLabel(pack: PermissionPack): string {
    return this.i18n.t('organization.permissions.account.removePackAria', {
      name: this.packName(pack),
    });
  }

  // ---- Changes ----------------------------------------------------------------------------
  protected choosePack(packId: string): void {
    const accountId = this.accountId();
    if (!packId || !accountId || !this.editable() || this.mutating()) return;
    this.mutate(
      this.service.assignPack(this.scope, accountId, packId),
      'organization.permissions.account.packAdded',
    );
  }

  protected askRemovePack(pack: PermissionPack): void {
    if (!this.editable() || this.mutating()) return;
    this.removeTarget.set(pack);
    this.removeConfirmationOpen.set(true);
  }

  protected confirmRemovePack(): void {
    const pack = this.removeTarget();
    const accountId = this.accountId();
    this.removeConfirmationOpen.set(false);
    this.removeTarget.set(null);
    if (!pack || !accountId || !this.editable() || this.mutating()) return;
    this.mutate(
      this.service.removePack(this.scope, accountId, pack.id),
      'organization.permissions.account.packRemoved',
    );
  }

  /** A toggle only changes the draft; nothing is sent until "Guardar cambios". */
  protected togglePermission(change: PermissionToggle): void {
    if (!this.editable()) return;
    this.drafts.update(current => ({ ...current, [change.code]: change.checked }));
  }

  /** "Restablecer": the wanted state becomes what the packs give. */
  protected clearException(code: string): void {
    if (!this.editable()) return;
    this.drafts.update(current => ({ ...current, [code]: this.baseline().has(code) }));
  }

  protected discardChanges(): void {
    this.drafts.set({});
  }

  protected saveChanges(): void {
    const accountId = this.accountId();
    const changes = this.pendingChanges();
    if (!accountId || !this.editable() || this.saving()) return;
    if (changes.length === 0) {
      this.drafts.set({});
      return;
    }
    this.saving.set(true);
    from(changes)
      .pipe(
        concatMap(change =>
          change.kind === 'clear'
            ? this.service.clearPermission(this.scope, accountId, change.code)
            : this.service.setPermission(
                this.scope,
                accountId,
                change.code,
                change.kind === 'allow' ? 'ALLOW' : 'DENY',
              ),
        ),
        toArray(),
      )
      .subscribe({
        next: () => {
          this.saving.set(false);
          this.drafts.set({});
          this.toast.success(this.i18n.t('organization.permissions.account.updated'));
          this.access.reload();
          this.effective.reload();
        },
        error: (error: unknown) => {
          this.saving.set(false);
          this.toast.error(this.i18n.t(accessErrorKey(error)));
          // Part of the changes may already be saved: read again so what is left is what differs.
          this.access.reload();
          this.effective.reload();
        },
      });
  }

  protected retry(): void {
    this.access.reload();
    this.effective.reload();
    this.catalogue.reload();
    this.packs.reload();
    this.rolePack.reload();
  }

  /** Runs a pack change; packs alter many permissions at once, so everything is read again. */
  private mutate(operation: Observable<void>, successKey: string): void {
    this.mutating.set(true);
    operation.subscribe({
      next: () => {
        this.mutating.set(false);
        this.toast.success(this.i18n.t(successKey));
        this.access.reload();
        this.effective.reload();
        this.packs.reload();
      },
      error: (error: unknown) => {
        this.mutating.set(false);
        this.toast.error(this.i18n.t(accessErrorKey(error)));
        this.effective.reload();
      },
    });
  }

  /** The catalogue names the owner service (`users-service`); the dictionary keys drop the suffix. */
  private areaLabel(service: string): string {
    const name = service.replace(/-service$/, '');
    const key = `organization.permissions.services.${toCamel(name)}`;
    return this.i18n.has(key) ? this.i18n.t(key) : name.charAt(0).toUpperCase() + name.slice(1);
  }

  private packIsInScope(pack: PermissionPack): boolean {
    const kind = (pack.holderKind ?? '').toUpperCase();
    return this.scope === 'platform'
      ? kind === 'PLATFORM'
      : kind === 'ORGANIZATION' || kind === 'USER';
  }

  private roleFromPack(pack: PermissionPack): PermissionRole | undefined {
    const roles: readonly PermissionRole[] = [
      'STUDENT',
      'PROFESSOR',
      'GESTOR',
      'ADMIN',
      'PLATFORM_SUPER_ADMIN',
    ];
    const key = pack.key.toUpperCase();
    return roles.find(role => role === key);
  }

  private roleBelongsToScope(role: PermissionRole): boolean {
    return this.scope === 'platform'
      ? role === 'PLATFORM_SUPER_ADMIN'
      : role !== 'PLATFORM_SUPER_ADMIN';
  }
}
