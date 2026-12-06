import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import es from '../../../../../assets/i18n/es.json';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { provideFakeAuthoringParameters } from '../../data-access/authoring-parameters.testing';
import { CHALLENGE_SETTINGS_DEFAULTS, ChallengeSettings } from '../../types/challenge-settings';
import { ChallengeRulesCardComponent } from './challenge-rules-card.component';

const settings = (overrides: Partial<ChallengeSettings> = {}): ChallengeSettings => ({
  ...CHALLENGE_SETTINGS_DEFAULTS,
  ...overrides,
});

describe('ChallengeRulesCardComponent', () => {
  let fixture: ComponentFixture<ChallengeRulesCardComponent>;
  let component: ChallengeRulesCardComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChallengeRulesCardComponent],
      providers: [provideSpanishI18n(), provideFakeAuthoringParameters()],
    }).compileComponents();
    fixture = TestBed.createComponent(ChallengeRulesCardComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('settings', settings());
    fixture.detectChanges();
  });

  it('shows the attempts that do not consume lives and writes them back', () => {
    fixture.componentRef.setInput('retries', '2');
    expect(component.retriesNumber()).toBe(2);
    component.updateRetries(5);
    expect(component.retries()).toBe('5');
  });

  it('hides the attempts without losing a life when no life is at stake', () => {
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.field-retries')).not.toBeNull();

    fixture.componentRef.setInput('retriesShown', false);
    fixture.detectChanges();
    expect(host.querySelector('.field-retries')).toBeNull();
  });

  it('disables fields outside the editable set and leaves the default unrestricted', () => {
    expect(component.fieldDisabled('retries')).toBe(false);
    fixture.componentRef.setInput('editableFields', new Set(['retries', 'timeLimit', 'ai']));
    fixture.detectChanges();
    expect(component.fieldDisabled('retries')).toBe(false);
    expect(component.generalFieldDisabled()).toBe(true);
  });

  describe('choices instead of steppers (course challenge page)', () => {
    function labels(): string[] {
      return Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('.field > .lbl'),
        label => label.textContent?.trim() ?? '',
      );
    }

    it('picks the retries from the given choices, keeping a value outside them', () => {
      fixture.componentRef.setInput('retryChoices', [0, 1, 2, 3]);
      fixture.componentRef.setInput('retries', '5');
      fixture.detectChanges();

      expect(labels().some(label => label.startsWith('Intentos que no consumen vidas'))).toBe(true);
      expect(component.retryOptions().map(option => option.value)).toEqual([
        '0',
        '1',
        '2',
        '3',
        '5',
      ]);
      component.setRetries('2');
      expect(component.retries()).toBe('2');
      component.setRetries('dos');
      expect(component.retries()).toBe('2');
    });

    it('switches the time on and off and combines its hours and minutes up to the maximum', () => {
      fixture.componentRef.setInput('timeLimitMax', 24 * 60);
      fixture.detectChanges();

      expect(component.timeHoursMax()).toBe(24);
      component.setTimeLimitOn(true);
      expect(component.settings().timeLimitMinutes).toBe(30);
      expect(component.settings().onTimeLimit).not.toBeNull();

      component.setTimeHours('2');
      expect(component.settings().timeLimitMinutes).toBe(150);
      expect([component.timeHours(), component.timeMinutes()]).toEqual([2, 30]);

      // Zero is kept so the teacher sees why it cannot be, and the card reports it.
      component.setTimeHours('0');
      component.setTimeMinutes('0');
      expect(component.settings().timeLimitMinutes).toBe(0);
      expect(component.hasErrors()).toBe(true);

      component.setTimeMinutes('45');
      component.setTimeLimitOn(false);
      expect(component.settings().timeLimitMinutes).toBeNull();
      component.setTimeLimitOn(true);
      expect(component.settings().timeLimitMinutes).toBe(45);
    });

    it('types the hours and minutes in their boxes, with no note while the time is valid', () => {
      fixture.componentRef.setInput('timeLimitMax', 24 * 60);
      fixture.detectChanges();
      component.setTimeLimitOn(true);
      fixture.detectChanges();

      const root = fixture.nativeElement as HTMLElement;
      const boxes = root.querySelectorAll<HTMLInputElement>('.time-parts input[type="number"]');
      expect(boxes.length).toBe(2);
      expect(root.querySelector('.time-note')?.textContent?.trim()).toBe('');

      // Past the top, each box keeps its own: 24 h, 59 min, and never more than 24 h in all.
      component.setTimeMinutes('75');
      expect(component.settings().timeLimitMinutes).toBe(59);
      component.setTimeHours('30');
      expect(component.settings().timeLimitMinutes).toBe(24 * 60);
      component.setTimeHours('');
      component.setTimeMinutes('20');
      expect(component.settings().timeLimitMinutes).toBe(20);
      component.setTimeHours('1.5');
      expect(component.settings().timeLimitMinutes).toBe(20);
    });

    it('switches each AI use on and off on its own', () => {
      fixture.componentRef.setInput('aiSwitches', true);
      fixture.componentRef.setInput('aiPermission', 'allowed');
      fixture.componentRef.setInput('evaluatorAvailable', true);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;

      expect(host.querySelectorAll('.ai-switches generic-switch').length).toBe(2);
      expect(host.querySelector('.ai-ctl')).toBeNull();
      component.setAiUse('tutor', true);
      component.setAiUse('evaluator', true);
      component.setAiUse('tutor', false);
      expect(component.settings().llmAllowed).toBe(false);
      expect(component.aiEvaluator()).toBe(true);
    });

    it('leaves the store-items switch out when the page puts it beside its item list', () => {
      const host = fixture.nativeElement as HTMLElement;
      fixture.detectChanges();
      expect(host.querySelector('#itemsSwitch')).not.toBeNull();

      fixture.componentRef.setInput('itemsField', false);
      fixture.detectChanges();

      expect(host.querySelector('#itemsSwitch')).toBeNull();
    });
  });

  it('keeps an empty time limit as null and clears its action', () => {
    fixture.componentRef.setInput(
      'settings',
      settings({ timeLimitMinutes: 20, onTimeLimit: 'CLOSE' }),
    );
    component.updateTimeLimit(null);
    expect(component.settings().timeLimitMinutes).toBeNull();
    expect(component.settings().onTimeLimit).toBeNull();
  });

  it('clears dependent item settings when store items are turned off', () => {
    fixture.componentRef.setInput(
      'settings',
      settings({ allowedItemEffects: ['SHIELD'], maxItemsPerAttempt: 2 }),
    );
    component.updateItemsAllowed(false);
    expect(component.settings().itemsAllowed).toBe(false);
    expect(component.settings().allowedItemEffects).toEqual([]);
    expect(component.settings().maxItemsPerAttempt).toBeNull();
  });

  it('shows a server refusal beside the item switch and clears it when the input clears', () => {
    const message = 'El servidor rechazó los efectos permitidos.';
    fixture.componentRef.setInput('validationErrors', { itemsAllowed: message });
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('#itemsSwitch')?.textContent).toContain(message);

    fixture.componentRef.setInput('validationErrors', {});
    fixture.detectChanges();
    expect(root.querySelector('#itemsSwitch')?.textContent).not.toContain(message);
  });

  describe('a stored AFTER_CLOSE', () => {
    const notice = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector('[data-results-visibility-retired]');

    it('warns that saving will show the results as soon as they are corrected', () => {
      fixture.componentRef.setInput('settings', settings({ resultsVisibility: 'AFTER_CLOSE' }));
      fixture.detectChanges();
      expect(notice()?.textContent).toContain(
        es.challengeSettings.visibility.retiredAfterClose.title,
      );
      expect(notice()?.textContent).toContain('«Al corregir»');
    });

    it('says nothing for a challenge that already shows them on correction', () => {
      expect(notice()).toBeNull();
    });
  });

  it('asks when the student sees the correction only on a theoretical challenge', () => {
    const field = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector('.field-correction');
    expect(field()).toBeNull();

    fixture.componentRef.setInput('type', 'THEORETICAL');
    fixture.detectChanges();
    expect(field()?.textContent).toContain('Cuándo ve las respuestas correctas');

    component.updateCorrectionRelease('NEVER');
    expect(component.settings().correctionRelease).toBe('NEVER');
    component.updateCorrectionRelease('LATER');
    expect(component.settings().correctionRelease).toBe('NEVER');
  });

  it('preserves hidden settings while editing a visible field', () => {
    fixture.componentRef.setInput(
      'settings',
      settings({
        latePolicy: 'REJECT',
        resultsVisibility: 'AFTER_CLOSE',
        allowedItemEffects: ['SHIELD'],
      }),
    );
    component.updateRounding('DOWN');
    expect(component.settings().latePolicy).toBe('REJECT');
    expect(component.settings().resultsVisibility).toBe('AFTER_CLOSE');
    expect(component.settings().allowedItemEffects).toEqual(['SHIELD']);
    expect(component.settings().scoreRounding).toBe('DOWN');
  });

  describe('grading help', () => {
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const lockNote = (): string | undefined =>
      root().querySelector('#gradingLockedNote')?.textContent?.trim();

    it('says on screen that a theoretical challenge does not choose its grading', () => {
      fixture.componentRef.setInput('type', 'THEORETICAL');
      fixture.detectChanges();
      expect(lockNote()).toBe('En los desafíos teóricos la forma de corrección no se elige.');
      // The type may be locked too (editing), so the note never asks to change it.
      expect(lockNote()).not.toContain('Práctico');
    });

    it('keeps the shared field help and no note while a practical challenge chooses it', () => {
      fixture.componentRef.setInput('type', 'PRACTICAL');
      fixture.detectChanges();
      expect(lockNote()).toBeUndefined();
      expect(root().querySelector('app-field-help#gradingHelp button')).not.toBeNull();
    });
  });

  describe('time-limit action hint', () => {
    const hintText = es.challengeCreate.rules.timeLimitActionHint;
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const markerSteps = (): readonly string[] =>
      (
        fixture.debugElement.query(By.css('.field-time-action app-help-hint'))
          .componentInstance as HelpHintComponent
      ).steps();

    it('lives inside the info marker of the label, not as plain text under the select', () => {
      expect(component.timeLimit()).toBeNull();
      expect(root().querySelector('.field-time-action .lbl app-field-help button')).not.toBeNull();
      expect(markerSteps()).toContain(hintText);
      expect(root().querySelector('.field-time-action .tpi-hint')).toBeNull();
      expect(root().querySelector('.field-time-action generic-select')?.textContent).not.toContain(
        hintText,
      );
    });

    it('opens the marker and reads the hint as its last step', async () => {
      root().querySelector<HTMLButtonElement>('.field-time-action app-field-help button')!.click();
      fixture.detectChanges();
      await fixture.whenStable();

      const dialog = document.querySelector<HTMLElement>('[role="dialog"]')!;
      const total = markerSteps().length;
      expect(dialog.textContent).toContain(`Paso 1 de ${total}`);
      expect(markerSteps()[total - 1]).toBe(hintText);
    });

    it('drops the hint from the marker once there is a time limit, keeping the marker', () => {
      fixture.componentRef.setInput('settings', settings({ timeLimitMinutes: 30 }));
      fixture.detectChanges();

      expect(root().querySelector('.field-time-action .lbl app-field-help button')).not.toBeNull();
      expect(markerSteps()).not.toContain(hintText);
    });
  });

  it('says how the approval threshold approves, strict by default and inclusive when the setting is on', () => {
    const root = fixture.nativeElement as HTMLElement;

    // Strict is the engine default (threshold_inclusive=false): a60 exact does not approve.
    expect(component.thresholdHint()).toContain('Aprueba con más de 60');
    expect(root.querySelector(`#${component.thresholdHintId}`)?.textContent?.trim()).toBe(
      component.thresholdHint(),
    );
    expect(
      root
        .querySelector(`[aria-describedby~="${component.thresholdHintId}"]`)
        ?.tagName.toLowerCase(),
    ).toBe('input');

    fixture.componentRef.setInput('settings', settings({ thresholdInclusive: true }));
    fixture.detectChanges();

    expect(component.thresholdHint()).toContain('Aprueba con 60 o más');
  });

  it('says nothing about how the threshold approves while the typed value would be refused', () => {
    const root = fixture.nativeElement as HTMLElement;

    for (const invalid of ['-5', '150', '60.5', '.', '']) {
      component.approvalThreshold.set(invalid);
      fixture.detectChanges();

      expect(component.thresholdHint()).toBe('');
      expect(root.querySelector('.threshold-hint')).toBeNull();
    }

    component.approvalThreshold.set('70');
    fixture.detectChanges();

    expect(component.thresholdHint()).toContain('Aprueba con más de 70');
    expect(root.querySelector('.threshold-hint')).not.toBeNull();
  });

  it('locks theoretical grading at automatic', () => {
    fixture.componentRef.setInput('type', 'THEORETICAL');
    component.updateGradingMode('MANUAL');
    expect(component.gradingLocked()).toBe(true);
    expect(component.settings().gradingMode).toBe('AUTOMATIC');
  });

  describe('AI tutor in a theoretical challenge', () => {
    const open = (): HTMLElement => {
      fixture.componentRef.setInput('type', 'THEORETICAL');
      fixture.componentRef.setInput('aiSwitches', true);
      fixture.componentRef.setInput('aiPermission', 'allowed');
      fixture.componentRef.setInput('evaluatorAvailable', true);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };

    it('offers only the evaluator, because the challenge has no tutor to turn on', () => {
      const host = open();

      expect(host.querySelectorAll('.ai-switches generic-switch').length).toBe(1);
      expect(host.textContent).not.toContain('Tutor');
    });

    it('never keeps the tutor on, even if the settings arrive with it', () => {
      fixture.componentRef.setInput('settings', settings({ llmAllowed: true }));
      open();
      TestBed.tick();

      expect(component.settings().llmAllowed).toBe(false);
      expect(component.aiUses()).not.toContain('tutor');
    });

    it('ignores a request to turn the tutor on, and still lets the evaluator through', () => {
      open();
      component.setAiUses(['tutor', 'evaluator']);

      expect(component.settings().llmAllowed).toBe(false);
      expect(component.aiEvaluator()).toBe(true);
    });

    it('keeps the tutor for a practical challenge', () => {
      fixture.componentRef.setInput('aiSwitches', true);
      fixture.componentRef.setInput('aiPermission', 'allowed');
      fixture.detectChanges();

      expect(component.tutorAvailable()).toBe(true);
      component.setAiUse('tutor', true);
      expect(component.settings().llmAllowed).toBe(true);
    });
  });

  it('allows empty settings without reporting an error', () => {
    fixture.componentRef.setInput(
      'settings',
      settings({ timeLimitMinutes: null, llmAllowed: false }),
    );

    expect(component.errors()).toEqual({});
    expect(component.hasErrors()).toBe(false);
  });

  describe('tutor type', () => {
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const slot = (): HTMLElement | null => root().querySelector('.ai-level');
    const levelButtons = (): HTMLButtonElement[] =>
      Array.from(root().querySelectorAll<HTMLButtonElement>('.ai-level generic-segmented button'));
    const open = (overrides: Partial<ChallengeSettings> = {}): void => {
      fixture.componentRef.setInput('settings', settings(overrides));
      fixture.componentRef.setInput('aiSwitches', true);
      fixture.componentRef.setInput('aiPermission', 'allowed');
      fixture.componentRef.setInput('evaluatorAvailable', true);
      fixture.detectChanges();
    };

    it('offers exactly three tutor types, never "no AI", between the Tutor and the Evaluator', () => {
      open({ llmAllowed: true });

      expect(levelButtons().map(button => button.textContent?.trim())).toEqual([
        'Tutor socrático',
        'Asistido',
        'Agéntico',
      ]);
      expect(component.tutorOptions().map(option => option.value)).toEqual([
        'SOCRATIC_TUTOR',
        'ASSISTED',
        'AGENT',
      ]);
      const row = Array.from(root().querySelector('.ai-switches')!.children);
      expect(row.map(child => child.tagName.toLowerCase())).toEqual([
        'generic-switch',
        'div',
        'generic-switch',
      ]);
      expect(row[1].classList.contains('ai-level')).toBe(true);
    });

    it('names the selector "Tipo de tutor", on screen and for a screen reader', () => {
      open({ llmAllowed: true });

      expect(es.challengeCreate.rules.tutorLabel).toBe('Tipo de tutor');
      expect(slot()?.querySelector('.ai-level-cap')?.textContent?.trim()).toBe(
        es.challengeCreate.rules.tutorLabel,
      );
      expect(slot()?.querySelector('[role="group"]')?.getAttribute('aria-label')).toBe(
        es.challengeCreate.rules.tutorLabel,
      );
    });

    it('starts on Socratic tutor when the Tutor is turned on and writes it in the settings', () => {
      open({ llmAllowed: false });

      component.setAiUse('tutor', true);
      fixture.detectChanges();

      expect(component.settings().llmAllowed).toBe(true);
      expect(component.settings().tutorMode).toBe('SOCRATIC_TUTOR');
      expect(levelButtons().map(button => button.getAttribute('aria-pressed'))).toEqual([
        'true',
        'false',
        'false',
      ]);
    });

    it('goes back to Socratic tutor when the Tutor is turned off and on again', () => {
      open({ llmAllowed: true, tutorMode: 'AGENT' });

      component.setAiUse('tutor', false);
      expect(component.settings().llmAllowed).toBe(false);
      expect(component.settings().tutorMode).toBeNull();

      component.setAiUse('tutor', true);
      expect(component.settings().tutorMode).toBe('SOCRATIC_TUTOR');
    });

    it('writes the tutor type the docent picks into the settings', () => {
      open({ llmAllowed: true });

      levelButtons()[1].click();
      fixture.detectChanges();

      expect(component.settings().tutorMode).toBe('ASSISTED');
      expect(component.tutorValue()).toBe('ASSISTED');
      expect(component.hasErrors()).toBe(false);
    });

    it('keeps its room, hidden and out of reach, while the Tutor is off', () => {
      open({ llmAllowed: false });

      expect(component.levelShown()).toBe(false);
      expect(slot()?.classList.contains('is-off')).toBe(true);
      expect(slot()?.hasAttribute('inert')).toBe(true);
      expect(slot()?.getAttribute('aria-hidden')).toBe('true');

      component.setAiUse('tutor', true);
      fixture.detectChanges();

      expect(slot()?.classList.contains('is-off')).toBe(false);
      expect(slot()?.hasAttribute('inert')).toBe(false);
      expect(slot()?.hasAttribute('aria-hidden')).toBe(false);
    });

    it('asks for nothing: no required error and no text under the selector', () => {
      open({ llmAllowed: true });

      expect(component.errors()).toEqual({});
      expect(component.hasErrors()).toBe(false);
      expect(root().querySelector('.field-ai p')).toBeNull();
      expect(root().querySelectorAll('.field-ai app-field-help').length).toBe(1);
    });

    it('ignores a value that is not one of the three tutor types', () => {
      open({ llmAllowed: true });

      component.setTutorMode('NONE');
      component.setTutorMode('FULL');
      component.setTutorMode(undefined);

      expect(component.settings().tutorMode).toBeUndefined();
    });

    it('cannot be changed while the AI use is locked', () => {
      open({ llmAllowed: true, tutorMode: 'ASSISTED' });
      fixture.componentRef.setInput('aiLocked', true);
      fixture.detectChanges();

      expect(levelButtons().every(button => button.disabled)).toBe(true);
    });

    it('follows the chips where the uses are chips', () => {
      fixture.componentRef.setInput('settings', settings({ llmAllowed: true }));
      fixture.componentRef.setInput('aiPermission', 'allowed');
      fixture.detectChanges();

      expect(root().querySelector('.ai-chips-row .ai-ctl + .ai-level')).not.toBeNull();
      expect(levelButtons().length).toBe(3);
    });

    it('has no place in a theoretical challenge, which has no tutor', () => {
      open({ llmAllowed: false });
      fixture.componentRef.setInput('type', 'THEORETICAL');
      fixture.detectChanges();

      expect(slot()).toBeNull();
    });

    describe('in the rules of a single node', () => {
      const root2 = (): HTMLElement => fixture.nativeElement as HTMLElement;
      const openNode = (
        overrides: Partial<ChallengeSettings>,
        inherited = true,
        challengeTutor: 'SOCRATIC_TUTOR' | 'ASSISTED' | 'AGENT' | null = 'ASSISTED',
      ): void => {
        open(overrides);
        fixture.componentRef.setInput('tutorInheritable', true);
        fixture.componentRef.setInput('tutorInherited', inherited);
        fixture.componentRef.setInput('challengeTutorMode', challengeTutor);
        fixture.detectChanges();
      };

      it('offers «inherit from the challenge» before the three tutor types, chosen by default', () => {
        openNode({ llmAllowed: true, tutorMode: 'AGENT' });

        expect(component.tutorOptions().map(option => option.value)).toEqual([
          'INHERIT',
          'SOCRATIC_TUTOR',
          'ASSISTED',
          'AGENT',
        ]);
        expect(levelButtons().map(button => button.textContent?.trim())).toEqual([
          'Heredar del desafío: Asistido',
          'Tutor socrático',
          'Asistido',
          'Agéntico',
        ]);
        expect(component.tutorValue()).toBe('INHERIT');
        expect(levelButtons().map(button => button.getAttribute('aria-pressed'))).toEqual([
          'true',
          'false',
          'false',
          'false',
        ]);
        // No separate note: «inherit» itself says which tutor the node takes.
        expect(root2().querySelector('#aiLevelInherited')).toBeNull();
      });

      it('names the challenge tutor on «inherit», or stays unnamed when it is unknown', () => {
        for (const [tutor, label] of [
          ['SOCRATIC_TUTOR', 'Heredar del desafío: Tutor socrático'],
          ['ASSISTED', 'Heredar del desafío: Asistido'],
          ['AGENT', 'Heredar del desafío: Agéntico'],
        ] as const) {
          openNode({ llmAllowed: true }, true, tutor);
          expect(levelButtons()[0].textContent?.trim()).toBe(label);
        }

        openNode({ llmAllowed: true }, true, null);
        expect(levelButtons()[0].textContent?.trim()).toBe('Heredar del desafío');
      });

      it('leaves «inherit» before it writes the level the teacher picks', () => {
        openNode({ llmAllowed: true });
        const order: string[] = [];
        component.tutorInherited.subscribe(value => order.push(`inherited:${value}`));
        component.settings.subscribe(value => order.push(`level:${value.tutorMode}`));

        levelButtons()[3].click();
        fixture.detectChanges();

        expect(order).toEqual(['inherited:false', 'level:AGENT']);
        expect(component.tutorValue()).toBe('AGENT');
      });

      it('goes back to inherit without touching the level that was set', () => {
        openNode({ llmAllowed: true, tutorMode: 'AGENT' }, false);

        levelButtons()[0].click();
        fixture.detectChanges();

        expect(component.tutorInherited()).toBe(true);
        expect(component.settings().tutorMode).toBe('AGENT');
      });

      it('offers no «inherit» outside a node', () => {
        open({ llmAllowed: true });
        fixture.componentRef.setInput('tutorInherited', true);
        fixture.detectChanges();

        expect(component.tutorOptions().map(option => option.value)).not.toContain('INHERIT');
        component.setTutorMode('INHERIT');
        expect(component.tutorInherited()).toBe(true);
        expect(component.tutorValue()).toBe('SOCRATIC_TUTOR');
      });

      it('switches the Tutor without writing a level: the node keeps its own choice apart', () => {
        openNode({ llmAllowed: true, tutorMode: 'ASSISTED' }, false);

        component.setAiUse('tutor', false);
        expect(component.settings().llmAllowed).toBe(false);
        expect(component.settings().tutorMode).toBe('ASSISTED');

        component.setAiUse('tutor', true);
        expect(component.settings().tutorMode).toBe('ASSISTED');
      });

      it('has no ceiling: a node may pick any tutor type, whatever the challenge uses', () => {
        for (const own of ['SOCRATIC_TUTOR', 'ASSISTED', 'AGENT'] as const) {
          openNode({ llmAllowed: true, tutorMode: own }, false, 'SOCRATIC_TUTOR');

          expect(root2().querySelector('[data-ai-level-exceeds]')).toBeNull();
          expect(root2().querySelector('#aiLevelExceeds')).toBeNull();
          expect(levelButtons().every(button => !button.disabled)).toBe(true);
          expect(component.settings().tutorMode).toBe(own);
          expect(component.hasErrors()).toBe(false);
        }
      });

      it('locks the pill and explains why when a student already started an attempt', () => {
        openNode({ llmAllowed: true, tutorMode: 'ASSISTED' }, false);
        fixture.componentRef.setInput('aiLocked', true);
        fixture.detectChanges();

        expect(levelButtons().every(button => button.disabled)).toBe(true);
        expect(root2().querySelector('#aiHint')?.textContent).toContain(
          'Un estudiante ya empezó un intento',
        );
      });

      it('has no pill in a theoretical challenge, which has no tutor to inherit', () => {
        openNode({ llmAllowed: false });
        fixture.componentRef.setInput('type', 'THEORETICAL');
        fixture.detectChanges();

        expect(slot()).toBeNull();
        expect(component.settings().llmAllowed).toBe(false);
      });
    });
  });

  describe('AI usage block', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('settings', settings({ llmAllowed: false }));
      fixture.detectChanges();
    });

    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const chips = (): HTMLButtonElement[] =>
      Array.from(root().querySelectorAll<HTMLButtonElement>('generic-filter-chips button'));
    const aiTutor = (): HTMLButtonElement => chips()[0];
    const aiEval = (): HTMLButtonElement => chips()[1];
    const chipsDescribedBy = (): string | null =>
      root().querySelector('generic-filter-chips')?.getAttribute('aria-describedby') ?? null;
    const evalReason = (): string | null =>
      root().querySelector<HTMLElement>('#aiEvalReason')?.textContent?.trim() ?? null;
    const aiHint = (): HTMLElement => root().querySelector<HTMLElement>('#aiHint')!;

    it('renders disabled state and correct hint for each permission', () => {
      // Default: 'none'
      expect(component.aiPermission()).toBe('none');
      expect(aiTutor().disabled).toBe(true);
      expect(aiTutor().getAttribute('aria-pressed')).toBe('false');
      expect(aiEval().disabled).toBe(true);
      expect(aiEval().getAttribute('aria-pressed')).toBe('false');
      expect(aiHint().textContent).toContain(
        'El uso de IA se habilita al crear el desafío desde un curso.',
      );

      // 'checking'
      fixture.componentRef.setInput('aiPermission', 'checking');
      fixture.detectChanges();
      expect(aiTutor().disabled).toBe(true);
      expect(aiEval().disabled).toBe(true);
      expect(aiHint().textContent).toContain('Verificando si el curso permite IA…');

      // 'denied'
      fixture.componentRef.setInput('aiPermission', 'denied');
      fixture.detectChanges();
      expect(aiTutor().disabled).toBe(true);
      expect(aiEval().disabled).toBe(true);
      expect(aiHint().textContent).toContain('Este curso no tiene habilitado el uso de IA.');
      expect(aiHint().classList).toContain('hint-notice');

      // 'unknown'
      fixture.componentRef.setInput('aiPermission', 'unknown');
      fixture.detectChanges();
      expect(aiTutor().disabled).toBe(true);
      expect(aiEval().disabled).toBe(true);
      expect(aiHint().textContent).toContain('No se pudo verificar si el curso permite IA.');

      // 'allowed'
      fixture.componentRef.setInput('aiPermission', 'allowed');
      fixture.detectChanges();
      expect(aiTutor().disabled).toBe(false);
      // Evaluator still disabled because evaluatorAvailable is false by default
      expect(aiEval().disabled).toBe(true);
      // Usable: no notice on screen; the live region stays for the next one.
      expect(root().querySelector('#aiHint')).toBeNull();
      expect(root().querySelector('.ai-live[aria-live="polite"]')).not.toBeNull();
    });

    it('disables the AI block when card disabled is true', () => {
      fixture.componentRef.setInput('aiPermission', 'allowed');
      fixture.componentRef.setInput('evaluatorAvailable', true);
      fixture.componentRef.setInput('disabled', true);
      fixture.detectChanges();

      expect(aiTutor().disabled).toBe(true);
      expect(aiEval().disabled).toBe(true);
    });

    it('locks AI block when aiLocked is true and displays the edit locked hint', () => {
      fixture.componentRef.setInput('settings', settings({ llmAllowed: true }));
      fixture.componentRef.setInput('aiPermission', 'allowed');
      fixture.componentRef.setInput('aiLocked', true);
      fixture.detectChanges();

      expect(aiTutor().disabled).toBe(true);
      expect(aiTutor().getAttribute('aria-pressed')).toBe('true');
      expect(aiEval().disabled).toBe(true);
      expect(aiHint().textContent).toContain(
        'Un estudiante ya empezó un intento, así que las opciones de IA ya no se pueden cambiar.',
      );

      // Clicking does not change settings
      expect(component.settings().llmAllowed).toBe(true);
      aiTutor().click();
      expect(component.settings().llmAllowed).toBe(true);
    });

    it('turns the Tutor and the Evaluator on and off independently', () => {
      fixture.componentRef.setInput('aiPermission', 'allowed');
      fixture.componentRef.setInput('evaluatorAvailable', true);
      fixture.detectChanges();

      expect(aiTutor().getAttribute('aria-pressed')).toBe('false');
      expect(aiEval().getAttribute('aria-pressed')).toBe('false');

      aiEval().click();
      fixture.detectChanges();
      expect(component.settings().llmAllowed).toBe(false);
      expect(component.aiEvaluator()).toBe(true);
      expect(aiEval().getAttribute('aria-pressed')).toBe('true');

      aiTutor().click();
      fixture.detectChanges();
      expect(component.settings().llmAllowed).toBe(true);
      expect(component.aiEvaluator()).toBe(true);
      expect(aiTutor().getAttribute('aria-pressed')).toBe('true');

      aiEval().click();
      fixture.detectChanges();
      expect(component.settings().llmAllowed).toBe(true);
      expect(component.aiEvaluator()).toBe(false);

      aiTutor().click();
      fixture.detectChanges();
      expect(component.settings().llmAllowed).toBe(false);
      expect(component.aiEvaluator()).toBe(false);
    });

    it('handles Evaluator chip disabled states and translated reasons as visible text', () => {
      fixture.componentRef.setInput('aiPermission', 'allowed');
      fixture.componentRef.setInput('evaluatorAvailable', false);

      // Theoretical reason
      fixture.componentRef.setInput('evaluatorReason', 'theoretical');
      fixture.detectChanges();
      expect(aiEval().disabled).toBe(true);
      expect(chipsDescribedBy()).toBe('aiEvalReason');
      expect(evalReason()).toBe(
        'En teóricos la IA solo sugiere la corrección de respuestas abiertas.',
      );

      // Inline practical reason
      fixture.componentRef.setInput('evaluatorReason', 'inlinePractical');
      fixture.detectChanges();
      expect(aiEval().disabled).toBe(true);
      expect(evalReason()).toBe('La nota con IA solo está disponible en prácticos de repositorio.');

      // Manual grading reason
      fixture.componentRef.setInput('evaluatorReason', 'manual');
      fixture.detectChanges();
      expect(aiEval().disabled).toBe(true);
      expect(evalReason()).toBe('Con corrección manual no se usa la nota con IA.');

      // Clicking disabled evaluator chip does not toggle aiEvaluator
      aiEval().click();
      fixture.detectChanges();
      expect(component.aiEvaluator()).toBe(false);

      // When available, enabled and title removed
      fixture.componentRef.setInput('evaluatorAvailable', true);
      fixture.componentRef.setInput('evaluatorReason', '');
      fixture.detectChanges();
      expect(aiEval().disabled).toBe(false);
      expect(chipsDescribedBy()).toBeNull();
      expect(evalReason()).toBeNull();
    });

    it('announces the notice once and skips the evaluator reason while editing', () => {
      fixture.componentRef.setInput('aiPermission', 'denied');
      fixture.detectChanges();
      expect(aiHint().closest('[aria-live="polite"]')).not.toBeNull();
      // One live region around the notice, never a second one inside it.
      expect(aiHint().querySelectorAll('[aria-live]').length).toBe(0);
      expect(root().textContent?.split(aiHint().textContent?.trim() ?? '\u0000').length).toBe(2);

      fixture.componentRef.setInput('aiPermission', 'allowed');
      fixture.componentRef.setInput('evaluatorAvailable', false);
      fixture.componentRef.setInput('evaluatorReason', 'manual');
      fixture.detectChanges();
      // The reason is on screen and read with the chips.
      expect(evalReason()).not.toBeNull();
      expect(root().querySelector('#aiEvalReason')?.classList).toContain('hint-notice');

      fixture.componentRef.setInput('aiLocked', true);
      fixture.detectChanges();
      expect(evalReason()).toBeNull();
      expect(chipsDescribedBy()).toBeNull();
    });

    it('offers a real retry button only when the permission could not be verified', () => {
      let retryCount = 0;
      component.aiRetry.subscribe(() => {
        retryCount++;
      });
      const retry = (): HTMLButtonElement | null =>
        root().querySelector<HTMLButtonElement>('#aiHint button.ai-retry');

      for (const state of ['allowed', 'denied', 'checking', 'none'] as const) {
        fixture.componentRef.setInput('aiPermission', state);
        fixture.detectChanges();
        expect(retry()).toBeNull();
        expect(root().querySelector('#aiHint')?.getAttribute('tabindex') ?? null).toBeNull();
      }

      fixture.componentRef.setInput('aiPermission', 'unknown');
      fixture.detectChanges();
      expect(aiHint().getAttribute('role')).toBeNull();
      expect(retry()?.type).toBe('button');
      expect(retry()?.textContent?.trim()).toBe('Reintentar');
      retry()!.click();
      expect(retryCount).toBe(1);

      // Editing never verifies the permission, so there is nothing to retry.
      fixture.componentRef.setInput('aiLocked', true);
      fixture.detectChanges();
      expect(retry()).toBeNull();
      expect(retryCount).toBe(1);
    });
  });
});
