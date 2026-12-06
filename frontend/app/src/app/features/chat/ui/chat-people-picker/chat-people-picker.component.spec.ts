import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChatPeoplePickerComponent, PickablePerson } from './chat-people-picker.component';

const ANA: PickablePerson = {
  userId: 'ana',
  name: 'Ana Gómez',
  role: 'STUDENT',
  courseTag: 'PIV',
};
const JOSE: PickablePerson = {
  userId: 'jose',
  name: 'José Pérez',
  role: 'STUDENT',
  courseTag: 'MAT',
};
const MARTA: PickablePerson = {
  userId: 'marta',
  name: 'Marta Ruiz',
  role: 'PROFESSOR',
  courseTag: null,
};

/** A container that binds the picker two-way, as the real caller will. */
@Component({
  standalone: true,
  imports: [ChatPeoplePickerComponent],
  template: `
    <app-chat-people-picker [people]="people" [(selected)]="picked" />
  `,
})
class HostComponent {
  readonly people = [ANA, JOSE];
  picked: ReadonlySet<string> = new Set<string>();
}

describe('ChatPeoplePickerComponent', () => {
  let fixture: ComponentFixture<ChatPeoplePickerComponent>;

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const rows = (): HTMLElement[] => Array.from(element().querySelectorAll<HTMLElement>('.person'));
  const checkbox = (row: HTMLElement): HTMLInputElement =>
    row.querySelector<HTMLInputElement>('generic-checkbox input')!;
  const search = (): HTMLInputElement => element().querySelector<HTMLInputElement>('input')!;
  const selected = (): ReadonlySet<string> => fixture.componentInstance.selected();

  /** Types into the search field and lets the component react. */
  function type(text: string): void {
    const field = search();
    field.value = text;
    field.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  }

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChatPeoplePickerComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ChatPeoplePickerComponent);
    fixture.componentRef.setInput('people', [ANA, JOSE, MARTA]);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
  });

  it('lists each person once, with the first course tag, and names their role', () => {
    fixture.componentRef.setInput('people', [ANA, JOSE, { ...ANA, courseTag: 'MAT' }]);
    fixture.detectChanges();

    expect(rows()).toHaveLength(2);
    expect(rows()[0].querySelector('.person-course')?.textContent?.trim()).toBe('PIV');
    expect(rows()[1].querySelector('.person-role')?.textContent?.trim()).toBe('Alumno');
  });

  it('searches by name without distinguishing case or accents', () => {
    type('JOSE');

    expect(rows()).toHaveLength(1);
    expect(rows()[0].textContent).toContain('José Pérez');
  });

  it('says when the search finds nobody, keeping the input on screen', () => {
    type('zzz');

    expect(rows()).toHaveLength(0);
    expect(element().querySelector('generic-empty-state')?.textContent).toContain(
      'Sin coincidencias',
    );
    expect(search()).not.toBeNull();
  });

  it('says there are no people to invite when the list comes empty', () => {
    fixture.componentRef.setInput('people', []);
    fixture.detectChanges();

    expect(rows()).toHaveLength(0);
    expect(element().querySelector('generic-empty-state')?.textContent).toContain(
      'No hay personas para invitar',
    );
  });

  it('marks and unmarks a person, writing the selection back', () => {
    checkbox(rows()[0]).click();
    fixture.detectChanges();

    expect(selected()).toEqual(new Set(['ana']));

    checkbox(rows()[0]).click();
    fixture.detectChanges();

    expect(selected()).toEqual(new Set());
  });

  it('hands the selection to the container through the model', () => {
    const host = TestBed.createComponent(HostComponent);
    host.detectChanges();
    const root = host.nativeElement as HTMLElement;
    const row = root.querySelector('.person');

    row?.querySelector<HTMLInputElement>('generic-checkbox input')?.click();
    host.detectChanges();

    expect(host.componentInstance.picked).toEqual(new Set(['ana']));
  });

  it('shows the chosen people as chips and removes one from its chip', () => {
    fixture.componentRef.setInput('selected', new Set(['ana', 'jose']));
    fixture.detectChanges();

    const chips = Array.from(element().querySelectorAll<HTMLElement>('.chip'));
    expect(chips.map(chip => chip.querySelector('.chip-name')?.textContent?.trim())).toEqual([
      'Ana Gómez',
      'José Pérez',
    ]);

    chips[1].querySelector<HTMLButtonElement>('.chip-remove')?.click();
    fixture.detectChanges();

    expect(selected()).toEqual(new Set(['ana']));
  });

  it('names the remove button after the person it takes out', () => {
    fixture.componentRef.setInput('selected', new Set(['jose']));
    fixture.detectChanges();

    expect(element().querySelector('.chip-remove')?.getAttribute('aria-label')).toBe(
      'Quitar a José Pérez',
    );
  });

  it('hides the chip row while nobody is chosen', () => {
    expect(element().querySelector('.chips')).toBeNull();
    expect(element().querySelector('.count')?.textContent?.trim()).toBe('0 seleccionados');
  });

  it('disables the people who are already in the group and says why', () => {
    fixture.componentRef.setInput('unavailable', new Set(['marta']));
    fixture.detectChanges();

    expect(checkbox(rows()[2]).disabled).toBe(true);
    expect(rows()[2].querySelector('.person-note')?.textContent?.trim()).toBe(
      'Ya está en el grupo',
    );
    expect(checkbox(rows()[0]).disabled).toBe(false);

    checkbox(rows()[2]).click();
    fixture.detectChanges();

    expect(selected()).toEqual(new Set());
  });

  it('stops at the top, disabling the people not chosen yet', () => {
    fixture.componentRef.setInput('max', 1);
    fixture.detectChanges();

    expect(element().querySelector('.count')?.textContent?.trim()).toBe('0 de 1');

    checkbox(rows()[0]).click();
    fixture.detectChanges();

    expect(selected()).toEqual(new Set(['ana']));
    expect(element().querySelector('.count')?.textContent?.trim()).toBe('1 de 1');
    expect(checkbox(rows()[0]).disabled).toBe(false);
    expect(checkbox(rows()[1]).disabled).toBe(true);
    expect(checkbox(rows()[2]).disabled).toBe(true);
  });

  it('disables everything while the container sends, including the chips', () => {
    fixture.componentRef.setInput('selected', new Set(['ana']));
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();

    expect(rows().every(row => checkbox(row).disabled)).toBe(true);
    expect(element().querySelector<HTMLButtonElement>('.chip-remove')?.disabled).toBe(true);
  });

  it('groups the checkboxes under a legend that says what they are for', () => {
    const legend = element().querySelector('fieldset legend');

    expect(legend?.textContent?.trim()).toBe('Personas para invitar');
    expect(search().getAttribute('aria-label') ?? search().id).toBeTruthy();
  });
});
