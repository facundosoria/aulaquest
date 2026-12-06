import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericDataItem,
  GenericDataList,
  GenericDataValue,
  GenericDrawer,
  GenericInput,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { LocalDateTimePipe } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  GitCredential,
  GitCredentialGroup,
  GitCredentialMetadataPatch,
  GitCredentialStatus,
} from '../../data-access/git-credentials.models';
import { GitGroupPickerComponent, GROUP_PICKER_NONE } from './git-group-picker.component';

const STATUS_TONE: Readonly<Record<GitCredentialStatus, 'success' | 'gold' | 'neutral'>> = {
  ACTIVE: 'success',
  EXPIRED: 'gold',
  REVOKED: 'neutral',
};

/**
 * Detail of one credential: with write permission name and group are form fields, every other
 * value is read-only text. Its history lives in the History tab (`viewHistory`).
 */
@Component({
  selector: 'app-git-credential-detail-drawer',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericDataList,
    GenericDataValue,
    GenericDrawer,
    GenericInput,
    GitGroupPickerComponent,
    LocalDateTimePipe,
    OverlayFocusDirective,
    RouterLink,
    TPipe,
  ],
  templateUrl: './git-credential-detail-drawer.component.html',
  styleUrl: './git-credential-detail-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GitCredentialDetailDrawerComponent {
  private readonly i18n = inject(I18nPort);

  readonly open = input(false);
  readonly credential = input<GitCredential | null>(null);
  readonly canWrite = input(false);
  readonly busy = input(false);
  readonly saveError = input<string | null>(null);
  readonly saveNotice = input<string | null>(null);
  readonly challengeHref = input<string | null>(null);

  readonly groups = input<readonly GitCredentialGroup[]>([]);
  readonly groupsTotal = input(0);
  readonly groupsPage = input(0);
  readonly groupsPageSize = input(6);
  readonly groupsLoading = input(false);
  readonly groupsError = input<string | null>(null);

  readonly closed = output<void>();
  readonly saveChange = output<GitCredentialMetadataPatch>();
  readonly reduce = output<void>();
  readonly revoke = output<void>();
  readonly viewHistory = output<void>();
  readonly groupPageChange = output<number>();
  readonly retryGroups = output<void>();

  readonly editName = linkedSignal(() => this.credential()?.deviceLabel ?? '');
  readonly editGroup = linkedSignal(() => this.credential()?.group?.groupId ?? GROUP_PICKER_NONE);
  private readonly selectedGroup = signal<{
    readonly groupId: string;
    readonly name: string;
  } | null>(null);

  readonly statusKey = computed(() => {
    const status = this.credential()?.status;
    return status === 'ACTIVE'
      ? 'active'
      : status === 'EXPIRED'
        ? 'expired'
        : status === 'REVOKED'
          ? 'revoked'
          : 'unknown';
  });
  readonly statusTone = computed(() => {
    const status = this.credential()?.status;
    return status ? (STATUS_TONE[status] ?? 'neutral') : 'neutral';
  });
  readonly modeKey = computed(() => {
    const mode = this.credential()?.accessMode;
    return mode === 'READ_ONLY' ? 'readOnly' : mode === 'READ_WRITE' ? 'readWrite' : 'unknown';
  });
  readonly canReduce = computed(
    () =>
      this.canWrite() &&
      this.credential()?.status === 'ACTIVE' &&
      this.credential()?.accessMode === 'READ_WRITE',
  );
  readonly canRevoke = computed(() => this.canWrite() && this.credential()?.status !== 'REVOKED');
  readonly dirty = computed(() => {
    const credential = this.credential();
    if (!credential) {
      return false;
    }
    const name = this.editName().trim();
    const groupId = this.editGroup() === GROUP_PICKER_NONE ? null : this.editGroup();
    return (
      (name.length > 0 && name !== credential.deviceLabel) ||
      groupId !== (credential.group?.groupId ?? null)
    );
  });
  readonly nameError = computed(() => {
    const name = this.editName().trim();
    return name.length === 0 || name.length > 255;
  });
  readonly selectedGroupName = computed(() => {
    const selectedGroupId = this.editGroup();
    if (selectedGroupId === GROUP_PICKER_NONE) {
      return null;
    }
    const selectedGroup = this.groups().find(candidate => candidate.groupId === selectedGroupId);
    if (selectedGroup) {
      return selectedGroup.name;
    }
    const rememberedGroup = this.selectedGroup();
    if (rememberedGroup?.groupId === selectedGroupId) {
      return rememberedGroup.name;
    }
    const originalGroup = this.credential()?.group;
    return originalGroup?.groupId === selectedGroupId ? originalGroup.name : null;
  });

  /** Read-only values; name and group join them only when they cannot be edited. */
  readonly items = computed<GenericDataItem[]>(() => {
    this.i18n.lang();
    const credential = this.credential();
    if (!credential) {
      return [];
    }
    const label = (key: string): string =>
      this.i18n.t(`profile.gitCredentials.detail.fields.${key}`);
    const editable: GenericDataItem[] = this.canWrite()
      ? []
      : [
          { key: 'name', label: label('name'), value: credential.deviceLabel },
          { key: 'group', label: label('group'), value: credential.group?.name ?? null },
        ];
    const challengeTitle = credential.challengeTitle?.trim();
    let challengeValue = this.i18n.t('profile.gitCredentials.credential.openChallenge');
    if (!credential.challengeAccessible) {
      challengeValue = this.i18n.t('profile.gitCredentials.credential.challengeUnavailable');
    } else if (challengeTitle) {
      challengeValue = challengeTitle;
    }
    return [
      ...editable,
      { key: 'status', label: label('status'), value: credential.status },
      { key: 'mode', label: label('mode'), value: credential.accessMode },
      { key: 'challenge', label: label('challenge'), value: challengeValue },
      { key: 'createdAt', label: label('createdAt'), value: credential.createdAt },
      { key: 'lastUsedAt', label: label('lastUsedAt'), value: credential.lastUsedAt },
      { key: 'expiresAt', label: label('expiresAt'), value: credential.expiresAt },
      ...(credential.revokedAt
        ? [{ key: 'revokedAt', label: label('revokedAt'), value: credential.revokedAt }]
        : []),
    ];
  });

  setEditName(value: string): void {
    this.editName.set(value);
  }

  setEditGroup(value: string): void {
    this.editGroup.set(value);
    const group = this.groups().find(candidate => candidate.groupId === value);
    const originalGroup = this.credential()?.group;
    this.selectedGroup.set(group ?? (originalGroup?.groupId === value ? originalGroup : null));
  }

  save(): void {
    const credential = this.credential();
    if (!credential || this.busy() || !this.dirty() || this.nameError()) {
      return;
    }
    const name = this.editName().trim();
    const groupId = this.editGroup() === GROUP_PICKER_NONE ? null : this.editGroup();
    const patch: GitCredentialMetadataPatch = {
      ...(name !== credential.deviceLabel ? { deviceLabel: name } : {}),
      ...(groupId !== (credential.group?.groupId ?? null) ? { groupId } : {}),
    };
    this.saveChange.emit(patch);
  }

  onOpenChange(open: boolean): void {
    if (!open) {
      this.closed.emit();
    }
  }
}
