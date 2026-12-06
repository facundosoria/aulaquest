import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { PanelDirectoryPerson } from '../../data-access/chat-panel.models';
import { ChatComposeListComponent } from './chat-compose-list.component';

const PEOPLE: readonly PanelDirectoryPerson[] = [
  { userId: 'ana', name: 'Ana Gómez', legajo: null, role: 'STUDENT' },
  { userId: 'luis', name: 'Luis Paz', legajo: null, role: 'PROFESSOR' },
];

describe('ChatComposeListComponent', () => {
  let fixture: ComponentFixture<ChatComposeListComponent>;

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const names = (): string[] =>
    Array.from(element().querySelectorAll('.compose-row')).map(row => row.textContent ?? '');

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChatComposeListComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ChatComposeListComponent);
    fixture.componentRef.setInput('people', PEOPLE);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
  });

  it('offers a way back that asks the container to close the directory', () => {
    const back = vi.fn();
    fixture.componentInstance.back.subscribe(back);

    const button = Array.from(element().querySelectorAll('button')).find(candidate =>
      candidate.textContent?.includes('Volver'),
    );
    button?.click();

    expect(button).toBeDefined();
    expect(back).toHaveBeenCalledTimes(1);
  });

  it('keeps the way back blocked while a group is being created', () => {
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();

    const button = Array.from(element().querySelectorAll('button')).find(candidate =>
      candidate.textContent?.includes('Volver'),
    );

    expect(button?.disabled).toBe(true);
  });

  it('lists every person it is given, without filtering them again by name', () => {
    expect(names()).toHaveLength(2);
    expect(names()[0]).toContain('Ana Gómez');
    expect(names()[1]).toContain('Luis Paz');
  });

  it('says it is searching, instead of "no one", while the search waits for its answer', () => {
    fixture.componentRef.setInput('people', []);
    fixture.componentRef.setInput('loading', true);
    fixture.detectChanges();

    expect(element().textContent).toContain('Buscando personas');
    expect(element().textContent).not.toContain('No hay participantes');
  });

  it('says there is no one when the search ended empty', () => {
    fixture.componentRef.setInput('people', []);
    fixture.detectChanges();

    expect(element().textContent).toContain('No hay participantes');
  });

  it('emits the chosen person to write to', () => {
    const written = vi.fn();
    fixture.componentInstance.write.subscribe(written);

    element().querySelector<HTMLButtonElement>('.compose-row button')?.click();

    expect(written).toHaveBeenCalledWith(PEOPLE[0]);
  });

  it('tells what to do before anybody is marked', () => {
    expect(element().querySelector('.compose-hint')?.textContent).toContain(
      'Seleccioná a las personas',
    );
    expect(element().querySelector('.compose-selected')).toBeNull();
  });

  it('lists the people marked apart, by name, and counts them', () => {
    const boxes = element().querySelectorAll<HTMLInputElement>(
      '.compose-row input[type="checkbox"]',
    );
    boxes[0].click();
    boxes[1].click();
    fixture.detectChanges();

    const chips = Array.from(element().querySelectorAll('.compose-chip-name')).map(chip =>
      chip.textContent?.trim(),
    );
    expect(chips).toEqual(['Ana Gómez', 'Luis Paz']);
    expect(element().querySelector('.compose-selected-title')?.textContent).toContain('2');
  });

  it('keeps a marked person listed after the search no longer returns them', () => {
    element().querySelector<HTMLInputElement>('.compose-row input[type="checkbox"]')?.click();
    fixture.componentRef.setInput('people', [PEOPLE[1]]);
    fixture.detectChanges();

    const chips = Array.from(element().querySelectorAll('.compose-chip-name')).map(chip =>
      chip.textContent?.trim(),
    );
    expect(chips).toEqual(['Ana Gómez']);
  });

  it('takes a person off the group with the button of their chip', () => {
    element().querySelector<HTMLInputElement>('.compose-row input[type="checkbox"]')?.click();
    fixture.detectChanges();

    element().querySelector<HTMLButtonElement>('.compose-chip-remove button')?.click();
    fixture.detectChanges();

    expect(element().querySelector('.compose-selected')).toBeNull();
    const box = element().querySelector<HTMLInputElement>('.compose-row input[type="checkbox"]');
    expect(box?.checked).toBe(false);
  });

  it('keeps who was marked when the list changes to the result of another search', () => {
    const created = vi.fn();
    fixture.componentInstance.create.subscribe(created);
    element().querySelector<HTMLInputElement>('.compose-row input[type="checkbox"]')?.click();
    fixture.componentRef.setInput('people', [PEOPLE[1]]);
    fixture.detectChanges();

    element().querySelector<HTMLButtonElement>('.compose-create button')?.click();
    fixture.detectChanges();
    element().querySelector<HTMLButtonElement>('.compose-name button')?.click();

    expect(created).toHaveBeenCalledWith({ title: '', memberIds: ['ana'] });
  });
});
