import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AiCreditsPoolView } from '../../data-access/ai-credits-reserve';
import {
  AiCreditsPublishSubmit,
  BaseTemplate,
  CourseCatalogManageOffer,
} from '../../data-access/catalog-manage.models';
import { OfferFormComponent } from './offer-form.component';

/** `tpl-ai-credits` as tpi-market lists it while `market.ai-credits.enabled` is on. */
const AI_CREDITS_TEMPLATE: BaseTemplate = {
  templateId: 'tpl-ai-credits',
  itemType: 'AI_CREDITS',
  name: 'Paquete de Créditos de IA',
  description: 'Otorga créditos de IA para realizar consultas a los tutores inteligentes.',
  icon: 'brain',
  defaultCoinPrice: 250,
  parameters: [],
  defaultConfiguration: {
    charges: null,
    applicableChallenges: null,
    multiplier: null,
    boostMode: null,
    durationMinutes: null,
    attempts: null,
    consumptionRule: null,
    livesGranted: null,
    creditsQuantity: 50,
    effectSummary: null,
  },
};

describe('OfferFormComponent with AI credits', () => {
  let fixture: ComponentFixture<OfferFormComponent>;
  let component: OfferFormComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [OfferFormComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(OfferFormComponent);
    fixture.componentRef.setInput('cohortEndDate', '2099-11-30');
    fixture.componentRef.setInput('templates', [AI_CREDITS_TEMPLATE]);
    component = fixture.componentInstance;
    fixture.detectChanges();
    component.onTemplateChange('tpl-ai-credits');
    component.customName.set('Créditos x50');
    component.coinPrice.set('250');
    component.packages.set('40');
  });

  /** Gives the form what the course pool allows, as the publish page does. */
  function withPool(pool: AiCreditsPoolView | null): void {
    fixture.componentRef.setInput('aiCreditsPool', pool);
    fixture.detectChanges();
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  /** The submit button of the wizard, whose label is "Publicar oferta" on the last step. */
  function nextButton(): HTMLElement {
    return (fixture.nativeElement as HTMLElement).querySelector('generic-button.next button')!;
  }

  it('starts from the package of the template', () => {
    expect(component.itemType()).toBe('AI_CREDITS');
    expect(component.creditsQuantity()).toBe('50');
    expect(component.isValid()).toBe(true);
  });

  it('accepts only whole multiples of 10', () => {
    for (const value of ['', '0', '15', '10001']) {
      component.creditsQuantity.set(value);
      expect(component.creditsQuantityRawError()).not.toBe('');
      expect(component.isValid()).toBe(false);
    }
    component.creditsQuantity.set('120');
    expect(component.creditsQuantityRawError()).toBe('');
  });

  describe('pool notice', () => {
    function poolNotice(): string {
      component.goToStep('mechanics');
      fixture.detectChanges();
      return text();
    }

    it('tells where the quota comes from, with what the course has once it is known', () => {
      expect(poolNotice()).toContain('Al publicar, se reserva de los créditos del curso');

      withPool({ distributable: 500000, salesEnabled: true });

      expect(poolNotice()).toContain('El curso tiene 500.000 créditos disponibles.');
    });

    it('tells that saving creates nothing when the template is a simulation', () => {
      fixture.componentRef.setInput('aiCreditsSimulated', true);

      const notice = poolNotice();

      expect(notice).toContain('Esta plantilla es una simulación: guardar no crea la oferta.');
      expect(notice).not.toContain('Al publicar, se reserva');
    });
  });

  describe('packages', () => {
    it('asks for a required whole number of packages, from 1 to 100.000', () => {
      for (const value of ['', '0', '1.5', '100001', 'abc']) {
        component.packages.set(value);
        expect(component.packagesRawError()).not.toBe('');
        expect(component.isValid()).toBe(false);
      }
      for (const value of ['1', '40', '100000']) {
        component.packages.set(value);
        expect(component.packagesRawError()).toBe('');
        expect(component.isValid()).toBe(true);
      }
    });

    it('rejects special characters like -10 and shows special characters error instead of transforming value', () => {
      component.goToStep('pricing');
      fixture.detectChanges();
      const input = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('generic-input'),
      )
        .find(el => el.textContent?.includes('Cantidad de paquetes'))
        ?.querySelector('input');
      expect(input).not.toBeNull();

      const event = new KeyboardEvent('keydown', { key: '-', bubbles: true, cancelable: true });
      input!.dispatchEvent(event);
      fixture.detectChanges();
      expect(event.defaultPrevented).toBe(true);
      expect(component.packagesRejectionCause()).toBe('priceSpecialCharacters');
      expect(component.packagesError()).toContain('No están permitidos caracteres especiales');
    });

    it('does not keep "Siguiente" blocked by a refused keystroke while the packages are valid', () => {
      component.goToStep('pricing');
      fixture.detectChanges();
      component.packagesField.rejectionCause.set('priceSpecialCharacters');

      component.onNext(new Event('submit'));

      expect(component.activeStepId()).not.toBe('pricing');
    });

    it('tells its own maximum, not the coin price one, when typing past the digit limit', () => {
      component.goToStep('pricing');
      fixture.detectChanges();
      const input = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('generic-input'),
      )
        .find(el => el.textContent?.includes('Cantidad de paquetes'))
        ?.querySelector('input');
      input!.value = '100000';

      input!.dispatchEvent(
        new KeyboardEvent('keydown', { key: '0', bubbles: true, cancelable: true }),
      );

      expect(component.packagesRejection()).toBe('100.000 Max');
    });

    it('takes the place of the stock on the price step and hides the active switch', () => {
      component.goToStep('pricing');
      fixture.detectChanges();

      expect(text()).toContain('Cantidad de paquetes');
      expect(text()).not.toContain('Unidades a la venta');
      expect(text()).not.toContain('Publicarla activa');
    });

    it('shows the packages on the preview card as the stock', () => {
      expect(component.previewView()?.stock.text).toBe('Quedan 40 paquetes');
    });

    it('is not sent to Mercado as stock: the offer is unlimited there', () => {
      expect(component.buildPublishRequest().totalStock).toBeNull();
    });
  });

  describe('reserve against the course pool', () => {
    it('is the package size times the packages', () => {
      expect(component.aiCreditsReserve()).toBe(2000);

      component.creditsQuantity.set('15');
      expect(component.aiCreditsReserve()).toBeNull();
    });

    it('blocks Publicar and says by how much, as soon as the reserve exceeds the pool', () => {
      component.creditsQuantity.set('10000');
      component.packages.set('60');
      withPool({ distributable: 500000, salesEnabled: true });
      component.goToStep('mechanics');
      fixture.detectChanges();

      expect(component.aiCreditsBlock()).toBe('exceeds');
      expect(text()).toContain(
        'Vas a reservar 600.000 créditos y el curso tiene 500.000 disponibles. Bajá la cantidad o el tamaño del paquete.',
      );
      expect(nextButton().hasAttribute('disabled')).toBe(true);

      component.packages.set('50');
      fixture.detectChanges();

      expect(component.aiCreditsBlock()).toBeNull();
      expect(text()).toContain('Se van a reservar 500.000 créditos del curso.');
      expect(nextButton().hasAttribute('disabled')).toBe(false);
    });

    it('lets a reserve equal to what the course has go through', () => {
      component.packages.set('10');
      component.creditsQuantity.set('50');
      withPool({ distributable: 500, salesEnabled: true });

      expect(component.aiCreditsBlock()).toBeNull();
    });

    it('does not submit with Enter while it is blocked', () => {
      const published: AiCreditsPublishSubmit[] = [];
      component.aiCreditsPublish.subscribe(value => published.push(value));
      withPool({ distributable: 100, salesEnabled: true });
      component.goToStep('mechanics');

      component.onNext(new Event('submit'));

      expect(published).toEqual([]);
    });

    it('blocks nothing while the pool is unknown', () => {
      component.packages.set('100000');
      withPool({ distributable: null, salesEnabled: undefined });

      expect(component.aiCreditsBlock()).toBeNull();
      withPool(null);
      expect(component.aiCreditsBlock()).toBeNull();
    });
  });

  describe('a course that cannot sell credits', () => {
    it('disables the type with the reason, and blocks Publicar', () => {
      withPool({ distributable: 500000, salesEnabled: false });

      const card = component.cards().find(candidate => candidate.id === 'tpl-ai-credits');
      expect(card?.unavailableReason).toBe(
        'Este curso todavía no tiene habilitada la venta de créditos de IA. Pedíselo a un administrador.',
      );
      expect(component.aiCreditsBlock()).toBe('salesDisabled');
    });

    it('keeps the type enabled while the flag is unknown', () => {
      withPool({ distributable: 500000, salesEnabled: undefined });

      expect(component.cards()[0].unavailableReason).toBeUndefined();
      expect(component.aiCreditsBlock()).toBeNull();
    });
  });

  describe('publishing', () => {
    it('hands over the offer and the packages, never the packages as stock', () => {
      const published: AiCreditsPublishSubmit[] = [];
      component.aiCreditsPublish.subscribe(value => published.push(value));
      const sent: unknown[] = [];
      component.formSubmit.subscribe(value => sent.push(value));
      withPool({ distributable: 500000, salesEnabled: true });
      component.goToStep('mechanics');

      component.onNext(new Event('submit'));

      expect(sent).toEqual([]);
      expect(published.length).toBe(1);
      expect(published[0].packages).toBe(40);
      expect(published[0].request.totalStock).toBeNull();
      expect(published[0].request.configuration).toEqual({
        itemType: 'AI_CREDITS',
        creditsQuantity: 50,
      });
    });

    it('keeps the simulated template on the usual submit, which saves nothing', () => {
      fixture.componentRef.setInput('aiCreditsSimulated', true);
      const published: AiCreditsPublishSubmit[] = [];
      component.aiCreditsPublish.subscribe(value => published.push(value));
      const sent: unknown[] = [];
      component.formSubmit.subscribe(value => sent.push(value));
      component.goToStep('mechanics');

      component.onNext(new Event('submit'));

      expect(published).toEqual([]);
      expect(sent.length).toBe(1);
    });
  });

  describe('editing a published package', () => {
    const PUBLISHED: CourseCatalogManageOffer = {
      id: 201,
      courseId: 'C1',
      templateId: 'tpl-ai-credits',
      itemType: 'AI_CREDITS',
      customName: 'Créditos x50',
      coinPrice: 250,
      unitsSold: 3,
      active: true,
      configuration: { itemType: 'AI_CREDITS', creditsQuantity: 50 },
      icon: { shape: 1, variant: 'default' },
      packagesAvailable: 12,
      capacityPoolId: 'pool-1',
    };

    function edit(): ComponentFixture<OfferFormComponent> {
      const editing = TestBed.createComponent(OfferFormComponent);
      editing.componentRef.setInput('cohortEndDate', '2099-11-30');
      editing.componentRef.setInput('mode', 'edit');
      editing.componentRef.setInput('initialValue', PUBLISHED);
      editing.detectChanges();
      editing.componentInstance.goToStep('pricing');
      editing.detectChanges();
      return editing;
    }

    it('hides the stock: the professor widens the quota from the Créditos tab', () => {
      const editing = edit();
      const shown = (editing.nativeElement as HTMLElement).textContent ?? '';

      expect(shown).not.toContain('Unidades a la venta');
      expect(shown).not.toContain('Cantidad de paquetes');
    });

    it('sends no stock change, so the quota and the stock never diverge', () => {
      const request = edit().componentInstance.buildUpdateRequest();

      expect('totalStock' in request).toBe(false);
      expect('unlimitedStock' in request).toBe(false);
    });

    it('shows remaining packages in preview when editing an offer, instead of "Cupo de paquetes sin informar"', () => {
      const editing = edit();
      const preview = editing.componentInstance.previewView();
      expect(preview?.stock.text).toBe('Quedan 12 paquetes');
    });
  });

  describe('credits per package rejection', () => {
    it('rejects special characters like -10 and shows special characters error instead of transforming value', () => {
      component.goToStep('mechanics');
      fixture.detectChanges();
      const input = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('generic-input'),
      )
        .find(el => el.textContent?.includes('Créditos de IA por paquete'))
        ?.querySelector('input');
      expect(input).not.toBeNull();

      const event = new KeyboardEvent('keydown', { key: '-', bubbles: true, cancelable: true });
      input!.dispatchEvent(event);
      fixture.detectChanges();
      expect(event.defaultPrevented).toBe(true);
      expect(component.creditsQuantityRejectionCause()).toBe('priceSpecialCharacters');
      expect(component.creditsQuantityError()).toContain(
        'No están permitidos caracteres especiales',
      );
    });

    it('does not keep "Siguiente" blocked by a refused keystroke while the credits are valid', () => {
      withPool({ distributable: 500000, salesEnabled: true });
      component.creditsQuantity.set('50');
      component.goToStep('mechanics');
      fixture.detectChanges();
      component.creditsQuantityField.rejectionCause.set('priceSpecialCharacters');
      const published = vi.fn();
      component.aiCreditsPublish.subscribe(published);

      component.onNext(new Event('submit'));

      expect(published).toHaveBeenCalledTimes(1);
    });

    it('tells its own maximum, not the coin price one, when typing past the digit limit', () => {
      component.goToStep('mechanics');
      fixture.detectChanges();
      const input = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('generic-input'),
      )
        .find(el => el.textContent?.includes('Créditos de IA por paquete'))
        ?.querySelector('input');
      input!.value = '10000';

      input!.dispatchEvent(
        new KeyboardEvent('keydown', { key: '0', bubbles: true, cancelable: true }),
      );

      expect(component.creditsQuantityRejection()).toBe('10.000 Max');
    });
  });

  describe('name limit notice', () => {
    it('renders the polite status element with tpi-sr-only so it does not duplicate visually above the field', () => {
      component.goToStep('general');
      component.customName.set('A'.repeat(50));
      fixture.detectChanges();

      const el = (fixture.nativeElement as HTMLElement).querySelector(
        'fieldset.has-aside > p[role="status"]',
      );
      expect(el).not.toBeNull();
      expect(el?.classList.contains('tpi-sr-only')).toBe(true);
      expect(el?.classList.contains('sr-only')).toBe(true);
      expect(el?.textContent).toContain('Llegaste al máximo de 50 caracteres');
    });
  });

  describe('description counter', () => {
    it('configures countLabel to separate used/max from descriptive text', () => {
      component.goToStep('general');
      fixture.detectChanges();
      const textarea = (fixture.nativeElement as HTMLElement).querySelector('generic-textarea');
      expect(textarea).not.toBeNull();
      const countEl = textarea?.querySelector('.count');
      expect(countEl).not.toBeNull();
      const visualCounter = countEl?.querySelector('span[aria-hidden="true"]');
      expect(visualCounter?.textContent?.trim()).toBe('0/500');
      expect(countEl?.textContent).not.toContain('0/5000');
      expect(countEl?.textContent).toContain('0/500 (0 de 500 caracteres)');
    });
  });

  it('sends the package as the configuration', () => {
    component.creditsQuantity.set('80');

    expect(component.buildConfiguration()).toEqual({ itemType: 'AI_CREDITS', creditsQuantity: 80 });
  });

  it('previews what the package delivers', () => {
    expect(component.previewEffectSummary()).toBe(
      'Cada compra da 50 créditos para consultar a los tutores de IA',
    );
  });

  it('tells in the hint what one purchase gives, with the typed amount once it is valid', () => {
    expect(component.aiCreditsHint()).toBe(
      'Cada compra le da al alumno 50 créditos para consultar a los tutores de IA. Múltiplo de 10, hasta 10000.',
    );

    component.creditsQuantity.set('15');

    expect(component.aiCreditsHint()).toBe(
      'Es lo que recibe el alumno en cada compra, para consultar a los tutores de IA. Múltiplo de 10, hasta 10000.',
    );
  });
});

describe('OfferFormComponent opening type (#2959)', () => {
  const SHIELD_TEMPLATE: BaseTemplate = {
    ...AI_CREDITS_TEMPLATE,
    templateId: 'tpl-shield-base',
    itemType: 'SHIELD',
    name: 'Escudo Base',
  };

  function open(preferred: 'AI_CREDITS' | null): ComponentFixture<OfferFormComponent> {
    const fixture = TestBed.createComponent(OfferFormComponent);
    fixture.componentRef.setInput('layout', 'single');
    fixture.componentRef.setInput('cohortEndDate', '2099-11-30');
    fixture.componentRef.setInput('templates', [SHIELD_TEMPLATE, AI_CREDITS_TEMPLATE]);
    fixture.componentRef.setInput('preferredType', preferred);
    fixture.detectChanges();
    return fixture;
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [OfferFormComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
  });

  it('opens on AI credits when the teacher comes from Créditos', () => {
    const fixture = open('AI_CREDITS');

    expect(fixture.componentInstance.itemType()).toBe('AI_CREDITS');
    expect(fixture.componentInstance.templateId()).toBe('tpl-ai-credits');
  });

  it('keeps the first type on offer in the generic flow', () => {
    const fixture = open(null);

    expect(fixture.componentInstance.itemType()).toBe('SHIELD');
  });

  it('suggests a package name, not a shield, as the example once AI credits is chosen', () => {
    const fixture = open('AI_CREDITS');
    const placeholders = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('input'),
    ).map(input => input.placeholder);

    expect(placeholders).toContain('Por ejemplo: Paquete de 100 créditos de IA');
    expect(placeholders).not.toContain('Por ejemplo: Escudo rúnico de laboratorio');
  });

  it('shows the reserve notice once in the single layout, not again under the credits field', () => {
    const fixture = open('AI_CREDITS');
    fixture.componentRef.setInput('aiCreditsPool', { distributable: 100, salesEnabled: true });
    fixture.componentInstance.packages.set('50');
    fixture.componentInstance.creditsQuantity.set('50');
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    const matches = text.match(/Vas a reservar/g) ?? [];

    expect(matches.length).toBeLessThanOrEqual(1);
  });
});
