import { ChangeDetectionStrategy, Component, computed, input, model, output } from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericMarkupView,
  GenericModal,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../../core/i18n';
import { NotebookViewerBody } from '../../../data-access/notebook-source-viewer';
import { ContentPreviewComponent } from '../../content-preview/content-preview.component';

/**
 * "Ver material" and "Ver" of the notebook: a source in a modal with a close button, as the help
 * manual is previewed. A PDF (the original of an own file, or the course's) shows in the browser's
 * viewer, a video in its player, and otherwise the text read, saying why it is not the file. A link
 * is never framed: the modal offers its original address. It only shows what the page read.
 */
@Component({
  selector: 'app-notebook-source-viewer-modal',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericMarkupView,
    GenericModal,
    GenericSkeleton,
    // Applied by its selector to the <generic-modal> below (focus trap and return).
    OverlayFocusDirective,
    ContentPreviewComponent,
    TPipe,
  ],
  templateUrl: './notebook-source-viewer-modal.component.html',
  styleUrl: './notebook-source-viewer-modal.component.css',
})
export class NotebookSourceViewerModalComponent {
  readonly open = model(false);
  /** Name of the source: the heading and the name of the viewer's frame. */
  readonly name = input('');
  readonly body = input<NotebookViewerBody | null>(null);
  readonly loading = input(false);
  readonly failed = input(false);
  /** Original address of a link or a video; `null` hides "Abrir enlace original". */
  readonly link = input<string | null>(null);
  /** The original of an own file is kept in a format the browser does not show. */
  readonly downloadable = input(false);
  /** A file of the course, which can also open in a new tab. */
  readonly canOpenInNewTab = input(false);
  /** A download or a new tab is on its way. */
  readonly busy = input(false);

  readonly retry = output<void>();
  readonly download = output<void>();
  readonly openInNewTab = output<void>();

  protected readonly pages = computed(() => {
    const body = this.body();
    return body?.kind === 'text' ? body.text.pages : [];
  });
  /** A single page needs no heading of its own. */
  protected readonly paged = computed(() => this.pages().length > 1);
}
