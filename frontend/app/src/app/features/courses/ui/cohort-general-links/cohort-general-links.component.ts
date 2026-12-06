import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericButton, GenericConfirmModal, GenericIcon, GenericInput } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';

import { CONTENT_TITLE_MAX_LENGTH } from '../../data-access/course-content.models';
import { CourseGeneralLink } from '../../data-access/cohort-settings.models';

/** Maximum character length allowed for a general link's name. */
export const MAX_LINK_NAME_LENGTH = CONTENT_TITLE_MAX_LENGTH;
/** Maximum character length allowed for a general link's description. */
export const MAX_LINK_DESCRIPTION_LENGTH = 150;

/**
 * Presentational component to manage and display course general links
 * (e.g. Discord, Drive, WhatsApp, YouTube) with name, description, and link.
 */
@Component({
  selector: 'app-cohort-general-links',
  standalone: true,
  imports: [GenericButton, GenericConfirmModal, GenericIcon, GenericInput, TPipe],
  templateUrl: './cohort-general-links.component.html',
  styleUrl: './cohort-general-links.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortGeneralLinksComponent {
  private readonly i18n = inject(I18nPort);

  readonly maxNameLength = MAX_LINK_NAME_LENGTH;
  readonly maxDescriptionLength = MAX_LINK_DESCRIPTION_LENGTH;
  readonly links = input<CourseGeneralLink[]>([]);
  readonly disabled = input<boolean>(false);

  readonly linksChange = output<CourseGeneralLink[]>();

  protected readonly isFormOpen = signal<boolean>(false);
  protected readonly editingIndex = signal<number | null>(null);
  /** The link waiting for its delete confirmation, or null. Kept by itself, not by position. */
  protected readonly deletingLink = signal<CourseGeneralLink | null>(null);
  protected readonly deleteConfirmOpen = signal<boolean>(false);
  protected readonly deletingName = computed(() => this.deletingLink()?.name ?? '');

  protected readonly formName = signal<string>('');
  protected readonly formDescription = signal<string>('');
  protected readonly formUrl = signal<string>('');
  /** Each validation message goes under its own field. */
  protected readonly nameError = signal<string>('');
  protected readonly descriptionError = signal<string>('');
  protected readonly urlError = signal<string>('');

  openAddForm(): void {
    if (this.disabled()) return;
    this.editingIndex.set(null);
    this.formName.set('');
    this.formDescription.set('');
    this.formUrl.set('');
    this.clearErrors();
    this.isFormOpen.set(true);
  }

  openEditForm(index: number): void {
    if (this.disabled()) return;
    const current = this.links()[index];
    if (!current) return;
    this.editingIndex.set(index);
    this.formName.set(current.name);
    this.formDescription.set(current.description);
    this.formUrl.set(current.url);
    this.clearErrors();
    this.isFormOpen.set(true);
  }

  private clearErrors(): void {
    this.nameError.set('');
    this.descriptionError.set('');
    this.urlError.set('');
  }

  closeForm(): void {
    this.isFormOpen.set(false);
    this.editingIndex.set(null);
    this.clearErrors();
  }

  saveLink(): void {
    if (this.disabled()) return;

    const name = this.formName().trim();
    const description = this.formDescription().trim();
    let url = this.formUrl().trim();

    this.nameError.set(
      !name
        ? this.i18n.t('courses.links.nameRequired')
        : name.length > MAX_LINK_NAME_LENGTH
          ? this.i18n.t('courses.links.nameTooLong', { max: MAX_LINK_NAME_LENGTH })
          : '',
    );
    this.descriptionError.set(
      description.length > MAX_LINK_DESCRIPTION_LENGTH
        ? this.i18n.t('courses.links.descriptionTooLong', { max: MAX_LINK_DESCRIPTION_LENGTH })
        : '',
    );
    this.urlError.set(url ? '' : this.i18n.t('courses.links.urlRequired'));
    if (this.nameError() || this.descriptionError() || this.urlError()) {
      return;
    }

    if (!/^https?:\/\//i.test(url)) {
      url = `https://${url}`;
    }

    const currentLinks = [...this.links()];
    const index = this.editingIndex();

    if (index !== null && index >= 0 && index < currentLinks.length) {
      currentLinks[index] = {
        ...currentLinks[index],
        name,
        description,
        url,
      };
    } else {
      currentLinks.push({
        id: `link-${Date.now()}-${Math.random().toString(36).substring(2, 7)}`,
        name,
        description,
        url,
      });
    }

    this.linksChange.emit(currentLinks);
    this.closeForm();
  }

  askDeleteLink(index: number): void {
    const link = this.links()[index];
    if (this.disabled() || !link) return;
    this.deletingLink.set(link);
    this.deleteConfirmOpen.set(true);
  }

  confirmDeleteLink(): void {
    const link = this.deletingLink();
    this.deletingLink.set(null);
    if (!link) return;
    // The list may have changed while the question was open: look the position up now.
    // Same key the list tracks by: a saved link may come without id.
    const key = (item: CourseGeneralLink): string => item.id || item.url;
    const index = this.links().findIndex(item => key(item) === key(link));
    if (index >= 0) this.deleteLink(index);
  }

  deleteLink(index: number): void {
    if (this.disabled()) return;
    const currentLinks = this.links().filter((_, i) => i !== index);
    this.linksChange.emit(currentLinks);
  }
}
