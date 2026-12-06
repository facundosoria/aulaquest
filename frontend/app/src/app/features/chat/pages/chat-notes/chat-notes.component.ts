import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { finalize } from 'rxjs';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericIcon,
  GenericSpinner,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { TokenStoreService } from '../../../../core/services/token-store.service';

import { NotesSessionService } from '../../data-access/notes-session.service';
import {
  NOTES_TEXT_LIMIT,
  noteTiles,
  notesProblemKey,
  prepareNoteText,
} from '../../data-access/notes.logic';
import { NotePerson } from '../../data-access/notes.models';
import { NotesStripComponent } from '../../ui/notes-strip/notes-strip.component';

let nextNotesId = 0;

@Component({
  selector: 'app-chat-notes',
  imports: [
    NotesStripComponent,
    GenericButtonStyle,
    GenericCallout,
    GenericIcon,
    GenericSpinner,
    GenericTextarea,
    TPipe,
  ],
  providers: [NotesSessionService],
  templateUrl: './chat-notes.component.html',
  styleUrl: './chat-notes.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatNotesComponent {
  readonly session = inject(NotesSessionService);
  private readonly auth = inject(AuthService);
  private readonly tokens = inject(TokenStoreService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly element = inject<ElementRef<HTMLElement>>(ElementRef);
  readonly detailsId = `chat-notes-detail-${++nextNotesId}`;
  readonly active = input(false);
  readonly visible = input(false);
  readonly cohortId = input<string | null>(null);
  readonly roster = input<readonly NotePerson[]>([]);
  readonly roleFilter = input('ALL');
  readonly openingChat = input(false);
  readonly openChat = output<NotePerson>();
  readonly editing = signal(false);
  readonly draft = signal('');
  readonly pending = signal(false);
  readonly mutationError = signal<string | null>(null);
  readonly interacted = signal(false);
  readonly composing = signal(false);
  readonly announcement = signal<string | null>(null);
  readonly selectedAuthorId = signal<string | null>(null);
  private readonly selectedNoteId = signal<string | null>(null);
  private actorId: string | null = null;
  private actorRole: string | null = null;
  private selectedCohort: string | null = null;
  private selectedFilter = 'ALL';

  readonly tiles = computed(() => {
    this.i18n.lang();
    const owner = this.auth.currentUser();
    if (!owner) return [];
    const admin = this.tokens.roles()[0] === 'ADMIN';
    const people = admin ? this.session.authors() : this.roster();
    return noteTiles(
      this.session.notes(),
      owner,
      people,
      this.i18n.t('chat.notes.unknownName'),
    ).filter(
      tile =>
        tile.own ||
        this.roleFilter() === 'ALL' ||
        people.some(person => person.userId === tile.authorId && person.role === this.roleFilter()),
    );
  });
  readonly ownNote = computed(() =>
    this.session.notes().find(note => note.authorId === this.auth.currentUser()?.id),
  );
  readonly ownEmpty = computed(() => this.session.ownNoteKnown() && !this.ownNote());
  readonly viewer = computed(() =>
    this.tiles().find(tile => tile.note?.id === this.selectedNoteId()),
  );
  readonly chatSelection = computed(() => {
    const tile = this.viewer();
    const people = this.tokens.roles()[0] === 'ADMIN' ? this.session.authors() : this.roster();
    const person = people.find(item => item.userId === tile?.authorId);
    return tile?.note && !tile.own && person
      ? `${tile.authorId}:${tile.note.id}:${person.role}`
      : null;
  });
  readonly expiredSelection = computed(
    () => this.selectedNoteId() !== null && !this.viewer() && !this.editing(),
  );
  private readonly preparedDraft = computed(() => prepareNoteText(this.draft()));
  readonly draftLength = computed(() => this.preparedDraft().length);
  readonly validDraft = computed(() => this.preparedDraft().valid);
  readonly invalidDraft = computed(() => this.interacted() && !this.validDraft());
  readonly counter = computed(() => `${this.draftLength()}/${NOTES_TEXT_LIMIT}`);
  readonly deletableNote = computed(() => {
    const note = this.ownNote();
    return this.editing() && note?.id === this.selectedNoteId() ? note : undefined;
  });

  constructor() {
    effect(() => {
      const ownerId = this.auth.currentUser()?.id ?? null;
      const actorRole = this.tokens.roles()[0] ?? null;
      untracked(() => {
        if (ownerId !== this.actorId || actorRole !== this.actorRole) {
          this.actorId = ownerId;
          this.actorRole = actorRole;
          this.resetEditor();
          this.selectedAuthorId.set(null);
          this.selectedNoteId.set(null);
          this.pending.set(false);
          this.announcement.set(null);
        }
      });
    });
    effect(() => {
      const enabled = this.active();
      const cohortId = this.cohortId();
      const roster = this.roster();
      const roleFilter = this.roleFilter();
      untracked(() => {
        if (
          (cohortId !== this.selectedCohort || roleFilter !== this.selectedFilter) &&
          !this.editing()
        )
          this.closeViewer(false);
        this.selectedCohort = cohortId;
        this.selectedFilter = roleFilter;
        // Authentication changes alone must not reuse the previous actor's inputs.
        this.session.configure(enabled, cohortId, roster, roleFilter);
      });
    });
    effect(() => {
      if (!this.visible() || !this.active()) {
        if (!this.editing()) untracked(() => this.closeViewer(false));
      }
    });
  }

  dismiss(event?: Event): void {
    if (!this.editing() && !this.viewer()) return;
    event?.preventDefault();
    event?.stopPropagation();
    if (this.editing()) this.closeEditor();
    else this.closeViewer();
  }

  select(authorId: string): void {
    this.session.touch();
    if (
      !this.active() ||
      !this.visible() ||
      this.pending() ||
      this.editing() ||
      this.openingChat() ||
      this.auth.currentUser()?.id !== this.actorId ||
      this.tokens.roles()[0] !== this.actorRole ||
      this.cohortId() !== this.selectedCohort ||
      this.roleFilter() !== this.selectedFilter
    )
      return;
    this.mutationError.set(null);
    this.announcement.set(null);
    const tile = this.tiles().find(item => item.authorId === authorId);
    if (!tile) {
      this.closeViewer(false);
      this.announcement.set('chat.notes.expired');
      return;
    }
    if (tile.note && !tile.own && tile.note.id === this.selectedNoteId()) {
      const people = this.actorRole === 'ADMIN' ? this.session.authors() : this.roster();
      const person = people.find(item => item.userId === authorId);
      if (person) this.openChat.emit(person);
      return;
    }
    this.selectedAuthorId.set(authorId);
    this.selectedNoteId.set(tile.note?.id ?? null);
    if (tile.own) this.openEditor();
  }

  private openEditor(): void {
    this.session.touch();
    if (this.pending()) return;
    this.draft.set(this.ownNote()?.text ?? '');
    this.selectedNoteId.set(this.ownNote()?.id ?? null);
    this.interacted.set(false);
    this.composing.set(false);
    this.selectedAuthorId.set(this.auth.currentUser()?.id ?? null);
    this.editing.set(true);
    this.mutationError.set(null);
    this.focusAfterRender('textarea');
  }

  changeDraft(value: string): void {
    this.session.touch();
    if (!this.pending()) {
      this.draft.set(value);
      this.interacted.set(true);
      this.mutationError.set(null);
    }
  }

  submit(): void {
    this.session.touch();
    if (this.pending() || !this.editing()) return;
    this.interacted.set(true);
    if (!this.validDraft()) return;
    const ownerId = this.auth.currentUser()?.id;
    this.pending.set(true);
    this.mutationError.set(null);
    this.session
      .publish(this.preparedDraft().text)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => {
          if (ownerId === this.auth.currentUser()?.id) this.pending.set(false);
        }),
      )
      .subscribe({
        next: () => {
          if (ownerId !== this.auth.currentUser()?.id) return;
          this.pending.set(false);
          this.resetEditor();
          this.closeViewer();
          this.announcement.set('chat.notes.published');
        },
        error: (error: unknown) => {
          if (ownerId === this.auth.currentUser()?.id) {
            this.mutationError.set(notesProblemKey(error));
            this.focusAfterRender('textarea');
          }
        },
      });
  }

  closeEditor(): void {
    this.session.touch();
    if (this.pending()) return;
    this.resetEditor();
    this.closeViewer();
    this.announcement.set(null);
  }

  editorKeydown(event: KeyboardEvent): void {
    if (
      !(event.target instanceof HTMLTextAreaElement) ||
      event.key !== 'Enter' ||
      event.isComposing ||
      event.keyCode === 229 ||
      this.composing()
    )
      return;
    event.preventDefault();
    event.stopPropagation();
    if (!event.shiftKey && !event.ctrlKey && !event.metaKey && !event.altKey) this.submit();
  }

  closeViewer(restoreFocus = true): void {
    this.session.touch();
    if (this.pending()) return;
    const authorId = this.selectedAuthorId() ?? this.auth.currentUser()?.id;
    this.selectedAuthorId.set(null);
    this.selectedNoteId.set(null);
    this.mutationError.set(null);
    if (restoreFocus && authorId) this.focusAfterRender(`[data-note-author="${authorId}"]`);
  }

  requestDelete(): void {
    this.session.touch();
    const ownerId = this.auth.currentUser()?.id;
    const note = this.ownNote();
    if (
      this.pending() ||
      !this.editing() ||
      !this.active() ||
      !this.visible() ||
      !ownerId ||
      ownerId !== this.actorId ||
      this.tokens.roles()[0] !== this.actorRole ||
      this.selectedAuthorId() !== ownerId ||
      note?.id !== this.selectedNoteId()
    )
      return;
    this.pending.set(true);
    this.mutationError.set(null);
    this.announcement.set(null);
    this.session
      .remove(note.id)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => {
          if (ownerId === this.auth.currentUser()?.id) this.pending.set(false);
        }),
      )
      .subscribe({
        next: () => {
          if (ownerId !== this.auth.currentUser()?.id) return;
          this.pending.set(false);
          this.resetEditor();
          this.closeViewer();
        },
        error: (error: unknown) => {
          if (ownerId === this.auth.currentUser()?.id)
            this.mutationError.set(notesProblemKey(error));
        },
      });
  }

  private resetEditor(): void {
    this.editing.set(false);
    this.draft.set('');
    this.interacted.set(false);
    this.composing.set(false);
    this.mutationError.set(null);
  }

  private focusAfterRender(selector: string): void {
    afterNextRender(
      () => {
        if (this.visible() && this.active())
          this.element.nativeElement.querySelector<HTMLElement>(selector)?.focus();
      },
      { injector: this.injector },
    );
  }
}
