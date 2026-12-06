import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { TEST_CATALOG, TEST_DOCUMENT } from '../../data-access/rubric-document-testing';
import { draftFromDocument } from '../../data-access/rubric-draft';
import { RubricCriteriaPanelComponent } from './rubric-criteria-panel.component';

describe('RubricCriteriaPanelComponent', () => {
  let fixture: ComponentFixture<RubricCriteriaPanelComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const draft = draftFromDocument(TEST_DOCUMENT, TEST_CATALOG);

  const render = (inputs: Record<string, unknown> = {}, language = 'JAVA'): void => {
    fixture = TestBed.createComponent(RubricCriteriaPanelComponent);
    fixture.componentRef.setInput('catalog', TEST_CATALOG);
    fixture.componentRef.setInput('language', language);
    fixture.componentRef.setInput('criteria', draft.criteria);
    fixture.componentRef.setInput('pendingPolicy', 'HOLD');
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  it('lists a collapsible group per category with how many criteria are on', () => {
    render();

    const groups = Array.from(host().querySelectorAll('generic-disclosure'));
    expect(groups.length).toBe(2);
    expect(groups[0].textContent).toContain('Funciones');
    expect(groups[0].textContent).toContain('0 de 2 activos');
  });

  it('puts the criteria introduction in contextual help beside the section title', () => {
    render();

    const title = host().querySelector('.criteria-head h3');
    const help = host().querySelector('.criteria-title app-help-hint');

    expect(title?.textContent).toContain('Criterios personalizados');
    expect(help).not.toBeNull();
    expect(host().querySelector('.criteria-intro')).toBeNull();
  });

  it('does not count a criterion the language cannot evaluate', () => {
    render({}, 'JAVASCRIPT');

    expect(fixture.componentInstance.totalCount()).toBe(2);
  });

  it('opens a group by itself when one of its criteria has a problem', () => {
    render({
      issuesByCriterion: new Map([['project_structure', [{ text: 'Falta este dato' }]]]),
    });

    const [functions, project] = fixture.componentInstance.catalog().categories;
    expect(fixture.componentInstance.isOpen(functions)).toBe(false);
    expect(fixture.componentInstance.isOpen(project)).toBe(true);
  });

  it('remembers the groups the professor opened', () => {
    render();
    const [functions] = fixture.componentInstance.catalog().categories;

    fixture.componentInstance.setOpen(functions.id, true);

    expect(fixture.componentInstance.isOpen(functions)).toBe(true);
  });

  it('says the active criteria do not count while the area weighs 0', () => {
    const on = { ...draft.criteria['short_functions'], enabled: true };
    render({ criteria: { ...draft.criteria, short_functions: on }, blockPercent: 0 });

    expect(host().textContent).toContain('pesa 0%');
  });
});
