import { ComponentFixture, TestBed } from '@angular/core/testing';

import { elementOf } from '../../../../testing/dom.testing';
import { ManageMarketFilterComponent } from './manage-market-filter.component';

describe('ManageMarketFilterComponent', () => {
  let fixture: ComponentFixture<ManageMarketFilterComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [ManageMarketFilterComponent] });
    fixture = TestBed.createComponent(ManageMarketFilterComponent);
    fixture.componentRef.setInput('label', 'Estado');
    fixture.componentRef.setInput('options', [
      { value: 'ALL', label: 'Todas', count: 3 },
      { value: 'OPEN', label: 'Abiertas', count: 2 },
    ]);
    fixture.componentRef.setInput('value', 'ALL');
    fixture.detectChanges();
  });

  afterEach(() => TestBed.resetTestingModule());

  function chips(): HTMLButtonElement[] {
    return Array.from(elementOf(fixture).querySelectorAll<HTMLButtonElement>('button'));
  }

  it('shows its title and one pressed chip per choice, "all" included', () => {
    expect(elementOf(fixture).querySelector('.label')?.textContent).toBe('Estado');
    expect(elementOf(fixture).querySelector('[role="group"]')?.getAttribute('aria-label')).toBe(
      'Estado',
    );
    expect(
      chips().map(chip => [
        chip.textContent?.replace(/[ \t\r\n]+/g, ' ').trim(),
        chip.getAttribute('aria-pressed'),
      ]),
    ).toEqual([
      ['Todas (3)', 'true'],
      ['Abiertas (2)', 'false'],
    ]);
  });

  it('keeps a single value: picking a chip replaces it and picking it again keeps it', () => {
    chips()[1].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('OPEN');
    expect(chips()[0].getAttribute('aria-pressed')).toBe('false');

    chips()[1].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('OPEN');
  });
});
