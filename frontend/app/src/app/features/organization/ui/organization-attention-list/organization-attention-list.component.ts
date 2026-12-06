import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericAvatar,
  GenericButtonStyle,
  GenericDisclosure,
  GenericStatusIcon,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { AttentionGroup, AttentionKind } from '../../data-access/organization-attention';
import {
  organizationBrandName,
  organizationLogoSrc,
} from '../../data-access/platform-organizations.models';

/** Platform home review list: organizations grouped by what needs a look, each with its next step. */
@Component({
  selector: 'app-organization-attention-list',
  imports: [
    GenericAvatar,
    GenericButtonStyle,
    GenericDisclosure,
    GenericStatusIcon,
    RouterLink,
    TPipe,
  ],
  templateUrl: './organization-attention-list.component.html',
  styleUrl: './organization-attention-list.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OrganizationAttentionListComponent {
  readonly groups = input.required<readonly AttentionGroup[]>();
  /** Branding is written with the creation permission. */
  readonly canEditBrand = input(false);

  protected readonly brandName = organizationBrandName;
  protected readonly logoSrc = organizationLogoSrc;
  /** Closed by default: the count in the header says how many organizations wait for a look. */
  protected readonly open = signal(false);
  protected readonly total = computed(() =>
    this.groups().reduce((sum, group) => sum + group.organizations.length, 0),
  );

  /** Setup gaps open the detail in edit mode for those who may fix them; everyone else gets the read-only view. */
  protected editsInPlace(kind: AttentionKind): boolean {
    if (kind === 'incompleteBranding') return this.canEditBrand();
    return false;
  }
}
