import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  linkedSignal,
  output,
} from '@angular/core';

import { GenericButton, GenericCallout, GenericImportButton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { LOGO_ACCEPT } from '../../data-access/organization-logo.models';
import { OrganizationBrandPreviewComponent } from '../organization-brand-preview/organization-brand-preview.component';

/**
 * Logo of an organization: the brand preview plus the actions to pick an image from the device
 * or remove the current one. Presentational: the page runs the upload and passes the state in.
 */
@Component({
  selector: 'app-organization-logo-picker',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericImportButton,
    HelpHintComponent,
    OrganizationBrandPreviewComponent,
    TPipe,
  ],
  templateUrl: './organization-logo-picker.component.html',
  styleUrl: './organization-logo-picker.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OrganizationLogoPickerComponent {
  readonly name = input.required<string>();
  /** Current or locally previewed logo; empty while there is none. */
  readonly logoUrl = input('');
  readonly uploading = input(false);
  readonly disabled = input(false);
  /** The organization does not exist yet: a finished upload is not yet applied, so it is not announced as "updated". */
  readonly deferred = input(false);
  /** Translation key of the message to show, or empty. */
  readonly error = input('');
  /** Translation key of a note shown in the help next to "Logo", e.g. that a change applies at once; empty for none. */
  readonly savedNote = input('');

  readonly fileSelected = output<File>();
  readonly removed = output<void>();

  protected readonly accept = LOGO_ACCEPT;
  protected readonly busy = computed(() => this.uploading() || this.disabled());
  protected readonly labelKey = computed(() => {
    if (this.uploading()) return 'organization.platform.brand.logoUploading';
    return this.logoUrl()
      ? 'organization.platform.brand.logoReplace'
      : 'organization.platform.brand.logoChoose';
  });

  /**
   * Text for the live region: the upload in progress, then whether it left a logo; and a removal,
   * detected as the logo going from set to empty (no page raises `uploading` while deleting).
   */
  protected readonly announcement = linkedSignal<{ uploading: boolean; hasLogo: boolean }, string>({
    source: () => ({ uploading: this.uploading(), hasLogo: !!this.logoUrl() }),
    computation: (state, previous) => {
      if (state.uploading) return 'organization.platform.brand.logoUploading';
      if (!previous || this.error()) return '';
      if (previous.source.uploading && state.hasLogo) {
        return this.deferred()
          ? 'organization.platform.brand.logoReady'
          : 'organization.platform.brand.logoUpdated';
      }
      return previous.source.hasLogo && !state.hasLogo
        ? 'organization.platform.brand.logoRemoved'
        : '';
    },
  });

  protected pick(files: File[]): void {
    const [file] = files;
    if (file) this.fileSelected.emit(file);
  }
}
