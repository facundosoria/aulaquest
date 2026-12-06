import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import {
  GenericAvatar,
  GenericButtonStyle,
  GenericCallout,
  GenericIcon,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { NoteTile } from '../../data-access/notes.models';

@Component({
  selector: 'app-notes-strip',
  imports: [GenericAvatar, GenericButtonStyle, GenericCallout, GenericIcon, GenericSpinner, TPipe],
  templateUrl: './notes-strip.component.html',
  styleUrl: './notes-strip.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotesStripComponent {
  readonly tiles = input<readonly NoteTile[]>([]);
  readonly ownEmpty = input(false);
  readonly busy = input(false);
  readonly loading = input(false);
  readonly hasMore = input(false);
  readonly partial = input(false);
  readonly readError = input<string | null>(null);
  readonly selectedAuthorId = input<string | null>(null);
  readonly detailsId = input('chat-notes-detail');
  readonly selectNote = output<string>();
  readonly retry = output<void>();
  readonly loadMore = output<void>();

  select(tile: NoteTile): void {
    if (!this.busy()) this.selectNote.emit(tile.authorId);
  }

  onScroll(event: Event): void {
    const track = event.target as HTMLElement;
    if (track.scrollWidth <= track.clientWidth) return;
    if (track.scrollWidth - track.clientWidth - track.scrollLeft <= track.clientWidth / 3) {
      this.requestMore();
    }
  }

  requestMore(): void {
    if (this.hasMore() && !this.loading() && !this.readError()) {
      this.loadMore.emit();
    }
  }
}
