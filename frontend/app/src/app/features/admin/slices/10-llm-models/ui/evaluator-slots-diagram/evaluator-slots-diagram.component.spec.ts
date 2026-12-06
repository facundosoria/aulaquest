import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { EvaluatorSlotsDiagramComponent } from './evaluator-slots-diagram.component';

describe('EvaluatorSlotsDiagramComponent', () => {
  function render(): HTMLElement {
    TestBed.configureTestingModule({
      imports: [EvaluatorSlotsDiagramComponent],
      providers: [provideSpanishI18n()],
    });
    const fixture = TestBed.createComponent(EvaluatorSlotsDiagramComponent);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('isAnImageWithANameAndADescription', () => {
    const host = render();

    const svg = host.querySelector('svg');
    expect(svg?.getAttribute('role')).toBe('img');
    const title = svg?.querySelector('title');
    const desc = svg?.querySelector('desc');
    expect(title?.textContent).toContain('Un principal en uso y dos candidatos');
    expect(desc?.textContent).toContain('nunca ocurre en medio de un desafío');
    expect(svg?.getAttribute('aria-labelledby')).toBe(`${title?.id} ${desc?.id}`);
  });

  it('writesEveryWordFromTheDictionary', () => {
    const text = render().textContent ?? '';

    expect(text).toContain('Principal · en uso');
    expect(text).toContain('Candidato 1');
    expect(text).toContain('Nunca en medio');
    expect(text).not.toContain('admin.llm.functions.places');
  });
});
