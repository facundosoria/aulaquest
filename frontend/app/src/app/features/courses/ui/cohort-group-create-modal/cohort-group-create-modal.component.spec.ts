import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortGroup } from '../../data-access/cohort-groups.models';
import { CohortGroupCreateModalComponent } from './cohort-group-create-modal.component';

const GROUP: CohortGroup = { id: 'g-1', courseCohortId: 'c-1', name: 'Comisión 2W2' };

describe('CohortGroupCreateModalComponent', () => {
  let fixture: ComponentFixture<CohortGroupCreateModalComponent>;
  let component: CohortGroupCreateModalComponent;
  let created: string[];
  let saved: string[];

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CohortGroupCreateModalComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(CohortGroupCreateModalComponent);
    component = fixture.componentInstance;
    created = [];
    saved = [];
    component.created.subscribe(name => created.push(name));
    component.saved.subscribe(name => saved.push(name));
    fixture.detectChanges();
  });

  it('starts empty and does not let an empty group be created', () => {
    expect(component.name()).toBe('');
    expect(component.validationError()).toBe('');
    expect(component.isCreateDisabled()).toBe(true);
  });

  it('creates the group with the name trimmed', () => {
    component.name.set('  Grupo práctico 1  ');

    component.submit();

    expect(created).toEqual(['Grupo práctico 1']);
    expect(saved).toEqual(['Grupo práctico 1']);
  });

  it('asks for a name when only spaces were typed', () => {
    component.name.set('   ');

    expect(component.validationError()).toBe('Ingresá un nombre para el grupo.');
    expect(component.isCreateDisabled()).toBe(true);

    component.submit();
    expect(created).toEqual([]);
  });

  it('rejects a name longer than 100 characters and accepts exactly 100', () => {
    component.name.set('a'.repeat(101));
    expect(component.validationError()).toBe('El nombre no puede superar los 100 caracteres.');
    expect(component.isCreateDisabled()).toBe(true);

    component.name.set('a'.repeat(100));
    expect(component.validationError()).toBe('');
    expect(component.isCreateDisabled()).toBe(false);
  });

  it('does not submit twice while the request is in flight', () => {
    component.name.set('el equipo del módulo');
    fixture.componentRef.setInput('submitting', true);

    expect(component.isCreateDisabled()).toBe(true);
    component.submit();

    expect(created).toEqual([]);
  });

  it('fills the name of the group being edited', () => {
    fixture.componentRef.setInput('group', GROUP);
    fixture.detectChanges();

    expect(component.name()).toBe('Comisión 2W2');
  });

  it('empties the name when it goes back to creating', () => {
    fixture.componentRef.setInput('group', GROUP);
    fixture.detectChanges();
    fixture.componentRef.setInput('group', null);
    fixture.detectChanges();

    expect(component.name()).toBe('');
  });

  it('submits from the form without reloading the page', () => {
    component.name.set('el equipo del módulo');
    const event = new SubmitEvent('submit', { cancelable: true });

    component.onSubmit(event);

    expect(event.defaultPrevented).toBe(true);
    expect(created).toEqual(['el equipo del módulo']);
  });

  it('cancels', () => {
    let cancelled = 0;
    component.cancelled.subscribe(() => cancelled++);

    component.cancelled.emit();

    expect(cancelled).toBe(1);
  });
});
