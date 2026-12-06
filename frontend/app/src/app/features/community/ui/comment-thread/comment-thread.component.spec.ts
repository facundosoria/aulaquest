import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { provideFakeI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../core/models/problem-details.model';
import { CommunityService } from '../../data-access/community.service';
import { PostComment } from '../../data-access/community.models';
import { CommentThreadComponent } from './comment-thread.component';

describe('CommentThreadComponent', () => {
  let fixture: ComponentFixture<CommentThreadComponent>;
  let component: CommentThreadComponent;

  const fakeDictionary = {
    'community.author.unknown': 'Autor desconocido',
    'community.thread.comments.listLabel': 'Comentarios',
    'community.thread.comments.deleted': 'Comentario eliminado',
    'community.thread.comments.hidden': 'Comentario oculto por moderación',
    'community.hidden.reason': 'Contenido oculto por moderación',
    'community.thread.actions.delete': 'Eliminar',
    'community.thread.comments.actionsLabel': 'Acciones del comentario',
    'community.thread.comments.deleteConfirm.question': '¿Eliminar este comentario?',
    'community.thread.comments.deleteConfirm.confirm': 'Eliminar',
    'community.thread.comments.deleteConfirm.cancel': 'Cancelar borrado',
    'community.thread.comments.deleteConfirm.deleting': 'Eliminando...',
    'community.thread.comments.composerLabel': 'Tu comentario',
    'community.thread.comments.placeholder': 'Escribí un comentario...',
    'community.thread.comments.submit': 'Comentar',
    'community.thread.comments.submitting': 'Publicando...',
    'community.thread.comments.cancel': 'Cancelar',
    'community.thread.comments.errors.required': 'Escribí un comentario antes de enviarlo.',
    'community.thread.comments.errors.tooLong':
      'El comentario no puede superar los 1000 caracteres.',
    'community.richEditor.tabs.write': 'Escribir',
    'community.richEditor.tabs.preview': 'Vista previa',
    'community.richEditor.toolbar.label': 'Formato del texto',
    'community.richEditor.toolbar.bold': 'Negrita (Ctrl+B)',
    'community.thread.comments.errors.submitFailed': 'No se pudo publicar el comentario.',
    'community.thread.actions.edit': 'Editar',
    'community.thread.edit.contentLabel': 'Contenido',
    'community.thread.edit.save': 'Guardar cambios',
    'community.thread.edit.saving': 'Guardando...',
    'community.thread.edit.cancel': 'Cancelar edición',
  };

  const baseComment: PostComment = {
    id: 'c-1',
    postId: 'p-1',
    answerId: null,
    authorUserId: 'u-me',
    author: { userId: 'u-me', displayName: 'Ada Lovelace', avatarUrl: null },
    contentText: '¿Probaste con el caso base?',
    isHidden: false,
    isDeleted: false,
    createdAt: '2026-10-22T10:00:00Z',
  };

  const otherComment: PostComment = {
    ...baseComment,
    id: 'c-2',
    authorUserId: 'u-other',
    author: { userId: 'u-other', displayName: 'Alan Turing', avatarUrl: null },
    contentText: 'Sí, funcionó.',
  };

  const deletedComment: PostComment = {
    ...otherComment,
    id: 'c-3',
    contentText: null,
    isDeleted: true,
  };

  const hiddenComment: PostComment = {
    ...otherComment,
    id: 'c-4',
    contentText: null,
    isHidden: true,
  };

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const textarea = (): HTMLTextAreaElement | null => root().querySelector('textarea');
  const buttonByText = (text: string): HTMLButtonElement | undefined =>
    Array.from(root().querySelectorAll<HTMLButtonElement>('button')).find(b =>
      b.textContent?.includes(text),
    );

  const menuButton = (commentId: string): HTMLButtonElement | null =>
    root().querySelector<HTMLButtonElement>(`#comment-${commentId} generic-dropdown button`);
  const chooseFromMenu = (commentId: string, label: string): void => {
    menuButton(commentId)?.click();
    fixture.detectChanges();
    Array.from(document.querySelectorAll<HTMLElement>('[role="menuitem"]'))
      .find(item => item.textContent?.trim() === label)
      ?.click();
    fixture.detectChanges();
  };

  const type = (value: string): void => {
    const field = textarea()!;
    field.value = value;
    field.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CommentThreadComponent],
      providers: [provideFakeI18n(fakeDictionary)],
    }).compileComponents();

    fixture = TestBed.createComponent(CommentThreadComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('comments', [baseComment, otherComment]);
    fixture.componentRef.setInput('currentUserId', 'u-me');
    fixture.componentRef.setInput('canDelete', true);
    fixture.detectChanges();
  });

  describe('nesting', () => {
    it('keeps the list and the composer in one nested container under the parent', () => {
      fixture.componentRef.setInput('composerOpen', true);
      fixture.detectChanges();

      const nest = root().querySelector('.comment-nest');
      expect(nest).not.toBeNull();
      expect(nest!.querySelector('ul.comment-list')).not.toBeNull();
      expect(nest!.querySelector('.comment-composer')).not.toBeNull();
    });

    it('draws no nested container when there is nothing to show', () => {
      fixture.componentRef.setInput('comments', []);
      fixture.detectChanges();

      expect(root().querySelector('.comment-nest')).toBeNull();
    });
  });

  describe('revealed comment', () => {
    it('marks only the comment whose id the parent says is revealed', () => {
      fixture.componentRef.setInput('revealedId', 'comment-c-2');
      fixture.detectChanges();

      expect(root().querySelector('#comment-c-2')?.classList).toContain('is-revealed');
      expect(root().querySelector('#comment-c-1')?.classList).not.toContain('is-revealed');
    });

    it('keeps the mark on the comment when its node is created again', () => {
      fixture.componentRef.setInput('revealedId', 'comment-c-2');
      fixture.detectChanges();
      fixture.componentRef.setInput('comments', []);
      fixture.detectChanges();
      fixture.componentRef.setInput('comments', [baseComment, otherComment]);
      fixture.detectChanges();

      expect(root().querySelector('#comment-c-2')?.classList).toContain('is-revealed');
    });

    it('drops the mark when the parent clears the revealed id', () => {
      fixture.componentRef.setInput('revealedId', 'comment-c-2');
      fixture.detectChanges();
      fixture.componentRef.setInput('revealedId', '');
      fixture.detectChanges();

      expect(root().querySelector('#comment-c-2')?.classList).not.toContain('is-revealed');
    });
  });

  describe('list', () => {
    it('shows a TEXT comment as typed, so a * or # keeps its look', () => {
      fixture.componentRef.setInput('comments', [
        { ...baseComment, contentText: '# no título *ni cursiva*', contentFormat: 'TEXT' },
      ]);
      fixture.detectChanges();

      const body = root().querySelector('li.comment .comment-text')!;
      expect(body.querySelector('h2, h3, h4, em')).toBeNull();
      expect(body.textContent?.trim()).toBe('# no título *ni cursiva*');
    });

    it('reads a comment with no format as TEXT (older backends and comments)', () => {
      fixture.componentRef.setInput('comments', [
        { ...baseComment, contentText: '**no negrita**', contentFormat: null },
      ]);
      fixture.detectChanges();

      const body = root().querySelector('li.comment .comment-text')!;
      expect(body.querySelector('strong')).toBeNull();
      expect(body.textContent?.trim()).toBe('**no negrita**');
    });

    it('renders a MARKDOWN comment with formatting, code and links', () => {
      fixture.componentRef.setInput('comments', [
        {
          ...baseComment,
          contentText: 'Probá **esto** con `run()` y [la guía](/community)',
          contentFormat: 'MARKDOWN',
        },
      ]);
      fixture.detectChanges();

      const body = root().querySelector('li.comment .comment-text')!;
      expect(body.querySelector('strong')?.textContent).toBe('esto');
      expect(body.querySelector('code')?.textContent).toBe('run()');
      expect(body.querySelector('a')?.getAttribute('href')).toBe('/community');
    });

    it('shows the HTML a MARKDOWN comment contains as text, never as markup', () => {
      fixture.componentRef.setInput('comments', [
        {
          ...baseComment,
          contentText: '<b>x</b><script>alert(1)</script>',
          contentFormat: 'MARKDOWN',
        },
      ]);
      fixture.detectChanges();

      expect(root().querySelector('li.comment b, li.comment script')).toBeNull();
      expect(root().querySelector('li.comment .comment-text')?.textContent).toContain('<b>x</b>');
    });

    it('renders every comment as plain text with its author, in order', () => {
      const items = root().querySelectorAll('li.comment');
      expect(items.length).toBe(2);
      expect(items[0].textContent).toContain('Ada Lovelace');
      expect(items[0].textContent).toContain('¿Probaste con el caso base?');
      expect(items[1].textContent).toContain('Alan Turing');
    });

    it.each([undefined, null, '', '   ', 'd249ab58-85b9-4a91-9727-411cdd934abc'])(
      'renders a fallback for comment author %j and keeps deletion available to its owner',
      displayName => {
        const comment = { ...baseComment, author: { ...baseComment.author, displayName } };
        fixture.componentRef.setInput('comments', [comment]);
        fixture.detectChanges();
        const requested = vi.fn();
        component.deleteRequested.subscribe(requested);

        expect(root().querySelector('app-community-author generic-text')?.textContent?.trim()).toBe(
          'Autor desconocido',
        );
        expect(root().textContent).toContain(baseComment.contentText);
        chooseFromMenu('c-1', 'Eliminar');
        expect(requested).toHaveBeenCalledWith(comment);
      },
    );

    it('keeps a long comment author complete in kit text beside the unchanged plain-text body', () => {
      const displayName = `María ${'Fernández '.repeat(30)}`.trim();
      fixture.componentRef.setInput('comments', [
        { ...baseComment, author: { ...baseComment.author, displayName } },
      ]);
      fixture.detectChanges();

      expect(root().querySelector('app-community-author generic-text')?.textContent?.trim()).toBe(
        displayName,
      );
      expect(root().querySelector('.comment-text')?.textContent).toContain(baseComment.contentText);
      expect(root().querySelector('generic-avatar .tpi-initials')).toBeTruthy();
    });

    it('draws the avatar the API sent for the comment author, never another person', () => {
      fixture.componentRef.setInput('comments', [
        {
          ...baseComment,
          author: { ...baseComment.author, avatarUrl: 'https://cdn.example/author.png' },
        },
      ]);
      fixture.detectChanges();

      expect(root().querySelector('generic-avatar img')?.getAttribute('src')).toBe(
        'https://cdn.example/author.png',
      );
    });

    it('renders nothing when there are no comments and the composer is closed', () => {
      fixture.componentRef.setInput('comments', []);
      fixture.detectChanges();

      expect(root().querySelector('ul')).toBeNull();
      expect(textarea()).toBeNull();
    });

    it('does not render a deleted comment', () => {
      fixture.componentRef.setInput('comments', [deletedComment]);
      fixture.detectChanges();

      expect(root().querySelector('li.comment')).toBeNull();
    });

    it('shows a notice for a comment moderation hid from this viewer', () => {
      fixture.componentRef.setInput('comments', [hiddenComment]);
      fixture.detectChanges();

      expect(root().querySelector('li.comment')?.textContent).toContain(
        'Comentario oculto por moderación',
      );
    });

    it('marks a hidden comment the viewer may still read, above its text', () => {
      fixture.componentRef.setInput('comments', [
        { ...hiddenComment, contentText: 'Texto que solo ve el equipo' },
      ]);
      fixture.detectChanges();

      const item = root().querySelector<HTMLElement>('li.comment')!;
      expect(item.querySelector('.comment-note')?.textContent).toContain(
        'Contenido oculto por moderación',
      );
      expect(item.querySelector('.comment-text')?.textContent).toContain(
        'Texto que solo ve el equipo',
      );
    });

    it('does not mark a comment that is not hidden', () => {
      expect(root().querySelector('li.comment .comment-note')).toBeNull();
    });

    it('offers the actions menu only on the viewer’s own live comments', () => {
      const items = root().querySelectorAll('li.comment');
      const btn = items[0].querySelector('generic-dropdown button');
      expect(btn).not.toBeNull();
      expect(btn?.getAttribute('aria-label')).toBe('Acciones del comentario');
      expect(items[1].querySelector('button')).toBeNull();
    });

    it('hides delete everywhere when the community is read only', () => {
      fixture.componentRef.setInput('canDelete', false);
      fixture.detectChanges();

      expect(root().querySelector('li.comment button')).toBeNull();
    });

    it('asks the host to delete the clicked comment', () => {
      const requested = vi.fn();
      component.deleteRequested.subscribe(requested);

      chooseFromMenu('c-1', 'Eliminar');

      expect(requested).toHaveBeenCalledWith(baseComment);
    });
  });

  describe('inline edit', () => {
    const menuLabels = (commentId: string): string[] => {
      menuButton(commentId)?.click();
      fixture.detectChanges();
      const labels = Array.from(document.querySelectorAll<HTMLElement>('[role="menuitem"]')).map(
        item => item.textContent?.trim() ?? '',
      );
      menuButton(commentId)?.click();
      fixture.detectChanges();
      return labels;
    };
    const startEditing = (draft: string): void => {
      fixture.componentRef.setInput('editingCommentId', 'c-1');
      fixture.componentRef.setInput('editDraft', draft);
      fixture.detectChanges();
    };

    it('offers Edit before Delete on the viewer’s own live comment', () => {
      expect(menuLabels('c-1')).toEqual(['Editar', 'Eliminar']);
    });

    it('does not offer Edit on someone else’s comment', () => {
      expect(menuLabels('c-2')).not.toContain('Editar');
    });

    it('does not offer Edit while the post is locked', () => {
      fixture.componentRef.setInput('isLocked', true);
      fixture.detectChanges();

      expect(menuLabels('c-1')).not.toContain('Editar');
    });

    it('does not offer Edit on an own comment hidden by moderation', () => {
      fixture.componentRef.setInput('comments', [
        { ...baseComment, isHidden: true, contentText: 'Texto oculto' },
      ]);
      fixture.detectChanges();

      expect(menuLabels('c-1')).not.toContain('Editar');
    });

    it('asks the host to edit the chosen comment', () => {
      const requested = vi.fn();
      component.editRequested.subscribe(requested);

      chooseFromMenu('c-1', 'Editar');

      expect(requested).toHaveBeenCalledWith(baseComment);
    });

    it('replaces the comment body with an editor holding the draft', () => {
      startEditing('¿Probaste con el caso base?');

      const item = root().querySelector('#comment-c-1')!;
      expect(item.querySelector('.comment-text')).toBeNull();
      expect(item.querySelector('generic-dropdown')).toBeNull();
      expect(item.querySelector('textarea')?.value).toBe('¿Probaste con el caso base?');
      expect(item.textContent).toContain('Contenido');
      expect(root().querySelector('#comment-c-2 .comment-text')).not.toBeNull();
    });

    it('emits the trimmed new text when Save is pressed', () => {
      const saved = vi.fn();
      component.editSubmitted.subscribe(saved);
      startEditing('  Texto nuevo  ');

      buttonByText('Guardar cambios')?.click();

      expect(saved).toHaveBeenCalledWith({ comment: baseComment, text: 'Texto nuevo' });
    });

    it('refuses an empty text and shows why', () => {
      const saved = vi.fn();
      component.editSubmitted.subscribe(saved);
      startEditing('   ');

      buttonByText('Guardar cambios')?.click();
      fixture.detectChanges();

      expect(saved).not.toHaveBeenCalled();
      expect(root().textContent).toContain('Escribí un comentario antes de enviarlo.');
    });

    it('refuses a text longer than 1000 characters', () => {
      const saved = vi.fn();
      component.editSubmitted.subscribe(saved);
      startEditing('x'.repeat(1001));

      buttonByText('Guardar cambios')?.click();
      fixture.detectChanges();

      expect(saved).not.toHaveBeenCalled();
      expect(root().textContent).toContain('El comentario no puede superar los 1000 caracteres.');
    });

    it('tells the host when the person cancels the edit', () => {
      const cancelled = vi.fn();
      component.editCancelled.subscribe(cancelled);
      startEditing('Texto nuevo');

      buttonByText('Cancelar edición')?.click();

      expect(cancelled).toHaveBeenCalledWith(baseComment);
    });

    it('keeps the edit open when Escape is pressed, so typed text is not lost', () => {
      const cancelled = vi.fn();
      component.editCancelled.subscribe(cancelled);
      startEditing('Texto nuevo');

      root()
        .querySelector('#comment-c-1 textarea')
        ?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();

      expect(cancelled).not.toHaveBeenCalled();
      expect(root().querySelector('#comment-c-1 textarea')).not.toBeNull();
    });

    it('focuses the editor on open and the comment menu once the edit closes', async () => {
      startEditing('Texto nuevo');
      await fixture.whenStable();
      expect(document.activeElement).toBe(root().querySelector('#comment-c-1 textarea'));

      fixture.componentRef.setInput('editingCommentId', '');
      fixture.detectChanges();
      await fixture.whenStable();

      expect(document.activeElement).toBe(menuButton('c-1'));
    });

    it('disables the buttons and shows the saving label while the host saves', () => {
      startEditing('Texto nuevo');
      fixture.componentRef.setInput('updating', true);
      fixture.detectChanges();

      expect(buttonByText('Guardando...')?.disabled).toBe(true);
      expect(buttonByText('Cancelar edición')?.disabled).toBe(true);
    });
  });

  describe('delete confirmation modal', () => {
    const dialog = (): HTMLElement | null =>
      root().querySelector('generic-confirm-modal [role="alertdialog"]');
    const open = (): void => {
      fixture.componentRef.setInput('confirmingCommentId', 'c-1');
      fixture.detectChanges();
    };

    it('shows no confirmation dialog until the host opens one', () => {
      expect(dialog()).toBeNull();
    });

    it('opens GenericConfirmModal with the question, Cancel and Delete', () => {
      open();

      expect(dialog()).not.toBeNull();
      expect(dialog()?.textContent).toContain('¿Eliminar este comentario?');
      expect(buttonByText('Cancelar borrado')).toBeDefined();
      expect(buttonByText('Eliminar')).toBeDefined();
    });

    it('moves the focus to Cancel, the safe action, when it opens', async () => {
      open();
      await fixture.whenStable();

      expect(document.activeElement).toBe(buttonByText('Cancelar borrado'));
    });

    it('asks the host to delete when Delete is pressed', () => {
      const confirmed = vi.fn();
      component.deleteConfirmed.subscribe(confirmed);
      open();

      buttonByText('Eliminar')?.click();

      expect(confirmed).toHaveBeenCalledWith(baseComment);
    });

    it('cancels with the Cancel button and gives the focus back to the actions menu', async () => {
      const cancelled = vi.fn();
      component.deleteCancelled.subscribe(cancelled);
      open();

      buttonByText('Cancelar borrado')?.click();
      expect(cancelled).toHaveBeenCalledWith(baseComment);

      fixture.componentRef.setInput('confirmingCommentId', '');
      fixture.detectChanges();
      await fixture.whenStable();

      expect(dialog()).toBeNull();
      expect(document.activeElement).toBe(menuButton('c-1'));
    });

    it('cancels with Escape', () => {
      const cancelled = vi.fn();
      component.deleteCancelled.subscribe(cancelled);
      open();

      dialog()?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));

      expect(cancelled).toHaveBeenCalledWith(baseComment);
    });

    it('disables both buttons, swaps the label and ignores Escape while deleting', () => {
      const cancelled = vi.fn();
      component.deleteCancelled.subscribe(cancelled);
      open();
      fixture.componentRef.setInput('deleting', true);
      fixture.detectChanges();

      expect(buttonByText('Eliminando...')?.disabled).toBe(true);
      expect(buttonByText('Cancelar borrado')?.disabled).toBe(true);

      dialog()?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      expect(cancelled).not.toHaveBeenCalled();
    });

    it('shows a backend failure inside the confirm modal and keeps it open', () => {
      open();
      fixture.componentRef.setInput('deleteFailure', {
        commentId: 'c-1',
        message: 'La comunidad se encuentra en modo solo lectura.',
      });
      fixture.detectChanges();

      const alert = root().querySelector('generic-confirm-modal [role="alert"]');
      expect(alert?.textContent).toContain('La comunidad se encuentra en modo solo lectura.');
      expect(dialog()).not.toBeNull();
    });

    it('does not show a failure that belongs to another comment', () => {
      open();
      fixture.componentRef.setInput('deleteFailure', { commentId: 'c-9', message: 'Otro error' });
      fixture.detectChanges();

      expect(root().textContent).not.toContain('Otro error');
    });

    it('ignores a confirmation that belongs to another thread', async () => {
      fixture.componentRef.setInput('confirmingCommentId', 'elsewhere');
      fixture.detectChanges();
      await fixture.whenStable();

      expect(dialog()).toBeNull();
    });
  });

  describe('composer', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('composerOpen', true);
      fixture.detectChanges();
    });

    it('opens a labelled Markdown field with a counter', () => {
      expect(textarea()).not.toBeNull();
      expect(root().textContent).toContain('Tu comentario');
      expect(root().textContent).toContain('0/1000');
      expect(textarea()?.getAttribute('maxlength')).toBe('1000');
    });

    it('offers write and preview tabs, the formatting bar and no HTML selector', () => {
      const tabs = Array.from(root().querySelectorAll('[role="tab"]')).map(t =>
        t.textContent?.trim(),
      );
      expect(tabs).toEqual(['Escribir', 'Vista previa']);
      expect(root().querySelector('[role="toolbar"]')?.getAttribute('aria-label')).toBe(
        'Formato del texto',
      );
      expect(root().querySelector('generic-segmented')).toBeNull();
    });

    it('formats the selection with the bar and keeps the text in the draft', () => {
      const field = textarea()!;
      field.value = 'palabra';
      field.setSelectionRange(0, 7);
      root().querySelector<HTMLButtonElement>('[role="toolbar"] button[data-cmd="bold"]')!.click();
      fixture.detectChanges();

      expect(field.value).toBe('**palabra**');
      const submitted = vi.fn();
      component.submitted.subscribe(submitted);
      buttonByText('Comentar')?.click();
      expect(submitted).toHaveBeenCalledWith('**palabra**');
    });

    it('previews the draft as Markdown, as the thread will show it', () => {
      type('Mirá **esto**');
      Array.from(root().querySelectorAll<HTMLElement>('[role="tab"]'))
        .find(t => t.textContent?.trim() === 'Vista previa')!
        .click();
      fixture.detectChanges();

      const preview = root().querySelector('.comment-composer .preview')!;
      expect(preview.querySelector('strong')?.textContent).toBe('esto');
      expect(root().querySelector('.comment-composer [role="toolbar"]')).toBeNull();
    });

    it('rejects a comment longer than 1000 characters', () => {
      const submitted = vi.fn();
      component.submitted.subscribe(submitted);

      type('x'.repeat(1001));
      buttonByText('Comentar')?.click();
      fixture.detectChanges();

      expect(submitted).not.toHaveBeenCalled();
      expect(root().textContent).toContain('El comentario no puede superar los 1000 caracteres.');
    });

    it('does not show errors before the first submit', () => {
      expect(root().textContent).not.toContain('Escribí un comentario antes de enviarlo.');
    });

    it('rejects an empty submit with an inline error and emits nothing', () => {
      const submitted = vi.fn();
      component.submitted.subscribe(submitted);

      buttonByText('Comentar')?.click();
      fixture.detectChanges();

      expect(submitted).not.toHaveBeenCalled();
      expect(root().textContent).toContain('Escribí un comentario antes de enviarlo.');
    });

    it('recomputes the error from the current value after the first submit', () => {
      buttonByText('Comentar')?.click();
      fixture.detectChanges();
      expect(root().textContent).toContain('Escribí un comentario antes de enviarlo.');

      type('Ahora sí');

      // No second submit: the error clears as soon as the value is valid
      expect(root().textContent).not.toContain('Escribí un comentario antes de enviarlo.');

      type('   ');
      expect(root().textContent).toContain('Escribí un comentario antes de enviarlo.');
    });

    it('treats whitespace as empty', () => {
      const submitted = vi.fn();
      component.submitted.subscribe(submitted);

      type('    ');
      buttonByText('Comentar')?.click();
      fixture.detectChanges();

      expect(submitted).not.toHaveBeenCalled();
    });

    it('emits the trimmed text on a valid submit', () => {
      const submitted = vi.fn();
      component.submitted.subscribe(submitted);

      type('  Probá con un caso base  ');
      buttonByText('Comentar')?.click();

      expect(submitted).toHaveBeenCalledWith('Probá con un caso base');
    });

    it('keeps what the person typed when the host reports a failure', () => {
      fixture.componentRef.setInput('submitError', 'community.thread.comments.errors.submitFailed');
      type('Mi comentario');
      fixture.detectChanges();

      expect(root().textContent).toContain('No se pudo publicar el comentario.');
      expect(textarea()?.value).toBe('Mi comentario');
    });

    it('disables the form and swaps the label while submitting', () => {
      fixture.componentRef.setInput('submitting', true);
      fixture.detectChanges();

      expect(buttonByText('Publicando...')?.disabled).toBe(true);
      expect(buttonByText('Cancelar')?.disabled).toBe(true);
      expect(textarea()?.disabled).toBe(true);
    });

    it('emits cancelled from the cancel button and from Escape', () => {
      const cancelled = vi.fn();
      component.cancelled.subscribe(cancelled);

      buttonByText('Cancelar')?.click();
      expect(cancelled).toHaveBeenCalledTimes(1);

      textarea()?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      expect(cancelled).toHaveBeenCalledTimes(2);
    });

    it('renders attachments inside the comment when present', () => {
      const attachmentComment: PostComment = {
        ...baseComment,
        attachments: [
          {
            id: 'att-comm-1',
            commentId: 'c-1',
            filename: 'screenshot.png',
            fileSize: 1024,
            contentType: 'image/png',
            uploadedByUserId: 'u-me',
            previewUrl: 'https://garage.example.com/screenshot.png',
          },
        ],
      };
      fixture.componentRef.setInput('comments', [attachmentComment]);
      fixture.detectChanges();

      const postAttachments = root().querySelector('app-post-attachments');
      expect(postAttachments).not.toBeNull();
    });

    it('starts empty every time the composer is reopened', () => {
      type('Borrador');

      fixture.componentRef.setInput('composerOpen', false);
      fixture.detectChanges();
      fixture.componentRef.setInput('composerOpen', true);
      fixture.detectChanges();

      expect(textarea()?.value).toBe('');
      expect(root().textContent).not.toContain('Escribí un comentario antes de enviarlo.');
    });
  });
});

describe('CommentThreadComponent actions menu', () => {
  let fixture: ComponentFixture<CommentThreadComponent>;
  let component: CommentThreadComponent;
  let createReport: ReturnType<typeof vi.fn>;

  const mine: PostComment = {
    id: 'c-1',
    postId: 'p-1',
    answerId: null,
    authorUserId: 'u-me',
    author: { userId: 'u-me', displayName: 'Ada Lovelace', avatarUrl: null },
    contentText: 'Mi aclaración',
    isHidden: false,
    isDeleted: false,
    createdAt: '2026-10-22T10:00:00Z',
  };
  const theirs: PostComment = {
    ...mine,
    id: 'c-2',
    authorUserId: 'u-other',
    author: { userId: 'u-other', displayName: 'Alan Turing', avatarUrl: null },
    contentText: 'Una duda',
  };
  const theirsHidden: PostComment = { ...theirs, id: 'c-4', contentText: null, isHidden: true };
  const theirsDeleted: PostComment = { ...theirs, id: 'c-3', contentText: null, isDeleted: true };

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const menuTrigger = (commentId: string): HTMLButtonElement | null =>
    root().querySelector<HTMLButtonElement>(`#comment-${commentId} generic-dropdown button`);
  const menuLabels = (): string[] =>
    Array.from(document.querySelectorAll('[role="menuitem"]')).map(
      item => item.textContent?.trim() ?? '',
    );
  const openMenu = (commentId: string): void => {
    menuTrigger(commentId)?.click();
    fixture.detectChanges();
  };
  const choose = (label: string): void => {
    Array.from(document.querySelectorAll<HTMLElement>('[role="menuitem"]'))
      .find(item => item.textContent?.trim() === label)
      ?.click();
    fixture.detectChanges();
  };
  const setup = (comments: PostComment[], inputs: Record<string, unknown> = {}): void => {
    fixture.componentRef.setInput('comments', comments);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  };

  beforeEach(async () => {
    createReport = vi.fn(() => of({ id: 'report-1' }));
    await TestBed.configureTestingModule({
      imports: [CommentThreadComponent],
      providers: [provideSpanishI18n(), { provide: CommunityService, useValue: { createReport } }],
    }).compileComponents();
    fixture = TestBed.createComponent(CommentThreadComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('currentUserId', 'u-me');
    fixture.componentRef.setInput('canDelete', true);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
  });

  afterEach(() => {
    fixture.destroy();
  });

  it('replaces the trash button with a menu named after the comment actions', () => {
    setup([mine]);

    expect(root().querySelector('.comment-delete')).toBeNull();
    expect(menuTrigger('c-1')?.getAttribute('aria-label')).toBe('Acciones del comentario');
  });

  it('offers Editar and Eliminar on the viewer’s own comment', () => {
    setup([mine]);
    openMenu('c-1');

    expect(menuLabels()).toEqual(['Editar', 'Eliminar']);
  });

  it('offers only Reportar on a comment of someone else', () => {
    setup([theirs]);
    openMenu('c-2');

    expect(menuLabels()).toEqual(['Reportar']);
  });

  it('asks the host to delete the comment when Eliminar is selected', () => {
    setup([mine]);
    const requested = vi.fn();
    component.deleteRequested.subscribe(requested);
    openMenu('c-1');

    choose('Eliminar');

    expect(requested).toHaveBeenCalledWith(mine);
  });

  it.each([
    ['no cohort to report in', [theirs], { cohortId: '' }],
    ['a read-only community', [mine, theirs], { canDelete: false, isReadOnly: true }],
    ['a comment hidden from the viewer', [theirsHidden], {}],
    ['a deleted comment', [theirsDeleted], {}],
    ['no signed-in user', [theirs], { currentUserId: '' }],
  ])('renders no menu for %s', (_name, comments, inputs) => {
    setup(comments, inputs);

    expect(root().querySelector('generic-dropdown')).toBeNull();
  });

  it('keeps no visible report trigger beside the comments', () => {
    setup([theirs]);

    expect(root().querySelector('button[aria-label="Reportar"]')).toBeNull();
  });

  describe('report flow', () => {
    const reportModal = (): HTMLElement | null =>
      root().querySelector('app-community-report-modal');
    const pickReasonAndSend = (): void => {
      reportModal()
        ?.querySelector<HTMLInputElement>('generic-radio-group input[type="radio"][value="SPAM"]')
        ?.click();
      fixture.detectChanges();
      Array.from(reportModal()?.querySelectorAll<HTMLButtonElement>('button') ?? [])
        .find(button => button.textContent?.trim() === 'Enviar')
        ?.click();
      fixture.detectChanges();
    };

    it('opens the report dialog for the comment with its author in the subtitle', () => {
      setup([theirs]);
      openMenu('c-2');

      choose('Reportar');

      expect(reportModal()?.querySelector('[role="dialog"]')).not.toBeNull();
      expect(reportModal()?.textContent).toContain('Comentario de Alan Turing');
      expect(createReport).not.toHaveBeenCalled();
    });

    it('files the report of the chosen comment', () => {
      setup([theirs, { ...theirs, id: 'c-5', author: { ...theirs.author, displayName: 'Grace' } }]);
      openMenu('c-5');
      choose('Reportar');

      pickReasonAndSend();

      expect(createReport).toHaveBeenCalledWith('cohort-1', {
        targetType: 'COMMENT',
        targetId: 'c-5',
        reason: 'SPAM',
        description: null,
      });
    });

    it('says the comment was already reported when the backend answers a duplicate', () => {
      createReport.mockReturnValue(
        throwError(
          () =>
            new ApiError(
              {
                type: 'https://tpi/errors/conflict',
                title: 'conflict',
                status: 409,
                detail: 'conflict',
                instance: '/api/community/reports',
                requestId: 'req-1',
              },
              'conflict',
            ),
        ),
      );
      setup([theirs]);
      openMenu('c-2');
      choose('Reportar');

      pickReasonAndSend();

      expect(reportModal()?.textContent).toContain('Ya reportaste este contenido');
    });

    it('gives the focus back to the menu of the comment when the dialog closes', async () => {
      document.body.appendChild(root());
      setup([theirs]);
      openMenu('c-2');
      choose('Reportar');
      await fixture.whenStable();

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      fixture.detectChanges();
      await fixture.whenStable();

      expect(document.activeElement).toBe(menuTrigger('c-2'));
      root().remove();
    });
  });
});
