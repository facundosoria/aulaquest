import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import {
  GenericBadge,
  GenericButton,
  GenericDropdown,
  GenericCheckbox,
  GenericConfirmModal,
  GenericInput,
  GenericSelect,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { DraftQuestion } from '../../data-access/question-generator.models';
import { DraftQuestionAction, DraftQuestionCardComponent } from './draft-question-card.component';

const question = (overrides: Partial<DraftQuestion> = {}): DraftQuestion => ({
  id: 'q-1',
  position: 2,
  type: 'MULTIPLE_CHOICE',
  difficulty: 'MEDIUM',
  statement: '¿Qué política sigue una pila?',
  options: ['FIFO', 'LIFO', 'Aleatoria', 'Por prioridad'],
  correctOptionIndex: 1,
  reviewStatus: 'PENDING',
  regenerationsUsed: 0,
  regenerationsLeft: 3,
  source: {
    documentId: 'doc-1',
    documentName: 'Apuntes.pdf',
    pageNumber: 4,
    text: 'Una pila sigue la política LIFO',
  },
  ...overrides,
});

describe('DraftQuestionCardComponent status strip', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [DraftQuestionCardComponent],
    });
  });

  it.each(['PENDING', 'APPROVED', 'DISCARDED'] as const)(
    'exposes the %s review status to the styles',
    status => {
      const fixture = TestBed.createComponent(DraftQuestionCardComponent);
      fixture.componentRef.setInput('question', question({ reviewStatus: status }));
      fixture.detectChanges();

      expect(
        (fixture.nativeElement as HTMLElement)
          .querySelector('article')
          ?.getAttribute('data-status'),
      ).toBe(status);
    },
  );

  it('keeps the status as a text label, not only as a color', () => {
    const fixture = TestBed.createComponent(DraftQuestionCardComponent);
    fixture.componentRef.setInput('question', question({ reviewStatus: 'APPROVED' }));
    fixture.detectChanges();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-badge')?.textContent,
    ).toMatch(/\S/);
  });
});

describe('DraftQuestionCardComponent (HU86)', () => {
  let fixture: ComponentFixture<DraftQuestionCardComponent>;
  let actions: DraftQuestionAction[];

  const render = (value: DraftQuestion, editable = true): void => {
    fixture = TestBed.createComponent(DraftQuestionCardComponent);
    fixture.componentRef.setInput('question', value);
    fixture.componentRef.setInput('editable', editable);
    actions = [];
    fixture.componentInstance.action.subscribe(action => actions.push(action));
    fixture.detectChanges();
  };

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  /** A review action, wherever the card has it: a button or an entry of the ⋯ menu. */
  const action = (label: string): { disabled: () => boolean; click: () => void } | undefined => {
    const element = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find(
      candidate => candidate.textContent?.includes(label),
    );
    if (element) {
      return { disabled: () => element.disabled, click: () => element.click() };
    }
    const menu = fixture.debugElement.query(By.directive(GenericDropdown))?.componentInstance as
      GenericDropdown | undefined;
    const item = menu?.items().find(candidate => candidate.label.includes(label));
    return item && menu
      ? { disabled: () => item.disabled === true, click: () => menu.itemSelect.emit(item) }
      : undefined;
  };

  const button = action;

  const click = (label: string): void => {
    action(label)!.click();
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [DraftQuestionCardComponent],
    });
  });

  it('HU92 - marks each option with its letter and leaves editing in the menu', () => {
    render(question());

    const host = fixture.nativeElement as HTMLElement;
    const letters = [...host.querySelectorAll('.letter')].map(item => item.textContent?.trim());
    expect(letters.slice(0, 2)).toEqual(['A', 'B']);
    expect(host.querySelector('.option.correct')?.textContent).toContain('Correcta');
    const menu = fixture.debugElement.query(By.directive(GenericDropdown))
      .componentInstance as GenericDropdown;
    expect(menu.items().map(item => item.id)).toEqual(['edit']);
  });

  describe('a multiple choice with several correct options', () => {
    const several = (): DraftQuestion =>
      question({
        options: ['Uno', 'Dos', 'Tres', 'Cuatro', 'Cinco'],
        correctOptionIndex: undefined,
        correctOptionIndexes: [0, 3],
      });

    it('marks every correct option', () => {
      render(several());

      const host = fixture.nativeElement as HTMLElement;
      const correct = [...host.querySelectorAll('.option.correct .option-text')];
      expect(correct.map(option => option.textContent)).toEqual(['Uno', 'Cuatro']);
    });

    it('edits all its options and asks for as many correct ones with checkboxes', () => {
      render(several());
      const menu = fixture.debugElement.query(By.directive(GenericDropdown))
        .componentInstance as GenericDropdown;
      menu.itemSelect.emit(menu.items().find(item => item.id === 'edit')!);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelectorAll('.correct-options generic-checkbox').length).toBe(5);
      expect(host.querySelector('generic-radio-group')).toBeNull();
    });
  });

  describe('regenerating next to approving and discarding', () => {
    const regenerateButton = (): HTMLButtonElement | undefined =>
      [
        ...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
          '.actions button',
        ),
      ].find(candidate => candidate.textContent?.includes('Regenerar'));

    it('shows it in the actions, without the regenerations left, and asks for it', () => {
      render(question());
      const emitted: unknown[] = [];
      fixture.componentInstance.action.subscribe(action => emitted.push(action));

      expect(regenerateButton()?.textContent?.trim()).toBe('Regenerar');
      regenerateButton()?.click();

      expect(emitted).toEqual([{ kind: 'regenerate' }]);
    });

    it('stays visible but closed without regenerations left', () => {
      render(question({ regenerationsUsed: 3, regenerationsLeft: 0 }));

      expect(regenerateButton()?.disabled).toBe(true);
    });

    it('H-54 - says how many attempts the question has left, out of 3', () => {
      render(question({ regenerationsUsed: 1, regenerationsLeft: 2 }));

      expect(text()).toContain('Intentos restantes: 2 de 3');
    });

    it('leaves no empty menu on a question that failed to generate, which cannot be edited', () => {
      render(question({ generationFailed: true }));

      expect(fixture.debugElement.query(By.directive(GenericDropdown))).toBeNull();
      expect(regenerateButton()).toBeDefined();
    });
  });

  it('CA1 - shows the statement, the marked answer, the difficulty and the source page', () => {
    render(question());

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('h3')?.getAttribute('aria-label'),
    ).toBe('Pregunta 2');
    expect(text()).toContain('Pedida: media');
    expect(text()).toContain('LIFO');
    expect(text()).toContain('Correcta');
    expect(text()).toContain('Apuntes.pdf · pág. 4');
    expect(text()).toContain('Pendiente');
  });

  describe('the fragment of the material, a quiet footnote (HU120)', () => {
    const sourceButton = (): HTMLButtonElement =>
      [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find(candidate =>
        candidate.textContent?.includes('pág.'),
      )!;
    const quote = (): HTMLElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector('blockquote.source');

    it('starts folded, as a link that says the document and the page', () => {
      render(question());

      expect(sourceButton().textContent?.trim()).toBe('Apuntes.pdf · pág. 4');
      expect(sourceButton().getAttribute('aria-expanded')).toBe('false');
      expect(quote()).toBeNull();
    });

    it('opens the quote it controls, and folds it again', () => {
      render(question());

      sourceButton().click();
      fixture.detectChanges();

      expect(sourceButton().getAttribute('aria-expanded')).toBe('true');
      expect(quote()?.textContent).toBe('Una pila sigue la política LIFO');
      expect(sourceButton().getAttribute('aria-controls')).toBe(quote()?.id);

      sourceButton().click();
      fixture.detectChanges();
      expect(quote()).toBeNull();
    });

    it('CA8 - shows a fragment with HTML as literal text', () => {
      render(
        question({
          source: { ...question().source!, text: '<img src=x onerror=alert(1)> LIFO' },
        }),
      );

      sourceButton().click();
      fixture.detectChanges();

      expect((fixture.nativeElement as HTMLElement).querySelector('img')).toBeNull();
      expect(quote()?.textContent).toBe('<img src=x onerror=alert(1)> LIFO');
    });

    it('keeps the warning of a suspect fragment in sight without opening it', () => {
      render(question({ source: { ...question().source!, instructionSuspect: true } }));

      const badges = fixture.debugElement
        .queryAll(By.directive(GenericBadge))
        .map(element => (element.nativeElement as HTMLElement).textContent?.trim());
      expect(badges).toContain('Fragmento sospechoso');
    });
  });

  describe('picking it for an action on several questions (HU120)', () => {
    const pick = (): GenericCheckbox | undefined =>
      fixture.debugElement.query(By.directive(GenericCheckbox))?.componentInstance as
        GenericCheckbox | undefined;

    it('has no checkbox unless the page lets questions be picked', () => {
      render(question());

      expect(pick()).toBeUndefined();
    });

    it('names the checkbox by its question and says when it is picked', () => {
      render(question());
      fixture.componentRef.setInput('selectable', true);
      fixture.detectChanges();

      pick()!.checked.set(true);
      fixture.detectChanges();

      expect(pick()!.label()).toBe('Seleccionar la pregunta 2');
      expect(fixture.componentInstance.selected()).toBe(true);
    });

    it('cannot be picked while an action on it is in flight', () => {
      render(question());
      fixture.componentRef.setInput('selectable', true);
      fixture.componentRef.setInput('busy', true);
      fixture.detectChanges();

      expect(pick()!.disabled()).toBe(true);
    });
  });

  it('CA8 - shows a statement with HTML as literal text', () => {
    render(question({ statement: '<img src=x onerror=alert(1)> ¿Qué es?' }));

    expect((fixture.nativeElement as HTMLElement).querySelector('img')).toBeNull();
    expect(text()).toContain('<img src=x onerror=alert(1)>');
  });

  it('CA7 - a question that could not be generated cannot be approved', () => {
    render(question({ generationFailed: true, failureReasons: ['sin material'] }));

    expect(button('Aprobar')?.disabled()).toBe(true);
    expect(text()).toContain('No se pudo generar esta pregunta');
    expect(button('Editar')).toBeUndefined();
  });

  describe('inside a card of a fixed size', () => {
    const body = (): HTMLElement =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.body')!;

    it('scrolls the content by keyboard too, leaving the title and the actions in sight', () => {
      render(question());
      fixture.componentRef.setInput('contained', true);
      fixture.detectChanges();

      expect(body().classList.contains('contained')).toBe(true);
      expect(body().getAttribute('tabindex')).toBe('0');
      expect(body().getAttribute('aria-label')).toBe('Pregunta 2');
      expect(body().textContent).toContain('LIFO');
      expect(body().querySelector('.header, .footer')).toBeNull();
    });

    it('keeps the opened fragment in the content that scrolls', () => {
      render(question());
      fixture.componentRef.setInput('contained', true);
      fixture.detectChanges();
      const open = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find(
        candidate => candidate.textContent?.includes('pág.'),
      );

      open?.click();
      fixture.detectChanges();

      expect(body().querySelector('.source')).not.toBeNull();
    });

    const backToPending = (): GenericButton | undefined =>
      fixture.debugElement
        .queryAll(By.directive(GenericButton))
        .map(element => element.componentInstance as GenericButton)
        .find(candidate => candidate.ariaLabel() === 'Volver a pendiente');

    it('fits the actions in one line: going back to pending says it short, and names it whole', () => {
      render(question({ reviewStatus: 'DISCARDED' }));
      fixture.componentRef.setInput('contained', true);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;

      expect(host.querySelector('article')?.classList.contains('contained')).toBe(true);
      expect(host.querySelector('.actions')?.textContent).toContain('Deshacer');
      expect(host.querySelector('.actions')?.textContent).not.toContain('Volver a pendiente');
      expect(backToPending()).toBeDefined();
    });

    const renderContained = (value: DraftQuestion): HTMLElement => {
      render(value);
      fixture.componentRef.setInput('contained', true);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };
    const menu = (): GenericDropdown =>
      fixture.debugElement.query(By.directive(GenericDropdown))
        .componentInstance as GenericDropdown;

    it('leaves regenerating in the menu, so the actions fit in one line', () => {
      const host = renderContained(question());

      expect(host.querySelector('.actions')?.textContent).not.toContain('Regenerar');
      expect(
        menu()
          .items()
          .map(item => item.id),
      ).toEqual(['edit', 'regenerate']);
    });

    it('regenerates from the menu, without opening the edition', () => {
      renderContained(question());

      menu().itemSelect.emit(
        menu()
          .items()
          .find(item => item.id === 'regenerate')!,
      );
      fixture.detectChanges();

      expect(actions).toEqual([{ kind: 'regenerate' }]);
      expect((fixture.nativeElement as HTMLElement).querySelector('.edit')).toBeNull();
    });

    it('still edits from the menu', () => {
      renderContained(question());

      menu().itemSelect.emit(
        menu()
          .items()
          .find(item => item.id === 'edit')!,
      );
      fixture.detectChanges();

      expect((fixture.nativeElement as HTMLElement).querySelector('.edit')).not.toBeNull();
    });

    it('disables regenerating in the menu when no regenerations are left', () => {
      renderContained(question({ regenerationsLeft: 0 }));

      expect(
        menu()
          .items()
          .find(item => item.id === 'regenerate')?.disabled,
      ).toBe(true);
    });

    it('keeps regenerating at hand on a question that failed to generate, which has no menu', () => {
      const host = renderContained(question({ generationFailed: true }));

      expect(host.querySelector('.actions')?.textContent).toContain('Regenerar');
    });

    /** The rows of the footer, in order. */
    const footerRows = (host: HTMLElement): string[] =>
      [...host.querySelectorAll('.footer > *')].map(row => row.className.split(' ')[0]);

    it.each(['PENDING', 'APPROVED'] as const)(
      'lays out the footer of a %s card with the same rows, so a row of the grid lines up',
      reviewStatus => {
        const host = renderContained(
          question({ type: 'OPEN_ANSWER', options: undefined, reviewStatus }),
        );

        expect(footerRows(host)).toEqual(['source-line', 'actions']);
        expect(host.querySelector('generic-switch')).toBeNull();
      },
    );

    it('separates the file name, which is cut, from its page, which stays in sight', () => {
      const host = renderContained(question());

      expect(host.querySelector('.source-toggle .source-name')?.textContent).toBe('Apuntes.pdf');
      expect(host.querySelector('.source-toggle .source-page')?.textContent?.trim()).toBe(
        '· pág. 4',
      );
      expect(host.querySelector('.source-toggle')?.textContent?.trim()).toBe(
        'Apuntes.pdf · pág. 4',
      );
    });

    it('opens the source of an approved card too', () => {
      const host = renderContained(question({ reviewStatus: 'APPROVED' }));

      host.querySelector<HTMLButtonElement>('.source-toggle')?.click();
      fixture.detectChanges();

      expect(body().querySelector('.source')).not.toBeNull();
    });

    it('keeps the whole text in the list, where it fits', () => {
      render(question({ reviewStatus: 'DISCARDED' }));

      const actions = (fixture.nativeElement as HTMLElement).querySelector('.actions');
      expect(actions?.textContent).toContain('Regenerar');
      expect(actions?.textContent).toContain('Volver a pendiente');
      expect(actions?.textContent).not.toContain('Deshacer');
    });

    it('adds no stop for the keyboard in the list, where nothing scrolls', () => {
      render(question());

      expect(body().classList.contains('contained')).toBe(false);
      expect(body().hasAttribute('tabindex')).toBe(false);
    });
  });

  it('CA3 - without regenerations left, "Regenerar" is disabled and says why', () => {
    render(question({ regenerationsUsed: 3, regenerationsLeft: 0 }));

    expect(button('Regenerar')?.disabled()).toBe(true);
    expect(text()).toContain('Ya se usaron las 3 regeneraciones');
  });

  const confirmModal = (): GenericConfirmModal =>
    fixture.debugElement.query(By.directive(GenericConfirmModal))
      .componentInstance as GenericConfirmModal;

  it('emits the review actions', () => {
    render(question());

    click('Aprobar');
    click('Descartar');
    confirmModal().confirm();

    expect(actions).toEqual([
      { kind: 'review', status: 'APPROVED' },
      { kind: 'review', status: 'DISCARDED' },
    ]);
  });

  it('asks before discarding, as a destructive action', () => {
    render(question());

    click('Descartar');

    expect(actions).toEqual([]);
    expect(confirmModal().open()).toBe(true);
    expect(confirmModal().destructive()).toBe(true);
    expect(confirmModal().title()).toBe('¿Descartar la pregunta 2?');
  });

  it('keeps the question as it was when the discard is cancelled', () => {
    render(question());

    click('Descartar');
    confirmModal().cancel();
    fixture.detectChanges();

    expect(actions).toEqual([]);
    expect(confirmModal().open()).toBe(false);
  });

  it('does not save an invalid edition and says what to fix', () => {
    render(question({ type: 'SHORT_ANSWER', options: undefined, expectedAnswer: 'pila' }));
    click('Editar');

    const answer = fixture.debugElement
      .queryAll(By.directive(GenericInput))
      .map(element => element.componentInstance as GenericInput)
      .find(input => input.label().startsWith('Respuesta esperada'))!;
    answer.value.set('dos palabras');
    fixture.detectChanges();
    click('Guardar cambios');

    expect(actions).toEqual([]);
    expect(text()).toContain('una sola palabra');
  });

  it('emits a valid edition', () => {
    render(
      question({
        type: 'OPEN_ANSWER',
        options: undefined,
        expectedAnswer: 'Una estructura LIFO de datos.',
      }),
    );
    click('Editar');

    const statement = fixture.debugElement.query(By.directive(GenericTextarea))
      .componentInstance as GenericTextarea;
    statement.value.set('Explicá qué es una pila y para qué sirve.');
    fixture.detectChanges();
    click('Guardar cambios');

    expect(actions).toEqual([
      {
        kind: 'edit',
        edit: {
          statement: 'Explicá qué es una pila y para qué sirve.',
          expectedAnswer: 'Una estructura LIFO de datos.',
        },
      },
    ]);
  });

  describe('a sent edition', () => {
    const openAnswer = (): DraftQuestion =>
      question({
        type: 'OPEN_ANSWER',
        options: undefined,
        expectedAnswer: 'Una estructura LIFO de datos.',
      });
    const statement = (): GenericTextarea =>
      fixture.debugElement.query(By.directive(GenericTextarea))
        .componentInstance as GenericTextarea;

    const sendEdit = (): void => {
      render(openAnswer());
      click('Editar');
      statement().value.set('Explicá qué es una pila y para qué sirve.');
      fixture.detectChanges();
      click('Guardar cambios');
      fixture.componentRef.setInput('busy', true);
      fixture.detectChanges();
    };

    it('stays open with the text while the page saves it, and keeps it when the save fails', () => {
      sendEdit();
      expect(statement().value()).toBe('Explicá qué es una pila y para qué sirve.');

      // The page failed: it stops being busy and gives back the same question.
      fixture.componentRef.setInput('busy', false);
      fixture.detectChanges();

      expect(button('Guardar cambios')).toBeDefined();
      expect(statement().value()).toBe('Explicá qué es una pila y para qué sirve.');
    });

    it('closes once the page gives back the saved question', () => {
      sendEdit();

      fixture.componentRef.setInput('question', {
        ...openAnswer(),
        statement: 'Explicá qué es una pila y para qué sirve.',
      });
      fixture.componentRef.setInput('busy', false);
      fixture.detectChanges();

      expect(button('Guardar cambios')).toBeUndefined();
      expect(button('Editar')).toBeDefined();
    });
  });

  describe('an approved question during the review (HU92)', () => {
    const approved = (): DraftQuestion => question({ reviewStatus: 'APPROVED' });

    it('folds to its statement and one way back', () => {
      render(approved());

      expect(text()).toContain(approved().statement);
      expect(text()).not.toContain('Correcta');
      expect(text()).not.toContain('pág.');
      expect(button('Editar')).toBeUndefined();
      expect(button('Descartar')).toBeUndefined();

      click('Deshacer');

      expect(actions).toEqual([{ kind: 'review', status: 'PENDING' }]);
    });

    it('undoes from the actions at the bottom, and picks the question from the top', () => {
      render(approved());
      fixture.componentRef.setInput('selectable', true);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;

      expect(host.querySelector('.header')?.textContent).not.toContain('Deshacer');
      expect(host.querySelector('.footer .actions')?.textContent).toContain('Deshacer');
      expect(host.querySelector('.header generic-checkbox')).not.toBeNull();
    });

    it('keeps the name of the check for assistive technology, with its text out of sight', () => {
      render(approved());
      fixture.componentRef.setInput('selectable', true);
      fixture.detectChanges();
      const check = (fixture.nativeElement as HTMLElement).querySelector(
        '.header generic-checkbox',
      );

      expect(check?.classList.contains('select')).toBe(true);
      expect(check?.querySelector('label')?.textContent).toContain('Seleccionar la pregunta 2');
    });

    it('stays whole while the page asks to look at it', () => {
      render(approved());
      fixture.componentRef.setInput('highlighted', true);
      fixture.detectChanges();

      expect(button('Deshacer')).toBeUndefined();
      expect(text()).toContain('Correcta');
    });

    it('stays whole while its fragment carries a warning', () => {
      render(
        question({
          reviewStatus: 'APPROVED',
          source: { ...question().source!, instructionSuspect: true },
        }),
      );

      expect(button('Deshacer')).toBeUndefined();
      expect(text()).toContain('Correcta');
    });

    it('stays whole once the version is approved, where it can be read before the import', () => {
      render(approved(), false);

      expect(button('Deshacer')).toBeUndefined();
      expect(text()).toContain('Correcta');
    });
  });

  it('CA6 - an approved version is read-only', () => {
    render(question({ reviewStatus: 'APPROVED' }), false);

    expect(button('Descartar')).toBeUndefined();
    expect(button('Editar')).toBeUndefined();
  });
});

describe('DraftQuestionCardComponent, the types that use the course material (T07)', () => {
  let fixture: ComponentFixture<DraftQuestionCardComponent>;
  let actions: DraftQuestionAction[];

  const material = (overrides: Partial<DraftQuestion>): DraftQuestion =>
    question({ options: undefined, correctOptionIndex: undefined, ...overrides });

  const render = (value: DraftQuestion): void => {
    fixture = TestBed.createComponent(DraftQuestionCardComponent);
    fixture.componentRef.setInput('question', value);
    fixture.componentRef.setInput('editable', true);
    actions = [];
    fixture.componentInstance.action.subscribe(action => actions.push(action));
    fixture.detectChanges();
  };

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent ?? '';

  /** Clicks the button whose text, or whose accessible name, is the label. */
  const click = (label: string): void => {
    const element = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .find(
        candidate =>
          (candidate.componentInstance as GenericButton).ariaLabel() === label ||
          (candidate.nativeElement as HTMLElement).textContent?.trim() === label,
      );
    if (!element) {
      const menu = fixture.debugElement.query(By.directive(GenericDropdown))
        .componentInstance as GenericDropdown;
      menu.itemSelect.emit(menu.items().find(item => item.label === label)!);
      fixture.detectChanges();
      return;
    }
    (element.nativeElement as HTMLElement).dispatchEvent(new Event('click'));
    fixture.detectChanges();
  };

  const inputs = (): GenericInput[] =>
    fixture.debugElement
      .queryAll(By.directive(GenericInput))
      .map(element => element.componentInstance as GenericInput);

  const input = (label: string): GenericInput => inputs().find(item => item.label() === label)!;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [DraftQuestionCardComponent],
    });
  });

  it('MATCHING shows every pair and its type label', () => {
    render(
      material({
        type: 'MATCHING',
        pairs: [
          { left: 'Pila', right: 'LIFO' },
          { left: 'Cola', right: 'FIFO' },
        ],
      }),
    );

    expect(text()).toContain('Emparejamiento');
    const rows = [...host().querySelectorAll('.pair')];
    expect(rows.map(row => row.querySelector('.pair-left')?.textContent?.trim())).toEqual([
      'Pila',
      'Cola',
    ]);
    expect(rows.map(row => row.querySelector('.pair-right')?.textContent?.trim())).toEqual([
      'LIFO',
      'FIFO',
    ]);
    // The arrow is decoration: the relation between both sides is also said in words.
    expect(rows[0].querySelector('.visually-hidden')?.textContent).toContain('se empareja con');
  });

  it('ORDERING shows the items in the right order as an ordered list', () => {
    render(material({ type: 'ORDERING', orderedItems: ['Uno', 'Dos', 'Tres'] }));

    const items = Array.from(host().querySelectorAll('ol li')).map(li => li.textContent?.trim());
    expect(items).toEqual(['Uno', 'Dos', 'Tres']);
  });

  it('MISSING_WORD marks the correct option of each gap with text', () => {
    render(
      material({
        type: 'MISSING_WORD',
        text: 'Apilar y ___ son básicas.',
        gaps: [{ options: ['desapilar', 'encolar'], correctIndex: 0 }],
      }),
    );

    const passage = host().querySelector('.passage');
    expect(passage?.textContent).toContain('Apilar y');
    expect(passage?.textContent).toContain('son básicas.');
    expect(passage?.textContent).not.toContain('___');
    expect(passage?.querySelectorAll('.gap-mark')).toHaveLength(1);
    expect(passage?.querySelector('.gap-mark .visually-hidden')?.textContent).toContain(
      'Espacio 1',
    );
    expect(host().querySelector('.gap-title')?.textContent).toContain('Espacio 1');
    expect(host().querySelectorAll('li.correct')).toHaveLength(1);
    expect(host().querySelector('li.correct')?.textContent).toContain('desapilar');
    expect(host().querySelector('li.correct')?.textContent).toContain('Correcta');
  });

  it('NUMERIC says the value and that it is exact without a margin', () => {
    render(material({ type: 'NUMERIC', expectedValue: 2, tolerance: 0 }));

    const stat = host().querySelector('generic-stat');
    expect(stat?.textContent).toContain('Valor esperado');
    expect(stat?.textContent).toContain('2');
    expect(stat?.textContent).toContain('Valor exacto, sin margen');
  });

  it('CLOZE shows each blank with its type, its points and the total', () => {
    render(
      material({
        type: 'CLOZE',
        text: 'Se ___ cuando supera ___.',
        blanks: [
          { type: 'SHORT_ANSWER', points: 1, expectedAnswer: 'redimensiona' },
          { type: 'NUMERIC', points: 1.5, expectedValue: 0.75, tolerance: 0.05 },
        ],
      }),
    );

    expect(host().querySelectorAll('.passage .gap-mark')).toHaveLength(2);
    expect(host().querySelector('.passage')?.textContent).not.toContain('___');
    expect(text()).toContain('Respuesta corta · Puntos: 1');
    expect(text()).toContain('redimensiona');
    expect(text()).toContain('Numérica · Puntos: 1.5');
    expect(text()).toContain('Margen: ± 0.05');
    expect(text()).toContain('Total de puntos: 2.5');
  });

  it('numbers every gap of the text, even one the question has no fields for', () => {
    render(
      material({
        type: 'MISSING_WORD',
        text: 'Uno ___ dos ___ tres.',
        gaps: [{ options: ['a', 'b'], correctIndex: 0 }],
      }),
    );

    const marks = [...host().querySelectorAll('.passage .gap-mark')];
    expect(marks.map(mark => mark.querySelector('[aria-hidden]')?.textContent?.trim())).toEqual([
      '1',
      '2',
    ]);
  });

  it('a failed question without its fields still renders', () => {
    render(material({ type: 'CLOZE', generationFailed: true, failureReasons: ['sin números'] }));

    expect(text()).toContain('No se pudo generar esta pregunta');
    expect(text()).not.toContain('Total de puntos');
  });

  it('a failed numeric question does not show an empty value as if it were exact', () => {
    render(material({ type: 'NUMERIC', generationFailed: true, failureReasons: ['sin números'] }));

    expect(text()).not.toContain('Valor esperado');
    expect(text()).not.toContain('Valor exacto');
  });

  it('MATCHING edits, adds and removes pairs and sends them (E5)', () => {
    render(
      material({
        type: 'MATCHING',
        pairs: [
          { left: 'Pila', right: 'LIFO' },
          { left: 'Cola', right: 'FIFO' },
        ],
      }),
    );
    click('Editar');

    input('Par del elemento 2').value.set(' FIFO estricto ');
    fixture.detectChanges();
    click('Agregar par');
    expect(inputs().filter(item => item.label().startsWith('Elemento'))).toHaveLength(3);

    click('Guardar cambios');
    expect(actions).toEqual([]);
    expect(text()).toContain('Completá los dos lados de cada par.');

    click('Quitar el par 3');
    click('Guardar cambios');
    expect(actions).toEqual([
      {
        kind: 'edit',
        edit: {
          statement: '¿Qué política sigue una pila?',
          pairs: [
            { left: 'Pila', right: 'LIFO' },
            { left: 'Cola', right: 'FIFO estricto' },
          ],
        },
      },
    ]);
  });

  it('ORDERING moves an item and says where it went', () => {
    render(material({ type: 'ORDERING', orderedItems: ['Uno', 'Dos', 'Tres'] }));
    click('Editar');

    click('Bajar el elemento de la posición 1');

    expect(input('Posición 1').value()).toBe('Dos');
    expect(input('Posición 2').value()).toBe('Uno');
    expect(host().querySelector('[role="status"].tpi-sr-only')?.textContent).toContain(
      'Elemento movido a la posición 2.',
    );

    click('Guardar cambios');
    expect(actions).toEqual([
      {
        kind: 'edit',
        edit: { statement: '¿Qué política sigue una pila?', orderedItems: ['Dos', 'Uno', 'Tres'] },
      },
    ]);
  });

  it('NUMERIC keeps what is typed and sends the number read with a comma', () => {
    render(material({ type: 'NUMERIC', expectedValue: 2, tolerance: 0 }));
    click('Editar');

    input('Valor esperado').value.set('0,');
    fixture.detectChanges();
    expect(input('Valor esperado').value()).toBe('0,');

    input('Valor esperado').value.set('0,75');
    fixture.detectChanges();
    click('Guardar cambios');

    expect(actions).toEqual([
      {
        kind: 'edit',
        edit: { statement: '¿Qué política sigue una pila?', expectedValue: 0.75, tolerance: 0 },
      },
    ]);
  });

  it('CLOZE changes the type of a blank, keeps its points and sends every blank', () => {
    render(
      material({
        type: 'CLOZE',
        text: 'Se ___ cuando supera ___.',
        blanks: [
          { type: 'SHORT_ANSWER', points: 1, expectedAnswer: 'redimensiona' },
          { type: 'SHORT_ANSWER', points: 2, expectedAnswer: 'tres' },
        ],
      }),
    );
    click('Editar');

    const type = fixture.debugElement
      .queryAll(By.directive(GenericSelect))
      .map(element => element.componentInstance as GenericSelect)
      .find(select => select.label() === 'Tipo del espacio 2')!;
    type.value.set('NUMERIC');
    fixture.detectChanges();

    expect(input('Puntos del espacio 2').value()).toBe('2');
    input('Valor esperado del espacio 2').value.set('0.75');
    fixture.detectChanges();
    expect(text()).toContain('Total de puntos: 3');
    click('Guardar cambios');

    expect(actions).toEqual([
      {
        kind: 'edit',
        edit: {
          statement: '¿Qué política sigue una pila?',
          text: 'Se ___ cuando supera ___.',
          blanks: [
            { type: 'SHORT_ANSWER', points: 1, expectedAnswer: 'redimensiona' },
            { type: 'NUMERIC', points: 2, expectedValue: 0.75, tolerance: 0 },
          ],
        },
      },
    ]);
  });

  it('CLOZE adds a blank when the text gets one more ___', () => {
    render(
      material({
        type: 'CLOZE',
        text: 'Se ___ cuando supera ___.',
        blanks: [
          { type: 'SHORT_ANSWER', points: 1, expectedAnswer: 'redimensiona' },
          { type: 'SHORT_ANSWER', points: 1, expectedAnswer: 'tres' },
        ],
      }),
    );
    click('Editar');

    const textArea = fixture.debugElement
      .queryAll(By.directive(GenericTextarea))
      .map(element => element.componentInstance as GenericTextarea)
      .find(area => area.label() === 'Texto con espacios')!;
    textArea.value.set('Se ___ cuando supera ___ y usa ___.');
    fixture.detectChanges();

    expect(inputs().filter(item => item.label().startsWith('Puntos del espacio'))).toHaveLength(3);
  });
});
