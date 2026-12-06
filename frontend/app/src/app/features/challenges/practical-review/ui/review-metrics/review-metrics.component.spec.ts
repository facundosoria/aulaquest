import { provideSystemSettingsTesting } from '../../../../../core/config/system-settings/system-settings.testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { I18nPort } from '../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { ReviewMetricsComponent } from './review-metrics.component';

describe('ReviewMetricsComponent', () => {
  let fixture: ComponentFixture<ReviewMetricsComponent>;
  let component: ReviewMetricsComponent;
  let host: HTMLElement;
  let i18n: I18nPort;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ReviewMetricsComponent],
      providers: [provideSystemSettingsTesting(), provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ReviewMetricsComponent);
    component = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
    i18n = TestBed.inject(I18nPort);
  });

  const render = (inputs: Record<string, unknown>): void => {
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  };

  it('shows the attempt and verdict metrics in the summary', () => {
    render({
      countedScore: 90,
      effectiveScore: 80,
      originalScore: 100,
      verdict: 'PASSED',
      quality: 70,
      late: true,
      technical: 'completed',
    });

    expect(component.visibleMetrics().map(metric => metric.id)).toEqual(['attempt', 'verdict']);
    expect(host.querySelectorAll('[data-metric]').length).toBe(2);
  });

  it('shows the counted score, quality and delivery in the details', () => {
    render({
      countedScore: 90,
      effectiveScore: 80,
      originalScore: 100,
      verdict: 'PASSED',
      quality: 70,
      late: true,
      mode: 'details',
    });

    expect(component.visibleMetrics().map(metric => metric.id)).toEqual([
      'counted',
      'quality',
      'delivery',
    ]);
  });

  it('omits nonexistent technical quality while preserving delivery information', () => {
    render({ mode: 'details', showTechnicalQuality: false, quality: null, late: false });
    expect(component.visibleMetrics().map(metric => metric.id)).toEqual(['delivery']);
    expect(host.querySelector('[data-metric="quality"]')).toBeNull();
  });

  it('labels the original score when the penalized score is missing', () => {
    render({ originalScore: 100, effectiveScore: null });

    const metric = component.metrics().find(item => item.id === 'original');
    expect(metric?.value).toBe('100');
    expect(metric?.hint).toBe(i18n.t('practicalReview.metrics.original.hint'));
  });

  it('explains the retry penalty when the original score was reduced', () => {
    render({ originalScore: 100, effectiveScore: 80, mode: 'details' });

    const metric = component.metrics().find(item => item.id === 'attempt');
    expect(metric?.hint).toBe(
      i18n.t('practicalReview.metrics.attempt.penalized', { original: '100' }),
    );
  });

  it('keeps the verdict value and tone for known and unknown verdicts', () => {
    render({ verdict: 'FAILED' });
    expect(component.metrics().find(item => item.id === 'verdict')?.value).toBe(
      i18n.t('practicalReview.metrics.verdict.FAILED'),
    );

    render({ verdict: 'UNDER_REVIEW' });
    const unknown = component.metrics().find(item => item.id === 'verdict');
    expect(unknown?.value).toBe('UNDER_REVIEW');
    expect(unknown?.tone).toBe('neutral');
  });

  it('does not invent a quality when the technical feedback is missing', () => {
    render({ quality: null, technical: 'noCompile' });

    const metric = component.metrics().find(item => item.id === 'quality');
    expect(metric?.value).toBe(i18n.t('practicalReview.metrics.quality.none'));
    expect(metric?.hint).toBe(i18n.t('practicalReview.metrics.quality.noCompile'));
  });

  it('shows a loading quality while the technical feedback is pending and omits absent values', () => {
    render({ quality: null, technicalLoading: true, late: null });

    const metric = component.metrics().find(item => item.id === 'quality');
    expect(metric?.value).toBe(i18n.t('practicalReview.metrics.quality.loading'));
    expect(component.metrics().some(item => item.id === 'delivery')).toBe(false);
  });

  it('marks a late delivery', () => {
    render({ late: true });

    const metric = component.metrics().find(item => item.id === 'delivery');
    expect(metric?.value).toBe(i18n.t('practicalReview.metrics.delivery.late'));
    expect(metric?.tone).toBe('gold');
  });

  it('renders no primary metric when there is no attempt data', () => {
    render({});

    expect(component.visibleMetrics()).toEqual([]);
    expect(component.metrics().map(metric => metric.id)).toEqual(['quality']);
  });
});
