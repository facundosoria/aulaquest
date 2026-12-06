import { HttpErrorResponse } from '@angular/common/http';
import { DebugElement, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import {
  ActivatedRoute,
  convertToParamMap,
  ParamMap,
  provideRouter,
  Router,
} from '@angular/router';

import { BehaviorSubject, of, Subject, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, MockInstance, vi } from 'vitest';

import { GenericButton } from '@2026-p4-fe/ui';

import {
  TheoryItem,
  TheoryItemImpact,
  TheoryItemRequest,
} from '../../data-access/theory-bank.models';
import { TheoryBankService } from '../../data-access/theory-bank.service';
import { ItemCategory } from '../../data-access/item-category.models';
import { ItemCategoryService } from '../../data-access/item-category.service';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { I18nPort } from '../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../core/services/toast.service';
import { provideOpenAnswerRubricStub } from '../../ui/open-answer-criterion/open-answer-criterion.testing';
import { TheoryItemFormComponent } from '../../ui/theory-item-form/theory-item-form.component';

import { LAST_TYPE_KEY, QuestionEditorPageComponent } from './question-editor-page.component';

describe('QuestionEditorPageComponent', () => {
  const getItem = vi.fn();
  const createItem = vi.fn();
  const updateItem = vi.fn();
  const deleteItem = vi.fn();
  const previewImpact = vi.fn();
  const reload = vi.fn();
  const serviceStub = { getItem, createItem, updateItem, deleteItem, reload, previewImpact };

  /** HU110: the professor's categories and the call that saves those of a question. */
  const CATEGORIES: ItemCategory[] = [
    { id: 7, name: 'Angular moderno – signals', itemCount: 0, parentId: null },
    { id: 8, name: 'Angular moderno – subjects', itemCount: 0, parentId: null },
  ];
  const assign = vi.fn();
  const reloadCategories = vi.fn();
  const categoryStub = {
    categories: { value: (): ItemCategory[] => CATEGORIES, hasValue: (): boolean => true },
    assign,
    useCourse: vi.fn(),
    reload: reloadCategories,
  };

  /** What a save confirms: the editor says it in a toast and goes back to the bank. */
  const toastSuccess = vi.fn();
  const toastError = vi.fn();
  const toastStub = { success: toastSuccess, error: toastError };

  /** The course the facade says is in context; each test sets it with `withCohort`. */
  const cohortContext = signal<{ id: string; aiEnabled?: boolean } | null>(null);
  /** Whether the course guards are still reading the course. */
  const cohortLoading = signal(false);

  let fixture: ComponentFixture<QuestionEditorPageComponent>;
  let navigateSpy: MockInstance<Router['navigate']>;

  const EXISTING_ITEM: TheoryItem = {
    itemId: 7,
    itemVersionId: 70,
    versionNumber: 1,
    statement: 'What does HTTP stand for?',
    type: 'MULTIPLE_CHOICE',
    payload: { options: ['HyperText Transfer Protocol', 'High Transfer Protocol'] },
    criterion: { correctIndex: 0 },
    authorId: 'prof-1',
    totalVersions: 1,
    createdAt: '2026-09-01T10:00:00Z',
  };

  /** HU51: what the backend answers for an edit that changes no grade. */
  const ERRATUM: TheoryItemImpact = {
    editClassification: 'ERRATUM',
    estimatedSubmissions: 0,
    requeuedAnswers: 0,
    affectedContents: [],
  };

  /** HU51: a key change answered by twenty students, in two contents of different courses (CI-72). */
  const RECALCULATION: TheoryItemImpact = {
    editClassification: 'RECALCULATION',
    estimatedSubmissions: 20,
    requeuedAnswers: 0,
    affectedContents: [
      { contentId: 'c-1', courseCohortId: '786b5411-3abe-42a7-a49d-f42f64d6d001', submissions: 12 },
      { contentId: 'c-2', courseCohortId: null, submissions: 8 },
    ],
  };

  /** Builds a backend 400 whose message follows the `field: i18n.key` convention. */
  const badRequest = (message: string): HttpErrorResponse =>
    new HttpErrorResponse({ status: 400, error: { status: 400, message } });

  const render = (itemId?: string, from?: string): QuestionEditorPageComponent => {
    fixture = TestBed.createComponent(QuestionEditorPageComponent);
    if (itemId) {
      fixture.componentRef.setInput('itemId', itemId);
    }
    if (from) {
      fixture.componentRef.setInput('from', from);
    }
    fixture.detectChanges();
    return fixture.componentInstance;
  };

  /** The form of the type being written: the page keeps one per type visited (HU122). */
  const form = (): TheoryItemFormComponent =>
    fixture.debugElement
      .queryAll(By.directive(TheoryItemFormComponent))
      .map(debug => debug.componentInstance as TheoryItemFormComponent)
      .find(candidate => candidate.type() === fixture.componentInstance.selectedType())!;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  /** Visible text of the page with template line breaks collapsed. */
  const pageText = (): string => host().textContent?.replace(/\s+/g, ' ') ?? '';

  const query = <T extends Element>(selector: string, scope: ParentNode = host()): T => {
    // One form per type visited is kept, the preselected one first and maybe out of sight: look
    // in the one being written before the rest of the page.
    const inView = scope === host() ? host().querySelector('.editor-slot:not([hidden])') : null;
    const element = inView?.querySelector<T>(selector) ?? scope.querySelector<T>(selector);
    if (!element) {
      throw new Error(`Element not found: ${selector}`);
    }
    return element;
  };

  /** The title of the workspace: the question, then the type once there is one. */
  const workspaceTitle = (): string | undefined =>
    query('app-question-workspace .workspace-title').textContent?.replace(/s+/g, ' ').trim();

  const typeInto = (element: HTMLInputElement | HTMLTextAreaElement, value: string): void => {
    element.value = value;
    element.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };

  const typeByPlaceholder = (placeholder: string, value: string): void =>
    typeInto(query<HTMLInputElement>(`input[placeholder="${placeholder}"]`), value);

  /** Two written options, so a new multiple choice gets past the check of empty options (H-01). */
  const writeTwoOptions = (): void => {
    typeByPlaceholder('Texto de la opción 1', 'A');
    typeByPlaceholder('Texto de la opción 2', 'B');
  };

  /** Picks a type in the sidebar: every type is listed, so no page has to be turned. */
  const chooseType = (type: string): void => {
    const label = TestBed.inject(I18nPort).t(`myQuiz.types.${type}`);
    const target = Array.from(
      host().querySelectorAll<HTMLButtonElement>('app-question-type-picker [role="radio"]'),
    ).find(candidate => candidate.getAttribute('aria-label') === label);
    if (!target) {
      throw new Error(`Type not offered by the panel: ${type}`);
    }
    target.click();
    fixture.detectChanges();
  };

  const buttonsWithText = (text: string, scope: ParentNode = host()): HTMLButtonElement[] =>
    Array.from(scope.querySelectorAll<HTMLButtonElement>('button')).filter(button =>
      button.textContent?.includes(text),
    );

  const clickButton = (text: string, scope: ParentNode = host()): void => {
    const [button] = buttonsWithText(text, scope);
    if (!button) {
      throw new Error(`Button not found: ${text}`);
    }
    button.click();
    fixture.detectChanges();
  };

  /** Marks option n (1-based) as correct. Its mark is an icon, so it is found by its label. */
  const markCorrect = (n: number): void => {
    query<HTMLButtonElement>(`button[aria-label="Opción ${n} correcta"]`).click();
    fixture.detectChanges();
  };

  /** Row n (1-based) of a short answer: the rows past the first share one placeholder. */
  const shortAnswerRow = (n: number): HTMLInputElement =>
    query<HTMLInputElement>(`ol.row-list > li.row:nth-child(${n}) input`);

  /** The save button of the panel: the last one of its footer. */
  const saveButton = (): HTMLButtonElement => {
    const buttons = host().querySelectorAll<HTMLButtonElement>('.editor-foot button');
    return buttons[buttons.length - 1];
  };

  const submitForm = (): void => {
    saveButton().click();
    fixture.detectChanges();
  };

  /** The params of the course route above the editor, as the course shell mounts it. */
  let courseParams: BehaviorSubject<ParamMap>;

  const sentRequest = (spy: typeof createItem): TheoryItemRequest => {
    const lastCall = spy.mock.calls.at(-1);
    // createItem(request, cohortId) and updateItem(itemId, request): the request is the object.
    return lastCall?.find(arg => typeof arg === 'object') as TheoryItemRequest;
  };

  beforeEach(() => {
    getItem.mockReset().mockReturnValue(of(EXISTING_ITEM));
    createItem.mockReset().mockReturnValue(of({ ...EXISTING_ITEM, itemId: 99 }));
    updateItem.mockReset();
    deleteItem.mockReset().mockReturnValue(of(undefined));
    previewImpact.mockReset().mockReturnValue(of(ERRATUM));
    reload.mockReset();
    assign
      .mockReset()
      .mockImplementation((_itemId: number, ids: number[]) =>
        of(CATEGORIES.filter(category => ids.includes(category.id))),
      );
    reloadCategories.mockReset();
    toastSuccess.mockReset();
    toastError.mockReset();
    localStorage.clear();
    courseParams = new BehaviorSubject(convertToParamMap({ cohortId: 'course-1' }));
    cohortContext.set(null);
    cohortLoading.set(false);

    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        ...provideOpenAnswerRubricStub(),
        {
          provide: CohortContextFacade,
          useValue: { cohort: cohortContext, isLoading: cohortLoading, error: (): null => null },
        },
        { provide: TheoryBankService, useValue: serviceStub },
        { provide: ItemCategoryService, useValue: categoryStub },
        { provide: ToastService, useValue: toastStub },
        // HU111: the editor is mounted inside a course, under /courses/:cohortId/question-bank.
        { provide: ActivatedRoute, useValue: { pathFromRoot: [{ paramMap: courseParams }] } },
      ],
    });
    navigateSpy = vi
      .spyOn(TestBed.inject(Router), 'navigate')
      .mockImplementation(() => Promise.resolve(true));
  });

  describe('one editor per question type (CA1)', () => {
    it('creates a multiple-choice question with its options and the marked correct option', () => {
      render();
      chooseType('MULTIPLE_CHOICE');
      typeInto(query('generic-textarea textarea'), '  Which one is a JVM language?  ');
      clickButton('+ Agregar opción');
      typeByPlaceholder('Texto de la opción 1', 'Python');
      typeByPlaceholder('Texto de la opción 2', 'Go');
      typeByPlaceholder('Texto de la opción 3', 'Kotlin');
      markCorrect(3);

      submitForm();

      expect(createItem).toHaveBeenCalledTimes(1);
      expect(sentRequest(createItem)).toEqual({
        statement: 'Which one is a JVM language?',
        type: 'MULTIPLE_CHOICE',
        payload: { options: ['Python', 'Go', 'Kotlin'] },
        criterion: { correctIndex: 2 },
      });
    });

    it('keeps the correct index inside the options when the last option is removed', () => {
      render();
      chooseType('MULTIPLE_CHOICE');
      clickButton('+ Agregar opción');
      markCorrect(3);
      expect(form().mcCorrectIndex()).toBe(2);

      const deleteButton = query<HTMLButtonElement>(
        '.options-list .option-row:nth-child(3) button[aria-label="Eliminar la opción 3"]',
      );
      // An icon button now: the trash icon stands for "Eliminar", whose label is the aria-label.
      expect(deleteButton.querySelector('generic-icon')).not.toBeNull();
      deleteButton.click();
      fixture.detectChanges();

      expect(form().mcOptions().length).toBe(2);
      expect(form().mcCorrectIndex()).toBe(1);
    });

    it('creates a true/false question with the chosen answer as its key', () => {
      render();
      chooseType('TRUE_FALSE');
      typeInto(query('generic-textarea textarea'), 'TCP is connection-oriented');
      query<HTMLInputElement>('.tf-choices input[value="false"]').click();
      fixture.detectChanges();

      submitForm();

      expect(sentRequest(createItem)).toEqual({
        statement: 'TCP is connection-oriented',
        type: 'TRUE_FALSE',
        payload: {},
        criterion: { correctValue: false },
      });
    });

    it('creates a matching question with both columns and the assigned pairs', () => {
      render();
      chooseType('MATCHING');
      typeInto(query('generic-textarea textarea'), 'Match each protocol with its port');
      typeByPlaceholder('Concepto 1', 'HTTP');
      typeByPlaceholder('Respuesta 1', '80');
      typeByPlaceholder('Concepto 2', 'SSH');
      typeByPlaceholder('Respuesta 2', '22');

      submitForm();

      const request = sentRequest(createItem);
      const payload = request.payload as { left: string[]; right: string[] };
      expect(request.statement).toBe('Match each protocol with its port');
      expect(request.type).toBe('MATCHING');
      expect(request.criterion).toEqual({
        pairs: [
          { left: 'HTTP', right: '80' },
          { left: 'SSH', right: '22' },
        ],
      });
      expect(payload.left).toEqual(['HTTP', 'SSH']);
      // The answers go out shuffled, so the check is on which answers are sent, not their order.
      expect([...payload.right].sort()).toEqual(['22', '80']);
    });

    it('keeps a pair in sync when its left element is renamed', () => {
      render();
      chooseType('MATCHING');
      typeByPlaceholder('Concepto 1', 'HTTP');
      typeByPlaceholder('Respuesta 1', '80');

      typeByPlaceholder('Concepto 1', 'HTTPS');

      // A new matching question starts with two empty pairs, so the second one is listed too.
      expect(form().matchingPairs()).toEqual([
        { left: 'HTTPS', right: '80' },
        { left: '', right: '' },
      ]);
    });

    it('creates an ordering question with four elements in their correct order', () => {
      render();
      chooseType('ORDERING');
      typeInto(query('generic-textarea textarea'), 'Order the TCP handshake steps');
      clickButton('+ Agregar elemento');
      clickButton('+ Agregar elemento');
      typeByPlaceholder('Elemento 1', 'SYN');
      typeByPlaceholder('Elemento 2', 'SYN-ACK');
      typeByPlaceholder('Elemento 3', 'ACK');
      typeByPlaceholder('Elemento 4', 'Data');

      submitForm();

      const order = ['SYN', 'SYN-ACK', 'ACK', 'Data'];
      expect(sentRequest(createItem)).toEqual({
        statement: 'Order the TCP handshake steps',
        type: 'ORDERING',
        payload: { items: order },
        criterion: { order },
      });
    });

    it('reorders the ordering list with the move up and move down buttons', () => {
      render();
      chooseType('ORDERING');
      clickButton('+ Agregar elemento');
      typeByPlaceholder('Elemento 1', 'A');
      typeByPlaceholder('Elemento 2', 'B');
      typeByPlaceholder('Elemento 3', 'C');

      const upButtons = (): HTMLButtonElement[] =>
        Array.from(
          host().querySelectorAll<HTMLButtonElement>('button[aria-label^="Subir el elemento"]'),
        );
      const downButtons = (): HTMLButtonElement[] =>
        Array.from(
          host().querySelectorAll<HTMLButtonElement>('button[aria-label^="Bajar el elemento"]'),
        );

      expect(upButtons()[0].disabled).toBe(true);
      expect(downButtons()[2].disabled).toBe(true);

      upButtons()[2].click();
      fixture.detectChanges();
      expect(form().orderingItems()).toEqual(['A', 'C', 'B']);

      downButtons()[0].click();
      fixture.detectChanges();
      expect(form().orderingItems()).toEqual(['C', 'A', 'B']);
    });

    it('stays in the editor once the question is created, and "Listo" goes back with created param', () => {
      render();
      chooseType('MULTIPLE_CHOICE');
      typeInto(query('generic-textarea textarea'), 'Any statement');
      writeTwoOptions();

      submitForm();

      expect(createItem).toHaveBeenCalledWith(expect.anything(), 'course-1');
      expect(toastSuccess).toHaveBeenCalledWith('Pregunta creada');
      expect(navigateSpy).not.toHaveBeenCalled();

      clickButton('Listo');

      expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'course-1', 'question-bank'], {
        queryParams: { created: 99 },
      });
    });

    it('has a single save button, labelled "Guardar y crear otra", and no "Crear pregunta"', () => {
      render();
      chooseType('MULTIPLE_CHOICE');
      expect(buttonsWithText('Crear y cargar otra')).toHaveLength(0);
      expect(buttonsWithText('Crear pregunta')).toHaveLength(0);
      expect(buttonsWithText('Guardar y crear otra')).toHaveLength(1);
    });

    it('does not offer "Crear y cargar otra" when editing a question', () => {
      render('7');

      expect(buttonsWithText('Crear y cargar otra')).toHaveLength(0);
    });

    it('starts a new question as a copy of another one, which is not an unsaved change', () => {
      getItem.mockReturnValue(
        of({ ...EXISTING_ITEM, categories: [{ id: 8, name: CATEGORIES[1].name }] }),
      );
      const page = render(undefined, '7');

      expect(getItem).toHaveBeenCalledWith(7);
      expect(form().statement()).toBe('What does HTTP stand for?');
      expect(page.selectedCategoryIds()).toEqual([8]);
      expect(query('app-question-workspace .workspace-subtitle').textContent).toContain(
        'Copia de una pregunta existente',
      );
      expect(pageText()).not.toContain('#7');
      expect(page.hasUnsavedChanges()).toBe(false);

      submitForm();

      expect(createItem).toHaveBeenCalledWith(
        expect.objectContaining({ statement: 'What does HTTP stand for?', categoryIds: [8] }),
        'course-1',
      );
      expect(updateItem).not.toHaveBeenCalled();
    });

    it('starts from scratch, and says so in a toast, when the question to copy cannot be loaded', () => {
      getItem.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
      const page = render(undefined, '7');

      // The panel opens blank, so the message is not in a callout it would hide.
      expect(toastError).toHaveBeenCalledWith(
        'No pudimos cargar la pregunta a duplicar. Podés cargarla desde cero.',
      );
      expect(page.workspaceOpen()).toBe(true);
      expect(page.selectedType()).toBe('MULTIPLE_CHOICE');
      expect(form().statement()).toBe('');
    });

    it('HU111 - outside a course it creates nothing, since a question belongs to a course', () => {
      courseParams.next(convertToParamMap({}));
      render();
      chooseType('MULTIPLE_CHOICE');
      typeInto(query('generic-textarea textarea'), 'Any statement');

      submitForm();

      expect(createItem).not.toHaveBeenCalled();
    });
  });

  describe('save and create another', () => {
    const footButtons = (): string[] =>
      Array.from(host().querySelectorAll<HTMLButtonElement>('.editor-foot button')).map(button =>
        (button.textContent ?? '').trim(),
      );

    /** A true/false question needs only its statement. */
    const writeClaim = (text = 'A claim'): void => {
      chooseType('TRUE_FALSE');
      typeInto(query('generic-textarea textarea'), text);
    };

    it('is the only save when creating, and it is the primary button', () => {
      render();

      expect(footButtons()).toEqual(['Cancelar', 'Guardar y crear otra']);
      expect(saveButton().classList.contains('tpi-btn-primary')).toBe(true);
    });

    it('exits with "Cancelar" before any save and with "Listo" after one', () => {
      render();
      expect(footButtons()[0]).toBe('Cancelar');
      writeClaim();

      clickButton('Guardar y crear otra');

      expect(footButtons()).toEqual(['Listo', 'Guardar y crear otra']);
    });

    it('goes back to the bank with the id of the last question created', () => {
      render();
      writeClaim();
      clickButton('Guardar y crear otra');
      createItem.mockReturnValue(of({ ...EXISTING_ITEM, itemId: 100 }));
      writeClaim('Another claim');
      clickButton('Guardar y crear otra');

      clickButton('Listo');

      expect(navigateSpy).toHaveBeenLastCalledWith(['/courses', 'course-1', 'question-bank'], {
        queryParams: { created: 100 },
      });
    });

    it('marks the last question created when the panel is closed (X, Esc) after a save', () => {
      const page = render();
      writeClaim();
      clickButton('Guardar y crear otra');

      page.close();

      expect(navigateSpy).toHaveBeenLastCalledWith(['/courses', 'course-1', 'question-bank'], {
        queryParams: { created: 99 },
      });
    });

    it('lets "Listo" leave without asking on a pristine form, and asks when it has edits', () => {
      const page = render();
      writeClaim();
      clickButton('Guardar y crear otra');

      expect(page.canLeave('/courses/course-1/question-bank')).toBe(true);

      form().statement.set('Half written');
      fixture.detectChanges();

      expect(page.canLeave('/courses/course-1/question-bank')).toBe(false);
      expect(page.pendingNavigation()).not.toBeNull();
    });

    it('keeps "Cancelar" going back to the bank without created param', () => {
      render();

      clickButton('Cancelar', query('.editor-foot'));

      expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'course-1', 'question-bank']);
    });

    it('is not offered when editing a question, which keeps its own buttons', () => {
      render('7');

      expect(footButtons().some(label => label.includes('crear otra'))).toBe(false);
      expect(footButtons().some(label => label.includes('Listo'))).toBe(false);
      expect(buttonsWithText('Guardar cambios')).toHaveLength(1);
      expect(buttonsWithText('Cancelar', query('.editor-foot'))).toHaveLength(1);
    });

    it('saves, says so, and stays on the page without going back to the bank', () => {
      render();
      writeClaim();

      clickButton('Guardar y crear otra');

      expect(createItem).toHaveBeenCalledTimes(1);
      expect(toastSuccess).toHaveBeenCalledWith('Pregunta creada');
      expect(navigateSpy).not.toHaveBeenCalled();
    });

    it('keeps the type and the categories and starts the rest blank', () => {
      const page = render();
      writeClaim();
      page.selectedCategoryIds.set([8]);
      fixture.detectChanges();

      clickButton('Guardar y crear otra');

      expect(page.selectedType()).toBe('TRUE_FALSE');
      expect(page.selectedCategoryIds()).toEqual([8]);
      expect(form().type()).toBe('TRUE_FALSE');
      expect(form().statement()).toBe('');
      expect(createItem).toHaveBeenCalledWith(
        expect.objectContaining({ statement: 'A claim', categoryIds: [8] }),
        'course-1',
      );
    });

    it('R3-7: clears discarded drafts of other types on "Guardar y crear otra" so "Listo" leaves without confirmation', () => {
      const page = render();
      form().statement.set('Left in multiple choice');
      writeClaim();

      clickButton('Guardar y crear otra');
      fixture.detectChanges();

      expect(page.visitedTypes()).toEqual(['TRUE_FALSE']);
      expect(form().statement()).toBe('');
      expect(page.hasUnsavedChanges()).toBe(false);
      expect(page.canLeave('/courses/course-1/question-bank')).toBe(true);
      expect(page.pendingNavigation()).toBeNull();

      page.done();

      expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'course-1', 'question-bank'], {
        queryParams: { created: 99 },
      });

      chooseType('MULTIPLE_CHOICE');
      expect(form().statement()).toBe('');
    });

    it('does not ask about unsaved changes right after saving, but does once the next one is edited', () => {
      const page = render();
      writeClaim();
      page.selectedCategoryIds.set([7]);
      fixture.detectChanges();

      clickButton('Guardar y crear otra');
      fixture.detectChanges();

      expect(page.hasUnsavedChanges()).toBe(false);
      expect(page.canLeave('/elsewhere')).toBe(true);

      form().statement.set('The next one');
      fixture.detectChanges();
      expect(page.hasUnsavedChanges()).toBe(true);
    });

    it('moves the focus to the first field of the fresh form', async () => {
      render();
      writeClaim();
      query<HTMLTextAreaElement>('generic-textarea textarea').focus();

      clickButton('Guardar y crear otra');
      await fixture.whenStable();

      const textarea = query<HTMLTextAreaElement>('generic-textarea textarea');
      expect(textarea.value).toBe('');
      expect(document.activeElement).toBe(textarea);
    });

    it('starts the next one blank even when this one was a copy', () => {
      const page = render(undefined, '7');
      expect(page.sourceItem()).not.toBeNull();

      clickButton('Guardar y crear otra');

      expect(page.sourceItem()).toBeNull();
      expect(form().statement()).toBe('');
    });

    it('keeps the form as it was, with the problem, when the save fails', () => {
      createItem.mockReturnValue(throwError(() => badRequest('statement: required')));
      const page = render();
      writeClaim();

      clickButton('Guardar y crear otra');

      expect(form().statement()).toBe('A claim');
      expect(page.generalError()).not.toBeNull();
      expect(toastSuccess).not.toHaveBeenCalled();
    });

    it('remembers the type for the next new question', () => {
      render();
      writeClaim();

      clickButton('Guardar y crear otra');

      expect(localStorage.getItem(LAST_TYPE_KEY)).toBe('TRUE_FALSE');
    });

    it('ignores "Listo" and every close path while a save is running', () => {
      const page = render();
      writeClaim();
      clickButton('Guardar y crear otra');
      createItem.mockReturnValue(new Subject<TheoryItem>());
      writeClaim('Another claim');
      clickButton('Guardar y crear otra');
      navigateSpy.mockClear();

      const done = buttonsWithText('Listo', query('.editor-foot'))[0];
      expect(page.isSaving()).toBe(true);
      expect(done.disabled).toBe(true);

      page.done();
      page.close();

      expect(navigateSpy).not.toHaveBeenCalled();
    });

    it('submits with the footer button through the same save-and-another path', () => {
      render();
      writeClaim();

      submitForm();

      expect(createItem).toHaveBeenCalledTimes(1);
      expect(navigateSpy).not.toHaveBeenCalled();
      expect(form().statement()).toBe('');
    });
  });

  describe('Ctrl/Cmd + Enter saves', () => {
    const press = (init: KeyboardEventInit): KeyboardEvent => {
      const event = new KeyboardEvent('keydown', {
        key: 'Enter',
        bubbles: true,
        cancelable: true,
        ...init,
      });
      document.dispatchEvent(event);
      fixture.detectChanges();
      return event;
    };

    const claim = (): void => {
      chooseType('TRUE_FALSE');
      typeInto(query('generic-textarea textarea'), 'A claim');
    };

    it('saves with Ctrl + Enter, as "Guardar y crear otra" does', () => {
      render();
      claim();

      const event = press({ ctrlKey: true });

      expect(createItem).toHaveBeenCalledTimes(1);
      expect(event.defaultPrevented).toBe(true);
      expect(navigateSpy).not.toHaveBeenCalled();
    });

    it('saves with Cmd + Enter', () => {
      render();
      claim();

      press({ metaKey: true });

      expect(createItem).toHaveBeenCalledTimes(1);
    });

    it('ignores Enter alone and other keys with Ctrl', () => {
      render();
      claim();

      press({});
      press({ ctrlKey: true, key: 's' });

      expect(createItem).not.toHaveBeenCalled();
    });

    it('ignores a key press another handler already took', () => {
      render();
      claim();
      const early = (e: Event): void => e.preventDefault();
      document.addEventListener('keydown', early, { capture: true });

      press({ ctrlKey: true });

      document.removeEventListener('keydown', early, { capture: true });
      expect(createItem).not.toHaveBeenCalled();
    });

    it('ignores a key press that confirms an IME composition', () => {
      render();
      claim();

      press({ ctrlKey: true, isComposing: true });

      expect(createItem).not.toHaveBeenCalled();
    });

    it('ignores Enter pressed inside an open menu or listbox', () => {
      render();
      claim();
      const menu = document.createElement('div');
      menu.setAttribute('role', 'menu');
      const item = document.createElement('button');
      menu.appendChild(item);
      document.body.appendChild(menu);

      item.dispatchEvent(
        new KeyboardEvent('keydown', {
          key: 'Enter',
          ctrlKey: true,
          bubbles: true,
          cancelable: true,
        }),
      );
      menu.remove();

      expect(createItem).not.toHaveBeenCalled();
    });

    it('does not save twice while a save is running', () => {
      createItem.mockReturnValue(new Subject<TheoryItem>());
      render();
      claim();

      press({ ctrlKey: true });
      press({ ctrlKey: true });

      expect(createItem).toHaveBeenCalledTimes(1);
    });

    it('does nothing while a dialog is open over the panel', () => {
      const page = render('7');
      form().statement.set('Edited');
      page.isDeleteModalOpen.set(true);
      fixture.detectChanges();

      press({ ctrlKey: true });

      expect(previewImpact).not.toHaveBeenCalled();
      expect(updateItem).not.toHaveBeenCalled();
    });

    it('names the shortcut for the save button', () => {
      const page = render();

      expect(saveButton().getAttribute('aria-describedby')).toBeTruthy();
      expect(page.shortcutKeys).toMatch(/Enter$/);
    });
  });

  describe('the panel of types (HU122)', () => {
    const rows = (): HTMLButtonElement[] =>
      Array.from(
        host().querySelectorAll<HTMLButtonElement>('app-question-type-picker [role="radio"]'),
      );

    for (const [mode, itemId] of [
      ['new', undefined],
      ['edit', '7'],
    ] as const) {
      it(`scrolls only the form fields and keeps the actions in the footer (${mode})`, () => {
        render(itemId);
        if (!itemId) chooseType('MULTIPLE_CHOICE');
        const card = query<HTMLElement>('app-question-workspace .editor-card');
        const foot = query<HTMLElement>('.editor-foot', card);

        expect(query('.editor-body', card).querySelector('app-theory-item-form')).not.toBeNull();
        expect(foot.querySelector('app-theory-item-form')).toBeNull();
        // On the left the cancel and, when editing, the retirement; on the right the save, which
        // creating a question names "save and create another" (it is the only way to create).
        expect(foot.querySelectorAll('button')).toHaveLength(mode === 'edit' ? 3 : 2);
      });

      it(`puts the statement full width above the answer, with no type select (${mode})`, () => {
        render(itemId);
        if (!itemId) chooseType('MULTIPLE_CHOICE');
        const itemForm = query<HTMLElement>('app-theory-item-form');
        const lead = query<HTMLElement>('.item-form-lead', itemForm);
        const answer = query<HTMLElement>('.item-form-answer', itemForm);

        expect(itemForm.classList.contains('columns')).toBe(false);
        expect(lead.querySelector('generic-select')).toBeNull();
        expect(lead.querySelector('generic-textarea')).not.toBeNull();
        expect(answer.querySelector('.options-list')).not.toBeNull();
        expect(
          lead.compareDocumentPosition(answer) & Node.DOCUMENT_POSITION_FOLLOWING,
        ).toBeTruthy();
      });
    }

    it('starts a new question as multiple choice, with its form in sight, and the panel still offers every type', () => {
      const page = render();

      expect(page.selectedType()).toBe('MULTIPLE_CHOICE');
      expect(form().type()).toBe('MULTIPLE_CHOICE');
      expect(page.typeChoices()).toHaveLength(12);
      // Every type is listed, with no pages; the preselected one is checked.
      expect(rows()).toHaveLength(12);
      expect(rows().filter(row => row.getAttribute('aria-checked') === 'true')).toHaveLength(1);
    });

    it('starts a new question as the last type the professor created', () => {
      localStorage.setItem(LAST_TYPE_KEY, 'TRUE_FALSE');

      const page = render();

      expect(page.selectedType()).toBe('TRUE_FALSE');
      expect(form().type()).toBe('TRUE_FALSE');
    });

    it('falls back to multiple choice when the remembered type is not one it can write', () => {
      localStorage.setItem(LAST_TYPE_KEY, 'NOT_A_TYPE');

      expect(render().selectedType()).toBe('MULTIPLE_CHOICE');
    });

    it('remembers the type of a question once it is created, not when it is only picked', () => {
      render();
      chooseType('TRUE_FALSE');
      expect(localStorage.getItem(LAST_TYPE_KEY)).toBeNull();
      typeInto(query('generic-textarea textarea'), 'A claim');

      submitForm();

      expect(localStorage.getItem(LAST_TYPE_KEY)).toBe('TRUE_FALSE');
    });

    it('keeps the type of an existing question whatever was remembered', () => {
      localStorage.setItem(LAST_TYPE_KEY, 'TRUE_FALSE');

      expect(render('7').selectedType()).toBe('MULTIPLE_CHOICE');
    });

    it('keeps the type of the question a new one is copied from', () => {
      localStorage.setItem(LAST_TYPE_KEY, 'TRUE_FALSE');

      const page = render(undefined, '7');

      expect(page.selectedType()).toBe('MULTIPLE_CHOICE');
      expect(form().statement()).toBe('What does HTTP stand for?');
    });

    it('shows the form of the picked type and marks it in the panel', () => {
      const page = render();
      chooseType('TRUE_FALSE');

      expect(page.selectedType()).toBe('TRUE_FALSE');
      expect(
        query('app-question-type-picker [aria-checked="true"]').getAttribute('aria-label'),
      ).toBe('Verdadero o falso');
      expect(form().type()).toBe('TRUE_FALSE');
    });

    it('reaches the types of the second page', () => {
      const page = render();
      chooseType('CLOZE');

      expect(page.selectedType()).toBe('CLOZE');
      expect(form().type()).toBe('CLOZE');
    });

    it('keeps what was written in a type when the professor goes to another and comes back', () => {
      render();
      chooseType('MULTIPLE_CHOICE');
      form().statement.set('Written in multiple choice');
      fixture.detectChanges();

      chooseType('TRUE_FALSE');
      expect(form().statement()).toBe('');
      chooseType('MULTIPLE_CHOICE');

      expect(form().statement()).toBe('Written in multiple choice');
    });

    it('hides the wrapper of the type left out of sight, and shows the one being written (HU122)', () => {
      render();
      chooseType('MULTIPLE_CHOICE');
      chooseType('TRUE_FALSE');

      // Each form sits in its own wrapper: the [hidden] lives there, not on the form (its
      // :host display rules would win over the attribute).
      const wrapperOf = (type: string): HTMLElement => {
        const form = fixture.debugElement
          .queryAll(By.directive(TheoryItemFormComponent))
          .find(debug => (debug.componentInstance as TheoryItemFormComponent).type() === type)!;
        return (form.nativeElement as HTMLElement).parentElement!;
      };

      expect(wrapperOf('MULTIPLE_CHOICE').hasAttribute('hidden')).toBe(true);
      expect(wrapperOf('TRUE_FALSE').hasAttribute('hidden')).toBe(false);
    });

    it('sends only the type being written, not the ones the professor left', () => {
      render();
      chooseType('MULTIPLE_CHOICE');
      form().statement.set('Left behind');
      chooseType('TRUE_FALSE');
      form().statement.set('The one that stays');
      fixture.detectChanges();

      submitForm();

      expect(createItem).toHaveBeenCalledTimes(1);
      expect(sentRequest(createItem)).toEqual(
        expect.objectContaining({ statement: 'The one that stays', type: 'TRUE_FALSE' }),
      );
    });

    it('checks only the active form for unsaved changes when another visited type holds a draft', () => {
      const page = render();
      chooseType('MULTIPLE_CHOICE');
      form().statement.set('Left behind');
      chooseType('TRUE_FALSE');
      fixture.detectChanges();

      expect(page.hasUnsavedChanges()).toBe(false);

      chooseType('MULTIPLE_CHOICE');
      expect(page.hasUnsavedChanges()).toBe(true);
    });

    it('keeps the type of a saved question: the other rows of the panel cannot be picked', () => {
      const page = render('7');

      const enabled = rows().filter(row => !row.disabled);
      expect(enabled).toHaveLength(1);
      expect(enabled[0].getAttribute('aria-checked')).toBe('true');
      // A click on a locked row is not an event, and the page ignores it as well.
      page.chooseType('TRUE_FALSE');
      expect(page.selectedType()).toBe('MULTIPLE_CHOICE');
    });

    it('copies into the form of the copied type only; the other types start blank', () => {
      render(undefined, '7');
      expect(form().statement()).toBe('What does HTTP stand for?');

      chooseType('TRUE_FALSE');
      expect(form().statement()).toBe('');
      chooseType('MULTIPLE_CHOICE');
      expect(form().statement()).toBe('What does HTTP stand for?');
    });

    it('closes back to the bank with the close button of the panel', () => {
      render('7');

      query<HTMLButtonElement>(
        'app-question-workspace button[aria-label="Cerrar el editor"]',
      ).click();

      expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'course-1', 'question-bank']);
    });

    it('goes back to the bank with Cancel, in the footer of the panel', () => {
      render('7');

      clickButton('Cancelar', query('.editor-foot'));

      expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'course-1', 'question-bank']);
    });

    it('steps aside while a dialog asks and comes back with the form as it was', () => {
      const page = render('7');
      form().statement.set('Edited statement');
      fixture.detectChanges();

      clickButton('Dar de baja');
      expect(page.workspaceOpen()).toBe(false);
      expect(host().querySelector('app-question-workspace .editor-card')).toBeNull();

      clickButton('Cancelar', query('[role="alertdialog"]'));

      expect(page.workspaceOpen()).toBe(true);
      expect(form().statement()).toBe('Edited statement');
    });

    it('keeps the panel shut when the question cannot be loaded, and offers the way back', () => {
      getItem.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
      const page = render('7');

      expect(page.workspaceOpen()).toBe(false);
      expect(host().querySelector('app-question-workspace [role="dialog"]')).toBeNull();
      expect(query('generic-callout').textContent).toContain(
        'Esta pregunta no está disponible para abrirla',
      );
      expect(query<HTMLAnchorElement>('a[href="/courses/course-1/question-bank"]')).not.toBeNull();
    });
  });

  describe('no redundant text', () => {
    it('titles a new question plainly and says where it is saved', () => {
      render();
      chooseType('MULTIPLE_CHOICE');

      expect(workspaceTitle()).toBe('Nueva pregunta · Opción múltiple');
      expect(query('app-question-workspace .workspace-subtitle').textContent?.trim()).toBe(
        'Se guarda en el banco de preguntas de este curso.',
      );
      expect(pageText()).not.toContain('autocorregibles');
      expect(buttonsWithText('Guardar y crear otra')).toHaveLength(1);
    });

    it('names the version an edit will create instead of explaining it', () => {
      render('7');

      expect(workspaceTitle()).toBe('Editar pregunta · Opción múltiple');
      expect(query('app-question-workspace .workspace-subtitle').textContent?.trim()).toBe(
        'Versión 1 de 1. El tipo no se puede cambiar.',
      );
      expect(pageText()).not.toContain('HU10');
      expect(pageText()).not.toContain('inmutable');
      expect(buttonsWithText('Guardar cambios')).toHaveLength(1);
      expect(pageText()).not.toContain('Guardar como v2');
    });
  });

  describe('editing creates a new version (CA2)', () => {
    it('loads the question into the editor and locks its type', () => {
      render('7');

      expect(getItem).toHaveBeenCalledWith(7);
      expect(form().statement()).toBe('What does HTTP stand for?');
      expect(form().mcOptions()).toEqual(['HyperText Transfer Protocol', 'High Transfer Protocol']);
      const enabled = Array.from(
        host().querySelectorAll<HTMLButtonElement>('app-question-type-picker [role="radio"]'),
      ).filter(row => !row.disabled);
      expect(enabled).toHaveLength(1);
      expect(enabled[0].getAttribute('aria-checked')).toBe('true');
      expect(pageText()).toContain('El tipo no se puede cambiar');
      expect(pageText()).toContain('Versión 1 de 1');
    });

    it('sends the edit with PUT and shows the new version number', () => {
      updateItem.mockReturnValue(
        of({
          ...EXISTING_ITEM,
          itemVersionId: 71,
          versionNumber: 2,
          totalVersions: 2,
          statement: 'What does HTTPS stand for?',
        }),
      );
      render('7');

      typeInto(query('generic-textarea textarea'), 'What does HTTPS stand for?');
      submitForm();

      expect(updateItem).toHaveBeenCalledWith(7, {
        statement: 'What does HTTPS stand for?',
        type: 'MULTIPLE_CHOICE',
        payload: { options: ['HyperText Transfer Protocol', 'High Transfer Protocol'] },
        criterion: { correctIndex: 0 },
      });
      expect(createItem).not.toHaveBeenCalled();
      expect(toastSuccess).toHaveBeenCalledWith('Pregunta guardada como v2');
      expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'course-1', 'question-bank'], {
        queryParams: { highlight: '7' },
      });
    });

    it('loads the key of an ordering question from its criterion', () => {
      getItem.mockReturnValue(
        of({
          ...EXISTING_ITEM,
          type: 'ORDERING',
          payload: { items: ['B', 'A', 'C'] },
          criterion: { order: ['A', 'B', 'C'] },
        }),
      );
      render('7');

      expect(form().orderingItems()).toEqual(['A', 'B', 'C']);
    });

    it('hides ownership details also when the auth interceptor wraps the 404 in an ApiError', () => {
      getItem.mockReturnValue(
        throwError(
          () =>
            new ApiError(
              {
                type: 'https://tpi.utn.frc/errors/not-found',
                title: 'Not Found',
                status: 404,
                detail: 'Item not found with id: 7',
                instance: '/api/theoretical-challenge/items/7',
                requestId: 'r-1',
              },
              null,
            ),
        ),
      );
      render('7');

      expect(query('generic-callout').textContent).toContain(
        'Esta pregunta no está disponible para abrirla.',
      );
    });

    [403, 404].forEach(status =>
      it('hides ownership details when loading fails with ' + status, () => {
        getItem.mockReturnValue(
          throwError(
            () =>
              new HttpErrorResponse({
                status,
                error: { status, message: 'Item not found with id: 7' },
              }),
          ),
        );
        render('7');

        expect(query('generic-callout').textContent).toContain(
          status === 403
            ? 'No tenés permiso para abrir esta pregunta.'
            : 'Esta pregunta no está disponible para abrirla.',
        );
      }),
    );

    it('ERR-057 - explains a failed load with our own copy, never the server text', () => {
      // A problem whose parts are all field paths leaves no general message, so the load
      // falls back to the copy of the page.
      getItem.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 500,
              error: { status: 500, message: 'statement: item.statement.required' },
            }),
        ),
      );
      render('7');

      expect(query('generic-callout').textContent).toContain(
        'No pudimos cargar la pregunta. Volvé a abrirla desde el banco o intentá nuevamente.',
      );
    });

    it('ERR-057 - an uncataloged load failure shows localized copy, not the raw detail', () => {
      getItem.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 500,
              error: { status: 500, message: 'Item could not be fetched by id: 7' },
            }),
        ),
      );
      render('7');

      expect(query('generic-callout').textContent).not.toContain('Item could not be fetched');
    });
  });

  describe('backend errors next to the failing field (CA4, CA5)', () => {
    it('shows a blank statement error under the statement with its i18n text', () => {
      createItem.mockReturnValue(
        throwError(() => badRequest('statement: item.statement.required')),
      );
      const page = render();
      chooseType('MULTIPLE_CHOICE');
      writeTwoOptions();

      submitForm();

      const statementError = query('generic-textarea .tpi-err');
      expect(statementError.textContent?.trim()).toBe('El enunciado no puede estar vacío');
      expect(query('generic-textarea textarea').getAttribute('aria-invalid')).toBe('true');
      expect(page.isSaving()).toBe(false);
      expect(navigateSpy).not.toHaveBeenCalled();
    });

    it('shows each field error of a multi-field 400 next to its own field', () => {
      createItem.mockReturnValue(
        throwError(() =>
          badRequest(
            'statement: item.statement.required; ' +
              'payload.options: item.payload.multiple_choice.options_min_size',
          ),
        ),
      );
      render();
      chooseType('MULTIPLE_CHOICE');
      writeTwoOptions();

      submitForm();

      expect(query('generic-textarea .tpi-err').textContent?.trim()).toBe(
        'El enunciado no puede estar vacío',
      );
      expect(query('.field-error-banner p').textContent?.trim()).toBe(
        'Ingresá al menos 2 opciones.',
      );
    });

    it('shows an unpaired left element error in the pairs section and stays on the page', () => {
      createItem.mockReturnValue(
        throwError(() =>
          badRequest('criterion.pairs: item.criterion.matching.unpaired_left_element'),
        ),
      );
      render();
      chooseType('MATCHING');
      typeByPlaceholder('Concepto 1', 'HTTP');
      typeByPlaceholder('Concepto 2', 'SSH');
      typeByPlaceholder('Respuesta 1', '80');

      submitForm();

      const pairsSection = query('app-theory-matching-editor');
      expect(query('.field-error-banner p', pairsSection).textContent?.trim()).toBe(
        'Todos los elementos izquierdos deben estar emparejados',
      );
      expect(navigateSpy).not.toHaveBeenCalled();
      expect(pageText()).not.toContain('Pregunta creada exitosamente');
    });

    it('shows a repeated left element error in the left column', () => {
      createItem.mockReturnValue(
        throwError(() => badRequest('payload.left: item.payload.matching.duplicate_left_elements')),
      );
      render();
      chooseType('MATCHING');

      submitForm();

      // One banner for both columns now: the error of the right column must not show here.
      const section = query('app-theory-matching-editor');
      expect(query('.field-error-banner p', section).textContent?.trim()).toBe(
        'Existen elementos duplicados en la columna izquierda',
      );
      expect(section.textContent).not.toContain('columna derecha');
    });

    it('shows a repeated right element error in the right column', () => {
      createItem.mockReturnValue(
        throwError(() =>
          badRequest('payload.right: item.payload.matching.duplicate_right_elements'),
        ),
      );
      render();
      chooseType('MATCHING');

      submitForm();

      const section = query('app-theory-matching-editor');
      expect(query('.field-error-banner p', section).textContent?.trim()).toBe(
        'Existen elementos duplicados en la columna derecha',
      );
      expect(section.textContent).not.toContain('columna izquierda');
    });

    it('shows a non-text matching element error in the matching section', () => {
      createItem.mockReturnValue(
        throwError(() => badRequest('payload: item.payload.matching.elements_must_be_text')),
      );
      render();
      chooseType('MATCHING');

      submitForm();

      expect(query('.field-error-banner p').textContent?.trim()).toBe(
        'Todos los elementos deben ser texto',
      );
    });

    it('shows a true/false payload error in the true/false section', () => {
      createItem.mockReturnValue(
        throwError(() => badRequest('payload: item.payload.true_false.must_be_object')),
      );
      render();
      chooseType('TRUE_FALSE');

      submitForm();

      expect(query('.field-error-banner p').textContent?.trim()).toBe(
        'La configuración de verdadero o falso no es válida',
      );
    });

    it('shows an ordering error above the ordering list', () => {
      createItem.mockReturnValue(
        throwError(() => badRequest('payload.items: item.payload.ordering.items_min_size')),
      );
      render();
      chooseType('ORDERING');

      submitForm();

      expect(query('.field-error-banner p').textContent?.trim()).toBe(
        'Agregá al menos 2 elementos para ordenar.',
      );
    });

    it('shows a 400 of an edit next to the field as well', () => {
      updateItem.mockReturnValue(
        throwError(() =>
          badRequest(
            'criterion.correct_index: item.criterion.multiple_choice.correct_index_out_of_range',
          ),
        ),
      );
      render('7');

      submitForm();

      expect(query('.field-error-banner p').textContent?.trim()).toBe(
        'La opción correcta seleccionada no es válida',
      );
      expect(pageText()).toContain('Versión 1 de 1');
    });

    it('clears the previous errors when saving again', () => {
      createItem.mockReturnValueOnce(
        throwError(() => badRequest('statement: item.statement.required')),
      );
      render();
      chooseType('MULTIPLE_CHOICE');
      writeTwoOptions();
      submitForm();
      expect(host().querySelector('generic-textarea .tpi-err')).not.toBeNull();

      typeInto(query('generic-textarea textarea'), 'Now it has a statement');
      submitForm();

      expect(host().querySelector('generic-textarea .tpi-err')).toBeNull();
    });

    it('shows an error without a field as generic localized copy, not the raw string (UUID-013)', () => {
      createItem.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 500, error: 'Internal failure' })),
      );
      render();
      chooseType('MULTIPLE_CHOICE');
      writeTwoOptions();

      submitForm();

      expect(query('generic-callout').textContent).toContain(
        'El servicio no está respondiendo bien en este momento. No es algo que hayas hecho vos; probá de nuevo en unos minutos.',
      );
      expect(query('generic-callout').textContent).not.toContain('Internal failure');
    });

    // HU48: the 409s name a field the form has no place for, so they must reach the banner.
    const conflict = (message: string): HttpErrorResponse =>
      new HttpErrorResponse({ status: 409, error: { status: 409, message } });

    it('shows a reused option id 409 of an edit as a general message', () => {
      updateItem.mockReturnValue(
        throwError(() => conflict('payload.option_ids: item.edit.option_id_reused')),
      );
      const page = render('7');

      submitForm();

      expect(query('generic-callout').textContent).toContain(
        'Una opción cambió a la vez su texto y si es correcta',
      );
      expect(page.fieldErrors()).toEqual({});
      expect(pageText()).toContain('Versión 1 de 1');
    });

    it('shows the immediate content 409 of an edit as a general message', () => {
      updateItem.mockReturnValue(
        throwError(() => conflict('type: item.edit.teacher_review_in_immediate_content')),
      );
      render('7');

      submitForm();

      expect(query('generic-callout').textContent).toContain(
        'La pregunta está en un contenido de corrección inmediata',
      );
    });

    // HU52 (option C): an open wizard attempt already confirmed the question, so its key cannot change.
    it('shows the wizard attempts in progress 409 of an edit as a general message', () => {
      updateItem.mockReturnValue(
        throwError(() => conflict('quiz_mode: content.wizard.attempts_in_progress')),
      );
      const page = render('7');

      submitForm();

      expect(query('generic-callout').textContent).toContain(
        'Hay alumnos que ya respondieron esta pregunta en un cuestionario del mago',
      );
      expect(query('generic-callout').textContent).not.toContain('content.wizard');
      expect(page.fieldErrors()).toEqual({});
    });

    it('shows a broken wizard rule 409 of an edit as a general message', () => {
      updateItem.mockReturnValue(
        throwError(() => conflict('quiz_mode: content.wizard.single_correct')),
      );
      render('7');

      submitForm();

      expect(query('generic-callout').textContent).toContain(
        'tiene que tener una sola opción correcta, sin puntaje parcial',
      );
    });
  });

  describe('confirming the impact before saving (HU51)', () => {
    const SAVED = { ...EXISTING_ITEM, itemVersionId: 71, versionNumber: 2, totalVersions: 2 };

    /** A backend 409 whose message follows the `field: i18n.key` convention. */
    const conflict = (message: string): HttpErrorResponse =>
      new HttpErrorResponse({ status: 409, error: { status: 409, message } });

    /** The open confirmation panel, or null. */
    const dialog = (): HTMLElement | null =>
      host().querySelector('app-recalculation-confirm [role="dialog"]');

    it('asks for the impact of the edit before saving it, with the same body the PUT sends', () => {
      updateItem.mockReturnValue(of(SAVED));
      render('7');

      typeInto(query('generic-textarea textarea'), 'What does HTTPS stand for?');
      submitForm();

      expect(previewImpact).toHaveBeenCalledWith(7, sentRequest(updateItem));
    });

    it('saves an erratum right away, without asking and without the confirmation flag', () => {
      updateItem.mockReturnValue(of(SAVED));
      render('7');

      submitForm();

      expect(dialog()).toBeNull();
      expect(sentRequest(updateItem).recalculationConfirmed).toBeUndefined();
      expect(toastSuccess).toHaveBeenCalledWith('Pregunta guardada como v2');
    });

    it('N-08: saves a bank question only the copies use without the panel, and says they keep their version', () => {
      previewImpact.mockReturnValue(
        of({
          ...RECALCULATION,
          estimatedSubmissions: 0,
          affectedContents: [],
          recalculates: false,
        }),
      );
      updateItem.mockReturnValue(of(SAVED));
      render('7');

      submitForm();

      expect(dialog()).toBeNull();
      // The backend still asks the confirmation of every recalculation (CI-66).
      expect(sentRequest(updateItem).recalculationConfirmed).toBe(true);
      expect(toastSuccess).toHaveBeenCalledWith(
        'Pregunta guardada como v2. Los cuestionarios que ya la usan conservan su versión.',
      );
    });

    it('N-08: still asks when the backend says the edit recalculates, even with no estimate yet', () => {
      previewImpact.mockReturnValue(
        of({ ...RECALCULATION, estimatedSubmissions: 0, recalculates: true }),
      );
      render('7');

      submitForm();

      expect(dialog()).not.toBeNull();
      expect(updateItem).not.toHaveBeenCalled();
    });

    it('scenario 1: a key change answered by twenty students warns that it recalculates 20 submissions', () => {
      previewImpact.mockReturnValue(of(RECALCULATION));
      render('7');

      submitForm();

      expect(dialog()).not.toBeNull();
      expect(dialog()!.textContent).toContain(
        'Esto recalcula 20 entregas; algunas notas pueden cambiar.',
      );
      expect(updateItem).not.toHaveBeenCalled();
    });

    it('scenario 2: lists each affected content with its course and submissions, never students', () => {
      previewImpact.mockReturnValue(of(RECALCULATION));
      render('7');

      submitForm();

      const items = Array.from(dialog()!.querySelectorAll('.impact-content')).map(item =>
        item.textContent?.replace(/\s+/g, ' ').trim(),
      );
      expect(items).toEqual([
        // The cohort id is never shown, not even shortened (UUID-008).
        'Contenido 1 · curso sin identificar 12 entregas',
        'Contenido 2 · curso sin identificar 8 entregas',
      ]);
    });

    it('the warning that grades may go down does not depend on color: a titled callout with text', () => {
      previewImpact.mockReturnValue(of(RECALCULATION));
      render('7');

      submitForm();

      const callout = query('generic-callout', dialog()!);
      expect(callout.getAttribute('tone')).toBe('warning');
      expect(callout.textContent).toContain('Algunas notas pueden cambiar');
    });

    it('confirming saves the edit with the confirmation and the reason', () => {
      previewImpact.mockReturnValue(of(RECALCULATION));
      updateItem.mockReturnValue(of(SAVED));
      render('7');
      submitForm();

      typeInto(query('textarea', dialog()!), '  la correcta era la B  ');
      clickButton('Recalcular y guardar', dialog()!);

      expect(updateItem).toHaveBeenCalledTimes(1);
      expect(sentRequest(updateItem)).toMatchObject({
        recalculationConfirmed: true,
        reason: 'la correcta era la B',
      });
      expect(dialog()).toBeNull();
      expect(toastSuccess).toHaveBeenCalledWith('Pregunta guardada como v2');
    });

    it('confirming without a reason sends no reason', () => {
      previewImpact.mockReturnValue(of(RECALCULATION));
      updateItem.mockReturnValue(of(SAVED));
      render('7');
      submitForm();

      clickButton('Recalcular y guardar', dialog()!);

      expect(sentRequest(updateItem).recalculationConfirmed).toBe(true);
      expect(sentRequest(updateItem).reason).toBeUndefined();
    });

    it('a recalculation that touches no delivery saves right away, with no panel and no reason', () => {
      const untouched: TheoryItemImpact = {
        editClassification: 'RECALCULATION',
        estimatedSubmissions: 0,
        requeuedAnswers: 0,
        affectedContents: [],
      };
      previewImpact.mockReturnValue(of(untouched));
      updateItem.mockReturnValue(of(SAVED));
      render('7');

      submitForm();

      expect(dialog()).toBeNull();
      expect(updateItem).toHaveBeenCalledTimes(1);
      expect(sentRequest(updateItem).recalculationConfirmed).toBe(true);
      expect(sentRequest(updateItem).reason).toBeUndefined();
    });

    it('cancelling saves nothing and lets the professor save again', () => {
      previewImpact.mockReturnValue(of(RECALCULATION));
      const page = render('7');
      submitForm();

      clickButton('Cancelar', dialog()!);

      expect(updateItem).not.toHaveBeenCalled();
      expect(dialog()).toBeNull();
      expect(page.isSaving()).toBe(false);
    });

    it('a late impact while the deletion dialog is open opens no second dialog and saves nothing', () => {
      const pending = new Subject<TheoryItemImpact>();
      previewImpact.mockReturnValue(pending);
      const page = render('7');
      submitForm();

      page.openDeleteModal();
      pending.next(RECALCULATION);
      fixture.detectChanges();

      expect(page.isConfirmOpen()).toBe(false);
      // Only the deletion dialog, which is also an alertdialog since develop moved it to GenericConfirmModal.
      expect(host().querySelectorAll('[role="alertdialog"]').length).toBe(1);
      expect(updateItem).not.toHaveBeenCalled();
      expect(page.isSaving()).toBe(false);
    });

    it('a late impact after the professor changed the question writes nothing old (FE-06)', () => {
      const pending = new Subject<TheoryItemImpact>();
      previewImpact.mockReturnValue(pending);
      const page = render('7');
      submitForm();

      typeInto(query('generic-textarea textarea'), 'What does HTTP/2 stand for?');
      pending.next(RECALCULATION);
      fixture.detectChanges();

      expect(page.isConfirmOpen()).toBe(false);
      expect(updateItem).not.toHaveBeenCalled();
      expect(page.isSaving()).toBe(false);
      expect(form().statement()).toBe('What does HTTP/2 stand for?');
    });

    it('a late impact while a confirmed deletion is running saves nothing (HU51-REV-01)', () => {
      const pending = new Subject<TheoryItemImpact>();
      previewImpact.mockReturnValue(pending);
      deleteItem.mockReturnValue(new Subject<void>());
      const page = render('7');
      submitForm();

      page.openDeleteModal();
      page.isDeleteModalOpen.set(false);
      page.confirmDelete();
      pending.next(ERRATUM);
      fixture.detectChanges();

      expect(page.isDeleting()).toBe(true);
      expect(updateItem).not.toHaveBeenCalled();
      expect(page.isConfirmOpen()).toBe(false);
      expect(page.isSaving()).toBe(false);
    });

    it('does not start a save while a deletion is running', () => {
      deleteItem.mockReturnValue(new Subject<void>());
      const page = render('7');
      page.confirmDelete();

      submitForm();

      expect(previewImpact).not.toHaveBeenCalled();
      expect(page.isSaving()).toBe(false);
    });

    it('a late failure of the impact is not written under the deletion dialog', () => {
      const pending = new Subject<TheoryItemImpact>();
      previewImpact.mockReturnValue(pending);
      const page = render('7');
      submitForm();

      page.openDeleteModal();
      pending.error(conflict('course_cohort_id: item.edit.course_archived'));
      fixture.detectChanges();

      expect(page.generalError()).toBeNull();
      expect(page.isSaving()).toBe(false);
    });

    it('shows a 400 on the reason, which the form has no place for, as a general message', () => {
      previewImpact.mockReturnValue(of(RECALCULATION));
      updateItem.mockReturnValue(throwError(() => badRequest('reason: item.reason.too_long')));
      const page = render('7');
      submitForm();

      page.confirmRecalculation();
      fixture.detectChanges();

      expect(query('generic-callout').textContent).toContain(
        'El motivo del cambio es demasiado largo: hasta 500 caracteres',
      );
      expect(page.isSaving()).toBe(false);
    });

    it('leaving while the impact is pending saves nothing (R4)', () => {
      const pending = new Subject<TheoryItemImpact>();
      previewImpact.mockReturnValue(pending);
      render('7');
      submitForm();

      fixture.destroy();
      pending.next(ERRATUM);

      expect(pending.observed).toBe(false);
      expect(updateItem).not.toHaveBeenCalled();
    });

    it.each([
      [
        409,
        'course_cohort_id: item.edit.course_archived',
        'La pregunta está en un curso archivado',
      ],
      [
        428,
        'recalculation_confirmed: item.edit.recalculation_confirmation_required',
        // ERR-058: a 428 always means the same thing, so it gets its own copy.
        'Esta modificación requiere recalcular los puntajes de intentos previos',
      ],
    ] as const)(
      'shows a %s wrapped by the auth interceptor as a general message (R5)',
      (status, detail, text) => {
        previewImpact.mockReturnValue(
          throwError(
            () =>
              new ApiError(
                {
                  type: 'https://tpi.utn.frc/errors/conflict',
                  title: 'Conflict',
                  status,
                  detail,
                  instance: '/api/theoretical-challenge/items/7/impact',
                  requestId: 'r-1',
                },
                null,
              ),
          ),
        );
        const page = render('7');

        submitForm();

        expect(query('generic-callout').textContent).toContain(text);
        expect(page.fieldErrors()).toEqual({});
      },
    );

    it('Esc cancels the confirmation too', () => {
      previewImpact.mockReturnValue(of(RECALCULATION));
      const page = render('7');
      submitForm();

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();

      expect(updateItem).not.toHaveBeenCalled();
      expect(page.isSaving()).toBe(false);
    });

    it('shows the archived course 409 of the impact as a general message, before any dialog (CA3)', () => {
      previewImpact.mockReturnValue(
        throwError(() => conflict('course_cohort_id: item.edit.course_archived')),
      );
      render('7');

      submitForm();

      expect(dialog()).toBeNull();
      expect(updateItem).not.toHaveBeenCalled();
      expect(query('generic-callout').textContent).toContain(
        'La pregunta está en un curso archivado: ya no se puede editar',
      );
    });

    it('shows the 428 of a save that lost its confirmation as a general message', () => {
      updateItem.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 428,
              error: {
                status: 428,
                message: 'recalculation_confirmed: item.edit.recalculation_confirmation_required',
              },
            }),
        ),
      );
      render('7');

      submitForm();

      // ERR-058: the 428 no longer shows the parsed parts, it has its own message.
      expect(query('generic-callout').textContent).toContain(
        'Esta modificación requiere recalcular los puntajes de intentos previos',
      );
    });
  });

  describe('logical deletion (CA3)', () => {
    const dialog = (): HTMLElement | null => host().querySelector('[role="alertdialog"]');
    const openDialog = (): HTMLElement => query<HTMLElement>('[role="alertdialog"]');

    it('does not offer deletion for a question that is still being created', () => {
      render();
      chooseType('MULTIPLE_CHOICE');

      expect(buttonsWithText('Dar de baja')).toHaveLength(0);
    });

    it('offers deletion when editing an existing question, as a destructive action', () => {
      render('7');

      expect(buttonsWithText('Dar de baja')).toHaveLength(1);
      const trigger = fixture.debugElement.query(By.css('generic-button.delete-action'))
        .componentInstance as GenericButton;
      // Quiet, not a solid red button: 'Guardar cambios' stays the only primary action.
      expect(trigger.variant()).toBe('ghost');
      expect(trigger.destructive()).toBe(true);
    });

    it('keeps the categories row in the flow: heading, counter, dropdowns and penalty, no magic offsets', () => {
      render();
      chooseType('TRUE_FALSE');

      const trail = query<HTMLElement>('app-theory-item-form .editor-categories');
      expect(trail.parentElement?.tagName.toLowerCase()).toBe('app-theory-item-form');
      expect(trail.querySelector('.picker-head .picker-heading')).not.toBeNull();
      expect(trail.querySelector('.picker-head .picker-count')).not.toBeNull();
      expect(trail.querySelectorAll('app-category-checklist').length).toBeGreaterThan(0);
      // The penalty is its own row in the answer column, not placed beside the categories.
      const penalty = query<HTMLElement>('.item-form-answer .tf-penalty generic-checkbox');
      expect(trail.contains(penalty)).toBe(false);
    });

    it('asks for confirmation before deleting, with the kit confirmation and no emoji', () => {
      render('7');

      clickButton('Dar de baja');

      expect(dialog()).not.toBeNull();
      expect(dialog()?.textContent).toContain('¿Dar de baja esta pregunta?');
      expect(dialog()?.textContent).toContain('What does HTTP stand for?');
      expect(pageText()).not.toMatch(/\p{Extended_Pictographic}/u);
      expect(deleteItem).not.toHaveBeenCalled();
    });

    it('does not delete when the professor cancels', () => {
      render('7');
      clickButton('Dar de baja');

      clickButton('Cancelar', openDialog());

      expect(dialog()).toBeNull();
      expect(deleteItem).not.toHaveBeenCalled();
    });

    it('deletes the question and goes back to the bank once confirmed', () => {
      render('7');
      clickButton('Dar de baja');

      clickButton('Dar de baja', openDialog());

      expect(deleteItem).toHaveBeenCalledWith(7);
      expect(dialog()).toBeNull();
      expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'course-1', 'question-bank']);
    });

    it('stays on the page and shows generic localized copy when the deletion fails (UUID-013)', () => {
      deleteItem.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 403, error: 'Forbidden' })),
      );
      render('7');
      clickButton('Dar de baja');

      clickButton('Dar de baja', openDialog());

      expect(dialog()).toBeNull();
      expect(navigateSpy).not.toHaveBeenCalled();
      expect(query('generic-callout').textContent).toContain(
        'No tenés permiso para hacer esto. Si creés que es un error, consultalo con un docente o un administrador.',
      );
      expect(query('generic-callout').textContent).not.toContain('Forbidden');
    });

    it('does not ask again while the deletion is in progress, and says so on the trigger', () => {
      const page = render('7');
      page.isDeleting.set(true);
      fixture.detectChanges();

      page.openDeleteModal();

      expect(page.isDeleteModalOpen()).toBe(false);
      expect(buttonsWithText('Dando de baja...')).toHaveLength(1);
    });
  });

  describe('unsaved edits (canDeactivate)', () => {
    const dialog = (): HTMLElement | null => host().querySelector('[role="alertdialog"]');

    it('lets the professor leave an untouched question without asking', () => {
      const page = render('7');

      expect(page.canLeave('/courses/course-1/question-bank')).toBe(true);
      expect(dialog()).toBeNull();
    });

    it('holds the navigation and asks before dropping edits', () => {
      const page = render('7');
      typeInto(query('generic-textarea textarea'), 'A changed statement');

      expect(page.canLeave('/courses/course-1/question-bank')).toBe(false);
      fixture.detectChanges();

      expect(dialog()?.textContent).toContain('¿Salir sin guardar los cambios?');
    });

    it('stays with the edits when the professor keeps editing', () => {
      const page = render();
      chooseType('MULTIPLE_CHOICE');
      typeInto(query('generic-textarea textarea'), 'Draft statement');
      page.canLeave('/dashboard');
      fixture.detectChanges();

      clickButton('Seguir editando', query<HTMLElement>('[role="alertdialog"]'));

      expect(dialog()).toBeNull();
      expect(form().statement()).toBe('Draft statement');
    });

    it('resumes the held navigation once the professor confirms leaving', () => {
      const router = TestBed.inject(Router);
      const navigateByUrl = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
      const page = render();
      chooseType('MULTIPLE_CHOICE');
      typeInto(query('generic-textarea textarea'), 'Draft statement');
      page.canLeave('/dashboard');
      fixture.detectChanges();

      clickButton('Salir sin guardar', query<HTMLElement>('[role="alertdialog"]'));

      expect(navigateByUrl).toHaveBeenCalledWith('/dashboard', expect.any(Object));
      expect(page.canLeave('/dashboard')).toBe(true);
    });

    it('does not ask after a successful creation', () => {
      const page = render();
      chooseType('MULTIPLE_CHOICE');
      typeInto(query('generic-textarea textarea'), 'Any statement');
      writeTwoOptions();

      submitForm();

      expect(navigateSpy).not.toHaveBeenCalled();
      expect(page.canLeave('/courses/course-1/question-bank')).toBe(true);
    });

    it('does not ask after a saved edit, which becomes the new starting point', () => {
      updateItem.mockReturnValue(
        of({ ...EXISTING_ITEM, versionNumber: 2, totalVersions: 2, statement: 'Saved statement' }),
      );
      const page = render('7');
      typeInto(query('generic-textarea textarea'), 'Saved statement');

      submitForm();

      expect(page.hasUnsavedChanges()).toBe(false);
      expect(page.canLeave('/courses/course-1/question-bank')).toBe(true);
    });
  });

  describe('how a multiple choice is graded (HU70, scoring)', () => {
    /** Types the statement and the given options, adding rows as needed. */
    const fillOptions = (...texts: string[]): void => {
      typeInto(query('generic-textarea textarea'), 'Which ones are JVM languages?');
      for (let i = 2; i < texts.length; i++) {
        clickButton('+ Agregar opción');
      }
      texts.forEach((text, i) => typeByPlaceholder(`Texto de la opción ${i + 1}`, text));
    };

    it('creates a weighted question: right ones add up to 100 and wrong ones subtract -200 in total', () => {
      render();
      chooseType('MULTIPLE_CHOICE');
      fillOptions('Kotlin', 'Scala', 'Go', 'Rust', 'Python');
      form().setMcMode('WEIGHTED');
      [50, 50, -70, -70, -60].forEach((weight, i) => form().updateMcWeight(i, weight));
      form().penalty.set(true);
      fixture.detectChanges();

      expect(form().mcWeightsValid()).toBe(true);
      // The bar of the weights says what the right ones add up to and what the wrong ones take away.
      expect(pageText()).toContain('Correctas: 100 % · incorrectas: −200 %');

      submitForm();

      expect(sentRequest(createItem)).toEqual({
        statement: 'Which ones are JVM languages?',
        type: 'MULTIPLE_CHOICE',
        payload: { options: ['Kotlin', 'Scala', 'Go', 'Rust', 'Python'], multipleAnswers: true },
        criterion: {
          correctIndex: 0,
          weights: [50, 50, -70, -70, -60],
          scoring: { mode: 'WEIGHTED', floor: -100 },
        },
      });
    });

    it('blocks submission when the right options do not add up to 100', () => {
      const page = render();
      chooseType('MULTIPLE_CHOICE');
      fillOptions('A', 'B');
      form().setMcMode('WEIGHTED');
      form().updateMcWeight(0, 60);
      form().updateMcWeight(1, 30);
      fixture.detectChanges();

      submitForm();

      expect(createItem).not.toHaveBeenCalled();
      expect(page.generalError()).toBe(
        'Las opciones correctas suman 90 % y tienen que sumar 100 %.',
      );
    });

    it('blocks submission when a weight is out of range (-100 to 100)', () => {
      const page = render();
      chooseType('MULTIPLE_CHOICE');
      fillOptions('A', 'B');
      form().setMcMode('WEIGHTED');
      form().updateMcWeight(0, 150);
      fixture.detectChanges();

      submitForm();

      expect(createItem).not.toHaveBeenCalled();
      expect(page.generalError()).toBe(
        'El peso de la opción 1 tiene que ser un número entre -100 y 100 %, con hasta 5 decimales.',
      );
    });

    it('blocks submission when a weight has more than five decimals, as the service stores five', () => {
      const page = render();
      chooseType('MULTIPLE_CHOICE');
      fillOptions('A', 'B', 'C');
      form().setMcMode('WEIGHTED');
      form().updateMcWeight(0, 50);
      form().updateMcWeight(1, 49.123456);
      form().updateMcWeight(2, 0.123456);
      fixture.detectChanges();

      submitForm();

      expect(createItem).not.toHaveBeenCalled();
      expect(page.generalError()).toBe(
        'Los pesos de las opciones 2 y 3 tienen que ser números entre -100 y 100 %, con hasta 5 decimales.',
      );
    });

    it('names an empty option as empty, and drops the banner once the question is valid again (H-02)', () => {
      const page = render();
      chooseType('MULTIPLE_CHOICE');
      fillOptions('A', '');
      fixture.detectChanges();

      submitForm();

      expect(createItem).not.toHaveBeenCalled();
      expect(page.generalError()).toBe('Las opciones no pueden estar vacías.');

      typeByPlaceholder('Texto de la opción 2', 'B');
      fixture.detectChanges();
      TestBed.flushEffects();
      fixture.detectChanges();

      expect(page.generalError()).toBeNull();
    });

    it('splits the 100 evenly among the right options, keeping what the wrong ones subtract', () => {
      render();
      chooseType('MULTIPLE_CHOICE');
      fillOptions('A', 'B', 'C', 'D');
      form().setMcMode('WEIGHTED');
      [10, 30, 0, -20].forEach((weight, i) => form().updateMcWeight(i, weight));
      fixture.detectChanges();

      clickButton('Repartir', query('.grading-rules'));

      expect(form().mcWeights()).toEqual([50, 50, 0, -20]);
      expect(form().mcWeightsValid()).toBe(true);
    });

    it('marking another right option with weights splits the 100 again', () => {
      render();
      chooseType('MULTIPLE_CHOICE');
      fillOptions('A', 'B', 'C');
      form().setMcMode('WEIGHTED');
      fixture.detectChanges();

      markCorrect(2);
      markCorrect(3);

      expect(form().mcWeights()).toEqual([33.33333, 33.33333, 33.33334]);
    });

    it('creates an all-or-nothing question that takes away its worth on a wrong option', () => {
      render();
      chooseType('MULTIPLE_CHOICE');
      fillOptions('Kotlin', 'Go', 'Scala');
      form().setMcMode('ALL_OR_NOTHING');
      form().penalty.set(true);
      fixture.detectChanges();
      markCorrect(3);

      submitForm();

      expect(sentRequest(createItem).payload).toEqual({
        options: ['Kotlin', 'Go', 'Scala'],
        multipleAnswers: true,
      });
      expect(sentRequest(createItem).criterion).toEqual({
        correctIndex: 0,
        correctIndexes: [0, 2],
        scoring: { mode: 'ALL_OR_NOTHING', floor: -100 },
      });
    });

    it('creates a partial question where a wrong option cancels it, without penalty', () => {
      render();
      chooseType('MULTIPLE_CHOICE');
      fillOptions('A', 'B', 'C');
      form().setMcMode('PARTIAL_WRONG_CANCELS');
      form().toggleMcCorrectOption(1);
      fixture.detectChanges();

      submitForm();

      expect(sentRequest(createItem).criterion).toEqual({
        correctIndex: 0,
        correctIndexes: [0, 1],
        scoring: { mode: 'PARTIAL_WRONG_CANCELS', floor: 0 },
      });
    });

    it('sends the scoring of a single-answer question only when it has a penalty', () => {
      render();
      chooseType('MULTIPLE_CHOICE');
      fillOptions('A', 'B');
      form().penalty.set(true);
      fixture.detectChanges();

      submitForm();

      expect(sentRequest(createItem).criterion).toEqual({
        correctIndex: 0,
        scoring: { mode: 'SINGLE', floor: -100 },
      });
      expect(sentRequest(createItem).payload).toEqual({ options: ['A', 'B'] });
    });

    it('orders the right options as numbers, so option 11 (the last one) takes the leftover hundredths', () => {
      render();
      chooseType('MULTIPLE_CHOICE');
      form().toggleMcCorrectOption(2);
      form().setMcMode('WEIGHTED');
      for (let i = 2; i < 11; i++) {
        form().addMcOption();
      }

      form().toggleMcCorrectOption(3);
      form().toggleMcCorrectOption(10);

      const weights = form().mcWeights();
      expect([weights[2], weights[3], weights[10]]).toEqual([33.33333, 33.33333, 33.33334]);
    });

    it('keeps the right options when the mode changes', () => {
      render();
      chooseType('MULTIPLE_CHOICE');
      fillOptions('A', 'B', 'C');
      markCorrect(2);

      form().setMcMode('ALL_OR_NOTHING');
      expect(form().mcCorrectSet()).toEqual([1]);

      form().setMcMode('WEIGHTED');
      expect(form().mcWeights()).toEqual([0, 100, 0]);
    });

    it('says what is missing when no option is marked right', () => {
      const page = render();
      chooseType('MULTIPLE_CHOICE');
      fillOptions('A', 'B');
      form().setMcMode('ALL_OR_NOTHING');
      form().toggleMcCorrectOption(0);
      fixture.detectChanges();

      expect(form().problems()).toEqual(['Marcá al menos una opción correcta.']);
      submitForm();
      expect(createItem).not.toHaveBeenCalled();
      expect(page.generalError()).toBe('Marcá al menos una opción correcta.');
    });

    it('opens an older question with weights and no scoring as weighted ("Varias correctas")', () => {
      getItem.mockReturnValue(of({ ...EXISTING_ITEM, criterion: { weights: [60, 40] } }));

      render('7');

      expect(form().mcMode()).toBe('WEIGHTED');
      expect(form().mcWeights()).toEqual([60, 40]);
      expect(form().mcWeightsValid()).toBe(true);
      expect(form().penalty()).toBe(false);
    });

    it('opens a saved scoring with its mode, right options and penalty', () => {
      getItem.mockReturnValue(
        of({
          ...EXISTING_ITEM,
          criterion: {
            correctIndex: 0,
            correctIndexes: [0, 1],
            scoring: { mode: 'PARTIAL_WRONG_CANCELS', floor: -100 },
          },
        }),
      );

      render('7');

      expect(form().mcMode()).toBe('PARTIAL_WRONG_CANCELS');
      expect(form().mcCorrectSet()).toEqual([0, 1]);
      expect(form().penalty()).toBe(true);
    });
  });

  describe('true/false penalty', () => {
    it('creates a true/false question that takes away its worth when answered wrong', () => {
      render();
      chooseType('TRUE_FALSE');
      typeInto(query('generic-textarea textarea'), 'TCP is connection-oriented');
      form().penalty.set(true);
      fixture.detectChanges();

      submitForm();

      expect(sentRequest(createItem).criterion).toEqual({
        correctValue: true,
        scoring: { floor: -100 },
      });
    });

    it('keeps the key it always had when there is no penalty', () => {
      render();
      chooseType('TRUE_FALSE');
      typeInto(query('generic-textarea textarea'), 'TCP is connection-oriented');

      submitForm();

      expect(sentRequest(createItem).criterion).toEqual({ correctValue: true });
    });
  });
  describe('open answer (HU13)', () => {
    const INSTRUCTIONS = 'Ej.: «Explicalo con un ejemplo propio»';
    const RUBRIC =
      'Una respuesta correcta y completa. La usa el corrector léxico para sugerir la corrección; el alumno no la ve.';

    const OPEN_ITEM: TheoryItem = {
      ...EXISTING_ITEM,
      statement: 'Explain dependency inversion',
      type: 'OPEN_ANSWER',
      payload: { instructions: 'Use an example of your own' },
      criterion: { rubric: 'Mentions abstractions' },
    };

    const typeInTextarea = (placeholder: string, value: string): void =>
      typeInto(query<HTMLTextAreaElement>(`textarea[placeholder="${placeholder}"]`), value);

    it('offers the open answer among the question types', () => {
      const page = render();

      expect(page.typeChoices()).toContainEqual(
        expect.objectContaining({ type: 'OPEN_ANSWER', title: 'Respuesta abierta' }),
      );
    });

    it('creates an open answer from its statement alone, with no instructions key (CA1)', () => {
      render();
      chooseType('OPEN_ANSWER');
      typeInto(query('generic-textarea textarea'), '  Explain dependency inversion  ');

      submitForm();

      expect(sentRequest(createItem)).toEqual({
        statement: 'Explain dependency inversion',
        type: 'OPEN_ANSWER',
        payload: {},
      });
      expect(sentRequest(createItem).payload).not.toHaveProperty('instructions');
    });

    it('sends no criterion when nothing is written for the corrector, since it is optional (CA3)', () => {
      render();
      chooseType('OPEN_ANSWER');
      typeInto(query('generic-textarea textarea'), 'Explain dependency inversion');

      submitForm();

      expect(sentRequest(createItem)).not.toHaveProperty('criterion');
    });

    it('does not ask for instructions: the statement is the whole prompt (CA1)', () => {
      render();
      chooseType('OPEN_ANSWER');
      typeInto(query('generic-textarea textarea'), 'Explain dependency inversion');

      expect(form().problems()).toEqual([]);
      expect(form().isComplete()).toBe(true);
    });

    it('opens a saved open answer with its instructions and rubric, and edits it into a new version', () => {
      getItem.mockReturnValue(of(OPEN_ITEM));
      updateItem.mockReturnValue(of({ ...OPEN_ITEM, versionNumber: 2, totalVersions: 2 }));
      render('7');

      expect(query<HTMLTextAreaElement>(`textarea[placeholder="${INSTRUCTIONS}"]`).value).toBe(
        'Use an example of your own',
      );
      expect(query<HTMLTextAreaElement>(`textarea[placeholder="${RUBRIC}"]`).value).toBe(
        'Mentions abstractions',
      );

      typeInTextarea(RUBRIC, '');
      submitForm();

      expect(updateItem).toHaveBeenCalledWith(7, {
        statement: 'Explain dependency inversion',
        type: 'OPEN_ANSWER',
        payload: { instructions: 'Use an example of your own' },
      });
      expect(toastSuccess).toHaveBeenCalledWith('Pregunta guardada como v2');
    });

    it('shows a missing instructions error from the backend in the corrector section of a saved question', () => {
      getItem.mockReturnValue(of(OPEN_ITEM));
      updateItem.mockReturnValue(
        throwError(() =>
          badRequest('payload.instructions: item.payload.open_answer.instructions_required'),
        ),
      );
      render('7');

      submitForm();

      expect(pageText()).toContain('Falta la consigna');
    });

    it('shows the 422 of a deferred type as a general message, since the type is picked in the panel (CA2)', () => {
      createItem.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 422,
              error: { status: 422, message: 'type: item.type.deferred' },
            }),
        ),
      );
      render();
      chooseType('MULTIPLE_CHOICE');
      writeTwoOptions();

      submitForm();

      expect(pageText()).toContain(
        'Este tipo de pregunta está diferido y todavía no se puede usar',
      );
      expect(pageText()).not.toContain('item.type.deferred');
    });
  });

  describe('weighted criteria of an open answer (D24)', () => {
    const CRITERIA_ITEM: TheoryItem = {
      ...EXISTING_ITEM,
      statement: 'Explain dependency inversion',
      type: 'OPEN_ANSWER',
      payload: {},
      criterion: {
        gradingInstructions: 'Be lenient with spelling',
        criteria: [
          { key: 'concept', name: 'Concept', description: 'Explains it', weight: 50 },
          { key: 'example', name: 'Example', description: 'Gives one', weight: 50 },
        ],
      },
    };
    const SAVED = { ...CRITERIA_ITEM, itemVersionId: 71, versionNumber: 2, totalVersions: 2 };
    const dialog = (): HTMLElement | null =>
      host().querySelector('app-recalculation-confirm [role="dialog"]');
    // The weight of a row is a select (generic-select), chosen by its value as text, as the editor spec does.
    const weightSelects = (): DebugElement[] =>
      fixture.debugElement.queryAll(By.css('generic-select.criterion-weight'));

    it('changing the weights is a recalculation: it asks with the impact dialog before saving (HU51)', () => {
      // The criteria are shown only when the AI corrects the question: a course with AI, switch on.
      cohortContext.set({ id: 'course-1', aiEnabled: true });
      getItem.mockReturnValue(of({ ...CRITERIA_ITEM, aiCorrection: true }));
      previewImpact.mockReturnValue(of(RECALCULATION));
      updateItem.mockReturnValue(of(SAVED));
      render('7');
      // A question the AI corrects is saved from its last step, the penalties: the criteria stay rendered.
      form().goToStep(3);
      fixture.detectChanges();

      weightSelects()[0].triggerEventHandler('valueChange', '60.5');
      weightSelects()[1].triggerEventHandler('valueChange', '39.5');
      fixture.detectChanges();
      submitForm();

      expect(dialog()).not.toBeNull();
      expect(updateItem).not.toHaveBeenCalled();
      expect(previewImpact.mock.calls.at(-1)?.[1]).toMatchObject({
        criterion: {
          gradingInstructions: 'Be lenient with spelling',
          criteria: [
            expect.objectContaining({ key: 'concept', weight: 60.5 }),
            expect.objectContaining({ key: 'example', weight: 39.5 }),
          ],
        },
      });

      clickButton('Recalcular y guardar', dialog()!);

      expect(sentRequest(updateItem)).toMatchObject({ recalculationConfirmed: true });
    });
  });

  describe('short answer and numeric questions', () => {
    const SHORT_ITEM: TheoryItem = {
      itemId: 8,
      itemVersionId: 80,
      versionNumber: 1,
      statement: 'Capital of Argentina?',
      type: 'SHORT_ANSWER',
      payload: {},
      criterion: { answers: ['Buenos Aires', 'CABA'] },
      authorId: 'prof-1',
      totalVersions: 1,
      createdAt: '2026-09-01T10:00:00Z',
    };

    const NUMERIC_ITEM: TheoryItem = {
      itemId: 9,
      itemVersionId: 90,
      versionNumber: 1,
      statement: 'Value of PI?',
      type: 'NUMERIC',
      payload: {},
      criterion: { expectedValue: 3.14, tolerance: 0.01 },
      authorId: 'prof-1',
      totalVersions: 1,
      createdAt: '2026-09-01T10:00:00Z',
    };

    it('offers SHORT_ANSWER and NUMERIC in the panel of types', () => {
      const page = render();
      expect(page.typeChoices()).toContainEqual(
        expect.objectContaining({ type: 'SHORT_ANSWER', title: 'Respuesta corta' }),
      );
      expect(page.typeChoices()).toContainEqual(
        expect.objectContaining({ type: 'NUMERIC', title: 'Numérica' }),
      );
    });

    it('creates a short answer question with accepted answers', () => {
      render();
      chooseType('SHORT_ANSWER');
      typeInto(query('generic-textarea textarea'), 'Capital of Argentina?');
      typeInto(shortAnswerRow(1), 'Buenos Aires');
      clickButton('+ Agregar respuesta');
      typeInto(shortAnswerRow(2), 'CABA');

      submitForm();

      expect(sentRequest(createItem)).toEqual({
        statement: 'Capital of Argentina?',
        type: 'SHORT_ANSWER',
        payload: {},
        criterion: { answers: ['Buenos Aires', 'CABA'] },
      });
    });

    it('warns when short answer variants are empty', () => {
      render();
      chooseType('SHORT_ANSWER');
      typeInto(query('generic-textarea textarea'), 'Capital of Argentina?');
      typeInto(shortAnswerRow(1), '   ');

      expect(form().problems()).toEqual(['Ingresá al menos una respuesta válida.']);
    });

    it('creates a numeric question with expected value and tolerance', () => {
      render();
      chooseType('NUMERIC');
      typeInto(query('generic-textarea textarea'), 'Value of PI?');
      typeInto(query('input[placeholder="Ej: 42 o 3.14"]'), '3.14');
      typeInto(query('input[placeholder="0"]'), '0.01');

      submitForm();

      expect(sentRequest(createItem)).toEqual({
        statement: 'Value of PI?',
        type: 'NUMERIC',
        payload: {},
        criterion: { expected_value: 3.14, tolerance: 0.01 },
      });
    });

    it('warns when numeric values are missing or invalid', () => {
      render();
      chooseType('NUMERIC');
      typeInto(query('generic-textarea textarea'), 'Value of PI?');
      typeInto(query('input[placeholder="Ej: 42 o 3.14"]'), '');
      typeInto(query('input[placeholder="0"]'), '-1');

      expect(form().problems()).toContain('Ingresá un número como valor esperado.');
      expect(form().problems()).toContain('La tolerancia no puede ser negativa.');
    });

    it('opens and edits a saved short answer item', () => {
      getItem.mockReturnValue(of(SHORT_ITEM));
      updateItem.mockReturnValue(of({ ...SHORT_ITEM, versionNumber: 2, totalVersions: 2 }));
      render('8');

      expect(shortAnswerRow(1).value).toBe('Buenos Aires');
      expect(shortAnswerRow(2).value).toBe('CABA');

      typeInto(shortAnswerRow(1), 'BsAs');
      submitForm();

      expect(updateItem).toHaveBeenCalledWith(8, {
        statement: 'Capital of Argentina?',
        type: 'SHORT_ANSWER',
        payload: {},
        criterion: { answers: ['BsAs', 'CABA'] },
      });
    });

    it('opens and edits a saved numeric item', () => {
      getItem.mockReturnValue(of(NUMERIC_ITEM));
      updateItem.mockReturnValue(of({ ...NUMERIC_ITEM, versionNumber: 2, totalVersions: 2 }));
      render('9');

      expect(query<HTMLInputElement>('input[placeholder="Ej: 42 o 3.14"]').value).toBe('3.14');
      expect(query<HTMLInputElement>('input[placeholder="0"]').value).toBe('0.01');

      typeInto(query('input[placeholder="0"]'), '0.02');
      submitForm();

      expect(updateItem).toHaveBeenCalledWith(9, {
        statement: 'Value of PI?',
        type: 'NUMERIC',
        payload: {},
        criterion: { expected_value: 3.14, tolerance: 0.02 },
      });
    });
  });

  describe('missing word questions (HU37)', () => {
    const MW_PLACEHOLDER =
      'Ej: En la arquitectura limpia, las entidades ___ de los frameworks, mientras que los casos de uso ___ la lógica de aplicación.';

    const MISSING_WORD_ITEM: TheoryItem = {
      itemId: 10,
      itemVersionId: 100,
      versionNumber: 1,
      statement: 'Complete the sentence',
      type: 'MISSING_WORD',
      payload: {
        text: 'The sky is ___ and grass is ___',
        gaps: [{ options: ['blue', 'red'] }, { options: ['green', 'yellow'] }],
      },
      criterion: {
        gaps: [{ correct_index: 0 }, { correct_index: 0 }],
      },
      authorId: 'prof-1',
      totalVersions: 1,
      createdAt: '2026-09-01T10:00:00Z',
    };

    it('offers MISSING_WORD in the panel of types', () => {
      const page = render();
      expect(page.typeChoices()).toContainEqual(
        expect.objectContaining({ type: 'MISSING_WORD', title: 'Palabra faltante' }),
      );
    });

    it('creates a missing word question with text and gap options', () => {
      render();
      chooseType('MISSING_WORD');
      typeInto(
        query('textarea[placeholder="Escribí el enunciado de la pregunta…"]'),
        'Complete the sentence',
      );
      typeInto(query(`textarea[placeholder="${MW_PLACEHOLDER}"]`), 'The sky is ___');
      typeByPlaceholder('Opción 1', 'blue');
      typeByPlaceholder('Opción 2', 'red');

      submitForm();

      expect(sentRequest(createItem)).toEqual({
        statement: 'Complete the sentence',
        type: 'MISSING_WORD',
        payload: {
          text: 'The sky is ___',
          gaps: [{ options: ['blue', 'red'] }],
        },
        criterion: {
          gaps: [{ correct_index: 0 }],
        },
      });
    });

    it('inserts a marker and adds a gap when clicking the button', () => {
      render();
      chooseType('MISSING_WORD');
      clickButton('+ Insertar espacio «___»');

      const textarea = query<HTMLTextAreaElement>(`textarea[placeholder="${MW_PLACEHOLDER}"]`);
      expect(textarea.value).toContain('___');
      expect(form().mwGaps().length).toBeGreaterThanOrEqual(1);
    });

    it('warns when the missing word text has no marker, so there is no gap to set up', () => {
      render();
      chooseType('MISSING_WORD');
      typeInto(
        query('textarea[placeholder="Escribí el enunciado de la pregunta…"]'),
        'Complete the sentence',
      );
      typeInto(query(`textarea[placeholder="${MW_PLACEHOLDER}"]`), 'No markers here');

      // The gaps follow the markers of the text: without one there are no gaps to configure.
      expect(form().mwGaps().length).toBe(0);
      expect(form().problems()).toContain('El texto debe contener al menos un marcador «_».');
      expect(form().problems()).toContain('Configurá al menos un hueco.');
    });

    it('opens and edits a saved missing word item', () => {
      getItem.mockReturnValue(of(MISSING_WORD_ITEM));
      updateItem.mockReturnValue(of({ ...MISSING_WORD_ITEM, versionNumber: 2, totalVersions: 2 }));
      render('10');

      const textarea = query<HTMLTextAreaElement>(`textarea[placeholder="${MW_PLACEHOLDER}"]`);
      expect(textarea.value).toBe('The sky is ___ and grass is ___');

      expect(form().mwGaps().length).toBe(2);

      typeByPlaceholder('Opción 1', 'dark blue');
      submitForm();

      expect(updateItem).toHaveBeenCalledWith(10, {
        statement: 'Complete the sentence',
        type: 'MISSING_WORD',
        payload: {
          text: 'The sky is ___ and grass is ___',
          gaps: [{ options: ['dark blue', 'red'] }, { options: ['green', 'yellow'] }],
        },
        criterion: {
          gaps: [{ correct_index: 0 }, { correct_index: 0 }],
        },
      });
    });
  });
  describe('HU110 - categories of the question', () => {
    it('CA2 - a new question is created with the chosen categories', () => {
      const page = render();
      chooseType('MULTIPLE_CHOICE');
      typeInto(query('generic-textarea textarea'), 'What is a signal?');
      typeByPlaceholder('Texto de la opción 1', 'A reactive value');
      typeByPlaceholder('Texto de la opción 2', 'A DOM event');
      page.selectedCategoryIds.set([7, 8]);

      submitForm();

      expect(createItem).toHaveBeenCalled();
      expect(sentRequest(createItem).categoryIds).toEqual([7, 8]);
      expect(reloadCategories).toHaveBeenCalledTimes(1);
    });

    it('CA1 - deleting a question reloads the category counts before returning to the bank', () => {
      render('7');
      clickButton('Dar de baja');
      clickButton('Dar de baja', query<HTMLElement>('[role="alertdialog"]'));

      expect(deleteItem).toHaveBeenCalledWith(7);
      expect(reloadCategories).toHaveBeenCalledTimes(1);
    });

    it('CA2 - a new question without categories does not send the field', () => {
      render();
      chooseType('MULTIPLE_CHOICE');
      typeInto(query('generic-textarea textarea'), 'What is a signal?');
      typeByPlaceholder('Texto de la opción 1', 'A reactive value');
      typeByPlaceholder('Texto de la opción 2', 'A DOM event');

      submitForm();

      expect(sentRequest(createItem)).not.toHaveProperty('categoryIds');
    });

    it('CA2 / Escenario 1 - saving only the categories keeps the version and creates none', () => {
      getItem.mockReturnValue(of({ ...EXISTING_ITEM, categories: [] }));
      const page = render('7');
      expect(page.hasUnsavedChanges()).toBe(false);

      page.selectedCategoryIds.set([7, 8]);
      expect(page.hasUnsavedChanges()).toBe(true);
      submitForm();

      expect(assign).toHaveBeenCalledWith(7, [7, 8]);
      expect(updateItem).not.toHaveBeenCalled();
      expect(toastSuccess).toHaveBeenCalledWith(
        expect.stringContaining('La pregunta sigue en la versión 1'),
      );
      expect(page.hasUnsavedChanges()).toBe(false);
    });

    it('keeps a category choice changed while the previous one was being saved', () => {
      getItem.mockReturnValue(of({ ...EXISTING_ITEM, categories: [] }));
      const pending = new Subject<ItemCategory[]>();
      assign.mockReturnValue(pending);
      const page = render('7');

      page.selectedCategoryIds.set([7]);
      submitForm();
      page.selectedCategoryIds.set([8]);
      pending.next([CATEGORIES[0]]);

      expect(page.selectedCategoryIds()).toEqual([8]);
      expect(page.categoriesChanged()).toBe(true);
      expect(page.hasUnsavedChanges()).toBe(true);
    });

    it('a recalculating edit with new categories saves them only after the confirmation (HU51)', () => {
      previewImpact.mockReturnValue(of(RECALCULATION));
      updateItem.mockReturnValue(of({ ...EXISTING_ITEM, versionNumber: 2, totalVersions: 2 }));
      const page = render('7');

      typeInto(query('generic-textarea textarea'), 'What does HTTPS stand for?');
      page.selectedCategoryIds.set([7]);
      submitForm();

      expect(updateItem).not.toHaveBeenCalled();
      expect(assign).not.toHaveBeenCalled();
      page.confirmRecalculation();
      expect(sentRequest(updateItem)).toMatchObject({ recalculationConfirmed: true });
      expect(assign).toHaveBeenCalledWith(7, [7]);
    });

    it('says the version was saved when only its categories fail', () => {
      updateItem.mockReturnValue(of({ ...EXISTING_ITEM, versionNumber: 2, totalVersions: 2 }));
      assign.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
      const page = render('7');

      typeInto(query('generic-textarea textarea'), 'What does HTTPS stand for?');
      page.selectedCategoryIds.set([7]);
      submitForm();

      expect(updateItem).toHaveBeenCalled();
      expect(page.generalError()).toContain('Pregunta guardada como v2');
      expect(page.generalError()).toContain('las categorías no se guardaron');
      expect(navigateSpy).not.toHaveBeenCalled();
    });

    it('CA2 - opening a question shows the categories it already has', () => {
      getItem.mockReturnValue(
        of({ ...EXISTING_ITEM, categories: [{ id: 8, name: CATEGORIES[1].name }] }),
      );
      const page = render('7');

      expect(page.selectedCategoryIds()).toEqual([8]);
      expect(page.categoriesChanged()).toBe(false);
    });

    it('CA2 - editing the content and the categories creates the version and then saves them', () => {
      updateItem.mockReturnValue(of({ ...EXISTING_ITEM, versionNumber: 2, totalVersions: 2 }));
      const page = render('7');

      typeInto(query('generic-textarea textarea'), 'What does HTTPS stand for?');
      page.selectedCategoryIds.set([7]);
      submitForm();

      expect(updateItem).toHaveBeenCalledTimes(1);
      expect(sentRequest(updateItem)).not.toHaveProperty('categoryIds');
      expect(assign).toHaveBeenCalledWith(7, [7]);
      expect(toastSuccess).toHaveBeenCalledWith('Pregunta guardada como v2');
    });
  });

  describe('AI correction of an open answer', () => {
    const OPEN_ITEM: TheoryItem = {
      ...EXISTING_ITEM,
      statement: 'Explain dependency inversion',
      type: 'OPEN_ANSWER',
      payload: { instructions: 'Use an example of your own' },
      criterion: { rubric: 'Mentions abstractions' },
    };

    const withCohort = (cohort: { id: string; aiEnabled?: boolean } | null): void => {
      cohortContext.set(cohort);
    };

    it('tells the form the course has AI only for this course with AI on', () => {
      withCohort({ id: 'course-1', aiEnabled: true });
      render();
      chooseType('OPEN_ANSWER');

      expect(form().courseHasAi()).toBe(true);
    });

    it.each([
      ['another course', { id: 'course-2', aiEnabled: true }],
      ['a course without AI', { id: 'course-1', aiEnabled: false }],
      ['a course that did not say', { id: 'course-1' }],
      ['no course loaded yet', null],
    ])('does not offer it with %s', (_label, cohort) => {
      withCohort(cohort);
      render();
      chooseType('OPEN_ANSWER');

      expect(form().courseHasAi()).toBe(false);
    });

    it('says the AI is not confirmed but still creates the question, by key terms only', () => {
      withCohort({ id: 'course-1' });
      render();
      chooseType('OPEN_ANSWER');
      typeInto(query('generic-textarea textarea'), 'Explain dependency inversion');

      const notice = (fixture.nativeElement as HTMLElement).querySelector(
        '[data-course-ai-unconfirmed]',
      )?.textContent;
      expect(notice).toContain('No pudimos confirmar si este curso tiene IA');
      expect(notice).toContain('se corrige por términos clave');
      submitForm();

      expect(createItem).toHaveBeenCalledTimes(1);
      expect(sentRequest(createItem)).not.toHaveProperty('aiCorrection');
    });

    it('shows no notice when no course is loaded yet', () => {
      withCohort(null);
      render();
      chooseType('OPEN_ANSWER');

      expect(
        (fixture.nativeElement as HTMLElement).querySelector('[data-course-ai-unconfirmed]'),
      ).toBeNull();
    });

    it('creates an open answer with the AI correction off by default when the course has AI', () => {
      withCohort({ id: 'course-1', aiEnabled: true });
      render();
      chooseType('OPEN_ANSWER');
      form().statement.set('Explain dependency inversion');
      form().openInstructions.set('Use an example');

      submitForm();

      expect(sentRequest(createItem)).toMatchObject({ type: 'OPEN_ANSWER', aiCorrection: false });
    });

    it('creates an open answer asking the AI correction when the professor turns it on', () => {
      withCohort({ id: 'course-1', aiEnabled: true });
      render();
      chooseType('OPEN_ANSWER');
      form().statement.set('Explain dependency inversion');
      form().openInstructions.set('Use an example');
      form().aiCorrection.set(true);
      fixture.detectChanges();

      // In steps: "Siguiente" three times, then the button that creates it.
      expect(saveButton().textContent?.trim()).toBe('Siguiente');
      submitForm();
      submitForm();
      submitForm();
      expect(createItem).not.toHaveBeenCalled();
      submitForm();

      expect(sentRequest(createItem)).toMatchObject({ type: 'OPEN_ANSWER', aiCorrection: true });
    });

    it('goes on with Ctrl+Enter before the last step, as "Siguiente" does', () => {
      withCohort({ id: 'course-1', aiEnabled: true });
      render();
      chooseType('OPEN_ANSWER');
      form().statement.set('Explain dependency inversion');
      form().aiCorrection.set(true);
      fixture.detectChanges();

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', ctrlKey: true }));
      fixture.detectChanges();

      expect(form().stepIndex()).toBe(1);
      expect(createItem).not.toHaveBeenCalled();
    });

    it('does not save while the weights of the criteria do not add up to 100', () => {
      withCohort({ id: 'course-1', aiEnabled: true });
      render();
      chooseType('OPEN_ANSWER');
      form().statement.set('Explain dependency inversion');
      form().aiCorrection.set(true);
      form().goToStep(3);
      form().openCriteria.set([
        { key: 'a', name: 'A', description: 'a', weight: 70 },
        { key: 'b', name: 'B', description: 'b', weight: 40 },
      ]);
      fixture.detectChanges();

      submitForm();

      expect(createItem).not.toHaveBeenCalled();
      expect(host().textContent).toContain('Los pesos de los criterios suman 110');
    });

    it('edits an open answer with the saved value and sends the choice', () => {
      withCohort({ id: 'course-1', aiEnabled: true });
      getItem.mockReturnValue(of({ ...OPEN_ITEM, aiCorrection: true }));
      updateItem.mockReturnValue(of({ ...OPEN_ITEM, versionNumber: 2, totalVersions: 2 }));
      render('7');
      expect(form().aiCorrection()).toBe(true);

      // Turned off, the question is a single step again and the save button is back.
      form().aiCorrection.set(false);
      fixture.detectChanges();
      submitForm();

      expect(sentRequest(updateItem)).toMatchObject({ aiCorrection: false });
    });

    it('leaves the field out of the edit when the course has no AI', () => {
      withCohort({ id: 'course-1', aiEnabled: false });
      getItem.mockReturnValue(of({ ...OPEN_ITEM, aiCorrection: true }));
      updateItem.mockReturnValue(of({ ...OPEN_ITEM, versionNumber: 2, totalVersions: 2 }));
      render('7');
      form().openInstructions.set('Another instruction');

      submitForm();

      expect(sentRequest(updateItem)).not.toHaveProperty('aiCorrection');
    });

    it('waits for the course before saving, so the switch is not skipped (HU123)', () => {
      cohortLoading.set(true);
      render();
      chooseType('OPEN_ANSWER');
      form().statement.set('Explain dependency inversion');
      form().openInstructions.set('Use an example');

      submitForm();

      expect(createItem).not.toHaveBeenCalled();

      cohortLoading.set(false);
      withCohort({ id: 'course-1', aiEnabled: true });
      fixture.detectChanges();
      submitForm();

      expect(sentRequest(createItem)).toMatchObject({ aiCorrection: false });
    });

    it('asks before leaving when only the switch changed', () => {
      withCohort({ id: 'course-1', aiEnabled: true });
      getItem.mockReturnValue(of({ ...OPEN_ITEM, aiCorrection: true }));
      const page = render('7');
      expect(page.hasUnsavedChanges()).toBe(false);

      form().aiCorrection.set(false);

      expect(page.hasUnsavedChanges()).toBe(true);
    });
  });
});
