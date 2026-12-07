import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { DEFAULT_SYSTEM_SETTINGS } from '../../../../core/config/system-settings/system-settings.models';
import { I18nPort } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { textOf } from '../../../../testing/dom.testing';
import { BaseTemplate, CourseCatalogManageOffer } from '../../data-access/catalog-manage.models';
import { GoalCreateRequest, GoalProfessorView } from '../../data-access/course-goals-manage.models';
import { EXTERNAL_ICON_KINDS } from '../../data-access/goal-benefit-art';
import { toLocalDateTimeInput } from '../../data-access/goal-closes-at';
import { FakeOfferPicker, fakeOfferPicker } from '../../data-access/offer-picker.testing';
import { ItemIconPickerComponent } from '../item-icon-picker/item-icon-picker.component';
import { GoalFormComponent } from './goal-form.component';

/**
 * `dd/MM/yyyy HH:mm` the form writes for an instant: in the zone the app writes dates in
 * (SYS-02), not in the one of the machine that runs the spec. The picker keeps the local time of
 * the machine, so the instants below are built from local time and only their text changes zone.
 */
function platformText(instant: Date): string {
  const parts = new Intl.DateTimeFormat('es-AR', {
    timeZone: DEFAULT_SYSTEM_SETTINGS.timeZone,
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).formatToParts(instant);
  const part = (type: string): string => parts.find(entry => entry.type === type)?.value ?? '';
  return `${part('day')}/${part('month')}/${part('year')} ${part('hour')}:${part('minute')}`;
}

/** The manage row tpi-market sends for an offer, before `mapOffer`. */
function rawOf(offer: CourseCatalogManageOffer): Record<string, unknown> {
  const { itemType: _type, ...configuration } = offer.configuration as unknown as Record<
    string,
    unknown
  >;
  return {
    id: offer.id,
    courseId: offer.courseId,
    templateId: offer.templateId,
    itemType: offer.itemType,
    name: offer.customName,
    description: offer.customDescription,
    coinPrice: offer.coinPrice,
    unitsSold: offer.unitsSold,
    limitedStock: false,
    active: offer.active,
    publicationExpiresAt: offer.publicationExpiresAt,
    configuration,
    iconShape: offer.icon.shape,
    iconVariant: offer.icon.variant,
  };
}

/** The reward offers the server answers for the current search: `offers`, out of `total`. */
function pickerWith(offers: CourseCatalogManageOffer[], total = offers.length): FakeOfferPicker {
  return fakeOfferPicker(offers.map(rawOf), { total, size: 20 });
}

describe('GoalFormComponent', () => {
  let component: GoalFormComponent;
  let fixture: ComponentFixture<GoalFormComponent>;

  const mockTemplates: BaseTemplate[] = [
    {
      templateId: 'tpl-shield',
      name: 'Escudo Base',
      itemType: 'SHIELD',
      defaultCoinPrice: 100,
      parameters: [],
      defaultConfiguration: {},
    },
    {
      templateId: 'tpl-boost-exam',
      name: 'Boost Examen',
      itemType: 'BOOST_XP',
      defaultCoinPrice: 200,
      parameters: [],
      defaultConfiguration: { boostMode: 'PER_EXAM' },
    },
    {
      templateId: 'tpl-boost-ttl',
      name: 'Boost Tiempo',
      itemType: 'BOOST_XP',
      defaultCoinPrice: 150,
      parameters: [],
      defaultConfiguration: { boostMode: 'TTL' },
    },
    {
      templateId: 'tpl-life',
      name: 'Poción de Vida',
      itemType: 'LIFE',
      defaultCoinPrice: 300,
      parameters: [],
      defaultConfiguration: {},
    },
  ];

  const mockOffers: CourseCatalogManageOffer[] = [
    {
      id: 1,
      courseId: 'C1',
      templateId: 'tpl-shield',
      itemType: 'SHIELD',
      customName: 'Escudo Oferta',
      coinPrice: 50,
      unitsSold: 0,
      icon: { shape: 1, variant: 'default' },
      active: true,
      configuration: {
        itemType: 'SHIELD',
        charges: 1,
        applicableChallenges: 'ALL',
        usableInExams: true,
      },
    },
    {
      id: 2,
      courseId: 'C1',
      templateId: 'tpl-boost-ttl',
      itemType: 'BOOST_XP',
      customName: 'Boost TTL Oferta',
      coinPrice: 80,
      unitsSold: 0,
      icon: { shape: 1, variant: 'default' },
      active: true,
      configuration: { itemType: 'BOOST_XP', multiplier: 2, boostMode: 'TTL' },
    },
    {
      id: 3,
      courseId: 'C1',
      templateId: 'tpl-life',
      itemType: 'LIFE',
      customName: 'Vida Oferta',
      coinPrice: 150,
      unitsSold: 0,
      icon: { shape: 1, variant: 'default' },
      active: true,
      configuration: { itemType: 'LIFE', livesGranted: 1 },
    },
  ];

  afterEach(() => vi.useRealTimers());

  beforeEach(async () => {
    // Deadlines in these specs are relative to this fixed "today" (max two months ahead).
    vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-10-18T12:00:00') });
    await TestBed.configureTestingModule({
      imports: [GoalFormComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(GoalFormComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.componentRef.setInput('templates', mockTemplates);
    // The server answers GOAL_REWARD with shields and PER_EXAM boosts only (CA2, D28).
    fixture.componentRef.setInput('rewardPicker', pickerWith([mockOffers[0]]));
    fixture.detectChanges();
  });

  it('filters reward templates to SHIELD and boosts, and lists the offers the server sent', () => {
    // A template reward is always saved as PER_EXAM, so a TTL boost template is offered too.
    expect(component.eligibleTemplates().map(t => t.templateId)).toEqual([
      'tpl-shield',
      'tpl-boost-exam',
      'tpl-boost-ttl',
    ]);

    expect(component.offerSelectOptions().map(option => option.value)).toEqual(['1']);
  });

  it('shows every section on one screen, without stepper or Next, in the single layout', () => {
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('generic-stepper')).not.toBeNull();

    fixture.componentRef.setInput('layout', 'single');
    fixture.detectChanges();

    expect(root.querySelector('generic-stepper')).toBeNull();
    const visible = root.querySelectorAll('.form-section:not([hidden])');
    expect(visible.length).toBe(3);
    expect(root.querySelector('.review-actions:not([hidden])')).not.toBeNull();
    expect(root.querySelector('.actions')?.textContent).not.toContain('Siguiente');
  });

  it('builds a template reward in its own sub-screen and opens "Más opciones" on its errors', () => {
    const root = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('layout', 'single');
    component.rewardItemSource.set('template');
    fixture.detectChanges();

    expect(root.querySelector('.reward-summary')).not.toBeNull();
    expect(root.querySelector('.builder')).toBeNull();

    root.querySelector<HTMLElement>('.reward-summary generic-button')?.click();
    fixture.detectChanges();

    expect(root.querySelector('.builder')).not.toBeNull();
    expect(root.querySelectorAll('.form-section:not([hidden])').length).toBe(0);
    expect(component.selectedTemplateId()).not.toBe('');

    component.description.set('x'.repeat(600));
    component.submitCreate(false);
    fixture.detectChanges();

    expect(root.querySelector('.student-view-card')).not.toBeNull();
  });

  it('recognizes create mode when initialGoal is null', () => {
    expect(component.isEdit()).toBe(false);
    expect(component.hasContributions()).toBe(false);
  });

  it('starts a new goal closing 7 days ahead at 23:59, accepted by the validation (R9)', () => {
    expect(component.closesAt()).toBe('2026-10-25T23:59');

    component.submitCreate(true);

    expect(component.fieldError('closesAt')).toBe('');
  });

  it('uses DD/MM/YYYY date field and time field for closing date (R9)', () => {
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-date-field')).not.toBeNull();
    expect(host.querySelector('generic-time-field')).not.toBeNull();
    expect(host.querySelector('generic-date-time-field')).toBeNull();
  });

  it('uses singular "moneda" in review summary when amount is 1 (R2)', () => {
    component.title.set('Meta de prueba');
    component.targetAmountStr.set('1');
    component.maxPerStudentStr.set('1');
    fixture.detectChanges();

    const target = component.reviewItems().find(item => item.label === 'Meta total de monedas');
    expect(target?.value).toBe('1 moneda');
    const maxPer = component.reviewItems().find(item => item.label === 'Aporte máximo por alumno');
    expect(maxPer?.value).toBe('1 moneda');
  });

  it('warns and requires confirmation before publishing an unreachable goal (R8)', () => {
    const published: GoalCreateRequest[] = [];
    const drafts: GoalCreateRequest[] = [];
    component.publishGoal.subscribe(req => published.push(req));
    component.saveDraft.subscribe(req => drafts.push(req));

    fixture.componentRef.setInput('enrolledStudents', 18);
    component.title.set('Meta inalcanzable');
    component.targetAmountStr.set('1000');
    component.benefitType.set('EXTERNAL');
    component.externalBenefitTitle.set('Beneficio');
    component.contributionMode.set('FREE');
    component.maxPerStudentStr.set('10');
    component.onFailure.set('FORFEIT');
    component.closesAt.set('2026-11-20T23:59');
    fixture.detectChanges();

    expect(component.reachabilityWarning()).toEqual({
      enrolledStudents: 18,
      maxCollectible: 180,
      targetAmount: 1000,
      forfeit: true,
    });
    expect(component.reachabilityMessage()).toContain(
      'Con 18 alumnos se pueden juntar como máximo 180 monedas.',
    );
    expect(component.reachabilityMessage()).toContain('Retener monedas');

    // Draft still saves without confirmation modal.
    component.submitCreate(false);
    expect(drafts.length).toBe(1);

    // Publishing opens confirmation modal and blocks until confirmed.
    component.submitCreate(true);
    fixture.detectChanges();
    expect(published.length).toBe(0);
    expect(component.unreachableConfirmOpen()).toBe(true);

    // Confirming emits publishGoal.
    (component as unknown as { confirmUnreachablePublish(): void }).confirmUnreachablePublish();
    expect(published.length).toBe(1);
    expect(component.unreachableConfirmOpen()).toBe(false);
  });

  it('keeps the closing time of the loaded goal instead of the new-goal default', () => {
    fixture.componentRef.setInput('initialGoal', {
      goalId: 11,
      title: 'Meta guardada',
      status: 'DRAFT',
      benefitType: 'EXTERNAL',
      externalBenefit: { title: 'Puntos extra' },
      contributionMode: 'FREE',
      onFailure: 'REFUND',
      targetAmount: 500,
      confirmedAmount: 0,
      committedAmount: 0,
      progressPercent: 0,
      contributorsCount: 0,
      closesAt: '2026-12-01T23:59:59',
      remainingSeconds: 3600,
      hasContributions: false,
    } satisfies GoalProfessorView);
    fixture.detectChanges();

    expect(component.closesAt()).toBe(toLocalDateTimeInput('2026-12-01T23:59:59'));
    expect(component.isDirty()).toBe(false);
  });

  it('is clean when created and dirty once a field changes', () => {
    expect(component.isDirty()).toBe(false);

    component.title.set('Meta nueva');
    expect(component.isDirty()).toBe(true);

    component.title.set('');
    expect(component.isDirty()).toBe(false);
  });

  it('is clean with the loaded goal and dirty only when it differs from it', () => {
    const goal: GoalProfessorView = {
      goalId: 10,
      title: 'Meta en edición',
      status: 'OPEN',
      benefitType: 'EXTERNAL',
      externalBenefit: { title: 'Puntos extra' },
      contributionMode: 'FREE',
      onFailure: 'REFUND',
      targetAmount: 500,
      confirmedAmount: 0,
      committedAmount: 0,
      progressPercent: 0,
      contributorsCount: 0,
      closesAt: '2026-12-01T23:59:59',
      remainingSeconds: 3600,
      hasContributions: false,
    };
    fixture.componentRef.setInput('initialGoal', goal);
    fixture.detectChanges();
    expect(component.isDirty()).toBe(false);

    component.targetAmountStr.set('600');
    expect(component.isDirty()).toBe(true);

    component.targetAmountStr.set('500');
    expect(component.isDirty()).toBe(false);
  });

  it('recognizes edit mode and populates values', () => {
    const goal: GoalProfessorView = {
      goalId: 10,
      title: 'Meta en edición',
      description: 'Descripción de prueba',
      status: 'OPEN',
      benefitType: 'EXTERNAL',
      externalBenefit: { title: 'Puntos extra' },
      contributionMode: 'FIXED',
      fixedAmount: 50,
      onFailure: 'REFUND',
      targetAmount: 500,
      confirmedAmount: 100,
      committedAmount: 150,
      progressPercent: 20,
      contributorsCount: 2,
      closesAt: '2026-12-01T23:59:59',
      remainingSeconds: 3600,
      hasContributions: true,
    };

    fixture.componentRef.setInput('initialGoal', goal);
    fixture.detectChanges();

    expect(component.isEdit()).toBe(true);
    expect(component.hasContributions()).toBe(true);
    expect(component.title()).toBe('Meta en edición');
    expect(component.targetAmountStr()).toBe('500');
    expect(component.fixedAmountStr()).toBe('50');
    expect(component.externalBenefitTitle()).toBe('Puntos extra');
  });

  it('emits saveDraft on submitCreate with publish=false', () => {
    let emitted: unknown = null;
    component.saveDraft.subscribe(val => (emitted = val));

    component.title.set('Meta borrador');
    component.targetAmountStr.set('1000');
    component.benefitType.set('EXTERNAL');
    component.externalBenefitTitle.set('Beneficio prueba');
    component.contributionMode.set('FREE');
    component.closesAt.set('2026-12-01T12:00:00');

    component.submitCreate(false);

    expect(emitted).not.toBeNull();
    const req = emitted as Record<string, unknown>;
    expect(req['title']).toBe('Meta borrador');
    expect(req['publish']).toBe(false);
  });

  it('emits publishGoal on submitCreate with publish=true', () => {
    let emitted: unknown = null;
    component.publishGoal.subscribe(val => (emitted = val));

    component.title.set('Meta para publicar');
    component.targetAmountStr.set('500');
    component.benefitType.set('EXTERNAL');
    component.externalBenefitTitle.set('Beneficio');
    component.contributionMode.set('FIXED');
    component.fixedAmountStr.set('100');
    component.closesAt.set('2026-12-01T12:00:00');

    component.submitCreate(true);

    expect(emitted).not.toBeNull();
    const req = emitted as Record<string, unknown>;
    expect(req['publish']).toBe(true);
  });

  it('emits saveChanges on submitUpdate', () => {
    const goal: GoalProfessorView = {
      goalId: 10,
      title: 'Meta en edición',
      status: 'OPEN',
      benefitType: 'EXTERNAL',
      externalBenefit: { title: 'Puntos extra' },
      contributionMode: 'FREE',
      onFailure: 'REFUND',
      targetAmount: 500,
      confirmedAmount: 0,
      committedAmount: 0,
      progressPercent: 0,
      contributorsCount: 0,
      closesAt: '2026-12-01T23:59:59',
      remainingSeconds: 3600,
      hasContributions: false,
    };

    fixture.componentRef.setInput('initialGoal', goal);
    fixture.detectChanges();

    let emitted: unknown = null;
    component.saveChanges.subscribe(val => (emitted = val));

    component.title.set('Meta con nuevo título');
    component.submitUpdate();

    expect(emitted).not.toBeNull();
    const req = emitted as Record<string, unknown>;
    expect(req['title']).toBe('Meta con nuevo título');
  });

  describe('save and publish from the edit form (Task-11816)', () => {
    const editableGoal: GoalProfessorView = {
      goalId: 12,
      title: 'Meta en borrador',
      status: 'DRAFT',
      benefitType: 'EXTERNAL',
      externalBenefit: { title: 'Puntos extra' },
      contributionMode: 'FREE',
      onFailure: 'REFUND',
      targetAmount: 500,
      confirmedAmount: 0,
      committedAmount: 0,
      progressPercent: 0,
      contributorsCount: 0,
      closesAt: '2026-12-01T23:59:59',
      remainingSeconds: 3600,
      hasContributions: false,
    };

    function buttonLabelled(label: string): HTMLButtonElement | undefined {
      return Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
      ).find(button => button.textContent?.trim() === label);
    }

    function edit(goal: GoalProfessorView): void {
      fixture.componentRef.setInput('initialGoal', goal);
      fixture.detectChanges();
    }

    it('shows "Guardar y publicar" next to "Guardar cambios" for a draft goal', () => {
      edit(editableGoal);

      expect(buttonLabelled('Guardar y publicar')).toBeDefined();
      expect(buttonLabelled('Guardar cambios')).toBeDefined();
    });

    it('emits saveAndPublish with the update request, and not saveChanges', () => {
      edit(editableGoal);
      const published: unknown[] = [];
      const saved: unknown[] = [];
      component.saveAndPublish.subscribe(request => published.push(request));
      component.saveChanges.subscribe(request => saved.push(request));

      component.title.set('Meta lista para publicar');
      buttonLabelled('Guardar y publicar')?.click();

      expect(published).toHaveLength(1);
      expect((published[0] as Record<string, unknown>)['title']).toBe('Meta lista para publicar');
      expect(saved).toHaveLength(0);
    });

    it('does not emit saveAndPublish while the form is invalid', () => {
      edit(editableGoal);
      const published: unknown[] = [];
      component.saveAndPublish.subscribe(request => published.push(request));

      component.title.set('   ');
      buttonLabelled('Guardar y publicar')?.click();

      expect(published).toHaveLength(0);
    });

    it('disables both save buttons while submitting', () => {
      edit(editableGoal);
      fixture.componentRef.setInput('submitting', true);
      fixture.detectChanges();

      expect(buttonLabelled('Guardar y publicar')?.disabled).toBe(true);
      expect(buttonLabelled('Guardar cambios')?.disabled).toBe(true);
    });

    it('does not offer it for a goal that is already open', () => {
      edit({ ...editableGoal, status: 'OPEN' });

      expect(buttonLabelled('Guardar y publicar')).toBeUndefined();
      expect(buttonLabelled('Guardar cambios')).toBeDefined();
    });

    it('does not add it to the create form', () => {
      expect(buttonLabelled('Guardar y publicar')).toBeUndefined();
      expect(buttonLabelled('Publicar meta')).toBeDefined();
    });
  });

  describe('template description as placeholder (Task-11816, D2)', () => {
    const templateDescription = 'Absorbe un intento fallido de un desafío.';

    function descriptionPlaceholder(): string | undefined {
      const field = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('generic-textarea'),
      ).find(
        candidate =>
          candidate.querySelector('label')?.textContent?.trim() === 'Descripción personalizada',
      );
      return field?.querySelector('textarea')?.placeholder;
    }

    function withTemplateDescription(description: string | undefined): void {
      fixture.componentRef.setInput(
        'templates',
        mockTemplates.map(t => (t.templateId === 'tpl-shield' ? { ...t, description } : t)),
      );
    }

    it('shows the chosen template description when creating', () => {
      withTemplateDescription(templateDescription);
      component.rewardItemSource.set('template');
      component.selectedTemplateId.set('tpl-shield');
      fixture.detectChanges();

      expect(descriptionPlaceholder()).toBe(templateDescription);
    });

    it('follows the template when another one is chosen', () => {
      withTemplateDescription(templateDescription);
      component.rewardItemSource.set('template');
      component.selectedTemplateId.set('tpl-shield');
      fixture.detectChanges();
      component.selectedTemplateId.set('tpl-boost-exam');
      fixture.detectChanges();

      expect(descriptionPlaceholder()).toBe('');
    });

    it('has no placeholder when the template has no description', () => {
      withTemplateDescription(undefined);
      component.rewardItemSource.set('template');
      component.selectedTemplateId.set('tpl-shield');
      fixture.detectChanges();

      expect(descriptionPlaceholder()).toBe('');
    });

    it('shows it when editing a goal whose custom description is empty', () => {
      withTemplateDescription(templateDescription);
      fixture.componentRef.setInput('initialGoal', {
        goalId: 13,
        title: 'Meta con escudo',
        status: 'DRAFT',
        benefitType: 'ITEM',
        rewardItem: {
          templateId: 'tpl-shield',
          itemType: 'SHIELD',
          customName: 'Escudo del curso',
          customDescription: '',
          configuration: { charges: 1 },
        },
        contributionMode: 'FREE',
        onFailure: 'REFUND',
        targetAmount: 500,
        confirmedAmount: 0,
        committedAmount: 0,
        progressPercent: 0,
        contributorsCount: 0,
        closesAt: '2026-12-01T23:59:59',
        remainingSeconds: 3600,
        hasContributions: false,
      } satisfies GoalProfessorView);
      fixture.detectChanges();

      expect(descriptionPlaceholder()).toBe(templateDescription);
    });

    it('still saves an empty description as the template one', () => {
      withTemplateDescription(templateDescription);
      let emitted: GoalCreateRequest | null = null;
      component.saveDraft.subscribe(request => (emitted = request));
      component.title.set('Meta con escudo');
      component.targetAmountStr.set('500');
      component.rewardItemSource.set('template');
      component.selectedTemplateId.set('tpl-shield');
      component.closesAt.set('2026-11-20T12:00');
      fixture.detectChanges();

      component.submitCreate(false);

      expect(emitted!.rewardItem).toMatchObject({ customDescription: templateDescription });
    });

    it('lets a boost reward choose where it applies and its exam use, like a shield, and sends them', () => {
      let emitted: GoalCreateRequest | null = null;
      component.saveDraft.subscribe(request => (emitted = request));
      component.title.set('Meta con potenciador');
      component.targetAmountStr.set('500');
      component.rewardItemSource.set('template');
      component.selectedTemplateId.set('tpl-boost-exam');
      component.closesAt.set('2026-11-20T12:00');
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.textContent).toContain('Dónde aplica');
      expect(host.textContent).toContain('¿Se puede usar en exámenes?');
      const toggle = host.querySelector<HTMLInputElement>('generic-switch input[type="checkbox"]');
      expect(toggle?.checked).toBe(true);

      component.rewardApplies.set('PRACTICAL_ONLY');
      toggle?.click();
      fixture.detectChanges();
      component.submitCreate(false);

      expect(emitted!.rewardItem).toMatchObject({
        configuration: { applicableChallenges: 'PRACTICAL_ONLY', usableInExams: false },
      });
    });

    it('starts the exam switch from the template and resets it when the template changes', () => {
      fixture.componentRef.setInput(
        'templates',
        mockTemplates.map(t =>
          t.templateId === 'tpl-shield'
            ? { ...t, defaultConfiguration: { usableInExams: false } }
            : t,
        ),
      );
      component.rewardItemSource.set('template');
      component.selectedTemplateId.set('tpl-shield');
      expect(component.rewardUsableInExams()).toBe(false);

      component.selectedTemplateId.set('tpl-boost-exam');
      expect(component.rewardUsableInExams()).toBe(true);
    });

    it('starts where the reward applies from the template and resets it when the template changes', () => {
      fixture.componentRef.setInput(
        'templates',
        mockTemplates.map(t =>
          t.templateId === 'tpl-boost-exam'
            ? {
                ...t,
                defaultConfiguration: {
                  ...t.defaultConfiguration,
                  applicableChallenges: 'THEORETICAL_ONLY' as const,
                },
              }
            : t,
        ),
      );
      component.rewardItemSource.set('template');
      component.selectedTemplateId.set('tpl-boost-exam');
      expect(component.rewardApplies()).toBe('THEORETICAL_ONLY');

      component.rewardApplies.set('PRACTICAL_ONLY');
      component.selectedTemplateId.set('tpl-shield');
      expect(component.rewardApplies()).toBe('ALL');
    });

    it('loads the exam use of a saved template reward and counts a change as a change', () => {
      fixture.componentRef.setInput('templates', mockTemplates);
      fixture.componentRef.setInput('initialGoal', {
        goalId: 11,
        title: 'Meta con potenciador',
        status: 'DRAFT',
        benefitType: 'ITEM',
        rewardItem: {
          templateId: 'tpl-boost-exam',
          itemType: 'BOOST_XP',
          customName: 'Boost Examen',
          configuration: {
            multiplier: 2,
            boostMode: 'PER_EXAM',
            attempts: 1,
            applicableChallenges: 'ALL',
            usableInExams: false,
          },
        },
        contributionMode: 'FREE',
        onFailure: 'REFUND',
        targetAmount: 500,
        confirmedAmount: 0,
        committedAmount: 0,
        progressPercent: 0,
        contributorsCount: 0,
        closesAt: '2026-12-01T23:59:59',
        remainingSeconds: 3600,
        hasContributions: false,
      });
      fixture.detectChanges();

      expect(component.rewardUsableInExams()).toBe(false);
      expect(component.isDirty()).toBe(false);

      component.rewardUsableInExams.set(true);
      expect(component.isDirty()).toBe(true);
    });

    it('sends no icon for a template item until tpi-market stores it, and resets it with the template', () => {
      let emitted: GoalCreateRequest | null = null;
      component.saveDraft.subscribe(request => (emitted = request));
      component.title.set('Meta con escudo');
      component.targetAmountStr.set('500');
      component.rewardItemSource.set('template');
      component.selectedTemplateId.set('tpl-shield');
      component.iconShape.set(3);
      component.iconVariant.set('emerald');
      component.closesAt.set('2026-11-20T12:00');
      fixture.detectChanges();

      component.submitCreate(false);

      // tpi-market ignores the reward icon, so it is neither offered nor sent.
      expect(emitted!.rewardItem).not.toHaveProperty('iconShape');
      expect(emitted!.rewardItem).not.toHaveProperty('iconVariant');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-item-icon-picker'),
      ).toBeNull();
      component.selectedTemplateId.set('tpl-boost-exam');
      expect(component.iconShape()).toBe(1);
      expect(component.iconVariant()).toBe('default');
    });
  });

  it('displays server-side field errors with priority', () => {
    fixture.componentRef.setInput('serverFieldErrors', {
      title: 'El título ya está en uso',
    });
    fixture.detectChanges();

    expect(component.fieldError('title')).toBe('El título ya está en uso');
  });

  it('draws Cancelar as a ghost button, not as a quiet one', () => {
    const cancel = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.actions button'),
    ).find(button => button.textContent?.includes('Cancelar'));

    expect(cancel?.classList.contains('tpi-btn-ghost')).toBe(true);
    expect(cancel?.classList.contains('tpi-btn-quiet')).toBe(false);
  });

  it('emits cancelled when cancel action is triggered', () => {
    let cancelled = false;
    component.cancelled.subscribe(() => (cancelled = true));
    component.cancelled.emit();
    expect(cancelled).toBe(true);
  });

  it('explains each failure policy in a small info button, the forfeit one with its warning', () => {
    component.onFailure.set('FORFEIT');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const tips = Array.from(host.querySelectorAll('.policy-tip-button')).map(
      button => button.getAttribute('aria-label') ?? '',
    );
    expect(tips.length).toBe(2);
    expect(tips[1]).toContain('perderán todas las monedas');
    expect(textOf(fixture)).not.toContain('Atención: política sin reembolso');
  });

  it('displays student favor help text under restricted fields when hasContributions is true', () => {
    const goal: GoalProfessorView = {
      goalId: 10,
      title: 'Meta en edición',
      status: 'OPEN',
      benefitType: 'EXTERNAL',
      contributionMode: 'FREE',
      minContribution: 10,
      maxPerStudent: 100,
      onFailure: 'FORFEIT',
      targetAmount: 500,
      confirmedAmount: 50,
      committedAmount: 50,
      progressPercent: 10,
      contributorsCount: 1,
      closesAt: '2026-12-01T23:59:59',
      remainingSeconds: 3600,
      hasContributions: true,
    };

    fixture.componentRef.setInput('initialGoal', goal);
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('Solo podés cambiarlo a favor de los alumnos');
  });

  describe('rendered behaviour (CA1, CA3, CA4, BDD-2)', () => {
    function root(): HTMLElement {
      return fixture.nativeElement as HTMLElement;
    }

    it('names each group that has a help button by its title alone, not by the button', () => {
      const groups = Array.from(root().querySelectorAll('fieldset')).filter(group =>
        group.querySelector('legend app-help-hint'),
      );
      expect(groups.length).toBeGreaterThan(0);
      for (const group of groups) {
        const id = group.getAttribute('aria-labelledby');
        const title = id ? group.ownerDocument.getElementById(id) : null;
        expect(title?.textContent?.trim()).toBeTruthy();
        expect(title?.textContent).not.toContain('Ayuda');
        expect(group.querySelector('legend')?.contains(title)).toBe(true);
      }
    });

    function inputLabelled(label: string): HTMLInputElement {
      if (label === 'Fecha y hora de cierre') {
        // The closing date is a date field plus a time field; the limit the picker gets is the date-time one.
        const input = root().querySelector<HTMLInputElement>('generic-date-field input');
        if (!input) throw new Error('No closing date field found');
        input.setAttribute('max', component.maxClosesAtValue());
        input.setAttribute('data-date-time-field', 'true');
        return input;
      }
      const field = Array.from(root().querySelectorAll('generic-input')).find(
        candidate => candidate.querySelector('label')?.textContent?.trim() === label,
      );
      const input = field?.querySelector('input');
      if (!input) throw new Error(`No input labelled "${label}"`);
      return input;
    }

    function typeInto(input: HTMLInputElement, value: string): void {
      if (input.getAttribute('data-date-time-field') === 'true') {
        component.closesAt.set(value);
        fixture.detectChanges();
        return;
      }
      input.value = value;
      input.dispatchEvent(new Event('input'));
      fixture.detectChanges();
    }

    function leave(input: HTMLInputElement): void {
      input.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
      fixture.detectChanges();
    }

    /** Text of every element an `aria-describedby` points to or rendered inline in the component. */
    function descriptionOf(element: Element): string {
      const described = (element.getAttribute('aria-describedby') ?? '')
        .split(' ')
        .filter(Boolean)
        .map(id => document.getElementById(id)?.textContent?.trim() ?? '')
        .join(' | ');
      const dtField =
        element.getAttribute('data-date-time-field') === 'true'
          ? root().querySelector('generic-date-time-field')
          : element.querySelector('generic-date-time-field');
      const searchRoot = dtField ?? element;
      const errTexts = Array.from(searchRoot.querySelectorAll('.tpi-err, .field-error'))
        .map(el => el.textContent?.trim() ?? '')
        .filter(Boolean);
      return [described, ...errTexts].filter(Boolean).join(' | ');
    }

    function clickButton(label: string): void {
      Array.from(root().querySelectorAll<HTMLButtonElement>('button'))
        .find(button => button.textContent?.trim() === label)
        ?.click();
      fixture.detectChanges();
    }

    const contributedGoal: GoalProfessorView = {
      goalId: 40,
      title: 'Meta con aportes',
      status: 'OPEN',
      benefitType: 'EXTERNAL',
      externalBenefit: { title: 'Puntos extra' },
      contributionMode: 'FREE',
      minContribution: 20,
      maxPerStudent: 100,
      onFailure: 'REFUND',
      targetAmount: 500,
      confirmedAmount: 200,
      committedAmount: 200,
      progressPercent: 40,
      contributorsCount: 4,
      closesAt: '2026-12-01T23:59:00',
      publishedAt: '2026-10-10T10:00:00',
      remainingSeconds: 3600,
      hasContributions: true,
    };

    function editContributed(overrides: Partial<GoalProfessorView> = {}): void {
      fixture.componentRef.setInput('initialGoal', { ...contributedGoal, ...overrides });
      fixture.detectChanges();
    }

    it('moves real focus to the first invalid control after a failed submit', () => {
      inputLabelled('Título de la meta');
      typeInto(inputLabelled('Título de la meta'), 'Meta con título');

      clickButton('Publicar meta');

      // The title is valid, so focus lands on the next invalid control: the target.
      expect(document.activeElement).toBe(inputLabelled('Meta total de monedas'));
      expect(inputLabelled('Meta total de monedas').getAttribute('aria-invalid')).toBe('true');
    });

    describe('max closing date (issue #11153)', () => {
      it('limits the date picker to two months from today, to the minute', () => {
        expect(inputLabelled('Fecha y hora de cierre').getAttribute('max')).toBe(
          '2026-12-18T12:00',
        );
      });

      it('limits an edited goal to two months from its publication', () => {
        editContributed({ hasContributions: false, committedAmount: 0 });

        // published_at comes from tpi-market in UTC; the picker shows its local time (#11165).
        expect(inputLabelled('Fecha y hora de cierre').getAttribute('max')).toBe(
          toLocalDateTimeInput('2026-12-10T10:00:00'),
        );
      });

      it('names the exact max date and time when the closing date passes it', () => {
        const closesAt = inputLabelled('Fecha y hora de cierre');

        typeInto(closesAt, '2026-12-18T12:01');
        clickButton('Publicar meta');

        expect(descriptionOf(closesAt)).toContain(
          'La fecha de cierre no puede superar los 2 meses desde la publicación. ' +
            `La fecha máxima es ${platformText(new Date('2026-12-18T12:00'))}.`,
        );
      });

      it('names the max date when tpi-market rejects the 2 months (#11165)', () => {
        fixture.componentRef.setInput('serverFieldErrors', {
          closes_at: 'marketplace.goals.validation.closesAtDurationExceeded',
        });
        fixture.detectChanges();

        expect(descriptionOf(inputLabelled('Fecha y hora de cierre'))).toContain(
          'La fecha de cierre no puede superar los 2 meses desde la publicación. ' +
            `La fecha máxima es ${platformText(new Date('2026-12-18T12:00'))}.`,
        );
      });

      it('accepts the max date and time itself', () => {
        const closesAt = inputLabelled('Fecha y hora de cierre');

        typeInto(closesAt, '2026-12-18T12:00');
        clickButton('Publicar meta');

        expect(descriptionOf(closesAt)).not.toContain('La fecha máxima');
      });

      it('keeps the picker limit and the message on the boundary the validation checks', () => {
        const closesAt = inputLabelled('Fecha y hora de cierre');
        typeInto(closesAt, '2026-12-18T12:02');
        clickButton('Publicar meta');
        expect(descriptionOf(closesAt)).toContain(
          `La fecha máxima es ${platformText(new Date('2026-12-18T12:00'))}.`,
        );

        // A minute later, editing another field re-runs the validation on the new clock.
        vi.setSystemTime(new Date('2026-10-18T12:01:10'));
        typeInto(inputLabelled('Título de la meta'), 'Meta editada');

        expect(inputLabelled('Fecha y hora de cierre').getAttribute('max')).toBe(
          '2026-12-18T12:01',
        );
        expect(descriptionOf(closesAt)).toContain(
          `La fecha máxima es ${platformText(new Date('2026-12-18T12:01'))}.`,
        );
      });
    });

    it.each([
      ['1e3', 'El monto objetivo debe ser un número entero de monedas.'],
      ['-5', 'El monto objetivo debe ser un número entero de monedas.'],
      ['1.5', 'El monto objetivo debe ser un número entero de monedas.'],
      ['10000000000', 'El monto objetivo no puede superar las 9.999.999.999 monedas.'],
    ])('flags the target %j instead of coercing it (el equipo del módulo)', (typed, message) => {
      const target = inputLabelled('Meta total de monedas');
      typeInto(target, typed);
      clickButton('Publicar meta');

      expect(target.value).toBe(typed);
      expect(descriptionOf(target)).toContain(message);
    });

    it('accepts the cap and refuses non-digit insertions in every amount (el equipo del módulo)', () => {
      const fields = [
        'Meta total de monedas',
        'Aporte mínimo por alumno (opcional)',
        'Aporte máximo por alumno (opcional)',
      ];
      fields.forEach(label => typeInto(inputLabelled(label), '9999999999'));
      clickButton('Publicar meta');

      const init = { bubbles: true, cancelable: true };
      const key = (k: string): Event => new KeyboardEvent('keydown', { key: k, ...init });
      const typed = (data: string): Event =>
        new InputEvent('beforeinput', { data, inputType: 'insertText', ...init });
      const paste = (text: string): Event =>
        Object.assign(new Event('paste', init), { clipboardData: { getData: () => text } });
      // Fresh events per field: a dispatched event keeps its canceled flag.
      const insertions = (): [Event, boolean][] => [
        ...['e', '-', '.', '+', '5'].map((k): [Event, boolean] => [key(k), k !== '5']),
        ...['e', '1.5', '7'].map((d): [Event, boolean] => [typed(d), d !== '7']),
        [paste('1e3'), true],
        [paste(' 12\n'), false],
      ];
      for (const label of fields) {
        const input = inputLabelled(label);
        expect(input.getAttribute('aria-invalid')).not.toBe('true');
        for (const [event, refused] of insertions()) {
          input.dispatchEvent(event);
          expect([event.type, event.defaultPrevented]).toEqual([event.type, refused]);
        }
      }
    });

    it('leaves invalid text for validation in a goal with contributions (el equipo del módulo)', () => {
      editContributed();
      const target = inputLabelled('Meta total de monedas');
      typeInto(target, '1e3');
      leave(target);
      clickButton('Guardar cambios');

      expect(target.value).toBe('1e3');
      expect(descriptionOf(target)).toContain(
        'El monto objetivo debe ser un número entero de monedas.',
      );
    });

    it('shows the fixed quota cap error in Spanish (el equipo del módulo)', () => {
      component.onContributionModeChange('FIXED');
      fixture.detectChanges();
      const fixed = inputLabelled('Monto fijo por alumno');
      typeInto(fixed, '10000000000');
      clickButton('Publicar meta');

      expect(descriptionOf(fixed)).toContain(
        'La cuota fija no puede superar las 9.999.999.999 monedas.',
      );
    });

    it('groups the thousands of an offer price in its option label (el equipo del módulo)', () => {
      fixture.componentRef.setInput(
        'rewardPicker',
        pickerWith([{ ...mockOffers[0], coinPrice: 1500 }]),
      );
      expect(component.offerSelectOptions()[0].label).toBe('Escudo Oferta (1.500 monedas)');
    });

    it('clamps the target between the committed and the original amount on leaving the field', () => {
      editContributed();
      const target = inputLabelled('Meta total de monedas');

      typeInto(target, '800');
      leave(target);
      expect(target.value).toBe('500');

      typeInto(target, '150');
      leave(target);
      expect(target.value).toBe('200');

      typeInto(target, '400');
      leave(target);
      expect(target.value).toBe('400');
    });

    it('only lets the minimum go down and the cap go up', () => {
      editContributed();
      const min = inputLabelled('Aporte mínimo por alumno (opcional)');
      const cap = inputLabelled('Aporte máximo por alumno (opcional)');

      typeInto(min, '50');
      leave(min);
      expect(min.value).toBe('20');

      typeInto(cap, '40');
      leave(cap);
      expect(cap.value).toBe('100');

      typeInto(min, '10');
      leave(min);
      typeInto(cap, '150');
      leave(cap);
      expect([min.value, cap.value]).toEqual(['10', '150']);
    });

    it('locks absent minimum and cap whether the API sends null or omits them', () => {
      editContributed({ minContribution: null, maxPerStudent: undefined });

      const min = inputLabelled('Aporte mínimo por alumno (opcional)');
      const cap = inputLabelled('Aporte máximo por alumno (opcional)');
      expect(min.disabled).toBe(true);
      expect(cap.disabled).toBe(true);
      expect(descriptionOf(min)).toContain('Parámetro bloqueado porque la meta ya tiene aportes.');
      expect(descriptionOf(cap)).toContain('Parámetro bloqueado porque la meta ya tiene aportes.');
    });

    it('links the exact help text to every restricted control and group', () => {
      editContributed();

      expect(descriptionOf(inputLabelled('Meta total de monedas'))).toContain(
        'Solo podés cambiarlo a favor de los alumnos',
      );
      expect(descriptionOf(inputLabelled('Aporte mínimo por alumno (opcional)'))).toContain(
        'Solo podés cambiarlo a favor de los alumnos',
      );
      expect(descriptionOf(inputLabelled('Descripción del beneficio externo'))).toContain(
        'Parámetro bloqueado porque la meta ya tiene aportes.',
      );

      const groups = Array.from(root().querySelectorAll('.control-group[role="group"]'));
      const byLabel = (label: string): Element | undefined =>
        groups.find(g => g.getAttribute('aria-label') === label);
      expect(descriptionOf(byLabel('Tipo de beneficio')!)).toContain('Parámetro bloqueado');
      expect(descriptionOf(byLabel('Modalidad de aporte')!)).toContain('Parámetro bloqueado');
      expect(descriptionOf(byLabel('Política si no se alcanza la meta')!)).toContain(
        'Solo podés cambiarlo a favor de los alumnos',
      );
    });

    it('BDD-2: with contributions it can neither raise the amount nor switch to FORFEIT', () => {
      editContributed();
      let emitted: unknown = null;
      component.saveChanges.subscribe(patch => (emitted = patch));

      const forfeit = Array.from(
        root().querySelectorAll<HTMLInputElement>('input[type="radio"]'),
      ).find(radio => radio.value === 'FORFEIT');
      expect(forfeit?.disabled).toBe(true);

      typeInto(inputLabelled('Meta total de monedas'), '900');
      clickButton('Guardar cambios');

      expect(emitted).toBeNull();
      expect(root().textContent).toContain(
        'El monto objetivo solo puede reducirse en una meta con aportes.',
      );
    });

    it('shows nested backend errors on their own field, never on the goal title', () => {
      component.benefitType.set('EXTERNAL');
      fixture.componentRef.setInput('serverFieldErrors', {
        'external_benefit.title': 'El beneficio necesita un título',
      });
      fixture.detectChanges();

      const external = inputLabelled('Descripción del beneficio externo');
      expect(external.getAttribute('aria-invalid')).toBe('true');
      expect(descriptionOf(external)).toContain('El beneficio necesita un título');
      expect(inputLabelled('Título de la meta').getAttribute('aria-invalid')).toBeNull();
    });

    function sourceGroup(): Element | undefined {
      return Array.from(root().querySelectorAll('.control-group[role="group"]')).find(
        group => group.getAttribute('aria-label') === 'Origen del ítem de recompensa',
      );
    }

    it('focuses the reward source when no eligible offer exists and none was chosen', () => {
      fixture.componentRef.setInput('rewardPicker', pickerWith([]));
      fixture.detectChanges();
      typeInto(inputLabelled('Título de la meta'), 'Meta con ítem');
      typeInto(inputLabelled('Meta total de monedas'), '500');
      component.closesAt.set('2026-11-20T12:00');
      fixture.detectChanges();

      clickButton('Publicar meta');

      const firstSource = sourceGroup()?.querySelector('input[type="radio"]');
      expect(document.activeElement).toBe(firstSource);
      expect(descriptionOf(sourceGroup()!)).toContain(
        'Tenés que configurar un ítem de recompensa.',
      );
    });

    it('links the locked help to the reward source group of a contributed ITEM goal', () => {
      editContributed({
        benefitType: 'ITEM',
        externalBenefit: undefined,
        rewardItem: { sourceOfferId: 1 },
      });

      expect(descriptionOf(sourceGroup()!)).toContain(
        'Parámetro bloqueado porque la meta ya tiene aportes.',
      );
    });

    it('shows the backend reward specification error on the reward source group', () => {
      fixture.componentRef.setInput('serverFieldErrors', {
        rewardItem: 'La recompensa está incompleta',
      });
      fixture.detectChanges();

      expect(descriptionOf(sourceGroup()!)).toContain('La recompensa está incompleta');
      expect(sourceGroup()?.hasAttribute('data-invalid')).toBe(true);
    });

    it('sends an explicit empty description for a template without one (GoalRewardItemDto)', () => {
      let emitted: GoalCreateRequest | null = null;
      component.publishGoal.subscribe(request => (emitted = request));
      component.title.set('Meta con escudo');
      component.targetAmountStr.set('500');
      component.rewardItemSource.set('template');
      component.selectedTemplateId.set('tpl-shield');
      component.rewardCustomName.set('Escudo del curso');
      component.rewardChargesStr.set('2');
      component.closesAt.set('2026-11-20T12:00');

      component.submitCreate(true);

      expect(emitted).not.toBeNull();
      expect(emitted!.rewardItem).toMatchObject({
        templateId: 'tpl-shield',
        customName: 'Escudo del curso',
        customDescription: '',
      });
    });

    it('renders a backend policy error inside the linked policy group', () => {
      fixture.componentRef.setInput('serverFieldErrors', { on_failure: 'Política no permitida' });
      fixture.detectChanges();

      const policy = Array.from(root().querySelectorAll('.control-group[role="group"]')).find(
        group => group.getAttribute('aria-label') === 'Política si no se alcanza la meta',
      );
      expect(descriptionOf(policy!)).toContain('Política no permitida');
    });
  });

  describe('reward policy round trip (R1-6)', () => {
    const templateGoal: GoalProfessorView = {
      goalId: 50,
      title: 'Meta con escudo',
      status: 'DRAFT',
      benefitType: 'ITEM',
      rewardItem: {
        templateId: 'tpl-shield',
        itemType: 'SHIELD',
        customName: 'Escudo Pro',
        customDescription: 'Protege en teóricos',
        configuration: {
          charges: 3,
          applicableChallenges: 'THEORETICAL_ONLY',
          consumptionRule: 'CONSUME_ON_PASS_ONLY',
          usableInExams: false,
        },
      },
      contributionMode: 'FREE',
      onFailure: 'REFUND',
      targetAmount: 300,
      confirmedAmount: 0,
      committedAmount: 0,
      progressPercent: 0,
      contributorsCount: 0,
      closesAt: '2026-12-01T23:59:00',
      remainingSeconds: 3600,
      hasContributions: false,
    };

    function emittedPatch(): Record<string, unknown> | null {
      let emitted: Record<string, unknown> | null = null;
      component.saveChanges.subscribe(patch => (emitted = patch as Record<string, unknown>));
      component.submitUpdate();
      return emitted;
    }

    it('omits an unchanged reward from a title-only PATCH', () => {
      fixture.componentRef.setInput('initialGoal', templateGoal);
      fixture.detectChanges();

      component.title.set('Meta con escudo renombrada');
      const patch = emittedPatch();

      expect(patch?.['title']).toBe('Meta con escudo renombrada');
      expect(patch?.['rewardItem']).toBeUndefined();
    });

    it('keeps the non-default applicability and consumption when the mechanics change', () => {
      fixture.componentRef.setInput('initialGoal', templateGoal);
      fixture.detectChanges();

      component.rewardChargesStr.set('4');
      const reward = emittedPatch()?.['rewardItem'] as { configuration: Record<string, unknown> };

      expect(reward.configuration['charges']).toBe(4);
      expect(reward.configuration['applicableChallenges']).toBe('THEORETICAL_ONLY');
      expect(reward.configuration['consumptionRule']).toBe('CONSUME_ON_PASS_ONLY');
      expect(reward.configuration['usableInExams']).toBe(false);
    });
  });

  it('serializes offer-based reward item as sourceOfferId alone (Finding 2)', () => {
    component.benefitType.set('ITEM');
    component.rewardItemSource.set('offer');
    component.selectedOfferIdStr.set('1');

    const payload = component.currentCreatePayload();
    expect(payload.rewardItem).toEqual({
      sourceOfferId: 1,
    });
  });

  it('resets and omits mutually exclusive fields when toggling contribution modes (Finding 4)', () => {
    component.contributionMode.set('FREE');
    component.minContributionStr.set('25');
    component.maxPerStudentStr.set('100');

    let payload = component.currentCreatePayload();
    expect(payload.contributionMode).toBe('FREE');
    expect(payload.minContribution).toBe(25);
    expect(payload.maxPerStudent).toBe(100);
    expect(payload.fixedAmount).toBeUndefined();

    // Switch to FIXED
    component.onContributionModeChange('FIXED');
    component.fixedAmountStr.set('50');

    payload = component.currentCreatePayload();
    expect(payload.contributionMode).toBe('FIXED');
    expect(payload.fixedAmount).toBe(50);
    expect(payload.minContribution).toBeUndefined();
    expect(payload.maxPerStudent).toBeUndefined();
  });

  it('populates reward template configuration on edit initialization (Finding 6)', () => {
    const goal: GoalProfessorView = {
      goalId: 20,
      title: 'Meta con plantilla',
      status: 'DRAFT',
      benefitType: 'ITEM',
      rewardItem: {
        templateId: 'tpl-shield',
        itemType: 'SHIELD',
        customName: 'Escudo Pro',
        configuration: {
          charges: 3,
        },
      },
      contributionMode: 'FREE',
      targetAmount: 300,
      confirmedAmount: 0,
      committedAmount: 0,
      progressPercent: 0,
      contributorsCount: 0,
      closesAt: '2026-12-01T23:59:59',
      remainingSeconds: 3600,
      onFailure: 'REFUND',
      hasContributions: false,
    };

    fixture.componentRef.setInput('initialGoal', goal);
    fixture.detectChanges();

    expect(component.rewardItemSource()).toBe('template');
    expect(component.selectedTemplateId()).toBe('tpl-shield');
    expect(component.rewardCustomName()).toBe('Escudo Pro');
    expect(component.rewardChargesStr()).toBe('3');
  });

  it('builds effective patch and prevents invalid restricted updates (Finding 1 & 3)', () => {
    const goal: GoalProfessorView = {
      goalId: 30,
      title: 'Meta con contribuciones',
      status: 'OPEN',
      benefitType: 'ITEM',
      rewardItem: { sourceOfferId: 1 },
      contributionMode: 'FREE',
      targetAmount: 500,
      confirmedAmount: 200,
      committedAmount: 200,
      progressPercent: 40,
      contributorsCount: 2,
      closesAt: '2026-12-01T23:59:59',
      remainingSeconds: 3600,
      onFailure: 'REFUND',
      hasContributions: true,
    };

    fixture.componentRef.setInput('initialGoal', goal);
    fixture.detectChanges();

    let emittedPatch: unknown = null;
    component.saveChanges.subscribe(val => (emittedPatch = val));

    // Attempting to increase targetAmount with contributions
    component.targetAmountStr.set('800');
    component.submitUpdate();
    expect(emittedPatch).toBeNull(); // Should fail validation

    // Valid downward reduction
    component.targetAmountStr.set('400');
    component.submitUpdate();
    expect(emittedPatch).not.toBeNull();
    const patch = emittedPatch as Record<string, unknown>;
    expect(patch['targetAmount']).toBe(400);
    expect(patch['benefitType']).toBeUndefined(); // Immutable field omitted
    expect(patch['rewardItem']).toBeUndefined(); // Immutable field omitted
  });

  describe('offer publication state in the reward select (Issue-11167)', () => {
    const shield = (
      id: number,
      name: string,
      extra: Partial<CourseCatalogManageOffer> = {},
    ): CourseCatalogManageOffer => ({
      id,
      courseId: 'C1',
      templateId: 'tpl-shield',
      itemType: 'SHIELD',
      customName: name,
      coinPrice: 10,
      unitsSold: 0,
      icon: { shape: 1, variant: 'default' },
      active: true,
      configuration: {
        itemType: 'SHIELD',
        charges: 1,
        applicableChallenges: 'ALL',
        usableInExams: true,
      },
      ...extra,
    });

    const offers = [
      shield(10, 'Pausada', { active: false }),
      shield(11, 'Vencida', { publicationExpiresAt: '2026-10-01T10:00:00Z' }),
      shield(12, 'Vigente A'),
      shield(13, 'Ambas', { active: false, publicationExpiresAt: '2026-10-01T10:00:00Z' }),
      shield(14, 'Futura', { publicationExpiresAt: '2026-12-01T10:00:00Z' }),
    ];

    const draftGoal = (sourceOfferId: number): GoalProfessorView => ({
      goalId: 70,
      title: 'Borrador',
      status: 'DRAFT',
      benefitType: 'ITEM',
      rewardItem: { sourceOfferId, itemType: 'SHIELD', customName: 'Copia guardada' },
      contributionMode: 'FREE',
      onFailure: 'REFUND',
      targetAmount: 300,
      confirmedAmount: 0,
      committedAmount: 0,
      progressPercent: 0,
      contributorsCount: 0,
      closesAt: '2026-12-01T23:59:00',
      remainingSeconds: 3600,
      hasContributions: false,
    });

    let picker: FakeOfferPicker;

    beforeEach(() => {
      picker = pickerWith(offers);
      fixture.componentRef.setInput('rewardPicker', picker);
      fixture.detectChanges();
    });

    it('labels paused and expired offers, in the order the server sent them', () => {
      const labels = component.offerSelectOptions().map(o => o.label);
      expect(labels).toEqual([
        'Pausada (10 monedas) (pausada)',
        'Vencida (10 monedas) (vencida)',
        'Vigente A (10 monedas)',
        'Ambas (10 monedas) (vencida)',
        'Futura (10 monedas)',
      ]);
    });

    it('explains that a paused or expired selection is still copied', () => {
      component.selectedOfferIdStr.set('12');
      expect(component.offerStatusNotice()).toBe('');
      component.selectedOfferIdStr.set('10');
      expect(component.offerStatusNotice()).toContain('pausada');
      expect(component.offerStatusNotice()).toContain('copiará');
      component.selectedOfferIdStr.set('13');
      expect(component.offerStatusNotice()).toContain('vencida');
    });

    it('shows the offer status as a danger notice under the select, not as its hint', () => {
      component.selectedOfferIdStr.set('10');
      fixture.detectChanges();
      const callout = (fixture.nativeElement as HTMLElement).querySelector(
        'generic-callout[tone="danger"]',
      );
      expect(callout?.textContent).toContain('pausada');
      expect(component.offerSelectHint()).toBe('');

      component.selectedOfferIdStr.set('12');
      fixture.detectChanges();
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('generic-callout[tone="danger"]'),
      ).toBeNull();
    });

    it('keeps a draft goal offer that became paused selected and labelled', () => {
      fixture.componentRef.setInput('initialGoal', draftGoal(10));
      fixture.detectChanges();
      expect(component.selectedOfferIdStr()).toBe('10');
      expect(component.offerSelectOptions().find(o => o.value === '10')?.label).toContain(
        '(pausada)',
      );
      expect(component.offerStatusNotice()).toContain('pausada');
    });

    it('labels the stored reward read by id when it is not in the answered page', () => {
      picker.offers.set([]);
      picker.total.set(0);
      fixture.componentRef.setInput('storedOffer', offers[0]);
      fixture.componentRef.setInput('initialGoal', draftGoal(10));
      fixture.detectChanges();

      expect(component.offerSelectOptions().map(o => o.label)).toEqual([
        'Pausada (10 monedas) (pausada)',
      ]);
      expect(component.offerStatusNotice()).toContain('pausada');
      expect(component.rewardPreview()?.name).toBe('Pausada');
    });

    it('falls back to the stored copy name when the offer left the catalog', () => {
      fixture.componentRef.setInput('storedOfferMissing', true);
      fixture.componentRef.setInput('initialGoal', draftGoal(99));
      fixture.detectChanges();
      expect(component.selectedOfferIdStr()).toBe('99');
      const missing = component.offerSelectOptions().find(o => o.value === '99');
      expect(missing?.label).toBe('Copia guardada (ya no está en la vitrina)');
      expect(component.offerStatusNotice()).toContain('ya no está en la vitrina');
    });

    it('renders the stored offer instead of the empty warning when the catalog is empty', () => {
      fixture.componentRef.setInput('rewardPicker', pickerWith([]));
      fixture.componentRef.setInput('storedOfferMissing', true);
      fixture.componentRef.setInput('initialGoal', draftGoal(99));
      fixture.detectChanges();
      const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
      expect(text).not.toContain('No hay ofertas de escudos');
      expect(text).toContain('Copia guardada');
    });

    it('keeps the stored offer pickable after choosing another one', () => {
      fixture.componentRef.setInput('storedOfferMissing', true);
      fixture.componentRef.setInput('initialGoal', draftGoal(99));
      fixture.detectChanges();
      component.selectedOfferIdStr.set('12');
      expect(component.offerSelectOptions().some(o => o.value === '99')).toBe(true);
      expect(component.offerStatusNotice()).toBe('');
    });

    it('relabels an offer whose deadline passes while the form is open', () => {
      expect(component.offerSelectOptions().find(o => o.value === '14')?.label).not.toContain(
        'vencida',
      );
      vi.setSystemTime(new Date('2026-12-02T12:00:00Z'));
      component.now.set(new Date());
      expect(component.offerSelectOptions().find(o => o.value === '14')?.label).toContain(
        '(vencida)',
      );
    });
  });

  describe('reward offers searched on the server (tpi-market#353)', () => {
    let picker: FakeOfferPicker;
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const shield = (id: number): CourseCatalogManageOffer => ({
      ...mockOffers[0],
      id,
      customName: `Escudo ${id}`,
    });

    const show = (offers: CourseCatalogManageOffer[], total = offers.length): void => {
      picker = pickerWith(offers, total);
      fixture.componentRef.setInput('rewardPicker', picker);
      fixture.detectChanges();
    };

    it('hands the search to the server', () => {
      show([shield(1)]);
      expect(host().querySelector('generic-search-field')).not.toBeNull();

      (component as unknown as { onOfferSearch(term: string): void }).onOfferSearch('escudo');

      expect(picker.term()).toBe('escudo');
    });

    it('asks to refine the search when the server found more than it lists', () => {
      show(
        Array.from({ length: 20 }, (_, i) => shield(i + 1)),
        35,
      );

      expect(textOf(fixture)).toContain('Se muestran 20 de 35 ofertas. Refiná la búsqueda');
    });

    it('keeps the selected offer, its label and its preview after a search leaves it out', () => {
      show([shield(1), shield(2)]);
      (component as unknown as { onOfferSelected(value: string): void }).onOfferSelected('2');

      picker.term.set('otro');
      picker.offers.set([rawOf(shield(7))] as never);
      picker.total.set(1);
      fixture.detectChanges();

      expect(component.selectedOfferIdStr()).toBe('2');
      expect(component.offerSelectOptions().map(o => o.value)).toEqual(['2', '7']);
      expect(component.rewardPreview()?.name).toBe('Escudo 2');
    });

    it('says when a search matches nothing, and keeps the select', () => {
      show([shield(1)]);
      picker.term.set('zzz');
      picker.offers.set([]);
      picker.total.set(0);
      fixture.detectChanges();

      expect(textOf(fixture)).toContain('Ninguna oferta coincide con la búsqueda.');
      expect(textOf(fixture)).not.toContain('No hay ofertas de escudos');
      expect(host().querySelector('generic-select')).not.toBeNull();
    });

    it('says the offers are loading until the first answer arrives', () => {
      show([]);
      picker.loading.set(true);
      picker.total.set(undefined);
      fixture.detectChanges();

      expect(textOf(fixture)).toContain('Cargando las ofertas de la vitrina');
      expect(textOf(fixture)).not.toContain('No hay ofertas de escudos');
    });

    it('explains a failure to read the offers and asks again on retry', () => {
      show([]);
      picker.error.set(new Error('boom'));
      picker.total.set(undefined);
      fixture.detectChanges();

      expect(textOf(fixture)).toContain('No pudimos cargar las ofertas de la vitrina');
      const retry = Array.from(host().querySelectorAll<HTMLButtonElement>('button')).find(b =>
        b.textContent?.includes('Reintentar'),
      )!;
      retry.click();

      expect(picker.reloads()).toBe(1);
    });

    it('warns that the course has no reward offer only without a search', () => {
      show([]);

      expect(textOf(fixture)).toContain('No hay ofertas de escudos');
    });
  });

  // tpi-market reads closes_at as UTC without offset; the input holds local time (#11165).
  describe('closing time in UTC', () => {
    const UTC_NO_OFFSET = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/;

    const editableGoal: GoalProfessorView = {
      goalId: 30,
      title: 'Meta editable',
      status: 'OPEN',
      benefitType: 'EXTERNAL',
      externalBenefit: { title: 'Puntos extra' },
      contributionMode: 'FREE',
      onFailure: 'REFUND',
      targetAmount: 500,
      confirmedAmount: 0,
      committedAmount: 0,
      progressPercent: 0,
      contributorsCount: 0,
      closesAt: '2026-11-20T23:00:30.123456',
      remainingSeconds: 3600,
      hasContributions: false,
    };

    function fillExternalGoal(): void {
      component.title.set('Meta grupal');
      component.targetAmountStr.set('500');
      component.benefitType.set('EXTERNAL');
      component.externalBenefitTitle.set('Puntos extra');
      component.contributionMode.set('FREE');
    }

    function localInput(date: Date): string {
      const pad = (value: number): string => String(value).padStart(2, '0');
      return (
        `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}` +
        `T${pad(date.getHours())}:${pad(date.getMinutes())}`
      );
    }

    function editGoal(goal: GoalProfessorView): () => Record<string, unknown> | null {
      fixture.componentRef.setInput('initialGoal', goal);
      fixture.detectChanges();
      let emitted: Record<string, unknown> | null = null;
      component.saveChanges.subscribe(patch => (emitted = patch as Record<string, unknown>));
      return () => emitted;
    }

    it('publishes the local time picked in the input as the same instant in UTC', () => {
      let emitted: GoalCreateRequest | null = null;
      component.publishGoal.subscribe(request => (emitted = request));
      fillExternalGoal();
      component.closesAt.set('2026-11-20T20:00');

      component.submitCreate(true);

      const sent = (emitted as GoalCreateRequest | null)?.closesAt;
      expect(sent).toMatch(UTC_NO_OFFSET);
      expect(Date.parse(`${sent}Z`)).toBe(new Date(2026, 10, 20, 20, 0).getTime());
    });

    it('saves a draft with the closing time in UTC too', () => {
      let emitted: GoalCreateRequest | null = null;
      component.saveDraft.subscribe(request => (emitted = request));
      fillExternalGoal();
      component.closesAt.set('2026-11-20T20:00');

      component.submitCreate(false);

      const sent = (emitted as GoalCreateRequest | null)?.closesAt;
      expect(Date.parse(`${sent}Z`)).toBe(new Date(2026, 10, 20, 20, 0).getTime());
    });

    it('accepts a closing time a few minutes ahead', () => {
      fillExternalGoal();
      component.closesAt.set(localInput(new Date(Date.now() + 5 * 60_000)));

      component.submitCreate(true);

      expect(component.fieldError('closesAt')).toBe('');
    });

    it('shows the closing time of a goal in local time when editing', () => {
      editGoal({ ...editableGoal, closesAt: '2026-11-20T23:00:00' });

      expect(component.closesAt()).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/);
      expect(new Date(component.closesAt()).getTime()).toBe(Date.UTC(2026, 10, 20, 23, 0));
    });

    it('sends the original closing time untouched when the field did not change', () => {
      const emitted = editGoal(editableGoal);

      component.title.set('Meta con nuevo título');
      component.submitUpdate();

      expect(emitted()?.['closesAt']).toBe('2026-11-20T23:00:30.123456');
    });

    it('sends a changed closing time in UTC', () => {
      const emitted = editGoal(editableGoal);

      component.closesAt.set('2026-11-21T18:00');
      component.submitUpdate();

      const sent = emitted()?.['closesAt'] as string | undefined;
      expect(sent).toMatch(UTC_NO_OFFSET);
      expect(Date.parse(`${sent}Z`)).toBe(new Date(2026, 10, 21, 18, 0).getTime());
    });

    it('does not send the closing time of a goal with contributions', () => {
      const emitted = editGoal({
        ...editableGoal,
        confirmedAmount: 100,
        committedAmount: 100,
        contributorsCount: 1,
        hasContributions: true,
      });

      component.title.set('Meta con nuevo título');
      component.submitUpdate();

      expect(emitted()).not.toBeNull();
      expect(emitted()).not.toHaveProperty('closesAt');
    });

    it('limits the date picker to 2 months after publication, counted in UTC', () => {
      editGoal({ ...editableGoal, publishedAt: '2026-10-19T02:00:00' });

      expect(new Date(component.maxClosesAtValue()).getTime()).toBe(Date.UTC(2026, 11, 19, 2, 0));
    });
  });
  describe('step navigation', () => {
    it('exposes only the current pane and focuses the first invalid field before advancing', () => {
      component.goToStep(1);
      fixture.detectChanges();
      expect(component.step()).toBe(0);
      const root = fixture.nativeElement as HTMLElement;
      const title = root.querySelector<HTMLInputElement>('.form-section:not([hidden]) input');
      expect(title?.getAttribute('aria-invalid')).toBe('true');
      expect(document.activeElement).toBe(title);
      expect(root.querySelectorAll('.form-section:not([hidden])')).toHaveLength(1);
    });

    it('cannot skip an invalid reward step and keeps entered data when moving back', () => {
      component.title.set('Team reward');
      component.targetAmountStr.set('500');
      component.goToStep(1);
      fixture.detectChanges();
      expect(component.step()).toBe(1);
      component.goToStep(3);
      fixture.detectChanges();
      expect(component.step()).toBe(1);
      component.selectedOfferIdStr.set('1');
      component.goToStep(3);
      fixture.detectChanges();
      expect(component.step()).toBe(3);
      expect(
        (fixture.nativeElement as HTMLElement)
          .querySelector('.review-actions')
          ?.hasAttribute('hidden'),
      ).toBe(false);
      component.goToStep(0);
      expect(component.title()).toBe('Team reward');
      expect(component.selectedOfferIdStr()).toBe('1');
    });

    it('locks navigation while submitting and opens the step of a rejected server field', () => {
      fixture.componentRef.setInput('submitting', true);
      fixture.detectChanges();
      component.goToStep(1);
      expect(component.step()).toBe(0);
      fixture.componentRef.setInput('submitting', false);
      fixture.componentRef.setInput('serverFieldErrors', {
        closes_at: 'Choose a later closing time',
      });
      fixture.detectChanges();
      expect(component.step()).toBe(2);
    });
    it('opens the benefit step, where the reward is named, when the server rejects its name', () => {
      component.rewardItemSource.set('template');
      component.selectedTemplateId.set('tpl-shield');
      fixture.componentRef.setInput('serverFieldErrors', {
        'reward_item.custom_name': 'Choose a shorter name',
      });
      fixture.detectChanges();
      expect(component.step()).toBe(1);
    });
  });

  describe('external benefit icon', () => {
    const picker = (): ItemIconPickerComponent | undefined =>
      fixture.debugElement.query(By.directive(ItemIconPickerComponent))?.componentInstance as
        ItemIconPickerComponent | undefined;

    function fillExternalGoal(): void {
      component.title.set('Meta con ícono');
      component.targetAmountStr.set('500');
      component.benefitType.set('EXTERNAL');
      component.externalBenefitTitle.set('Beneficio');
      component.contributionMode.set('FREE');
      component.maxPerStudentStr.set('10');
      component.closesAt.set('2026-10-25T23:59');
      fixture.detectChanges();
    }

    function storedGoal(overrides: Partial<GoalProfessorView>): GoalProfessorView {
      return {
        goalId: 20,
        title: 'Meta editable',
        status: 'DRAFT',
        benefitType: 'EXTERNAL',
        externalBenefit: { title: 'Puntos extra', icon: 'chest-coins' },
        contributionMode: 'FIXED',
        fixedAmount: 50,
        onFailure: 'REFUND',
        targetAmount: 500,
        confirmedAmount: 0,
        committedAmount: 0,
        progressPercent: 0,
        contributorsCount: 0,
        closesAt: '2026-12-01T23:59:59',
        remainingSeconds: 3600,
        hasContributions: false,
        ...overrides,
      };
    }

    it('offers the icon picker only for an external benefit', () => {
      expect(picker()).toBeUndefined();

      component.benefitType.set('EXTERNAL');
      fixture.detectChanges();

      expect(picker()).toBeDefined();
      expect(picker()?.shapeKinds()).toEqual(EXTERNAL_ICON_KINDS);
      expect(picker()?.showColors()).toBe(false);
    });

    it('names every icon of the picker, hyphenated kinds included', () => {
      component.benefitType.set('EXTERNAL');
      fixture.detectChanges();
      const i18n = TestBed.inject(I18nPort);
      const keys = picker()?.shapeNameKeys() ?? [];

      expect(keys).toHaveLength(EXTERNAL_ICON_KINDS.length);
      expect(keys[EXTERNAL_ICON_KINDS.indexOf('xp-boost')]).toBe(
        'marketplace.goals.manage.form.externalIcon.shapes.xpBoost',
      );
      for (const key of keys) {
        expect(i18n.t(key)).not.toBe(key);
      }
    });

    it('shows the trophy while nothing is picked and sends no icon', () => {
      const drafts: GoalCreateRequest[] = [];
      component.saveDraft.subscribe(req => drafts.push(req));
      fillExternalGoal();

      expect(picker()?.shape()).toBe(EXTERNAL_ICON_KINDS.indexOf('trophy') + 1);

      component.submitCreate(false);

      expect(drafts[0].externalBenefit).toEqual({ title: 'Beneficio', description: undefined });
    });

    it('sends the picked icon', () => {
      const drafts: GoalCreateRequest[] = [];
      component.saveDraft.subscribe(req => drafts.push(req));
      fillExternalGoal();

      picker()?.shapeSelect.emit(EXTERNAL_ICON_KINDS.indexOf('fire') + 1);
      fixture.detectChanges();
      expect(picker()?.shape()).toBe(EXTERNAL_ICON_KINDS.indexOf('fire') + 1);

      component.submitCreate(false);

      expect(drafts[0].externalBenefit?.icon).toBe('fire');
    });

    it('loads the stored icon when editing', () => {
      fixture.componentRef.setInput('initialGoal', storedGoal({}));
      fixture.detectChanges();

      expect(component.externalIcon()).toBe('chest-coins');
      expect(picker()?.shape()).toBe(EXTERNAL_ICON_KINDS.indexOf('chest-coins') + 1);
    });

    it('hides the picker once the goal has contributions, like the rest of the benefit', () => {
      fixture.componentRef.setInput(
        'initialGoal',
        storedGoal({ status: 'OPEN', contributorsCount: 2, hasContributions: true }),
      );
      fixture.detectChanges();

      expect(picker()).toBeUndefined();
    });
  });
});
