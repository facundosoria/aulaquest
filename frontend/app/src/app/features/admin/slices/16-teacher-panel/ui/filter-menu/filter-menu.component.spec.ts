import { ComponentFixture, TestBed } from '@angular/core/testing';

import { GenericMenuItem } from '@2026-p4-fe/ui';

import { TeacherPanelFilterMenuComponent } from './filter-menu.component';

const OPTIONS: GenericMenuItem[] = [
  { id: 'ALL', label: 'Todos (32)' },
  { id: 'RED', label: '🔴 Riesgo alto (4)' },
  { id: 'YELLOW', label: '🟡 Riesgo medio (8)' },
  { id: 'GREEN', label: '🟢 Riesgo bajo (20)' },
];

describe('TeacherPanelFilterMenuComponent', () => {
  let fixture: ComponentFixture<TeacherPanelFilterMenuComponent>;
  let chosen: string[];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TeacherPanelFilterMenuComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(TeacherPanelFilterMenuComponent);
    chosen = [];
    fixture.componentInstance.chosen.subscribe(id => chosen.push(id));
    fixture.componentRef.setInput('label', 'Riesgo');
    fixture.componentRef.setInput('options', OPTIONS);
    fixture.detectChanges();
  });

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  const select = (): HTMLSelectElement => {
    const control = element().querySelector<HTMLSelectElement>('generic-select select');
    if (!control) {
      throw new Error('The kit select was not rendered');
    }
    return control;
  };

  const optionTexts = (): string[] =>
    Array.from(select().options, option => option.textContent?.trim() ?? '');

  /** As a browser does when the user picks an option. */
  function choose(value: string): void {
    select().value = value;
    select().dispatchEvent(new Event('change'));
    fixture.detectChanges();
  }

  it('should be a select with a visible label that names what it filters', () => {
    expect(element().querySelector('generic-select label')?.textContent?.trim()).toBe('Riesgo');
    expect(element().querySelector('[aria-haspopup="menu"]')).toBeNull();
  });

  it('should use the label it is given, so the same select can filter something else', () => {
    fixture.componentRef.setInput('label', 'Evolución');
    fixture.detectChanges();

    expect(element().querySelector('generic-select label')?.textContent?.trim()).toBe('Evolución');
  });

  it('should list every choice, everyone first', () => {
    expect(optionTexts()).toEqual([
      'Todos (32)',
      '🔴 Riesgo alto (4)',
      '🟡 Riesgo medio (8)',
      '🟢 Riesgo bajo (20)',
    ]);
  });

  it('should show the choice in force as the selected option', () => {
    fixture.componentRef.setInput('selected', 'YELLOW');
    fixture.detectChanges();

    expect(select().value).toBe('YELLOW');
  });

  it('should emit the id of the choice the user makes', () => {
    choose('YELLOW');

    expect(chosen).toEqual(['YELLOW']);
  });

  it('should emit the first id when the user picks the first option', () => {
    fixture.componentRef.setInput('selected', 'RED');
    fixture.detectChanges();

    choose('ALL');

    expect(chosen).toEqual(['ALL']);
  });

  it('should fall back to everyone when the choice is not among the options', () => {
    fixture.componentRef.setInput('selected', 'WORSENED');
    fixture.detectChanges();

    expect(fixture.componentInstance.value()).toBe('ALL');
    expect(optionTexts().length).toBe(4);
  });

  it('should follow the counts when the options change', () => {
    fixture.componentRef.setInput('selected', 'RED');
    fixture.detectChanges();

    fixture.componentRef.setInput('options', [
      { id: 'ALL', label: 'Todos (5)' },
      { id: 'RED', label: 'Riesgo alto (1)' },
    ]);
    fixture.detectChanges();

    expect(optionTexts()).toEqual(['Todos (5)', 'Riesgo alto (1)']);
    expect(fixture.componentInstance.value()).toBe('RED');
  });

  it('should leave the choice to its parent: picking an option only emits it', () => {
    choose('RED');

    expect(chosen).toEqual(['RED']);
    expect(fixture.componentInstance.value()).toBe('ALL');
  });
});
