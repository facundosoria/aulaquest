import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/**
 * Entry to the moderation tray of a cohort, for the community screens to place in their
 * header. It renders nothing unless the caller may manage reports, so a student never sees
 * a door that only leads to a denial.
 *
 * Presentational: the host reads `canManageReports` from the `CommunityStore` the access
 * guard already filled, so this button never asks the backend on its own.
 */
@Component({
  selector: 'app-community-moderation-link',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButtonStyle, RouterLink, TPipe],
  template: `
    @if (canManageReports()) {
      <a genericButton variant="secondary" size="sm" [routerLink]="path()">
        {{ 'community.moderation.entry.label' | t }}
      </a>
    }
  `,
})
export class ModerationLinkComponent {
  /** Cohort whose tray the button opens. */
  readonly cohortId = input.required<string>();

  /** Whether the caller may list and resolve reports in this cohort (`canManageReports`). */
  readonly canManageReports = input(false);

  /** Absolute route of the tray, where the community module mounts it. */
  protected readonly path = computed(() => [
    '/courses',
    this.cohortId(),
    'community',
    'moderation',
  ]);
}
