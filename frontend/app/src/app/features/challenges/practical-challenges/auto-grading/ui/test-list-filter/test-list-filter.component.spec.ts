import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it } from 'vitest';

import { GenericCheckbox, GenericDropdown, GenericSearchField } from '@2026-p4-fe/ui';

import { provideFakeI18n, spanishSubset } from '../../../../../../core/i18n/i18n-testing';
import { TestListFilterComponent } from './test-list-filter.component';

describe('TestListFilterComponent', () => {
  let fixture: ComponentFixture<TestListFilterComponent>;
  let component: TestListFilterComponent;
  let host: HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [TestListFilterComponent],
      providers: [provideFakeI18n(spanishSubset('autoGrading'))],
    });

    fixture = TestBed.createComponent(TestListFilterComponent);
    component = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  it('renders search field, checkbox, and bulk dropdown', () => {
    const search = fixture.debugElement.query(By.directive(GenericSearchField));
    const checkbox = fixture.debugElement.query(By.directive(GenericCheckbox));
    const dropdown = fixture.debugElement.query(By.directive(GenericDropdown));

    expect(search).not.toBeNull();
    expect(checkbox).not.toBeNull();
    expect(dropdown).not.toBeNull();
  });

  it('emits searchQueryChange when search field changes', () => {
    let emitted = '';
    component.searchQueryChange.subscribe(val => {
      emitted = val;
    });

    const search = fixture.debugElement.query(By.directive(GenericSearchField));
    search.triggerEventHandler('valueChange', 'calc');

    expect(emitted).toBe('calc');
  });

  it('emits onlyErrorsChange when checkbox is toggled', () => {
    let emitted = false;
    component.onlyErrorsChange.subscribe(val => {
      emitted = val;
    });

    const checkbox = fixture.debugElement.query(By.directive(GenericCheckbox));
    checkbox.triggerEventHandler('checkedChange', true);

    expect(emitted).toBe(true);
  });

  it('renders live region status only when active filtering', () => {
    let status = host.querySelector('[role="status"]');
    expect(status).toBeNull();

    fixture.componentRef.setInput('searchQuery', 'test');
    fixture.componentRef.setInput('totalCount', 10);
    fixture.componentRef.setInput('shownCount', 3);
    fixture.detectChanges();

    status = host.querySelector('[role="status"]');
    expect(status).not.toBeNull();
    expect(status?.textContent).toContain('Mostrando 3 de 10');
  });

  it('disables bulk dropdown when shown count is 0', () => {
    fixture.componentRef.setInput('shownCount', 0);
    fixture.detectChanges();

    const dropdown = fixture.debugElement.query(By.directive(GenericDropdown))
      .componentInstance as GenericDropdown;
    expect(dropdown.disabled()).toBe(true);
  });

  it('emits bulkAction when a bulk item is selected', () => {
    let action = '';
    component.bulkAction.subscribe(val => {
      action = val;
    });

    const dropdown = fixture.debugElement.query(By.directive(GenericDropdown));
    dropdown.triggerEventHandler('itemSelect', { id: 'mode', label: 'Modo' });
    expect(action).toBe('mode');

    dropdown.triggerEventHandler('itemSelect', { id: 'vis', label: 'Visibilidad' });
    expect(action).toBe('vis');
  });
});
