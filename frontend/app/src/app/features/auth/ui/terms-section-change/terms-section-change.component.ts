import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericBadge } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { Role, TermsOfServiceDocument } from '../../../../core/models/auth.model';

/** Compares text ignoring how it is wrapped: only a change of words counts as a change. */
function normalized(text: string | undefined): string {
  return (text ?? '').replace(/\s+/g, ' ').trim();
}

/**
 * Says whether the section of the person's own role changed between two versions of the terms.
 * A version is accepted as a whole and the change summary speaks for every role, so someone
 * whose section did not move would otherwise have to guess. Shows nothing until both versions
 * are known.
 */
@Component({
  selector: 'app-terms-section-change',
  standalone: true,
  imports: [GenericBadge, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './terms-section-change.component.html',
  styleUrl: './terms-section-change.component.css',
})
export class TermsSectionChangeComponent {
  private readonly i18n = inject(I18nPort);

  /** Whose section is compared. */
  readonly role = input.required<Role>();
  /** The older version. */
  readonly from = input<TermsOfServiceDocument | undefined>();
  /** The newer version. */
  readonly to = input<TermsOfServiceDocument | undefined>();

  /** `null` while a version is missing; otherwise whether the role's section is the same. */
  protected readonly unchanged = computed<boolean | null>(() => {
    const older = this.from();
    const newer = this.to();
    if (!older || !newer) return null;
    const role = this.role();
    return normalized(older.sections[role]) === normalized(newer.sections[role]);
  });

  protected readonly roleLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`navbar.roles.${this.role()}`);
  });
}
