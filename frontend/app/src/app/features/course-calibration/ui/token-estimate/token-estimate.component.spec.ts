import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ContextEstimate } from '../../data-access/evaluator-skills.models';
import { TokenEstimateComponent } from './token-estimate.component';

const ESTIMATE: ContextEstimate = {
  model: 'course-evaluator',
  estimated_tokens: 900,
  limit_tokens: 1000,
  components: { golden_set_cases: 700, skill_rigor: 200, other: 0 },
  exact_tokenizer: false,
  within_limit: true,
};

function render(estimate: ContextEstimate): {
  host: HTMLElement;
  component: TokenEstimateComponent;
} {
  TestBed.configureTestingModule({
    imports: [TokenEstimateComponent],
    providers: [provideFakeI18n()],
  });
  const fixture = TestBed.createComponent(TokenEstimateComponent);
  fixture.componentRef.setInput('estimate', estimate);
  fixture.componentRef.setInput('skillNames', { rigor: 'Rigor' });
  fixture.detectChanges();
  return { host: fixture.nativeElement as HTMLElement, component: fixture.componentInstance };
}

describe('TokenEstimateComponent', () => {
  it('labelsEachComponentAndWarnsCloseToTheLimit', () => {
    const { host, component } = render(ESTIMATE);

    expect(component.tone()).toBe('warning');
    expect(component.percent()).toBe(90);
    expect(component.lines().map(line => line.key)).toEqual([
      'golden_set_cases',
      'skill_rigor',
      'other',
    ]);
    expect(component.lines()[2].label).toBe('common.unknownValue');
    expect(host.textContent).toContain('courses.calibration.context.estimate.cases');
    expect(host.textContent).toContain('courses.calibration.context.estimate.skill');
    expect(host.textContent).toContain('courses.calibration.context.estimate.warning');
    expect(host.textContent).toContain('courses.calibration.context.estimate.approximate');
  });

  it('stopsTheBarAtTheLimitAndSaysItIsExceeded', () => {
    const { host, component } = render({
      ...ESTIMATE,
      estimated_tokens: 1500,
      within_limit: false,
      exact_tokenizer: true,
    });

    expect(component.tone()).toBe('danger');
    expect(component.percent()).toBe(100);
    expect(host.textContent).toContain('courses.calibration.context.estimate.exceeded');
    expect(host.textContent).not.toContain('courses.calibration.context.estimate.approximate');
  });

  it('showsNoCalloutWithinTheLimit', () => {
    const { host, component } = render({ ...ESTIMATE, estimated_tokens: 100 });

    expect(component.tone()).toBe('success');
    expect(host.textContent).not.toContain('courses.calibration.context.estimate.warning');
    expect(host.textContent).not.toContain('courses.calibration.context.estimate.exceeded');
  });
});
