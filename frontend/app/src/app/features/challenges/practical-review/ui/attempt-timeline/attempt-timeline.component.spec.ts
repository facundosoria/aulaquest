import { SystemSettingsService } from '../../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../../core/config/system-settings/system-settings.testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { I18nPort } from '../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { ChallengeAttempt } from '../../data-access/attempt-feedback.models';
import { AttemptTimelineComponent } from './attempt-timeline.component';

const attempt = (overrides: Partial<ChallengeAttempt>): ChallengeAttempt => ({
  attemptId: 'attempt-1',
  attemptNumber: 1,
  status: 'STARTED',
  startedAt: '2026-10-01T10:00:00Z',
  completedAt: null,
  score: null,
  effectiveScore: null,
  verdict: null,
  closureReason: null,
  late: false,
  ...overrides,
});

describe('AttemptTimelineComponent', () => {
  let fixture: ComponentFixture<AttemptTimelineComponent>;
  let component: AttemptTimelineComponent;
  let host: HTMLElement;
  let i18n: I18nPort;
  let settings = createSystemSettingsStub();

  const attempts = [
    attempt({
      attemptId: 'attempt-1',
      attemptNumber: 1,
      status: 'COMPLETED',
      completedAt: '2026-10-02T10:00:00Z',
      effectiveScore: 45.5,
      verdict: 'FAILED',
    }),
    attempt({
      attemptId: 'attempt-2',
      attemptNumber: 2,
      status: 'COMPLETED',
      completedAt: '2026-10-03T10:00:00Z',
      effectiveScore: 87.5,
      verdict: 'PASSED',
    }),
    attempt({ attemptId: 'attempt-3', attemptNumber: null, status: 'STARTED' }),
  ];

  beforeEach(async () => {
    settings = createSystemSettingsStub();
    await TestBed.configureTestingModule({
      imports: [AttemptTimelineComponent],
      providers: [
        { provide: SystemSettingsService, useValue: settings },
        provideSpanishI18n(),
        provideRouter([]),
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(AttemptTimelineComponent);
    component = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
    i18n = TestBed.inject(I18nPort);

    fixture.componentRef.setInput('attempts', attempts);
    fixture.componentRef.setInput('currentId', 'attempt-2');
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.detectChanges();
  });

  it('maps every attempt with its current flag, score, date and state', () => {
    const entries = component.entries();

    expect(entries.length).toBe(3);
    expect(entries[0].current).toBe(false);
    expect(entries[1].current).toBe(true);
    expect(entries[0].score).toBe('45,5');
    expect(entries[1].score).toBe('87,5');
    expect(entries[0].date).toBe('02/10/2026 07:00');
    expect(entries[0].stateKey).toBe('submissionTracking.states.notPassed');
    expect(entries[1].stateKey).toBe('submissionTracking.states.passed');
    expect(entries[2].stateKey).toBe('submissionTracking.states.solving');
  });

  it('reacts to system zone, pattern and number locale without changing the UI language', () => {
    fixture.componentRef.setInput('attempts', [
      attempt({
        attemptId: 'attempt-2',
        startedAt: '2026-10-02T01:30:00Z',
        effectiveScore: 1234.567,
      }),
    ]);
    fixture.detectChanges();
    expect(component.entries()[0].date).toBe('01/10/2026 22:30');
    expect(component.entries()[0].score).toBe('1.234,57');

    settings.settings.update(current => ({
      ...current,
      timeZone: 'UTC',
      dateTimeFormat: 'yyyy-MM-dd HH:mm',
      numberLocale: 'en-US',
    }));
    fixture.detectChanges();

    expect(component.entries()[0].date).toBe('2026-10-02 01:30');
    expect(component.entries()[0].score).toBe('1,234.57');
    expect(host.textContent).toContain('2026-10-02 01:30');
    expect(host.textContent).toContain('1,234.57');
    expect(i18n.lang()).toBe('es');
  });

  it('locates the current attempt and exposes the previous and next entries', () => {
    expect(component.currentIndex()).toBe(1);
    expect(component.selectedEntry()?.attempt.attemptId).toBe('attempt-2');
    expect(component.previousEntry()?.attempt.attemptId).toBe('attempt-1');
    expect(component.nextEntry()?.attempt.attemptId).toBe('attempt-3');
  });

  it('shows the position, the score and the current marker', () => {
    expect(host.textContent).toContain(
      i18n.t('practicalReview.header.attemptOf', { number: 2, total: 3 }),
    );
    expect(host.textContent).toContain(i18n.t('practicalReview.timeline.current'));
    expect(host.querySelector('.step.current [aria-current="page"]')).not.toBeNull();
  });

  it('labels an attempt without a number and falls back to no score', () => {
    fixture.componentRef.setInput('currentId', 'attempt-3');
    fixture.detectChanges();

    expect(component.currentIndex()).toBe(2);
    expect(component.previousEntry()?.attempt.attemptId).toBe('attempt-2');
    expect(component.nextEntry()).toBeUndefined();
    expect(host.textContent).toContain(i18n.t('practicalReview.timeline.unnumbered'));
    expect(host.textContent).toContain(i18n.t('practicalReview.timeline.noScore'));
  });

  it('omits the date when the reference is not a valid date', () => {
    fixture.componentRef.setInput('attempts', [
      attempt({ attemptId: 'attempt-4', attemptNumber: 4, startedAt: 'not-a-date' }),
    ]);
    fixture.componentRef.setInput('currentId', 'attempt-4');
    fixture.detectChanges();

    expect(component.entries()[0].date).toBeNull();
  });
});
