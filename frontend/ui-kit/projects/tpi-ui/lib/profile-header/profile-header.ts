import {
  ChangeDetectionStrategy,
  Component,
  booleanAttribute,
  computed,
  input,
  output,
} from '@angular/core';
import { GenericAvatar } from '../avatar/avatar';
import { GenericBadge } from '../badge/badge';
import { GenericButton } from '../button/button';
import { GenericNavTabItem, GenericNavTabs } from '../nav-tabs/nav-tabs';
import { imageFallback } from '../image-fallback';
import { mergeLabels } from '../labels';
import { GenericTitle } from '../title/title';

/** Texts of the profile header. Every visible or announced text can be overridden. */
export interface GenericProfileHeaderLabels {
  /** Visible text of the banner action. */
  changeBanner: string;
  /** Accessible name of the banner action; keep the visible text inside it (WCAG 2.5.3). */
  changeBannerAria: string;
  /** Visible text of the photo action. */
  changePhoto: string;
  /** Accessible name of the photo action; keep the visible text inside it (WCAG 2.5.3). */
  changePhotoAria: string;
  /** Placeholder shown instead of an empty description on the user's own profile. */
  emptyDescription: string;
  /** Action shown next to the empty description. */
  addDescription: string;
  /** Action shown next to an existing description. */
  editDescription: string;
  /** Accessible name of the tabs navigation landmark. */
  tabsNav: string;
}

const DEFAULT_PROFILE_HEADER_LABELS: GenericProfileHeaderLabels = {
  changeBanner: 'Cambiar banner',
  changeBannerAria: 'Cambiar banner del perfil',
  changePhoto: 'Cambiar foto',
  changePhotoAria: 'Cambiar foto de perfil',
  emptyDescription: 'Todavía no escribiste una descripción.',
  addDescription: 'Agregar descripción',
  editDescription: 'Editar descripción',
  tabsNav: 'Secciones del perfil',
};

let nextId = 0;

/**
 * Cover of the profile page: banner, photo, name with role, email, description, «Miembro desde»
 * and the profile tabs. Presentational: the edit actions only emit, so the consumer opens its own
 * file picker, menu or form.
 */
@Component({
  selector: 'generic-profile-header',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericAvatar, GenericBadge, GenericButton, GenericNavTabs, GenericTitle],
  templateUrl: './profile-header.html',
  styleUrl: './profile-header.css',
})
export class GenericProfileHeader {
  /** Full name, rendered as the page heading. */
  readonly name = input.required<string>();
  /** Role shown as a badge next to the name; empty hides it. */
  readonly roleLabel = input('');
  /** Email shown next to the role; empty hides it. */
  readonly email = input('');
  /** Free description of the user; empty shows the placeholder only when `editable`. */
  readonly description = input<string, string | null | undefined>('', {
    transform: value => value?.trim() ?? '',
  });
  /** Already written «Miembro desde …» line; empty hides it. */
  readonly memberSinceLabel = input('');
  /** Photo URL; without it the avatar shows the initials of `name`. */
  readonly avatarUrl = input<string | null | undefined>(null);
  /** Banner image URL; without it, or if it fails to load, the banner uses the accent colour. */
  readonly bannerUrl = input<string | null | undefined>(null);
  /** Profile sections, rendered with `generic-nav-tabs`; an empty list hides the tab row. */
  readonly tabs = input<GenericNavTabItem[]>([]);
  /** Id of the current tab; empty lets `generic-nav-tabs` derive it from the router. */
  readonly activeTab = input('');
  /** Whether this is the user's own profile: shows the banner, photo and description actions. */
  readonly editable = input(false, { transform: booleanAttribute });
  /** Overrides for the default Spanish texts. */
  readonly labels = input<Partial<GenericProfileHeaderLabels>>({});
  /** Heading level of the name: 1 for the profile screen, 2 when the page already has its own h1. */
  readonly level = input<1 | 2>(1);

  /** Emitted when «Cambiar banner» is activated. */
  readonly changeBanner = output<void>();
  /** Emitted when «Cambiar foto» is activated. */
  readonly changePhoto = output<void>();
  /** Emitted when «Agregar descripción» or «Editar descripción» is activated. */
  readonly editDescription = output<void>();

  protected readonly titleId = `generic-profile-header-title-${nextId++}`;

  /** Banner image to draw, or `null` to keep the accent colour (no URL, or it failed to load). */
  protected readonly banner = imageFallback(this.bannerUrl);

  /** Defaults merged with the overrides; keys set to `undefined` keep their default. */
  protected readonly text = computed(() =>
    mergeLabels(DEFAULT_PROFILE_HEADER_LABELS, this.labels()),
  );

  /** Whether there is a name to read: an empty one leaves the section without an accessible name. */
  protected readonly hasName = computed(() => !!this.name().trim());

  protected readonly showDescriptionRow = computed(() => !!this.description() || this.editable());
}
