import { TestBed } from '@angular/core/testing';

import { I18nPort } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { introFacts, IntroRules } from '../../../courses/data-access/challenge-intro-facts';
import { ChallengeIntroService } from '../../../courses/data-access/challenge-intro.service';
import { CohortGradesService } from '../../../courses/data-access/cohort-grades.service';
import { launchIntroSummary } from './launch-intro-summary';

describe('launchIntroSummary', () => {
  it('returns a precached statement immediately while the introduction resource is still empty', () => {
    const resource = { hasValue: (): boolean => false, value: (): undefined => undefined };
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: ChallengeIntroService, useValue: { intro: (): typeof resource => resource } },
        {
          provide: CohortGradesService,
          useValue: {
            ownBreakdown: (): { hasValue: () => boolean } => ({
              hasValue: (): boolean => false,
            }),
          },
        },
      ],
    });
    const summary = TestBed.runInInjectionContext(() =>
      launchIntroSummary(
        (): string => 'course',
        (): string => 'challenge',
        (): undefined => undefined,
        (): string => '  <p>Enunciado</p>  ',
      ),
    );
    expect(summary.statement()).toBe('<p>Enunciado</p>');
  });

  it('shows the same effective rules as the introduction and honors helper overrides', () => {
    const intro = {
      challengeId: 'c',
      title: 'Challenge',
      description: '<p>Enunciado de la introducción</p>',
      type: 'PRACTICAL' as const,
      difficulty: 'BASIC',
      retries: 8,
      timeLimitMinutes: 30,
      dueDate: null,
      approvalThreshold: null,
      thresholdInclusive: null,
      xp: null,
      coins: null,
      itemsAllowed: true,
      llmAllowed: true,
    };
    const resource = { hasValue: (): boolean => true, value: (): typeof intro => intro };
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: ChallengeIntroService, useValue: { intro: (): typeof resource => resource } },
        {
          provide: CohortGradesService,
          useValue: {
            ownBreakdown: (): { hasValue: () => boolean } => ({
              hasValue: (): boolean => false,
            }),
          },
        },
      ],
    });
    const rules: IntroRules = {
      retries: 2,
      timeLimitMinutes: 0,
      used: 1,
      isExam: true,
      livesPolicy: null,
      itemsAllowed: false,
      llmAllowed: false,
    };
    const summary = TestBed.runInInjectionContext(() =>
      launchIntroSummary(
        (): string => 'course',
        (): string => 'c',
        (): IntroRules => rules,
      ),
    );
    const i18n = TestBed.inject(I18nPort);
    const expected = introFacts(
      intro,
      (key, params) => i18n.t('courses.challengeIntro.' + key, params),
      rules,
      value => value,
    );
    expect(summary.facts()).toEqual(expected);
    expect(summary.statement()).toBe('<p>Enunciado de la introducción</p>');
    expect(summary.helpers()).toEqual([]);
    const unknownItems = TestBed.runInInjectionContext(() =>
      launchIntroSummary(
        (): string => 'course',
        (): string => 'c',
        (): IntroRules => ({ ...rules, itemsAllowed: null }),
      ),
    );
    expect(unknownItems.helpers()).toEqual([]);
  });
});
