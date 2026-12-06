import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';

import { GenericInput, GenericSelect } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { ChallengeDifficulty } from '../../../challenges/types/challenge-response';
import {
  CHALLENGE_SETTINGS_DEFAULTS,
  type ChallengeSettings,
} from '../../../challenges/types/challenge-settings';
import { ChallengeRulesStepComponent } from './challenge-rules-step.component';

@Component({
  imports: [ChallengeRulesStepComponent],
  template: `
    <app-challenge-rules-step
      [type]="type()"
      [(difficulty)]="difficulty"
      [xpByDifficulty]="{ BASIC: 100, MEDIUM: 250, ADVANCED: 500 }"
      [(approvalThreshold)]="threshold"
      [(settings)]="settings"
      [(retries)]="retries"
      [retryChoices]="[0, 1, 2, 3]"
      [timeLimitMax]="timeLimitMax()"
      [timeLimitRequired]="timeLimitRequired()"
      [timeLimitError]="timeLimitError()"
      livesLabel="Consume una vida si desaprueba"
      [retriesShown]="retriesShown()"
      [aiShown]="aiShown()"
      [nodeScope]="nodeScope()"
      [readOnly]="readOnly()"
      [itemsAllowed]="itemsAllowedOverride()"
      (itemsAllowedChange)="itemsAllowed.push($event)"
      (resetDefaults)="resets = resets + 1"
    >
      <p rulesItems class="projected-items">items</p>
      <p rulesLives class="projected-lives">lives</p>
      <p rulesAi class="projected-ai">ai</p>
    </app-challenge-rules-step>
  `,
})
class TestHostComponent {
  readonly type = signal<'PRACTICAL' | 'THEORETICAL'>('THEORETICAL');
  readonly difficulty = signal<ChallengeDifficulty>('MEDIUM');
  readonly threshold = signal('60');
  readonly settings = signal<ChallengeSettings>({ ...CHALLENGE_SETTINGS_DEFAULTS });
  readonly retries = signal('0');
  readonly timeLimitMax = signal<number | null>(120);
  readonly timeLimitRequired = signal(false);
  readonly timeLimitError = signal('');
  readonly aiShown = signal(true);
  readonly nodeScope = signal(false);
  readonly readOnly = signal(false);
  readonly itemsAllowedOverride = signal<boolean | null>(null);
  readonly retriesShown = signal(true);
  readonly itemsAllowed: boolean[] = [];
  resets = 0;
}

describe('ChallengeRulesStepComponent', () => {
  let fixture: ComponentFixture<TestHostComponent>;
  let host: TestHostComponent;
  let step: ChallengeRulesStepComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [TestHostComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(TestHostComponent);
    host = fixture.componentInstance;
    fixture.detectChanges();
    step = fixture.debugElement
      .query(By.directive(ChallengeRulesStepComponent))
      .injector.get(ChallengeRulesStepComponent);
  });

  const query = (selector: string): Element | null =>
    (fixture.nativeElement as HTMLElement).querySelector(selector);

  it('labels each difficulty with the XP of the course', () => {
    expect(step.difficultyOptions().map(option => option.label)).toEqual([
      'Fácil 100 XP',
      'Medio 250 XP',
      'Difícil 500 XP',
    ]);
    step.setDifficulty('ADVANCED');
    expect(host.difficulty()).toBe('ADVANCED');
    step.setDifficulty('UNKNOWN');
    expect(host.difficulty()).toBe('ADVANCED');
  });

  it('says how the pass mark approves, out of the top score', () => {
    expect(step.thresholdHint()).toBe('Aprueba con más de 60 sobre 100.');
    host.threshold.set('120');
    fixture.detectChanges();
    expect(step.thresholdHint()).toBe('');
  });

  it('asks how a practical is graded, and never a theoretical', () => {
    const labels = (): string[] =>
      fixture.debugElement
        .queryAll(By.directive(GenericSelect))
        .map(select => select.injector.get(GenericSelect).label());
    expect(labels()).not.toContain('Cómo se corrige');

    host.type.set('PRACTICAL');
    fixture.detectChanges();
    expect(labels()).toContain('Cómo se corrige');
    step.setGrading('MANUAL');
    expect(host.settings().gradingMode).toBe('MANUAL');
  });

  it('asks when a theoretical shows its correction, and never a practical', () => {
    const labels = (): string[] =>
      fixture.debugElement
        .queryAll(By.directive(GenericSelect))
        .map(select => select.injector.get(GenericSelect).label());
    expect(labels()).toContain('Cuándo ve las respuestas correctas');
    step.setCorrectionRelease('AFTER_NODE_CLOSE');
    expect(host.settings().correctionRelease).toBe('AFTER_NODE_CLOSE');

    host.type.set('PRACTICAL');
    fixture.detectChanges();
    expect(labels()).not.toContain('Cuándo ve las respuestas correctas');
  });

  it('shows a held time in the largest unit it divides into', () => {
    expect(step.timeAmount()).toBe('');
    expect(step.timeUnitOptions().map(option => option.label)).toEqual([
      'Minutos',
      'Horas',
      'Días',
    ]);

    host.settings.update(settings => ({ ...settings, timeLimitMinutes: 120 }));
    fixture.detectChanges();
    expect(step.timeUnit()).toBe('HOURS');
    expect(step.timeAmount()).toBe('2');

    host.settings.update(settings => ({ ...settings, timeLimitMinutes: 37 }));
    fixture.detectChanges();
    expect(step.timeUnit()).toBe('MINUTES');
    expect(step.timeAmount()).toBe('37');
  });

  it('saves the typed number in the chosen unit and keeps the unit while typing', () => {
    step.setTimeAmount('60');
    expect(host.settings().timeLimitMinutes).toBe(60);
    expect(step.timeUnit()).toBe('MINUTES');

    step.setTimeAmount('1');
    step.setTimeUnit('HOURS');
    expect(host.settings().timeLimitMinutes).toBe(60);
    expect(step.timeAmount()).toBe('1');
  });

  it('does not save a time over the maximum or not whole, and restores it on leaving', () => {
    step.setTimeAmount('30');
    step.setTimeAmount('3');
    step.setTimeUnit('HOURS');
    expect(step.timeError()).toBe('El máximo es 2 horas.');
    expect(host.settings().timeLimitMinutes).toBe(3);

    step.setTimeUnit('MINUTES');
    step.setTimeAmount('1.5');
    expect(step.timeError()).toBe('Escribí un número entero mayor a 0.');
    step.restoreTime();
    expect(step.timeAmount()).toBe('3');
    expect(step.timeError()).toBe('');
  });

  it('restores a saved time that the chosen unit cannot hold in the unit that holds it', () => {
    host.settings.update(settings => ({ ...settings, timeLimitMinutes: 120 }));
    fixture.detectChanges();
    expect(step.timeUnit()).toBe('HOURS');

    step.setTimeUnit('DAYS');
    expect(step.timeError()).toBe('El máximo es 2 horas.');
    expect(host.settings().timeLimitMinutes).toBe(120);

    step.restoreTime();
    expect(step.timeAmount()).toBe('2');
    expect(step.timeUnit()).toBe('HOURS');
    expect(step.timeError()).toBe('');
  });

  it('names the unit in singular next to a 1', () => {
    step.setTimeAmount('1');
    expect(step.timeUnitOptions().map(option => option.label)).toEqual(['Minuto', 'Hora', 'Día']);
    step.setTimeAmount('2');
    expect(step.timeUnitOptions().map(option => option.label)).toEqual([
      'Minutos',
      'Horas',
      'Días',
    ]);
  });

  it('sets a time with its default action and clears both for no limit', () => {
    step.setTimeAmount('30');
    expect(host.settings().timeLimitMinutes).toBe(30);
    expect(host.settings().onTimeLimit).toBe('SUBMIT');

    step.setTimeAction('CLOSE');
    expect(host.settings().onTimeLimit).toBe('CLOSE');

    step.setTimeAmount('');
    expect(host.settings().timeLimitMinutes).toBeNull();
    expect(host.settings().onTimeLimit).toBeNull();
    step.setTimeAction('SUBMIT');
    expect(host.settings().onTimeLimit).toBeNull();
  });

  it('resets the retry penalties when no free attempt is left', () => {
    host.settings.update(settings => ({
      ...settings,
      cooldownMinutes: 10,
      retryPenaltyPercent: 5,
    }));
    step.setRetries('2');
    expect(host.retries()).toBe('2');
    expect(host.settings().cooldownMinutes).toBe(10);

    step.setRetries('0');
    expect(host.settings().cooldownMinutes).toBe(0);
    expect(host.settings().retryPenaltyPercent).toBe(0);
    step.setRetries('x');
    expect(host.retries()).toBe('0');
  });

  it('sums up the attempts and time while the disclosure is closed', () => {
    expect(step.attemptsSummary()).toBe(
      'Consume una vida si desaprueba · ningún intento sin perder vida · sin límite de tiempo',
    );
    host.retries.set('2');
    step.setTimeAmount('30');
    fixture.detectChanges();
    expect(step.attemptsSummary()).toBe(
      'Consume una vida si desaprueba · 2 intentos sin perder vida · 30 minutos por intento',
    );
  });

  it('asks for no attempts without losing a life when the challenge uses no lives', () => {
    const labels = (): string[] =>
      fixture.debugElement
        .queryAll(By.directive(GenericSelect))
        .map(select => select.injector.get(GenericSelect).label());
    expect(labels()).toContain('Intentos sin perder vida');

    host.retriesShown.set(false);
    fixture.detectChanges();
    expect(labels()).not.toContain('Intentos sin perder vida');
    expect(step.attemptsSummary()).toBe('Consume una vida si desaprueba · sin límite de tiempo');
  });

  it('shows the allowed items only while store items are allowed', () => {
    const items = (): unknown => query('.projected-items');
    expect(items()).not.toBeNull();
    expect(step.itemsSummary()).toBe('3 de 3 permitidos');

    host.settings.update(settings => ({ ...settings, itemsAllowed: false }));
    fixture.detectChanges();
    expect(items()).toBeNull();
  });

  it('projects the lives and the AI, and tells the page about items and defaults', () => {
    host.type.set('PRACTICAL');
    fixture.detectChanges();
    expect(query('.projected-lives')).not.toBeNull();
    expect(query('.projected-ai')).not.toBeNull();

    step.setItemsAllowed('off');
    step.setItemsAllowed('on');
    expect(host.itemsAllowed).toEqual([false, true]);

    step.resetDefaults.emit();
    expect(host.resets).toBe(1);
  });

  it('leaves out the AI section for a theoretical challenge', () => {
    expect(query('.projected-ai')).toBeNull();
    expect(query('.projected-lives')).not.toBeNull();
  });

  it('leaves out the AI section when the course has no AI', () => {
    host.type.set('PRACTICAL');
    host.aiShown.set(false);
    fixture.detectChanges();

    expect(query('.projected-ai')).toBeNull();
    expect(query('.projected-lives')).not.toBeNull();
  });

  it('locks challenge-wide controls in nodeScope while keeping node overrides editable', () => {
    host.nodeScope.set(true);
    host.itemsAllowedOverride.set(false);
    fixture.detectChanges();

    expect(step.challengeControlsDisabled()).toBe(true);
    expect(step.effectiveItemsAllowed()).toBe(false);
    expect(query('.projected-items')).toBeNull();

    // Node-level overrides remain mutable in nodeScope.
    step.setTimeAmount('30');
    expect(host.settings().timeLimitMinutes).toBe(30);
    step.setItemsAllowed('on');
    expect(host.itemsAllowed).toEqual([true]);
  });

  it('locks every control in readOnly mode', () => {
    host.readOnly.set(true);
    fixture.detectChanges();

    expect(step.challengeControlsDisabled()).toBe(true);
    expect(query('[data-testid="rules-reset"]')).toBeNull();
  });

  it('opens the attempts disclosure and marks time limit required/invalid for exams', () => {
    expect(step.attemptsOpen()).toBe(false);

    host.timeLimitRequired.set(true);
    fixture.detectChanges();
    expect(step.attemptsOpen()).toBe(true);

    const timeInput = fixture.debugElement
      .queryAll(By.directive(GenericInput))
      .map(el => el.injector.get(GenericInput))
      .find(input => input.label() === 'Tiempo por intento');
    expect(timeInput?.required()).toBe(true);
    expect(timeInput?.error()).toBe('');

    step.attemptsOpen.set(false);
    host.timeLimitError.set('Un examen necesita tiempo por intento.');
    fixture.detectChanges();
    expect(step.attemptsOpen()).toBe(true);
    expect(timeInput?.error()).toBe('Un examen necesita tiempo por intento.');
  });
});
