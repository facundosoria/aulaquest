import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AttendanceStatus } from '../../../data-access/attendance/attendance.models';
import {
  AttendanceStatusEdit,
  AttendanceStatusesEditorComponent,
} from './attendance-statuses-editor.component';

describe('AttendanceStatusesEditorComponent', () => {
  let fixture: ComponentFixture<AttendanceStatusesEditorComponent>;
  let component: AttendanceStatusesEditorComponent;

  const mockStatuses: AttendanceStatus[] = [
    {
      id: 'stat-present',
      code: 'PRESENT',
      name: 'Presente',
      letter: 'P',
      color: 'GREEN',
      value: 1,
      systemDefined: true,
      active: true,
      sortOrder: 0,
    },
    {
      id: 'stat-absent',
      code: 'ABSENT',
      name: 'Ausente',
      letter: 'A',
      color: 'RED',
      value: 0,
      systemDefined: true,
      active: true,
      sortOrder: 1,
    },
    {
      id: 'stat-custom',
      code: 'REMOTE',
      name: 'Remoto',
      letter: 'R',
      color: 'BLUE',
      value: 1,
      systemDefined: false,
      active: true,
      sortOrder: 2,
    },
  ];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AttendanceStatusesEditorComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(AttendanceStatusesEditorComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('statuses', mockStatuses);
    fixture.detectChanges();
  });

  it('renders generic-table with rows populated from statuses', () => {
    expect(asProtected(component).rows().length).toBe(3);
    expect(asProtected(component).columns().length).toBe(5);
  });

  interface ProtectedStatusesEditor {
    rows(): readonly unknown[];
    columns(): readonly unknown[];
    isSystem(id: string): boolean;
    fieldValue(id: string, field: string): string;
    colorOf(id: string): string;
    onActive(id: string, active: boolean): void;
  }

  function asProtected(target: AttendanceStatusesEditorComponent): ProtectedStatusesEditor {
    return target as unknown as ProtectedStatusesEditor;
  }

  it('identifies system statuses accurately', () => {
    expect(asProtected(component).isSystem('stat-present')).toBe(true);
    expect(asProtected(component).isSystem('stat-custom')).toBe(false);
  });

  it('retrieves default field values and colors for each status row', () => {
    expect(asProtected(component).fieldValue('stat-present', 'name')).toBe('Presente');
    expect(asProtected(component).fieldValue('stat-present', 'letter')).toBe('P');
    expect(asProtected(component).colorOf('stat-present')).toBe('GREEN');
    expect(asProtected(component).colorOf('stat-custom')).toBe('BLUE');
  });

  it('emits edit event when active is toggled', () => {
    let emittedEdit: AttendanceStatusEdit | undefined;
    component.edit.subscribe(e => (emittedEdit = e));

    asProtected(component).onActive('stat-custom', false);
    expect(emittedEdit).toEqual({
      statusId: 'stat-custom',
      changes: { active: false },
    });
  });

  it('emits remove event when remove button is clicked', () => {
    let removedId = '';
    component.remove.subscribe(id => (removedId = id));

    component.remove.emit('stat-custom');
    expect(removedId).toBe('stat-custom');
  });

  it('does not emit when the active state did not change', () => {
    const edits: AttendanceStatusEdit[] = [];
    component.edit.subscribe(e => edits.push(e));

    asProtected(component).onActive('stat-custom', true);

    expect(edits).toEqual([]);
  });

  describe('typing a name or a letter', () => {
    let edits: AttendanceStatusEdit[];

    beforeEach(() => {
      vi.useFakeTimers();
      edits = [];
      component.edit.subscribe(e => edits.push(e));
    });

    afterEach(() => vi.useRealTimers());

    /** Types into a field and lets the save delay pass, as a pause of the professor. */
    function type(id: string, field: 'name' | 'letter', text: string): void {
      editor().onText(id, field, text);
      vi.advanceTimersByTime(600);
    }

    function editor(): ProtectedTypingEditor {
      return component as unknown as ProtectedTypingEditor;
    }

    interface ProtectedTypingEditor {
      onText(id: string, field: 'name' | 'letter', text: string): void;
      fieldValue(id: string, field: string): string;
      errorOf(id: string, field: string): string;
    }

    it('saves only once the professor stops typing, with the last text trimmed', () => {
      editor().onText('stat-custom', 'name', 'Remo');
      vi.advanceTimersByTime(300);
      editor().onText('stat-custom', 'name', ' Remota ');
      expect(editor().fieldValue('stat-custom', 'name')).toBe(' Remota ');
      expect(edits).toEqual([]);

      vi.advanceTimersByTime(600);

      expect(edits).toEqual([{ statusId: 'stat-custom', changes: { name: 'Remota' } }]);
    });

    it('turns the letter into a capital before saving it', () => {
      type('stat-custom', 'letter', 'v');

      expect(edits).toEqual([{ statusId: 'stat-custom', changes: { letter: 'V' } }]);
    });

    it('does not save a text that ends up equal to the saved one', () => {
      type('stat-custom', 'name', 'Remoto ');

      expect(edits).toEqual([]);
      expect(editor().fieldValue('stat-custom', 'name')).toBe('Remoto');
    });

    it('refuses an empty name and keeps what was typed', () => {
      type('stat-custom', 'name', '   ');

      expect(edits).toEqual([]);
      expect(editor().errorOf('stat-custom', 'name')).toBe('El nombre no puede quedar vacío.');
      expect(editor().fieldValue('stat-custom', 'name')).toBe('   ');
    });

    it('refuses a letter that is not a single letter', () => {
      type('stat-custom', 'letter', '1');

      expect(edits).toEqual([]);
      expect(editor().errorOf('stat-custom', 'letter')).toBe(
        'La letra debe ser una sola letra de la A a la Z.',
      );
    });

    it('refuses a letter another active status already uses, naming it', () => {
      type('stat-custom', 'letter', 'p');

      expect(edits).toEqual([]);
      expect(editor().errorOf('stat-custom', 'letter')).toBe(
        'La letra P ya la usa «Presente». Elegí otra.',
      );
    });

    it('clears the error once a valid letter is typed', () => {
      type('stat-custom', 'letter', 'p');
      type('stat-custom', 'letter', 'x');

      expect(editor().errorOf('stat-custom', 'letter')).toBe('');
      expect(edits).toEqual([{ statusId: 'stat-custom', changes: { letter: 'X' } }]);
    });

    it('shows the message the server sent for a field', () => {
      fixture.componentRef.setInput('serverErrors', {
        'stat-custom': { name: 'Ya existe un estado con ese nombre.' },
      });

      expect(editor().errorOf('stat-custom', 'name')).toBe('Ya existe un estado con ese nombre.');
      expect(editor().errorOf('stat-custom', 'letter')).toBe('');
    });
  });
});
