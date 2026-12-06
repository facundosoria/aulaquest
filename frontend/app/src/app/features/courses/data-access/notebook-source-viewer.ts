import { DOCUMENT } from '@angular/common';
import { DestroyRef, Injectable, computed, inject, resource, signal } from '@angular/core';
import { finalize, firstValueFrom } from 'rxjs';

import { I18nPort } from '../../../core/i18n';
import { ToastService } from '../../../core/services/toast.service';
import {
  CONTENT_PREVIEW_LOADER,
  type ContentPreview,
  contentPreviewKindOf,
  videoEmbedUrlOf,
} from './content-preview';
import { CourseContentService } from './course-content.service';
import { NotebookSource, NotebookSourceText, safeExternalUrl } from './notebook.models';
import { NotebookService } from './notebook.service';

/** What "Ver material" or "Ver" asked to show. */
export type NotebookViewerTarget =
  | {
      readonly origin: 'course';
      readonly cohortId: string;
      readonly contentId: string;
      /** The section that holds it; `null` for a content of the course itself. */
      readonly sectionId: string | null;
      readonly name: string;
    }
  | { readonly origin: 'own'; readonly cohortId: string; readonly source: NotebookSource };

/**
 * Why the text read is shown instead of the file: the original was not kept (added before the
 * backend kept it), it was kept in a format the browser does not show, or it is a web page, which
 * is never framed.
 */
export type NotebookTextNotice = 'notOriginal' | 'otherFormat' | 'link';

/** What the viewer shows once read. */
export type NotebookViewerBody =
  /** A PDF (original or of the course), an image, a text file or a video in its player. */
  | { readonly kind: 'preview'; readonly preview: ContentPreview }
  /** The text read, page by page, with why it is not the file. */
  | {
      readonly kind: 'text';
      readonly text: NotebookSourceText;
      readonly notice: NotebookTextNotice | null;
    }
  /** Nothing the browser can show (a Word of the course, a course link): only its actions. */
  | { readonly kind: 'none' };

/** The type a PDF is shown with. */
const PDF = 'application/pdf';

/** Whether a blob of an own original is a PDF, by its type or, when generic, by its name. */
export function isPdfOriginal(blob: Blob, name: string): boolean {
  const type = blob.type.split(';')[0].trim().toLowerCase();
  if (type === PDF) return true;
  return (!type || type === 'application/octet-stream') && /\.pdf$/i.test(name.trim());
}

/** The request the viewer reads: what to fetch, decided from the target alone. */
type ViewerRequest =
  | { readonly mode: 'course'; readonly id: string; readonly content: CourseContentLike }
  | { readonly mode: 'courseMissing' }
  | { readonly mode: 'link'; readonly cohortId: string; readonly id: string; readonly url: string }
  | {
      readonly mode: 'ownFile';
      readonly cohortId: string;
      readonly id: string;
      readonly name: string;
      readonly original: boolean;
    }
  | { readonly mode: 'ownText'; readonly cohortId: string; readonly id: string };

type CourseContentLike = Parameters<typeof contentPreviewKindOf>[0] & { readonly id: string };

/**
 * The viewer of a notebook source, shown in a modal over the notebook: the material of the course
 * (read as its own viewer reads it), an own file (its original PDF, or the text read from it with
 * why) and an own link or video (the text read, the player of a video, and its original address).
 * External sites are never framed. Every local copy of a PDF is released when another source is
 * shown, when the viewer closes and when the page goes away; a slow answer never shows another one.
 */
@Injectable()
export class NotebookSourceViewer {
  private readonly notebook = inject(NotebookService);
  private readonly contents = inject(CourseContentService);
  private readonly loadPreview = inject(CONTENT_PREVIEW_LOADER);
  private readonly document = inject(DOCUMENT);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  readonly open = signal(false);
  readonly target = signal<NotebookViewerTarget | null>(null);
  /** A download or a new tab is on its way: their buttons wait. */
  readonly busy = signal(false);

  private readonly courseTarget = computed(() => {
    const target = this.target();
    return target?.origin === 'course' ? target : null;
  });

  /** The contents of the section that holds the course source, to find it as Cursos lists it. */
  private readonly courseContents = this.contents.listContents(
    () => this.courseTarget()?.cohortId,
    () => this.courseTarget()?.sectionId ?? undefined,
    () => this.courseTarget()?.sectionId === null,
    { quiet: true },
  );

  /** Heading of the modal: the name of the source. */
  readonly title = computed(() => {
    const target = this.target();
    if (!target) return '';
    return target.origin === 'course' ? target.name : target.source.name;
  });

  /**
   * "Abrir enlace original": the address of an own link or video, or of a link or video of the
   * course; only http or https. External sites are opened, never framed.
   */
  readonly link = computed(() => {
    const target = this.target();
    if (target?.origin === 'own') return safeExternalUrl(target.source.url);
    const request = this.request();
    return request?.mode === 'course' && request.content.type !== 'FILE'
      ? safeExternalUrl(request.content.externalUrl)
      : null;
  });

  /** "Descargar original": an own file kept in a format the browser does not show. */
  readonly downloadable = computed(() => {
    const body = this.body();
    return body?.kind === 'text' && body.notice === 'otherFormat';
  });

  /** "Abrir en pestaña nueva": a file of the course, opened as the course page opens it. */
  readonly courseFileId = computed(() => {
    const request = this.request();
    return request?.mode === 'course' && request.content.type === 'FILE' ? request.id : null;
  });

  private readonly request = computed<ViewerRequest | undefined>(() => {
    const target = this.target();
    if (!target || !this.open()) return undefined;
    if (target.origin === 'course') {
      if (this.courseContents.isLoading()) return undefined;
      if (this.courseContents.error()) return { mode: 'courseMissing' };
      const content = (this.courseContents.value() ?? []).find(
        item => item.id === target.contentId && item.status === 'READY',
      );
      return content ? { mode: 'course', id: content.id, content } : { mode: 'courseMissing' };
    }
    const { cohortId, source } = target;
    const url = safeExternalUrl(source.url);
    if (url) return { mode: 'link', cohortId, id: source.id, url };
    if (source.kind === 'file' || source.kind === 'pdf') {
      return {
        mode: 'ownFile',
        cohortId,
        id: source.id,
        name: source.name,
        // A PDF made from a summary always keeps its file: it is what "Descargar" serves.
        original: source.kind === 'pdf' || source.hasOriginal === true,
      };
    }
    return { mode: 'ownText', cohortId, id: source.id };
  });

  /** The source read for the modal; a new one cancels the previous read. */
  readonly content = resource({
    params: () => this.request(),
    loader: async ({ params, abortSignal }): Promise<NotebookViewerBody> =>
      this.keepObjectUrl(await this.read(params, abortSignal), abortSignal),
  });

  readonly body = computed(() => (this.content.hasValue() ? this.content.value() : null));
  readonly loading = computed(
    () => this.open() && (this.content.isLoading() || this.request() === undefined),
  );
  readonly failed = computed(() => this.content.error() !== undefined);

  /** The original of an own file, kept to download it without asking for it again. */
  private original: Blob | null = null;
  /** The local copy of the PDF on screen, released when replaced, closed or destroyed. */
  private objectUrl: string | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.release());
  }

  /** Shows a source of the course: its file, its video or what the course says of a link. */
  showCourse(cohortId: string, contentId: string, sectionId: string | null, name: string): void {
    this.release();
    this.target.set({ origin: 'course', cohortId, contentId, sectionId, name });
    this.open.set(true);
  }

  /** Shows an own source: its original PDF, the text read from it, or a link with its address. */
  showOwn(cohortId: string, source: NotebookSource): void {
    this.release();
    this.target.set({ origin: 'own', cohortId, source });
    this.open.set(true);
  }

  /** Closes the viewer and releases what it kept. */
  close(): void {
    this.open.set(false);
    this.target.set(null);
    this.release();
  }

  reload(): void {
    this.content.reload();
  }

  /** Saves the original of an own file in a format the browser does not show. */
  downloadOriginal(): void {
    const target = this.target();
    if (!this.original || target?.origin !== 'own') return;
    const url = URL.createObjectURL(this.original);
    const anchor = this.document.createElement('a');
    anchor.href = url;
    anchor.download = target.source.name;
    anchor.click();
    setTimeout(() => URL.revokeObjectURL(url), 0);
  }

  /**
   * Opens the file of the course in a new tab, as the course viewer does: the tab opens inside the
   * click, so the browser does not block it, and goes to the signed link when it arrives. A failure
   * is the global toast.
   */
  openCourseFileInNewTab(): void {
    const id = this.courseFileId();
    if (!id || this.busy()) return;
    const popup = this.document.defaultView?.open('', '_blank');
    if (!popup) {
      this.toast.error(this.i18n.t('courses.resources.popupBlocked'));
      return;
    }
    popup.opener = null;
    popup.document.title = this.i18n.t('courses.resources.opening');
    this.busy.set(true);
    this.contents
      .getDownloadUrl(id, true)
      .pipe(finalize(() => this.busy.set(false)))
      .subscribe({
        next: download => popup.location.replace(download.url),
        error: () => popup.close(),
      });
  }

  private async read(request: ViewerRequest, signal: AbortSignal): Promise<NotebookViewerBody> {
    switch (request.mode) {
      case 'courseMissing':
        return { kind: 'none' };
      case 'course':
        return this.readCourse(request.content, signal);
      case 'link': {
        const embedUrl = videoEmbedUrlOf(request.url);
        if (embedUrl) return { kind: 'preview', preview: { kind: 'video', embedUrl } };
        const text = await firstValueFrom(this.notebook.sourceText(request.cohortId, request.id));
        return { kind: 'text', text, notice: 'link' };
      }
      case 'ownFile':
        return this.readOwnFile(request, signal);
      case 'ownText': {
        const text = await firstValueFrom(this.notebook.sourceText(request.cohortId, request.id));
        return { kind: 'text', text, notice: null };
      }
    }
  }

  private async readCourse(
    content: CourseContentLike,
    signal: AbortSignal,
  ): Promise<NotebookViewerBody> {
    const kind = contentPreviewKindOf(content);
    if (kind === 'none') return { kind: 'none' };
    const embedUrl = videoEmbedUrlOf(content.externalUrl);
    if (kind === 'video' && embedUrl) {
      return { kind: 'preview', preview: { kind: 'video', embedUrl } };
    }
    const download = await firstValueFrom(
      this.contents.getDownloadUrl(content.id, true, { quiet: true }),
    );
    return { kind: 'preview', preview: await this.loadPreview(kind, download.url, signal) };
  }

  /**
   * The original PDF when the backend kept it; otherwise, or when it is not a PDF, the text read.
   * An original the backend no longer has (404) falls back to the text too.
   */
  private async readOwnFile(
    request: Extract<ViewerRequest, { mode: 'ownFile' }>,
    signal: AbortSignal,
  ): Promise<NotebookViewerBody> {
    let blob: Blob | null = null;
    if (request.original) {
      blob = await firstValueFrom(this.notebook.sourceFile(request.cohortId, request.id)).catch(
        () => null,
      );
    }
    if (blob && isPdfOriginal(blob, request.name)) {
      const objectUrl = URL.createObjectURL(new Blob([blob], { type: PDF }));
      return { kind: 'preview', preview: { kind: 'pdf', objectUrl } };
    }
    const text = await firstValueFrom(this.notebook.sourceText(request.cohortId, request.id));
    // A read cancelled meanwhile (another source shown) never keeps its original.
    if (!signal.aborted) this.original = blob;
    return { kind: 'text', text, notice: blob ? 'otherFormat' : 'notOriginal' };
  }

  /**
   * Keeps the local copy of the PDF the viewer shows, releasing the one before. A read that was
   * cancelled meanwhile releases its own copy and is never shown.
   */
  private keepObjectUrl(body: NotebookViewerBody, signal: AbortSignal): NotebookViewerBody {
    const next =
      body.kind === 'preview' && body.preview.kind === 'pdf' ? body.preview.objectUrl : null;
    if (signal.aborted) {
      if (next) URL.revokeObjectURL(next);
      throw new DOMException('Aborted', 'AbortError');
    }
    if (this.objectUrl && this.objectUrl !== next) URL.revokeObjectURL(this.objectUrl);
    this.objectUrl = next;
    return body;
  }

  private release(): void {
    if (this.objectUrl) URL.revokeObjectURL(this.objectUrl);
    this.objectUrl = null;
    this.original = null;
  }
}
