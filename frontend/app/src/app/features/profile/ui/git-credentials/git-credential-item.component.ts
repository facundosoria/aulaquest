import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericCard,
  GenericCheckbox,
  ViewMode,
} from '@2026-p4-fe/ui';

import { LocalDateTimePipe } from '../../../../core/format';
import { TPipe } from '../../../../core/i18n';
import type { GitCredential, GitCredentialStatus } from '../../data-access/git-credentials.models';

/** Semantic tone of a status badge; the text next to it always carries the same meaning. */
const STATUS_TONE: Readonly<Record<GitCredentialStatus, 'success' | 'gold' | 'neutral'>> = {
  ACTIVE: 'success',
  EXPIRED: 'gold',
  REVOKED: 'neutral',
};

/**
 * One credential as a card or as a row, with the same data and actions in both views. It never
 * shows a secret: only the stored prefix (or the legacy fallback) and metadata.
 */
@Component({
  selector: 'app-git-credential-item',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCard,
    GenericCheckbox,
    LocalDateTimePipe,
    RouterLink,
    TPipe,
  ],
  templateUrl: './git-credential-item.component.html',
  styleUrl: './git-credential-item.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GitCredentialItemComponent {
  readonly credential = input.required<GitCredential>();
  readonly mode = input<ViewMode>('cards');
  readonly selected = input(false);
  readonly canWrite = input(false);
  /** Scoped in-app route to the challenge, or null when its metadata is not available. */
  readonly challengeHref = input<string | null>(null);
  readonly busy = input(false);

  readonly selectedChange = output<boolean>();
  readonly details = output<void>();
  readonly edit = output<void>();
  readonly reduce = output<void>();
  readonly revoke = output<void>();

  readonly selectable = computed(() => this.canWrite() && this.credential().status !== 'REVOKED');
  readonly canReduce = computed(
    () =>
      this.canWrite() &&
      this.credential().status === 'ACTIVE' &&
      this.credential().accessMode === 'READ_WRITE',
  );
  readonly canRevoke = computed(() => this.canWrite() && this.credential().status !== 'REVOKED');
  /** Unknown values from a newer backend stay readable instead of breaking the row. */
  readonly statusKey = computed(() => {
    const status = this.credential().status;
    return status === 'ACTIVE'
      ? 'active'
      : status === 'EXPIRED'
        ? 'expired'
        : status === 'REVOKED'
          ? 'revoked'
          : 'unknown';
  });
  readonly statusTone = computed(() => STATUS_TONE[this.credential().status] ?? 'neutral');
  readonly modeKey = computed(() => {
    const mode = this.credential().accessMode;
    return mode === 'READ_ONLY' ? 'readOnly' : mode === 'READ_WRITE' ? 'readWrite' : 'unknown';
  });
  readonly prefix = computed(() => {
    const prefix = this.credential().tokenPrefix;
    return prefix ? `${prefix}…` : null;
  });
  readonly groupName = computed(() => {
    const group = this.credential().group;
    if (!group) {
      return null;
    }
    return group.name;
  });
  /** The group reference is deleted: keep the historical name, marked as deleted. */
  readonly groupDeleted = computed(() => this.credential().group?.deleted === true);
  readonly challengeAccessible = computed(() => this.credential().challengeAccessible);
  readonly challengeText = computed(() => {
    const title = this.credential().challengeTitle?.trim();
    if (title) {
      return title;
    }
    return null;
  });
  readonly selectLabel = computed(() => this.credential().deviceLabel);

  onSelected(checked: boolean): void {
    this.selectedChange.emit(checked);
  }
}
