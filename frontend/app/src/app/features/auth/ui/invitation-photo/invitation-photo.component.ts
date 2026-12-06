import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericAvatar, GenericButton, GenericCallout, GenericImportButton } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ImageCropDialogComponent } from '../../../../core/ui/image-crop-dialog/image-crop-dialog.component';

const AVATAR_TYPES = ['image/jpeg', 'image/png', 'image/webp'];
const AVATAR_MAX_BYTES = 5 * 1024 * 1024;

/**
 * Photo picker of the invitation registrations (staff and student): the picked image is first
 * adjusted in the crop dialog and only the adjusted file leaves through {@link photoApplied}.
 * The page owns the upload and the photo state; this component owns what is on screen while the
 * person picks it. The i18n texts of the screen live under `keyPrefix`; anything projected is
 * shown under the picker.
 */
@Component({
  selector: 'app-invitation-photo',
  standalone: true,
  imports: [
    GenericAvatar,
    GenericButton,
    GenericCallout,
    GenericImportButton,
    ImageCropDialogComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './invitation-photo.component.html',
  styleUrl: './invitation-photo.component.css',
})
export class InvitationPhotoComponent {
  private readonly i18n = inject(I18nPort);

  /** Full name, for the initials shown while there is no photo. */
  readonly name = input.required<string>();
  /** Object URL of the photo the page holds. */
  readonly preview = input<string | null>(null);
  readonly hasPhoto = input(false);
  /** True while the page uploads the adjusted photo. */
  readonly uploading = input(false);
  /** Upload failure shown inside the crop dialog, which stays open to retry. */
  readonly uploadError = input<string | null>(null);
  /** A photo problem the page found after the upload (the service refused it). */
  readonly error = input<string | null>(null);
  /** i18n prefix holding `photoHint`, `choosePhoto`, `uploadingPhoto`, `removePhoto`, `noPhotoNotice`, `invalidPhotoType` and `photoTooLarge`. */
  readonly keyPrefix = input.required<string>();

  /** The adjusted photo, ready to upload. */
  readonly photoApplied = output<File>();
  readonly photoRemoved = output<void>();
  /** The picked file was refused before the crop (type or size). */
  readonly photoRejected = output<void>();

  /** The picked image waiting in the crop dialog. */
  protected readonly draft = signal<File | null>(null);
  private readonly validationError = signal<string | null>(null);
  protected readonly shownError = computed(() => this.validationError() ?? this.error());

  constructor() {
    // The crop closes once the page finished the upload without an error: the upload ended, or
    // the page already holds the new photo.
    let wasUploading = false;
    let lastPreview = this.preview();
    effect(() => {
      const uploading = this.uploading();
      const preview = this.preview();
      const finished = (wasUploading && !uploading) || preview !== lastPreview;
      if (finished && !uploading && !this.uploadError()) this.draft.set(null);
      wasUploading = uploading;
      lastPreview = preview;
    });
  }

  /** Client-side checks are UX only; users-service is the authority. */
  protected onSelected(files: File[]): void {
    const file = files[0];
    if (!file || this.uploading()) return;

    if (!AVATAR_TYPES.includes(file.type)) {
      this.validationError.set(this.i18n.t(`${this.keyPrefix()}.invalidPhotoType`));
      this.photoRejected.emit();
      return;
    }
    if (file.size > AVATAR_MAX_BYTES) {
      this.validationError.set(this.i18n.t(`${this.keyPrefix()}.photoTooLarge`));
      this.photoRejected.emit();
      return;
    }
    this.validationError.set(null);
    this.draft.set(file);
  }

  protected cancel(): void {
    if (this.uploading()) return;
    this.draft.set(null);
  }

  protected remove(): void {
    this.validationError.set(null);
    this.photoRemoved.emit();
  }
}
