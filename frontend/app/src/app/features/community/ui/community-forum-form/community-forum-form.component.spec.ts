import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import {
  FORUM_DESCRIPTION_MAX_LENGTH,
  FORUM_TITLE_MAX_LENGTH,
  ForumFieldErrors,
  ForumFormValue,
} from '../../data-access/community-forum-form.models';
import { Forum } from '../../data-access/community.models';
import { CommunityForumFormComponent } from './community-forum-form.component';

const ERR = 'community.forums.form.errors';

function forum(overrides: Partial<Forum> & Pick<Forum, 'id'>): Forum {
  return {
    cohortId: 'cohort-1',
    title: overrides.id,
    description: null,
    displayOrder: 0,
    isOfficial: true,
    isArchived: false,
    createdByUserId: 'user-1',
    createdAt: '2026-10-17T15:00:00Z',
    ...overrides,
  };
}

const FORUMS: Forum[] = [
  forum({ id: 'f1', title: 'General', displayOrder: 1 }),
  forum({ id: 'f2', title: 'Exámenes', displayOrder: 2, description: 'Fechas' }),
  forum({ id: 'f3', title: 'Archivo', displayOrder: 3, isArchived: true }),
];

describe('CommunityForumFormComponent', () => {
  let fixture: ComponentFixture<CommunityForumFormComponent>;
  let root: HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CommunityForumFormComponent],
      providers: [provideFakeI18n()],
    });
    fixture = TestBed.createComponent(CommunityForumFormComponent);
    root = fixture.nativeElement as HTMLElement;
  });

  async function render(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
  }

  function setInput(name: string, value: unknown): void {
    fixture.componentRef.setInput(name, value);
  }

  function control(name: 'title'): HTMLInputElement {
    const element = root.querySelector<HTMLInputElement>(`input[name="${name}"]`);
    if (!element) {
      throw new Error(`input ${name} not found`);
    }
    return element;
  }

  function textarea(): HTMLTextAreaElement {
    const element = root.querySelector('textarea');
    if (!element) {
      throw new Error('textarea not found');
    }
    return element;
  }

  async function type(
    element: HTMLInputElement | HTMLTextAreaElement,
    value: string,
  ): Promise<void> {
    element.value = value;
    element.dispatchEvent(new Event('input', { bubbles: true }));
    await render();
  }

  async function submit(): Promise<void> {
    root.querySelector('form')?.dispatchEvent(new Event('submit', { cancelable: true }));
    await render();
  }

  function summary(): HTMLElement | null {
    return root.querySelector('.summary');
  }

  function errorText(element: HTMLElement): string {
    return (
      element
        .closest('generic-input, generic-textarea')
        ?.querySelector('.tpi-err')
        ?.textContent?.trim() ?? ''
    );
  }

  describe('modes', () => {
    it('starts empty in create mode and offers to create', async () => {
      await render();
      expect(control('title').value).toBe('');
      expect(textarea().value).toBe('');
      expect(root.querySelector('button[type="submit"]')?.textContent).toContain(
        'community.forums.form.actions.create',
      );
    });

    it('prefills the forum in edit mode and offers to save', async () => {
      setInput('forum', FORUMS[1]);
      await render();
      expect(control('title').value).toBe('Exámenes');
      expect(textarea().value).toBe('Fechas');
      expect(root.querySelector('button[type="submit"]')?.textContent).toContain(
        'community.forums.form.actions.save',
      );
    });

    it('treats a null description as empty', async () => {
      setInput('forum', FORUMS[0]);
      await render();
      expect(textarea().value).toBe('');
    });
  });

  describe('without order controls', () => {
    it('has no order field, stepper or preview: the order is set by dragging in the selector', async () => {
      await render();
      expect(root.querySelector('input[name="displayOrder"]')).toBeNull();
      expect(root.querySelector('input[type="number"]')).toBeNull();
      expect(root.querySelector('.preview, .stepper, .order-section')).toBeNull();
    });
  });

  describe('validation on submit', () => {
    it('does not show errors before the first submit', async () => {
      await render();
      await type(control('title'), '   ');
      expect(summary()).toBeNull();
      expect(errorText(control('title'))).toBe('');
    });

    it.each([
      ['empty', '', `${ERR}.title.required`],
      ['whitespace only', '   \t ', `${ERR}.title.required`],
      ['too long', 'x'.repeat(FORUM_TITLE_MAX_LENGTH + 1), `${ERR}.title.tooLong`],
      ['with a NUL character', `Foro${'\u0000'}`, `${ERR}.title.invalidCharacter`],
    ])('rejects a title that is %s', async (_label, title, key) => {
      await render();
      const emitted = vi.fn();
      fixture.componentInstance.submitted.subscribe(emitted);
      await type(control('title'), title);
      await submit();
      expect(emitted).not.toHaveBeenCalled();
      expect(errorText(control('title'))).toBe(key);
    });

    it('accepts a title of exactly the maximum length', async () => {
      await render();
      const emitted = vi.fn();
      fixture.componentInstance.submitted.subscribe(emitted);
      await type(control('title'), 'x'.repeat(FORUM_TITLE_MAX_LENGTH));
      await submit();
      expect(emitted).toHaveBeenCalledTimes(1);
    });

    it.each([
      ['too long', 'x'.repeat(FORUM_DESCRIPTION_MAX_LENGTH + 1), `${ERR}.description.tooLong`],
      ['with a NUL character', `a${'\u0000'}b`, `${ERR}.description.invalidCharacter`],
    ])('rejects a description that is %s', async (_label, description, key) => {
      await render();
      await type(control('title'), 'Foro');
      await type(textarea(), description);
      await submit();
      expect(errorText(textarea())).toBe(key);
    });

    it('lists every invalid field in the summary, in screen order', async () => {
      await render();
      await type(textarea(), 'x'.repeat(FORUM_DESCRIPTION_MAX_LENGTH + 1));
      await submit();
      const items = Array.from(summary()?.querySelectorAll('li') ?? []).map(li => li.textContent);
      expect(items).toHaveLength(2);
      expect(items[0]).toContain('community.forums.form.fields.title.label');
      expect(items[1]).toContain('community.forums.form.fields.description.label');
    });
  });

  describe('recomputing after the first submit attempt', () => {
    it('drops the errors and the banner as soon as the values become valid, without submitting again', async () => {
      await render();
      await submit();
      expect(summary()).not.toBeNull();
      expect(errorText(control('title'))).toBe(`${ERR}.title.required`);

      await type(control('title'), 'Consultas');

      expect(summary()).toBeNull();
      expect(errorText(control('title'))).toBe('');
    });

    it('shows a new error live once the first submit has happened', async () => {
      await render();
      await type(control('title'), 'Consultas');
      await submit();
      expect(summary()).toBeNull();

      await type(control('title'), '');

      expect(summary()).not.toBeNull();
      expect(errorText(control('title'))).toBe(`${ERR}.title.required`);
    });

    it('keeps only the banner lines of fields that are still invalid', async () => {
      await render();
      await type(textarea(), 'x'.repeat(FORUM_DESCRIPTION_MAX_LENGTH + 1));
      await submit();
      await type(control('title'), 'Consultas');
      expect(summary()?.querySelectorAll('li')).toHaveLength(1);
    });
  });

  describe('submitted payload', () => {
    it('emits trimmed text and no display order', async () => {
      await render();
      const emitted = vi.fn<(value: ForumFormValue) => void>();
      fixture.componentInstance.submitted.subscribe(emitted);
      await type(control('title'), '  Consultas generales  ');
      await type(textarea(), '  Dudas de cursado \n');
      await submit();
      expect(emitted).toHaveBeenCalledWith({
        title: 'Consultas generales',
        description: 'Dudas de cursado',
      });
      expect(Object.keys(emitted.mock.calls[0][0])).toEqual(['title', 'description']);
    });

    it('keeps a blank description as an empty string', async () => {
      await render();
      const emitted = vi.fn<(value: ForumFormValue) => void>();
      fixture.componentInstance.submitted.subscribe(emitted);
      await type(control('title'), 'Foro');
      await type(textarea(), '   ');
      await submit();
      expect(emitted).toHaveBeenCalledWith({ title: 'Foro', description: '' });
    });

    it('does not emit while a request is in flight', async () => {
      setInput('isSubmitting', true);
      await render();
      const emitted = vi.fn();
      fixture.componentInstance.submitted.subscribe(emitted);
      await submit();
      expect(emitted).not.toHaveBeenCalled();
    });
  });

  describe('cancel', () => {
    it('emits cancelled and never submits', async () => {
      await render();
      const cancelled = vi.fn();
      const emitted = vi.fn();
      fixture.componentInstance.cancelled.subscribe(cancelled);
      fixture.componentInstance.submitted.subscribe(emitted);
      const cancel = Array.from(root.querySelectorAll<HTMLButtonElement>('button')).find(button =>
        button.textContent?.includes('community.forums.form.actions.cancel'),
      );
      cancel?.click();
      await render();
      expect(cancelled).toHaveBeenCalledTimes(1);
      expect(emitted).not.toHaveBeenCalled();
    });
  });

  describe('isSubmitting', () => {
    it('disables the fields and buttons and swaps the label', async () => {
      setInput('isSubmitting', true);
      await render();
      expect(control('title').disabled).toBe(true);
      expect(textarea().disabled).toBe(true);
      const buttons = Array.from(root.querySelectorAll<HTMLButtonElement>('button'));
      expect(buttons.length).toBeGreaterThanOrEqual(2);
      expect(buttons.every(button => button.disabled)).toBe(true);
      expect(root.querySelector('button[type="submit"]')?.textContent).toContain(
        'community.forums.form.actions.creating',
      );
    });

    it('uses the saving label when editing', async () => {
      setInput('forum', FORUMS[0]);
      setInput('isSubmitting', true);
      await render();
      expect(root.querySelector('button[type="submit"]')?.textContent).toContain(
        'community.forums.form.actions.saving',
      );
    });
  });

  describe('server errors', () => {
    const SERVER: ForumFieldErrors = {
      title: 'community.forums.errors.field.title',
      description: 'community.forums.errors.field.description',
    };

    it('shows each server error on its field and in the summary', async () => {
      setInput('fieldErrors', SERVER);
      await render();
      expect(errorText(control('title'))).toBe(SERVER.title);
      expect(errorText(textarea())).toBe(SERVER.description);
      expect(summary()?.querySelectorAll('li')).toHaveLength(2);
    });

    it('clears only the error of the field whose value changes', async () => {
      setInput('fieldErrors', SERVER);
      await render();
      await type(control('title'), 'Otro título');
      expect(errorText(control('title'))).toBe('');
      expect(errorText(textarea())).toBe(SERVER.description);
      expect(summary()?.querySelectorAll('li')).toHaveLength(1);
    });

    it('shows errors that arrive after a previous batch was cleared', async () => {
      setInput('fieldErrors', SERVER);
      await render();
      await type(control('title'), 'Otro título');
      setInput('fieldErrors', { title: 'community.forums.errors.field.title' });
      await render();
      expect(errorText(control('title'))).toBe(SERVER.title);
    });

    it('moves focus to the first field with a server error', async () => {
      setInput('fieldErrors', { description: SERVER.description });
      await render();
      expect(document.activeElement).toBe(textarea());
    });

    it('shows a form-level error in a danger callout', async () => {
      setInput('formError', 'community.forums.errors.generic');
      await render();
      const callout = root.querySelector('generic-callout');
      expect(callout?.textContent).toContain('community.forums.errors.generic');
      expect(callout?.getAttribute('tone')).toBe('danger');
      expect(callout?.querySelector('[role="alert"]')).not.toBeNull();
    });

    it('has no callout without errors', async () => {
      await render();
      expect(root.querySelector('generic-callout')).toBeNull();
    });
  });

  describe('accessibility', () => {
    it('gives every field a visible label, a required hint and hint text', async () => {
      await render();
      const labels = Array.from(root.querySelectorAll('label')).map(label => label.textContent);
      expect(labels.join(' ')).toContain('community.forums.form.fields.title.label');
      expect(labels.join(' ')).toContain('community.forums.form.fields.description.label');
      expect(control('title').required).toBe(true);
      expect(control('title').maxLength).toBe(FORUM_TITLE_MAX_LENGTH);
      expect(root.querySelector('.tpi-hint')?.textContent).toContain(
        'community.forums.form.fields.title.hint',
      );
    });

    it('marks invalid fields with aria-invalid and links the error with aria-describedby', async () => {
      await render();
      expect(control('title').getAttribute('aria-invalid')).toBeNull();
      await submit();
      const title = control('title');
      expect(title.getAttribute('aria-invalid')).toBe('true');
      const describedBy = title.getAttribute('aria-describedby') ?? '';
      const errorId = root.querySelector('.tpi-err')?.id ?? 'missing';
      expect(describedBy.split(' ')).toContain(errorId);
    });

    it('moves focus to the first invalid field after a failed submit', async () => {
      await render();
      await type(textarea(), 'x'.repeat(FORUM_DESCRIPTION_MAX_LENGTH + 1));
      await submit();
      await fixture.whenStable();
      expect(document.activeElement).toBe(control('title'));
    });

    it('focuses the invalid field from its summary entry', async () => {
      await render();
      await type(textarea(), 'x'.repeat(FORUM_DESCRIPTION_MAX_LENGTH + 1));
      await type(control('title'), 'Foro');
      await submit();
      const entry = summary()?.querySelector<HTMLButtonElement>('li button');
      expect(entry).toBeTruthy();
      entry?.click();
      await render();
      expect(document.activeElement).toBe(textarea());
    });

    it('does not announce the summary twice: it is not a live region of its own', async () => {
      await render();
      await submit();
      expect(summary()?.querySelector('[role="alert"], [role="status"]')).toBeNull();
    });

    it('keeps what the user typed after a failed submit', async () => {
      await render();
      await type(textarea(), 'Algo de contexto');
      await submit();
      expect(textarea().value).toBe('Algo de contexto');
    });
  });
});
