import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';

import { concatMap, from, toArray } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericEmptyState,
  GenericModal,
  GenericSearchField,
  GenericSegmented,
  GenericFilterChips,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
} from '@2026-p4-fe/ui';
import type {
  GenericSegmentedOption,
  GenericFilterChipOption,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { LocalDateTimePipe } from '../../../../core/format/local-date.pipes';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { ApiError } from '../../../../core/models/problem-details.model';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { SaveBarComponent } from '../../ui/save-bar/save-bar.component';
import { latched } from '../../data-access/latched-permission';
import { BasePackHistoryAction, PermissionPack } from '../../data-access/access-admin.models';
import { BasePacksService } from '../../data-access/base-packs.service';
import { ORGANIZATION_HELP_TOPICS } from '../../help-topics';
import {
  PermissionBrowserComponent,
  PermissionBrowserItem,
  PermissionBulkToggle,
  PermissionToggle,
} from '../../ui/permission-browser/permission-browser.component';

/** Base packs in the order the platform shows them; ORG_ADMIN mirrors ADMIN and is not listed. */
const PACK_ORDER = ['STUDENT', 'PROFESSOR', 'GESTOR', 'ADMIN', 'PLATFORM_SUPER_ADMIN'] as const;

/** Codes the backend refuses to remove from a base pack, so nobody is locked out. */
const LOCKED_CODES: Readonly<Record<string, readonly string[]>> = {
  PLATFORM_SUPER_ADMIN: ['platform.base-packs.write'],
  ADMIN: ['users.pack.read', 'users.pack.write', 'users.access.read', 'users.access.write'],
};

interface BaseChange {
  readonly action: 'add' | 'remove';
  readonly packKey: string;
  readonly code: string;
}

function mutationErrorKey(error: unknown): string {
  if (!(error instanceof ApiError)) return 'organization.basePacks.errors.generic';
  switch (error.slug) {
    case 'unknown-permission':
      return 'organization.basePacks.errors.unknownPermission';
    case 'permission-wrong-scope':
      return 'organization.basePacks.errors.wrongScope';
    case 'last-admin':
    case 'last-org-admin':
      return 'organization.basePacks.errors.locked';
    case 'access-denied':
      return 'organization.basePacks.errors.denied';
    default:
      return 'organization.basePacks.errors.generic';
  }
}

/**
 * Lets a platform administrator edit the base packs every organization starts from. Changes are
 * collected as a draft and applied together after one review step.
 */
@Component({
  selector: 'app-platform-base-packs-page',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericEmptyState,
    GenericModal,
    GenericSearchField,
    GenericSegmented,
    GenericFilterChips,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    HelpHintComponent,
    LocalDateTimePipe,
    PageComponent,
    PermissionBrowserComponent,
    SaveBarComponent,
    RouterLink,
    TPipe,
    OverlayFocusDirective,
  ],
  templateUrl: './platform-base-packs-page.component.html',
  styleUrl: './platform-base-packs-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlatformBasePacksPageComponent {
  private readonly i18n = inject(I18nPort);
  private readonly permissions = inject(PermissionsService);
  private readonly service = inject(BasePacksService);
  private readonly toast = inject(ToastService);
  private readonly route = inject(ActivatedRoute);

  protected readonly help = ORGANIZATION_HELP_TOPICS;

  readonly selectedKey = signal<string>(PACK_ORDER[0]);
  private readonly queryParams = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });
  /** The change history is a second view of the screen, kept in the URL (`?view=history`). */
  protected readonly showHistory = computed(() => this.queryParams().get('view') === 'history');
  protected readonly drafts = signal<Readonly<Record<string, ReadonlySet<string>>>>({});
  protected readonly confirmationOpen = signal(false);
  protected readonly saving = signal(false);

  protected readonly canRead = latched(() => this.permissions.can('readPlatformAccess'));
  protected readonly canManage = latched(() => this.permissions.can('manageBasePacks'));
  protected readonly packs = this.service.packs();
  protected readonly catalogue = this.service.catalogue();
  protected readonly history = this.service.history();

  protected readonly visiblePacks = computed<readonly PermissionPack[]>(() => {
    const packs = this.packs.value() ?? [];
    return PACK_ORDER.map(key => packs.find(pack => pack.key === key)).filter(
      (pack): pack is PermissionPack => pack !== undefined,
    );
  });
  protected readonly packOptions = computed<GenericSegmentedOption[]>(() =>
    this.visiblePacks().map(pack => ({ value: pack.key, label: this.packName(pack.key) })),
  );
  protected readonly selectedPack = computed(() =>
    this.visiblePacks().find(pack => pack.key === this.selectedKey()),
  );
  private readonly catalogueByCode = computed(
    () => new Map((this.catalogue.value() ?? []).map(item => [item.code, item] as const)),
  );

  protected readonly selectedCodes = computed<ReadonlySet<string>>(() => {
    const pack = this.selectedPack();
    if (!pack) return new Set<string>();
    return this.drafts()[pack.key] ?? new Set(pack.permissions);
  });
  protected readonly items = computed<PermissionBrowserItem[]>(() => {
    const pack = this.selectedPack();
    if (!pack) return [];
    const scope = pack.holderKind === 'PLATFORM' ? 'platform' : 'organization';
    const locked = LOCKED_CODES[pack.key] ?? [];
    return (this.catalogue.value() ?? [])
      .filter(item => item.scope === scope)
      .map(item => {
        const segment = item.code.split('.')[0] ?? item.code;
        return {
          code: item.code,
          label: item.label,
          description: item.description,
          area: segment,
          areaLabel: this.serviceLabel(segment),
          locked: locked.includes(item.code),
        };
      });
  });

  /** Every difference between the draft and what the server has, across all packs. */
  protected readonly changes = computed<BaseChange[]>(() => {
    const out: BaseChange[] = [];
    for (const pack of this.visiblePacks()) {
      const draft = this.drafts()[pack.key];
      if (!draft) continue;
      const saved = new Set(pack.permissions);
      for (const code of draft) {
        if (!saved.has(code)) out.push({ action: 'add', packKey: pack.key, code });
      }
      for (const code of saved) {
        if (!draft.has(code)) out.push({ action: 'remove', packKey: pack.key, code });
      }
    }
    return out;
  });
  protected readonly changeLines = computed(() =>
    this.changes().map(change => ({
      key: `${change.packKey}:${change.action}:${change.code}`,
      tone: change.action === 'add' ? ('success' as const) : ('secondary' as const),
      action: this.i18n.t(
        change.action === 'add'
          ? 'organization.basePacks.draft.willAdd'
          : 'organization.basePacks.draft.willRemove',
      ),
      text: `${this.permissionLabel(change.code)} · ${this.packName(change.packKey)}`,
    })),
  );
  protected readonly changesLabel = computed(() =>
    this.i18n.t(
      this.changes().length === 1
        ? 'organization.basePacks.draft.countOne'
        : 'organization.basePacks.draft.count',
      { count: this.changes().length },
    ),
  );
  protected readonly touchesAdmin = computed(() =>
    this.changes().some(change => change.packKey === 'ADMIN'),
  );
  protected readonly summary = computed(() =>
    this.i18n.t('organization.basePacks.permissionCount', {
      count: this.selectedCodes().size,
    }),
  );

  protected readonly historyQuery = signal('');
  protected readonly historyAction = signal<string[]>([]);
  protected readonly historyPack = signal<string[]>([]);
  protected readonly actionOptions = computed<GenericFilterChipOption[]>(() => [
    ...(['ADDED', 'REMOVED', 'SEEDED'] as const).map(action => ({
      value: action,
      label: this.actionLabel(action),
    })),
  ]);
  protected readonly historyPackOptions = computed<GenericFilterChipOption[]>(() => [
    ...this.visiblePacks().map(pack => ({ value: pack.key, label: this.packName(pack.key) })),
  ]);
  private readonly filteredHistory = computed(() => {
    const text = this.historyQuery().trim().toLowerCase();
    return (this.history.value() ?? []).filter(
      entry =>
        (this.historyAction().length === 0 || this.historyAction().includes(entry.action)) &&
        (this.historyPack().length === 0 || this.historyPack().includes(entry.packKey ?? '')) &&
        (!text ||
          `${this.permissionLabel(entry.code)} ${entry.actorName ?? ''}`
            .toLowerCase()
            .includes(text)),
    );
  });
  protected readonly historyColumns = computed<GenericTableColumn[]>(() => [
    {
      key: 'action',
      header: this.i18n.t('organization.basePacks.history.columns.action'),
      sortable: true,
    },
    {
      key: 'permission',
      header: this.i18n.t('organization.basePacks.history.columns.permission'),
      sortable: true,
    },
    {
      key: 'pack',
      header: this.i18n.t('organization.basePacks.history.columns.pack'),
      sortable: true,
    },
    {
      key: 'person',
      header: this.i18n.t('organization.basePacks.history.columns.person'),
      sortable: true,
    },
    {
      key: 'createdAt',
      header: this.i18n.t('organization.basePacks.history.columns.date'),
      sortable: true,
    },
  ]);
  protected readonly historyRows = computed<GenericTableRow[]>(() =>
    this.filteredHistory().map(entry => ({
      id: entry.id,
      actionCode: entry.action,
      action: this.actionLabel(entry.action),
      permission: this.permissionLabel(entry.code),
      pack: this.packName(entry.packKey ?? ''),
      person: entry.actorName ?? this.i18n.t('organization.basePacks.history.system'),
      createdAt: entry.createdAt,
    })),
  );

  protected packName(key: string): string {
    const translationKey = `organization.basePacks.packs.${key}`;
    const translated = this.i18n.t(translationKey);
    return translated === translationKey ? key : translated;
  }

  protected serviceLabel(segment: string): string {
    const keyPart = segment.replace(/-([a-z])/g, (_match, letter: string) => letter.toUpperCase());
    const key = `organization.permissions.services.${keyPart}`;
    const translated = this.i18n.t(key);
    return translated === key
      ? segment.replaceAll('-', ' ').replace(/\b\w/g, letter => letter.toUpperCase())
      : translated;
  }

  protected permissionLabel(code: string): string {
    return this.catalogueByCode().get(code)?.label ?? code;
  }

  protected actionLabel(action: BasePackHistoryAction): string {
    return this.i18n.t(`organization.basePacks.history.actions.${action}`);
  }

  protected actionTone(code: unknown): 'success' | 'secondary' | 'neutral' {
    if (code === 'ADDED') return 'success';
    return code === 'REMOVED' ? 'secondary' : 'neutral';
  }

  protected choosePack(key: string): void {
    this.selectedKey.set(key);
  }

  protected toggle(change: PermissionToggle): void {
    this.update(
      this.items().filter(item => item.code === change.code),
      change.checked,
    );
  }

  protected toggleMany(change: PermissionBulkToggle): void {
    const codes = new Set(change.codes);
    this.update(
      this.items().filter(item => codes.has(item.code)),
      change.checked,
    );
  }

  protected discard(): void {
    this.drafts.set({});
    this.toast.info(this.i18n.t('organization.basePacks.draft.discarded'));
  }

  protected review(): void {
    if (this.changes().length > 0) this.confirmationOpen.set(true);
  }

  protected apply(): void {
    const changes = this.changes();
    if (changes.length === 0 || this.saving()) return;
    this.saving.set(true);
    from(changes)
      .pipe(
        concatMap(change =>
          change.action === 'add'
            ? this.service.addPermission(change.packKey, change.code)
            : this.service.removePermission(change.packKey, change.code),
        ),
        toArray(),
      )
      .subscribe({
        next: () => {
          this.saving.set(false);
          this.confirmationOpen.set(false);
          this.drafts.set({});
          this.toast.success(this.i18n.t('organization.basePacks.draft.saved'));
          this.reloadAll();
        },
        error: (error: unknown) => {
          this.saving.set(false);
          this.confirmationOpen.set(false);
          this.toast.error(this.i18n.t(mutationErrorKey(error)));
          // Part of the draft may already be applied: reload so what is left is what differs.
          this.reloadAll();
        },
      });
  }

  protected readonly hasFilters = computed(
    () =>
      this.historyQuery().trim() !== '' ||
      this.historyAction().length > 0 ||
      this.historyPack().length > 0,
  );

  protected clearFilters(): void {
    this.historyQuery.set('');
    this.historyAction.set([]);
    this.historyPack.set([]);
  }

  protected retry(): void {
    this.reloadAll();
  }

  /** Applies a check or uncheck to the selected pack's draft, never touching a locked code. */
  private update(items: readonly PermissionBrowserItem[], checked: boolean): void {
    const pack = this.selectedPack();
    if (!pack) return;
    const next = new Set(this.selectedCodes());
    for (const item of items) {
      if (item.locked) continue;
      if (checked) next.add(item.code);
      else next.delete(item.code);
    }
    const saved = new Set(pack.permissions);
    const same = next.size === saved.size && [...next].every(code => saved.has(code));
    this.drafts.update(current => {
      const rest = Object.fromEntries(Object.entries(current).filter(([key]) => key !== pack.key));
      return same ? rest : { ...rest, [pack.key]: next };
    });
  }

  private reloadAll(): void {
    this.packs.reload();
    this.catalogue.reload();
    this.history.reload();
  }
}
