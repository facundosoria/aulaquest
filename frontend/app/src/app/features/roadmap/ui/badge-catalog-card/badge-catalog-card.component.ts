import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCard,
  GenericText,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

import {
  type BadgeNodeRef,
  badgeDescription,
  badgeName,
} from '../../data-access/badges/badge-text';
import {
  type BadgeCatalog,
  badgeCategory,
  isBadgeEditable,
} from '../../data-access/badges/badges.models';
import type { BadgeIcon } from '../badge-icons/badge-icons';
import type { GenericIcon as PixelIconData } from '../badge-icons/generic-icons';
import { PixelIconComponent } from '../pixel-icon/pixel-icon.component';

/**
 * One badge of the course catalog. Every card has the same three rows (insignia and name,
 * description, tags and actions) so a row of the grid keeps one height whatever the text length.
 * The system badges are read-only: they say so instead of showing actions.
 */
@Component({
  selector: 'app-badge-catalog-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCard,
    GenericText,
    GenericTitle,
    HelpHintComponent,
    PixelIconComponent,
    TPipe,
  ],
  templateUrl: './badge-catalog-card.component.html',
  styleUrl: './badge-catalog-card.component.css',
})
export class BadgeCatalogCardComponent {
  readonly badge = input.required<BadgeCatalog>();
  /** The node the badge is tied to; the sentence of its rule names it and its unit when known. */
  readonly node = input<BadgeNodeRef>();
  /** Rendered insignia image; without it the pixel icon is drawn. */
  readonly imageUrl = input<string>();
  readonly pixelIcon = input.required<BadgeIcon | PixelIconData>();
  /** Whether the person looking can change the course catalog (a teacher). */
  readonly canManage = input(false);
  /** A save or a removal is in flight: the actions wait. */
  readonly busy = input(false);
  /** Help of the badges the teacher can edit. */
  readonly editableHelp = input<HelpTopic>();

  /** The teacher asks for the detail of the badge (the title, stretched over the whole card). */
  readonly open = output<BadgeCatalog>();
  readonly edit = output<BadgeCatalog>();
  readonly remove = output<BadgeCatalog>();
  /** The teacher asks to turn the system badge off in the course, or back on. */
  readonly toggleHidden = output<BadgeCatalog>();

  private readonly i18n = inject(I18nPort);

  /** Name and description in the active language (the fixed badges are stored in Spanish). */
  protected readonly name = computed(() => {
    this.i18n.lang();
    return badgeName(this.i18n, this.badge());
  });
  protected readonly description = computed(() => {
    this.i18n.lang();
    return badgeDescription(this.i18n, { ...this.badge(), node: this.node() });
  });

  protected readonly isSystem = computed(() => this.badge().origin === 'SYSTEM');
  protected readonly editable = computed(() => isBadgeEditable(this.badge()));
  /** A system badge the teacher can turn off or back on. */
  protected readonly hideable = computed(() => this.canManage() && this.isSystem());
  protected readonly ownedByTeacher = computed(
    () => this.canManage() && this.badge().origin === 'TEACHER',
  );
  protected readonly titleId = computed(() => `badge-title-${this.badge().badgeId}`);
  protected readonly categoryExplanationKey = computed(
    () => `badges.catalog.categoryExplanation.${badgeCategory(this.badge())}`,
  );
  protected readonly categoryKey = computed(
    () => `badges.catalog.category.${badgeCategory(this.badge())}`,
  );
}
