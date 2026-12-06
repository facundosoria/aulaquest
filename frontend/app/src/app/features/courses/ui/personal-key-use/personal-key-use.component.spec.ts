import { ComponentFixture, TestBed } from '@angular/core/testing';

import { type GenericSelectOption } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  PersonalKeyActivation,
  PersonalKeyActivationOptions,
  PersonalKeyStudentCap,
  PersonalKeyTerms,
  PersonalKeyUse,
} from '../../../admin/slices/10-llm-models/data-access/function-models.models';
import { PersonalKeyRow } from '../../data-access/personal-key-row.models';
import { PersonalKeyUseComponent } from './personal-key-use.component';

const OPTIONS: GenericSelectOption[] = [{ value: 'k1|llama', label: 'Mi Groq · llama' }];

const TERMS: PersonalKeyTerms = { version: 'v2', text: 'Tus consultas viajan al proveedor.' };

const activation = (patch: Partial<PersonalKeyActivation> = {}): PersonalKeyActivation => ({
  function: 'tutor',
  ownerUserId: 'me',
  mine: true,
  status: 'ACTIVE',
  updatedAt: '2026-10-24T10:00:00Z',
  ...patch,
});

const row = (patch: Partial<PersonalKeyRow> = {}): PersonalKeyRow => ({
  use: 'tutor',
  state: 'platform',
  activation: null,
  summary: 'Usa la IA de la organización.',
  failure: '',
  ...patch,
});

describe('PersonalKeyUseComponent', () => {
  let fixture: ComponentFixture<PersonalKeyUseComponent>;

  function render(inputs: Record<string, unknown>): HTMLElement {
    TestBed.configureTestingModule({
      imports: [PersonalKeyUseComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(PersonalKeyUseComponent);
    for (const [name, value] of Object.entries({ row: row(), ...inputs })) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const buttons = (host: HTMLElement): string[] =>
    Array.from(host.querySelectorAll('generic-button')).map(
      button => button.textContent?.trim() ?? '',
    );

  /** The cards that carry the "En uso" tag, by their title: only the real answer has it. */
  const inUse = (host: HTMLElement): string[] =>
    Array.from(host.querySelectorAll('.opt'))
      .filter(card => card.querySelector('generic-badge'))
      .map(card => card.querySelector('.opt-title')?.textContent?.trim() ?? '');

  const click = (host: HTMLElement, label: string): void =>
    (
      Array.from(host.querySelectorAll('generic-button button')).find(
        button => button.textContent?.trim() === label,
      ) as HTMLButtonElement
    ).click();

  const acceptTerms = (host: HTMLElement): void => {
    host.querySelector<HTMLInputElement>('generic-checkbox input')?.click();
    fixture.detectChanges();
  };

  const applyButton = (host: HTMLElement, label = 'Usar mi key'): HTMLButtonElement =>
    Array.from(host.querySelectorAll('generic-button button')).find(
      button => button.textContent?.trim() === label,
    ) as HTMLButtonElement;

  const type = (host: HTMLElement, label: string, value: string): void => {
    const input = Array.from(host.querySelectorAll('generic-input'))
      .find(field => field.textContent?.includes(label))
      ?.querySelector<HTMLInputElement>('input');
    if (!input) {
      throw new Error(`No input labelled ${label}`);
    }
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };

  it('does not claim the organization is in use when the effective mode requires a key', () => {
    const host = render({
      effectiveMode: 'TEACHER_KEY_ONLY',
      policySummary: 'Requires a teacher key',
    });
    expect(inUse(host)).toEqual([]);
    expect(host.textContent).toContain('Requires a teacher key');
  });

  it('onThePlatform_theTagIsOnThePlatform_andMyKeyOffersToTurnOnOnlyOncePickedAModel', () => {
    const host = render({ options: OPTIONS, hasKeys: true, terms: TERMS });

    expect(inUse(host)).toEqual(['IA de la organización']);
    expect(host.querySelector('generic-select')).not.toBeNull();
    expect(buttons(host)).toEqual(['Usar mi key']);
    expect(host.querySelector('generic-button button')?.hasAttribute('disabled')).toBe(true);

    fixture.componentRef.setInput('picked', 'k1|llama');
    fixture.detectChanges();
    // A picked model is not enough: the terms are still to be accepted.
    expect(host.querySelector('generic-button button')?.hasAttribute('disabled')).toBe(true);
    acceptTerms(host);
    expect(host.querySelector('generic-button button')?.hasAttribute('disabled')).toBe(false);
  });

  it('theTagFollowsWhatTheUseRunsWith_notWhatIsPicked', () => {
    const host = render({ options: OPTIONS, hasKeys: true, picked: 'k1|llama' });

    // A model is picked but nothing was applied yet: the platform still answers.
    expect(inUse(host)).toEqual(['IA de la organización']);

    fixture.componentRef.setInput('row', row({ state: 'mine', summary: 'Usa tu key: Mi Groq' }));
    fixture.componentRef.setInput('current', 'k1|llama');
    fixture.detectChanges();
    expect(inUse(host)).toEqual(['Mi key']);
  });

  it('tellsWhatWasTurnedOnAndOff', () => {
    const host = render({ options: OPTIONS, hasKeys: true, picked: 'k1|llama', terms: TERMS });
    acceptTerms(host);
    const events: string[] = [];
    fixture.componentInstance.activate.subscribe(() => events.push('activate'));
    fixture.componentInstance.deactivate.subscribe(() => events.push('deactivate'));

    click(host, 'Usar mi key');
    fixture.componentRef.setInput('row', row({ state: 'mine', summary: 'Usa tu key: Mi Groq' }));
    fixture.componentRef.setInput('current', 'k1|llama');
    fixture.componentRef.setInput('picked', 'k2|other');
    fixture.detectChanges();

    expect(buttons(host)).toEqual(['Volver a la IA de la organización', 'Cambiar modelo']);
    click(host, 'Volver a la IA de la organización');
    expect(events).toEqual(['activate', 'deactivate']);
  });

  it('whenMyKeyAlreadyRunsWithThePickedModel_thereIsNothingToApply', () => {
    const host = render({
      options: OPTIONS,
      hasKeys: true,
      picked: 'k1|llama',
      current: 'k1|llama',
      row: row({ state: 'mine', summary: 'Usa tu key: Mi Groq' }),
    });

    expect(buttons(host)).toEqual(['Volver a la IA de la organización']);

    fixture.componentRef.setInput('picked', 'k2|other');
    fixture.detectChanges();
    expect(buttons(host)).toEqual(['Volver a la IA de la organización', 'Cambiar modelo']);
  });

  it('showsTheModelThePlatformRuns_orSaysTheAdministrationSetsIt', () => {
    const host = render({ platformModel: 'Groq · llama-3.3-70b-versatile' });
    expect(host.textContent).toContain('Groq · llama-3.3-70b-versatile');

    fixture.componentRef.setInput('platformModel', '');
    fixture.detectChanges();
    expect(host.textContent).toContain('Definido por la administración');
  });

  it('dropsThePlaceholderOnceAModelIsPicked', () => {
    const host = render({ options: OPTIONS, hasKeys: true });
    const select = (): Element | null => host.querySelector('generic-select');

    expect(select()?.textContent).toContain('Elegí un modelo');
    fixture.componentRef.setInput('picked', 'k1|llama');
    fixture.detectChanges();
    expect(select()?.textContent).not.toContain('Elegí un modelo');
  });

  it('withoutKeysSendsToTheKeysBelow_andOffersNoSelector', () => {
    const host = render({ hasKeys: false });

    expect(host.textContent).toContain('Todavía no cargaste una key personal');
    expect(host.textContent).toContain('Cargala en la pestaña Proveedores');
    expect(host.querySelector('generic-select')).toBeNull();
    expect(buttons(host)).toEqual([]);
  });

  it('withKeysButNoChatModelsSaysSo', () => {
    const host = render({ hasKeys: true, options: [] });

    expect(host.textContent).toContain('Tus keys todavía no ofrecen modelos de chat.');
    expect(host.querySelector('generic-select')).toBeNull();
  });

  it('namesTheKeysTheProviderRefused_soTheTeacherKnowsWhyTheirModelsAreMissing', () => {
    const host = render({ hasKeys: true, rejectedKeys: ['Gemini Juli', 'Groq Juli'] });

    const notice = host.querySelector('[data-part="rejected-keys"]');
    expect(notice?.textContent).toContain('El proveedor rechazó Gemini Juli, Groq Juli');
    expect(notice?.textContent).toContain('Proveedores');
  });

  it('saysNothingAboutRefusedKeysWhenEveryKeyAnswers', () => {
    const host = render({ hasKeys: true });

    expect(host.querySelector('[data-part="rejected-keys"]')).toBeNull();
  });

  it('anotherTeachersTutorCanBeTakenBack_andAFailureIsShown', () => {
    const host = render({
      hasKeys: true,
      options: OPTIONS,
      isManager: true,
      row: row({
        state: 'other',
        summary: 'Usa la key personal de otro docente del curso.',
        failure: 'Tu key falló el 21/10/2026 12:00: tus alumnos siguieron con el tutor.',
      }),
    });

    expect(host.textContent).toContain('Tu key falló el');
    expect(host.textContent).toContain('Usa la key personal de otro docente del curso.');
    expect(inUse(host)).toEqual([]);
    expect(buttons(host)).toContain('Volver a la IA de la organización');
  });

  it('listsTheModelsTheCourseRunsWhenTheKeyFails_inOrder', () => {
    const host = render({
      row: row({ state: 'mine' }),
      fallback: ['Groq A · gpt-oss-120b', 'Claude · haiku'],
    });

    expect(host.textContent).toContain('Si tu key falla, se usan las de la administración');
    expect(Array.from(host.querySelectorAll('.chain li')).map(item => item.textContent)).toEqual([
      'Groq A · gpt-oss-120b',
      'Claude · haiku',
    ]);
  });

  it('showsNoChainWhenThereIsNoFallback', () => {
    const host = render({});

    expect(host.querySelector('.chain')).toBeNull();
  });

  it('saysWhyThereAreNoModelsWithTheMessageItIsGiven', () => {
    const host = render({
      hasKeys: true,
      options: [],
      noModelsKey: 'courses.aiSettings.personal.noRecommendedModels',
    });

    expect(host.textContent).toContain('solo sirven los modelos recomendados');
  });

  it('offersToTryASuspendedKey_andOnlyThen', () => {
    const suspended = row({
      state: 'mine',
      activation: {
        function: 'tutor',
        ownerUserId: 'me',
        mine: true,
        status: 'SUSPENDED',
        updatedAt: '2026-10-24T10:00:00Z',
      },
    });
    const host = render({ row: suspended });
    let probed = 0;
    fixture.componentInstance.probe.subscribe(() => probed++);

    expect(inUse(host)).toEqual([]);
    expect(host.querySelector('.state')?.classList.contains('visually-hidden')).toBe(false);
    expect(buttons(host)).toContain('Probar');
    click(host, 'Probar');
    expect(probed).toBe(1);
  });

  it('showsASkeletonInsteadOfSayingThereAreNoModelsWhileTheyAreStillPending', () => {
    const host = render({ hasKeys: true, options: [], modelsPending: true });

    const loading = host.querySelector('.models-loading');
    expect(host.querySelector('generic-skeleton')).not.toBeNull();
    expect(loading?.getAttribute('aria-busy')).toBe('true');
    expect(loading?.getAttribute('role')).toBe('status');
    expect(loading?.getAttribute('aria-label')).toBe('Cargando los modelos de tus keys…');
    expect(host.textContent).not.toContain('Tus keys todavía no ofrecen modelos');
  });

  it('doesNotOfferToTryAKeyThatIsNotSuspended', () => {
    const host = render({ row: row({ state: 'mine' }) });

    expect(buttons(host)).not.toContain('Probar');
  });
  it('goingBackToThePlatformStaysQuietWhileAnotherButtonAsksForAChange', () => {
    const host = render({
      options: OPTIONS,
      hasKeys: true,
      picked: 'k2|other',
      current: 'k1|llama',
      row: row({ state: 'mine', summary: 'Usa tu key: Mi Groq' }),
    });
    const variants = (): (string | undefined)[] =>
      Array.from(host.querySelectorAll('generic-button')).map(
        button => button.getAttribute('ng-reflect-variant') ?? undefined,
      );

    // Cambiar modelo is the call to action: the way back is not a second one.
    expect(buttons(host)).toEqual(['Volver a la IA de la organización', 'Cambiar modelo']);
    expect(fixture.componentInstance.showApply()).toBe(true);
    expect(variants().length).toBe(2);

    fixture.componentRef.setInput('picked', 'k1|llama');
    fixture.componentRef.setInput('current', 'k1|llama');
    fixture.detectChanges();
    expect(fixture.componentInstance.showApply()).toBe(false);
  });

  describe('data terms', () => {
    it('withoutAcceptingTheTerms_theKeyCannotBeTurnedOn', () => {
      const host = render({ options: OPTIONS, hasKeys: true, picked: 'k1|llama', terms: TERMS });
      const sent: PersonalKeyActivationOptions[] = [];
      fixture.componentInstance.activate.subscribe(options => sent.push(options));

      expect(host.textContent).toContain('Tus consultas viajan al proveedor.');
      expect(host.textContent).toContain('Acepto los términos (versión v2)');
      expect(applyButton(host).disabled).toBe(true);
      applyButton(host).click();
      expect(sent).toEqual([]);
    });

    it('acceptingThem_sendsTheVersionInForce', () => {
      const host = render({ options: OPTIONS, hasKeys: true, picked: 'k1|llama', terms: TERMS });
      const sent: PersonalKeyActivationOptions[] = [];
      fixture.componentInstance.activate.subscribe(options => sent.push(options));

      acceptTerms(host);
      applyButton(host).click();

      expect(sent).toEqual([
        { acceptTermsVersion: 'v2', studentCapUsd: null, studentCapPeriod: null },
      ]);
    });

    it('aRefusalOverTheTerms_asksToAcceptAgain', () => {
      const host = render({ options: OPTIONS, hasKeys: true, picked: 'k1|llama', terms: TERMS });
      acceptTerms(host);
      expect(applyButton(host).disabled).toBe(false);

      fixture.componentRef.setInput('errorCode', 'LLM_PERSONAL_KEY_TERMS_REQUIRED');
      fixture.detectChanges();

      expect(host.querySelector('[role="alert"]')?.textContent).toContain(
        'Tenés que aceptar los términos para activar tu key.',
      );
      expect(applyButton(host).disabled).toBe(true);
      acceptTerms(host);
      expect(applyButton(host).disabled).toBe(false);
    });

    it('aNewVersionOfTheTerms_needsANewAcceptance', () => {
      const host = render({ options: OPTIONS, hasKeys: true, picked: 'k1|llama', terms: TERMS });
      acceptTerms(host);

      fixture.componentRef.setInput('terms', { version: 'v3', text: 'Nuevo texto.' });
      fixture.detectChanges();

      expect(applyButton(host).disabled).toBe(true);
    });

    it('anOwnerThatAlreadyAcceptedTheVersionInForce_changesTheModelWithoutAcceptingAgain', () => {
      const host = render({
        options: OPTIONS,
        hasKeys: true,
        picked: 'k2|other',
        current: 'k1|llama',
        terms: TERMS,
        row: row({
          state: 'mine',
          activation: activation({ termsVersion: 'v2', termsAcceptedAt: '2026-10-24T10:00:00Z' }),
        }),
      });
      const sent: PersonalKeyActivationOptions[] = [];
      fixture.componentInstance.activate.subscribe(options => sent.push(options));

      expect(host.textContent).toContain('Aceptaste la versión v2');
      expect(host.querySelector('generic-checkbox')).toBeNull();
      applyButton(host, 'Cambiar modelo').click();
      expect(sent.map(options => options.acceptTermsVersion)).toEqual(['v2']);
    });

    it('withoutTheTerms_nothingCanBeTurnedOn_andTheyCanBeRetried', () => {
      const host = render({
        options: OPTIONS,
        hasKeys: true,
        picked: 'k1|llama',
        termsFailed: true,
      });
      let retried = 0;
      fixture.componentInstance.retryTerms.subscribe(() => retried++);

      expect(host.textContent).toContain('No se pudieron cargar los términos');
      expect(applyButton(host).disabled).toBe(true);
      applyButton(host, 'Reintentar').click();
      expect(retried).toBe(1);
    });
  });

  describe('per-student cap', () => {
    it('anOptionalCapAndPeriodGoWithTheActivation', () => {
      const host = render({ options: OPTIONS, hasKeys: true, picked: 'k1|llama', terms: TERMS });
      const sent: PersonalKeyActivationOptions[] = [];
      fixture.componentInstance.activate.subscribe(options => sent.push(options));

      type(host, 'Tope en USD', '2.5');
      acceptTerms(host);
      fixture.componentInstance.capPeriod.set('WEEK');
      applyButton(host).click();

      expect(sent).toEqual([
        { acceptTermsVersion: 'v2', studentCapUsd: 2.5, studentCapPeriod: 'WEEK' },
      ]);
    });

    it('anInvalidCapBlocksTheActivation', () => {
      const host = render({ options: OPTIONS, hasKeys: true, picked: 'k1|llama', terms: TERMS });
      acceptTerms(host);

      type(host, 'Tope en USD', '-3');

      expect(host.textContent).toContain('Ingresá un monto mayor a cero.');
      expect(applyButton(host).disabled).toBe(true);
    });

    for (const use of ['generator', 'authoring'] as const satisfies readonly PersonalKeyUse[]) {
      it(`${use}_hasNoStudentBehindIt_soItShowsNoCapAndSendsNone`, () => {
        const host = render({
          options: OPTIONS,
          hasKeys: true,
          picked: 'k1|llama',
          terms: TERMS,
          row: row({ use }),
        });
        const sent: PersonalKeyActivationOptions[] = [];
        fixture.componentInstance.activate.subscribe(options => sent.push(options));

        expect(host.textContent).not.toContain('Tope por alumno');
        acceptTerms(host);
        applyButton(host).click();
        expect(sent).toEqual([{ acceptTermsVersion: 'v2' }]);
      });
    }

    it('theOwnerSeesTheCapAndSavesAnotherOne', () => {
      const host = render({
        options: OPTIONS,
        hasKeys: true,
        picked: 'k1|llama',
        current: 'k1|llama',
        terms: TERMS,
        row: row({
          state: 'mine',
          activation: activation({ studentCapUsd: 5, studentCapPeriod: 'MONTH' }),
        }),
      });
      const saved: PersonalKeyStudentCap[] = [];
      fixture.componentInstance.updateCap.subscribe(cap => saved.push(cap));

      expect(host.textContent).toContain('Tope actual: USD 5 por mes');
      expect(applyButton(host, 'Guardar tope').disabled).toBe(true);
      type(host, 'Tope en USD', '8');
      applyButton(host, 'Guardar tope').click();

      expect(saved).toEqual([{ studentCapUsd: 8, studentCapPeriod: 'MONTH' }]);
    });

    it('aReloadOfTheRowsKeepsTheCapBeingTyped_untilTheSavedCapReallyChanges', () => {
      const saved = activation({ studentCapUsd: 5, studentCapPeriod: 'MONTH' });
      const host = render({
        options: OPTIONS,
        hasKeys: true,
        current: 'k1|llama',
        terms: TERMS,
        row: row({ state: 'mine', activation: saved }),
      });
      const panel = fixture.componentInstance;

      type(host, 'Tope en USD', '8');
      panel.capPeriod.set('WEEK');
      // Another key was turned on: the rows come again, with new objects and the same cap.
      fixture.componentRef.setInput('row', row({ state: 'mine', activation: { ...saved } }));
      fixture.detectChanges();

      expect(panel.capAmount()).toBe('8');
      expect(panel.capPeriod()).toBe('WEEK');

      fixture.componentRef.setInput(
        'row',
        row({
          state: 'mine',
          activation: { ...saved, studentCapUsd: 3, studentCapPeriod: 'COURSE' },
        }),
      );
      fixture.detectChanges();

      expect(panel.capAmount()).toBe('3');
      expect(panel.capPeriod()).toBe('COURSE');
    });

    it('anEmptyAmountRemovesTheCap', () => {
      const host = render({
        options: OPTIONS,
        hasKeys: true,
        current: 'k1|llama',
        terms: TERMS,
        row: row({
          state: 'mine',
          activation: activation({ studentCapUsd: 5, studentCapPeriod: 'COURSE' }),
        }),
      });
      const saved: PersonalKeyStudentCap[] = [];
      fixture.componentInstance.updateCap.subscribe(cap => saved.push(cap));

      type(host, 'Tope en USD', '');
      applyButton(host, 'Guardar tope').click();

      expect(saved).toEqual([{ studentCapUsd: null, studentCapPeriod: null }]);
    });

    it('anotherTeachersActivation_hasNoSaveCapButton', () => {
      const host = render({
        options: OPTIONS,
        hasKeys: true,
        terms: TERMS,
        row: row({
          state: 'other',
          activation: activation({ mine: false, ownerUserId: 'other' }),
        }),
      });

      expect(host.textContent).not.toContain('Tope actual');
      expect(buttons(host)).not.toContain('Guardar tope');
    });
  });

  describe('replacing the key of another teacher', () => {
    const other = row({
      state: 'other',
      activation: activation({ mine: false, ownerUserId: 'x' }),
    });

    it('theRefusalOpensTheConfirmation_andConfirmingSendsTheSameActivationWithReplace', () => {
      const host = render({
        options: OPTIONS,
        hasKeys: true,
        picked: 'k1|llama',
        terms: TERMS,
        row: other,
      });
      const sent: PersonalKeyActivationOptions[] = [];
      fixture.componentInstance.activate.subscribe(options => sent.push(options));
      acceptTerms(host);
      type(host, 'Tope en USD', '4');
      applyButton(host).click();
      expect(host.querySelector('generic-confirm-modal [role="alertdialog"]')).toBeNull();

      fixture.componentRef.setInput('errorCode', 'LLM_PERSONAL_KEY_REPLACE_CONFIRMATION_REQUIRED');
      fixture.detectChanges();
      const dialog = host.querySelector('generic-confirm-modal [role="alertdialog"]');
      expect(dialog?.textContent).toContain('Otro docente ya tiene una key activa');

      Array.from(dialog?.querySelectorAll('button') ?? [])
        .find(button => button.textContent?.trim() === 'Reemplazar')
        ?.click();

      expect(sent).toEqual([
        { acceptTermsVersion: 'v2', studentCapUsd: 4, studentCapPeriod: 'MONTH' },
        { acceptTermsVersion: 'v2', studentCapUsd: 4, studentCapPeriod: 'MONTH', replace: true },
      ]);
    });

    it('cancellingTheConfirmation_sendsNothingMore', () => {
      const host = render({
        options: OPTIONS,
        hasKeys: true,
        picked: 'k1|llama',
        terms: TERMS,
        row: other,
        errorCode: 'LLM_PERSONAL_KEY_REPLACE_CONFIRMATION_REQUIRED',
      });
      const sent: PersonalKeyActivationOptions[] = [];
      fixture.componentInstance.activate.subscribe(options => sent.push(options));

      (
        Array.from(host.querySelectorAll('generic-confirm-modal button')).find(
          button => button.textContent?.trim() === 'Cancelar',
        ) as HTMLButtonElement
      ).click();
      fixture.detectChanges();

      expect(sent).toEqual([]);
      expect(host.querySelector('generic-confirm-modal [role="alertdialog"]')).toBeNull();
    });
  });

  describe('turning the key off', () => {
    it('theOwnerSeesTheButton', () => {
      const host = render({ row: row({ state: 'mine', activation: activation() }) });

      expect(buttons(host)).toContain('Volver a la IA de la organización');
    });

    it('aManagerSeesItOnAnotherTeachersKey', () => {
      const host = render({
        isManager: true,
        row: row({ state: 'other', activation: activation({ mine: false }) }),
      });

      expect(buttons(host)).toContain('Volver a la IA de la organización');
    });

    it('anotherTeacherThatIsNotAManagerDoesNot_andIsToldWhy', () => {
      const host = render({
        row: row({ state: 'other', activation: activation({ mine: false }) }),
      });

      expect(buttons(host)).not.toContain('Volver a la IA de la organización');
      expect(host.textContent).toContain(
        'Solo el docente que la activó o quien gestiona el curso puede desactivarla.',
      );
    });

    it('aManagerCannotTurnOffAnotherTeachersGenerator', () => {
      const host = render({
        isManager: true,
        row: row({ use: 'generator', state: 'other', activation: activation({ mine: false }) }),
      });

      expect(buttons(host)).not.toContain('Volver a la IA de la organización');
    });

    it('underOrganization_theOptionNamesTheOrganizationModel_andTheButtonGoesBackToIt', () => {
      const host = render({
        effectiveMode: 'ORGANIZATION',
        platformModel: 'opencode-fede · big-pickle',
        row: row({ state: 'mine', activation: activation() }),
      });

      expect(host.querySelector('.opt-title')?.textContent?.trim()).toBe('IA de la organización');
      expect(host.textContent).toContain('opencode-fede · big-pickle');
      expect(buttons(host)).toContain('Volver a la IA de la organización');
      expect(host.querySelector('[data-part="stop-hint"]')).toBeNull();
    });

    it('underTeacherKeyOnly_theOwnerTurnsOffTheKey_andIsToldTheFunctionStaysUnavailable', () => {
      const host = render({
        effectiveMode: 'TEACHER_KEY_ONLY',
        platformModel: 'opencode-fede · big-pickle',
        row: row({ state: 'mine', activation: activation(), summary: 'Usa tu key: Mi Groq' }),
      });

      const text = host.textContent ?? '';
      expect(host.querySelector('.opt-title')?.textContent?.trim()).toBe('Sin key del docente');
      expect(text).not.toContain('IA de la organización');
      expect(text).not.toContain('opencode-fede');
      expect(buttons(host)).toContain('Desactivar mi key');
      expect(buttons(host)).not.toContain('Volver a la IA de la organización');
      expect(host.querySelector('[data-part="stop-hint"]')?.textContent).toContain(
        'queda no disponible',
      );
    });

    it('underTeacherKeyOnly_aManagerTurnsOffAnotherTeachersKey_notTheirOwn', () => {
      const host = render({
        effectiveMode: 'TEACHER_KEY_ONLY',
        isManager: true,
        row: row({ state: 'other', activation: activation({ mine: false }) }),
      });

      expect(buttons(host)).toContain('Desactivar la key');
      expect(buttons(host)).not.toContain('Desactivar mi key');
    });

    it('aForbiddenAnswerIsExplainedInTheDrawer', () => {
      const host = render({
        isManager: true,
        row: row({ state: 'other', activation: activation({ mine: false }) }),
        errorCode: 'LLM_PERSONAL_KEY_DEACTIVATION_FORBIDDEN',
      });

      expect(host.querySelector('[role="alert"]')?.textContent).toContain(
        'Solo el docente que la activó o quien gestiona el curso puede desactivarla.',
      );
    });
  });
  describe('embedding use', () => {
    const embeddingRow = row({ use: 'embedding' });
    const base = {
      row: embeddingRow,
      options: OPTIONS,
      hasKeys: true,
      terms: TERMS,
      picked: 'k1|llama',
    };

    it('showsTheReindexEstimateBeforeTheKeyCanBeTurnedOn', () => {
      const host = render({
        ...base,
        estimate: { chunksToReindex: 1200, currentModel: 'onnx-local:bge-small' },
      });

      const estimate = host.querySelector('[data-part="estimate"]')?.textContent ?? '';
      expect(estimate).toContain('Se reindexarán 1.200 fragmentos');
      expect(estimate).toContain('onnx-local:bge-small');
      expect(estimate).toContain('consume saldo de tu proveedor');
      expect(estimate).toContain('el tutor busca por texto');
      expect(host.textContent).toContain('768 dimensiones');
    });

    it('saysItIsAFirstIndexingWhenTheCourseHasNoIndexModel', () => {
      const host = render({ ...base, estimate: { chunksToReindex: 30, currentModel: null } });

      expect(host.querySelector('[data-part="estimate"]')?.textContent).toContain(
        'Se indexarán 30 fragmentos',
      );
    });

    it('doesNotLetTheKeyBeTurnedOnWithoutTheEstimate', () => {
      const host = render({ ...base, estimate: null, estimateLoading: true });
      acceptTerms(host);

      expect(applyButton(host).disabled).toBe(true);
    });

    it('letsTheKeyBeTurnedOnOnceTheEstimateIsShownAndTheTermsAccepted', () => {
      const host = render({ ...base, estimate: { chunksToReindex: 5, currentModel: null } });
      const sent: PersonalKeyActivationOptions[] = [];
      fixture.componentInstance.activate.subscribe(options => sent.push(options));

      expect(applyButton(host).disabled).toBe(true);
      acceptTerms(host);
      applyButton(host).click();

      expect(sent).toEqual([{ acceptTermsVersion: 'v2' }]);
    });

    it('retriesAnEstimateThatFailedAndBlocksTheKeyMeanwhile', () => {
      const host = render({ ...base, estimate: null, estimateFailed: true });
      let retried = 0;
      fixture.componentInstance.retryEstimate.subscribe(() => retried++);

      expect(host.querySelector('[data-part="estimate"]')).toBeNull();
      expect(host.textContent).toContain('No se pudo calcular el reindexado');
      click(host, 'Reintentar');
      acceptTerms(host);

      expect(retried).toBe(1);
      expect(applyButton(host).disabled).toBe(true);
    });

    it('explainsAModelThatDoesNotGiveTheDimensionsTheIndexNeeds', () => {
      const host = render({
        ...base,
        estimate: { chunksToReindex: 5, currentModel: null },
        dimensionError: { expected: 768, actual: 1536 },
      });

      expect(host.querySelector('[data-part="dimensions"]')?.textContent).toContain(
        'Ese modelo da vectores de 1536 dimensiones y el índice necesita 768',
      );
    });

    it('takesNoPerStudentCap', () => {
      const host = render({ ...base, estimate: { chunksToReindex: 5, currentModel: null } });

      expect(host.querySelector('.cap')).toBeNull();
    });

    it('showsNothingOfTheEmbeddingForTheOtherUses', () => {
      const host = render({
        ...base,
        row: row({ use: 'tutor' }),
        estimate: { chunksToReindex: 5 },
      });

      expect(host.querySelector('.embedding')).toBeNull();
    });
  });
});
