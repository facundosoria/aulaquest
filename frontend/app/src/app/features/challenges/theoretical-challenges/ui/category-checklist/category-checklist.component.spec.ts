import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { CategoryChecklistComponent } from './category-checklist.component';

describe('CategoryChecklistComponent', () => {
  let fixture: ComponentFixture<CategoryChecklistComponent>;
  let checklist: CategoryChecklistComponent;
  let element: HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(CategoryChecklistComponent);
    checklist = fixture.componentInstance;
    element = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('options', [
      { id: 1, label: 'Angular – signals' },
      { id: 2, label: 'Lógica' },
      { id: 3, label: 'HTTP y REST' },
    ]);
    fixture.componentRef.setInput('selected', []);
    fixture.componentRef.setInput('label', 'Categoría');
    fixture.componentRef.setInput('placeholder', 'Sin categoría');
    fixture.detectChanges();
  });

  const trigger = (): string => (element.querySelector('.trigger-text')?.textContent ?? '').trim();

  it('says the placeholder while nothing is checked, and the names once some are', () => {
    expect(trigger()).toBe('Sin categoría');

    fixture.componentRef.setInput('selected', [2, 1]);
    fixture.detectChanges();

    expect(trigger()).toBe('Angular – signals, Lógica');
  });

  it('hides its visible label when a heading above it already names the field (H-07), keeping it for screen readers', () => {
    const visibleLabel = element.querySelector('.field-label')!;
    expect(visibleLabel.classList.contains('tpi-sr-only')).toBe(false);

    fixture.componentRef.setInput('showLabel', false);
    fixture.detectChanges();

    expect(visibleLabel.classList.contains('tpi-sr-only')).toBe(true);
    expect(visibleLabel.textContent?.trim()).toBe('Categoría');
  });

  it('finds a category by typing, with no regard for accents, case or dashes', () => {
    (checklist as unknown as { query: { set(value: string): void } }).query.set('logica');
    expect(
      (checklist as unknown as { visible(): { id: number }[] }).visible().map(choice => choice.id),
    ).toEqual([2]);

    (checklist as unknown as { query: { set(value: string): void } }).query.set('angular -');
    expect(
      (checklist as unknown as { visible(): { id: number }[] }).visible().map(choice => choice.id),
    ).toEqual([1]);
  });

  it('says which one was checked or unchecked', () => {
    const toggled = vi.fn();
    checklist.toggled.subscribe(toggled);

    checklist.toggled.emit({ id: 3, checked: true });

    expect(toggled).toHaveBeenCalledWith({ id: 3, checked: true });
  });
});
