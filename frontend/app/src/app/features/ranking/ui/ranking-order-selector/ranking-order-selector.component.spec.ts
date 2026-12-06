import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';

import { GenericSelect } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { RankingOrderSelectorComponent } from './ranking-order-selector.component';

describe('RankingOrderSelectorComponent', () => {
  let fixture: ComponentFixture<RankingOrderSelectorComponent>;
  let component: RankingOrderSelectorComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [RankingOrderSelectorComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(RankingOrderSelectorComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('currentOrder', 'XP');
    fixture.detectChanges();
  });

  function selectOption(value: string): void {
    const select = fixture.debugElement.query(By.directive(GenericSelect));
    select.triggerEventHandler('valueChange', value);
    fixture.detectChanges();
  }

  it('shows the order it gets, under a short label, with short options', () => {
    const select = fixture.debugElement.query(By.directive(GenericSelect))
      .componentInstance as GenericSelect;
    const el = fixture.nativeElement as HTMLElement;

    expect(select.value()).toBe('XP');
    expect(el.textContent).toContain('Orden');
    expect(select.options().map(o => o.label)).toEqual(['XP', 'Notas']);
  });

  it('emits orderSelected when a different order is selected', () => {
    const emitted: string[] = [];
    component.orderSelected.subscribe(val => emitted.push(val));

    selectOption('SCORE');

    expect(emitted).toEqual(['SCORE']);
  });

  it('does not emit orderSelected if the same order is selected', () => {
    const emitted: string[] = [];
    component.orderSelected.subscribe(val => emitted.push(val));

    selectOption('XP');

    expect(emitted).toEqual([]);
  });
});
