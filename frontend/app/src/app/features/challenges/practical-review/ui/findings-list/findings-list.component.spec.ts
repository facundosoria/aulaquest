import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { FeedbackItem } from '../../data-access/attempt-feedback.models';
import { groupFindings } from '../../data-access/attempt-feedback.rules';
import { FindingsListComponent } from './findings-list.component';

describe('FindingsListComponent', () => {
  let fixture: ComponentFixture<FindingsListComponent>;
  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const passed: FeedbackItem = {
    severity: 'INFO',
    dimension: 'CORRECTNESS',
    code: 'PRACTICAL_FEEDBACK_ALL_CASES_PASSED',
    params: { total: 1 },
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [FindingsListComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(FindingsListComponent);
  });

  const render = (items: FeedbackItem[]): void => {
    fixture.componentRef.setInput(
      'groups',
      groupFindings({ attemptId: 'a1', status: 'COMPLETED', quality: 100, feedbackItems: items }),
    );
    fixture.detectChanges();
  };

  it('presents a single passing case as an explained summary without nested headings or counts', () => {
    render([passed]);
    expect(root().querySelector('generic-callout')).not.toBeNull();
    expect(root().textContent).toContain('El caso de prueba registrado aprobó');
    expect(root().textContent).toContain('no es una revisión docente ni una nota adicional');
    expect(root().querySelector('.group-title')).toBeNull();
    expect(root().querySelector('.bucket-title')).toBeNull();
    expect(root().querySelector('.count')).toBeNull();
  });

  it('preserves the reported case count when more than one test passed', () => {
    render([{ ...passed, params: { total: 3 } }]);
    expect(root().textContent).toContain('Pasaste los 3 casos de prueba');
  });

  it('keeps errors and warnings visible alongside a passing-test result', () => {
    render([
      passed,
      { severity: 'WARNING', dimension: 'STYLE', message: 'An unused variable was found.' },
    ]);
    expect(root().querySelector('generic-callout')).toBeNull();
    expect(root().textContent).toContain('An unused variable was found.');
    expect(root().querySelector('.bucket-title')).not.toBeNull();
  });

  it('does not turn unknown historical feedback into a passing result', () => {
    render([{ severity: 'INFO', message: 'Historical feedback.' }]);
    expect(root().querySelector('generic-callout')).toBeNull();
    expect(root().textContent).toContain('Historical feedback.');
  });

  it('retains the supported performance suggestion when rendering a known code', () => {
    render([
      {
        severity: 'WARNING',
        dimension: 'PERFORMANCE',
        code: 'PRACTICAL_FEEDBACK_PERFORMANCE',
        params: { score: 70, averageMs: 15 },
      },
    ]);
    expect(root().textContent).toContain('bucles o cálculos repetidos');
  });
});
