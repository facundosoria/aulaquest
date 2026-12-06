import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { TheoryItemType } from '../../data-access/theory-bank.models';
import { QuestionTypeChoice } from '../question-type-picker/question-type-picker.component';
import { QuestionWorkspaceComponent } from './question-workspace.component';

describe('QuestionWorkspaceComponent (HU122)', () => {
  let fixture: ComponentFixture<QuestionWorkspaceComponent>;

  const CHOICES: QuestionTypeChoice[] = (
    ['TRUE_FALSE', 'MULTIPLE_CHOICE', 'SHORT_ANSWER', 'CLOZE'] as TheoryItemType[]
  ).map(type => ({ type, title: `Título ${type}`, description: `Descripción ${type}` }));

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const toggle = (): HTMLButtonElement => host().querySelector<HTMLButtonElement>('.types-toggle')!;
  const sidebar = (): HTMLElement => host().querySelector<HTMLElement>('.types-sidebar')!;
  const radio = (type: TheoryItemType): HTMLButtonElement =>
    host().querySelector<HTMLButtonElement>(`[role="radio"][aria-label="Título ${type}"]`)!;

  const setInputs = (values: Record<string, unknown>): void => {
    for (const [name, value] of Object.entries(values)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  };

  const create = (inputs: Record<string, unknown> = {}): void => {
    fixture = TestBed.createComponent(QuestionWorkspaceComponent);
    setInputs({ title: 'Nueva pregunta', choices: CHOICES, open: true, ...inputs });
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  it('opens with the types expanded and an empty state while no type is chosen', () => {
    create();

    expect(toggle().getAttribute('aria-expanded')).toBe('true');
    expect(toggle().getAttribute('aria-label')).toBe('Ocultar tipos de pregunta');
    expect(toggle().getAttribute('aria-controls')).toBe(sidebar().id);
    expect(host().textContent).toContain('Elegí el tipo de pregunta');
    expect(host().querySelector('.editor-card')).toBeNull();
    expect(host().querySelector('generic-pagination')).toBeNull();
  });

  describe('clicking outside the form', () => {
    const press = (down: Element, up: Element): void => {
      down.dispatchEvent(new Event('pointerdown', { bubbles: true }));
      up.dispatchEvent(new Event('pointerup', { bubbles: true }));
      fixture.detectChanges();
    };
    const area = (): HTMLElement => host().querySelector<HTMLElement>('.main')!;
    const card = (): HTMLElement => host().querySelector<HTMLElement>('.editor-card')!;
    const listen = (): ReturnType<typeof vi.fn> => {
      const closed = vi.fn();
      fixture.componentInstance.closed.subscribe(closed);
      return closed;
    };

    it('closes like the X when the empty area around the form is pressed', () => {
      create({ value: 'TRUE_FALSE' });
      const closed = listen();

      press(area(), area());

      expect(closed).toHaveBeenCalledTimes(1);
    });

    it('stays open when the form is pressed', () => {
      create({ value: 'TRUE_FALSE' });
      const closed = listen();

      press(card(), card());

      expect(closed).not.toHaveBeenCalled();
    });

    it('stays open when a text selection starts in the form and ends outside it', () => {
      create({ value: 'TRUE_FALSE' });
      const closed = listen();

      press(card(), area());

      expect(closed).not.toHaveBeenCalled();
    });

    it('stays open on a right or middle click around the form', () => {
      create({ value: 'TRUE_FALSE' });
      const closed = listen();

      for (const button of [1, 2]) {
        area().dispatchEvent(new MouseEvent('pointerdown', { bubbles: true, button }));
        area().dispatchEvent(new MouseEvent('pointerup', { bubbles: true, button }));
      }
      fixture.detectChanges();

      expect(closed).not.toHaveBeenCalled();
    });

    it('stays open when the list of types is pressed', () => {
      create({ value: 'TRUE_FALSE' });
      const closed = listen();

      press(sidebar(), sidebar());

      expect(closed).not.toHaveBeenCalled();
    });
  });

  it('leaves the radiogroup as the only place that names the types', () => {
    create();

    expect(sidebar().hasAttribute('aria-label')).toBe(false);
  });

  describe('focusEditor', () => {
    const fill = (html: string): void => {
      host().querySelector('.editor-body')!.innerHTML = html;
    };

    it('focuses the first enabled field of the editor card and skips a disabled one', () => {
      create({ value: 'TRUE_FALSE' });
      fill(
        '<input type="hidden" /><textarea id="a" disabled></textarea><input id="b" /><textarea id="c"></textarea>',
      );

      fixture.componentInstance.focusEditor();

      expect(document.activeElement?.id).toBe('b');
    });
  });

  it('lists every type in one radio group', () => {
    create();

    expect(host().querySelectorAll('[role="radiogroup"] [role="radio"]')).toHaveLength(4);
  });

  it('collapses to the rail when the first type is picked, and keeps the form', () => {
    create();

    radio('TRUE_FALSE').click();
    setInputs({ value: 'TRUE_FALSE' });

    expect(toggle().getAttribute('aria-expanded')).toBe('false');
    expect(toggle().getAttribute('aria-label')).toBe('Mostrar tipos de pregunta');
    expect(host().querySelector('.editor-card')).not.toBeNull();
    expect(host().textContent).not.toContain('Elegí el tipo de pregunta');
  });

  it('switches type from the rail without expanding it again', () => {
    create();
    radio('TRUE_FALSE').click();
    setInputs({ value: 'TRUE_FALSE' });
    const picked = vi.fn();
    fixture.componentInstance.picked.subscribe(picked);

    radio('CLOZE').click();
    setInputs({ value: 'CLOZE' });

    expect(picked).toHaveBeenCalledExactlyOnceWith('CLOZE');
    expect(toggle().getAttribute('aria-expanded')).toBe('false');
  });

  it('lets the toggle open and close the types by hand', () => {
    create({ value: 'TRUE_FALSE' });

    toggle().click();
    fixture.detectChanges();
    expect(toggle().getAttribute('aria-expanded')).toBe('true');

    toggle().click();
    fixture.detectChanges();
    expect(toggle().getAttribute('aria-expanded')).toBe('false');
  });

  it('opens collapsed for an existing question, whose type is already set', () => {
    create({ value: 'MULTIPLE_CHOICE', locked: true });

    expect(toggle().getAttribute('aria-expanded')).toBe('false');
  });

  it('starts expanded again when it is opened for a new question', () => {
    create({ value: 'TRUE_FALSE' });
    expect(toggle().getAttribute('aria-expanded')).toBe('false');

    setInputs({ open: false });
    setInputs({ value: null });
    setInputs({ open: true });

    expect(toggle().getAttribute('aria-expanded')).toBe('true');
  });

  it('names the type in the header once one is chosen, with the subtitle under the title', () => {
    create({ subtitle: 'Se agrega al cuestionario.' });
    expect(host().querySelector('.workspace-title')?.textContent?.trim()).toBe('Nueva pregunta');

    setInputs({ value: 'TRUE_FALSE' });

    expect(host().querySelector('.workspace-title')?.textContent?.replace(/\s+/g, ' ')).toContain(
      'Nueva pregunta · Título TRUE_FALSE',
    );
    expect(host().querySelector('.workspace-subtitle')?.textContent).toContain(
      'Se agrega al cuestionario.',
    );
  });
});
