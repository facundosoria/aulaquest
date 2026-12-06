import {
  ChangeDetectionStrategy,
  Component,
  Injector,
  afterNextRender,
  booleanAttribute,
  computed,
  inject,
  input,
  model,
  viewChild,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericMarkdownEditor,
  GenericMarkdownPreview,
  GenericSegmented,
  GenericStatusIcon,
  GenericTooltip,
  type GenericMarkupHeadingLevel,
  type GenericSegmentedOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import type { PostContentFormat } from '../../data-access/community.models';
import { postMarkupFormat } from '../../data-access/content-format';
import { CommunityMarkdownComponent } from '../community-markdown/community-markdown.component';
import { MarkdownToolbarComponent } from '../markdown-toolbar/markdown-toolbar.component';

/**
 * Write / preview editor of the community: the kit's `generic-markdown-editor` (`tabs` variant)
 * with the preview drawn by `app-community-markdown`, the same view the thread uses, so the
 * preview matches what gets published.
 *
 * - `allowHtml` adds a Markdown / HTML selector bound to `format` (questions and answers). Without
 *   it the text is always Markdown (comments).
 * - The formatting toolbar shows only in Markdown mode on the Write tab. It edits the editor's
 *   textarea, found by the id the kit editor exposes; Ctrl/Cmd+B, I and K work from that textarea.
 * - The bar has the toolbar on the left and the format selector on the right. In HTML mode there is
 *   no toolbar, and an info button next to the selector says that only a safe subset is shown.
 *
 * ```html
 * <app-community-content-editor
 *   label="Answer"
 *   [(value)]="text"
 *   [(format)]="format"
 *   [maxLength]="30000"
 * />
 * ```
 */
@Component({
  selector: 'app-community-content-editor',
  imports: [
    GenericButtonStyle,
    GenericMarkdownEditor,
    GenericMarkdownPreview,
    GenericSegmented,
    GenericStatusIcon,
    GenericTooltip,
    CommunityMarkdownComponent,
    MarkdownToolbarComponent,
    TPipe,
  ],
  templateUrl: './community-content-editor.component.html',
  styleUrl: './community-content-editor.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(keydown)': 'onKeydown($event)' },
})
export class CommunityContentEditorComponent {
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);

  /** Visible label of the field. */
  readonly label = input.required<string>();
  readonly placeholder = input('');
  readonly hint = input('');
  readonly error = input('');
  readonly required = input(false, { transform: booleanAttribute });
  readonly disabled = input(false, { transform: booleanAttribute });
  readonly maxLength = input<number | undefined>(undefined);
  readonly showCount = input(false, { transform: booleanAttribute });
  /** Visible rows of the textarea. */
  readonly rows = input(10);
  /** Level a Markdown `#` takes in the preview (see `app-community-markdown`). */
  readonly topHeadingLevel = input<GenericMarkupHeadingLevel>(2);

  /** Offers the Markdown / HTML selector. Off: the text is always Markdown. */
  readonly allowHtml = input(true, { transform: booleanAttribute });

  /** The text, as the backend stores it. */
  readonly value = model('');

  /** Format of the text. Only `MARKDOWN` when `allowHtml` is off. */
  readonly format = model<PostContentFormat>('MARKDOWN');

  private readonly editor = viewChild.required(GenericMarkdownEditor);
  private readonly toolbar = viewChild(MarkdownToolbarComponent);

  /** The format the preview reads the text in. */
  protected readonly previewFormat = computed(() =>
    this.allowHtml() ? postMarkupFormat(this.format()) : 'markdown',
  );

  protected readonly isMarkdown = computed(() => this.previewFormat() === 'markdown');

  protected readonly formatOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      {
        value: 'MARKDOWN',
        label: this.i18n.t('community.richEditor.format.markdown'),
        disabled: this.disabled(),
      },
      {
        value: 'HTML',
        label: this.i18n.t('community.richEditor.format.html'),
        disabled: this.disabled(),
      },
    ];
  });

  /** Moves the focus to the textarea, showing the Write tab first when the preview is open. */
  focus(): void {
    const editor = this.editor();
    if (editor.mode() === 'write') {
      editor.focus();
      return;
    }
    // The textarea stays `hidden` until the Write tab renders, and a hidden element takes no focus.
    this.showWrite();
    afterNextRender(() => editor.focus(), { injector: this.injector });
  }

  /** Shows the Write tab, where the textarea lives. */
  showWrite(): void {
    this.editor().mode.set('write');
  }

  protected onFormatChange(value: string): void {
    if (this.disabled()) return;
    this.format.set(value === 'HTML' ? 'HTML' : 'MARKDOWN');
  }

  /** Ctrl/Cmd+B, I, K and Alt+F10, only when the keys come from the editor's own textarea. */
  protected onKeydown(event: KeyboardEvent): void {
    const toolbar = this.toolbar();
    const target = event.target as HTMLElement | null;
    if (!toolbar || target?.id !== this.editor().textareaId) return;
    toolbar.handleShortcut(event);
  }
}
