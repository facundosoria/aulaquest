import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PickablePerson } from '../chat-people-picker/chat-people-picker.component';
import { ChatNewGroupComponent } from './chat-new-group.component';

const PEOPLE: readonly PickablePerson[] = [
  { userId: 'ana', name: 'Ana Gómez', role: 'STUDENT', courseTag: 'PIV' },
  { userId: 'bruno', name: 'Bruno Díaz', role: 'STUDENT', courseTag: 'PIV' },
];

describe('ChatNewGroupComponent', () => {
  let fixture: ComponentFixture<ChatNewGroupComponent>;

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const createButton = (): HTMLButtonElement | null =>
    element().querySelector<HTMLButtonElement>('.new-group-create button');

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChatNewGroupComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ChatNewGroupComponent);
    fixture.componentRef.setInput('people', PEOPLE);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
  });

  it('does not create a group until somebody is chosen', () => {
    expect(createButton()?.disabled).toBe(true);
    expect(createButton()?.textContent).toContain('Crear e invitar (0)');

    fixture.componentInstance.selected.set(new Set(['ana']));
    fixture.detectChanges();

    expect(createButton()?.disabled).toBe(false);
    expect(createButton()?.textContent).toContain('Crear e invitar (1)');
  });

  it('asks to create the group with the trimmed name and the people chosen', () => {
    const created = vi.fn();
    fixture.componentInstance.create.subscribe(created);
    fixture.componentInstance.name.set('  Estudio  ');
    fixture.componentInstance.selected.set(new Set(['ana', 'bruno']));
    fixture.detectChanges();

    fixture.componentInstance.submit();

    expect(created).toHaveBeenCalledWith({ title: 'Estudio', memberIds: ['ana', 'bruno'] });
  });

  it('waits while the group is being created', () => {
    const created = vi.fn();
    fixture.componentInstance.create.subscribe(created);
    fixture.componentInstance.selected.set(new Set(['ana']));
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();

    fixture.componentInstance.submit();

    expect(createButton()?.disabled).toBe(true);
    expect(created).not.toHaveBeenCalled();
  });

  it('shows why the last attempt failed', () => {
    fixture.componentRef.setInput('error', 'No podés invitar a alguien con quien hay un bloqueo.');
    fixture.detectChanges();

    expect(element().textContent).toContain('No podés invitar a alguien con quien hay un bloqueo.');
  });

  it('gives the form up on cancel', () => {
    const cancelled = vi.fn();
    fixture.componentInstance.cancelled.subscribe(cancelled);

    element().querySelector<HTMLButtonElement>('.new-group-actions button')?.click();

    expect(cancelled).toHaveBeenCalledTimes(1);
  });
});
