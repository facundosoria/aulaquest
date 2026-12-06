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

import {
  GenericButton,
  GenericCallout,
  GenericIcon,
  GenericImportButton,
  GenericInput,
  GenericSegmented,
  type GenericSegmentedOption,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  CONTENT_TITLE_MAX_LENGTH,
  CONTENT_URL_MAX_LENGTH,
  MAX_CONTENT_FILE_BYTES,
  contentTypeLabel,
  validateContentFile,
  validateExternalUrl,
  type CourseContent,
  type CourseContentDraft,
} from '../../data-access/course-content.models';

export type AllowedContentType = 'FILE' | 'LINK' | 'VIDEO_EXTERNAL';

/**
 * Presentation form for a file, link or external video. It emits a draft for the page container
 * to publish, without opening another modal dialog (HU-69, #582).
 */
@Component({
  selector: 'app-section-content-uploader',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericIcon,
    GenericImportButton,
    GenericInput,
    GenericSegmented,
    GenericSpinner,
    TPipe,
  ],
  templateUrl: './section-content-uploader.component.html',
  styleUrl: './section-content-uploader.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SectionContentUploaderComponent {
  readonly allowedTypes = input<readonly AllowedContentType[]>(['FILE', 'LINK', 'VIDEO_EXTERNAL']);
  readonly publishing = input(false);
  readonly publishError = input<string | null>(null);
  readonly publishedContent = input<CourseContent | null>(null);

  readonly publishRequested = output<CourseContentDraft>();

  private readonly i18n = inject(I18nPort);

  readonly selectedType = signal<AllowedContentType>('FILE');
  readonly isDragging = signal(false);
  readonly selectedFiles = signal<File[]>([]);
  readonly title = signal('');
  readonly titleMaxLength = CONTENT_TITLE_MAX_LENGTH;
  readonly titleHint = computed(() => `${this.title().length} / ${this.titleMaxLength}`);
  readonly externalUrl = signal('');
  /** A file the browser already knows it cannot publish (type or size); no field to put it on. */
  readonly validationError = signal('');
  /** Field errors of the link form, shown under their own input. */
  readonly titleError = signal('');
  readonly urlError = signal('');
  readonly requestError = computed(() => {
    const validationError = this.validationError();
    return validationError !== '' ? validationError : (this.publishError() ?? '');
  });
  readonly lastDraft = signal<CourseContentDraft | null>(null);

  private readonly resetAfterPublish = effect(() => {
    if (!this.publishedContent()) return;
    this.lastDraft.set(null);
    this.selectedFiles.set([]);
    this.title.set('');
    this.externalUrl.set('');
    this.validationError.set('');
  });

  readonly typeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return this.allowedTypes().map(type => ({
      value: type,
      label: this.i18n.t(contentTypeLabel(type)),
    }));
  });

  onTypeChange(value: string): void {
    this.selectedType.set(value as AllowedContentType);
    this.validationError.set('');
    this.titleError.set('');
  }

  selectFiles(files: File[]): void {
    const [file] = files;
    if (file) {
      const fileErrorKey = validateContentFile(file);
      if (fileErrorKey) {
        this.validationError.set(
          this.i18n.t(fileErrorKey, { maxMb: MAX_CONTENT_FILE_BYTES / (1024 * 1024) }),
        );
        this.selectedFiles.set([]);
        return;
      }
    }
    this.selectedFiles.set(files.slice(0, 1));
    this.validationError.set('');
  }

  onDragOver(event: DragEvent): void {
    event.preventDefault();
    event.stopPropagation();
    if (!this.publishing()) {
      this.isDragging.set(true);
    }
  }

  onDragLeave(event: DragEvent): void {
    event.preventDefault();
    event.stopPropagation();
    const currentTarget = event.currentTarget as HTMLElement | null;
    const relatedTarget = event.relatedTarget as Node | null;
    if (currentTarget && relatedTarget && currentTarget.contains(relatedTarget)) {
      return;
    }
    this.isDragging.set(false);
  }

  onDrop(event: DragEvent): void {
    event.preventDefault();
    event.stopPropagation();
    this.isDragging.set(false);
    if (this.publishing()) return;

    const files = event.dataTransfer?.files;
    if (files && files.length > 0) {
      this.selectFiles(Array.from(files));
    }
  }

  publishSelectedContent(): void {
    if (this.selectedType() === 'FILE') {
      this.submitFile();
      return;
    }
    this.submitExternal();
  }

  submitFile(): void {
    const file = this.selectedFiles()[0];
    if (!file) return;

    const fileErrorKey = validateContentFile(file);
    if (fileErrorKey) {
      const errorMsg = this.i18n.t(fileErrorKey, {
        maxMb: MAX_CONTENT_FILE_BYTES / (1024 * 1024),
      });
      this.validationError.set(errorMsg);
      return;
    }

    const draft: CourseContentDraft = {
      type: 'FILE',
      title: file.name,
      file,
    };
    this.requestPublish(draft);
  }

  submitExternal(): void {
    const type = this.selectedType();
    if (type !== 'LINK' && type !== 'VIDEO_EXTERNAL') return;

    const title = this.title().trim();
    const urlErrorKey = validateExternalUrl(this.externalUrl());
    if (!title) {
      this.titleError.set(this.i18n.t('courses.sectionForm.errors.titleRequired'));
    } else if (title.length > this.titleMaxLength) {
      this.titleError.set(
        this.i18n.t('courses.sectionForm.errors.titleLength', { max: this.titleMaxLength }),
      );
    } else {
      this.titleError.set('');
    }
    this.urlError.set(
      urlErrorKey ? this.i18n.t(urlErrorKey, { maxLength: CONTENT_URL_MAX_LENGTH }) : '',
    );
    if (!title || title.length > this.titleMaxLength || urlErrorKey) return;

    const draft: CourseContentDraft = {
      type: type,
      title,
      url: this.externalUrl().trim(),
    };
    this.requestPublish(draft);
  }

  retry(): void {
    const draft = this.lastDraft();
    if (draft) {
      this.requestPublish(draft);
    }
  }

  private requestPublish(draft: CourseContentDraft): void {
    this.validationError.set('');
    this.lastDraft.set(draft);
    this.publishRequested.emit(draft);
  }
}
