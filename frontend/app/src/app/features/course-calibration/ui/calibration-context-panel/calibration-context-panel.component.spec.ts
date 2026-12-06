import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, Mock, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import {
  FakeResource,
  fakeResource,
} from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { GoldenSetDetail } from '../../data-access/calibration.models';
import { CourseGoldenSetsService } from '../../data-access/course-calibration-api';
import { CourseEvaluatorSkillsService } from '../../data-access/evaluator-skills-api';
import { ContextEstimate, EvaluatorSkill } from '../../data-access/evaluator-skills.models';
import {
  CalibrationContextPanelComponent,
  casesText,
  ESTIMATE_DEBOUNCE_MS,
} from './calibration-context-panel.component';

const skill = (key: string, name: string, active: boolean): EvaluatorSkill => ({
  skill_key: key,
  skill_version_id: `version-${key}`,
  name,
  description: `Descripción de ${name}`,
  is_active: active,
});

const DETAIL: GoldenSetDetail = {
  id: 'g1',
  family_id: 'f1',
  name: 'Banco',
  version: 1,
  state: 'PUBLISHED',
  cases: [
    {
      id: 'case-1',
      order: 0,
      reference_scores: {},
      transcript: [
        { role: 'STUDENT', content: 'hola', position: 0 },
        { role: 'TUTOR', content: '¿qué probaste?', position: 1 },
      ],
    },
    { id: 'case-2', order: 1, reference_scores: {}, transcript: [] },
  ],
};

const ESTIMATE: ContextEstimate = {
  model: 'course-evaluator',
  estimated_tokens: 120,
  limit_tokens: 8192,
  components: { golden_set_cases: 100, skill_rigor: 20 },
  exact_tokenizer: false,
  within_limit: true,
};

describe('CalibrationContextPanelComponent', () => {
  let fixture: ComponentFixture<CalibrationContextPanelComponent>;
  let component: CalibrationContextPanelComponent;
  let skills: FakeResource<EvaluatorSkill[] | undefined>;
  let api: { courseSkillsResource: Mock; saveCourseSkills: Mock; content: Mock; estimate: Mock };
  let detail: Mock;
  let toast: { success: Mock };

  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  function render(goldenSetId = 'g1', list?: EvaluatorSkill[]): HTMLElement {
    skills = fakeResource<EvaluatorSkill[] | undefined>(
      list ?? [skill('rigor', 'Rigor', true), skill('ayuda', 'Ayuda', false)],
    );
    api = {
      courseSkillsResource: vi.fn(() => skills),
      saveCourseSkills: vi.fn(() => of([])),
      content: vi.fn((chosen: EvaluatorSkill) =>
        of({
          skill_key: chosen.skill_key,
          name: chosen.name,
          system_instruction: `texto ${chosen.skill_key}`,
          version: 1,
        }),
      ),
      estimate: vi.fn(() => of(ESTIMATE)),
    };
    detail = vi.fn(() => of(DETAIL));
    toast = { success: vi.fn() };
    TestBed.configureTestingModule({
      imports: [CalibrationContextPanelComponent],
      providers: [
        provideFakeI18n(),
        { provide: CourseEvaluatorSkillsService, useValue: api },
        { provide: CourseGoldenSetsService, useValue: { detail } },
        { provide: ToastService, useValue: toast },
      ],
    });
    fixture = TestBed.createComponent(CalibrationContextPanelComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.componentRef.setInput('goldenSetId', goldenSetId);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function settle(): void {
    TestBed.tick();
    vi.advanceTimersByTime(ESTIMATE_DEBOUNCE_MS);
    fixture.detectChanges();
  }

  it('startsFromTheSavedSkillsAndOnlyOffersToSaveAChange', () => {
    const host = render();

    expect([...component.selected()]).toEqual(['rigor']);
    expect(component.sortedSkills().map(item => item.name)).toEqual(['Ayuda', 'Rigor']);
    expect(component.dirty()).toBe(false);
    expect(host.textContent).not.toContain('courses.calibration.context.skills.save');

    component.toggle('ayuda', true);
    fixture.detectChanges();
    expect(component.dirty()).toBe(true);
    expect(host.textContent).toContain('courses.calibration.context.skills.unsaved');

    component.discard();
    expect(component.dirty()).toBe(false);
  });

  it('putsTheGhostDiscardOnTheLeftOfTheSave', () => {
    const host = render();
    component.toggle('ayuda', true);
    fixture.detectChanges();

    const actions = Array.from(host.querySelectorAll<HTMLButtonElement>('.actions button'));
    const discard = actions.find(item => item.textContent?.trim().endsWith('skills.discard'));
    const save = actions.find(item => item.textContent?.trim().endsWith('skills.save'));

    expect(actions).toHaveLength(2);
    expect(discard?.classList.contains('tpi-btn-ghost')).toBe(true);
    expect(discard?.compareDocumentPosition(save!)).toBe(Node.DOCUMENT_POSITION_FOLLOWING);
  });

  it('estimatesTheCasesAndTheCheckedSkillsAfterAPause', () => {
    const host = render();
    expect(component.estimateState().status).toBe('loading');
    expect(api.estimate).not.toHaveBeenCalled();

    settle();

    expect(detail).toHaveBeenCalledWith('c1', 'g1');
    expect(api.estimate).toHaveBeenCalledWith({
      golden_set_cases: 'STUDENT: hola\nTUTOR: ¿qué probaste?\n\n',
      skill_rigor: 'texto rigor',
    });
    expect(component.estimate()).toEqual(ESTIMATE);
    expect(host.querySelector('app-token-estimate')).not.toBeNull();
  });

  it('readsEachTextOnceWhenTheSelectionChanges', () => {
    render();
    settle();

    component.toggle('ayuda', true);
    settle();

    expect(detail).toHaveBeenCalledTimes(1);
    expect(api.content.mock.calls.map(call => (call[0] as EvaluatorSkill).skill_key)).toEqual([
      'rigor',
      'ayuda',
    ]);
    expect(api.estimate).toHaveBeenLastCalledWith(
      expect.objectContaining({ skill_ayuda: 'texto ayuda', skill_rigor: 'texto rigor' }),
    );
  });

  it('aFailedEstimateWarnsWithoutBlockingAndCanBeAskedAgain', () => {
    const host = render();
    api.estimate.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
    settle();

    expect(component.estimateState().status).toBe('error');
    expect(host.textContent).toContain('courses.calibration.context.estimate.error');

    component.retryEstimate();
    settle();
    expect(component.estimateState().status).toBe('ready');
  });

  it('staysIdleWithoutAGoldenSet', () => {
    render('');
    settle();

    expect(component.estimateState().status).toBe('idle');
    expect(api.estimate).not.toHaveBeenCalled();
  });

  it('savesTheSelectedSkillsWithTheirVersionsAndReloadsTheCourseSkills', () => {
    render();
    component.toggle('ayuda', true);

    component.save();

    const [courseId, saved] = api.saveCourseSkills.mock.calls[0] as [string, EvaluatorSkill[]];
    expect(courseId).toBe('c1');
    expect(saved.map(item => item.skill_version_id)).toEqual(['version-rigor', 'version-ayuda']);
    expect(toast.success).toHaveBeenCalledWith('courses.calibration.context.skills.saved');
    expect(skills.reload).toHaveBeenCalled();
    expect(component.saving()).toBe(false);
  });

  it('preserves attached order and appends newly selected skills in selection order', () => {
    render('', [skill('b', 'Beta', true), skill('a', 'Alpha', true), skill('c', 'Charlie', false)]);
    component.toggle('b', false);
    component.toggle('b', true);
    component.toggle('c', true);
    component.save();
    const saved = api.saveCourseSkills.mock.calls[0][1] as EvaluatorSkill[];
    expect(saved.map(item => item.skill_key)).toEqual(['b', 'a', 'c']);
  });

  it.each([404, 409])('explainsASkillVersionThatIsGoneOrCannotBeUsed (%i)', status => {
    render();
    component.toggle('ayuda', true);
    api.saveCourseSkills.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status, error: { code: 'ANY' } })),
    );

    component.save();

    expect(component.saveError()).toBe('courses.calibration.context.skills.unknown');
    expect(skills.reload).toHaveBeenCalled();
  });

  it('anyOtherSaveFailureIsGenericAndKeepsTheSelection', () => {
    render();
    component.toggle('ayuda', true);
    api.saveCourseSkills.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 500 })),
    );

    component.save();

    expect(component.saveError()).toBe('courses.calibration.errors.generic');
    expect(component.dirty()).toBe(true);
    expect(skills.reload).not.toHaveBeenCalled();
  });

  it('doesNothingWhenThereIsNothingToSave', () => {
    render();

    component.save();

    expect(api.saveCourseSkills).not.toHaveBeenCalled();
  });

  it('showsTheEmptyAndErrorStates', () => {
    const host = render('g1', []);
    expect(host.textContent).toContain('courses.calibration.context.skills.empty');

    skills.value.set(undefined);
    skills.error.set(new HttpErrorResponse({ status: 500 }));
    fixture.detectChanges();
    expect(host.textContent).toContain('courses.calibration.context.skills.loadError');
  });

  it('joinsTheTranscriptsOfEveryCase', () => {
    expect(casesText(DETAIL)).toBe('STUDENT: hola\nTUTOR: ¿qué probaste?\n\n');
    expect(casesText({ ...DETAIL, cases: [] })).toBe('');
  });
});
