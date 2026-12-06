import {
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  Injector,
  signal,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { concatMap, Observable, of, tap } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCard,
  GenericConfirmModal,
  GenericDisclosure,
  GenericDrawer,
  GenericDropdown,
  GenericEmptyState,
  GenericFilterChips,
  GenericInput,
  GenericModal,
  GenericSearchField,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
} from '@2026-p4-fe/ui';
import type {
  GenericMenuItem,
  GenericFilterChipOption,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { focusFirstInvalid } from '../../../../core/forms';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import {
  BreadcrumbService,
  PageCrumb,
} from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { ApiError } from '../../../../core/models/problem-details.model';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { UserCapabilitiesService } from '../../../../core/services/user-capabilities.service';
import { HelpHintBesideTitleDirective } from '../../../../core/ui/help-hint/help-hint-beside-title.directive';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import {
  AccessScope,
  PermissionCatalogueItem,
  PermissionPack,
  PermissionRole,
} from '../../data-access/access-admin.models';
import { SaveBarComponent } from '../../ui/save-bar/save-bar.component';
import { latched } from '../../data-access/latched-permission';
import { AccessAdminService } from '../../data-access/access-admin.service';
import { ORGANIZATION_HELP_TOPICS } from '../../help-topics';
import {
  PermissionBrowserComponent,
  PermissionBrowserItem,
  PermissionBulkToggle,
  PermissionToggle,
} from '../../ui/permission-browser/permission-browser.component';
import { foldText } from '../../../../core/utils/fold-text';

/** Same limits as `PackWriteRequests` in Users. */
const NAME_MAX_LENGTH = 120;
const DESCRIPTION_MAX_LENGTH = 500;

type PageView = 'packs' | 'editor';

/** The administrator pack keeps these so an organization can always manage packs and access. */
const ADMIN_GOVERNANCE: ReadonlySet<string> = new Set([
  'users.pack.read',
  'users.pack.write',
  'users.access.read',
  'users.access.write',
]);

function mutationErrorKey(error: unknown): string {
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
    case 'access-denied':
      return 'organization.permissions.errors.denied';
    default:
      return 'organization.permissions.errors.generic';
  }
}

function toCamel(value: string): string {
  return value.replace(/[-_ ]+([a-z0-9])/gi, (_, char: string) => char.toUpperCase());
}

/** Roles and packs of one scope: a role's permissions, the pack table and the pack editor. */
@Component({
  selector: 'app-permissions-admin-page',
  standalone: true,
  imports: [
    GenericBadge,
    GenericCard,
    GenericButton,
    GenericButtonStyle,
    GenericConfirmModal,
    GenericDisclosure,
    GenericDrawer,
    GenericDropdown,
    GenericEmptyState,
    GenericInput,
    GenericModal,
    GenericFilterChips,
    GenericSearchField,
    GenericSelect,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    HelpHintBesideTitleDirective,
    HelpHintComponent,
    NgTemplateOutlet,
    OverlayFocusDirective,
    PageComponent,
    PermissionBrowserComponent,
    SaveBarComponent,
    RouterLink,
    TPipe,
  ],
  templateUrl: './permissions-admin-page.component.html',
  styleUrl: './permissions-admin-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PermissionsAdminPageComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly permissions = inject(PermissionsService);
  private readonly service = inject(AccessAdminService);
  private readonly toast = inject(ToastService);
  private readonly capabilities = inject(UserCapabilitiesService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  protected readonly scope: AccessScope =
    this.route.snapshot.data['scope'] === 'platform' ? 'platform' : 'organization';
  protected readonly help = ORGANIZATION_HELP_TOPICS;

  private readonly queryParams = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });
  /** The screen on show lives in the URL (`?view=packs|editor`), so the header's back link works. */
  protected readonly view = computed<PageView>(() => {
    const view = this.queryParams().get('view');
    return view === 'editor' ? 'editor' : 'packs';
  });
  protected readonly selectedRole = signal<PermissionRole>(
    this.scope === 'platform' ? 'PLATFORM_SUPER_ADMIN' : 'STUDENT',
  );
  protected readonly detailPack = signal<PermissionPack | null>(null);
  protected readonly pageSize = persistedPageSize(
    PAGE_SIZE.list,
    `organization.permissions.${this.scope}`,
  );
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;

  protected readonly editingPackId = signal<string | null>(null);
  protected readonly packNameInput = signal('');
  protected readonly packDescriptionInput = signal('');
  protected readonly createFrom = signal('');
  /** Role whose new accounts receive the pack; empty for none. */
  protected readonly defaultRole = signal('');
  protected readonly selectedCodes = signal<ReadonlySet<string>>(new Set<string>());
  protected readonly savingPack = signal(false);
  protected readonly packSubmitted = signal(false);
  /** The name the backend refused; the field stops showing the error once it says something else. */
  private readonly rejectedName = signal('');

  protected readonly deleteTarget = signal<PermissionPack | null>(null);
  protected readonly deleteConfirmationOpen = signal(false);
  protected readonly deletingPack = signal(false);
  protected readonly resetConfirmationOpen = signal(false);
  protected readonly defaultTarget = signal<PermissionPack | null>(null);
  protected readonly defaultTargetRole = signal<PermissionRole>(
    this.scope === 'platform' ? 'PLATFORM_SUPER_ADMIN' : 'STUDENT',
  );
  protected readonly defaultConfirmationOpen = signal(false);
  protected readonly settingDefault = signal(false);

  protected readonly canRead = latched(() =>
    this.permissions.can(
      this.scope === 'platform' ? 'readPlatformAccess' : 'readOrganizationPacks',
    ),
  );
  protected readonly canManage = latched(() =>
    this.permissions.can(
      this.scope === 'platform' ? 'managePlatformPacks' : 'manageOrganizationPacks',
    ),
  );
  protected readonly catalogue = this.service.catalogue(() => this.scope);
  // The page shows a failed read of the packs with a retry.
  protected readonly packs = this.service.packs(() => this.scope);

  protected readonly scopedCatalogue = computed(() =>
    (this.catalogue.value() ?? []).filter(item => item.scope.toLowerCase() === this.scope),
  );
  protected readonly scopedCodes = computed(
    () => new Set(this.scopedCatalogue().map(item => item.code)),
  );
  protected readonly visiblePacks = computed(() =>
    (this.packs.value() ?? []).filter(pack => this.packIsInScope(pack)),
  );
  protected readonly roleOptions = computed<GenericSelectOption[]>(() => {
    const roles: readonly PermissionRole[] =
      this.scope === 'platform'
        ? ['PLATFORM_SUPER_ADMIN']
        : ['STUDENT', 'PROFESSOR', 'GESTOR', 'ADMIN'];
    return roles.map(role => ({ value: role, label: this.roleLabel(role) }));
  });

  // ---- Packs view -------------------------------------------------------------------------
  protected readonly query = signal('');
  protected readonly typeFilter = signal<string[]>([]);
  protected readonly defaultFilter = signal<string[]>([]);
  protected readonly typeOptions = computed<GenericFilterChipOption[]>(() => [
    { value: 'base', label: this.i18n.t('organization.permissions.view.typeBase') },
    { value: 'custom', label: this.i18n.t('organization.permissions.view.typeCustom') },
  ]);
  protected readonly defaultOptions = computed<GenericFilterChipOption[]>(() => [
    ...this.roleOptions().map(option => ({ value: option.value, label: option.label })),
    { value: 'none', label: this.i18n.t('organization.permissions.view.none') },
  ]);
  private readonly filteredPacks = computed(() => {
    const text = this.query().trim().toLowerCase();
    const type = this.typeFilter();
    const defaultFor = this.defaultFilter();
    return this.visiblePacks().filter(pack => {
      const role = this.packDefaultRole(pack);
      return (
        (type.length === 0 || type.includes(this.isCustomPack(pack) ? 'custom' : 'base')) &&
        (defaultFor.length === 0 || defaultFor.includes(role ?? 'none')) &&
        (!text ||
          `${this.packName(pack)} ${this.packDescription(pack)}`.toLowerCase().includes(text))
      );
    });
  });
  protected readonly packColumns = computed<GenericTableColumn[]>(() => [
    {
      key: 'name',
      header: this.i18n.t('organization.permissions.view.tableColumns.pack'),
      sortable: true,
    },
    {
      key: 'description',
      header: this.i18n.t('organization.permissions.view.tableColumns.description'),
      priority: 'secondary',
    },
    {
      key: 'type',
      header: this.i18n.t('organization.permissions.view.tableColumns.type'),
      sortable: true,
    },
    {
      key: 'defaultFor',
      header: this.i18n.t('organization.permissions.view.tableColumns.default'),
      sortable: true,
    },
    {
      key: 'permissionCount',
      header: this.i18n.t('organization.permissions.view.tableColumns.permissions'),
      sortable: true,
      align: 'center',
    },
    {
      key: 'actions',
      header: this.i18n.t('organization.permissions.table.actions'),
      align: 'right',
    },
  ]);
  /** Packs that are the default of a role come first, in role order; the rest keep their order. */
  private readonly orderedPacks = computed(() => {
    const roleOrder = this.roleOptions().map(option => option.value);
    const rank = (pack: PermissionPack): number => {
      const role = this.packDefaultRole(pack);
      return role ? roleOrder.indexOf(role) : roleOrder.length;
    };
    return [...this.filteredPacks()].sort((first, second) => rank(first) - rank(second));
  });
  protected readonly packRows = computed<GenericTableRow[]>(() =>
    this.orderedPacks().map(pack => {
      const defaultRole = this.packDefaultRole(pack);
      return {
        packId: pack.id,
        name: this.packName(pack),
        description: this.packDescription(pack),
        type: this.packTypeLabel(pack),
        modified: pack.customized === true,
        defaultFor: defaultRole
          ? this.roleLabel(defaultRole)
          : this.i18n.t('organization.permissions.view.none'),
        permissionCount: this.packPermissionCount(pack),
        actions: '',
      };
    }),
  );

  // ---- Editor -----------------------------------------------------------------------------
  protected readonly editingPack = computed(
    () => this.visiblePacks().find(pack => pack.id === this.editingPackId()) ?? null,
  );
  protected readonly editingFactoryPack = computed(() => {
    const pack = this.editingPack();
    return pack && this.isFactoryPack(pack) ? pack : null;
  });
  /**
   * What the editor offers: only permissions the signed-in account holds. The rest are not shown at
   * all (no disabled rows, no notice), because this account could neither add nor remove them.
   */
  protected readonly editorItems = computed(() => {
    const hideGovernance = this.editingFactoryPack()?.key.toUpperCase() === 'ADMIN';
    return this.browserItems().filter(
      item =>
        !(hideGovernance && ADMIN_GOVERNANCE.has(item.code)) && this.capabilities.has(item.code),
    );
  });
  private readonly nameTaken = computed(() => {
    const name = foldText(this.packNameInput().trim());
    if (!name || this.fieldsLocked()) return false;
    return name === this.rejectedName() || this.nameIsTaken(name, this.editingPackId());
  });
  protected readonly nameError = computed(
    () =>
      this.fieldProblem(this.packNameInput(), NAME_MAX_LENGTH, 'nameTooLong') ||
      (this.nameTaken() ? this.i18n.t('organization.permissions.validation.nameTaken') : ''),
  );
  protected readonly descriptionError = computed(() =>
    this.packDescriptionInput().trim().length > DESCRIPTION_MAX_LENGTH
      ? this.i18n.t('organization.permissions.validation.descriptionTooLong')
      : '',
  );
  protected readonly defaultRoleOptions = computed<GenericSelectOption[]>(() => [
    { value: '', label: this.i18n.t('organization.permissions.view.none') },
    ...this.roleOptions(),
  ]);
  protected readonly createFromOptions = computed<GenericSelectOption[]>(() => [
    { value: '', label: this.i18n.t('organization.permissions.view.createdFromEmpty') },
    ...this.visiblePacks().map(pack => ({ value: pack.id, label: this.packName(pack) })),
  ]);
  protected readonly roleMenuItems = computed<GenericMenuItem[]>(() =>
    this.roleOptions().map(option => ({ id: String(option.value), label: option.label })),
  );
  protected readonly fieldsLocked = computed(() => {
    const pack = this.editingPack();
    return !!pack && this.scope !== 'platform';
  });

  protected readonly detailItems = computed(() => {
    const pack = this.detailPack();
    return pack ? this.browserItems(new Set(pack.permissions)) : [];
  });
  protected readonly detailAreas = computed(() => {
    const groups = new Map<string, { label: string; items: PermissionBrowserItem[] }>();
    for (const item of this.detailItems()) {
      const group = groups.get(item.area) ?? { label: item.areaLabel, items: [] };
      group.items.push(item);
      groups.set(item.area, group);
    }
    return [...groups.values()].sort((a, b) => a.label.localeCompare(b.label));
  });

  protected readonly resetTitle = computed(() => {
    const pack = this.editingFactoryPack();
    return this.i18n.t('organization.permissions.resetPackTitle', {
      name: pack ? this.packName(pack) : '',
    });
  });
  protected readonly deleteTitle = computed(() => {
    const pack = this.deleteTarget();
    return this.i18n.t('organization.permissions.deletePackTitle', {
      name: pack ? this.packName(pack) : '',
    });
  });
  protected readonly defaultTitle = computed(() => {
    const pack = this.defaultTarget();
    return this.i18n.t('organization.permissions.setDefaultTitle', {
      name: pack ? this.packName(pack) : '',
      role: this.roleLabel(this.defaultTargetRole()),
    });
  });
  protected readonly defaultDescription = computed(() =>
    this.i18n.t('organization.permissions.setDefaultDescription', {
      role: this.roleLabel(this.defaultTargetRole()),
    }),
  );
  protected readonly selectedCountLabel = computed(() => {
    const count = this.selectedCodes().size;
    return this.i18n.t(
      count === 1
        ? 'organization.permissions.view.selectedCountOne'
        : 'organization.permissions.view.selectedCount',
      { count },
    );
  });
  protected readonly editorTitle = computed(() => {
    const pack = this.editingPack();
    return pack
      ? this.i18n.t('organization.permissions.view.editTitle', { name: this.packName(pack) })
      : this.i18n.t('organization.permissions.view.createTitle');
  });

  /** Packs and the pack editor are views of this route (`?view=`): they add their own crumbs. */
  private readonly pageCrumbs = computed<PageCrumb[]>(() => {
    this.queryParams();
    return this.view() === 'editor' ? [{ label: this.editorTitle() }] : [];
  });

  constructor() {
    inject(BreadcrumbService).bindPageCrumbs(this.pageCrumbs);
  }

  // ---- Labels -----------------------------------------------------------------------------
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

  protected packName(pack: PermissionPack): string {
    const translated = this.i18n.lang() === 'en' ? pack.nameEn?.trim() : pack.nameEs?.trim();
    const spanishName = pack.nameEs?.trim();
    const fallback = translated?.length
      ? translated
      : spanishName?.length
        ? spanishName
        : pack.name;
    const role = this.roleFromPack(pack);
    if (role && (fallback.toUpperCase() === role || !translated)) return this.roleLabel(role);
    return fallback.trim() || this.i18n.t('organization.permissions.packNameUnavailable');
  }

  protected packDescription(pack: PermissionPack): string {
    const translated =
      this.i18n.lang() === 'en' ? pack.descriptionEn?.trim() : pack.descriptionEs?.trim();
    if (translated?.length) return translated;
    const spanishDescription = pack.descriptionEs?.trim();
    return spanishDescription?.length ? spanishDescription : (pack.description ?? '');
  }

  protected packTypeLabel(pack: PermissionPack): string {
    return this.i18n.t(
      this.isCustomPack(pack)
        ? 'organization.permissions.view.typeCustom'
        : 'organization.permissions.view.typeBase',
    );
  }

  protected packDefaultRole(pack: PermissionPack): PermissionRole | undefined {
    if (typeof pack.defaultForRole === 'string') {
      const role = pack.defaultForRole;
      return this.roleOptions().some(option => option.value === role) ? role : undefined;
    }
    if (pack.defaultForRole === true) {
      return (
        this.roleFromPack(pack) ?? (this.scope === 'platform' ? 'PLATFORM_SUPER_ADMIN' : undefined)
      );
    }
    // Organization accounts always get the base pack of their role, besides any custom default.
    // Platform accounts only get the default that was configured.
    const own =
      this.scope === 'organization' && !this.isCustomPack(pack)
        ? this.roleFromPack(pack)
        : undefined;
    return own && this.roleOptions().some(option => option.value === own) ? own : undefined;
  }

  protected packPermissionCount(pack: PermissionPack): number {
    return pack.permissions.filter(code => this.scopedCodes().has(code)).length;
  }

  // ---- Rules ------------------------------------------------------------------------------
  protected isCustomPack(pack: PermissionPack): boolean {
    if (!this.packIsInScope(pack) || this.roleFromPack(pack)) return false;
    return this.scope === 'platform'
      ? (pack.kind ?? '').toUpperCase() === 'CUSTOM'
      : pack.organizationId !== null;
  }

  /** Factory packs are shared rows; the organization edits its own override of them. */
  protected isFactoryPack(pack: PermissionPack): boolean {
    return (
      this.scope !== 'platform' &&
      this.packIsInScope(pack) &&
      (pack.kind ?? '').toUpperCase() === 'SYSTEM' &&
      pack.organizationId === null
    );
  }

  protected canEditPack(pack: PermissionPack): boolean {
    return this.canManage() && (this.isCustomPack(pack) || this.isFactoryPack(pack));
  }

  protected canSetPackDefault(pack: PermissionPack): boolean {
    // The backend sends `null` (not `false`) for a pack that is not the default of any role.
    return this.canManage() && this.isCustomPack(pack) && !pack.defaultForRole;
  }

  protected packFromRow(row: GenericTableRow): PermissionPack | null {
    const id = row['packId'];
    return typeof id === 'string'
      ? (this.visiblePacks().find(pack => pack.id === id) ?? null)
      : null;
  }

  protected menuItems(pack: PermissionPack): GenericMenuItem[] {
    const items: GenericMenuItem[] = [
      { id: 'view', label: this.i18n.t('organization.permissions.view.viewDetail') },
    ];
    if (this.canEditPack(pack)) {
      items.push({ id: 'edit', label: this.i18n.t('organization.permissions.editPack') });
    }
    if (this.canSetPackDefault(pack)) {
      items.push({
        id: 'default',
        label: this.i18n.t('organization.permissions.setDefaultAction'),
      });
    }
    if (this.canManage() && this.isCustomPack(pack)) {
      items.push({
        id: 'delete',
        label: this.i18n.t('organization.permissions.deletePack'),
        danger: true,
      });
    }
    return items;
  }

  protected menuLabel(pack: PermissionPack): string {
    return this.i18n.t('organization.permissions.view.actionsFor', { name: this.packName(pack) });
  }

  protected runMenu(pack: PermissionPack, item: GenericMenuItem): void {
    switch (item.id) {
      case 'view':
        this.detailPack.set(pack);
        break;
      case 'edit':
        this.startEdit(pack);
        break;
      case 'default':
        this.requestDefault(pack);
        break;
      case 'delete':
        this.requestDelete(pack);
        break;
    }
  }

  // ---- Navigation and editor --------------------------------------------------------------
  protected closeDetail(): void {
    this.detailPack.set(null);
  }

  protected startCreate(): void {
    if (!this.canManage()) return;
    this.resetEditor();
    this.openView('editor');
  }

  protected startEdit(pack: PermissionPack): void {
    if (!this.canEditPack(pack)) return;
    this.detailPack.set(null);
    this.resetEditor();
    this.editingPackId.set(pack.id);
    this.packNameInput.set(pack.name);
    this.packDescriptionInput.set(pack.description ?? '');
    this.defaultRole.set(this.packDefaultRole(pack) ?? '');
    this.selectedCodes.set(new Set(pack.permissions.filter(code => this.scopedCodes().has(code))));
    this.openView('editor');
  }

  protected leaveEditor(): void {
    this.openView('packs');
    this.resetEditor();
  }

  protected chooseCreateFrom(packId: string): void {
    this.createFrom.set(packId);
    const base = this.visiblePacks().find(pack => pack.id === packId);
    this.selectedCodes.set(
      new Set(
        (base?.permissions ?? []).filter(
          code => this.scopedCodes().has(code) && this.capabilities.has(code),
        ),
      ),
    );
  }

  protected togglePermission(change: PermissionToggle): void {
    if (!this.scopedCodes().has(change.code)) return;
    // A permission the signed-in account does not hold is not offered: it can be neither added nor removed.
    if (!this.capabilities.has(change.code)) return;
    this.selectedCodes.update(current => {
      const next = new Set(current);
      if (change.checked) next.add(change.code);
      else next.delete(change.code);
      return next;
    });
  }

  protected toggleMany(change: PermissionBulkToggle): void {
    this.selectedCodes.update(current => {
      const next = new Set(current);
      for (const code of change.codes) {
        if (!this.capabilities.has(code)) continue;
        if (change.checked) next.add(code);
        else next.delete(code);
      }
      return next;
    });
  }

  protected savePack(): void {
    if (!this.canManage() || this.savingPack()) return;
    this.packSubmitted.set(true);
    const name = this.packNameInput().trim();
    const description = this.packDescriptionInput().trim();
    const permissions = [...this.selectedCodes()].filter(code => this.scopedCodes().has(code));
    const editingId = this.editingPackId();
    if ((!editingId && !name) || permissions.length === 0) {
      this.toast.error(this.i18n.t('organization.permissions.toasts.required'));
      return;
    }
    if (name.length > NAME_MAX_LENGTH) {
      this.toast.error(this.i18n.t('organization.permissions.toasts.tooLong'));
      return;
    }
    if (description.length > DESCRIPTION_MAX_LENGTH) {
      this.toast.error(this.i18n.t('organization.permissions.toasts.descriptionTooLong'));
      return;
    }
    if (this.nameTaken()) {
      this.focusNameError();
      return;
    }

    this.savingPack.set(true);
    let createdId: string | null = null;
    const operation: Observable<unknown> = editingId
      ? this.scope === 'platform'
        ? this.service
            .updatePlatformPack(editingId, { name, description, permissions })
            .pipe(
              concatMap(() =>
                this.service.updatePackPermissions('platform', editingId, permissions),
              ),
            )
        : this.service.updatePackPermissions(this.scope, editingId, permissions)
      : this.service
          .createPack(this.scope, { name, description, permissions })
          .pipe(tap(pack => (createdId = pack.id)));
    const editing = this.editingPack();
    const wanted = (this.defaultRole() || null) as PermissionRole | null;
    const current = editing ? (this.packDefaultRole(editing) ?? null) : null;
    const withDefault = operation.pipe(
      concatMap(result => {
        const packId = editingId ?? (result as PermissionPack).id;
        const canChange = !this.editingFactoryPack();
        return canChange && wanted !== current
          ? this.service.setPackDefault(this.scope, packId, wanted)
          : of(null);
      }),
    );
    withDefault.subscribe({
      next: () => {
        this.savingPack.set(false);
        this.toast.success(
          this.i18n.t(
            editingId
              ? 'organization.permissions.toasts.packUpdated'
              : 'organization.permissions.toasts.packCreated',
          ),
        );
        this.leaveEditor();
        this.packs.reload();
      },
      error: (error: unknown) => {
        // The pack exists but its default failed: go on editing it, so a retry never creates it twice.
        if (createdId) {
          this.editingPackId.set(createdId);
          this.packs.reload();
        }
        if (error instanceof ApiError && error.slug === 'permission-pack-name-taken') {
          this.savingPack.set(false);
          this.rejectedName.set(foldText(name));
          this.focusNameError();
          return;
        }
        this.fail(error, () => this.savingPack.set(false));
      },
    });
  }

  /** Restoring drops the customization for good, so it asks first. */
  protected requestResetFactoryPack(): void {
    if (!this.canManage() || this.savingPack() || !this.editingFactoryPack()) return;
    this.resetConfirmationOpen.set(true);
  }

  protected resetFactoryPack(): void {
    const pack = this.editingFactoryPack();
    if (!this.canManage() || this.savingPack() || !pack) return;
    this.savingPack.set(true);
    this.service.resetPackPermissions(pack.id).subscribe({
      next: () => {
        this.savingPack.set(false);
        this.resetConfirmationOpen.set(false);
        this.toast.success(this.i18n.t('organization.permissions.toasts.packReset'));
        this.leaveEditor();
        this.packs.reload();
      },
      error: (error: unknown) =>
        this.fail(error, () => {
          this.savingPack.set(false);
          this.resetConfirmationOpen.set(false);
        }),
    });
  }

  // ---- Delete and default -----------------------------------------------------------------
  protected requestDelete(pack: PermissionPack): void {
    if (!this.canManage() || !this.isCustomPack(pack)) return;
    this.detailPack.set(null);
    this.deleteTarget.set(pack);
    this.deleteConfirmationOpen.set(true);
  }

  protected confirmDelete(): void {
    const pack = this.deleteTarget();
    if (!pack || !this.canManage() || !this.isCustomPack(pack) || this.deletingPack()) return;
    this.deletingPack.set(true);
    this.service.deletePack(this.scope, pack.id).subscribe({
      next: () => {
        this.deletingPack.set(false);
        this.deleteConfirmationOpen.set(false);
        this.deleteTarget.set(null);
        this.toast.success(this.i18n.t('organization.permissions.toasts.packDeleted'));
        this.packs.reload();
      },
      error: (error: unknown) =>
        this.fail(error, () => {
          this.deletingPack.set(false);
          this.deleteConfirmationOpen.set(false);
          this.deleteTarget.set(null);
        }),
    });
  }

  protected requestDefault(pack: PermissionPack): void {
    if (!this.canSetPackDefault(pack)) return;
    this.detailPack.set(null);
    this.defaultTarget.set(pack);
    this.defaultTargetRole.set(this.selectedRole());
    this.defaultConfirmationOpen.set(true);
  }

  protected chooseDefaultRole(role: string): void {
    if (this.roleOptions().some(option => option.value === role)) {
      this.defaultTargetRole.set(role as PermissionRole);
    }
  }

  protected cancelDefault(): void {
    this.defaultConfirmationOpen.set(false);
    this.defaultTarget.set(null);
  }

  protected confirmDefault(): void {
    const pack = this.defaultTarget();
    if (!pack || !this.canSetPackDefault(pack) || this.settingDefault()) return;
    this.settingDefault.set(true);
    this.service.setPackDefault(this.scope, pack.id, this.defaultTargetRole()).subscribe({
      next: () => {
        this.settingDefault.set(false);
        this.cancelDefault();
        this.toast.success(this.i18n.t('organization.permissions.toasts.defaultSet'));
        this.packs.reload();
      },
      error: (error: unknown) =>
        this.fail(error, () => {
          this.settingDefault.set(false);
          this.cancelDefault();
        }),
    });
  }

  protected readonly hasFilters = computed(
    () =>
      this.query().trim() !== '' || this.typeFilter().length > 0 || this.defaultFilter().length > 0,
  );

  protected clearFilters(): void {
    this.query.set('');
    this.typeFilter.set([]);
    this.defaultFilter.set([]);
  }

  protected retry(): void {
    this.catalogue.reload();
    this.packs.reload();
  }

  // ---- Helpers ----------------------------------------------------------------------------
  private readonly touchedFields = signal<readonly string[]>([]);

  /** A field reports its error once it was left, or after the first save attempt. */
  protected shows(field: string): boolean {
    return this.packSubmitted() || this.touchedFields().includes(field);
  }

  protected touch(field: string): void {
    if (!this.touchedFields().includes(field)) this.touchedFields.update(list => [...list, field]);
  }

  /** A base pack also answers to the names it shows in each language. */
  private nameIsTaken(wanted: string, editingId: string | null): boolean {
    return this.visiblePacks()
      .filter(pack => pack.id !== editingId)
      .some(pack =>
        [pack.name, pack.nameEs, pack.nameEn].some(
          known => known != null && foldText(known) === wanted,
        ),
      );
  }

  /** The save bar stays at the bottom of a long form: bring the field with the error into view. */
  private focusNameError(): void {
    focusFirstInvalid(this.host.nativeElement, this.injector);
  }

  private fieldProblem(value: string, max: number, tooLongKey: string): string {
    const text = value.trim();
    if (!text) {
      return this.i18n.t('organization.permissions.validation.required');
    }
    return text.length > max
      ? this.i18n.t(`organization.permissions.validation.${tooLongKey}`)
      : '';
  }

  private openView(view: PageView): void {
    void this.router.navigate([], { relativeTo: this.route, queryParams: { view } });
  }

  private fail(error: unknown, done: () => void): void {
    done();
    this.toast.error(this.i18n.t(mutationErrorKey(error)));
  }

  private resetEditor(): void {
    this.packSubmitted.set(false);
    this.touchedFields.set([]);
    this.editingPackId.set(null);
    this.packNameInput.set('');
    this.rejectedName.set('');
    this.packDescriptionInput.set('');
    this.createFrom.set('');
    this.defaultRole.set('');
    this.selectedCodes.set(new Set<string>());
  }

  /** The catalogue names the owner service (`users-service`); the dictionary keys drop the suffix. */
  private areaLabel(service: string): string {
    const name = service.replace(/-service$/, '');
    const key = `organization.permissions.services.${toCamel(name)}`;
    return this.i18n.has(key) ? this.i18n.t(key) : name.charAt(0).toUpperCase() + name.slice(1);
  }

  /** Catalogue items as the browser shows them, optionally limited to some codes. */
  private browserItems(only?: ReadonlySet<string>): PermissionBrowserItem[] {
    return this.scopedCatalogue()
      .filter(item => !only || only.has(item.code))
      .map(item => this.toBrowserItem(item));
  }

  private toBrowserItem(item: PermissionCatalogueItem): PermissionBrowserItem {
    const english = this.i18n.lang() === 'en';
    const labelEn = english ? item.labelEn?.trim() : undefined;
    const descriptionEn = english ? item.descriptionEn?.trim() : undefined;
    const label = labelEn?.length ? labelEn : item.label;
    return {
      code: item.code,
      label: label.length ? label : this.i18n.t('organization.permissions.unknownPermissionLabel'),
      description: descriptionEn?.length ? descriptionEn : item.description,
      area: item.service,
      areaLabel: this.areaLabel(item.service),
    };
  }

  private packIsInScope(pack: PermissionPack): boolean {
    const kind = (pack.holderKind ?? '').toUpperCase();
    return this.scope === 'platform'
      ? kind === 'PLATFORM'
      : kind === 'ORGANIZATION' || kind === 'USER';
  }

  private roleFromPack(pack: PermissionPack): PermissionRole | undefined {
    const name = pack.key.toUpperCase();
    const roles: readonly PermissionRole[] = [
      'STUDENT',
      'PROFESSOR',
      'GESTOR',
      'ADMIN',
      'PLATFORM_SUPER_ADMIN',
    ];
    return roles.find(role => role === name);
  }
}
