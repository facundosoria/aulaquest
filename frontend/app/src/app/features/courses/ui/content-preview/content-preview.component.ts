import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  ViewEncapsulation,
  computed,
  inject,
  input,
} from '@angular/core';
import { DomSanitizer, type SafeResourceUrl } from '@angular/platform-browser';

import {
  GenericCallout,
  GenericCodeBlock,
  GenericEmptyState,
  GenericIcon,
  GenericTable,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { renderMarkdown } from '../../../community/data-access/markdown-renderer';

import {
  PREVIEW_TABLE_MAX_ROWS,
  VIDEO_EMBED_ORIGINS,
  type ContentPreview,
} from '../../data-access/content-preview';

/** Languages of a code fence that are commands typed in a terminal. */
const SHELL_LANGUAGES = new Set([
  'bash',
  'sh',
  'shell',
  'zsh',
  'console',
  'terminal',
  'cmd',
  'powershell',
]);

/** Rows of a CSV shown per page of the table. */
const TABLE_PAGE_SIZE = 25;

/**
 * Viewer of one course content, already read: a PDF in the browser's viewer, an image, plain text,
 * a CSV as a table, a YouTube or Vimeo video in its player, or a notice when the browser cannot
 * show the file (Word, Excel, PowerPoint).
 */
@Component({
  selector: 'app-content-preview',
  standalone: true,
  imports: [GenericCallout, GenericCodeBlock, GenericEmptyState, GenericIcon, GenericTable, TPipe],
  template: `
    @switch (preview().kind) {
      @case ('pdf') {
        @if (frameUrl(); as frame) {
          <iframe class="viewer viewer-frame" [src]="frame" [title]="title()"></iframe>
        }
      }
      @case ('video') {
        @if (videoUrl(); as video) {
          <iframe
            class="viewer viewer-video"
            [src]="video"
            [title]="title()"
            allow="accelerometer; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share"
            allowfullscreen
            referrerpolicy="strict-origin-when-cross-origin"
          ></iframe>
        }
      }
      @case ('image') {
        @if (imageUrl(); as url) {
          <img class="viewer viewer-image" [src]="url" [alt]="title()" />
        }
      }
      @case ('text') {
        @if (truncated()) {
          <generic-callout tone="info" [title]="'courses.preview.truncatedTitle' | t">
            {{ 'courses.preview.textTruncated' | t }}
          </generic-callout>
        }
        <generic-code-block
          class="viewer"
          [language]="fileName() ? '' : 'text'"
          [filename]="fileName()"
          [code]="text()"
          [showCopyButton]="showCopy()"
        />
      }
      @case ('markdown') {
        @if (truncated()) {
          <generic-callout tone="info" [title]="'courses.preview.truncatedTitle' | t">
            {{ 'courses.preview.textTruncated' | t }}
          </generic-callout>
        }
        <div class="viewer viewer-markdown">
          @for (segment of markdownSegments(); track $index) {
            @if (segment.kind === 'code') {
              <generic-code-block
                [code]="segment.code"
                [appearance]="isShell(segment.language) ? 'terminal' : 'default'"
                [language]="isShell(segment.language) ? terminalLabel() : segment.language"
                [showCopyButton]="true"
              />
            } @else if (segment.kind === 'text') {
              <p class="markdown-plain">{{ segment.text }}</p>
            } @else {
              <div class="markdown-html" [innerHTML]="segment.html"></div>
            }
          }
        </div>
      }
      @case ('table') {
        @if (truncated()) {
          <generic-callout tone="info" [title]="'courses.preview.truncatedTitle' | t">
            {{ 'courses.preview.tableTruncated' | t: { rows: maxRows } }}
          </generic-callout>
        }
        <generic-table
          class="viewer"
          [caption]="title()"
          [columns]="columns()"
          [rows]="rows()"
          [pageSize]="pageSize"
          [emptyMessage]="'courses.preview.emptyTable' | t"
          [striped]="true"
        />
      }
      @default {
        <div class="viewer-empty">
          <generic-empty-state
            appearance="plain"
            layout="stacked"
            [title]="'courses.preview.unsupportedTitle' | t"
            [description]="'courses.preview.unsupportedBody' | t"
          >
            <generic-icon icon name="download" [size]="28" />
          </generic-empty-state>
        </div>
      }
    }
  `,
  styleUrl: './content-preview.component.css',
  encapsulation: ViewEncapsulation.None,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ContentPreviewComponent {
  private readonly document = inject(DOCUMENT);
  private readonly sanitizer = inject(DomSanitizer);
  private readonly i18n = inject(I18nPort);
  private readonly newTabLabel = this.i18n.translate('community.markdown.opensInNewTab');
  protected readonly terminalLabel = this.i18n.translate('courses.preview.terminal');

  /** The file, read and parsed for its viewer. */
  readonly preview = input.required<ContentPreview>();
  /** Title of the content: the accessible name of the frame, the image and the table. */
  readonly title = input.required<string>();
  /** Name of the file, shown over the plain text. */
  readonly fileName = input('');
  /** Offers to copy the plain text, as the viewer of a repository file does. Off for other files. */
  readonly showCopy = input(false);
  /**
   * Address the relative links of a Markdown file resolve against. A repository file sets it to the
   * file's page on GitHub, so `docs/guide.md` or `#setup` opens there in a new tab and never
   * navigates the app to a route that does not exist. Empty: the links resolve against the app.
   */
  readonly linkBase = input('');

  /** A shell snippet reads as a terminal, as the design draws the commands of a lesson. */
  protected isShell(language: string): boolean {
    return SHELL_LANGUAGES.has(language.trim().toLowerCase());
  }

  protected readonly pageSize = TABLE_PAGE_SIZE;
  protected readonly maxRows = PREVIEW_TABLE_MAX_ROWS;

  /**
   * The local copy of the PDF trusted for the frame. It is always a `blob:` URL the page created
   * itself, typed `application/pdf`, so the frame never shows a page from elsewhere.
   */
  protected readonly frameUrl = computed((): SafeResourceUrl | null => {
    const preview = this.preview();
    return preview.kind === 'pdf' && preview.objectUrl.startsWith('blob:')
      ? this.sanitizer.bypassSecurityTrustResourceUrl(preview.objectUrl)
      : null;
  });

  /**
   * The player trusted for the frame: only the YouTube (no-cookie) and Vimeo player addresses, so a
   * video frame never shows a page from any other site.
   */
  protected readonly videoUrl = computed((): SafeResourceUrl | null => {
    const preview = this.preview();
    return preview.kind === 'video' &&
      VIDEO_EMBED_ORIGINS.some(origin => preview.embedUrl.startsWith(origin))
      ? this.sanitizer.bypassSecurityTrustResourceUrl(preview.embedUrl)
      : null;
  });

  protected readonly imageUrl = computed(() => {
    const preview = this.preview();
    return preview.kind === 'image' ? preview.url : null;
  });

  protected readonly text = computed(() => {
    const preview = this.preview();
    return preview.kind === 'text' ? preview.text : '';
  });

  protected readonly markdownSegments = computed(() => {
    const preview = this.preview();
    if (preview.kind !== 'markdown') return [];
    return renderMarkdown(preview.text, {
      hardLineBreaks: false,
      links: {
        baseUrl: this.document.baseURI,
        newTabLabel: this.newTabLabel(),
        relativeBase: this.linkBase() || undefined,
      },
    });
  });

  protected readonly truncated = computed(() => {
    const preview = this.preview();
    return (
      (preview.kind === 'text' || preview.kind === 'markdown' || preview.kind === 'table') &&
      preview.truncated
    );
  });

  /** One column per cell of the widest row; a column without a header is named by its number. */
  protected readonly columns = computed((): GenericTableColumn[] => {
    this.i18n.lang();
    const preview = this.preview();
    if (preview.kind !== 'table') return [];
    const width = Math.max(preview.header.length, ...preview.rows.map(row => row.length));
    return Array.from({ length: width }, (_, index) => ({
      key: columnKey(index),
      header:
        preview.header[index]?.trim() ||
        this.i18n.t('courses.preview.column', { number: index + 1 }),
    }));
  });

  protected readonly rows = computed((): GenericTableRow[] => {
    const preview = this.preview();
    if (preview.kind !== 'table') return [];
    return preview.rows.map((cells, rowIndex) => {
      const row: GenericTableRow = { id: `row-${rowIndex}` };
      this.columns().forEach((_, index) => (row[columnKey(index)] = cells[index] ?? ''));
      return row;
    });
  });
}

function columnKey(index: number): string {
  return `c${index}`;
}
