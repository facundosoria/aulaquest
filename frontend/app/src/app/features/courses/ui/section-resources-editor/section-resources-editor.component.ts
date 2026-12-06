import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericIcon,
  GenericImportButton,
  GenericInput,
  GenericSelect,
  GenericSelectOption,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  CONTENT_FILE_ACCEPT,
  CONTENT_TITLE_MAX_LENGTH,
  type CourseContentType,
  CourseContent,
  MAX_CONTENT_FILE_BYTES,
  contentTypeLabel,
  validateContentFile,
} from '../../data-access/course-content.models';
import { isHtmlPage } from '../../data-access/html-page';
import {
  syncYouTubeLink,
  youTubeNoticeBodyKey,
  youTubeNoticeTitleKey,
  resolveExternalContent,
  type YouTubeLinkNotice,
} from '../../data-access/youtube-url';

export interface ExternalContentFormValue {
  type: 'LINK' | 'VIDEO_EXTERNAL';
  title: string;
  externalUrl: string;
}

/** Presentational resource manager for a course section. */
/**
 * What the form adds: a file, a link, an external video, a public GitHub repository, or an HTML
 * page written apart.
 */
type ResourceKind = CourseContentType | 'HTML_PAGE';

const RESOURCE_KINDS: readonly ResourceKind[] = [
  'FILE',
  'HTML_INTERACTIVE',
  'LINK',
  'VIDEO_EXTERNAL',
  'GITHUB_REPO',
  'HTML_PAGE',
];

@Component({
  selector: 'app-section-resources-editor',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericIcon,
    GenericImportButton,
    GenericInput,
    GenericSelect,
    GenericSpinner,
    TPipe,
  ],
  template: `
    <section class="resources-editor" aria-labelledby="resources-title">
      <header>
        <h2 id="resources-title">{{ 'courses.resourcesEditor.title' | t }}</h2>
        <p>{{ 'courses.resourcesEditor.subtitle' | t }}</p>
      </header>

      @if (requestError()) {
        <generic-callout tone="danger" [title]="'courses.resourcesEditor.errorTitle' | t">
          <p>{{ requestError() }}</p>
        </generic-callout>
      }

      @if (uploading()) {
        <section class="upload-state" aria-live="polite" aria-busy="true">
          <generic-spinner size="sm" [label]="'courses.resourcesEditor.publishing' | t" />
          <p>{{ 'courses.resourcesEditor.uploadingHint' | t }}</p>
        </section>
      } @else {
        <section class="publish-panel" aria-labelledby="publish-title">
          <h3 id="publish-title">{{ 'courses.resourcesEditor.addTitle' | t }}</h3>
          <generic-select
            [label]="'courses.resourcesEditor.type' | t"
            [options]="resourceTypeOptions()"
            [value]="selectedType()"
            (valueChange)="setSelectedType($event)"
          />
          @if (selectedType() === 'VIDEO_EXTERNAL') {
            <p class="hint">{{ 'courses.resourcesEditor.videoTypeHint' | t }}</p>
          }
          @if (selectedType() === 'FILE' || selectedType() === 'HTML_INTERACTIVE') {
            <div
              class="dropzone"
              [class.is-dragging]="isDragging()"
              (dragover)="onDragOver($event)"
              (dragleave)="onDragLeave($event)"
              (drop)="onDrop($event)"
            >
              <div class="dropzone-content">
                <generic-icon name="upload" [size]="28" class="dropzone-icon" />
                <p class="dropzone-prompt">
                  {{ 'courses.resourcesEditor.dropOrSelect' | t }}
                </p>
                <generic-import-button
                  [label]="'courses.resourcesEditor.selectFile' | t"
                  [accept]="selectedType() === 'HTML_INTERACTIVE' ? '.html,.htm' : fileAccept"
                  [multiple]="false"
                  (filesSelected)="selectFiles($event)"
                />
              </div>
              <p class="hint">
                {{
                  (selectedType() === 'HTML_INTERACTIVE'
                    ? 'courses.resourcesEditor.interactiveHtmlHint'
                    : 'courses.resourcesEditor.fileHint'
                  ) | t
                }}
              </p>
              @if (selectedFiles()[0]; as selectedFile) {
                <p class="selected-file" role="status">
                  {{ 'courses.resourcesEditor.selectedFile' | t }}
                  <strong>{{ selectedFile.name }}</strong>
                </p>
              }
            </div>
            @if (validationError()) {
              <generic-callout tone="danger">
                <p>{{ validationError() }}</p>
              </generic-callout>
            }
            @if (selectedFiles().length > 0) {
              <generic-button variant="primary" [disabled]="uploading()" (click)="submitFile()">
                {{ 'courses.resourcesEditor.publishFile' | t }}
              </generic-button>
            }
          } @else if (selectedType() === 'HTML_PAGE') {
            <p class="hint">{{ 'courses.resourcesEditor.htmlHint' | t }}</p>
            <generic-button variant="primary" (click)="htmlPageRequested.emit()">
              {{ 'courses.resourcesEditor.writeHtml' | t }}
            </generic-button>
          } @else if (selectedType() === 'GITHUB_REPO') {
            <p class="hint">{{ 'courses.resourcesEditor.repositoryHint' | t }}</p>
            <generic-button variant="primary" (click)="repositoryRequested.emit()">
              {{ 'courses.resourcesEditor.chooseRepository' | t }}
            </generic-button>
          } @else {
            <generic-input
              [label]="'courses.sectionForm.title' | t"
              [value]="title()"
              [maxlength]="titleMaxLength"
              [hint]="titleHint()"
              [error]="titleError()"
              (valueChange)="updateTitle($event)"
            />
            <generic-input
              label="URL"
              type="url"
              placeholder="https://..."
              [value]="externalUrl()"
              (valueChange)="onExternalUrlChange($event)"
              (focusout)="onExternalUrlFocusout()"
            />
            @if (youtubeNotice(); as notice) {
              <generic-callout
                [tone]="notice.kind === 'switched' ? 'info' : 'warning'"
                [title]="youtubeNoticeTitle(notice) | t"
              >
                <p>{{ youtubeNoticeBody(notice) | t }}</p>
              </generic-callout>
            }
            <generic-button variant="primary" (click)="submitExternal()">
              {{ 'courses.resourcesEditor.publishResource' | t }}
            </generic-button>
          }
        </section>
      }

      @if (!creationOnly()) {
        <section
          class="list"
          aria-labelledby="published-resources-title"
          [attr.aria-busy]="loading()"
        >
          <h3 id="published-resources-title">{{ 'courses.resourcesEditor.published' | t }}</h3>
          @if (loading()) {
            <div class="loading">
              <generic-spinner [label]="'courses.resourcesEditor.loading' | t" />
            </div>
          } @else if (contents().length === 0) {
            <generic-empty-state
              [title]="'courses.resourcesEditor.emptyTitle' | t"
              [description]="'courses.resourcesEditor.emptyDescription' | t"
            />
          } @else {
            <ul>
              @for (content of contents(); track content.id) {
                <li>
                  <div>
                    <strong>{{ content.title }}</strong>
                    <span>{{ contentLabel(content) | t }} · {{ content.status }}</span>
                  </div>
                  <div class="resource-actions">
                    @if (content.externalUrl; as url) {
                      <a [href]="url" target="_blank" rel="noopener noreferrer">
                        {{ 'courses.resourcesEditor.open' | t }}
                        <span class="sr-only">{{ content.title }}</span>
                      </a>
                    }
                    <generic-button
                      variant="danger"
                      size="sm"
                      (click)="deleteRequested.emit(content.id)"
                    >
                      {{ 'courses.links.delete' | t }}
                    </generic-button>
                  </div>
                </li>
              }
            </ul>
          }
        </section>
      }
    </section>
  `,
  styles: `
    :host {
      display: block;
    }
    .resources-editor,
    .publish-panel,
    .list {
      display: grid;
      gap: 1rem;
    }
    .resources-editor {
      padding: 1.25rem;
      border: 1px solid var(--tpi-border);
      border-radius: 0.75rem;
      background: var(--tpi-surface);
    }
    header h2,
    header p,
    h3,
    .hint,
    .upload-state p {
      margin: 0;
    }
    header p,
    .hint,
    .upload-state p,
    li span {
      color: var(--tpi-text-secondary);
    }
    .publish-panel,
    .upload-state {
      padding: 1rem;
      border: 1px solid var(--tpi-border);
      border-radius: 0.5rem;
    }
    .hint {
      font-size: 0.875rem;
    }
    .dropzone {
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      gap: var(--tpi-space-2);
      padding: var(--tpi-space-4);
      border: 2px dashed var(--tpi-border);
      border-radius: var(--tpi-radius-md);
      background: var(--tpi-surface);
      text-align: center;
      transition:
        border-color 150ms ease,
        background-color 150ms ease;
    }
    .dropzone.is-dragging {
      border-color: var(--tpi-primary);
      background: var(--tpi-surface-subtle, var(--tpi-surface));
    }
    .dropzone-content {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: var(--tpi-space-2);
    }
    .dropzone-icon {
      color: var(--tpi-text-secondary);
    }
    .dropzone-prompt {
      margin: 0;
      font-size: var(--fs-small);
      color: var(--tpi-text-secondary);
    }
    .selected-file {
      margin: 0;
      overflow-wrap: anywhere;
      color: var(--tpi-text);
    }
    .selected-file strong {
      color: var(--tpi-primary);
    }
    .loading {
      display: grid;
      min-height: 8rem;
      place-items: center;
    }
    ul {
      display: grid;
      gap: 0.75rem;
      margin: 0;
      padding: 0;
      list-style: none;
    }
    li {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 1rem;
      padding: 0.875rem;
      border: 1px solid var(--tpi-border);
      border-radius: 0.5rem;
    }
    li div:first-child {
      display: grid;
      gap: 0.25rem;
      min-width: 0;
    }
    .resource-actions {
      display: flex;
      align-items: center;
      flex-wrap: wrap;
      gap: 0.5rem;
    }
    a {
      color: var(--tpi-primary);
      text-decoration: underline;
    }
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip: rect(0, 0, 0, 0);
      white-space: nowrap;
    }
    @media (max-width: 40rem) {
      li {
        align-items: flex-start;
        flex-direction: column;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SectionResourcesEditorComponent {
  /** Same list the upload is validated against, so the picker never offers a file it will refuse. */
  protected readonly fileAccept = CONTENT_FILE_ACCEPT;

  readonly contents = input<readonly CourseContent[]>([]);
  readonly loading = input(false);
  readonly uploading = input(false);
  readonly requestError = input('');
  /** Hides the cohort resource catalogue when this editor is used to finish a roadmap draft. */
  readonly creationOnly = input(false);
  /** HTML pages require a Courses section and are unavailable for cohort-level materials. */
  readonly allowHtmlPage = input(true);
  /** Interactive HTML executes inline scripts and is offered only with its dedicated permission. */
  readonly allowInteractiveHtml = input(false);
  /**
   * Offers «Repositorio de GitHub» as a type. Off where nobody can open the repository board: those
   * screens reach it from their own «Añadir contenido → Repositorio de GitHub» entry.
   */
  readonly allowRepository = input(true);
  readonly fileSelected = output<File>();
  readonly interactiveHtmlSelected = output<File>();
  readonly externalSubmitted = output<ExternalContentFormValue>();
  readonly deleteRequested = output<string>();
  /** «Código HTML»: the page that writes an HTML page for the section takes over. */
  readonly htmlPageRequested = output<void>();
  /** «Repositorio de GitHub»: the page that chooses what students see of it takes over. */
  readonly repositoryRequested = output<void>();

  private readonly i18n = inject(I18nPort);

  readonly isDragging = signal(false);
  readonly validationError = signal('');
  readonly selectedFiles = signal<File[]>([]);
  readonly selectedType = signal<ResourceKind>('FILE');
  readonly title = signal('');
  readonly titleMaxLength = CONTENT_TITLE_MAX_LENGTH;
  readonly titleHint = computed(() => `${this.title().length} / ${this.titleMaxLength}`);
  readonly titleError = signal('');
  readonly externalUrl = signal('');
  readonly youtubeNotice = signal<YouTubeLinkNotice | null>(null);
  readonly youtubeNoticeTitle = youTubeNoticeTitleKey;
  readonly youtubeNoticeBody = youTubeNoticeBodyKey;
  private autoSwitched = false;

  updateTitle(value: string): void {
    this.title.set(value);
    this.titleError.set(
      value.length > this.titleMaxLength
        ? this.i18n.t('courses.resourcesEditor.titleTooLong', { max: this.titleMaxLength })
        : '',
    );
  }
  readonly resourceTypeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const kinds: CourseContentType[] = ['FILE', 'LINK', 'VIDEO_EXTERNAL'];
    if (this.allowRepository()) kinds.push('GITHUB_REPO');
    if (this.allowInteractiveHtml()) kinds.push('HTML_INTERACTIVE');
    return [
      ...kinds.map(value => ({
        value,
        label: this.i18n.t(
          value === 'VIDEO_EXTERNAL'
            ? 'courses.resourcesEditor.videoTypeOption'
            : contentTypeLabel(value),
        ),
      })),
      ...(this.allowHtmlPage()
        ? [{ value: 'HTML_PAGE', label: this.i18n.t('courses.resourcesEditor.htmlType') }]
        : []),
    ];
  });

  setSelectedType(value: string): void {
    const kind = RESOURCE_KINDS.find(candidate => candidate === value);
    if (kind) {
      this.selectedType.set(kind);
      this.validationError.set('');
      this.autoSwitched = false;
      this.syncYouTubeNotice('pick');
    }
  }

  /** Reads a pasted address: a YouTube video switches the type. */
  onExternalUrlChange(value: string): void {
    this.externalUrl.set(value);
    this.validationError.set('');
    this.syncYouTubeNotice('change');
  }

  onExternalUrlFocusout(): void {
    this.syncYouTubeNotice('focusout');
  }

  /** i18n key of what a published content is: an HTML page reads as such, not as a file. */
  contentLabel(content: CourseContent): string {
    return isHtmlPage(content)
      ? 'courses.resourcesEditor.htmlType'
      : contentTypeLabel(content.type);
  }

  selectFiles(files: File[]): void {
    const [file] = files;
    if (file) {
      const fileErrorKey = this.fileErrorKey(file);
      if (fileErrorKey) {
        this.validationError.set(
          this.i18n.t(fileErrorKey, { maxMb: MAX_CONTENT_FILE_BYTES / (1024 * 1024) }),
        );
        this.selectedFiles.set([]);
        return;
      }
    }
    this.validationError.set('');
    this.selectedFiles.set(files.slice(0, 1));
  }

  onDragOver(event: DragEvent): void {
    event.preventDefault();
    event.stopPropagation();
    if (!this.uploading()) {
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
    if (this.uploading()) return;

    const files = event.dataTransfer?.files;
    if (files && files.length > 0) {
      this.selectFiles(Array.from(files));
    }
  }

  submitFile(): void {
    const [file] = this.selectedFiles();
    if (!file) return;
    const fileErrorKey = this.fileErrorKey(file);
    if (fileErrorKey) {
      this.validationError.set(
        this.i18n.t(fileErrorKey, { maxMb: MAX_CONTENT_FILE_BYTES / (1024 * 1024) }),
      );
      return;
    }
    this.validationError.set('');
    if (this.selectedType() === 'HTML_INTERACTIVE') {
      this.interactiveHtmlSelected.emit(file);
    } else {
      this.fileSelected.emit(file);
    }
    this.selectedFiles.set([]);
  }

  private fileErrorKey(file: File): string {
    if (this.selectedType() !== 'HTML_INTERACTIVE') return validateContentFile(file);
    if (!/\.html?$/i.test(file.name)) return 'courses.resourcesEditor.interactiveHtmlFileType';
    if (file.size < 1) return 'courses.content.errors.emptyFile';
    if (file.size > MAX_CONTENT_FILE_BYTES) return 'courses.content.errors.fileTooLarge';
    return '';
  }

  submitExternal(): void {
    const type = this.selectedType();
    if (type !== 'LINK' && type !== 'VIDEO_EXTERNAL') return;
    const title = this.title().trim();
    if (!title) {
      this.titleError.set(this.i18n.t('courses.sectionForm.errors.titleRequired'));
      return;
    }
    if (title.length > this.titleMaxLength) {
      this.titleError.set(
        this.i18n.t('courses.resourcesEditor.titleTooLong', { max: this.titleMaxLength }),
      );
      return;
    }
    this.titleError.set('');
    const resolution = resolveExternalContent(type, this.externalUrl());
    if (resolution.kind === 'blocked') {
      this.youtubeNotice.set({ kind: 'not-a-video' });
      return;
    }
    this.selectedType.set(resolution.type);
    this.externalUrl.set(resolution.url);
    this.externalSubmitted.emit({
      type: resolution.type,
      title,
      externalUrl: resolution.url,
    });
  }

  private syncYouTubeNotice(trigger: 'change' | 'focusout' | 'pick'): void {
    const type = this.selectedType();
    if (type !== 'LINK' && type !== 'VIDEO_EXTERNAL') {
      this.youtubeNotice.set(null);
      return;
    }
    const result = syncYouTubeLink({
      type,
      url: this.externalUrl(),
      autoSwitched: this.autoSwitched,
      trigger,
    });
    this.selectedType.set(result.type);
    this.autoSwitched = result.autoSwitched;
    this.youtubeNotice.set(result.notice);
  }

  /** i18n key of the label of a content type. */
  contentTypeLabel(type: CourseContent['type']): string {
    return contentTypeLabel(type);
  }
}
