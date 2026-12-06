import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  resource,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericDrawer,
  GenericSkeleton,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { CourseContentService } from '../../../courses/data-access/course-content.service';
import {
  CONTENT_PREVIEW_LOADER,
  contentPreviewKindOf,
  type ContentPreview,
  type ContentPreviewKind,
  videoEmbedUrlOf,
} from '../../../courses/data-access/content-preview';
import { isHtmlPage, renderHtmlPage } from '../../../courses/data-access/html-page';
import { ContentPreviewComponent } from '../../../courses/ui/content-preview/content-preview.component';
import { HtmlPageFrameComponent } from '../../../courses/ui/html-page-frame/html-page-frame.component';
import type { NodeMaterial } from '../../data-access/roadmap/roadmap.models';
import {
  embeddedViewerOf,
  isOpenableMaterialUrl,
  isMaterialUrlExpired,
  loadMaterialHtml,
  openableUrlOf,
  probeStorageFile,
  type StorageFileInfo,
} from '../../domain/material-access';
import { materialTypeLabel } from '../labels';

/** How the published material is offered: viewer, direct download or a new tab. */
type MaterialMode = 'view' | 'download' | 'external';

/**
 * How a student reaches the material Courses holds for a content node (T-42.3). Every state is
 * written in text, never only as color: published shows title, type and its action; a draft and
 * an unavailable material say so; no material shows nothing.
 *
 * Courses metadata determines whether a file can be previewed, because its signed Storage URL may
 * have no extension. The metadata-free extension fallback preserves preview behavior for older
 * nodes and mocks. HTML pages are rendered from fetched text in a sandbox with no scripts, never
 * framed directly. Only absolute
 * `https://` or `http://` URLs are linked (the platform storage signs plain http over the tailnet).
 *
 * It is reusable (T-46.3 listens to `opened` to mark the reading). When the URL is expired, or
 * about to be, the action is cancelled and `renewalRequested` asks the parent for a fresh one.
 */
@Component({
  selector: 'app-material-access',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericDrawer,
    GenericSkeleton,
    GenericSpinner,
    HtmlPageFrameComponent,
    ContentPreviewComponent,
    OverlayFocusDirective,
    TPipe,
  ],
  styleUrl: './material-access.component.css',
  template: `
    @if (material(); as m) {
      <section class="material" [attr.aria-label]="'materialAccess.aria' | t">
        @switch (view()) {
          @case ('published') {
            <div class="material-head">
              <p class="material-title">{{ title() }}</p>
              @if (type(); as type) {
                <generic-badge tone="primary" size="sm">{{ typeLabel(type) }}</generic-badge>
              }
            </div>
            <div class="material-actions">
              @switch (mode()) {
                @case ('view') {
                  <generic-button variant="primary" size="sm" block (click)="openViewer()">
                    {{ 'materialAccess.view' | t }}
                  </generic-button>
                  @if (viewer() === 'image' || viewer() === 'video') {
                    <a
                      genericButton
                      variant="secondary"
                      size="sm"
                      block
                      [href]="url()"
                      target="_blank"
                      rel="noopener noreferrer"
                      [attr.aria-label]="linkLabel()"
                      (click)="onOpen($event)"
                    >
                      {{ 'materialAccess.openInNewTab' | t }}
                    </a>
                  }
                }
                @case ('download') {
                  <a
                    genericButton
                    variant="primary"
                    size="sm"
                    block
                    [href]="url()"
                    download
                    [attr.aria-label]="downloadLabel()"
                    (click)="onOpen($event)"
                  >
                    {{ 'materialAccess.download' | t }}
                  </a>
                }
                @default {
                  <a
                    genericButton
                    variant="primary"
                    size="sm"
                    block
                    [href]="url()"
                    target="_blank"
                    rel="noopener noreferrer"
                    [attr.aria-label]="linkLabel()"
                    (click)="onOpen($event)"
                  >
                    {{ 'materialAccess.open' | t }}
                  </a>
                }
              }
            </div>
            @if (viewerOpen()) {
              <generic-drawer
                side="right"
                size="xl"
                [open]="true"
                [title]="title() ?? ('materialAccess.material' | t)"
                [closeLabel]="'materialAccess.closeViewer' | t"
                (closed)="viewerOpen.set(false)"
              >
                @if (viewer() === 'html') {
                  @if (htmlPage.hasValue()) {
                    <app-html-page-frame
                      [document]="htmlPage.value()"
                      [label]="title() ?? ('materialAccess.material' | t)"
                    />
                  } @else if (htmlPage.error()) {
                    <p class="material-error" role="alert">
                      {{ 'materialAccess.htmlFailed' | t }}
                    </p>
                  } @else {
                    <div role="status" aria-busy="true">
                      <span class="visually-hidden">{{ 'materialAccess.htmlLoading' | t }}</span>
                      <generic-skeleton variant="card" />
                    </div>
                  }
                } @else if (preview.hasValue()) {
                  <!-- ui-review: UI-058 is the preview's visible heading input, not tooltip help. -->
                  <app-content-preview
                    [preview]="preview.value()"
                    [title]="title() ?? ('materialAccess.material' | t)"
                    [fileName]="title() ?? ''"
                  />
                } @else if (preview.error()) {
                  <p class="material-error" role="alert">{{ 'materialAccess.viewFailed' | t }}</p>
                } @else {
                  <div class="material-loading" role="status" aria-busy="true">
                    <generic-spinner size="lg" [label]="'materialAccess.viewLoading' | t" />
                  </div>
                }
                @if (viewer() === 'image' || viewer() === 'video') {
                  <p class="viewer-fallback">
                    <a
                      genericButton
                      variant="secondary"
                      size="sm"
                      [href]="url()"
                      target="_blank"
                      rel="noopener noreferrer"
                      [attr.aria-label]="linkLabel()"
                    >
                      {{ 'materialAccess.openInNewTab' | t }}
                    </a>
                  </p>
                }
              </generic-drawer>
            }
          }
          @case ('draft') {
            <generic-callout tone="warning" [title]="title() ?? ('materialAccess.material' | t)">
              {{ 'materialAccess.draftBody' | t }}
            </generic-callout>
          }
          @default {
            <generic-callout tone="info" [title]="'materialAccess.material' | t">
              {{ 'materialAccess.unavailable' | t }}
            </generic-callout>
          }
        }
        @if (failed()) {
          <p class="material-error" role="alert">{{ 'materialAccess.failed' | t }}</p>
        }
      </section>
    }
  `,
})
export class MaterialAccessComponent {
  private readonly i18n = inject(I18nPort);
  private readonly document = inject(DOCUMENT);
  private readonly contentsService = inject(CourseContentService);
  private readonly loadPreview = inject(CONTENT_PREVIEW_LOADER);

  /** Material of the node; absent when it has none linked, and then nothing is shown. */
  readonly material = input<NodeMaterial | undefined>();
  /** Cohort whose Courses metadata determines the material's preview type. */
  readonly courseCohortId = input<string | undefined>();
  /** Courses sections the material may belong to (the unit and its zones). */
  readonly courseSectionIds = input<readonly string[]>([]);
  /** Whether the last attempt to open it failed, so the message is shown. */
  readonly failed = input(false);
  /** Clock used to tell whether the URL expired; replaceable in tests. */
  readonly now = input<() => number>(() => Date.now());
  /** Asks the storage what a file is when Courses does not say; replaceable in tests. */
  readonly probe = input<(url: string, signal: AbortSignal) => Promise<StorageFileInfo>>(
    (url, signal) => probeStorageFile(url, signal),
  );

  /** The student opened the material (viewer, download or new tab). */
  readonly opened = output<void>();
  /** The URL is expired or about to be: the parent must fetch the node detail again and open the new one. */
  readonly renewalRequested = output<void>();

  // Per section, like the simple view: the platform answers `include_sections` with an empty list.
  private readonly contents = this.contentsService.listContentsBySection(
    () => (this.material() ? this.courseCohortId() : undefined),
    () => this.courseSectionIds(),
  );

  private readonly courseContent = computed(() =>
    this.contents.hasValue()
      ? Object.values(this.contents.value() ?? {})
          .flat()
          .find(content => content.id === this.material()?.contentId)
      : undefined,
  );

  /** Courses keeps external links on its content record; node details may omit their access URL. */
  protected readonly url = computed(() => {
    const material = this.material();
    const nodeUrl = openableUrlOf(material);
    if (nodeUrl) return nodeUrl;

    const content = this.courseContent();
    if (!content || content.type === 'FILE') return undefined;
    if (content.type === 'GITHUB_REPO' && content.repository?.visibility === 'PRIVATE') {
      return undefined;
    }
    const externalUrl = content.externalUrl ?? undefined;
    return isOpenableMaterialUrl(externalUrl) ? externalUrl : undefined;
  });

  /** The node detail is authoritative when populated; otherwise use Courses' linked metadata. */
  protected readonly title = computed(() => this.material()?.title ?? this.courseContent()?.title);
  protected readonly type = computed(() => this.material()?.type ?? this.courseContent()?.type);

  /** Viewer from the URL extension, for mocks and older nodes whose URL still has one. */
  private readonly urlViewer = computed(() =>
    embeddedViewerOf(this.url(), this.document.location.origin),
  );

  /** YouTube video player for published external videos, which are not file downloads. */
  private readonly externalVideoPreview = computed(
    (): Extract<ContentPreview, { kind: 'video' }> | null => {
      const material = this.material();
      if (material?.type !== 'VIDEO_EXTERNAL') return null;
      const embedUrl = videoEmbedUrlOf(this.url());
      return embedUrl ? ({ kind: 'video', embedUrl } satisfies ContentPreview) : null;
    },
  );

  /**
   * What the storage says about a file Courses did not describe (the list failed or does not hold
   * it) and whose URL has no extension: asked only once the list settled.
   */
  private readonly storageFile = resource({
    params: () =>
      this.material()?.type === 'FILE' &&
      !this.contents.isLoading() &&
      !this.courseContent() &&
      !this.urlViewer()
        ? this.url()
        : undefined,
    loader: ({ params, abortSignal }) => this.probe()(params, abortSignal),
  });

  /** Viewer kind: Courses metadata first, then the URL extension, then what the storage says. */
  protected readonly viewer = computed((): ContentPreviewKind | 'html' | undefined => {
    if (this.externalVideoPreview()) return 'video';
    const content =
      this.courseContent() ??
      (this.storageFile.hasValue()
        ? { type: 'FILE' as const, externalUrl: null, ...this.storageFile.value() }
        : undefined);
    if (content) return isHtmlPage(content) ? 'html' : contentPreviewKindOf(content);
    return this.urlViewer();
  });

  /** Files with a supported preview are viewable regardless of URL origin or response headers. */
  protected readonly mode = computed((): MaterialMode => {
    if (this.material()?.type === 'VIDEO_EXTERNAL' && this.externalVideoPreview()) return 'view';
    if (this.material()?.type !== 'FILE') return 'external';
    return this.viewer() && this.viewer() !== 'none' ? 'view' : 'download';
  });

  /**
   * Whether the in-page viewer is showing.
   */
  protected readonly viewerOpen = linkedSignal({ source: this.mode, computation: () => false });

  /** Preview bytes are loaded only while the drawer is open. */
  protected readonly preview = resource({
    params: () => {
      const kind = this.viewer();
      const url = this.url();
      const directVideo = this.externalVideoPreview();
      if (this.viewerOpen() && directVideo) return directVideo;
      return this.viewerOpen() && kind && kind !== 'html' && kind !== 'none' && url
        ? { kind, url }
        : undefined;
    },
    loader: async ({ params, abortSignal }) => {
      if ('embedUrl' in params) return params;
      return this.keepObjectUrl(await this.loadPreview(params.kind, params.url, abortSignal));
    },
  });

  /** The HTML page the viewer shows, read only while it is open, sanitized and wrapped. */
  protected readonly htmlPage = resource({
    params: () =>
      this.viewerOpen() && this.viewer() === 'html'
        ? { url: this.url() ?? '', title: this.title() ?? '' }
        : undefined,
    loader: async ({ params, abortSignal }) =>
      renderHtmlPage(await this.loadHtml()(params.url, abortSignal), params.title),
  });

  /** Reads the text of an HTML page; replaceable in tests. */
  readonly loadHtml = input<(url: string, signal: AbortSignal) => Promise<string>>((url, signal) =>
    loadMaterialHtml(url, signal),
  );

  /** The local copy of a PDF preview, released when replaced or when the page goes away. */
  private objectUrl: string | undefined;

  constructor() {
    effect(() => {
      if (!this.viewerOpen()) this.releaseObjectUrl();
    });
    inject(DestroyRef).onDestroy(() => this.releaseObjectUrl());
  }

  /** Swaps the local copy on screen, releasing the previous one. */
  private keepObjectUrl(next: ContentPreview): ContentPreview {
    const nextUrl = next.kind === 'pdf' ? next.objectUrl : undefined;
    if (this.objectUrl && this.objectUrl !== nextUrl) URL.revokeObjectURL(this.objectUrl);
    this.objectUrl = nextUrl;
    return next;
  }

  /** Releases the local PDF copy when the drawer closes or the component is destroyed. */
  private releaseObjectUrl(): void {
    if (this.objectUrl) URL.revokeObjectURL(this.objectUrl);
    this.objectUrl = undefined;
  }

  /** What to show: a published material without an openable URL reads as unavailable. */
  protected readonly view = computed((): 'published' | 'draft' | 'unavailable' => {
    const status = this.material()?.status;
    if (status === 'published') return this.url() ? 'published' : 'unavailable';
    return status === 'draft' ? 'draft' : 'unavailable';
  });

  protected readonly linkLabel = computed(() => {
    this.i18n.lang();
    const title = this.title();
    const open = title
      ? this.i18n.t('materialAccess.openNamed', { title })
      : this.i18n.t('materialAccess.open');
    return `${open} ${this.i18n.t('materialAccess.newTab')}`;
  });

  protected readonly downloadLabel = computed(() => {
    this.i18n.lang();
    const title = this.title();
    return title
      ? this.i18n.t('materialAccess.downloadNamed', { title })
      : this.i18n.t('materialAccess.download');
  });

  protected typeLabel(type: string): string {
    this.i18n.lang();
    return materialTypeLabel(this.i18n, type);
  }

  /** Opens the in-page viewer, or asks for a fresh URL first when it is expired or about to be. */
  protected openViewer(): void {
    if (isMaterialUrlExpired(this.material()?.accessUrlExpiresAt, this.now()())) {
      this.renewalRequested.emit();
      return;
    }
    this.viewerOpen.set(true);
    this.opened.emit();
  }

  /** Follows the link (new tab or download), or asks for a fresh URL when it is about to expire. */
  protected onOpen(event: MouseEvent): void {
    if (isMaterialUrlExpired(this.material()?.accessUrlExpiresAt, this.now()())) {
      event.preventDefault();
      this.renewalRequested.emit();
      return;
    }
    this.opened.emit();
  }
}
