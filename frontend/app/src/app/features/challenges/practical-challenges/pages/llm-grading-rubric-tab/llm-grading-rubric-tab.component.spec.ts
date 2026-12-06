import { ComponentFixture, TestBed } from '@angular/core/testing';

import { Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../../core/services/toast.service';

import {
  LlmGradingRubric,
  LlmGradingRubricRequest,
} from '../../data-access/llm-grading-rubric.models';
import {
  LlmGradingRubricService,
  LlmRubricWriteError,
} from '../../data-access/llm-grading-rubric.service';
import { LlmGradingRubricTabComponent } from './llm-grading-rubric-tab.component';

describe('LlmGradingRubricTabComponent', () => {
  interface FakeResource {
    hasValue: ReturnType<typeof vi.fn>;
    value: ReturnType<typeof vi.fn>;
    error: ReturnType<typeof vi.fn>;
    reload: ReturnType<typeof vi.fn>;
    set: ReturnType<typeof vi.fn>;
  }

  const mutableResource = (initial?: unknown): FakeResource => {
    let current = initial;
    return {
      hasValue: vi.fn(() => current !== undefined),
      value: vi.fn(() => current),
      error: vi.fn((): unknown => undefined),
      reload: vi.fn(),
      set: vi.fn((value: unknown) => {
        current = value;
      }),
    };
  };

  const template: LlmGradingRubricRequest = {
    criteria: [
      {
        criterionId: 'functional_correctness',
        label: 'Functional correctness',
        description: 'Satisfy the stated requirements.',
        weight: 70,
      },
      {
        criterionId: 'code_quality',
        label: 'Code quality',
        description: 'Use clear naming and maintainable structure.',
        weight: 30,
      },
    ],
    instructionSections: [
      {
        sectionId: 'course_guidance',
        title: 'Course guidance',
        content: 'Explain each score using observed evidence.',
      },
    ],
  };

  const stored: LlmGradingRubric = {
    ...template,
    rubricVersionId: 'version-1',
    challengeId: 'challenge-1',
    rubricVersion: 2,
    promptTemplateVersion: 'practical-grading-v2',
  };

  const toast = { success: vi.fn(), warning: vi.fn(), error: vi.fn() };
  let rubricResource: FakeResource;
  let templateResource: FakeResource;
  let service: {
    templateResource: ReturnType<typeof vi.fn>;
    rubric: ReturnType<typeof vi.fn>;
    save: ReturnType<typeof vi.fn>;
  };
  let fixture: ComponentFixture<LlmGradingRubricTabComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const render = (): void => {
    fixture = TestBed.createComponent(LlmGradingRubricTabComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
  };

  beforeEach(() => {
    toast.success.mockClear();
    toast.warning.mockClear();
    toast.error.mockClear();
    rubricResource = mutableResource(null);
    templateResource = mutableResource(template);
    service = {
      templateResource: vi.fn(() => templateResource),
      rubric: vi.fn(() => rubricResource),
      save: vi.fn(() => of(stored)),
    };
    TestBed.configureTestingModule({
      providers: [
        { provide: LlmGradingRubricService, useValue: service },
        { provide: ToastService, useValue: toast },
        provideSpanishI18n(),
      ],
    });
  });

  it('starts from the editable template when the backend answers 204', () => {
    render();

    expect(fixture.componentInstance.configured()).toBe(false);
    expect(fixture.componentInstance.draft()?.criteria.length).toBe(2);
    expect(fixture.componentInstance.total()).toBe(100);
    expect(host().textContent).toContain('todavía no tiene rúbrica LLM');
    expect(host().querySelector<HTMLInputElement>('input')?.value).toBe('Functional correctness');
  });

  it('lets the teacher store the untouched template of an unconfigured challenge', () => {
    render();

    expect(fixture.componentInstance.pendingChanges()).toBe(0);
    expect(fixture.componentInstance.canSave()).toBe(true);
  });

  it('asks for the template only while the challenge has no stored rubric', () => {
    rubricResource = mutableResource(stored);
    render();

    const needed = service.templateResource.mock.calls[0]?.[0] as () => boolean;
    expect(needed()).toBe(false);
    // A stored rubric with nothing edited has nothing to save.
    expect(fixture.componentInstance.canSave()).toBe(false);
  });

  it('asks for the template when the backend answers 204', () => {
    render();

    const needed = service.templateResource.mock.calls[0]?.[0] as () => boolean;
    expect(needed()).toBe(true);
  });

  it('loads the stored rubric, its version and its private sections', () => {
    rubricResource = mutableResource(stored);

    render();

    expect(fixture.componentInstance.configured()).toBe(true);
    expect(host().textContent).toContain('Versión 2');
    expect(host().textContent).toContain('practical-grading-v2');
    expect(host().querySelector<HTMLTextAreaElement>('textarea')?.value).toBe(
      'Satisfy the stated requirements.',
    );
    expect(
      Array.from(host().querySelectorAll<HTMLInputElement>('input')).map(input => input.value),
    ).toContain('Course guidance');
  });

  it('places private instruction help beside its label and keeps the sidebar total above the AI group', () => {
    rubricResource = mutableResource(stored);

    render();

    const sections = host().querySelector('fieldset.sections');
    const legend = sections?.querySelector('legend');
    const help = sections?.querySelector(':scope > app-help-hint');
    const nav = host().querySelector('app-plan-nav .body');
    const total = nav?.querySelector('app-plan-total');
    const group = nav?.querySelector('.group');

    expect(sections?.querySelector('p.hint')).toBeNull();
    expect(legend?.textContent).toContain('Instrucciones privadas');
    expect(help).not.toBeNull();
    expect(total).not.toBeNull();
    expect(group).not.toBeNull();
    const navChildren = Array.from(nav?.children ?? []);
    expect(navChildren.findIndex(child => child === total)).toBeLessThan(
      navChildren.findIndex(child => child === group),
    );
    expect(host().querySelector('.side-bottom generic-button')).not.toBeNull();
  });

  it('places criterion removal in the criterion heading, not below its fields', () => {
    rubricResource = mutableResource(stored);

    render();

    expect(host().querySelector('.criterion-head generic-button')).not.toBeNull();
    expect(host().querySelector('.criterion-footer generic-button')).toBeNull();
  });

  it('shows the AI evaluator badge once at the public-criteria group level', () => {
    rubricResource = mutableResource(stored);

    render();

    expect(host().querySelectorAll('fieldset.criteria > generic-badge').length).toBe(1);
    expect(host().querySelectorAll('.criterion-title generic-badge').length).toBe(0);
  });

  it('reports a failed read with a retry action', () => {
    templateResource.error = vi.fn(() => new Error('down'));

    render();
    host().querySelector<HTMLButtonElement>('generic-callout button')?.click();

    expect(fixture.componentInstance.loadFailed()).toBe(true);
    expect(rubricResource.reload).toHaveBeenCalledTimes(1);
    expect(templateResource.reload).toHaveBeenCalledTimes(1);
  });

  it('blocks the save and explains it when the weights do not add up to 100', () => {
    rubricResource = mutableResource(stored);
    render();

    fixture.componentInstance.changeWeight(1, '20');
    fixture.detectChanges();

    expect(fixture.componentInstance.total()).toBe(90);
    expect(fixture.componentInstance.canSave()).toBe(false);
    expect(host().textContent).toContain('Los pesos suman 90 %');
  });

  it('blocks the save while a weight is out of range', () => {
    rubricResource = mutableResource(stored);
    render();

    fixture.componentInstance.changeWeight(1, '120');
    fixture.detectChanges();

    expect(fixture.componentInstance.messageFor('weights', 1)).toContain('entre 0.01 y 100');
    expect(fixture.componentInstance.canSave()).toBe(false);
  });

  it('saves a complete draft and confirms with a toast', () => {
    rubricResource = mutableResource(null);
    render();
    fixture.componentInstance.changeLabel(0, 'Functional correctness and edge cases');
    fixture.detectChanges();

    fixture.componentInstance.save();

    expect(service.save).toHaveBeenCalledWith('challenge-1', {
      criteria: [
        {
          criterionId: 'functional_correctness',
          label: 'Functional correctness and edge cases',
          description: 'Satisfy the stated requirements.',
          weight: 70,
        },
        {
          criterionId: 'code_quality',
          label: 'Code quality',
          description: 'Use clear naming and maintainable structure.',
          weight: 30,
        },
      ],
      instructionSections: template.instructionSections,
    });
    expect(rubricResource.set).toHaveBeenCalledWith(stored);
    expect(toast.success).toHaveBeenCalledWith(
      'Rúbrica del evaluador LLM guardada. Aplica a los intentos nuevos.',
    );
  });

  it('ignores a second save while one is in flight', () => {
    rubricResource = mutableResource(stored);
    service.save.mockReturnValue(new Observable<LlmGradingRubric>(() => undefined));
    render();
    fixture.componentInstance.changeWeight(0, '69');
    fixture.componentInstance.changeWeight(1, '31');

    fixture.componentInstance.save();
    fixture.componentInstance.save();

    expect(service.save).toHaveBeenCalledTimes(1);
    expect(fixture.componentInstance.saving()).toBe(true);
  });

  it('shows the backend detail of a rejected save', () => {
    rubricResource = mutableResource(stored);
    service.save.mockReturnValue(
      throwError(
        () =>
          new LlmRubricWriteError(400, 'invalid', {
            type: 'about:blank',
            title: 'invalid',
            detail: 'The rubric weights must total exactly 100',
            retryAfter: undefined,
          }),
      ),
    );
    render();
    fixture.componentInstance.changeWeight(0, '69');
    fixture.componentInstance.changeWeight(1, '31');

    fixture.componentInstance.save();

    expect(toast.error).toHaveBeenCalledWith(
      'No se pudo guardar la rúbrica LLM. Revisá los datos y volvé a intentar.',
      'The rubric weights must total exactly 100',
    );
    expect(fixture.componentInstance.saving()).toBe(false);
  });

  it('adds and removes criteria with unique identifiers', () => {
    rubricResource = mutableResource(stored);
    render();

    fixture.componentInstance.addCriterion();
    fixture.componentInstance.addCriterion();
    fixture.detectChanges();

    const ids = fixture.componentInstance.draft()!.criteria.map(item => item.criterionId);
    expect(ids).toEqual([
      'functional_correctness',
      'code_quality',
      'criterion_new',
      'criterion_new_2',
    ]);

    fixture.componentInstance.removeCriterion(2);
    fixture.componentInstance.removeCriterion(2);
    fixture.detectChanges();

    expect(fixture.componentInstance.draft()?.criteria.length).toBe(2);
  });

  it('adds and removes private instruction sections', () => {
    rubricResource = mutableResource(stored);
    render();

    fixture.componentInstance.addSection();
    fixture.detectChanges();

    expect(fixture.componentInstance.draft()?.sections.at(-1)).toEqual({
      sectionId: 'section_new',
      title: '',
      content: '',
    });

    fixture.componentInstance.changeSectionTitle(1, 'Partial credit');
    fixture.componentInstance.changeSectionContent(1, 'Reward what works.');
    fixture.detectChanges();
    expect(fixture.componentInstance.draft()?.sections[1].title).toBe('Partial credit');
    expect(fixture.componentInstance.draft()?.sections[1].content).toBe('Reward what works.');

    fixture.componentInstance.removeSection(1);
    fixture.detectChanges();
    expect(fixture.componentInstance.draft()?.sections.length).toBe(1);
  });

  it('asks before discarding the changes, and keeps them if the teacher cancels', () => {
    rubricResource = mutableResource(stored);
    render();
    fixture.componentInstance.changeLabel(0, 'Another name');
    fixture.detectChanges();

    fixture.componentInstance.askDiscard();

    expect(fixture.componentInstance.pending()).toEqual({ kind: 'discard' });
    expect(fixture.componentInstance.pendingChanges()).toBe(1);

    fixture.componentInstance.cancelPending();
    expect(fixture.componentInstance.pending()).toBeNull();
    expect(fixture.componentInstance.pendingChanges()).toBe(1);

    fixture.componentInstance.askDiscard();
    fixture.componentInstance.confirmPending();
    expect(fixture.componentInstance.pending()).toBeNull();
    expect(fixture.componentInstance.pendingChanges()).toBe(0);
  });

  it('asks before taking out a criterion or a section, and only does it once confirmed', () => {
    rubricResource = mutableResource(stored);
    render();
    const criteria = fixture.componentInstance.draft()!.criteria.length;
    const sections = fixture.componentInstance.draft()!.sections.length;

    fixture.componentInstance.askRemoveCriterion(0);
    expect(fixture.componentInstance.pending()).toEqual({ kind: 'criterion', index: 0 });
    expect(fixture.componentInstance.draft()?.criteria.length).toBe(criteria);
    fixture.componentInstance.confirmPending();
    expect(fixture.componentInstance.draft()?.criteria.length).toBe(criteria - 1);

    fixture.componentInstance.askRemoveSection(0);
    expect(fixture.componentInstance.pending()).toEqual({ kind: 'section', index: 0 });
    expect(fixture.componentInstance.draft()?.sections.length).toBe(sections);
    fixture.componentInstance.cancelPending();
    expect(fixture.componentInstance.draft()?.sections.length).toBe(sections);
  });

  it('asks nothing while a save is in flight', () => {
    rubricResource = mutableResource(stored);
    render();
    fixture.componentInstance.saving.set(true);

    fixture.componentInstance.askRemoveCriterion(0);
    fixture.componentInstance.askRemoveSection(0);
    fixture.componentInstance.askDiscard();

    expect(fixture.componentInstance.pending()).toBeNull();
  });

  it('counts the changed fields and discards them', () => {
    rubricResource = mutableResource(stored);
    render();

    fixture.componentInstance.changeLabel(0, 'Another name');
    fixture.componentInstance.changeWeight(0, '60');
    fixture.componentInstance.changeWeight(1, '40');
    fixture.detectChanges();
    expect(fixture.componentInstance.pendingChanges()).toBe(3);
    expect(fixture.componentInstance.canSave()).toBe(true);

    fixture.componentInstance.reset();
    fixture.detectChanges();

    expect(fixture.componentInstance.pendingChanges()).toBe(0);
    expect(fixture.componentInstance.draft()?.criteria[0].label).toBe('Functional correctness');
  });

  it('tells its container the stored version after a save', () => {
    rubricResource = mutableResource(stored);
    render();
    const emitted: LlmGradingRubric[] = [];
    fixture.componentInstance.saved.subscribe(value => emitted.push(value));
    fixture.componentInstance.changeWeight(0, '69');
    fixture.componentInstance.changeWeight(1, '31');

    fixture.componentInstance.save();

    expect(emitted).toEqual([stored]);
  });

  it('stays quiet on success and tells the caller when asked to', () => {
    rubricResource = mutableResource(stored);
    render();
    const onSettled = vi.fn();
    fixture.componentInstance.changeWeight(0, '69');
    fixture.componentInstance.changeWeight(1, '31');

    fixture.componentInstance.save(undefined, { quietSuccess: true, onSettled });

    expect(toast.success).not.toHaveBeenCalled();
    expect(onSettled).toHaveBeenCalledTimes(1);
    expect(onSettled).toHaveBeenCalledWith(true);
  });

  it('tells the caller about a rejected save and still reports it', () => {
    rubricResource = mutableResource(stored);
    service.save.mockReturnValue(throwError(() => new LlmRubricWriteError(500, 'down')));
    render();
    const onSettled = vi.fn();
    fixture.componentInstance.changeWeight(0, '69');
    fixture.componentInstance.changeWeight(1, '31');

    fixture.componentInstance.save(undefined, { quietSuccess: true, onSettled });

    expect(onSettled).toHaveBeenCalledTimes(1);
    expect(onSettled).toHaveBeenCalledWith(false);
    expect(toast.error).toHaveBeenCalledTimes(1);
  });

  it('does not tell its container anything when the save is rejected', () => {
    rubricResource = mutableResource(stored);
    service.save.mockReturnValue(throwError(() => new LlmRubricWriteError(500, 'down')));
    render();
    const emitted: LlmGradingRubric[] = [];
    fixture.componentInstance.saved.subscribe(value => emitted.push(value));
    fixture.componentInstance.changeWeight(0, '69');
    fixture.componentInstance.changeWeight(1, '31');

    fixture.componentInstance.save();

    expect(emitted).toEqual([]);
  });

  it('stores an added criterion and section with ids taken from their texts', () => {
    rubricResource = mutableResource(stored);
    render();
    fixture.componentInstance.addCriterion();
    fixture.componentInstance.changeLabel(2, 'Tests útiles');
    fixture.componentInstance.changeDescription(2, 'Cover the edge cases.');
    fixture.componentInstance.changeWeight(0, '60');
    fixture.componentInstance.changeWeight(2, '10');
    fixture.componentInstance.addSection();
    fixture.componentInstance.changeSectionTitle(1, 'Crédito parcial');
    fixture.componentInstance.changeSectionContent(1, 'Reward what works.');
    fixture.detectChanges();

    expect(fixture.componentInstance.criterionIdAt(2)).toBe('tests_utiles');
    expect(fixture.componentInstance.sectionIdAt(1)).toBe('credito_parcial');
    // The stored identifiers are internal: the teacher does not see them.
    expect(host().textContent).not.toContain('tests_utiles');
    expect(host().textContent).not.toContain('Identificador');
    // The form keeps tracking the row by its placeholder while the label is typed.
    expect(fixture.componentInstance.draft()?.criteria[2].criterionId).toBe('criterion_new');

    fixture.componentInstance.save();

    const body = service.save.mock.calls[0][1] as LlmGradingRubricRequest;
    expect(body.criteria.map(item => item.criterionId)).toEqual([
      'functional_correctness',
      'code_quality',
      'tests_utiles',
    ]);
    expect(body.instructionSections.map(item => item.sectionId)).toEqual([
      'course_guidance',
      'credito_parcial',
    ]);
  });

  it('does not count a weight written in another format as a change', () => {
    rubricResource = mutableResource(stored);
    render();

    fixture.componentInstance.changeWeight(0, '70.0');
    fixture.detectChanges();

    expect(fixture.componentInstance.pendingChanges()).toBe(0);
    expect(fixture.componentInstance.canSave()).toBe(false);
  });

  it('treats a stored rubric with no private sections as empty but valid', () => {
    rubricResource = mutableResource({ ...stored, instructionSections: [] });

    render();

    expect(fixture.componentInstance.draft()?.sections).toEqual([]);
    expect(fixture.componentInstance.canSave()).toBe(false);
  });
  describe('plan layout', () => {
    const rows = (): HTMLElement[] =>
      Array.from(host().querySelectorAll<HTMLElement>('app-plan-nav .row'));
    const article = (id: string): HTMLElement | null =>
      host().querySelector<HTMLElement>(`[data-criterion="${id}"]`);

    it('lists the criteria and the instructions row in the sidebar', () => {
      rubricResource = mutableResource(stored);
      render();

      const names = rows().map(row => row.textContent ?? '');
      expect(names.length).toBe(3);
      expect(names[0]).toContain('Functional correctness');
      expect(names[1]).toContain('Code quality');
      expect(names[2]).toContain('Instrucciones para la IA');
      expect(rows()[0].textContent).toContain('70 %');
      expect(rows()[0].getAttribute('aria-current')).toBe('true');
      expect(article('functional_correctness')?.hasAttribute('hidden')).toBe(false);
      expect(article('code_quality')?.hasAttribute('hidden')).toBe(true);
    });

    it('opens the instructions row to edit the private sections', () => {
      rubricResource = mutableResource(stored);
      render();

      rows()[2].click();
      fixture.detectChanges();
      fixture.componentInstance.changeSectionTitle(0, 'Guidance');
      fixture.detectChanges();

      const sections = host().querySelector<HTMLElement>('fieldset.sections');
      expect(sections?.hasAttribute('hidden')).toBe(false);
      expect(host().querySelector('fieldset.criteria')?.hasAttribute('hidden')).toBe(true);
      expect(fixture.componentInstance.draft()?.sections[0].title).toBe('Guidance');
    });

    it('switching the open row keeps the draft and the pending changes', () => {
      rubricResource = mutableResource(stored);
      render();
      fixture.componentInstance.changeLabel(0, 'Edited');
      fixture.detectChanges();

      rows()[1].click();
      fixture.detectChanges();

      expect(fixture.componentInstance.pendingChanges()).toBe(1);
      expect(fixture.componentInstance.draft()?.criteria[0].label).toBe('Edited');
      expect(rows()[1].getAttribute('aria-current')).toBe('true');
    });

    it('weights of 60 and 30 show Faltan 10 % and block the save, and Ajustar fixes them', () => {
      rubricResource = mutableResource(stored);
      render();
      fixture.componentInstance.changeWeight(0, '60');
      fixture.componentInstance.changeWeight(1, '30');
      fixture.detectChanges();

      const total = host().querySelector('app-plan-total');
      expect(total?.textContent).toContain('90 % de 100 %');
      expect(total?.textContent).toContain('Faltan 10 %');
      expect(fixture.componentInstance.canSave()).toBe(false);

      total?.querySelector<HTMLButtonElement>('button')?.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.draft()?.criteria.map(item => item.weight)).toEqual([
        '66.67',
        '33.33',
      ]);
      expect(fixture.componentInstance.total()).toBe(100);
      expect(host().querySelector('app-plan-total')?.textContent).not.toContain('Faltan');
    });

    describe('removing the open criterion', () => {
      const removeAt = (index: number): void => {
        document.body.appendChild(host());
        rubricResource = mutableResource({
          ...stored,
          criteria: [
            ...stored.criteria,
            { criterionId: 'tests', label: 'Tests', description: 'd', weight: 10 },
          ],
        });
        render();
        document.body.appendChild(host());
        rows()[index].click();
        fixture.detectChanges();
        fixture.componentInstance.removeCriterion(index);
        fixture.detectChanges();
      };

      it('opens the next criterion and focuses its sidebar button', () => {
        removeAt(1);

        expect(rows()[1].getAttribute('aria-current')).toBe('true');
        expect(rows()[1].textContent).toContain('Tests');
        expect(document.activeElement).toBe(rows()[1]);
      });

      it('opens the previous one when the last criterion goes', () => {
        removeAt(2);

        expect(rows()[1].getAttribute('aria-current')).toBe('true');
        expect(document.activeElement).toBe(rows()[1]);
      });

      it('falls back to the instructions row when no criterion is left', () => {
        removeAt(0);
        fixture.componentInstance.removeCriterion(0);
        fixture.componentInstance.removeCriterion(0);
        fixture.detectChanges();

        const last = rows()[rows().length - 1];
        expect(rows().length).toBe(1);
        expect(last.getAttribute('aria-current')).toBe('true');
      });
    });

    it('keeps the reason the save is blocked on screen while the instructions are open', () => {
      rubricResource = mutableResource(stored);
      render();
      fixture.componentInstance.changeWeight(0, '60');
      rows()[2].click();
      fixture.detectChanges();

      const reason = host().querySelector('.plan-main > .blocking');
      expect(reason?.textContent).toContain('90');
      expect(host().querySelector('fieldset.criteria')?.hasAttribute('hidden')).toBe(true);
      expect(rows()[0].textContent).toContain('Revisar');
      expect(rows()[1].textContent).toContain('Revisar');
      expect(fixture.componentInstance.canSave()).toBe(false);
    });

    it('selects a criterion right after it is added', () => {
      rubricResource = mutableResource(stored);
      render();

      fixture.componentInstance.addCriterion();
      fixture.detectChanges();

      expect(rows().length).toBe(4);
      expect(rows()[2].getAttribute('aria-current')).toBe('true');
      expect(rows()[2].textContent).toContain('Criterio sin nombre');
    });
  });
});
