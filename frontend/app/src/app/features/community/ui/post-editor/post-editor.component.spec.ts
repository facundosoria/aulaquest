import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { GenericMarkdownEditor } from '@2026-p4-fe/ui';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { Forum, PostDetail } from '../../data-access/community.models';
import { CommunityMarkdownComponent } from '../community-markdown/community-markdown.component';
import { PostEditorComponent, SubmitPostEvent } from './post-editor.component';

describe('PostEditorComponent', () => {
  let component: PostEditorComponent;
  let fixture: ComponentFixture<PostEditorComponent>;

  const mockForums: Forum[] = [
    {
      id: 'f-1',
      cohortId: 'c-1',
      title: 'General',
      description: 'Consultas generales',
      displayOrder: 1,
      isOfficial: true,
      isArchived: false,
      createdByUserId: 'u-1',
      createdAt: '2026-10-19T00:00:00Z',
    },
    {
      id: 'f-2',
      cohortId: 'c-1',
      title: 'Desafíos',
      description: 'Resoluciones y dudas',
      displayOrder: 2,
      isOfficial: true,
      isArchived: false,
      createdByUserId: 'u-1',
      createdAt: '2026-10-19T00:00:00Z',
    },
  ];

  /** The kit editor that holds the question body. */
  const bodyEditor = (): GenericMarkdownEditor =>
    fixture.debugElement
      .query(By.directive(GenericMarkdownEditor))
      .injector.get(GenericMarkdownEditor);

  /** A button of the Markdown / HTML selector of the body. */
  const formatButton = (label: string): HTMLButtonElement =>
    Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        'app-community-content-editor generic-segmented button',
      ),
    ).find(button => button.textContent?.trim() === label)!;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PostEditorComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(PostEditorComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('forums', mockForums);
    fixture.detectChanges();
  });

  it('titles the form with an h2 and renders no h1', () => {
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelectorAll('h1, [aria-level="1"]')).toHaveLength(0);
    expect(root.querySelector('.form-header [aria-level="2"]')).not.toBeNull();
  });

  it('never offers an archived forum as the target', () => {
    fixture.componentRef.setInput('forums', [
      ...mockForums,
      { ...mockForums[0], id: 'f-3', title: 'Viejo', isArchived: true },
    ]);
    fixture.detectChanges();

    expect(component.forumOptions().map(o => o.value)).toEqual(['f-1', 'f-2']);
  });

  it('renders with initial default post type QUESTION', () => {
    expect(component.selectedType()).toBe('QUESTION');
    expect(component.isResolution()).toBe(false);

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('generic-segmented')).toBeTruthy();
    // Challenge ID input must NOT be present when postType is QUESTION
    const labels = Array.from(compiled.querySelectorAll('label')).map(l => l.textContent?.trim());
    expect(labels.some(l => l?.includes('Desafío'))).toBe(false);
  });

  it('leaves its heading to a host that already has one, such as a drawer', () => {
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.form-header generic-title')).not.toBeNull();

    fixture.componentRef.setInput('showHeader', false);
    fixture.detectChanges();

    expect(host.querySelector('.form-header')).toBeNull();
    expect(host.querySelector('generic-segmented')).not.toBeNull();
  });

  it('switches to CHALLENGE_RESOLUTION and renders the challenge select, never a text field', () => {
    fixture.componentRef.setInput('challenges', [
      { id: '123e4567-e89b-12d3-a456-426614174000', title: 'Desafío 1: BFS' },
    ]);
    component.selectedType.set('CHALLENGE_RESOLUTION');
    fixture.detectChanges();

    expect(component.isResolution()).toBe(true);
    const compiled = fixture.nativeElement as HTMLElement;
    const labels = Array.from(compiled.querySelectorAll('label')).map(l => l.textContent?.trim());
    expect(labels.some(l => l?.includes('Seleccionar desafío'))).toBe(true);
    expect(compiled.querySelector('generic-input input[placeholder*="123e4567"]')).toBeNull();
  });

  it('exposes a single named group for choosing the post type', () => {
    const host = fixture.nativeElement as HTMLElement;
    const selector = host.querySelector('.type-selector')!;
    const groups = selector.querySelectorAll('[role="group"], [role="radiogroup"]');

    expect(selector.tagName).not.toBe('FIELDSET');
    expect(groups).toHaveLength(1);
    expect(groups[0].getAttribute('aria-label')).toBe('Tipo de publicación');
  });

  it('preselects forum from selectedForumId input', () => {
    fixture.componentRef.setInput('selectedForumId', 'f-2');
    fixture.detectChanges();

    expect(component.forumId()).toBe('f-2');
  });

  it('validates title constraints (min 10, max 255)', () => {
    component.title.set('corta');
    expect(component.titleError()).not.toBeNull();

    component.title.set('          ');
    expect(component.titleError()).not.toBeNull();

    component.title.set('Esta es una pregunta con longitud válida');
    expect(component.titleError()).toBeNull();
  });

  it('limits the title to 255 characters and updates its visible character count', () => {
    const host = fixture.nativeElement as HTMLElement;
    const title = host.querySelector<HTMLInputElement>('generic-input input')!;
    const control = title.closest('generic-input');
    expect(title.maxLength).toBe(255);
    expect(control?.textContent).toContain('0/255');

    title.value = 'Título corto';
    title.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();

    expect(component.title()).toBe('Título corto');
    expect(control?.textContent).toContain(`${title.value.length}/255`);
  });

  it('validates content constraints (not empty, max 30000)', () => {
    component.content.set('');
    expect(component.contentError()).not.toBeNull();

    component.content.set('    ');
    expect(component.contentError()).not.toBeNull();

    component.content.set('# Solución\n\nAquí explico el código.');
    expect(component.contentError()).toBeNull();
  });

  it('parses tags and validates the canonical endpoint limits, preserving accents and punctuation', () => {
    component.tagsInput.set(' Java, Spring , ALGORITMOS, Java ');
    expect(component.parsedTags()).toEqual(['java', 'spring', 'algoritmos']);
    expect(component.tagsError()).toBeNull();

    // Spanish letters with tildes and ñ
    component.tagsInput.set('recursión, programación, diseño, árbol-b');
    expect(component.parsedTags()).toEqual(['recursión', 'programación', 'diseño', 'árbol-b']);
    expect(component.tagsError()).toBeNull();

    // The endpoint normalizes multi-word and programming tags instead of restricting punctuation.
    component.tagsInput.set('java, Spring Boot, c++');
    expect(component.tagsError()).toBeNull();

    component.tagsInput.set('java, bad\0tag');
    expect(component.tagsError()).not.toBeNull();

    // More than 5 tags
    component.tagsInput.set('t1, t2, t3, t4, t5, t6');
    expect(component.tagsError()).not.toBeNull();
  });

  it('validates challengeId as UUID only for CHALLENGE_RESOLUTION', () => {
    component.selectedType.set('QUESTION');
    component.challengeId.set('');
    expect(component.challengeError()).toBeNull();

    component.selectedType.set('CHALLENGE_RESOLUTION');
    component.challengeId.set('');
    expect(component.challengeError()).not.toBeNull();

    // Invalid UUID
    component.challengeId.set('invalid-id');
    expect(component.challengeError()).not.toBeNull();

    // Valid UUID
    component.challengeId.set('123e4567-e89b-12d3-a456-426614174000');
    expect(component.challengeError()).toBeNull();
  });

  it('blocks submit and shows error summary banner when invalid, then clears dynamically on correction (RED -> GREEN)', () => {
    const submitSpy = vi.fn();
    component.submitted.subscribe(submitSpy);

    // Initial state: form is empty, submit attempted
    component.onSubmit();
    fixture.detectChanges();

    expect(submitSpy).not.toHaveBeenCalled();
    expect(component.hasAttemptedSubmit()).toBe(true);
    expect(component.errorsList().length).toBeGreaterThan(0);

    const compiled = fixture.nativeElement as HTMLElement;
    const callout = compiled.querySelector('generic-callout[tone="danger"]');
    expect(callout).toBeTruthy();

    // Now fill in valid data for a QUESTION
    component.forumId.set('f-1');
    component.title.set('¿Cómo implementar recursión en Java?');
    component.content.set('Tengo una duda con el caso base...');
    component.tagsInput.set('java, recursion');
    fixture.detectChanges();

    // Dynamic error recovery: errorsList becomes empty and callout disappears immediately
    expect(component.errorsList().length).toBe(0);
    expect(compiled.querySelector('generic-callout[tone="danger"]')).toBeFalsy();

    // Now submit succeeds
    component.onSubmit();
    expect(submitSpy).toHaveBeenCalledWith({
      forumId: 'f-1',
      postType: 'QUESTION',
      challengeId: null,
      title: '¿Cómo implementar recursión en Java?',
      contentMarkdown: 'Tengo una duda con el caso base...',
      contentFormat: 'MARKDOWN',
      tags: ['java', 'recursion'],
    } satisfies SubmitPostEvent);
  });

  it('submits a valid QUESTION with empty tags when tags are omitted (#2290)', () => {
    const submitSpy = vi.fn();
    component.submitted.subscribe(submitSpy);

    component.forumId.set('f-1');
    component.title.set('¿Cómo implementar recursión en Java?');
    component.content.set('Tengo una duda con el caso base...');
    component.tagsInput.set('');
    fixture.detectChanges();

    expect(component.tagsError()).toBeNull();
    expect(component.errorsList().length).toBe(0);

    component.onSubmit();
    expect(submitSpy).toHaveBeenCalledWith({
      forumId: 'f-1',
      postType: 'QUESTION',
      challengeId: null,
      title: '¿Cómo implementar recursión en Java?',
      contentMarkdown: 'Tengo una duda con el caso base...',
      contentFormat: 'MARKDOWN',
      tags: [],
    } satisfies SubmitPostEvent);
  });

  it('submits a valid CHALLENGE_RESOLUTION with challengeId', () => {
    let emittedEvent: SubmitPostEvent | undefined;
    component.submitted.subscribe(e => (emittedEvent = e));

    component.selectedType.set('CHALLENGE_RESOLUTION');
    component.challengeId.set('b1234567-89ab-cdef-0123-456789abcdef');
    component.forumId.set('f-2');
    component.title.set('Mi solución al laberinto usando BFS');
    component.content.set('Adjunto la estrategia con cola FIFO...');
    component.tagsInput.set('algoritmos, bfs');
    fixture.detectChanges();

    component.onSubmit();

    expect(emittedEvent).toEqual({
      forumId: 'f-2',
      postType: 'CHALLENGE_RESOLUTION',
      challengeId: 'b1234567-89ab-cdef-0123-456789abcdef',
      title: 'Mi solución al laberinto usando BFS',
      contentMarkdown: 'Adjunto la estrategia con cola FIFO...',
      contentFormat: 'MARKDOWN',
      tags: ['algoritmos', 'bfs'],
    });
  });

  describe('body editor', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

    it('writes the body as Markdown in the kit editor, with write and preview tabs', () => {
      expect(bodyEditor().variant()).toBe('tabs');
      expect(host().querySelector('[role="tablist"]')).not.toBeNull();
      expect(host().querySelector('textarea')).not.toBeNull();
      expect(host().querySelector('generic-textarea')).toBeNull();
    });

    it('previews the draft through app-community-markdown, as the thread will show it', () => {
      component.edit('contentMarkdown', '## Duda\n\nUso **signals** y `List<String>`');
      bodyEditor().mode.set('preview');
      fixture.detectChanges();

      const preview = fixture.debugElement.query(By.directive(CommunityMarkdownComponent));
      const markdown = preview.injector.get(CommunityMarkdownComponent);
      const element = preview.nativeElement as HTMLElement;
      expect(markdown.source()).toBe('## Duda\n\nUso **signals** y `List<String>`');
      expect(markdown.topHeadingLevel()).toBe(2);
      // `##` under a level-2 top heading is the second level: h3, as in the published post.
      expect(element.querySelector('h3')?.textContent).toBe('Duda');
      expect(element.querySelector('strong')?.textContent).toBe('signals');
    });

    it('shows the empty preview text when there is nothing to preview', () => {
      bodyEditor().mode.set('preview');
      fixture.detectChanges();

      expect(fixture.debugElement.query(By.directive(CommunityMarkdownComponent))).toBeNull();
      expect(host().querySelector('.empty')?.textContent).toContain(
        'No hay nada para previsualizar',
      );
    });

    it('keeps the label, the character limit and the counter of the body', () => {
      expect(bodyEditor().label()).toBe('Contenido');
      expect(bodyEditor().maxLength()).toBe(30000);
      expect(bodyEditor().showCount()).toBe(true);
      expect(bodyEditor().required()).toBe(true);
    });

    it('sends the Markdown the editor emits as contentMarkdown', () => {
      const submitted = vi.fn();
      component.submitted.subscribe(submitted);
      component.edit('title', 'Cómo funciona el loader de Angular');
      component.onTagsChange(['angular']);
      bodyEditor().value.set('Uso **signals** y `List<String>`');
      fixture.detectChanges();

      component.onSubmit();

      expect(component.content()).toBe('Uso **signals** y `List<String>`');
      expect(submitted).toHaveBeenCalledWith(
        expect.objectContaining({ contentMarkdown: 'Uso **signals** y `List<String>`' }),
      );
    });

    describe('format', () => {
      it('offers Markdown and HTML, with Markdown selected', () => {
        expect(formatButton('Markdown').getAttribute('aria-pressed')).toBe('true');
        expect(formatButton('HTML').getAttribute('aria-pressed')).toBe('false');
        expect(component.contentFormat()).toBe('MARKDOWN');
      });

      it('shows the formatting bar in Markdown on the Write tab, and only there', () => {
        const bar = (): Element | null => host().querySelector('[role="toolbar"]');
        expect(bar()?.getAttribute('aria-label')).toBe('Formato del texto');
        expect(bar()?.querySelectorAll('button')).toHaveLength(7);

        bodyEditor().mode.set('preview');
        fixture.detectChanges();
        expect(bar()).toBeNull();

        bodyEditor().mode.set('write');
        formatButton('HTML').click();
        fixture.detectChanges();
        expect(bar()).toBeNull();
      });

      it('sends the selected format and tells that only a safe subset of HTML is shown', () => {
        const submitted = vi.fn();
        component.submitted.subscribe(submitted);
        expect(host().querySelector('.html-info')).toBeNull();

        formatButton('HTML').click();
        fixture.detectChanges();
        expect(host().querySelector('.html-info')?.getAttribute('aria-label')).toContain(
          'subconjunto seguro de HTML',
        );

        component.edit('title', 'Cómo funciona el loader de Angular');
        component.onTagsChange(['angular']);
        bodyEditor().value.set('<table><tr><td>1</td></tr></table>');
        fixture.detectChanges();
        component.onSubmit();

        expect(submitted).toHaveBeenCalledWith(
          expect.objectContaining({
            contentMarkdown: '<table><tr><td>1</td></tr></table>',
            contentFormat: 'HTML',
          }),
        );
      });

      it('previews HTML as the thread will show it: a table is drawn, script and style are not', () => {
        formatButton('HTML').click();
        component.edit(
          'contentMarkdown',
          '<table><tr><td>1</td></tr></table><script>alert(1)</script><p style="color:red">x</p>',
        );
        bodyEditor().mode.set('preview');
        fixture.detectChanges();

        const preview = fixture.debugElement.query(By.directive(CommunityMarkdownComponent));
        const element = preview.nativeElement as HTMLElement;
        expect(preview.injector.get(CommunityMarkdownComponent).format()).toBe('html');
        expect(element.querySelector('table td')?.textContent).toBe('1');
        expect(element.querySelector('script')).toBeNull();
        expect(element.querySelector('[style]')).toBeNull();
      });

      it('previews Markdown as Markdown, with the HTML typed in it as text', () => {
        component.edit('contentMarkdown', '**negrita** <b>x</b>');
        bodyEditor().mode.set('preview');
        fixture.detectChanges();

        const element = fixture.debugElement.query(By.directive(CommunityMarkdownComponent))
          .nativeElement as HTMLElement;
        expect(element.querySelector('strong')?.textContent).toBe('negrita');
        expect(element.querySelector('b')).toBeNull();
      });

      it('does not count a chosen format as work in progress', () => {
        const dirty: boolean[] = [];
        component.dirtyChanged.subscribe(value => dirty.push(value));

        formatButton('HTML').click();
        fixture.detectChanges();
        expect(dirty).not.toContain(true);
      });

      it('formats the selection with a button of the bar and keeps the draft in sync', () => {
        const textarea = host().querySelector('textarea')!;
        textarea.value = 'palabra';
        textarea.setSelectionRange(0, 7);
        host().querySelector<HTMLButtonElement>('button[data-cmd="bold"]')!.click();
        fixture.detectChanges();

        expect(component.content()).toBe('**palabra**');
      });

      it('applies Ctrl+B from the textarea, and nothing in HTML mode', () => {
        const textarea = host().querySelector('textarea')!;
        textarea.value = 'palabra';
        textarea.setSelectionRange(0, 7);
        textarea.dispatchEvent(
          new KeyboardEvent('keydown', {
            key: 'b',
            ctrlKey: true,
            bubbles: true,
            cancelable: true,
          }),
        );
        fixture.detectChanges();
        expect(component.content()).toBe('**palabra**');

        formatButton('HTML').click();
        fixture.detectChanges();
        textarea.value = 'otra';
        textarea.setSelectionRange(0, 4);
        textarea.dispatchEvent(
          new KeyboardEvent('keydown', {
            key: 'b',
            ctrlKey: true,
            bubbles: true,
            cancelable: true,
          }),
        );
        expect(textarea.value).toBe('otra');
      });
    });

    it('rejects a body above the limit, which the editor cannot stop while typing', () => {
      bodyEditor().value.set('x'.repeat(30001));
      fixture.detectChanges();

      component.onSubmit();
      fixture.detectChanges();

      expect(bodyEditor().error()).not.toBe('');
    });

    it('is disabled while the form is', () => {
      fixture.componentRef.setInput('loading', true);
      fixture.detectChanges();

      expect(bodyEditor().disabled()).toBe(true);
    });

    it('translates the tab and the counter texts', () => {
      expect(bodyEditor().writeLabel()).toBe('Escribir');
      expect(bodyEditor().previewLabel()).toBe('Vista previa');
      expect(bodyEditor().emptyPreviewLabel()).toBe('No hay nada para previsualizar');
      expect(bodyEditor().countLabel()).toBe('{used} de {max} caracteres');
    });

    it('goes back to the write tab to focus a body with an error', () => {
      bodyEditor().mode.set('preview');
      component.edit('title', 'Un título suficientemente largo');
      component.onTagsChange(['angular']);
      fixture.detectChanges();

      component.onSubmit();
      fixture.detectChanges();
      TestBed.tick();

      expect(bodyEditor().mode()).toBe('write');
    });

    it('moves the focus to the body when it is the first field with an error', () => {
      const focus = vi.spyOn(bodyEditor(), 'focus');
      component.edit('title', 'Un título suficientemente largo');
      component.onTagsChange(['angular']);
      fixture.detectChanges();

      component.onSubmit();
      fixture.detectChanges();
      TestBed.tick();

      expect(focus).toHaveBeenCalled();
    });
  });

  it('renders challenge generic-select when challenge options are provided', () => {
    fixture.componentRef.setInput('challenges', [
      { id: '123e4567-e89b-12d3-a456-426614174000', title: 'Desafío 1: BFS' },
      { id: '223e4567-e89b-12d3-a456-426614174000', title: 'Desafío 2: DFS' },
    ]);
    component.selectedType.set('CHALLENGE_RESOLUTION');
    fixture.detectChanges();

    expect(component.hasChallengeOptions()).toBe(true);
    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('generic-select')).toBeTruthy();
  });

  it('offers no way to type a challenge identifier or to switch to one', () => {
    fixture.componentRef.setInput('challenges', [
      { id: '123e4567-e89b-12d3-a456-426614174000', title: 'Desafío 1: BFS' },
    ]);
    component.selectedType.set('CHALLENGE_RESOLUTION');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.challenge-mode-toggle')).toBeNull();
    expect(host.textContent).not.toContain('Ingresar ID manualmente');
    expect(host.textContent).not.toContain('123e4567');
  });

  it('shows an empty state, not a text field, when there is no challenge to pick', () => {
    component.selectedType.set('CHALLENGE_RESOLUTION');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-empty-state')).not.toBeNull();
    expect(host.querySelector('generic-select[ng-reflect-label="Seleccionar desafío"]')).toBeNull();
    expect(
      Array.from(host.querySelectorAll('label')).some(l => l.textContent?.includes('Desafío')),
    ).toBe(false);
  });

  it('does not show the empty state while loading or after a failure', () => {
    component.selectedType.set('CHALLENGE_RESOLUTION');
    fixture.componentRef.setInput('challengesLoading', true);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-empty-state')).toBeNull();

    fixture.componentRef.setInput('challengesLoading', false);
    fixture.componentRef.setInput('challengesFailed', true);
    fixture.detectChanges();
    expect(host.querySelector('generic-empty-state')).toBeNull();
  });

  it('does not show the empty state for a question', () => {
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-empty-state')).toBeNull();
  });

  it('emits cancelled event when clicking cancel', () => {
    const cancelSpy = vi.fn();
    component.cancelled.subscribe(cancelSpy);

    component.onCancel();
    expect(cancelSpy).toHaveBeenCalled();
  });

  it('triggers submission when clicking button[type="submit"] in the DOM', () => {
    let emittedEvent: SubmitPostEvent | undefined;
    component.submitted.subscribe(e => (emittedEvent = e));

    component.forumId.set('f-1');
    component.title.set('¿Cómo implementar recursión en Java?');
    component.content.set('Tengo una duda con el caso base...');
    component.tagsInput.set('java, recursión');
    fixture.detectChanges();

    const submitBtn = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'button[type="submit"]',
    )!;
    expect(submitBtn).toBeTruthy();
    submitBtn.click();
    fixture.detectChanges();

    expect(emittedEvent).toEqual({
      forumId: 'f-1',
      postType: 'QUESTION',
      challengeId: null,
      title: '¿Cómo implementar recursión en Java?',
      contentMarkdown: 'Tengo una duda con el caso base...',
      contentFormat: 'MARKDOWN',
      tags: ['java', 'recursión'],
    });
  });

  it('ignores invalid selectedForumId and falls back to first available forum', () => {
    fixture.componentRef.setInput('selectedForumId', 'non-existent-forum-id');
    fixture.detectChanges();

    expect(component.forumId()).toBe('f-1');
  });

  it('offers no button to mention the agent', () => {
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Mencionar al agente');
  });

  it('blocks submission when an attachment item is invalid', () => {
    const submitSpy = vi.fn();
    component.submitted.subscribe(submitSpy);

    component.forumId.set('f-1');
    component.title.set('Título válido con más de diez caracteres');
    component.content.set('Contenido válido');
    component.tagsInput.set('java');
    fixture.componentRef.setInput('attachmentUploads', [
      {
        id: 'att-invalid',
        file: new File(['binary'], 'prog.exe'),
        progress: 0,
        status: 'invalid',
        errorKey: 'community.attachments.errors.unsupportedType',
      },
    ]);
    fixture.detectChanges();

    component.onSubmit();
    expect(submitSpy).not.toHaveBeenCalled();
  });

  it('allows submission when an attachment item has failed and retry is clicked', () => {
    const submitSpy = vi.fn();
    component.submitted.subscribe(submitSpy);

    component.forumId.set('f-1');
    component.title.set('Título válido con más de diez caracteres');
    component.content.set('Contenido válido');
    component.tagsInput.set('java');
    fixture.componentRef.setInput('postAlreadyCreated', true);
    fixture.componentRef.setInput('attachmentUploads', [
      {
        id: 'att-failed',
        file: new File(['code'], 'Main.java'),
        progress: 0,
        status: 'failed',
        errorKey: 'community.attachments.errors.uploadFailed',
        retryable: true,
      },
    ]);
    fixture.detectChanges();

    component.onSubmit();
    expect(submitSpy).toHaveBeenCalledWith({
      forumId: 'f-1',
      postType: 'QUESTION',
      challengeId: null,
      title: 'Título válido con más de diez caracteres',
      contentMarkdown: 'Contenido válido',
      contentFormat: 'MARKDOWN',
      tags: ['java'],
    });
  });

  it('disables form inputs and blocks type switching when postAlreadyCreated is true', () => {
    fixture.componentRef.setInput('postAlreadyCreated', true);
    fixture.detectChanges();

    expect(component.isFormDisabled()).toBe(true);
    component.onTypeChange('CHALLENGE_RESOLUTION');
    expect(component.selectedType()).toBe('QUESTION');
  });

  it('rejects a tag longer than the endpoint limit before publishing', () => {
    component.tagsInput.set('x'.repeat(51));
    expect(component.tagsError()).not.toBeNull();
  });

  describe('text left pending in the tags field', () => {
    const fillValidForm = (): void => {
      component.forumId.set('f-1');
      component.title.set('¿Cómo implementar recursión en Java?');
      component.content.set('Tengo una duda con el caso base...');
      component.tagsInput.set('java, recursion');
      fixture.detectChanges();
    };

    const typeInTagField = (text: string): HTMLInputElement => {
      const input = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
        'app-community-tag-input input',
      )!;
      input.value = text;
      input.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      return input;
    };

    it.each([
      ['a too long tag', 'x'.repeat(52)],
      ['a short tag typed without a comma', 'extra'],
    ])('blocks publishing with %s and sends the person to the field', async (_label, text) => {
      const submitSpy = vi.fn();
      component.submitted.subscribe(submitSpy);
      fillValidForm();
      const input = typeInTagField(text);

      component.onSubmit();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(submitSpy).not.toHaveBeenCalled();
      expect(component.errorsList().some(message => message.includes('coma'))).toBe(true);
      expect(host.querySelector('generic-callout[tone="danger"]')?.textContent).toContain('coma');
      expect(host.querySelector('app-community-tag-input .field-error')?.textContent).toContain(
        'coma',
      );
      expect(document.activeElement).toBe(input);
    });

    it('publishes again once the pending text is converted or deleted', () => {
      const submitSpy = vi.fn();
      component.submitted.subscribe(submitSpy);
      fillValidForm();
      const input = typeInTagField('extra');
      component.onSubmit();
      expect(submitSpy).not.toHaveBeenCalled();

      input.value = '';
      input.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      expect(component.errorsList()).toEqual([]);

      component.onSubmit();
      expect(submitSpy).toHaveBeenCalledTimes(1);
    });

    it('does not complain about the pending text before the first submit', () => {
      fillValidForm();
      typeInTagField('extra');
      expect(component.errorsList()).toEqual([]);
    });
  });

  it('keeps the destination fixed while the publication request is pending', () => {
    fixture.componentRef.setInput('loading', true);
    fixture.detectChanges();
    component.onTypeChange('CHALLENGE_RESOLUTION');
    expect(component.selectedType()).toBe('QUESTION');
  });

  it('renders backend title errors on the field without clearing the draft', () => {
    component.title.set('My existing question title');
    fixture.componentRef.setInput('fieldErrors', { title: 'serverField' });
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-input input[aria-invalid="true"]')).not.toBeNull();
    expect(component.title()).toBe('My existing question title');
  });

  it('offers canonical tag suggestions while retaining completed tags and focus', () => {
    component.tagsInput.set('spring');
    component.onTagsChange(['spring']);
    fixture.componentRef.setInput('tagSuggestions', [
      {
        id: 'tag-java',
        name: 'java',
        normalizedName: 'java',
        usageCount: 2,
      },
    ]);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const input = host.querySelector<HTMLInputElement>('.tags-field-wrapper input')!;
    input.value = 'ja';
    input.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();

    const suggestion = Array.from(
      host.querySelectorAll<HTMLElement>('.suggestion-item, button'),
    ).find(item => item.textContent?.includes('java'));
    expect(suggestion).toBeDefined();
    suggestion!.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true }));
    fixture.detectChanges();

    expect(component.parsedTags()).toEqual(['spring', 'java']);
    expect(host.querySelector('.tags-field-wrapper input')).toBe(document.activeElement);
  });

  it('emits the normalized tag prefix and draft changes while keeping the entered text', () => {
    const queries: string[] = [];
    const dirty: boolean[] = [];
    const changed: string[] = [];
    component.tagsQueryChanged.subscribe(value => queries.push(value));
    component.dirtyChanged.subscribe(value => dirty.push(value));
    component.fieldChanged.subscribe(value => changed.push(value));
    const host = fixture.nativeElement as HTMLElement;
    const tags = host.querySelector<HTMLInputElement>('.tags-field-wrapper input')!;
    tags.value = 'java, ÁNGULAR C++';
    tags.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();

    expect(queries.at(-1)).toBe('angular-c++');
    expect(dirty.at(-1)).toBe(true);
    expect(changed).toEqual(['tags']);
    expect(tags.value.trim()).toBe('ÁNGULAR C++');

    const removeBtn = host.querySelector<HTMLButtonElement>('.chip-remove');
    removeBtn?.click();
    tags.value = '';
    tags.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
    expect(dirty.at(-1)).toBe(false);
  });

  it('treats the initial forum as pristine and changing only the destination as not a draft', () => {
    const dirty: boolean[] = [];
    component.dirtyChanged.subscribe(value => dirty.push(value));
    // Re-evaluate the initial state with a different array containing the same valid forums.
    fixture.componentRef.setInput('forums', [...mockForums]);
    fixture.detectChanges();
    expect(component.forumId()).toBe('f-1');

    component.onForumChange('f-2');
    fixture.detectChanges();
    component.onForumChange('f-1');
    fixture.detectChanges();
    expect(dirty).not.toContain(true);
  });

  it('does not count switching the type as a draft, but typing a title still does', () => {
    const dirty: boolean[] = [];
    component.dirtyChanged.subscribe(value => dirty.push(value));
    fixture.detectChanges();

    component.onTypeChange('CHALLENGE_RESOLUTION');
    fixture.detectChanges();
    expect(dirty).not.toContain(true);

    component.title.set('Mi pregunta');
    fixture.detectChanges();
    expect(dirty.at(-1)).toBe(true);
  });

  it.each(['loading', 'postAlreadyCreated'])('locks the draft while %s is true', state => {
    component.content.set('Existing question');
    fixture.componentRef.setInput(state, true);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const title = host.querySelector<HTMLInputElement>('generic-input input')!;
    expect(title.disabled).toBe(true);
    const typeButtons = host.querySelectorAll<HTMLButtonElement>(
      '.type-selector generic-segmented button',
    );
    expect(typeButtons).toHaveLength(2);
    for (const button of typeButtons) expect(button.disabled).toBe(true);
    typeButtons[1].click();
    expect(component.selectedType()).toBe('QUESTION');
    component.edit('title', 'Replacement title');
    expect(component.title()).toBe('');
    expect(component.content()).toBe('Existing question');
  });

  it('shows a retry callout, without a text field, when the challenges cannot be loaded', () => {
    const retry = vi.fn();
    component.retryChallenges.subscribe(retry);
    component.onTypeChange('CHALLENGE_RESOLUTION');
    fixture.componentRef.setInput('challengesFailed', true);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const callout = host.querySelector('generic-callout[tone="warning"]');
    expect(callout).not.toBeNull();
    callout?.querySelector<HTMLButtonElement>('button')?.click();
    expect(retry).toHaveBeenCalledOnce();
    expect(host.querySelector('generic-input input[placeholder*="123e4567"]')).toBeNull();
  });

  describe('edit mode', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

    const loadedPost = (patch: Partial<PostDetail> = {}): PostDetail =>
      ({
        id: 'p-1',
        cohortId: 'c-1',
        forumId: 'f-2',
        authorUserId: 'u-1',
        postType: 'QUESTION',
        challengeId: null,
        title: 'How does the loader work?',
        contentMarkdown: 'Original **body**',
        status: 'OPEN',
        tags: [{ name: 'angular' }, { name: 'signals' }],
        attachments: [],
        ...patch,
      }) as unknown as PostDetail;

    const edit = (post: PostDetail = loadedPost(), inputs: Record<string, unknown> = {}): void => {
      fixture.componentRef.setInput('post', post);
      for (const [name, value] of Object.entries(inputs))
        fixture.componentRef.setInput(name, value);
      fixture.detectChanges();
    };

    const submitForm = (): void => {
      host()
        .querySelector('form')!
        .dispatchEvent(new Event('submit', { cancelable: true }));
      fixture.detectChanges();
    };

    it('preloads title, body, tags and forum from the post', () => {
      edit();

      expect(component.title()).toBe('How does the loader work?');
      expect(component.content()).toBe('Original **body**');
      expect(component.tags()).toEqual(['angular', 'signals']);
      expect(component.forumId()).toBe('f-2');
      expect(component.isEditMode()).toBe(true);
      expect(host().querySelector('generic-title')?.textContent).toContain('Editar publicación');
      expect(bodyEditor().value()).toBe('Original **body**');
    });

    it('does not let the person change forum, type or challenge, nor attach files', () => {
      edit(loadedPost({ postType: 'CHALLENGE_RESOLUTION', challengeId: 'chal-1' }));

      expect(component.selectedType()).toBe('CHALLENGE_RESOLUTION');
      for (const control of host().querySelectorAll<HTMLButtonElement>(
        '.type-selector generic-segmented button',
      ))
        expect(control.disabled).toBe(true);
      expect(host().querySelectorAll('generic-select')).toHaveLength(1);
      expect(host().textContent).not.toContain('chal-1');
      expect(host().querySelector('app-post-attachment-upload')).toBeNull();
      const forum = host().querySelector<HTMLElement>('generic-select');
      expect(forum?.querySelector('select, button')?.hasAttribute('disabled')).toBe(true);
    });

    it('keeps the forum of the post even when it is archived', () => {
      fixture.componentRef.setInput('forums', [
        mockForums[0],
        { ...mockForums[1], isArchived: true },
      ]);
      edit();

      expect(component.forumId()).toBe('f-2');
      expect(component.forumOptions().map(o => o.value)).toContain('f-2');
    });

    it('asks for an edit reason only to someone who is not the author', () => {
      edit();
      expect(host().textContent).not.toContain('Motivo de la edición');

      fixture.componentRef.setInput('reasonRequired', true);
      fixture.detectChanges();
      expect(host().textContent).toContain('Motivo de la edición');

      component.edit('title', 'A new and longer title');
      submitForm();
      expect(component.reasonError()).toBe('El motivo es obligatorio al editar contenido ajeno.');
    });

    it('rejects a reason above 500 characters', () => {
      edit(loadedPost(), { reasonRequired: true });
      component.reason.set('x'.repeat(501));
      component.edit('title', 'A new and longer title');
      submitForm();

      expect(component.reasonError()).toBe('El motivo no puede superar los 500 caracteres.');
    });

    it('makes the body read-only for someone who may not edit it', () => {
      const updated = vi.fn();
      component.updated.subscribe(updated);
      edit(loadedPost({ contentMarkdown: null }), { canEditBody: false, reasonRequired: true });

      expect(bodyEditor().disabled()).toBe(true);
      expect(bodyEditor().hint()).not.toBe('');

      component.edit('title', 'A new and longer title');
      component.reason.set('Fixed the title');
      submitForm();

      expect(updated).toHaveBeenCalledWith({
        title: 'A new and longer title',
        tags: ['angular', 'signals'],
        reason: 'Fixed the title',
      });
    });

    it('is dirty only when it differs from the loaded post', () => {
      const dirty: boolean[] = [];
      component.dirtyChanged.subscribe(value => dirty.push(value));
      edit();
      expect(dirty.at(-1)).toBe(false);

      component.edit('title', 'Another title that is long');
      fixture.detectChanges();
      expect(dirty.at(-1)).toBe(true);

      component.edit('title', 'How does the loader work?');
      fixture.detectChanges();
      expect(dirty.at(-1)).toBe(false);

      component.onTagsChange(['signals', 'angular']);
      fixture.detectChanges();
      expect(dirty.at(-1)).toBe(false);

      component.onTagsChange(['angular']);
      fixture.detectChanges();
      expect(dirty.at(-1)).toBe(true);
    });

    it('emits the PATCH payload with the body only when it changed', () => {
      const updated = vi.fn();
      const submitted = vi.fn();
      component.updated.subscribe(updated);
      component.submitted.subscribe(submitted);
      edit();

      component.edit('title', 'A new and longer title');
      submitForm();
      expect(updated).toHaveBeenLastCalledWith({
        title: 'A new and longer title',
        tags: ['angular', 'signals'],
      });

      component.edit('contentMarkdown', 'Brand new body');
      submitForm();
      expect(updated).toHaveBeenLastCalledWith({
        title: 'A new and longer title',
        tags: ['angular', 'signals'],
        contentMarkdown: 'Brand new body',
        contentFormat: 'MARKDOWN',
      });
      expect(submitted).not.toHaveBeenCalled();
    });

    it('keeps the stored format of the post and lets the author change it', () => {
      const updated = vi.fn();
      component.updated.subscribe(updated);
      edit(loadedPost({ contentMarkdown: '<p>hola</p>', contentFormat: 'HTML' }));

      expect(component.contentFormat()).toBe('HTML');
      expect(formatButton('HTML').getAttribute('aria-pressed')).toBe('true');
      expect(component.editDirty()).toBe(false);

      // Same format, new body: the format travels with it
      component.edit('contentMarkdown', '<p>chau</p>');
      submitForm();
      expect(updated).toHaveBeenLastCalledWith({
        title: 'How does the loader work?',
        tags: ['angular', 'signals'],
        contentMarkdown: '<p>chau</p>',
        contentFormat: 'HTML',
      });

      // Another format with the same body is still an edit, sent with the body
      component.edit('contentMarkdown', '<p>hola</p>');
      formatButton('Markdown').click();
      fixture.detectChanges();
      expect(component.editDirty()).toBe(true);
      submitForm();
      expect(updated).toHaveBeenLastCalledWith({
        title: 'How does the loader work?',
        tags: ['angular', 'signals'],
        contentMarkdown: '<p>hola</p>',
        contentFormat: 'MARKDOWN',
      });
    });

    it('reads a post with no format as Markdown', () => {
      edit(loadedPost({ contentFormat: null }));

      expect(component.contentFormat()).toBe('MARKDOWN');
      expect(component.editDirty()).toBe(false);
    });

    it('does not change the format of a body the person may not edit', () => {
      edit(loadedPost({ contentFormat: 'HTML' }), { canEditBody: false });

      expect(formatButton('Markdown').disabled).toBe(true);
      formatButton('Markdown').click();
      expect(component.contentFormat()).toBe('HTML');
    });

    it('emits the PATCH payload with empty tags when clearing all tags (#2290)', () => {
      const updated = vi.fn();
      component.updated.subscribe(updated);
      edit();

      component.onTagsChange([]);
      fixture.detectChanges();
      expect(component.tagsError()).toBeNull();
      expect(component.editDirty()).toBe(true);

      submitForm();
      expect(updated).toHaveBeenCalledWith({
        title: 'How does the loader work?',
        tags: [],
      });
    });

    it('does not submit an invalid edit', () => {
      const updated = vi.fn();
      component.updated.subscribe(updated);
      edit();
      component.edit('title', 'short');
      submitForm();

      expect(updated).not.toHaveBeenCalled();
      expect(component.errorsList().length).toBeGreaterThan(0);
    });

    it('disables the save button until something changes', () => {
      edit();
      const save = (): HTMLButtonElement =>
        host().querySelector<HTMLButtonElement>('button[type="submit"]')!;
      expect(save().disabled).toBe(true);

      component.edit('title', 'A new and longer title');
      fixture.detectChanges();
      expect(save().disabled).toBe(false);
      expect(save().textContent).toContain('Guardar cambios');
    });
  });
});
