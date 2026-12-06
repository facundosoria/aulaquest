import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericButtonStyle, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { BackendEquipmentRow } from '../../../accounting/data-access/accounting-http/backend-accounting.dto';
import { injectCurrentUrl } from '../../../../core/layout/navigation/navigation';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';

/**
 * Absolute path of the student's backpack in Economy (`accounting.routes.ts`): the one with the
 * rows (practical, theory, exercises only). The old Roadmap inventory has no rows.
 */
export const STUDENT_INVENTORY_PATH = '/accounting/inventory';

/**
 * Entry point to "My inventory" for the course on screen. The link always carries the course
 * (`?course=`): without it the Economy page opens the last course seen, or the first one. It also
 * carries the screen it was opened from (`?returnTo=`), so the backpack offers the way back to the
 * challenge. It renders nothing while the course id is unknown. Hiding it from non-students is up
 * to the consumer, which knows the session role. Opened from a challenge, it also names the row
 * of the backpack the challenge uses (`?row=`), so an item equipped there lands in that row.
 */
@Component({
  selector: 'app-inventory-link',
  imports: [RouterLink, GenericButtonStyle, GenericIcon, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (courseId()) {
      <a
        genericButton
        variant="secondary"
        size="sm"
        class="inventory-link"
        [routerLink]="inventoryPath()"
        [queryParams]="queryParams()"
      >
        <generic-icon name="bag" [size]="18" />
        <span>{{ 'inventoryLink.label' | t }}</span>
      </a>
    }
  `,
})
export class InventoryLinkComponent {
  /** Cohort id of the course whose inventory opens; the `course` query param of the page. */
  readonly courseId = input.required<string>();
  /** Row of the backpack the challenge on screen uses; null when the link is not for one. */
  readonly row = input<BackendEquipmentRow | null>(null);

  protected readonly currentUrl = injectCurrentUrl();
  protected readonly inventoryPath = computed(() =>
    scopeOrganizationPath(organizationPathPrefix(this.currentUrl()), STUDENT_INVENTORY_PATH),
  );
  protected readonly queryParams = computed(() => {
    const row = this.row();
    return { course: this.courseId(), returnTo: this.currentUrl(), ...(row ? { row } : {}) };
  });
}
