import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { ItemIconPickerComponent } from '../item-icon-picker/item-icon-picker.component';
import { OfferFormComponent } from './offer-form.component';
import { BaseTemplate, CourseCatalogManageOffer } from '../../data-access/catalog-manage.models';

/**
 * Picks a template as the professor does: the form no longer fills the price in, so the professor
 * types the template's suggested price right after (the flows below need a price to go on).
 */
function pickTemplate(form: OfferFormComponent, templateId: string): void {
  form.onTemplateChange(templateId);
  const template = form.templates().find(t => t.templateId === templateId);
  if (template) form.coinPrice.set(String(template.defaultCoinPrice));
}

/**
 * Templates as `GET /api/market/templates` actually returns them: the default
 * configuration carries no `itemType` discriminator and every field that does
 * not apply to the item type comes back as `null`.
 */
const SHIELD_TEMPLATE: BaseTemplate = {
  templateId: 'tpl-shield-base',
  itemType: 'SHIELD',
  name: 'Escudo Base',
  description: 'Protege al alumno cuando falla un desafío.',
  icon: 'shield-rune',
  defaultCoinPrice: 350,
  parameters: [],
  defaultConfiguration: {
    charges: 2,
    applicableChallenges: 'PRACTICAL_ONLY',
    multiplier: null,
    boostMode: null,
    durationMinutes: null,
    attempts: null,
    consumptionRule: null,
    livesGranted: null,
    effectSummary: null,
  },
};

const LIFE_TEMPLATE: BaseTemplate = {
  templateId: 'tpl-life-potion',
  itemType: 'LIFE',
  name: 'Poción de Vida Base',
  defaultCoinPrice: 500,
  parameters: [],
  defaultConfiguration: {
    charges: null,
    applicableChallenges: null,
    multiplier: null,
    boostMode: null,
    durationMinutes: null,
    attempts: null,
    consumptionRule: null,
    livesGranted: 1,
    effectSummary: null,
  },
};

const BOOST_XP_TEMPLATE: BaseTemplate = {
  templateId: 'tpl-boost-xp',
  itemType: 'BOOST_XP',
  name: 'Elixir de Sabiduría (XP)',
  defaultCoinPrice: 400,
  parameters: [],
  defaultConfiguration: {
    charges: null,
    applicableChallenges: null,
    multiplier: 1.5,
    boostMode: 'TTL',
    durationMinutes: 120,
    attempts: null,
    consumptionRule: null,
    livesGranted: null,
    effectSummary: null,
  },
};

const BOOST_COINS_TEMPLATE: BaseTemplate = {
  templateId: 'tpl-boost-coins',
  itemType: 'BOOST_COINS',
  name: 'Imán de Monedas',
  defaultCoinPrice: 300,
  parameters: [],
  defaultConfiguration: {
    charges: null,
    applicableChallenges: null,
    multiplier: 2,
    boostMode: 'PER_EXAM',
    durationMinutes: null,
    attempts: 3,
    consumptionRule: 'CONSUME_ON_PASS_ONLY',
    livesGranted: null,
  },
};

const ALL_TEMPLATES = [SHIELD_TEMPLATE, LIFE_TEMPLATE, BOOST_XP_TEMPLATE, BOOST_COINS_TEMPLATE];

describe('OfferFormComponent', () => {
  let fixture: ComponentFixture<OfferFormComponent>;
  let component: OfferFormComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [OfferFormComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(OfferFormComponent);
    fixture.componentRef.setInput('cohortEndDate', '2099-11-30');
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  function fillCommonFields(): void {
    component.templateId.set('tpl-shield-base');
    component.customName.set('Escudo Rúnico');
    component.customDescription.set('Protege contra un fallo en exámenes prácticos.');
    component.coinPrice.set('350');
  }

  describe('onTemplateChange: seeding the form from the picked template', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('templates', ALL_TEMPLATES);
      fixture.detectChanges();
    });

    /** Every mechanics field, so a test can assert none of them holds "null". */
    function mechanicsFields(): string[] {
      return [
        component.charges(),
        component.applicableChallenges(),
        component.multiplier(),
        component.boostMode(),
        component.durationMinutes(),
        component.attempts(),
        component.consumptionRule(),
        component.livesGranted(),
      ];
    }

    it('seeds a SHIELD template from its own fields, not from the boost ones', () => {
      pickTemplate(component, 'tpl-shield-base');

      expect(component.itemType()).toBe('SHIELD');
      expect(component.coinPrice()).toBe('350');
      expect(component.charges()).toBe('2');
      expect(component.applicableChallenges()).toBe('PRACTICAL_ONLY');
      expect(component.multiplier()).toBe('');
      expect(component.boostMode()).toBe('');
    });

    it('seeds a LIFE template with its granted lives', () => {
      pickTemplate(component, 'tpl-life-potion');

      expect(component.itemType()).toBe('LIFE');
      expect(component.livesGranted()).toBe('1');
      expect(component.charges()).toBe('');
    });

    it('seeds a TTL boost with its duration and leaves the per-exam fields empty', () => {
      pickTemplate(component, 'tpl-boost-xp');

      expect(component.itemType()).toBe('BOOST_XP');
      expect(component.multiplier()).toBe('1.5');
      expect(component.boostMode()).toBe('TTL');
      expect(component.durationMinutes()).toBe('120');
      expect(component.attempts()).toBe('');
      expect(component.consumptionRule()).toBe('');
    });

    it('seeds a per-exam boost with its attempts and consumption rule', () => {
      pickTemplate(component, 'tpl-boost-coins');

      expect(component.itemType()).toBe('BOOST_COINS');
      // The template sends 2; it is shown with one decimal.
      expect(component.multiplier()).toBe('2.0');
      expect(component.attempts()).toBe('3');
      expect(component.consumptionRule()).toBe('CONSUME_ON_PASS_ONLY');
      expect(component.durationMinutes()).toBe('');
    });

    it('seeds a boost without template scope with tpi-market defaults: all challenges, usable in exams', () => {
      component.usableInExams.set(false);

      pickTemplate(component, 'tpl-boost-xp');

      expect(component.applicableChallenges()).toBe('ALL');
      expect(component.usableInExams()).toBe(true);
    });

    it('seeds a boost with the scope and exam flag of its template', () => {
      fixture.componentRef.setInput('templates', [
        {
          ...BOOST_COINS_TEMPLATE,
          defaultConfiguration: {
            ...BOOST_COINS_TEMPLATE.defaultConfiguration,
            applicableChallenges: 'PRACTICAL_ONLY',
            usableInExams: false,
          },
        },
      ]);
      fixture.detectChanges();

      pickTemplate(component, 'tpl-boost-coins');

      expect(component.applicableChallenges()).toBe('PRACTICAL_ONLY');
      expect(component.usableInExams()).toBe(false);
    });

    it('never leaves the literal "null" in a field, whichever template is picked', () => {
      for (const template of ALL_TEMPLATES) {
        pickTemplate(component, template.templateId);

        expect(mechanicsFields()).not.toContain('null');
      }
    });

    it('builds a publish payload with the real template id after seeding', () => {
      pickTemplate(component, 'tpl-shield-base');
      component.customName.set('Escudo Rúnico de Laboratorio');
      component.customDescription.set('Protege contra un fallo en exámenes prácticos.');

      expect(component.isValid()).toBe(true);
    });
  });

  describe('per-type validation (create mode)', () => {
    it('requires charges and applicableChallenges for SHIELD', () => {
      fillCommonFields();
      component.itemType.set('SHIELD');

      expect(component.isValid()).toBe(false);

      component.charges.set('2');
      component.applicableChallenges.set('ALL');

      expect(component.isValid()).toBe(true);
    });

    it('requires livesGranted for LIFE', () => {
      fillCommonFields();
      component.itemType.set('LIFE');

      expect(component.isValid()).toBe(false);

      component.livesGranted.set('1');

      expect(component.isValid()).toBe(true);
    });

    it('requires multiplier, boostMode, and mode-specific fields for BOOST_XP', () => {
      fillCommonFields();
      component.itemType.set('BOOST_XP');
      component.applicableChallenges.set('ALL');
      component.multiplier.set('1.5');
      component.boostMode.set('TTL');

      expect(component.isValid()).toBe(false);

      component.durationMinutes.set('120');

      expect(component.isValid()).toBe(true);
    });

    it('requires where a boost applies, like a shield', () => {
      fillCommonFields();
      component.itemType.set('BOOST_XP');
      component.multiplier.set('1.5');
      component.boostMode.set('TTL');
      component.durationMinutes.set('120');

      expect(component.applicableChallengesRawError()).not.toBe('');
      expect(component.isValid()).toBe(false);

      component.applicableChallenges.set('THEORETICAL_ONLY');

      expect(component.isValid()).toBe(true);
    });

    it('requires attempts and consumptionRule for a PER_EXAM boost', () => {
      fillCommonFields();
      component.itemType.set('BOOST_COINS');
      component.applicableChallenges.set('ALL');
      component.multiplier.set('2');
      component.boostMode.set('PER_EXAM');

      expect(component.isValid()).toBe(false);

      component.attempts.set('3');
      component.consumptionRule.set('CONSUME_ON_PASS_ONLY');

      expect(component.isValid()).toBe(true);
    });

    it('requires a template to be picked', () => {
      component.customName.set('Escudo Rúnico');
      component.customDescription.set('Protege contra un fallo en exámenes prácticos.');
      component.coinPrice.set('350');
      component.itemType.set('SHIELD');
      component.charges.set('2');
      component.applicableChallenges.set('ALL');

      expect(component.isValid()).toBe(false);
      expect(component.templateIdError()).toContain('plantilla');
    });

    it('flags a decimal typed into an integer field instead of silently rounding it', () => {
      fillCommonFields();
      component.itemType.set('LIFE');
      component.onIntFieldChange('livesGranted', component.livesGranted, '2.5');

      expect(component.livesGranted()).toBe('2.5');
      expect(component.livesGrantedRawError()).toContain('número entero de 1 a 10');
    });

    it('flags item mechanics above the caps of the form', () => {
      fillCommonFields();
      component.itemType.set('LIFE');
      component.onIntFieldChange('livesGranted', component.livesGranted, '10');
      expect(component.livesGrantedRawError()).toBe('');
      component.onIntFieldChange('livesGranted', component.livesGranted, '11');
      expect(component.livesGrantedRawError()).toContain('de 1 a 10');

      component.itemType.set('SHIELD');
      component.onIntFieldChange('charges', component.charges, '100');
      expect(component.chargesRawError()).toContain('a 99');

      component.itemType.set('BOOST_XP');
      component.boostMode.set('TTL');
      component.onDecimalFieldChange('multiplier', component.multiplier, '10.01');
      expect(component.multiplierRawError()).toContain('x10');
      component.onIntFieldChange('durationMinutes', component.durationMinutes, '20161');
      expect(component.durationMinutesRawError()).toContain('20160');

      component.boostMode.set('PER_EXAM');
      component.onIntFieldChange('attempts', component.attempts, '100');
      expect(component.attemptsRawError()).toContain('a 99');
    });
  });

  describe('multiplier minimum from the template (US-3684 T03)', () => {
    /** BOOST_XP template declaring tpi-market's inclusive minimum multiplier. */
    const MIN_BOOST_TEMPLATE: BaseTemplate = {
      ...BOOST_XP_TEMPLATE,
      templateId: 'tpl-boost-xp-min',
      parameters: [
        {
          name: 'multiplier',
          label: 'Multiplicador',
          type: 'DECIMAL',
          required: true,
          minValue: 1.1,
        },
      ],
    };

    beforeEach(() => {
      fixture.componentRef.setInput('templates', [MIN_BOOST_TEMPLATE]);
      fixture.detectChanges();
      pickTemplate(component, 'tpl-boost-xp-min');
    });

    it('accepts the minimum itself, since it is inclusive', () => {
      component.onDecimalFieldChange('multiplier', component.multiplier, '1.10');

      expect(component.multiplierRawError()).toBe('');
    });

    it('rejects a value below the minimum and says "al menos"', () => {
      component.onDecimalFieldChange('multiplier', component.multiplier, '1.09');

      expect(component.multiplierRawError()).toBe(
        'El multiplicador tiene que ser de al menos 1.1.',
      );
    });

    it('still rejects 0 when the template declares no minimum', () => {
      fixture.componentRef.setInput('templates', [BOOST_XP_TEMPLATE]);
      pickTemplate(component, 'tpl-boost-xp');
      component.multiplier.set('0');

      expect(component.multiplierRawError()).toContain('mayor que 0');
    });
  });

  describe('post-purchase duration removal (Task #9330)', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('templates', ALL_TEMPLATES);
      fixture.detectChanges();
    });

    it('does not carry an item validity key in the publish request', () => {
      pickTemplate(component, 'tpl-shield-base');
      component.customName.set('Escudo');
      component.customDescription.set('Protege');

      const request = component.buildPublishRequest();

      expect('itemValidityDays' in request).toBe(false);
      expect('item_validity_days' in request).toBe(false);
    });
  });

  describe('publication duration', () => {
    it('converts days to whole minutes', () => {
      component.publicationDays.set('7');
      expect(component.buildPublishRequest().publicationDurationMinutes).toBe(10080);
    });
    it('uses zero for until the cohort ends', () => {
      expect(component.buildPublishRequest().publicationDurationMinutes).toBe(0);
    });
    it('rejects fractional days and totals above the cohort cutoff', () => {
      component.publicationDays.set('1.5');
      expect(component.publicationDurationRawError()).not.toBe('');
      component.publicationDays.set('99999999');
      expect(component.publicationDurationRawError()).not.toBe('');
    });

    describe('picker', () => {
      const two = (n: number): string => String(n).padStart(2, '0');
      const local = (d: Date): string =>
        `${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())}T${two(d.getHours())}:${two(d.getMinutes())}`;

      it('fills the days, hours and minutes from a picked expiry and shows the same minute back', () => {
        const picked = local(new Date(Date.now() + (2 * 1440 + 3 * 60 + 7) * 60000));

        component.onUntilChange(picked);

        expect(component.publicationDays()).toBe('2');
        expect(component.publicationHours()).toBe('3');
        expect(Number(component.publicationMinutes())).toBeGreaterThanOrEqual(6);
        expect(component.publicationUntil()).toBe(picked);
      });

      it('starts the own expiry a week out (or at the cohort limit) and drops it with the checkbox', () => {
        component.toggleExpiry(true);

        expect(component.publicationDuration()).toBe(
          Math.min(7 * 1440, component.remainingMinutes()),
        );

        component.toggleExpiry(false);

        expect(component.publicationDuration()).toBe(0);
      });

      it('goes back to no own expiry when the expiry is removed', () => {
        component.publicationDays.set('3');

        component.clearUntil();

        expect(component.publicationDuration()).toBe(0);
        expect(component.publicationUntil()).toBe('');
      });

      it('leaves the fields alone while only the date or the time is set, or the date is past', () => {
        component.publicationDays.set('4');

        component.onUntilChange('');
        component.onUntilChange(local(new Date(Date.now() - 86400000)));

        expect(component.publicationDays()).toBe('4');
      });

      it('drops the expiry when its date or time is cleared, keeping the fields open and empty', () => {
        component.toggleExpiry(true);
        const [date] = component.publicationUntil().split('T');

        component.onUntilPartsChange(date, '');

        expect(component.publicationUntil()).toBe('');
        expect(component.expiryOn()).toBe(true);
        expect(component.untilTime()).toBe('');
        expect(component.untilDate()).toBe(date);
      });

      it('rejects a time already past today and blocks moving on until it is fixed', () => {
        component.toggleExpiry(true);
        const [date, time] = local(new Date(Date.now() - 5 * 60000)).split('T');

        component.onUntilPartsChange(date, time);

        expect(component.publicationUntil()).toBe('');
        expect(component.untilCleared()).toBe(true);
        component.onNext(new Event('submit'));
        expect(component.durationSubmitError()).toBe(true);

        const [later, laterTime] = local(new Date(Date.now() + 3 * 3600000)).split('T');
        component.onUntilPartsChange(later, laterTime);
        expect(component.untilCleared()).toBe(false);
        expect(component.publicationUntil()).toBe(`${later}T${laterTime}`);
      });
    });
  });

  describe('multiplier shown with at least one decimal (US-3684 T03)', () => {
    it('adds ".0" to a whole number when leaving the field, not while typing', () => {
      component.onDecimalFieldChange('multiplier', component.multiplier, '2');
      expect(component.multiplier()).toBe('2');

      component.onDecimalFieldBlur(component.multiplier);

      expect(component.multiplier()).toBe('2.0');
    });

    it('leaves values that already have decimals, or no value, unchanged', () => {
      component.multiplier.set('1.25');
      component.onDecimalFieldBlur(component.multiplier);
      expect(component.multiplier()).toBe('1.25');

      component.multiplier.set('');
      component.onDecimalFieldBlur(component.multiplier);
      expect(component.multiplier()).toBe('');
    });

    it('completes a trailing dot', () => {
      component.multiplier.set('3.');
      component.onDecimalFieldBlur(component.multiplier);

      expect(component.multiplier()).toBe('3.0');
    });

    it('formats the leaving of the real input field', () => {
      fixture.componentRef.setInput('templates', ALL_TEMPLATES);
      pickTemplate(component, 'tpl-boost-xp');
      component.activeStepId.set('mechanics');
      component.multiplier.set('4');
      fixture.detectChanges();

      const multiplierInput = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('generic-input'),
      ).find(el => el.textContent?.includes('Multiplicador'));
      multiplierInput
        ?.querySelector('input')
        ?.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));

      expect(component.multiplier()).toBe('4.0');
    });

    it('shows the preview with one decimal and still sends a plain number', () => {
      fillCommonFields();
      component.itemType.set('BOOST_COINS');
      component.multiplier.set('2');
      component.boostMode.set('PER_EXAM');

      expect(component.previewEffectSummary()).toContain('x2.0');

      component.onDecimalFieldBlur(component.multiplier);

      const configuration = component.buildConfiguration() as { multiplier?: number };
      expect(configuration.multiplier).toBe(2);
    });
  });

  describe('preview effect line: singular and plural', () => {
    const lifeCases: readonly (readonly [string, string])[] = [
      ['1', 'Restaura +1 vida para desafíos'],
      ['3', 'Restaura +3 vidas para desafíos'],
    ];
    for (const [lives, text] of lifeCases) {
      it(`writes a life offer of ${lives} as "${text}"`, () => {
        component.itemType.set('LIFE');
        component.livesGranted.set(lives);

        expect(component.previewEffectSummary()).toBe(text);
      });
    }

    const shieldCases: readonly (readonly [string, string])[] = [
      ['1', 'Absorbe hasta 1 fallo de pruebas'],
      ['2', 'Absorbe hasta 2 fallos de pruebas'],
    ];
    for (const [charges, text] of shieldCases) {
      it(`writes a shield of ${charges} charge(s) as "${text}"`, () => {
        component.itemType.set('SHIELD');
        component.charges.set(charges);

        expect(component.previewEffectSummary()).toBe(text);
      });
    }

    const attemptCases: readonly (readonly [string, string])[] = [
      ['1', '(1 intento)'],
      ['3', '(3 intentos)'],
    ];
    for (const [attempts, text] of attemptCases) {
      it(`writes a per-exam boost of ${attempts} attempt(s) as "${text}"`, () => {
        component.itemType.set('BOOST_XP');
        component.multiplier.set('2');
        component.boostMode.set('PER_EXAM');
        component.attempts.set(attempts);

        expect(component.previewEffectSummary()).toContain(text);
      });
    }
  });

  describe('unsaved changes tracking (US-11556)', () => {
    const loaded: CourseCatalogManageOffer = {
      id: 7,
      courseId: 'COURSE_PROG4_2026',
      templateId: 'tpl-shield-base',
      itemType: 'SHIELD',
      customName: 'Escudo Rúnico',
      customDescription: 'Protege',
      coinPrice: 350,
      totalStock: 10,
      unitsSold: 2,
      icon: { shape: 1, variant: 'default' },
      availableStock: 8,
      active: true,
      configuration: {
        itemType: 'SHIELD',
        charges: 2,
        applicableChallenges: 'ALL',
        usableInExams: true,
      },
    };

    it('is clean when created and dirty once a field changes', () => {
      expect(component.isDirty()).toBe(false);

      component.customName.set('Escudo nuevo');
      expect(component.isDirty()).toBe(true);

      component.customName.set('');
      expect(component.isDirty()).toBe(false);
    });

    it('is clean with the loaded offer and dirty only when it differs from it', () => {
      fixture.componentRef.setInput('mode', 'edit');
      fixture.componentRef.setInput('initialValue', loaded);
      fixture.detectChanges();
      expect(component.isDirty()).toBe(false);

      component.coinPrice.set('400');
      expect(component.isDirty()).toBe(true);

      component.coinPrice.set('350');
      expect(component.isDirty()).toBe(false);
    });

    it('stops being dirty after markSaved', () => {
      component.customName.set('Escudo nuevo');
      expect(component.isDirty()).toBe(true);

      component.markSaved();
      expect(component.isDirty()).toBe(false);
    });
  });

  describe('buildConfiguration', () => {
    it('builds a SHIELD configuration without inventing a consumptionRule fallback', () => {
      component.itemType.set('SHIELD');
      component.charges.set('2');
      component.applicableChallenges.set('ALL');
      component.usableInExams.set(false);

      expect(component.buildConfiguration()).toEqual({
        itemType: 'SHIELD',
        charges: 2,
        applicableChallenges: 'ALL',
        usableInExams: false,
      });
    });

    it('loads and shows the exam setting of an existing shield offer', () => {
      fixture.componentRef.setInput('mode', 'edit');
      fixture.componentRef.setInput('initialValue', {
        id: 7,
        courseId: 'COURSE_PROG4_2026',
        templateId: 'tpl-shield-base',
        itemType: 'SHIELD',
        customName: 'Escudo Rúnico',
        coinPrice: 350,
        unitsSold: 0,
        icon: { shape: 1, variant: 'default' },
        active: true,
        configuration: {
          itemType: 'SHIELD',
          charges: 2,
          applicableChallenges: 'ALL',
          usableInExams: false,
        },
      } satisfies CourseCatalogManageOffer);
      fixture.detectChanges();
      component.goToStep('mechanics');
      fixture.detectChanges();

      expect(component.usableInExams()).toBe(false);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('dl.summary')?.textContent,
      ).toContain('No se permite en exámenes');
    });

    it('builds a PER_EXAM boost configuration using the real consumptionRule, never FIRST_ATTEMPT', () => {
      component.itemType.set('BOOST_XP');
      component.multiplier.set('1.5');
      component.boostMode.set('PER_EXAM');
      component.attempts.set('3');
      component.consumptionRule.set('CONSUME_ON_PASS_ONLY');
      component.applicableChallenges.set('PRACTICAL_ONLY');
      component.usableInExams.set(false);

      const config = component.buildConfiguration();

      expect(config).toEqual({
        itemType: 'BOOST_XP',
        multiplier: 1.5,
        boostMode: 'PER_EXAM',
        durationMinutes: undefined,
        attempts: 3,
        consumptionRule: 'CONSUME_ON_PASS_ONLY',
        applicableChallenges: 'PRACTICAL_ONLY',
        usableInExams: false,
      });
    });

    it('loads and shows the scope and exam setting of an existing boost offer', () => {
      fixture.componentRef.setInput('mode', 'edit');
      fixture.componentRef.setInput('initialValue', {
        id: 8,
        courseId: 'COURSE_PROG4_2026',
        templateId: 'tpl-boost-xp',
        itemType: 'BOOST_XP',
        customName: 'Elixir',
        coinPrice: 400,
        unitsSold: 0,
        icon: { shape: 1, variant: 'default' },
        active: true,
        configuration: {
          itemType: 'BOOST_XP',
          multiplier: 1.5,
          boostMode: 'TTL',
          durationMinutes: 120,
          applicableChallenges: 'PRACTICAL_ONLY',
          usableInExams: false,
        },
      } satisfies CourseCatalogManageOffer);
      fixture.detectChanges();
      component.goToStep('mechanics');
      fixture.detectChanges();

      const summary =
        (fixture.nativeElement as HTMLElement).querySelector('dl.summary')?.textContent ?? '';
      expect(component.applicableChallenges()).toBe('PRACTICAL_ONLY');
      expect(summary).toContain('Solo prácticos');
      expect(summary).toContain('No se permite en exámenes');
    });

    it('builds a LIFE configuration', () => {
      component.itemType.set('LIFE');
      component.livesGranted.set('2');

      expect(component.buildConfiguration()).toEqual({ itemType: 'LIFE', livesGranted: 2 });
    });
  });

  describe('item icon (US-13382)', () => {
    const stored: CourseCatalogManageOffer = {
      id: 9,
      courseId: 'COURSE_PROG4_2026',
      templateId: 'tpl-life-potion',
      itemType: 'LIFE',
      customName: 'Vida extra',
      coinPrice: 200,
      unitsSold: 3,
      icon: { shape: 3, variant: 'emerald' },
      active: true,
      configuration: { itemType: 'LIFE', livesGranted: 1 },
    };

    beforeEach(() => {
      fixture.componentRef.setInput('templates', ALL_TEMPLATES);
      fixture.detectChanges();
    });

    it('starts a new offer on shape 1 and the classic colour, and publishes them', () => {
      pickTemplate(component, 'tpl-shield-base');
      fillCommonFields();

      const request = component.buildPublishRequest();
      expect(request.iconShape).toBe(1);
      expect(request.iconVariant).toBe('default');
    });

    it('publishes the picked shape and colour', () => {
      pickTemplate(component, 'tpl-shield-base');
      fillCommonFields();
      component.iconShape.set(4);
      component.iconVariant.set('amber');

      const request = component.buildPublishRequest();
      expect([request.iconShape, request.iconVariant]).toEqual([4, 'amber']);
    });

    it('goes back to shape 1 and the classic colour when the item type changes', () => {
      pickTemplate(component, 'tpl-shield-base');
      component.iconShape.set(4);
      component.iconVariant.set('emerald');

      pickTemplate(component, 'tpl-boost-xp');

      expect(component.iconShape()).toBe(1);
      expect(component.iconVariant()).toBe('default');
    });

    it('reads the stored icon when editing and sends it back with the update', () => {
      fixture.componentRef.setInput('mode', 'edit');
      fixture.componentRef.setInput('initialValue', stored);
      fixture.detectChanges();

      expect(component.iconShape()).toBe(3);
      expect(component.iconVariant()).toBe('emerald');
      expect(component.cards()[0]?.tier).toBe(3);
      const request = component.buildUpdateRequest();
      expect([request.iconShape, request.iconVariant]).toEqual([3, 'emerald']);
    });

    it('counts a new icon as an unsaved change, even after sales', () => {
      fixture.componentRef.setInput('mode', 'edit');
      fixture.componentRef.setInput('initialValue', stored);
      fixture.detectChanges();
      expect(component.isDirty()).toBe(false);

      component.iconShape.set(1);
      expect(component.isDirty()).toBe(true);
      component.iconShape.set(3);
      component.iconVariant.set('amber');
      expect(component.isDirty()).toBe(true);
      expect(component.buildUpdateRequest().iconVariant).toBe('amber');
    });
  });

  describe('buildUpdateRequest', () => {
    it('sends "" to clear the description instead of omitting it', () => {
      component.customName.set('Escudo Rúnico');
      component.coinPrice.set('350');
      component.customDescription.set('');

      expect(component.buildUpdateRequest().customDescription).toBe('');
    });

    it('sends unlimitedStock: true when totalStock is left empty', () => {
      component.customName.set('Escudo Rúnico');
      component.coinPrice.set('350');
      component.totalStock.set('');

      expect(component.buildUpdateRequest().unlimitedStock).toBe(true);
    });

    it('sends a finite totalStock with unlimitedStock: false', () => {
      component.customName.set('Escudo Rúnico');
      component.coinPrice.set('350');
      component.totalStock.set('10');

      const request = component.buildUpdateRequest();
      expect(request.totalStock).toBe(10);
      expect(request.unlimitedStock).toBe(false);
    });
  });

  describe('edit mode: expired publication (US-6518 T03)', () => {
    const expiredOffer: CourseCatalogManageOffer = {
      id: 7,
      courseId: 'COURSE_PROG4_2026',
      templateId: 'tpl-shield-base',
      itemType: 'SHIELD',
      customName: 'Escudo de temporada',
      coinPrice: 200,
      unitsSold: 0,
      icon: { shape: 1, variant: 'default' },
      // tpi-market keeps the stored flag on after the deadline.
      active: true,
      publicationExpiresAt: '2020-01-01T00:00:00',
      configuration: {
        itemType: 'SHIELD',
        charges: 1,
        applicableChallenges: 'ALL',
        usableInExams: true,
      },
    };

    function editExpired(offer: CourseCatalogManageOffer = expiredOffer): void {
      fixture.componentRef.setInput('mode', 'edit');
      fixture.componentRef.setInput('initialValue', offer);
      fixture.detectChanges();
      component.goToStep('pricing');
      fixture.detectChanges();
    }

    it('hides the active switch and explains that the offer cannot be reactivated', () => {
      editExpired();
      const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

      expect(component.isExpired()).toBe(true);
      expect(text).toContain('Publicación vencida');
      expect(text).toContain('no puede reactivarse');
      expect((fixture.nativeElement as HTMLElement).querySelector('generic-switch')).toBeNull();
    });

    it('leaves active out of the update so other edits are not rejected', () => {
      editExpired();
      component.customDescription.set('Nueva descripción');

      const request = component.buildUpdateRequest();
      expect('active' in request).toBe(false);
      expect(request.customDescription).toBe('Nueva descripción');
    });

    it('still sends active and shows the deadline for a publication that has not ended', () => {
      editExpired({ ...expiredOffer, publicationExpiresAt: '2999-12-31T12:00:00' });

      expect(component.isExpired()).toBe(false);
      expect(component.buildUpdateRequest().active).toBe(true);
      expect((fixture.nativeElement as HTMLElement).textContent).toContain('Publicada hasta el');
    });

    it('shows the backend error for the active field under the switch', () => {
      fixture.componentRef.setInput('serverErrors', {
        active: 'Una oferta vencida no puede reactivarse; publique una nueva oferta',
      });
      editExpired({ ...expiredOffer, publicationExpiresAt: undefined });

      expect(
        (fixture.nativeElement as HTMLElement).querySelector('.toggle-error')?.textContent,
      ).toContain('no puede reactivarse');
    });
  });

  describe('edit mode: total stock floor', () => {
    const offer: CourseCatalogManageOffer = {
      id: 1,
      courseId: 'COURSE_PROG4_2026',
      templateId: 'tpl-shield-base',
      itemType: 'SHIELD',
      customName: 'Escudo Rúnico',
      coinPrice: 350,
      totalStock: 10,
      unitsSold: 4,
      icon: { shape: 1, variant: 'default' },
      availableStock: 6,
      active: true,
      configuration: {
        itemType: 'SHIELD',
        charges: 2,
        applicableChallenges: 'ALL',
        usableInExams: true,
      },
    };

    it('rejects a totalStock below the units already sold', () => {
      fixture.componentRef.setInput('mode', 'edit');
      fixture.componentRef.setInput('initialValue', offer);
      fixture.detectChanges();

      component.totalStock.set('3');

      expect(component.totalStockRawError()).toContain('4 unidades ya vendidas');
    });
  });

  describe('edit mode: multiplier shown with one decimal (US-3684 T03)', () => {
    it('shows a whole multiplier of the offer being edited as "2.0"', () => {
      const boostOffer: CourseCatalogManageOffer = {
        id: 2,
        courseId: 'COURSE_PROG4_2026',
        templateId: 'tpl-boost-coins',
        itemType: 'BOOST_COINS',
        customName: 'Imán de Monedas',
        coinPrice: 300,
        unitsSold: 0,
        icon: { shape: 1, variant: 'default' },
        active: true,
        configuration: {
          itemType: 'BOOST_COINS',
          multiplier: 2,
          boostMode: 'PER_EXAM',
          attempts: 3,
          consumptionRule: 'CONSUME_ON_PASS_ONLY',
        },
      };

      fixture.componentRef.setInput('mode', 'edit');
      fixture.componentRef.setInput('initialValue', boostOffer);
      fixture.detectChanges();

      expect(component.multiplier()).toBe('2.0');
    });
  });

  describe('wizard (redesigned editor)', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const text = (): string => (host().textContent ?? '').replace(/\s+/g, ' ');
    const stepButtons = (): HTMLButtonElement[] =>
      Array.from(host().querySelectorAll<HTMLButtonElement>('generic-stepper .tpi-step-btn'));
    const footerButtons = (): HTMLButtonElement[] =>
      Array.from(host().querySelectorAll<HTMLButtonElement>('.offer-actions button'));
    const footerLabels = (): string[] => footerButtons().map(b => (b.textContent ?? '').trim());

    function buttonByLabel(prefix: string): HTMLButtonElement {
      const button = footerButtons().find(b => (b.textContent ?? '').trim().startsWith(prefix));
      if (!button)
        throw new Error(`No footer button "${prefix}" in: ${footerLabels().join(' | ')}`);
      return button;
    }

    function click(prefix: string): void {
      buttonByLabel(prefix).click();
      fixture.detectChanges();
    }

    /** Finds a control by its label text, whether the label wraps it or points to it with `for`. */
    function control(label: string): HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement {
      const labelEl = Array.from(host().querySelectorAll('label')).find(l =>
        (l.textContent ?? '').trim().startsWith(label),
      );
      const el = labelEl?.htmlFor
        ? host().querySelector(`#${CSS.escape(labelEl.htmlFor)}`)
        : labelEl?.querySelector('input, textarea, select');
      if (!el) throw new Error(`No field "${label}"`);
      return el as HTMLInputElement;
    }

    function type(label: string, value: string): void {
      const el = control(label);
      el.value = value;
      el.dispatchEvent(new Event(el instanceof HTMLSelectElement ? 'change' : 'input'));
      fixture.detectChanges();
    }

    function pickType(templateId: string): void {
      const radio = host().querySelector<HTMLInputElement>(
        `input[type="radio"][value="${templateId}"]`,
      );
      if (!radio) throw new Error(`No type card ${templateId}`);
      radio.click();
      const template = component.templates().find(t => t.templateId === templateId);
      if (template && !component.coinPrice()) {
        component.coinPrice.set(String(template.defaultCoinPrice));
      }
      fixture.detectChanges();
    }

    beforeEach(() => {
      fixture.componentRef.setInput('templates', ALL_TEMPLATES);
      fixture.detectChanges();
    });

    it('opens on the type step with the four steps, the later ones locked', () => {
      expect(stepButtons().map(b => b.textContent?.replace(/\s+/g, ' ').trim())).toEqual([
        '1 Tipo',
        '2 Información',
        '3 Precio y stock',
        '4 Mecánica',
      ]);
      expect(stepButtons().map(b => b.disabled)).toEqual([false, true, true, true]);
      expect(text()).toContain('Elegí qué vas a vender');
      expect(host().querySelector('app-help-hint')).not.toBeNull();
    });

    it('renders one radio card per template, named after the template', () => {
      const radios = host().querySelectorAll('input[type="radio"]');
      expect(radios.length).toBe(ALL_TEMPLATES.length);
      expect(text()).toContain('Escudo Base');
      expect(text()).toContain('Protege al alumno cuando falla un desafío.');
    });

    it('labels the footer per step: Cancelar, Volver a, Siguiente and the final action', () => {
      expect(footerLabels()).toEqual(['Cancelar', 'Siguiente: información']);

      pickType('tpl-shield-base');
      click('Siguiente');
      expect(footerLabels()).toEqual(['Volver a tipo', 'Siguiente: precio y stock']);

      type('Nombre de la oferta', 'Escudo');
      type('Descripción', 'Protege.');
      click('Siguiente');
      expect(footerLabels()).toEqual(['Volver a información', 'Siguiente: mecánica']);

      click('Siguiente');
      expect(footerLabels()).toEqual(['Volver a precio y stock', 'Publicar oferta']);
      expect(host().querySelector('.offer-actions .tpi-btn-primary')).not.toBeNull();
    });

    it('does not advance without a type and says why in the footer alert', () => {
      click('Siguiente');

      expect(host().querySelector('.offer-actions [role="alert"]')?.textContent).toContain(
        'Elegí un tipo de ítem para seguir.',
      );
      expect(text()).toContain('Elegí qué vas a vender');
    });

    it('flags an empty name under the field and focuses it instead of advancing', () => {
      pickType('tpl-shield-base');
      click('Siguiente');
      click('Siguiente');

      const name = control('Nombre de la oferta');
      expect(name.getAttribute('aria-invalid')).toBe('true');
      expect(text()).toContain('El nombre es obligatorio.');
      expect(document.activeElement).toBe(name);
      expect(text()).toContain('Cómo la ven tus alumnos');
    });

    it('keeps the description optional on create, with its N/500 counter', () => {
      pickType('tpl-shield-base');
      click('Siguiente');
      type('Nombre de la oferta', 'Escudo');
      expect(text()).toContain('0/500');

      const description = control('Descripción') as HTMLTextAreaElement;
      expect(description.required).toBe(false);
      expect(host().querySelector(`label[for="${description.id}"]`)?.classList).not.toContain(
        'tpi-req',
      );
      expect(text()).toContain('Opcional');

      click('Siguiente');

      expect(footerLabels()).toEqual(['Volver a información', 'Siguiente: mecánica']);
      expect(text()).not.toContain('La descripción es obligatoria.');
    });

    it('still flags a description over 500 characters on create', () => {
      pickType('tpl-shield-base');
      component.customName.set('Escudo');
      component.customName.set('Escudo rúnico');
      component.customDescription.set('x'.repeat(501));

      expect(component.customDescriptionRawError()).toBe(
        'La descripción puede tener hasta 500 caracteres.',
      );
      expect(component.isGeneralStepValid()).toBe(false);
      expect(component.isValid()).toBe(false);
    });

    it('emits the publish payload without a description when it is left empty', () => {
      const payloads: Record<string, unknown>[] = [];
      component.formSubmit.subscribe(p => payloads.push(p as unknown as Record<string, unknown>));
      pickType('tpl-shield-base');
      click('Siguiente');
      type('Nombre de la oferta', 'Escudo Rúnico');
      type('Descripción', '   ');
      click('Siguiente');
      type('Unidades a la venta', '10');
      click('Siguiente');
      click('Publicar oferta');

      expect(payloads.length).toBe(1);
      expect(payloads[0]?.['customDescription']).toBeUndefined();
      expect('customDescription' in JSON.parse(JSON.stringify(payloads[0]))).toBe(false);
      expect(host().querySelector('.offer-preview .desc')).toBeNull();
    });

    it('lets a done step be revisited and keeps the later ones locked', () => {
      pickType('tpl-shield-base');
      click('Siguiente');
      expect(stepButtons().map(b => b.disabled)).toEqual([false, false, true, true]);

      stepButtons()[0].click();
      fixture.detectChanges();

      expect(text()).toContain('Elegí qué vas a vender');
      expect(footerLabels()[0]).toBe('Cancelar');
    });

    it('leaves the price for the professor and shows the template price as the example', () => {
      component.onTemplateChange('tpl-boost-xp');
      fixture.detectChanges();

      expect(component.coinPrice()).toBe('');
      expect(component.pricePlaceholder()).toBe('Ej. 400');
      expect(component.previewView()?.price).toBeNull();
      expect(component.previewView()?.name).toBe('');
    });

    it('emits a LIFE template publish payload without an item validity key', () => {
      const payloads: Record<string, unknown>[] = [];
      component.formSubmit.subscribe(p => payloads.push(p as unknown as Record<string, unknown>));
      pickType('tpl-life-potion');
      click('Siguiente');
      type('Nombre de la oferta', 'Vida');
      type('Descripción', 'Una vida');
      click('Siguiente');

      expect(text()).toContain('Unidades a la venta');
      type('Unidades a la venta', '10');
      click('Siguiente');
      click('Publicar oferta');

      expect(payloads.length).toBe(1);
      expect('itemValidityDays' in (payloads[0] ?? {})).toBe(false);
    });

    it('titles the mechanics step after the type and shows the mock labels', () => {
      pickType('tpl-shield-base');
      component.customName.set('Escudo');
      component.customDescription.set('Protege');
      component.goToStep('mechanics');
      fixture.detectChanges();

      expect(text()).toContain('Mecánica del escudo');
      expect(text()).toContain('Qué pasa en el juego cuando el alumno la usa.');
      expect(text()).toContain('Fallos que absorbe');
      expect(text()).toContain('Dónde aplica');
    });

    it('shows the shield scope selector and exam switch for a boost too', () => {
      pickType('tpl-boost-coins');
      component.customName.set('Imán');
      component.customDescription.set('Duplica monedas');
      component.goToStep('mechanics');
      fixture.detectChanges();

      expect(text()).toContain('Dónde aplica');
      expect(text()).toContain('¿Se puede usar en exámenes?');
    });

    it('shows the empty preview until a type is chosen, then the storefront card', () => {
      expect(text()).toContain('Vista previa local del ítem');
      expect(text()).toContain('Se actualiza mientras completás el formulario.');
      expect(text()).toContain('Elegí un tipo de ítem para ver la tarjeta.');
      expect(host().querySelector('app-market-item-card')).toBeNull();

      pickType('tpl-shield-base');
      component.customName.set('Escudo Rúnico');
      component.customDescription.set('Te cubre un fallo.');
      fixture.detectChanges();

      const card = host().querySelector('.offer-preview app-market-item-card');
      expect(card?.textContent).toContain('Escudo Rúnico');
      expect(card?.textContent).not.toContain('vendidas');
      expect(card?.textContent).not.toContain('Activa');
      const buy = card?.querySelector('button');
      expect(buy?.textContent).toContain('Comprar');
      expect(buy?.disabled).toBe(true);
      expect(host().querySelector('.offer-preview .desc')?.textContent).toContain(
        'Te cubre un fallo.',
      );
      expect(text()).not.toContain('Elegí un tipo de ítem para ver la tarjeta.');
    });

    it('shows the template default in the "Dónde aplica" select', () => {
      const allShield: BaseTemplate = {
        ...SHIELD_TEMPLATE,
        templateId: 'tpl-shield-all',
        defaultConfiguration: {
          ...SHIELD_TEMPLATE.defaultConfiguration,
          applicableChallenges: 'ALL',
        },
      };
      fixture.componentRef.setInput('templates', [allShield]);
      fixture.detectChanges();
      pickType('tpl-shield-all');
      component.customName.set('Escudo');
      component.customDescription.set('Protege');
      component.goToStep('mechanics');
      fixture.detectChanges();

      const select = control('Dónde aplica') as HTMLSelectElement;
      expect(select.value).toBe('ALL');
      expect(select.selectedOptions[0]?.textContent).toContain('Todos los desafíos');
    });

    it('draws every type card on shape 1, the one a new offer starts with', () => {
      const tiers = Object.fromEntries(component.cards().map(card => [card.id, card.tier]));

      expect(tiers).toEqual({
        'tpl-shield-base': 1,
        'tpl-life-potion': 1,
        'tpl-boost-xp': 1,
        'tpl-boost-coins': 1,
      });
    });

    it('hands the icon picker the shapes and colours of the type, and the picked icon', () => {
      pickType('tpl-shield-base');
      component.goToStep('general');
      component.iconShape.set(3);
      component.iconVariant.set('crimson');
      fixture.detectChanges();

      const picker = fixture.debugElement.query(By.directive(ItemIconPickerComponent))
        .componentInstance as ItemIconPickerComponent;
      expect(picker.kind()).toBe('shield');
      expect(picker.maxShape()).toBe(4);
      expect(picker.variants()).toEqual(['default', 'amethyst', 'amber', 'emerald', 'crimson']);
      expect(picker.shape()).toBe(3);
      expect(picker.variant()).toBe('crimson');

      picker.shapeSelect.emit(2);
      picker.variantSelect.emit('emerald');
      expect(component.iconShape()).toBe(2);
      expect(component.iconVariant()).toBe('emerald');
      expect(component.previewView()?.tier).toBe(2);
      expect(component.previewView()?.variant).toBe('emerald');
    });

    it('puts the same back arrow on Cancelar as on Volver a', () => {
      expect(footerButtons()[0].querySelector('svg')).not.toBeNull();
    });

    it('uses the primary button for the disabled Comprar action', () => {
      pickType('tpl-shield-base');

      const buy = host().querySelector('.offer-preview app-market-item-card .tpi-btn');
      expect(buy?.classList).toContain('tpi-btn-primary');
    });

    it('previews the card paused when the active switch is turned off', () => {
      pickType('tpl-shield-base');
      component.customName.set('Escudo');
      component.customDescription.set('Protege');
      fixture.detectChanges();
      expect(host().querySelector('.offer-preview .is-paused')).toBeNull();

      component.active.set(false);
      fixture.detectChanges();

      expect(host().querySelector('.offer-preview .is-paused')).not.toBeNull();
    });

    it('emits the publish payload from the last step', () => {
      const payloads: unknown[] = [];
      component.formSubmit.subscribe(p => payloads.push(p));
      pickType('tpl-shield-base');
      click('Siguiente');
      type('Nombre de la oferta', 'Escudo Rúnico');
      type('Descripción', 'Protege');
      click('Siguiente');
      type('Unidades a la venta', '10');
      click('Siguiente');
      click('Publicar oferta');

      expect('itemValidityDays' in (payloads[0] as object)).toBe(false);
      expect(payloads).toEqual([
        {
          templateId: 'tpl-shield-base',
          itemType: 'SHIELD',
          customName: 'Escudo Rúnico',
          customDescription: 'Protege',
          coinPrice: 350,
          totalStock: 10,
          active: true,
          publicationDurationMinutes: 0,
          configuration: {
            itemType: 'SHIELD',
            charges: 2,
            applicableChallenges: 'PRACTICAL_ONLY',
            usableInExams: true,
          },
          iconShape: 1,
          iconVariant: 'default',
        },
      ]);
    });

    it('emits cancel from the first step', () => {
      let cancelled = 0;
      component.cancelled.subscribe(() => cancelled++);

      click('Cancelar');

      expect(cancelled).toBe(1);
    });

    it('disables the final action and names it while saving', () => {
      fixture.componentRef.setInput('saving', true);
      pickType('tpl-shield-base');
      component.customName.set('Escudo');
      component.customDescription.set('Protege');
      component.goToStep('mechanics');
      fixture.detectChanges();

      expect(buttonByLabel('Publicando').disabled).toBe(true);
    });

    it('jumps to the step that holds a field the backend rejected', () => {
      pickType('tpl-shield-base');
      component.customName.set('Escudo');
      component.customDescription.set('Protege');
      component.goToStep('mechanics');
      fixture.detectChanges();

      fixture.componentRef.setInput('serverErrors', { customName: 'Nombre repetido.' });
      fixture.detectChanges();

      expect(text()).toContain('Cómo la ven tus alumnos');
      expect(text()).toContain('Nombre repetido.');
    });

    describe('progressive preview (create flow)', () => {
      const card = (): HTMLElement => {
        const el = host().querySelector<HTMLElement>('app-offer-preview app-market-item-card');
        if (!el) throw new Error('No preview card');
        return el;
      };
      const cardText = (): string => (card().textContent ?? '').replace(/\s+/g, ' ');
      const factCount = (): number => card().querySelectorAll('.facts dd').length;

      it('shows only the chip and the icon once the type is chosen', () => {
        pickType('tpl-shield-base');

        expect(card().querySelector('.item-badges generic-badge')?.textContent?.trim()).toBe(
          'Escudo',
        );
        expect(
          card().querySelector('.item-icon generic-item-icon, .item-icon app-item-icon-3d'),
        ).not.toBeNull();
        expect(cardText()).toContain('Nombre pendiente');
        expect(cardText()).not.toContain('Oferta sin nombre');
        expect(cardText()).toContain('Precio pendiente');
        expect(cardText()).not.toContain('350');
        expect(factCount()).toBe(1);
        expect(card().querySelector('.item-effect')).toBeNull();
      });

      it('shows the name once it has text, and keeps the placeholder while it is blank', () => {
        pickType('tpl-shield-base');
        component.customName.set('   ');
        fixture.detectChanges();
        expect(cardText()).toContain('Nombre pendiente');

        component.customName.set('Escudo Rúnico');
        fixture.detectChanges();

        expect(card().querySelector('.item-name')?.textContent?.trim()).toBe('Escudo Rúnico');
        expect(cardText()).not.toContain('Nombre pendiente');
      });

      it('reveals the seeded price and the stock only once pricing is reached', () => {
        pickType('tpl-shield-base');
        component.customName.set('Escudo');
        component.activeStepId.set('general');
        fixture.detectChanges();
        expect(cardText()).not.toContain('350');

        component.activeStepId.set('pricing');
        fixture.detectChanges();

        expect(cardText()).toContain('350');
        expect(cardText()).not.toContain('Precio pendiente');
        expect(factCount()).toBe(2);

        // Going back keeps what was reached.
        component.activeStepId.set('general');
        fixture.detectChanges();
        expect(cardText()).toContain('350');
      });

      it('reveals the price and the stock as soon as their fields are touched', () => {
        pickType('tpl-shield-base');
        expect(cardText()).not.toContain('350');

        component.onStockChange('10');
        fixture.detectChanges();
        expect(factCount()).toBe(2);
        expect(cardText()).toContain('10 de 10');

        component.onFieldChange('coinPrice', component.coinPrice, '420');
        fixture.detectChanges();
        expect(cardText()).toContain('420');
      });

      it('reveals the effect line once the mechanics step is reached, without invented values', () => {
        pickType('tpl-shield-base');
        component.activeStepId.set('pricing');
        fixture.detectChanges();
        expect(card().querySelector('.item-effect')).toBeNull();

        component.activeStepId.set('mechanics');
        fixture.detectChanges();
        expect(card().querySelector('.item-effect')?.textContent).toContain('Absorbe hasta 2 ');

        component.charges.set('');
        fixture.detectChanges();
        expect(card().querySelector('.item-effect')).toBeNull();
      });

      it('reveals the effect line when a mechanics field is touched', () => {
        pickType('tpl-shield-base');
        expect(card().querySelector('.item-effect')).toBeNull();

        component.onFieldChange('charges', component.charges, '3');
        fixture.detectChanges();

        expect(card().querySelector('.item-effect')?.textContent).toContain('Absorbe hasta 3 ');
      });
    });

    describe('edit mode', () => {
      const offer: CourseCatalogManageOffer = {
        id: 7,
        courseId: 'COURSE_PROG4_2026',
        templateId: 'tpl-shield-base',
        itemType: 'SHIELD',
        customName: 'Escudo Rúnico',
        customDescription: 'Protege',
        coinPrice: 350,
        totalStock: 10,
        unitsSold: 2,
        icon: { shape: 1, variant: 'default' },
        availableStock: 8,
        active: true,
        configuration: {
          itemType: 'SHIELD',
          charges: 2,
          applicableChallenges: 'ALL',
          usableInExams: true,
        },
      };

      beforeEach(() => {
        fixture.componentRef.setInput('mode', 'edit');
        fixture.componentRef.setInput('initialValue', offer);
        fixture.detectChanges();
      });

      it('previews every part at once, as it is all defined', () => {
        const card = host().querySelector('app-offer-preview app-market-item-card');

        expect(card?.textContent).toContain('Escudo Rúnico');
        expect(card?.textContent).toContain('350');
        expect(card?.textContent).not.toContain('Nombre pendiente');
        expect(card?.textContent).not.toContain('Precio pendiente');
        expect(card?.querySelectorAll('.facts dd').length).toBe(2);
        expect(card?.querySelector('.item-effect')).not.toBeNull();
      });

      it('shows the pending name when the edited offer loses its name', () => {
        component.customName.set('   ');
        fixture.detectChanges();

        const card = host().querySelector('app-offer-preview app-market-item-card');
        expect(card?.textContent).toContain('Nombre pendiente');
        expect(card?.textContent).not.toContain('Escudo Rúnico');
      });

      it('starts at information, with the type step done and its card locked', () => {
        expect(text()).toContain('Cómo la ven tus alumnos');
        expect(stepButtons().map(b => b.disabled)).toEqual([false, false, true, true]);

        stepButtons()[0].click();
        fixture.detectChanges();

        const radio = host().querySelector<HTMLInputElement>('input[type="radio"]');
        expect(host().querySelectorAll('input[type="radio"]').length).toBe(1);
        expect(radio?.checked).toBe(true);
        expect(radio?.getAttribute('aria-disabled')).toBe('true');
      });

      it('offers Cancelar, not a way back to the locked type, on the first reachable step', () => {
        let cancelled = 0;
        component.cancelled.subscribe(() => cancelled++);

        expect(footerLabels()[0]).toBe('Cancelar');
        expect(footerButtons()[0].querySelector('svg')).not.toBeNull();

        click('Cancelar');

        expect(cancelled).toBe(1);
        expect(text()).toContain('Cómo la ven tus alumnos');
      });

      it('shows the edit action and previews the card with the offer stock', () => {
        component.goToStep('pricing');
        component.goToStep('mechanics');
        fixture.detectChanges();

        expect(footerLabels()).toEqual(['Volver a precio y stock', 'Guardar cambios']);
        expect(host().querySelector('.offer-preview app-market-item-card')?.textContent).toContain(
          '8 de 10 disponibles',
        );
      });

      it('separates the mechanics summary from the locked-mechanic callout', () => {
        component.goToStep('pricing');
        component.goToStep('mechanics');
        fixture.detectChanges();

        const summary = host().querySelector<HTMLElement>('dl.summary');
        expect(summary?.previousElementSibling?.tagName).toBe('GENERIC-CALLOUT');
        expect(summary?.previousElementSibling?.textContent).toContain('Mecánica fijada');
        expect(summary && getComputedStyle(summary).marginTop).toBe('var(--space-4)');
      });

      it('keeps the update payload shape and the active switch on the pricing step', () => {
        const payloads: unknown[] = [];
        component.formSubmit.subscribe(p => payloads.push(p));
        click('Siguiente');
        expect(text()).toContain('Publicarla activa');
        click('Siguiente');
        click('Guardar cambios');

        // The name and the stock were not touched, so they are left out and the backend keeps them.
        expect(payloads).toEqual([
          {
            customDescription: 'Protege',
            coinPrice: 350,
            active: true,
            publicationDurationMinutes: 0,
            iconShape: 1,
            iconVariant: 'default',
          },
        ]);
      });
    });

    it('offers the active switch when creating, on by default', () => {
      pickType('tpl-shield-base');
      component.customName.set('Escudo');
      component.customDescription.set('Protege');
      component.goToStep('pricing');
      fixture.detectChanges();

      const toggle = host().querySelector<HTMLInputElement>('generic-switch input');
      expect(text()).toContain('Publicarla activa');
      expect(text()).toContain('Inactiva: empieza a correr cuando la actives');
      expect(toggle?.checked).toBe(true);
    });

    it('includes the chosen active state in the publish request', () => {
      const events: unknown[] = [];
      component.formSubmit.subscribe(payload => events.push(payload.active));
      pickType('tpl-shield-base');
      click('Siguiente');
      type('Nombre de la oferta', 'Escudo');
      type('Descripción', 'Protege');
      click('Siguiente');
      host().querySelector<HTMLInputElement>('generic-switch input')?.click();
      fixture.detectChanges();
      click('Siguiente');
      click('Publicar oferta');

      expect(events).toEqual([false]);
    });
  });

  describe('stock limited to 1..500 (fix stock max 500)', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

    const legacyOffer: CourseCatalogManageOffer = {
      id: 9,
      courseId: 'COURSE_PROG4_2026',
      templateId: 'tpl-shield-base',
      itemType: 'SHIELD',
      customName: 'Escudo Rúnico',
      customDescription: 'Protege',
      coinPrice: 350,
      totalStock: 600,
      unitsSold: 2,
      icon: { shape: 1, variant: 'default' },
      availableStock: 598,
      active: true,
      configuration: {
        itemType: 'SHIELD',
        charges: 2,
        applicableChallenges: 'ALL',
        usableInExams: true,
      },
    };

    function seedCreate(): void {
      fixture.componentRef.setInput('templates', ALL_TEMPLATES);
      pickTemplate(component, 'tpl-shield-base');
      component.customName.set('Escudo Rúnico');
      component.customDescription.set('Protege');
      fixture.detectChanges();
    }

    function seedEdit(offer: CourseCatalogManageOffer): void {
      fixture.componentRef.setInput('mode', 'edit');
      fixture.componentRef.setInput('initialValue', offer);
      fixture.detectChanges();
    }

    /** The real stock input on the pricing step, holding `value` with the caret at its end. */
    function stockInput(value: string): HTMLInputElement {
      component.totalStock.set(value);
      component.activeStepId.set('pricing');
      fixture.detectChanges();
      const field = Array.from(host().querySelectorAll('generic-input')).find(el =>
        el.textContent?.includes('Unidades a la venta'),
      );
      const input = field?.querySelector('input');
      if (!input) throw new Error('No stock input');
      input.value = value;
      input.setSelectionRange(value.length, value.length);
      return input;
    }

    function stockFieldText(): string {
      const field = Array.from(host().querySelectorAll('generic-input')).find(el =>
        el.textContent?.includes('Unidades a la venta'),
      );
      return (field?.textContent ?? '').replace(/\s+/g, ' ');
    }

    function pressKey(input: HTMLInputElement, key: string): KeyboardEvent {
      const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
      input.dispatchEvent(event);
      fixture.detectChanges();
      return event;
    }

    function paste(input: HTMLInputElement, clip: string): Event {
      const event = new Event('paste', { bubbles: true, cancelable: true });
      Object.defineProperty(event, 'clipboardData', { value: { getData: () => clip } });
      input.dispatchEvent(event);
      fixture.detectChanges();
      return event;
    }

    /** Submits from the last step and returns whatever the form emitted. */
    function submit(): unknown[] {
      const payloads: unknown[] = [];
      component.formSubmit.subscribe(p => payloads.push(p));
      component.activeStepId.set('mechanics');
      component.onNext(new Event('submit'));
      return payloads;
    }

    const previewStock = (): string | undefined => component.previewView()?.stock.text;

    it('accepts 1 and 500 and previews them exactly', () => {
      for (const value of ['1', '500']) {
        seedCreate();
        component.onStockChange(value);

        expect(component.totalStockRawError()).toBe('');
        expect(previewStock()).toBe(`${value} de ${value} disponibles`);
        const payloads = submit() as { totalStock?: number }[];
        expect(payloads.length).toBe(1);
        expect(payloads[0].totalStock).toBe(Number(value));
      }
    });

    it('rejects 501 and 999 with the maximum and blocks the submit', () => {
      for (const value of ['501', '999']) {
        seedCreate();
        component.onStockChange(value);

        expect(component.totalStock()).toBe(value);
        expect(component.totalStockRawError()).toBe('El stock puede ser de hasta 500 unidades.');
        expect(previewStock()).toBe('Stock inválido');
        expect(submit()).toEqual([]);
      }
    });

    it('rejects 0, -1, 1.5, 1e2 and abc as typed, without correcting them', () => {
      for (const value of ['0', '-1', '1.5', '1e2', 'abc']) {
        seedCreate();
        component.onStockChange(value);

        expect(component.totalStock()).toBe(value);
        expect(component.totalStockRawError()).toContain('entero positivo');
        expect(previewStock()).toBe('Stock inválido');
        expect(previewStock()).not.toMatch(/NaN|Infinity|ilimitado/);
        expect(submit()).toEqual([]);
      }
    });

    it('keeps the stock as text with a numeric keyboard, never read as empty', () => {
      const input = stockInput('');

      expect(input.type).toBe('text');
      expect(input.getAttribute('inputmode')).toBe('numeric');
    });

    it('prevents typing a fourth digit and says why', () => {
      seedCreate();
      const input = stockInput('123');

      expect(pressKey(input, '4').defaultPrevented).toBe(true);
      expect(component.totalStock()).toBe('123');
      expect(stockFieldText()).toContain('hasta 3 cifras');
      expect(stockFieldText()).toContain('máximo 500');
    });

    it('prevents typing a non-digit and says why, without touching the value', () => {
      seedCreate();
      for (const key of ['e', 'E', '.', ',', '-', '+', 'a', ' ']) {
        const input = stockInput('12');

        expect(pressKey(input, key).defaultPrevented).toBe(true);
        expect(component.totalStock()).toBe('12');
        expect(stockFieldText()).toContain('solo dígitos');
      }
    });

    it('lets digits within three, editing keys and shortcuts through', () => {
      seedCreate();
      const input = stockInput('12');

      expect(pressKey(input, '5').defaultPrevented).toBe(false);
      for (const key of ['Backspace', 'Delete', 'ArrowLeft', 'Tab', 'Enter']) {
        expect(pressKey(stockInput('123'), key).defaultPrevented).toBe(false);
      }
      const replaceAll = stockInput('123');
      replaceAll.setSelectionRange(0, 3);
      expect(pressKey(replaceAll, '9').defaultPrevented).toBe(false);
    });

    it('rejects a paste of 12345, 1e5 or 12a whole, keeping the previous value', () => {
      seedCreate();
      for (const clip of ['12345', '1e5', '12a']) {
        const input = stockInput('42');

        expect(paste(input, clip).defaultPrevented).toBe(true);
        expect(component.totalStock()).toBe('42');
        expect(stockFieldText()).toContain('Se rechazó el pegado');
      }
    });

    it('rejects a paste that would make the value longer than three digits', () => {
      seedCreate();
      const input = stockInput('42');

      expect(paste(input, '10').defaultPrevented).toBe(true);
      expect(component.totalStock()).toBe('42');
    });

    it('lets a paste of up to three digits through, also over a selection', () => {
      seedCreate();
      expect(paste(stockInput(''), '250').defaultPrevented).toBe(false);

      const input = stockInput('123');
      input.setSelectionRange(0, 3);
      expect(paste(input, '45').defaultPrevented).toBe(false);
    });

    it('clears the rejection notice once an accepted value arrives', () => {
      seedCreate();
      pressKey(stockInput('123'), '4');
      component.onStockChange('12');
      fixture.detectChanges();

      expect(stockFieldText()).not.toContain('hasta 3 cifras');
    });

    it('keeps unlimited stock when the field is left empty', () => {
      seedCreate();
      component.onStockChange('');

      expect(component.totalStockRawError()).toBe('');
      expect(previewStock()).toBe('Stock ilimitado');
      const [payload] = submit() as { totalStock?: number }[];
      expect(payload.totalStock).toBeUndefined();
    });

    it('keeps a backend totalStock error on the field without losing the other data', () => {
      seedCreate();
      component.onStockChange('300');
      fixture.componentRef.setInput('serverErrors', {
        totalStock: 'El stock debe estar entre 1 y 500',
      });
      fixture.detectChanges();

      expect(component.activeStepId()).toBe('pricing');
      expect(stockFieldText()).toContain('El stock debe estar entre 1 y 500');
      expect(component.customName()).toBe('Escudo Rúnico');
      expect(component.customDescription()).toBe('Protege');
      expect(component.coinPrice()).toBe('350');
      expect(component.totalStock()).toBe('300');
    });

    it('flags only the stock of the preview as invalid and keeps the rest of the view', () => {
      seedCreate();
      component.onStockChange('5');
      const validView = component.previewView();
      component.onStockChange('501');
      component.activeStepId.set('pricing');
      fixture.detectChanges();

      const view = component.previewView();
      expect(validView?.stock.text).toBe('5 de 5 disponibles');
      expect(view?.stock).toEqual({ text: 'Stock inválido', urgent: true });
      // Reaching the pricing step also reveals the price; everything else is as it was.
      if (!view || !validView) throw new Error('No preview view');
      expect({ ...view, price: null, stock: validView.stock }).toEqual({
        ...validView,
        price: null,
      });
      expect(host().textContent).toContain('Stock inválido');
    });

    it('keeps a backend totalStock error visible next to a refused keystroke or paste', () => {
      seedCreate();
      fixture.componentRef.setInput('serverErrors', {
        totalStock: 'El stock debe estar entre 1 y 500',
      });
      pressKey(stockInput('123'), '4');

      expect(stockFieldText()).toContain('El stock debe estar entre 1 y 500');
      expect(stockFieldText()).toContain('hasta 3 cifras');

      paste(stockInput('42'), '12a');

      expect(stockFieldText()).toContain('El stock debe estar entre 1 y 500');
      expect(stockFieldText()).toContain('Se rechazó el pegado');
    });

    it('flags a value that arrives without keydown or paste, as an IME or a drop would', () => {
      for (const value of ['1234', '12a']) {
        seedCreate();
        const input = stockInput('');
        input.value = value;
        input.dispatchEvent(new Event('input', { bubbles: true }));
        fixture.detectChanges();

        expect(component.totalStock()).toBe(value);
        expect(component.totalStockRawError()).not.toBe('');
        expect(stockFieldText()).toContain('entero positivo');
        expect(previewStock()).toBe('Stock inválido');
        expect(submit()).toEqual([]);
      }
    });

    describe('edit mode', () => {
      it('leaves an untouched legacy stock above 500 alone: no error, not sent', () => {
        seedEdit(legacyOffer);

        expect(component.totalStockRawError()).toBe('');
        expect(previewStock()).toBe('598 de 600 disponibles');
        const request = component.buildUpdateRequest();
        expect('totalStock' in request).toBe(false);
        expect('unlimitedStock' in request).toBe(false);
        expect(submit().length).toBe(1);
      });

      it('omits the stock when an unlimited offer stays unlimited', () => {
        seedEdit({ ...legacyOffer, totalStock: undefined, availableStock: undefined });

        const request = component.buildUpdateRequest();
        expect('totalStock' in request).toBe(false);
        expect('unlimitedStock' in request).toBe(false);
      });

      it('applies the cap once the stock changes: 501 is blocked', () => {
        seedEdit(legacyOffer);
        component.onStockChange('501');

        expect(component.totalStockRawError()).toBe('El stock puede ser de hasta 500 unidades.');
        expect(previewStock()).toBe('Stock inválido');
        expect(submit()).toEqual([]);
      });

      it('sends the new stock when it changes within the range', () => {
        seedEdit(legacyOffer);
        component.onStockChange('450');

        const request = component.buildUpdateRequest();
        expect(request.totalStock).toBe(450);
        expect(request.unlimitedStock).toBe(false);
      });

      it('sends unlimitedStock: true when the stock is cleared', () => {
        seedEdit(legacyOffer);
        component.onStockChange('');

        const request = component.buildUpdateRequest();
        expect(request.unlimitedStock).toBe(true);
        expect('totalStock' in request).toBe(false);
      });

      it('still rejects a changed stock below the units already sold', () => {
        seedEdit(legacyOffer);
        component.onStockChange('1');

        expect(component.totalStockRawError()).toContain('2 unidades ya vendidas');
        expect(previewStock()).toBe('Stock inválido');
        expect(submit()).toEqual([]);
      });
    });
  });

  describe('offer name limited to 1..50 (fix offer name max 50)', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const LEGACY_NAME = 'L'.repeat(60);
    const TOO_LONG = 'El nombre puede tener hasta 50 caracteres.';

    const legacyOffer: CourseCatalogManageOffer = {
      id: 12,
      courseId: 'COURSE_PROG4_2026',
      templateId: 'tpl-shield-base',
      itemType: 'SHIELD',
      customName: LEGACY_NAME,
      customDescription: 'Protege',
      coinPrice: 350,
      totalStock: 10,
      unitsSold: 0,
      icon: { shape: 1, variant: 'default' },
      availableStock: 10,
      active: true,
      configuration: {
        itemType: 'SHIELD',
        charges: 2,
        applicableChallenges: 'ALL',
        usableInExams: true,
      },
    };

    function seedCreate(name: string): void {
      fixture.componentRef.setInput('templates', ALL_TEMPLATES);
      pickTemplate(component, 'tpl-shield-base');
      component.customName.set(name);
      component.customDescription.set('Protege');
      fixture.detectChanges();
    }

    function seedEdit(offer: CourseCatalogManageOffer): void {
      fixture.componentRef.setInput('mode', 'edit');
      fixture.componentRef.setInput('initialValue', offer);
      fixture.detectChanges();
    }

    function submit(): Record<string, unknown>[] {
      const payloads: Record<string, unknown>[] = [];
      component.formSubmit.subscribe(p => payloads.push({ ...p }));
      component.activeStepId.set('mechanics');
      component.onNext(new Event('submit'));
      return payloads;
    }

    /** The native control of the name field on the general step. */
    function nameInput(): HTMLInputElement {
      component.activeStepId.set('general');
      fixture.detectChanges();
      const field = Array.from(host().querySelectorAll('generic-input')).find(el =>
        el.textContent?.includes('Nombre de la oferta'),
      );
      const input = field?.querySelector('input');
      if (!input) throw new Error('No name input');
      return input;
    }

    it('accepts 1, 24, 25 and 50 characters and sends them on create', () => {
      for (const length of [1, 24, 25, 50]) {
        const name = 'N'.repeat(length);
        seedCreate(name);

        expect(component.customNameRawError()).toBe('');
        const payloads = submit();
        expect(payloads.length).toBe(1);
        expect(payloads[0]['customName']).toBe(name);
      }
    });

    it('rejects 51 characters with the 50 maximum and blocks the submit', () => {
      seedCreate('N'.repeat(51));

      expect(component.customNameRawError()).toBe(TOO_LONG);
      expect(submit()).toEqual([]);
    });

    it('validates the length on the entered text, before the trim on submit', () => {
      seedCreate(`${'N'.repeat(50)} `);

      expect(component.customNameRawError()).toBe(TOO_LONG);
    });

    it('still rejects a blank name', () => {
      seedCreate('   ');

      expect(component.customNameRawError()).toBe('El nombre es obligatorio.');
      expect(submit()).toEqual([]);
    });

    it('caps typing and paste at 50 through the native maxlength and onNameChange (P5)', () => {
      seedCreate('Escudo');

      const input = nameInput();
      expect(input.getAttribute('maxlength')).toBe('50');
      expect(input.maxLength).toBe(50);

      component.onNameChange('X'.repeat(65));
      expect(component.customName()).toBe('X'.repeat(50));
    });

    describe('edit mode', () => {
      it('saves a legacy offer with a 60-character name without sending customName', () => {
        seedEdit(legacyOffer);

        expect(component.customNameRawError()).toBe('');
        const payloads = submit();
        expect(payloads.length).toBe(1);
        expect('customName' in payloads[0]).toBe(false);
        expect(payloads[0]['coinPrice']).toBe(350);
      });

      it('omits customName when an ordinary name is left unchanged', () => {
        seedEdit({ ...legacyOffer, customName: 'Escudo Rúnico' });

        expect('customName' in component.buildUpdateRequest()).toBe(false);
      });

      it('rejects renaming the legacy offer to 51 characters', () => {
        seedEdit(legacyOffer);
        component.customName.set('R'.repeat(51));

        expect(component.customNameRawError()).toBe(TOO_LONG);
        expect(submit()).toEqual([]);
      });

      it('sends the new name when the legacy offer is renamed to 50 characters', () => {
        seedEdit(legacyOffer);
        const renamed = 'R'.repeat(50);
        component.customName.set(renamed);

        expect(component.customNameRawError()).toBe('');
        const payloads = submit();
        expect(payloads.length).toBe(1);
        expect(payloads[0]['customName']).toBe(renamed);
      });

      it('rejects clearing the name of the legacy offer', () => {
        seedEdit(legacyOffer);
        component.customName.set('  ');

        expect(component.customNameRawError()).toBe('El nombre es obligatorio.');
        expect(submit()).toEqual([]);
      });
    });

    describe('limit-reached notice', () => {
      const NOTICE = 'Llegaste al máximo de 50 caracteres. No podés escribir más.';

      /** The `generic-input` host of the name field. */
      function nameField(): HTMLElement {
        nameInput();
        const field = Array.from(host().querySelectorAll<HTMLElement>('generic-input')).find(el =>
          el.textContent?.includes('Nombre de la oferta'),
        );
        if (!field) throw new Error('No name field');
        return field;
      }

      /** The polite live region that announces the notice on the general step. */
      function liveRegion(): HTMLElement {
        nameInput();
        const region = host().querySelector<HTMLElement>('.offer-pane [role="status"]');
        if (!region) throw new Error('No live region');
        return region;
      }

      const hint = (): HTMLElement | null => nameField().querySelector('.tpi-hint');

      function typeName(value: string): HTMLInputElement {
        const input = nameInput();
        input.value = value;
        input.dispatchEvent(new Event('input'));
        fixture.detectChanges();
        return input;
      }

      function pasteName(value: string): HTMLInputElement {
        const input = nameInput();
        input.dispatchEvent(new Event('paste', { bubbles: true, cancelable: true }));
        input.value = value;
        input.dispatchEvent(new InputEvent('input', { inputType: 'insertFromPaste' }));
        fixture.detectChanges();
        return input;
      }

      function expectNoticeShown(input: HTMLInputElement): void {
        const shown = hint();
        expect(shown?.textContent?.trim()).toBe(NOTICE);
        expect(shown?.id).toBeTruthy();
        expect(input.getAttribute('aria-describedby')).toBe(shown?.id ?? null);
        expect(input.hasAttribute('aria-invalid')).toBe(false);
        expect(nameField().querySelector('.tpi-err')).toBeNull();
        expect(liveRegion().textContent?.trim()).toBe(NOTICE);
      }

      function expectNoticeHidden(): void {
        expect(hint()).toBeNull();
        expect(liveRegion().textContent?.trim()).toBe('');
      }

      it('is shown when 50 characters are typed', () => {
        seedCreate('');

        expectNoticeShown(typeName('N'.repeat(50)));
      });

      it('is shown when a pasted value fills the 50 characters', () => {
        seedCreate('');

        expectNoticeShown(pasteName('P'.repeat(50)));
      });

      it('is hidden again at 49 characters', () => {
        seedCreate('');
        typeName('N'.repeat(50));

        const input = typeName('N'.repeat(49));

        expectNoticeHidden();
        expect(input.hasAttribute('aria-describedby')).toBe(false);
      });

      it('is not shown for the intact 60-character name of a legacy offer', () => {
        seedEdit(legacyOffer);

        expectNoticeHidden();
        expect(nameField().querySelector('.tpi-err')).toBeNull();
      });

      it('is shown on load for the intact 50-character name of an offer being edited', () => {
        seedEdit({ ...legacyOffer, customName: 'O'.repeat(50) });

        expectNoticeShown(nameInput());
      });

      it('hides when that name loses a character and shows again back at the original 50', () => {
        const original = 'O'.repeat(50);
        seedEdit({ ...legacyOffer, customName: original });

        typeName(original.slice(0, 49));
        expectNoticeHidden();

        expectNoticeShown(typeName(original));
        expect(component.nameUnchanged()).toBe(true);
      });

      it('is shown for a legacy offer renamed to 50 characters', () => {
        seedEdit(legacyOffer);

        expectNoticeShown(typeName('R'.repeat(50)));
      });

      it('does not block the submit of a 50-character name and renders no error', () => {
        seedCreate('');
        typeName('N'.repeat(50));

        const payloads = submit();
        fixture.detectChanges();

        expect(payloads.length).toBe(1);
        expect(payloads[0]['customName']).toBe('N'.repeat(50));
        expect(nameField().querySelector('.tpi-err')).toBeNull();
        expect(nameInput().hasAttribute('aria-invalid')).toBe(false);
      });

      it('keeps the required error, without the notice', () => {
        seedCreate('Escudo');

        const input = typeName('');

        expect(nameField().querySelector('.tpi-err')?.textContent?.trim()).toBe(
          'El nombre es obligatorio.',
        );
        expect(input.getAttribute('aria-invalid')).toBe('true');
        expectNoticeHidden();
      });

      it('keeps the too-long error on a renamed legacy value, without the notice', () => {
        seedEdit(legacyOffer);

        const input = typeName('R'.repeat(59));

        expect(nameField().querySelector('.tpi-err')?.textContent?.trim()).toBe(TOO_LONG);
        expect(input.getAttribute('aria-invalid')).toBe('true');
        expectNoticeHidden();
      });

      it('keeps a backend customName error on the field', () => {
        seedCreate('N'.repeat(50));
        fixture.componentRef.setInput('serverErrors', { customName: 'Nombre duplicado' });
        fixture.detectChanges();

        expect(nameField().querySelector('.tpi-err')?.textContent?.trim()).toBe('Nombre duplicado');
        expect(nameInput().getAttribute('aria-invalid')).toBe('true');
      });

      it('is announced through a polite live region that is present before the limit', () => {
        seedCreate('');

        const region = liveRegion();
        expect(region.getAttribute('aria-live')).toBe('polite');
        expect(region.textContent?.trim()).toBe('');

        typeName('N'.repeat(50));
        expect(liveRegion()).toBe(region);
        expect(region.textContent?.trim()).toBe(NOTICE);
      });
    });
  });
  it('names each group that has a help button by its title alone, not by the button', () => {
    const groups = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('fieldset'),
    ).filter(group => group.querySelector('legend app-help-hint'));
    expect(groups.length).toBeGreaterThan(0);
    for (const group of groups) {
      const id = group.getAttribute('aria-labelledby');
      const title = id ? group.ownerDocument.getElementById(id) : null;
      expect(title?.textContent?.trim()).toBeTruthy();
      expect(title?.textContent).not.toContain('Ayuda');
      expect(group.querySelector('legend')?.contains(title)).toBe(true);
    }
  });

  describe('single layout (side panel)', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('layout', 'single');
      fixture.componentRef.setInput('templates', ALL_TEMPLATES);
      fixture.detectChanges();
    });

    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const legends = (): string[] =>
      Array.from(host().querySelectorAll('.offer-pane legend')).map(
        legend => legend.textContent?.replace(/\s+/g, ' ').trim() ?? '',
      );

    it('draws no stepper and opens with the first type chosen and the form still clean', () => {
      expect(host().querySelector('generic-stepper')).toBeNull();
      expect(component.templateId()).toBe('tpl-shield-base');
      expect(component.itemType()).toBe('SHIELD');
      expect(component.charges()).toBe('2');
      expect(host().querySelectorAll('.offer-pane').length).toBe(4);
      expect(component.isDirty()).toBe(false);
    });

    it('skips a type that is not on offer when it picks the first one', () => {
      const fresh = TestBed.createComponent(OfferFormComponent);
      fresh.componentRef.setInput('layout', 'single');
      fresh.componentRef.setInput('templates', [LIFE_TEMPLATE, SHIELD_TEMPLATE]);
      fresh.detectChanges();

      expect(fresh.componentInstance.templateId()).toBe('tpl-life-potion');
    });

    it('leaves the choice to the professor in the steps layout', () => {
      const steps = TestBed.createComponent(OfferFormComponent);
      steps.componentRef.setInput('templates', ALL_TEMPLATES);
      steps.detectChanges();

      expect(steps.componentInstance.templateId()).toBe('');
    });

    it('shows information, price and mechanics below the type once it is chosen', () => {
      pickTemplate(component, 'tpl-shield-base');
      fixture.detectChanges();

      expect(host().querySelectorAll('.offer-pane').length).toBe(4);
      expect(legends().join(' | ')).toContain('Mecánica del escudo');
      expect(host().querySelector('generic-stepper')).toBeNull();
    });

    it('has one publish action, and cancel leaves the form instead of going back a step', () => {
      pickTemplate(component, 'tpl-shield-base');
      fixture.detectChanges();
      let cancelled = 0;
      component.cancelled.subscribe(() => cancelled++);

      const buttons = Array.from(
        host().querySelectorAll<HTMLButtonElement>('.offer-actions button'),
      );

      expect(buttons.map(button => button.textContent?.replace(/\s+/g, ' ').trim())).toEqual([
        'Cancelar',
        'Publicar oferta',
      ]);
      buttons[0].click();
      expect(cancelled).toBe(1);
    });

    it('submits from the one screen once the whole form is valid', () => {
      pickTemplate(component, 'tpl-shield-base');
      component.customName.set('Escudo Rúnico');
      const submitted: Record<string, unknown>[] = [];
      component.formSubmit.subscribe(p => submitted.push(p as unknown as Record<string, unknown>));

      component.onNext(new Event('submit'));

      expect(submitted.length).toBe(1);
      expect(submitted[0]['templateId']).toBe('tpl-shield-base');
      expect(submitted[0]['customName']).toBe('Escudo Rúnico');
      expect(submitted[0]['coinPrice']).toBe(350);
    });

    it('does not submit while a field on the screen is invalid, and says which', () => {
      pickTemplate(component, 'tpl-shield-base');
      component.customName.set('');
      const submitted: unknown[] = [];
      component.formSubmit.subscribe(p => submitted.push(p));

      component.onNext(new Event('submit'));
      fixture.detectChanges();

      expect(submitted.length).toBe(0);
      expect(host().querySelector('.offer-pane [aria-invalid="true"]')).not.toBeNull();
    });

    it('focuses the invalid description of «Más opciones», not the first type radio', async () => {
      pickTemplate(component, 'tpl-shield-base');
      fixture.detectChanges();
      component.customName.set('Escudo rúnico');
      component.customDescription.set('x'.repeat(501));

      component.onNext(new Event('submit'));
      fixture.detectChanges();
      await fixture.whenStable();

      // The description is the only invalid field, and it lives in the folded «Más opciones».
      expect(document.activeElement?.tagName).toBe('TEXTAREA');
    });

    it('shows the preview complete from the start: nothing waits for a later step', () => {
      pickTemplate(component, 'tpl-shield-base');

      expect(component.previewShowsPrice()).toBe(true);
      expect(component.previewShowsStock()).toBe(true);
      expect(component.previewShowsEffect()).toBe(true);
    });
  });
});
