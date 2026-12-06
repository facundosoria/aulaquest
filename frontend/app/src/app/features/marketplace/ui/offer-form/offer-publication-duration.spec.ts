import { ComponentFixture, TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import en from '../../../../../assets/i18n/en.json';
import { provideFakeI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseCatalogManageOffer } from '../../data-access/catalog-manage.models';
import { publicationState } from '../../data-access/offer-publication';
import { togglePayload } from '../../data-access/catalog-manage-update';
import { OfferFormComponent } from './offer-form.component';

const OFFER: CourseCatalogManageOffer = {
  id: 7,
  courseId: 'c-1',
  templateId: 'shield',
  itemType: 'SHIELD',
  customName: 'Shield',
  customDescription: 'Protection',
  coinPrice: 350,
  unitsSold: 0,
  icon: { shape: 1, variant: 'default' },
  active: true,
  publicationDurationMinutes: 90,
  publicationRemainingMinutes: 45,
  configuration: {
    itemType: 'SHIELD',
    charges: 2,
    applicableChallenges: 'ALL',
    usableInExams: true,
  },
};

describe('offer publication duration', () => {
  let fixture: ComponentFixture<OfferFormComponent>;
  let component: OfferFormComponent;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  function load(offer = OFFER): void {
    fixture.componentRef.setInput('mode', 'edit');
    fixture.componentRef.setInput('initialValue', offer);
    fixture.detectChanges();
    component.activeStepId.set('pricing');
    fixture.detectChanges();
  }
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [OfferFormComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
    vi.setSystemTime(new Date('2026-11-30T02:00:00Z'));
    fixture = TestBed.createComponent(OfferFormComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('cohortEndDate', '2099-11-30');
    fixture.componentRef.setInput('cohortName', 'Programming');
    load();
  });
  afterEach(() => {
    fixture.destroy();
    vi.useRealTimers();
  });

  it('renders the cohort context inside the duration input row only on pricing', () => {
    for (const step of ['template', 'general', 'mechanics'] as const) {
      component.activeStepId.set(step);
      fixture.detectChanges();
      expect(host().textContent).not.toContain(component.cohortDeadlineText());
    }
    component.activeStepId.set('pricing');
    fixture.detectChanges();
    expect(host().querySelector('.duration-fields legend')?.textContent).not.toContain(
      component.cohortDeadlineText(),
    );
    expect(
      host().querySelector('.duration-row .duration-context .cohort-context')?.textContent,
    ).toBe(component.cohortDeadlineText());
    expect(host().querySelector('.duration-context .duration-preview')).not.toBeNull();
  });

  it('anchors the preview heading above the shared card row without moving the form', () => {
    const editor = host().querySelector('.offer-editor');
    const form = editor?.querySelector('form');
    const preview = editor?.querySelector('app-offer-preview');
    const heading = preview?.querySelector('.preview-heading');
    const content = preview?.querySelector('.preview-content');
    expect(heading?.querySelector('h2')?.textContent).toContain('Vista previa local del ítem');
    expect(content?.querySelector('h2')).toBeNull();
    expect(content?.querySelector('app-market-item-card')).not.toBeNull();
    expect(heading?.nextElementSibling).toBe(content);
    expect(form && getComputedStyle(form).gridRow).toBe('1');
    expect(preview && getComputedStyle(preview).gridRow).toBe('1');
    expect(heading && getComputedStyle(heading).position).toBe('absolute');
    expect(heading && getComputedStyle(heading).bottom).toBe('calc(100% + var(--space-3))');
    const aside = preview?.querySelector('aside');
    expect(aside && getComputedStyle(aside).position).toBe('relative');
  });

  it('keeps one supported restart group with the key facts in option labels', () => {
    component.customName.set('Changed');
    fixture.detectChanges();
    expect(host().querySelectorAll('.restart-card generic-radio-group').length).toBe(1);
    expect(
      host().querySelectorAll('generic-radio-group input[name="restartPublication"]').length,
    ).toBe(2);
    expect(component.restartOptions()[0].label).toContain('0 d 0 h 45 min');
    expect(component.restartOptions()[1].label).toContain('vencería');
    expect(component.restartOptions().every(option => !option.description)).toBe(true);
  });

  it('renders protected stock below the preview in the right column and outside pricing', () => {
    load({ ...OFFER, unitsSold: 2 });
    const aside = host().querySelector('app-offer-preview aside');
    const card = aside?.querySelector('app-market-item-card');
    const callout = aside?.querySelector('generic-callout');
    expect(card).toBeTruthy();
    expect(callout?.textContent).toContain('Stock mínimo protegido');
    expect(callout?.textContent).toContain('2');
    expect(callout?.getAttribute('tone')).toBe('info');
    expect(
      card &&
        callout &&
        !!(card.compareDocumentPosition(callout) & Node.DOCUMENT_POSITION_FOLLOWING),
    ).toBe(true);
    expect(host().querySelector('.pricing-pane generic-callout')).toBeNull();
    load({ ...OFFER, unitsSold: 2, active: false });
    expect(aside?.querySelector('generic-callout')?.textContent).toContain(
      'Stock mínimo protegido',
    );
    expect(host().querySelector('.pricing-pane generic-callout')?.textContent).toContain('Pausada');
    load();
    expect(aside?.querySelector('generic-callout')).toBeNull();
  });

  it('renders only the highest priority pricing callout when states overlap', () => {
    load({ ...OFFER, unitsSold: 2 });
    const callouts = (): NodeListOf<Element> =>
      host().querySelectorAll('.pricing-pane generic-callout');
    expect(callouts().length).toBe(0);
    load({ ...OFFER, active: false, unitsSold: 2 });
    expect(callouts().length).toBe(1);
    expect(callouts()[0]?.textContent).toContain('Pausada');
    component.publicationMinutes.set('31');
    fixture.detectChanges();
    expect(callouts().length).toBe(1);
    expect(callouts()[0]?.textContent).toContain('Se descarta el saldo actual');
    component.durationSubmitError.set(true);
    fixture.detectChanges();
    expect(callouts().length).toBe(1);
    expect(callouts()[0]?.textContent).toContain('Revisá la duración');
    fixture.componentRef.setInput('cohortEndDate', '2026-01-01');
    fixture.detectChanges();
    expect(callouts().length).toBe(1);
    expect(callouts()[0]?.textContent).toContain('El curso está por finalizar');
    load({ ...OFFER, unitsSold: 2, publicationExpiredAt: '2026-01-01T00:00:00' });
    expect(callouts().length).toBe(1);
    expect(callouts()[0]?.textContent).toContain('Publicación vencida');
  });

  it('updates the cohort countdown every thirty seconds and blocks a stale duration on submit', () => {
    fixture.componentRef.setInput('cohortEndDate', '2026-11-30');
    component.publicationDays.set('1');
    component.publicationHours.set('0');
    component.publicationMinutes.set('0');
    fixture.detectChanges();
    expect(component.remainingMinutes()).toBe(1500);
    vi.advanceTimersByTime(30000);
    fixture.detectChanges();
    expect(component.remainingMinutes()).toBe(1499);
    vi.setSystemTime(new Date('2026-12-01T02:30:00Z'));
    const requests: unknown[] = [];
    component.formSubmit.subscribe(value => requests.push(value));
    component.activeStepId.set('mechanics');
    component.onNext(new Event('submit'));
    fixture.detectChanges();
    expect(requests).toEqual([]);
    expect(component.publicationDuration()).toBe(1440);
    expect(component.durationSubmitError()).toBe(true);
  });

  it('anchors an opted-in expiry to the current clock without a stale local variable', () => {
    component.toggleExpiry(false);
    expect(component.publicationUntil()).toBe('');
    expect(() => component.toggleExpiry(true)).not.toThrow();
    const selected = component.publicationUntil();
    expect(selected).not.toBe('');
    vi.advanceTimersByTime(90000);
    fixture.detectChanges();
    expect(component.publicationUntil()).toBe(selected);
  });

  it('keeps the picked closing minute stable while the live clock advances', () => {
    vi.setSystemTime(new Date('2026-11-30T02:00:20Z'));
    const target = '2026-11-30T02:30';
    component.onUntilChange(target);
    const picked = component.publicationUntil();
    expect(picked).toBe(target);
    const duration = component.publicationDuration();
    vi.advanceTimersByTime(90000);
    fixture.detectChanges();
    expect(component.publicationUntil()).toBe(picked);
    expect(component.publicationDuration()).toBe(duration);
  });

  it('prefills the picker and always sends duration in edit saves', () => {
    expect(component.publicationDuration()).toBe(90);
    expect(component.publicationUntil()).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/);
    expect(component.buildUpdateRequest().publicationDurationMinutes).toBe(90);
    expect(component.buildUpdateRequest().restartPublication).toBeUndefined();
  });
  it('saves a name-only edit keeping a balance when its configured duration exceeds the cohort', () => {
    fixture.componentRef.setInput('cohortEndDate', '2026-12-01');
    load({ ...OFFER, publicationDurationMinutes: 7200, publicationRemainingMinutes: 1440 });
    component.customName.set('Changed');
    fixture.detectChanges();
    expect(component.publicationDurationRawError()).toBe('');
    const requests: unknown[] = [];
    component.formSubmit.subscribe(value => requests.push(value));
    component.activeStepId.set('mechanics');
    component.onNext(new Event('submit'));
    expect(requests).toEqual([
      {
        customName: 'Changed',
        customDescription: 'Protection',
        coinPrice: 350,
        publicationDurationMinutes: 7200,
        active: true,
        iconShape: 1,
        iconVariant: 'default',
      },
    ]);
    expect(component.buildUpdateRequest().restartPublication).toBeUndefined();
  });
  it('requires an over-cohort configured duration to fit only when restarting or changing it', () => {
    fixture.componentRef.setInput('cohortEndDate', '2026-12-01');
    load({ ...OFFER, publicationDurationMinutes: 7200, publicationRemainingMinutes: 1440 });
    component.customName.set('Changed');
    fixture.detectChanges();
    const radios = host().querySelectorAll<HTMLInputElement>('generic-radio-group input');
    radios[1].click();
    fixture.detectChanges();
    expect(component.publicationDurationRawError()).not.toBe('');
    const requests: unknown[] = [];
    component.formSubmit.subscribe(value => requests.push(value));
    component.activeStepId.set('mechanics');
    component.onNext(new Event('submit'));
    expect(requests).toEqual([]);
    fixture.detectChanges();
    host().querySelectorAll<HTMLInputElement>('generic-radio-group input')[0].click();
    fixture.detectChanges();
    expect(component.publicationDurationRawError()).toBe('');
    component.publicationDays.set('4');
    expect(component.publicationDurationRawError()).not.toBe('');
    fixture.componentRef.setInput('mode', 'create');
    component.publicationDays.set('5');
    fixture.detectChanges();
    expect(component.publicationDurationRawError()).not.toBe('');
  });
  it('formats the paused balance in days hours and minutes', () => {
    load({ ...OFFER, active: false, publicationRemainingMinutes: 1690 });
    expect(host().textContent).toContain('Pausada · saldo 1 d 4 h 10 min.');
  });
  it('treats empty fields as zero without rendering duration preview text', () => {
    component.publicationHours.set('');
    component.publicationMinutes.set('');
    component.publicationDays.set('');
    fixture.detectChanges();
    expect(component.buildUpdateRequest().publicationDurationMinutes).toBe(0);
    expect(component.durationPreview()).toContain('hasta el fin del curso');
    expect(host().querySelector('.duration-preview')?.textContent).toContain(
      'hasta el fin del curso',
    );
    expect(host().querySelector('generic-radio-group')).toBeNull();
  });
  it('previews active and inactive durations', () => {
    expect(host().textContent).toContain('Si la publicás ahora');
    component.active.set(false);
    fixture.detectChanges();
    expect(host().textContent).toContain('El plazo empieza a correr solo cuando la actives');
  });
  it('asks inline only for real edits with unchanged own duration and sends restart only for yes', () => {
    expect(host().querySelector('generic-radio-group')).toBeNull();
    component.customName.set('Changed');
    fixture.detectChanges();
    const radios = host().querySelectorAll<HTMLInputElement>('generic-radio-group input');
    expect(radios.length).toBe(2);
    expect(radios[0].checked).toBe(true);
    radios[1].click();
    fixture.detectChanges();
    expect(component.buildUpdateRequest().restartPublication).toBe(true);
    radios[0].click();
    fixture.detectChanges();
    expect(component.buildUpdateRequest().restartPublication).toBeUndefined();
    component.publicationMinutes.set('31');
    fixture.detectChanges();
    expect(host().querySelector('generic-radio-group')).toBeNull();
    expect(host().textContent).toContain('Se descarta el saldo actual');
    expect(component.buildUpdateRequest().restartPublication).toBeUndefined();
  });
  it('never asks a restart question for legacy or cohort-only offers', () => {
    load({
      ...OFFER,
      publicationDurationMinutes: undefined,
      publicationExpiresAt: '2099-11-01T00:00:00',
    });
    component.customName.set('Changed');
    fixture.detectChanges();
    expect(component.publicationUntil()).toBe('');
    expect(host().querySelector('generic-radio-group')).toBeNull();
    expect(component.buildUpdateRequest().publicationDurationMinutes).toBe(0);
  });
  it('shows paused balance and disables expired offers including cohort expiry', () => {
    load({ ...OFFER, active: false });
    expect(host().textContent).toContain('Pausada');
    expect(host().textContent).toContain('45');
    load({ ...OFFER, active: false, publicationExpiredAt: '2026-01-01T00:00:00' });
    expect(component.durationDisabled()).toBe(true);
    expect(host().querySelector('generic-radio-group')).toBeNull();
    expect(
      publicationState({ ...OFFER, active: false, publicationExpiredAt: '2026-01-01T00:00:00' }),
    ).toBe('EXPIRED');
    expect(togglePayload(OFFER, false).publicationDurationMinutes).toBeUndefined();
  });
  it('disables duration under one minute and revalidates on submit', () => {
    fixture.componentRef.setInput('cohortEndDate', '2026-01-01');
    fixture.detectChanges();
    expect(component.durationDisabled()).toBe(true);
    const requests: unknown[] = [];
    component.formSubmit.subscribe(value => requests.push(value));
    component.activeStepId.set('mechanics');
    component.onNext(new Event('submit'));
    fixture.detectChanges();
    expect(requests).toEqual([]);
    expect(component.durationSubmitError()).toBe(true);
  });
  it('blocks submission until the cohort deadline is known even with no own duration', () => {
    fixture.componentRef.setInput('cohortEndDate', null);
    component.publicationDays.set('');
    component.publicationHours.set('');
    component.publicationMinutes.set('');
    const requests: unknown[] = [];
    component.formSubmit.subscribe(value => requests.push(value));
    component.activeStepId.set('mechanics');
    component.onNext(new Event('submit'));
    fixture.detectChanges();
    expect(requests).toEqual([]);
    expect(component.durationSubmitError()).toBe(true);
    expect(component.durationDisabled()).toBe(true);
  });
  it('removes restart and disables inputs when the offer expires while open', () => {
    load({ ...OFFER, publicationExpiresAt: '2026-11-30T02:01:00Z' });
    component.customName.set('Changed');
    fixture.detectChanges();
    expect(host().querySelector('generic-radio-group')).not.toBeNull();
    vi.advanceTimersByTime(60000);
    fixture.detectChanges();
    expect(component.durationDisabled()).toBe(true);
    expect(host().querySelector('generic-radio-group')).toBeNull();
    expect(component.buildUpdateRequest().active).toBeUndefined();
  });
  it('explains that changing a paused duration starts on activation', () => {
    load({ ...OFFER, active: false });
    component.publicationMinutes.set('31');
    fixture.detectChanges();
    expect(host().textContent).toContain('Se descarta el saldo actual');
    expect(host().textContent).toContain('Correrá desde que la actives');
    expect(component.buildUpdateRequest().restartPublication).toBeUndefined();
  });
  describe('cohort end time', () => {
    // A cohort ending on 14/4/27 has its exclusive cutoff at 15/4/27 00:00 in Buenos Aires.
    const COHORT_ONLY: CourseCatalogManageOffer = {
      ...OFFER,
      publicationDurationMinutes: undefined,
      publicationRemainingMinutes: undefined,
      publicationExpiresAt: '2027-04-15T03:00:00',
    };

    it('shows the published-until note at the same time as the cohort deadline', () => {
      fixture.componentRef.setInput('cohortEndDate', '2027-04-14');
      load(COHORT_ONLY);
      const note = host().querySelector('.active-field .note')?.textContent ?? '';
      expect(note).toContain('Publicada hasta el');
      expect(note).toContain('23:59');
      expect(note).not.toContain('00:00');
      expect(component.cohortDeadlineText()).toContain(component.publicationExpiry());
    });
    it('keeps an own deadline before the cohort cutoff in the published-until note', () => {
      fixture.componentRef.setInput('cohortEndDate', '2027-04-14');
      load({ ...COHORT_ONLY, publicationExpiresAt: '2027-03-01T15:00:00' });
      expect(host().querySelector('.active-field .note')?.textContent).toContain('12:00');
    });
    it('tells an offer expired by the cohort end the last minute it was on sale', () => {
      fixture.componentRef.setInput('cohortEndDate', '2026-11-28');
      load({
        ...COHORT_ONLY,
        publicationExpiresAt: undefined,
        publicationExpiredAt: '2026-11-29T03:00:00',
      });
      const callout = host().querySelector('generic-callout')?.textContent ?? '';
      expect(callout).toContain('Publicación vencida');
      expect(callout).toContain('23:59');
      expect(callout).not.toContain('00:00');
    });
    it('previews 23:59 for a duration that reaches the end of the cohort', () => {
      fixture.componentRef.setInput('cohortEndDate', '2026-11-30');
      component.publicationDays.set('1');
      component.publicationHours.set('1');
      component.publicationMinutes.set('0');
      fixture.detectChanges();
      expect(component.publicationDuration()).toBe(component.remainingMinutes());
      expect(component.durationPreview()).toContain('23:59');
      expect(component.durationPreview()).not.toContain('00:00');
    });
    it('keeps the preview of a duration that ends before the cohort', () => {
      fixture.componentRef.setInput('cohortEndDate', '2026-11-30');
      fixture.detectChanges();
      expect(component.durationPreview()).toContain('00:30');
    });
    it('offers to keep a balance that runs until the end of the cohort at 23:59', () => {
      fixture.componentRef.setInput('cohortEndDate', '2027-04-14');
      load({ ...OFFER, publicationExpiresAt: '2027-04-15T03:00:00' });
      const keep = component.restartOptions()[0].label;
      expect(keep).toContain('23:59');
      expect(keep).not.toContain('00:00');
    });
  });
  it('describes the cohort deadline when removing an own duration', () => {
    component.publicationHours.set('');
    component.publicationMinutes.set('');
    expect(component.durationChangeWarning()).toContain('hasta el fin del curso');
    expect(component.durationChangeWarning()).toContain('23:59');
    expect(component.durationChangeWarning()).not.toContain('Corre desde que guardes');
    expect(component.buildUpdateRequest().publicationDurationMinutes).toBe(0);
  });
  it('publishes inactive with duration in the create payload', () => {
    component.active.set(false);
    expect(component.buildPublishRequest()?.active).toBe(false);
    expect(component.buildPublishRequest()?.publicationDurationMinutes).toBe(90);
    expect('publicationTtlMinutes' in component.buildPublishRequest()).toBe(false);
  });
});

describe('offer duration English feedback', () => {
  it('formats the paused balance in English', async () => {
    await TestBed.configureTestingModule({
      imports: [OfferFormComponent],
      providers: [
        provideFakeI18n(
          Object.fromEntries(
            Object.entries(en.marketplace.offerForm.duration).map(([key, value]) => [
              `marketplace.offerForm.duration.${key}`,
              value,
            ]),
          ),
        ),
      ],
    }).compileComponents();
    const fixture = TestBed.createComponent(OfferFormComponent);
    fixture.componentRef.setInput('mode', 'edit');
    fixture.componentRef.setInput('initialValue', {
      ...OFFER,
      active: false,
      publicationDurationMinutes: undefined,
      publicationRemainingMinutes: 1690,
    });
    fixture.componentRef.setInput('cohortEndDate', '2099-11-30');
    fixture.detectChanges();
    fixture.componentInstance.activeStepId.set('pricing');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('Paused · balance 1 d 4 h 10 min.');
    fixture.destroy();
  });
});
