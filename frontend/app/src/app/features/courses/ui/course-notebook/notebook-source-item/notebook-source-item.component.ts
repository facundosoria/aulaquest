import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericDropdown,
  GenericMenuItem,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  NotebookSource,
  isAskable,
  isProcessing,
  safeExternalUrl,
} from '../../../data-access/notebook.models';

/** What the student can do with a source from its menu: open a source, change an own one. */
export type NotebookSourceAction = 'view' | 'edit' | 'note' | 'retry' | 'delete' | 'download';

/**
 * Whether an own source can be opened: a link or a video by its address, a file or PDF once its text
 * was read. A note opens in its editor instead.
 */
export function canViewOwn(source: NotebookSource): boolean {
  if (source.kind === 'link' || source.kind === 'video')
    return safeExternalUrl(source.url) !== null;
  return (source.kind === 'file' || source.kind === 'pdf') && source.state === 'ready';
}

/**
 * One source of the notebook: its checkbox, its state said in words (never only by colour), its
 * labels and, when it failed, why. An own source also has a menu to rename, label, retry or delete;
 * a course source, one to open the real material in the viewer of Cursos.
 */
@Component({
  selector: 'app-notebook-source-item',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericDropdown,
    GenericSpinner,
    TPipe,
  ],
  templateUrl: './notebook-source-item.component.html',
  styleUrl: './notebook-source-item.component.css',
})
export class NotebookSourceItemComponent {
  private readonly i18n = inject(I18nPort);

  readonly source = input.required<NotebookSource>();
  readonly checked = input(false);

  readonly checkedChange = output<boolean>();
  readonly action = output<NotebookSourceAction>();

  protected readonly own = computed(() => this.source().origin === 'own');
  protected readonly askable = computed(() => isAskable(this.source()));
  protected readonly processing = computed(() => isProcessing(this.source()));

  protected readonly menu = computed<GenericMenuItem[]>(() => {
    const source = this.source();
    if (source.origin === 'course') {
      return source.contentId
        ? [{ id: 'view', label: this.i18n.t('courses.notebook.sources.view') }]
        : [];
    }
    const items: GenericMenuItem[] = [];
    if (source.kind === 'pdf' && source.state === 'ready') {
      items.push({ id: 'download', label: this.i18n.t('courses.notebook.sources.downloadPdf') });
    }
    if (canViewOwn(source)) {
      items.push({ id: 'view', label: this.i18n.t('courses.notebook.sources.viewOwn') });
    }
    if (source.kind === 'note') {
      items.push({ id: 'note', label: this.i18n.t('courses.notebook.sources.editNote') });
    }
    items.push({ id: 'edit', label: this.i18n.t('courses.notebook.sources.edit') });
    if (source.failure?.retryable) {
      items.push({ id: 'retry', label: this.i18n.t('courses.notebook.sources.retry') });
    }
    items.push({
      id: 'delete',
      label: this.i18n.t('courses.notebook.sources.delete'),
      danger: true,
    });
    return items;
  });

  protected pick(item: GenericMenuItem): void {
    this.action.emit(item.id as NotebookSourceAction);
  }
}
