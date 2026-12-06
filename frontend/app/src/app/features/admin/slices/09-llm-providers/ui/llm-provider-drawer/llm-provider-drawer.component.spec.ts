import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { GROQ_CARD, PROTOCOLS } from '../../data-access/llm-provider.fixture';
import { NewProvider, ProviderProtocol } from '../../data-access/llm-provider.models';
import {
  LlmProviderDrawerComponent,
  ProviderChanges,
  ProviderDrawerMode,
} from './llm-provider-drawer.component';

describe('LlmProviderDrawerComponent', () => {
  let fixture: ComponentFixture<LlmProviderDrawerComponent>;
  let drawer: LlmProviderDrawerComponent;

  function render(mode: ProviderDrawerMode, extra: Record<string, unknown> = {}): HTMLElement {
    TestBed.configureTestingModule({
      imports: [LlmProviderDrawerComponent],
      providers: [provideSpanishI18n(), provideSystemSettingsTesting()],
    });
    fixture = TestBed.createComponent(LlmProviderDrawerComponent);
    drawer = fixture.componentInstance;
    fixture.componentRef.setInput('mode', mode);
    fixture.componentRef.setInput('protocols', PROTOCOLS);
    for (const [name, value] of Object.entries(extra)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return document.body;
  }

  afterEach(() => fixture?.destroy());

  it('addStartsByPickingAnInstalledProtocol_andSkipsBuiltInsAlreadyPresent', () => {
    render('add', { present: ['onnx-local'] });

    expect(drawer.title()).toBe('Agregar proveedor');
    expect(drawer.subtitle()).toBe('Paso 1 de 2 · protocolo');
    expect(drawer.protocolOptions().map(option => option.value)).toEqual([
      'anthropic',
      'openai-compatible:groq',
      'openai-compatible:openai',
      'openai-compatible:openrouter',
      'openai-compatible:deepseek',
      'openai-compatible:mistral',
      'openai-compatible:opencode',
      'openai-compatible:custom',
    ]);
    expect(drawer.protocolOptions()[0].description).toContain('URL fija');
  });

  it('pickingAProviderMovesStraightToStep2_withNoFooterInStep1', () => {
    render('add');

    expect(document.querySelector('.foot')?.children.length ?? 0).toBe(0);

    drawer.pickProtocol('anthropic');
    fixture.detectChanges();

    expect(drawer.subtitle()).toBe('Paso 2 de 2 · conexión');
    expect(document.querySelector('.foot')?.textContent).toContain('Atrás');
    expect(document.querySelector('.foot')?.textContent).not.toContain('Continuar');
  });

  it('internalRadioArrowKeydownSelectsWithoutAdvancingUntilEnter', () => {
    render('add');
    const radio = document.querySelector<HTMLElement>('generic-option-cards input[type="radio"]');
    expect(radio).not.toBeNull();
    radio!.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    fixture.detectChanges();
    expect(drawer.pickedProtocol()).toBe('onnx-local');
    expect(drawer.protocolKey()).toBeUndefined();
    expect(document.querySelector('generic-option-cards')).not.toBeNull();
    const selected = document.querySelector<HTMLElement>(
      'generic-option-cards input[type="radio"]:checked',
    );
    expect(selected).not.toBeNull();
    selected!.dispatchEvent(new KeyboardEvent('keyup', { key: 'ArrowDown', bubbles: true }));
    selected!.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }),
    );
    fixture.detectChanges();
    expect(drawer.protocolKey()).toBe('onnx-local');
  });

  it('clickingAnInternalRadioStillAdvancesAfterReturningToStep1', () => {
    render('add');
    const radio = document.querySelector<HTMLInputElement>(
      'generic-option-cards input[type="radio"]',
    );
    expect(radio).not.toBeNull();
    radio!.click();
    fixture.detectChanges();
    expect(drawer.protocolKey()).toBe('anthropic');

    drawer.back();
    fixture.detectChanges();
    const remounted = document.querySelector<HTMLInputElement>(
      'generic-option-cards input[type="radio"]',
    );
    expect(remounted).not.toBeNull();
    remounted!.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    fixture.detectChanges();
    expect(drawer.pickedProtocol()).toBe('onnx-local');
    expect(drawer.protocolKey()).toBeUndefined();
    remounted!.dispatchEvent(new KeyboardEvent('keyup', { key: 'ArrowDown', bubbles: true }));
    remounted!.click();
    fixture.detectChanges();
    expect(drawer.protocolKey()).toBe('anthropic');
  });

  it('theArrowsOnlyMoveTheSelection_andEnterGoesOn', () => {
    render('add');

    drawer.onCardsKeydown(new KeyboardEvent('keydown', { key: 'ArrowDown' }));
    drawer.pickProtocol('anthropic');
    drawer.onCardsKeyup();
    fixture.detectChanges();

    // Still on step 1: the keyboard user can read the options before choosing.
    expect(drawer.pickedProtocol()).toBe('anthropic');
    expect(drawer.protocolKey()).toBeUndefined();

    const enter = new KeyboardEvent('keydown', { key: 'Enter', cancelable: true });
    drawer.onCardsKeydown(enter);
    drawer.onCardsEnter(enter);
    fixture.detectChanges();

    expect(drawer.protocolKey()).toBe('anthropic');
    expect(enter.defaultPrevented).toBe(true);
  });

  it('theSpaceBarOnlySelects_andANormalClickGoesOn', () => {
    render('add');

    drawer.onCardsKeydown(new KeyboardEvent('keydown', { key: ' ' }));
    drawer.pickProtocol('anthropic');
    drawer.onCardsKeyup();
    expect(drawer.protocolKey()).toBeUndefined();

    drawer.back();
    drawer.pickProtocol('anthropic');
    expect(drawer.protocolKey()).toBe('anthropic');
  });

  it('openAiCompatibleOffersThePresets_whichFillNameAndUrl', () => {
    render('add');
    drawer.pickedProtocol.set('openai-compatible:groq');
    drawer.continueWithProtocol();
    fixture.detectChanges();

    expect(drawer.title()).toBe('Agregar proveedor OpenAI compatible');
    expect(drawer.value('displayName')).toBe('Groq');
    expect(drawer.value('baseUrl')).toBe('https://api.groq.com/openai/v1');
    expect(drawer.keyPlaceholder()).toBe('gsk_…');

    drawer.applyPreset('openrouter');
    expect(drawer.value('displayName')).toBe('OpenRouter');
    expect(drawer.value('baseUrl')).toBe('https://openrouter.ai/api/v1');

    drawer.applyPreset('custom');
    expect(drawer.value('displayName')).toBe('');
    // The provider is chosen in step 1, so step 2 has no second bar to switch it.
    expect(document.querySelector('generic-segmented')).toBeNull();
  });

  function openAiCompatible(withSessionHeader: boolean): ProviderProtocol {
    return {
      key: 'openai-compatible',
      displayName: 'OpenAI compatible',
      credentialFields: [
        { key: 'baseUrl', label: 'URL base', secret: false, required: true, hint: null },
        ...(withSessionHeader
          ? [
              {
                key: 'sessionHeader',
                label: 'Header de sesión',
                secret: false,
                required: false,
                hint: 'Opcional. Ej.: x-opencode-session',
              },
            ]
          : []),
        { key: 'apiKey', label: 'API key', secret: true, required: true, hint: null },
      ],
    };
  }

  it('theOpencodePresetFillsTheSessionHeader_andSwitchingToCustomClearsIt', () => {
    render('add', { protocols: [openAiCompatible(true)] });
    drawer.pickedProtocol.set('openai-compatible');
    drawer.continueWithProtocol();
    const added: NewProvider[] = [];
    drawer.added.subscribe(provider => added.push(provider));

    drawer.applyPreset('opencode');
    expect(drawer.value('displayName')).toBe('OpenCode Go');
    expect(drawer.value('baseUrl')).toBe('https://opencode.ai/inference/go/openai/v1');
    expect(drawer.value('sessionHeader')).toBe('x-opencode-session');
    drawer.setValue('apiKey', 'sk_secret');
    drawer.submit();
    expect(added[0].configuration['sessionHeader']).toBe('x-opencode-session');

    drawer.applyPreset('custom');
    expect(drawer.value('sessionHeader')).toBe('');
    drawer.setValue('baseUrl', 'https://example.com/v1');
    drawer.setValue('displayName', 'Mine');
    drawer.submit();
    expect(Object.keys(added[1].configuration)).not.toContain('sessionHeader');
  });

  it('showsTheSessionFieldOnlyForOpenCodeOrAnExistingValue', () => {
    render('add', { protocols: [openAiCompatible(true)] });
    drawer.pickProtocol('openai-compatible:groq');
    expect(drawer.configFields().some(field => field.key === 'sessionHeader')).toBe(false);
    drawer.setValue('baseUrl', 'https://opencode.ai/inference');
    expect(drawer.configFields().some(field => field.key === 'sessionHeader')).toBe(true);
    drawer.setValue('baseUrl', 'https://opencode.ai.example.com');
    expect(drawer.configFields().some(field => field.key === 'sessionHeader')).toBe(false);
    fixture.componentRef.setInput('mode', 'edit');
    fixture.componentRef.setInput('card', {
      ...GROQ_CARD,
      configuration: { baseUrl: 'https://example.com', sessionHeader: 'existing' },
    });
    fixture.detectChanges();
    expect(drawer.configFields().some(field => field.key === 'sessionHeader')).toBe(true);
  });

  it('theOpencodePresetSendsNoSessionHeader_whenTheProtocolDoesNotDeclareIt', () => {
    render('add', { protocols: [openAiCompatible(false)] });
    drawer.pickedProtocol.set('openai-compatible');
    drawer.continueWithProtocol();
    const added: NewProvider[] = [];
    drawer.added.subscribe(provider => added.push(provider));

    drawer.applyPreset('opencode');
    drawer.setValue('apiKey', 'sk_secret');
    drawer.submit();

    expect(Object.keys(added[0].configuration)).not.toContain('sessionHeader');
  });

  it('goingBackLetsYouPickTheSameProviderAgain', () => {
    render('add');
    drawer.pickProtocol('openai-compatible:groq');
    fixture.detectChanges();
    expect(drawer.subtitle()).toBe('Paso 2 de 2 · conexión');

    drawer.back();
    fixture.detectChanges();
    expect(drawer.pickedProtocol()).toBeUndefined();

    drawer.pickProtocol('openai-compatible:groq');
    fixture.detectChanges();
    expect(drawer.subtitle()).toBe('Paso 2 de 2 · conexión');
    expect(drawer.value('displayName')).toBe('Groq');
  });

  it('requiresTheKeyAndAnHttpsUrlBeforeAdding', () => {
    render('add');
    const added: NewProvider[] = [];
    drawer.added.subscribe(provider => added.push(provider));
    drawer.pickedProtocol.set('openai-compatible');
    drawer.continueWithProtocol();
    drawer.setValue('baseUrl', 'http://insecure.example/v1');

    drawer.submit();

    expect(added).toEqual([]);
    expect(drawer.fieldError('baseUrl')).toBe('Tiene que ser una URL HTTPS.');
    expect(drawer.fieldError('apiKey')).toBe('Completá este campo.');
  });

  it('aUrlWithBlanksAfterTheHostIsNotHttps_andOnlyTheUrlHasAnExample', () => {
    render('add');
    drawer.pickedProtocol.set('openai-compatible');
    drawer.continueWithProtocol();
    drawer.setValue('baseUrl', 'https://api.groq.com/openai/v1 extra');
    drawer.setValue('apiKey', 'gsk_secret');

    drawer.submit();

    expect(drawer.fieldError('baseUrl')).toBe('Tiene que ser una URL HTTPS.');
    const [url, key] = drawer.configFields().concat(drawer.secretFields());
    expect(drawer.fieldPlaceholder(url)).toBe('https://…/v1');
    expect(drawer.fieldPlaceholder(key)).toBe('');
  });

  it('theUrlExampleComesFromTheProtocolHint_onceAndNotAsTheHint_andTheProtocolHasADescription', () => {
    const toxicity = {
      key: 'onnx-toxicity',
      displayName: 'Toxicidad ONNX (moderación)',
      credentialFields: [
        {
          key: 'baseUrl',
          label: 'URL base',
          secret: false,
          required: true,
          hint: 'https://<servicio>.azurecontainerapps.io',
        },
        { key: 'apiKey', label: 'API key', secret: true, required: true, hint: null },
      ],
    };
    render('add', { protocols: [toxicity] });
    drawer.pickedProtocol.set('onnx-toxicity');
    drawer.continueWithProtocol();

    const [url, key] = drawer.configFields().concat(drawer.secretFields());

    expect(drawer.fieldPlaceholder(url)).toBe('https://<servicio>.azurecontainerapps.io');
    expect(drawer.fieldHint(url)).toBe('Tiene que ser HTTPS.');
    expect(drawer.fieldPlaceholder(key)).toBe('');
    expect(drawer.describe('onnx-toxicity')).toContain('toxicidad');
  });

  it('emitsTheNewProviderWithItsSecretsApart', () => {
    render('add');
    const added: NewProvider[] = [];
    const tested: unknown[] = [];
    drawer.added.subscribe(provider => added.push(provider));
    drawer.testRequested.subscribe(provider => tested.push(provider));
    drawer.pickedProtocol.set('openai-compatible');
    drawer.continueWithProtocol();
    drawer.setValue('apiKey', ' gsk_secret ');

    drawer.requestTest();
    drawer.submit();

    const expected = {
      providerKey: 'openai-compatible',
      configuration: { baseUrl: 'https://api.groq.com/openai/v1' },
      secrets: { apiKey: 'gsk_secret' },
    };
    expect(tested).toEqual([expected]);
    expect(added).toEqual([{ ...expected, displayName: 'Groq' }]);
  });

  it('aFixedUrlProtocolShowsWhereItCalls', () => {
    render('add');
    drawer.pickedProtocol.set('anthropic');
    drawer.continueWithProtocol();

    expect(drawer.title()).toBe('Agregar Anthropic');
    expect(drawer.fixedUrl()).toBe('https://api.anthropic.com/v1');
    expect(drawer.value('displayName')).toBe('Anthropic');
  });

  it('goingBackForgetsWhatWasTyped', () => {
    render('add');
    drawer.pickedProtocol.set('anthropic');
    drawer.continueWithProtocol();
    drawer.setValue('apiKey', 'sk-ant-secret');

    drawer.back();

    expect(drawer.protocol()).toBeUndefined();
    expect(drawer.value('apiKey')).toBe('');
  });

  it('editChangesNameAndUrlButNeverTheKey', () => {
    render('edit', { card: GROQ_CARD });
    const edited: ProviderChanges[] = [];
    drawer.edited.subscribe(changes => edited.push(changes));

    expect(drawer.title()).toBe('Editar Groq');
    drawer.setValue('displayName', 'Groq prod');
    drawer.submit();

    expect(edited).toEqual([
      { displayName: 'Groq prod', configuration: { baseUrl: 'https://api.groq.com/openai/v1' } },
    ]);
  });

  it('refusesASecretLongerThan4096Characters_insteadOfTruncatingIt', () => {
    // QA F1 GAP-KEYS-PF2-02-L: "Clave nueva" accepted text without end. A cut paste would be a
    // corrupted key that passes "required", so the field keeps it whole and says why it is refused.
    render('rotate', { card: GROQ_CARD, usedBy: ['TUTOR'] });
    const rotated: unknown[] = [];
    drawer.rotated.subscribe(secrets => rotated.push(secrets));
    drawer.setValue('apiKey', 'k'.repeat(4097));

    drawer.submit();

    const input = document.body.querySelector<HTMLInputElement>(
      'generic-input input[type="password"]',
    )!;
    expect(input.hasAttribute('maxlength')).toBe(false);
    expect(rotated).toEqual([]);
    expect(drawer.fieldError('apiKey')).toBe('La clave admite hasta 4096 caracteres.');
  });

  it('acceptsASecretOfExactly4096Characters', () => {
    render('rotate', { card: GROQ_CARD, usedBy: ['TUTOR'] });
    const rotated: unknown[] = [];
    drawer.rotated.subscribe(secrets => rotated.push(secrets));

    drawer.setValue('apiKey', 'k'.repeat(4096));
    drawer.submit();

    expect(rotated).toEqual([{ apiKey: 'k'.repeat(4096) }]);
  });

  it('rotateSendsOnlyTheNewKey_andListsWhatStays', () => {
    render('rotate', { card: GROQ_CARD, usedBy: ['TUTOR', 'EVALUATOR'] });
    const rotated: unknown[] = [];
    drawer.rotated.subscribe(secrets => rotated.push(secrets));
    const text = document.body.textContent ?? '';

    expect(drawer.title()).toBe('Rotar clave de Groq');
    expect(text).toContain('Las funciones que lo usan: Tutor, Evaluador');
    expect(text).toContain('La calibración del evaluador');
    expect(drawer.keyDate()).toBe('Rotada el 02/10/2026');

    drawer.submit();
    expect(rotated).toEqual([]);

    drawer.setValue('apiKey', 'gsk_new');
    drawer.submit();
    expect(rotated).toEqual([{ apiKey: 'gsk_new' }]);
  });

  it('showsTheBackErrorsWhereTheyBelong', () => {
    render('add', {
      fieldErrors: { displayName: 'Ya hay un proveedor con ese nombre.' },
      error: { title: 'La clave no es válida (422)', body: 'No se guardó nada.' },
      test: { status: 'error', message: 'Rechazada por el proveedor' },
    });
    drawer.pickedProtocol.set('anthropic');
    drawer.continueWithProtocol();
    fixture.detectChanges();
    const text = document.body.textContent ?? '';

    expect(drawer.fieldError('displayName')).toBe('Ya hay un proveedor con ese nombre.');
    expect(text).toContain('La clave no es válida (422)');
    expect(drawer.testText()).toBe('Rechazada por el proveedor');
  });

  it('labelsThePrimaryButtonWhileBusy', () => {
    render('rotate', { card: GROQ_CARD, busy: true });
    expect(drawer.submitLabel()).toBe('Probando y rotando…');
  });
});
