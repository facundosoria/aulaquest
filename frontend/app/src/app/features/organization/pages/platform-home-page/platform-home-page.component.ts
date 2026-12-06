import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import {
  GenericAvatar,
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericDropdown,
  GenericEmptyState,
  GenericFilterChips,
  GenericSearchField,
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

import { LocalDateTimePipe } from '../../../../core/format/local-date.pipes';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { latched } from '../../data-access/latched-permission';
import { attentionGroups } from '../../data-access/organization-attention';
import { platformOrganizationErrorKind } from '../../data-access/platform-organizations.errors';
import {
  PlatformOrganization,
  PlatformOrganizationStatus,
  organizationBrandName,
  organizationLogoSrc,
} from '../../data-access/platform-organizations.models';
import { isIncomplete } from '../../data-access/read-all-items';
import { PlatformOrganizationsService } from '../../data-access/platform-organizations.service';
import { OrganizationAttentionListComponent } from '../../ui/organization-attention-list/organization-attention-list.component';

/** Platform organization directory: a sortable table with a row menu and server-side paging. */
@Component({
  selector: 'app-platform-home-page',
  standalone: true,
  imports: [
    GenericAvatar,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    GenericDropdown,
    GenericEmptyState,
    GenericSearchField,
    GenericFilterChips,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    LocalDateTimePipe,
    OrganizationAttentionListComponent,
    PageComponent,
    RouterLink,
    TPipe,
  ],
  templateUrl: './platform-home-page.component.html',
  styleUrl: './platform-home-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlatformHomePageComponent {
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  private readonly organizations = inject(PlatformOrganizationsService);
  protected readonly permissions = inject(PermissionsService);

  readonly pageSize = persistedPageSize(PAGE_SIZE.list);
  readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;
  readonly suspendTarget = signal<PlatformOrganization | null>(null);
  readonly suspendConfirmationOpen = signal(false);
  readonly mutatingId = signal<string | null>(null);

  protected readonly canRead = latched(() => this.permissions.can('readPlatformOrganizations'));
  protected readonly canCreate = latched(() => this.permissions.can('createPlatformOrganization'));
  protected readonly canSuspend = latched(() =>
    this.permissions.can('suspendPlatformOrganization'),
  );
  /** Branding is written with the same permission as creation. */
  protected readonly canEditBrand = this.canCreate;
  protected readonly canManageDomains = latched(() =>
    this.permissions.can('managePlatformOrganizationDomains'),
  );
  /** Same rule as the detail page: its edit mode opens for either permission. */
  protected readonly canEdit = computed(() => this.canEditBrand() || this.canManageDomains());
  protected readonly page = this.organizations.all(() => this.canRead());
  protected readonly items = computed(() => this.page.value()?.items ?? []);
  /** More rows exist than the screen could read: it says so instead of showing a partial list as whole. */
  protected readonly incomplete = computed(() => isIncomplete(this.page.value()));
  protected readonly incompleteDescription = computed(() =>
    this.i18n.t('organization.platform.incompleteDescription', {
      shown: this.items().length,
      total: this.page.value()?.totalElements ?? 0,
    }),
  );
  /** Organizations that need a look, from the list fields alone; it ignores the table's search and filters. */
  protected readonly attention = computed(() => attentionGroups(this.items()));
  /**
   * Page subtitle: how many organizations exist and how many need a look. On a partial read it never
   * claims everything is in order, since the unread rows may be the ones that need a look.
   */
  protected readonly summary = computed(() => {
    const total = this.items().length;
    if (total === 0) return undefined;
    const { pending } = this.attention();
    const organizations = this.i18n.t(
      total === 1
        ? 'organization.platform.summary.organizationsOne'
        : 'organization.platform.summary.organizations',
      { count: total },
    );
    if (pending > 0) {
      return this.i18n.t('organization.platform.summary.pending', {
        organizations,
        count: pending,
      });
    }
    return this.incomplete()
      ? organizations
      : this.i18n.t('organization.platform.summary.clear', { organizations });
  });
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
      organization =>
        (status.length === 0 || status.includes(organization.status)) &&
        (!text || (organization.name + ' ' + organization.slug).toLowerCase().includes(text)),
    );
  });

  protected readonly columns = computed<GenericTableColumn[]>(() => [
    {
      key: 'name',
      header: this.i18n.t('organization.platform.table.organization'),
      sortable: true,
    },
    {
      key: 'status',
      header: this.i18n.t('organization.platform.table.status'),
      sortable: true,
    },
    {
      key: 'createdAt',
      header: this.i18n.t('organization.platform.table.createdAt'),
      sortable: true,
      priority: 'secondary',
    },
    {
      key: 'actions',
      header: this.i18n.t('organization.permissions.table.actions'),
      align: 'right',
    },
  ]);
  protected readonly rows = computed<GenericTableRow[]>(() =>
    this.visibleItems().map(organization => ({
      id: organization.id,
      name: organization.name,
      slug: organization.slug,
      status: this.statusLabel(organization.status),
      active: organization.status === 'ACTIVE',
      createdAt: organization.createdAt,
      actions: '',
    })),
  );

  protected organizationFromRow(row: GenericTableRow): PlatformOrganization | null {
    const id = row['id'];
    return this.items().find(organization => organization.id === id) ?? null;
  }

  protected readonly brandName = organizationBrandName;
  protected readonly logoSrc = organizationLogoSrc;

  protected menuItems(organization: PlatformOrganization): GenericMenuItem[] {
    const items: GenericMenuItem[] = [
      { id: 'view', label: this.i18n.t('organization.platform.viewDetails') },
    ];
    if (this.canEdit()) {
      items.push({ id: 'edit', label: this.i18n.t('organization.platform.detail.edit') });
    }
    if (this.canSuspend()) {
      const active = organization.status === 'ACTIVE';
      items.push({
        id: 'status',
        label: this.i18n.t(
          active ? 'organization.platform.suspendAction' : 'organization.platform.reactivateAction',
        ),
        danger: active,
        disabled: this.mutatingId() !== null,
      });
    }
    return items;
  }

  protected menuLabel(organization: PlatformOrganization): string {
    return this.i18n.t('organization.permissions.view.actionsFor', { name: organization.name });
  }

  protected runMenu(organization: PlatformOrganization, item: GenericMenuItem): void {
    if (item.id === 'status') {
      this.requestStatusChange(organization);
      return;
    }
    void this.router.navigate(['/platform/organizations', organization.id], {
      queryParams: item.id === 'edit' ? { edit: '1' } : {},
    });
  }

  /** Suspending revokes every session of the organization, so it asks first. */
  protected requestStatusChange(organization: PlatformOrganization): void {
    if (organization.status !== 'ACTIVE') {
      this.changeStatus(organization);
      return;
    }
    this.suspendTarget.set(organization);
    this.suspendConfirmationOpen.set(true);
  }

  protected confirmSuspend(): void {
    const organization = this.suspendTarget();
    this.suspendConfirmationOpen.set(false);
    this.suspendTarget.set(null);
    if (organization) this.changeStatus(organization);
  }

  protected readonly suspendTitle = computed(() =>
    this.i18n.t('organization.platform.suspendConfirmTitle', {
      name: this.suspendTarget()?.name ?? '',
    }),
  );

  private changeStatus(organization: PlatformOrganization): void {
    if (this.mutatingId() !== null || !this.canSuspend()) return;
    const active = organization.status === 'ACTIVE';
    this.mutatingId.set(organization.id);
    const request = active
      ? this.organizations.suspend(organization.id)
      : this.organizations.reactivate(organization.id);
    request.subscribe({
      next: () => {
        this.mutatingId.set(null);
        this.toast.success(
          this.i18n.t(
            active
              ? 'organization.platform.suspendSuccess'
              : 'organization.platform.reactivateSuccess',
          ),
        );
        this.page.reload();
      },
      error: (error: unknown) => {
        this.mutatingId.set(null);
        this.toast.error(
          this.i18n.t(
            this.errorKind(error) === 'forbidden'
              ? 'organization.platform.forbiddenDescription'
              : active
                ? 'organization.platform.suspendError'
                : 'organization.platform.reactivateError',
          ),
        );
      },
    });
  }

  protected statusLabel(status: PlatformOrganizationStatus): string {
    return this.i18n.t(
      status === 'ACTIVE'
        ? 'organization.platform.status.active'
        : 'organization.platform.status.suspended',
    );
  }

  protected errorKind(error: unknown): string {
    return platformOrganizationErrorKind(error);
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
