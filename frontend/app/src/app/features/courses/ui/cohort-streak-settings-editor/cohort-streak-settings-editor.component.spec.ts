import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericInput } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';
import { provideSwitchableI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { streakSettingsFixture } from '../../data-access/course-streaks.testing';
import { CohortStreakSettingsEditorComponent } from './cohort-streak-settings-editor.component';

const es = spanishI18n();

describe('CohortStreakSettingsEditorComponent', () => {
  let fixture: ComponentFixture<CohortStreakSettingsEditorComponent>;
  let component: CohortStreakSettingsEditorComponent;
  let i18n: I18nPort;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortStreakSettingsEditorComponent],
      providers: [provideSwitchableI18n()],
    }).compileComponents();
    i18n = TestBed.inject(I18nPort);
    fixture = TestBed.createComponent(CohortStreakSettingsEditorComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('settings', streakSettingsFixture());
    fixture.detectChanges();
  });

  function tabButton(group: string): HTMLButtonElement {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      `[role="tab"][data-tab-id="${group}"]`,
    )!;
  }

  function previewAside(): HTMLElement {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('aside')!;
  }

  it('explains how changes apply and each of the three groups in paged helps', () => {
    const readTopicIds = (): (string | undefined)[] =>
      fixture.debugElement
        .queryAll(By.directive(HelpHintComponent))
        .map(element => (element.componentInstance as HelpHintComponent).topic()?.id);

    expect(readTopicIds()).toEqual(['streakTimezone', 'streakChanges', 'streakDailyGoal']);
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain(es.t('courses.streaks.editor.changesNote'));
    // The consequences live in the help, not in a callout above the fields.
    expect(text).not.toContain(es.t('courses.help.streakChanges.step1'));

    tabButton('dailyStreak').click();
    fixture.detectChanges();
    expect(readTopicIds()).toEqual(['streakTimezone', 'streakChanges', 'streakDailyStreak']);

    tabButton('challengeStreak').click();
    fixture.detectChanges();
    expect(readTopicIds()).toEqual(['streakTimezone', 'streakChanges', 'streakChallengeStreak']);
  });

  it('shows the zone of the platform as text, with no control to change it', () => {
    const zone = (fixture.nativeElement as HTMLElement).querySelector('.timezone');
    expect(zone?.textContent).toContain(
      es.t('courses.streaks.editor.midnightNote', { timezone: 'Buenos Aires, Argentina (GMT-3)' }),
    );
    // What the zone is for lives in the help beside it, not in a line of text below.
    expect(zone?.textContent).not.toContain(es.t('courses.help.streakTimezone.step1'));
    expect(zone?.querySelector('input, select, [role="combobox"]')).toBeNull();
  });

  it('switches tabs, links tablist and tabpanel attributes, and reflects enabled state in tab text', () => {
    const dailyGoalTab = tabButton('dailyGoal');
    const dailyStreakTab = tabButton('dailyStreak');
    const panel = (): HTMLElement =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('[role="tabpanel"]')!;

    expect(dailyGoalTab.getAttribute('aria-selected')).toBe('true');
    expect(dailyGoalTab.getAttribute('aria-controls')).toBe(panel().id);
    expect(panel().getAttribute('aria-labelledby')).toBe(dailyGoalTab.id);
    expect(dailyStreakTab.textContent).toContain(
      es.t('courses.streaks.editor.tabInactive', {
        name: es.t('courses.streaks.groups.dailyStreak'),
      }),
    );

    dailyStreakTab.click();
    fixture.detectChanges();
    expect(component.activeTab()).toBe('dailyStreak');
    expect(dailyStreakTab.getAttribute('aria-selected')).toBe('true');
    expect(dailyStreakTab.getAttribute('aria-controls')).toBe(panel().id);
    expect(panel().getAttribute('aria-labelledby')).toBe(dailyStreakTab.id);

    component.updateEnabled('dailyStreak', true);
    fixture.detectChanges();
    expect(tabButton('dailyStreak').textContent).toContain(
      es.t('courses.streaks.editor.tabActive', {
        name: es.t('courses.streaks.groups.dailyStreak'),
      }),
    );
  });

  it('activates the tab containing an invalid field when focusing errors', async () => {
    component.updateEnabled('challengeStreak', true);
    component.updateNumber('challengeStreak', 'minChallenges', '');
    expect(component.activeTab()).toBe('dailyGoal');

    component.showErrors();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.activeTab()).toBe('challengeStreak');
    const invalidInput = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      '[aria-invalid="true"]',
    );
    expect(invalidInput).not.toBeNull();
    expect(document.activeElement).toBe(invalidInput);
  });

  it('focuses the enable switch when validation opens a disabled tab with an invalid field', async () => {
    component.updateEnabled('challengeStreak', true);
    component.updateNumber('challengeStreak', 'minChallenges', '');
    component.updateEnabled('challengeStreak', false);
    expect(component.activeTab()).toBe('dailyGoal');

    component.showErrors();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.activeTab()).toBe('challengeStreak');
    const enableSwitch = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      '.switch-cell [role="switch"]',
    );
    expect(enableSwitch).not.toBeNull();
    expect(document.activeElement).toBe(enableSwitch);
  });

  it('updates the student preview for disabled, active and invalid streaks', () => {
    expect(previewAside().textContent).toContain(es.t('courses.streaks.preview.disabled'));

    tabButton('dailyStreak').click();
    component.updateEnabled('dailyStreak', true);
    component.updateNumber('dailyStreak', 'minDays', '7');
    component.updateNumber('dailyStreak', 'bonusXp', '50');
    component.updateNumber('dailyStreak', 'bonusCoins', '10');
    component.updateNumber('dailyStreak', 'boostEveryDays', '7');
    component.updateNumber('dailyStreak', 'boostStepPercent', '5');
    component.updateNumber('dailyStreak', 'boostMaxPercent', '25');
    fixture.detectChanges();

    const activeText = previewAside().textContent ?? '';
    expect(activeText).toContain('Estudiá 7 días seguidos y ganás 50 XP y 10 monedas.');
    expect(activeText).toContain('Después, tu XP sube 5 % cada 7 días, hasta 25 %.');

    component.updateNumber('dailyStreak', 'minDays', '');
    fixture.detectChanges();
    expect(previewAside().textContent).toContain(es.t('courses.streaks.preview.incomplete'));
    expect(previewAside().textContent).not.toContain('NaN');
  });

  for (const scenario of [
    {
      lang: 'es' as const,
      dailyGoalSingular: 'Aprobá 1 desafío en un día y ganás 1 XP y 1 moneda.',
      dailyGoalMixed: 'Aprobá 3 desafíos en un día y ganás 50 XP y 1 moneda.',
      dailyStreakSingular: 'Estudiá 1 día seguido y ganás 50 XP y 10 monedas.',
      dailyStreakBoostOne: 'Después, tu XP sube 5 % cada día, hasta 25 %.',
      challengeStreakSingular: 'Aprobá 1 desafío seguido y ganás 1 moneda.',
      challengeStreakBoostOne: 'Después, tu XP sube 10 % cada desafío, hasta 40 %.',
      challengeStreakPlural: 'Aprobá 4 desafíos seguidos y ganás 20 XP y 5 monedas.',
      challengeStreakBoostMany: 'Después, tu XP sube 10 % cada 2 desafíos, hasta 40 %.',
    },
    {
      lang: 'en' as const,
      dailyGoalSingular: 'Pass 1 challenge in a day and earn 1 XP and 1 coin.',
      dailyGoalMixed: 'Pass 3 challenges in a day and earn 50 XP and 1 coin.',
      dailyStreakSingular: 'Study 1 day in a row and earn 50 XP and 10 coins.',
      dailyStreakBoostOne: 'After that, your XP increases by 5% every day, up to 25%.',
      challengeStreakSingular: 'Pass 1 challenge in a row and earn 1 coin.',
      challengeStreakBoostOne: 'After that, your XP increases by 10% every challenge, up to 40%.',
      challengeStreakPlural: 'Pass 4 challenges in a row and earn 20 XP and 5 coins.',
      challengeStreakBoostMany:
        'After that, your XP increases by 10% every 2 challenges, up to 40%.',
    },
    {
      lang: 'pt' as const,
      dailyGoalSingular: 'Aprove 1 desafio em um dia e ganhe 1 XP e 1 moeda.',
      dailyGoalMixed: 'Aprove 3 desafios em um dia e ganhe 50 XP e 1 moeda.',
      dailyStreakSingular: 'Estude 1 dia seguido e ganhe 50 XP e 10 moedas.',
      dailyStreakBoostOne: 'Depois, seu XP sobe 5% a cada dia, até 25%.',
      challengeStreakSingular: 'Aprove 1 desafio seguido e ganhe 1 moeda.',
      challengeStreakBoostOne: 'Depois, seu XP sobe 10% a cada desafio, até 40%.',
      challengeStreakPlural: 'Aprove 4 desafios seguidos e ganhe 20 XP e 5 moedas.',
      challengeStreakBoostMany: 'Depois, seu XP sobe 10% a cada 2 desafios, até 40%.',
    },
  ]) {
    it(`pluralizes preview thresholds, coins and boost intervals independently in ${scenario.lang}`, async () => {
      await i18n.setLang(scenario.lang);

      component.updateEnabled('dailyGoal', true);
      component.updateNumber('dailyGoal', 'targetChallenges', '1');
      component.updateNumber('dailyGoal', 'bonusXp', '1');
      component.updateNumber('dailyGoal', 'bonusCoins', '1');
      fixture.detectChanges();
      expect(previewAside().textContent).toContain(scenario.dailyGoalSingular);

      component.updateNumber('dailyGoal', 'targetChallenges', '3');
      component.updateNumber('dailyGoal', 'bonusXp', '50');
      component.updateNumber('dailyGoal', 'bonusCoins', '1');
      fixture.detectChanges();
      expect(previewAside().textContent).toContain(scenario.dailyGoalMixed);

      tabButton('dailyStreak').click();
      component.updateEnabled('dailyStreak', true);
      component.updateNumber('dailyStreak', 'minDays', '1');
      component.updateNumber('dailyStreak', 'bonusXp', '50');
      component.updateNumber('dailyStreak', 'bonusCoins', '10');
      component.updateNumber('dailyStreak', 'boostEveryDays', '1');
      component.updateNumber('dailyStreak', 'boostStepPercent', '5');
      component.updateNumber('dailyStreak', 'boostMaxPercent', '25');
      fixture.detectChanges();
      expect(previewAside().textContent).toContain(scenario.dailyStreakSingular);
      expect(previewAside().textContent).toContain(scenario.dailyStreakBoostOne);

      tabButton('challengeStreak').click();
      component.updateEnabled('challengeStreak', true);
      component.updateNumber('challengeStreak', 'minChallenges', '1');
      component.updateNumber('challengeStreak', 'bonusXp', '0');
      component.updateNumber('challengeStreak', 'bonusCoins', '1');
      component.updateNumber('challengeStreak', 'boostEveryChallenges', '1');
      component.updateNumber('challengeStreak', 'boostStepPercent', '10');
      component.updateNumber('challengeStreak', 'boostMaxPercent', '40');
      fixture.detectChanges();
      expect(previewAside().textContent).toContain(scenario.challengeStreakSingular);
      expect(previewAside().textContent).toContain(scenario.challengeStreakBoostOne);

      component.updateNumber('challengeStreak', 'minChallenges', '4');
      component.updateNumber('challengeStreak', 'bonusXp', '20');
      component.updateNumber('challengeStreak', 'bonusCoins', '5');
      component.updateNumber('challengeStreak', 'boostEveryChallenges', '2');
      fixture.detectChanges();
      expect(previewAside().textContent).toContain(scenario.challengeStreakPlural);
      expect(previewAside().textContent).toContain(scenario.challengeStreakBoostMany);
    });
  }

  it('emits changed when editing numeric fields on an enabled group', () => {
    let emissions = 0;
    component.changed.subscribe(() => {
      emissions += 1;
    });

    component.updateNumber('dailyGoal', 'targetChallenges', '5');
    expect(emissions).toBe(0);

    component.updateEnabled('dailyGoal', true);
    expect(emissions).toBe(1);

    component.updateNumber('dailyGoal', 'targetChallenges', '5');
    expect(emissions).toBe(2);
  });

  it('does not count a cohort saved in another zone as an unsaved change', () => {
    fixture.componentRef.setInput('settings', { ...streakSettingsFixture(), timezone: 'UTC' });
    fixture.detectChanges();
    expect(component.dirty()).toBe(false);
    expect(component.payload()?.timezone).toBe('America/Argentina/Buenos_Aires');
  });

  it('tells a bonus above the maximum apart from an invalid number', () => {
    component.updateEnabled('dailyGoal', true);
    component.updateNumber('dailyGoal', 'bonusXp', '99999999999999999999');
    expect(component.fieldError('dailyGoal.bonusXp')).toBe(
      'courses.streaks.validation.maximumReward',
    );
    expect(component.payload()).toBeNull();
  });

  it('updates from kit events and hands over the complete settings', () => {
    component.updateEnabled('dailyGoal', true);
    component.updateEnabled('dailyStreak', true);
    component.updateNumber('dailyGoal', 'targetChallenges', '5');
    component.updateRule('DAILY_GOAL');
    const payload = component.payload();
    expect(payload?.dailyGoal).toEqual({
      enabled: true,
      targetChallenges: 5,
      bonusXp: 50,
      bonusCoins: 100,
    });
    expect(payload?.dailyStreak.dayRule).toBe('DAILY_GOAL');
    expect(payload?.challengeStreak).toEqual(streakSettingsFixture().challengeStreak);
  });

  it('does not edit numeric fields or rules while their groups are disabled', () => {
    const before = component.draft();

    component.updateNumber('dailyGoal', 'targetChallenges', '9');
    component.updateRule('DAILY_GOAL');

    expect(component.draft()).toEqual(before);
    expect(component.dirty()).toBe(false);
  });

  it('does not mutate its input and resets after discarding or receiving saved settings', () => {
    const original = component.settings();
    component.updateEnabled('dailyGoal', true);
    expect(original.dailyGoal.enabled).toBe(false);
    expect(component.dirty()).toBe(true);
    component.discard();
    expect(component.dirty()).toBe(false);
    component.updateEnabled('dailyGoal', true);
    const saved = streakSettingsFixture();
    saved.dailyGoal.enabled = true;
    fixture.componentRef.setInput('settings', saved);
    fixture.detectChanges();
    expect(component.dirty()).toBe(false);
  });

  it('keeps invalid input, reports it and marks the field once errors are shown', () => {
    component.updateEnabled('dailyStreak', true);
    component.updateNumber('dailyStreak', 'minDays', '');
    component.showErrors();
    fixture.detectChanges();
    expect(component.payload()).toBeNull();
    expect(component.invalid()).toBe(true);
    expect(component.draft().groups.dailyStreak.values.minDays).toBe('');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[aria-invalid="true"]'),
    ).not.toBeNull();
  });

  it('validates the rule before handing over the settings', () => {
    component.updateEnabled('dailyStreak', true);
    component.updateRule('INVALID');
    component.showErrors();
    expect(component.payload()).toBeNull();
    expect(component.fieldError('dailyStreak.dayRule')).toBe('courses.streaks.validation.dayRule');
  });

  for (const locked of ['readOnly', 'saving']) {
    it(`blocks edits and discard while ${locked}`, () => {
      component.updateEnabled('dailyGoal', true);
      fixture.componentRef.setInput(locked, true);
      fixture.detectChanges();
      component.updateEnabled('dailyGoal', false);
      component.updateNumber('dailyGoal', 'targetChallenges', '9');
      component.discard();
      expect(component.draft().groups.dailyGoal.enabled).toBe(true);
      expect(component.draft().groups.dailyGoal.values.targetChallenges).toBe('3');
      expect(
        fixture.debugElement
          .queryAll(By.directive(GenericInput))
          .every(element => (element.componentInstance as GenericInput).disabled()),
      ).toBe(true);
    });
  }

  it('marks the fields the server rejected while retaining the draft', () => {
    component.updateEnabled('dailyGoal', true);
    component.updateNumber('dailyGoal', 'bonusXp', '70');
    fixture.componentRef.setInput('serverFields', new Set(['dailyGoal.bonusXp']));
    fixture.detectChanges();
    expect(component.draft().groups.dailyGoal.values.bonusXp).toBe('70');
    expect(component.fieldError('dailyGoal.bonusXp')).toBe('courses.streaks.validation.server');
  });

  it('guards unsaved changes, reuses a pending confirmation, and supports cancel and confirm', async () => {
    expect(component.canLeave()).toBe(true);
    component.updateEnabled('dailyGoal', true);
    const cancelled = component.canLeave();
    expect(component.canLeave()).toBe(cancelled);
    expect(component.leaveOpen()).toBe(true);
    component.finishLeave(false);
    expect(await cancelled).toBe(false);
    const confirmed = component.canLeave();
    component.finishLeave(true);
    expect(await confirmed).toBe(true);
    expect(component.dirty()).toBe(true);
  });
});
