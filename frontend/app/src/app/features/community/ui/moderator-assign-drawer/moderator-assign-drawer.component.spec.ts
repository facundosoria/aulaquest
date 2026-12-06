import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericDateTimeField } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import type { AssignModeratorRequest } from '../../data-access/community.models';
import { ModeratorAssignDrawerComponent } from './moderator-assign-drawer.component';

const STUDENTS = [
  { value: 'u-1', label: 'Ana Perez' },
  { value: 'u-2', label: 'Luis Gomez' },
];

describe('ModeratorAssignDrawerComponent', () => {
  let fixture: ComponentFixture<ModeratorAssignDrawerComponent>;
  let host: HTMLElement;
  let submitted: AssignModeratorRequest[];
  let closed: number;
  let edited: number;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ModeratorAssignDrawerComponent],
      providers: [
        provideFakeI18n({ 'community.moderators.assign.studentNumber': 'Legajo {{ number }}' }),
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ModeratorAssignDrawerComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('studentOptions', STUDENTS);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();

    submitted = [];
    closed = 0;
    edited = 0;
    fixture.componentInstance.submitted.subscribe(request => submitted.push(request));
    fixture.componentInstance.closed.subscribe(() => closed++);
    fixture.componentInstance.edited.subscribe(() => edited++);
  });

  const select = (): HTMLInputElement =>
    host.querySelector<HTMLInputElement>('app-searchable-select input[role="combobox"]')!;
  const textarea = (): HTMLTextAreaElement =>
    host.querySelector<HTMLTextAreaElement>('generic-textarea textarea')!;
  const dateField = (): GenericDateTimeField =>
    fixture.debugElement.query(By.directive(GenericDateTimeField))
      .componentInstance as GenericDateTimeField;

  function button(key: string): HTMLButtonElement {
    const found = Array.from(host.querySelectorAll('button')).find(
      candidate => candidate.textContent?.trim() === key,
    );
    if (!found) throw new Error(`Button "${key}" not rendered`);
    return found;
  }

  /** Opens the list of the combobox and clicks the option with that value. */
  function pickStudent(value: string): void {
    const label = STUDENTS.find(student => student.value === value)!.label;
    select().click();
    fixture.detectChanges();
    const option = Array.from(host.querySelectorAll<HTMLElement>('[role="option"]')).find(
      // The option may carry a second line (student number or email) after the name.
      candidate => candidate.firstChild?.textContent?.trim() === label,
    );
    if (!option) throw new Error(`Student "${label}" not listed`);
    option.click();
    fixture.detectChanges();
  }

  function typeSearch(term: string): void {
    select().value = term;
    select().dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function type(text: string): void {
    textarea().value = text;
    textarea().dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function setExpiry(value: string): void {
    dateField().value.set(value);
    fixture.detectChanges();
  }

  function submit(): void {
    button('community.moderators.assign.submit').click();
    fixture.detectChanges();
  }

  const text = (): string => host.textContent ?? '';

  it('renders a drawer dialog with a visible label per field and required in text', () => {
    expect(document.querySelector('[role="dialog"]')).not.toBeNull();
    expect(text()).toContain('community.moderators.assign.title');
    expect(text()).toContain('community.moderators.assign.studentLabel');
    expect(text()).toContain('community.moderators.assign.reasonLabel');
    expect(text()).toContain('community.moderators.assign.expiresAtLabel');
    expect(text()).toContain('community.moderators.assign.requiredText');
  });

  it('shows the student required error on an empty submit and emits nothing', () => {
    submit();

    expect(text()).toContain('community.moderators.assign.errors.studentRequired');
    expect(select().getAttribute('aria-invalid')).toBe('true');
    expect(submitted).toEqual([]);
  });

  it('recomputes the error from the current values after the first attempt (no second submit)', () => {
    submit();
    expect(text()).toContain('community.moderators.assign.errors.studentRequired');

    pickStudent('u-1');

    expect(text()).not.toContain('community.moderators.assign.errors.studentRequired');
    expect(select().getAttribute('aria-invalid')).toBeNull();
  });

  it('does not show errors before the first attempt', () => {
    type('x'.repeat(1001));

    expect(text()).not.toContain('community.moderators.assign.errors.');
  });

  it('moves focus to the first invalid field after a failed submit', async () => {
    submit();
    await fixture.whenStable();

    expect(document.activeElement).toBe(select());
  });

  describe('focus after a failed save', () => {
    async function failSave(errors: Record<string, string>): Promise<void> {
      pickStudent('u-1');
      fixture.componentRef.setInput('saving', true);
      fixture.detectChanges();
      (document.activeElement as HTMLElement | null)?.blur();
      fixture.componentRef.setInput('serverErrors', errors);
      fixture.componentRef.setInput('saving', false);
      fixture.detectChanges();
      await fixture.whenStable();
    }

    it('focuses the first field with a server error', async () => {
      await failSave({
        expiresAt: 'community.errors.field.expiresAt',
        reason: 'community.errors.field.reason',
      });

      expect(document.activeElement).toBe(textarea());
    });

    it('focuses the student select when it has the server error', async () => {
      await failSave({ student: 'community.errors.field.student' });

      expect(document.activeElement).toBe(select());
    });

    it('does not steal the focus when the save ends without server errors', async () => {
      await failSave({});

      expect(document.activeElement).not.toBe(select());
      expect(document.activeElement).not.toBe(textarea());
    });

    it('does not move the focus when the user edits a field', async () => {
      await failSave({ student: 'community.errors.field.student' });
      textarea().focus();

      type('typing');
      fixture.componentRef.setInput('serverErrors', {});
      fixture.detectChanges();
      await fixture.whenStable();

      expect(document.activeElement).toBe(textarea());
    });
  });

  it('flags a reason over 1000 characters and a past expiry', () => {
    pickStudent('u-1');
    type('x'.repeat(1001));
    setExpiry('2000-01-01T10:00');
    submit();

    expect(text()).toContain('community.moderators.assign.errors.reasonTooLong');
    expect(text()).toContain('community.moderators.assign.errors.expiresAtPast');
    expect(submitted).toEqual([]);
  });

  it('opens a reassignment with the student chosen and the reason written, ready to send', () => {
    fixture.componentRef.setInput('open', false);
    fixture.detectChanges();
    fixture.componentRef.setInput('prefill', {
      student: { value: 'u-old', label: 'Bruno Gomez' },
      reason: 'Moderador del primer parcial.',
    });
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();

    expect(select().value).toBe('Bruno Gomez');
    expect(textarea().value).toBe('Moderador del primer parcial.');
    expect(text()).toContain('community.moderators.assign.reassignTitle');

    submit();
    expect(submitted).toEqual([
      { studentUserId: 'u-old', reason: 'Moderador del primer parcial.' },
    ]);
  });

  it('opens a new assignment empty after a reassignment was closed', () => {
    fixture.componentRef.setInput('prefill', {
      student: { value: 'u-old', label: 'Bruno' },
      reason: 'x',
    });
    fixture.detectChanges();
    fixture.componentRef.setInput('open', false);
    fixture.componentRef.setInput('prefill', null);
    fixture.detectChanges();
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();

    expect(select().value).toBe('');
    expect(textarea().value).toBe('');
    expect(text()).toContain('community.moderators.assign.title');
  });

  it('emits the request with only the filled optionals, ISO expiry', () => {
    pickStudent('u-2');
    submit();
    expect(submitted).toEqual([{ studentUserId: 'u-2' }]);

    type('  trusted  ');
    setExpiry('2999-01-01T10:00');
    submit();
    expect(submitted[1]).toEqual({
      studentUserId: 'u-2',
      reason: 'trusted',
      expiresAt: new Date('2999-01-01T10:00').toISOString(),
    });
  });

  it('shows server field errors until the user edits that field, and emits edited', () => {
    pickStudent('u-1');
    fixture.componentRef.setInput('serverErrors', {
      student: 'community.errors.field.student',
      expiresAt: 'community.errors.field.expiresAt',
    });
    fixture.detectChanges();
    expect(text()).toContain('community.errors.field.student');
    expect(text()).toContain('community.errors.field.expiresAt');
    const before = edited;

    pickStudent('u-2');

    expect(edited).toBeGreaterThan(before);
    expect(text()).not.toContain('community.errors.field.student');
    expect(text()).toContain('community.errors.field.expiresAt');
  });

  it('shows the action error in a danger callout and keeps what the user typed', () => {
    pickStudent('u-1');
    type('keep me');
    fixture.componentRef.setInput('actionError', 'community.errors.assign.server');
    fixture.detectChanges();

    expect(host.querySelector('generic-callout')?.textContent).toContain(
      'community.errors.assign.server',
    );
    expect(textarea().value).toBe('keep me');
    expect(select().value).toBe('Ana Perez');
  });

  describe('student search', () => {
    let searches: string[];

    beforeEach(() => {
      searches = [];
      fixture.componentInstance.studentSearch.subscribe(term => searches.push(term));
    });

    it('tells the host what was typed and keeps the options the host sent', () => {
      typeSearch('zzz');

      expect(searches).toEqual(['zzz']);
      expect(host.querySelectorAll('[role="option"]').length).toBe(2);
    });

    it('lets the host reset the search once a student is picked', () => {
      typeSearch('ana');
      searches.length = 0;

      pickStudent('u-1');

      expect(searches).toEqual(['']);
      expect(select().value).toBe('Ana Perez');
    });

    it('keeps the picked student when a new search drops it from the options', () => {
      pickStudent('u-1');
      fixture.componentRef.setInput('studentOptions', [STUDENTS[1]]);
      fixture.detectChanges();

      expect(select().value).toBe('Ana Perez');
      submit();
      expect(submitted).toEqual([{ studentUserId: 'u-1' }]);
    });

    describe('what tells two students with the same name apart', () => {
      const descriptions = (): (string | undefined)[] => {
        select().click();
        fixture.detectChanges();
        return Array.from(host.querySelectorAll('[role="option"]')).map(option =>
          option.querySelector('.option-description')?.textContent?.trim(),
        );
      };

      it('shows the student number under the name, and the email when there is none', () => {
        fixture.componentRef.setInput('studentOptions', [
          { value: 'u-1', label: 'Ana Perez', studentNumber: '45678', email: 'ana@utn.test' },
          { value: 'u-2', label: 'Ana Perez', studentNumber: null, email: 'ana2@utn.test' },
        ]);
        fixture.detectChanges();

        expect(descriptions()).toEqual(['Legajo 45678', 'ana2@utn.test']);
      });

      it('shows nothing under the name when the student has neither', () => {
        fixture.componentRef.setInput('studentOptions', [
          { value: 'u-1', label: 'Ana Perez', studentNumber: null, email: null },
        ]);
        fixture.detectChanges();

        expect(descriptions()).toEqual([undefined]);
      });

      it('keeps only the name in the field once the student is picked', () => {
        fixture.componentRef.setInput('studentOptions', [
          { value: 'u-1', label: 'Ana Perez', studentNumber: '45678', email: 'ana@utn.test' },
        ]);
        fixture.detectChanges();

        pickStudent('u-1');

        expect(select().value).toBe('Ana Perez');
      });
    });

    it('has a single search field for the student, not a second one above the picker', () => {
      expect(host.querySelectorAll('generic-input').length).toBe(0);
      expect(host.querySelectorAll('app-searchable-select').length).toBe(1);
    });
  });

  it('disables submit and swaps the label while saving, without closing', () => {
    fixture.componentRef.setInput('saving', true);
    fixture.detectChanges();

    const busy = button('community.moderators.assign.submitting');
    expect(busy.disabled).toBe(true);
    expect(closed).toBe(0);
  });

  it('cannot be closed while the assignment is being saved', () => {
    fixture.componentRef.setInput('saving', true);
    fixture.detectChanges();

    const cancel = button('community.moderators.assign.cancel');
    expect(cancel.disabled).toBe(true);
    cancel.click();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();

    expect(closed).toBe(0);
  });

  it('emits closed on cancel', () => {
    button('community.moderators.assign.cancel').click();
    fixture.detectChanges();

    expect(closed).toBe(1);
  });

  it('emits closed on Escape', () => {
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();
    expect(closed).toBe(1);
  });

  it('shows a live character counter for the reason', () => {
    type('abc');

    expect(text()).toContain('3');
    expect(text()).toContain('1000');
  });
});
