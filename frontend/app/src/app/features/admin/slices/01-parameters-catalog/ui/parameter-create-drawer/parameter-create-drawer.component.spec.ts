import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ParameterCreateDrawerComponent } from './parameter-create-drawer.component';
import type { ParameterCapability } from '../../data-access/parameter-definition-creation.models';

const offered: ParameterCapability = {
  param_key: 't01.devices.retention',
  name: 'Historial de dispositivos',
  description: 'Retenci\u00f3n del historial de dispositivos.',
  parameter_type: 'COURSE',
  value_type: 'INTEGER',
  default_value: 365,
  validation_rules: { min: 30, max: 730 },
  readiness: 'READY',
  status: 'OFFERED',
  drift: false,
};

describe('ParameterCreateDrawerComponent catalog-only creation', () => {
  let fixture: ComponentFixture<ParameterCreateDrawerComponent>;
  let component: ParameterCreateDrawerComponent;
  let element: HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ParameterCreateDrawerComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(ParameterCreateDrawerComponent);
    component = fixture.componentInstance;
    element = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('catalogVersion', 1);
    fixture.componentRef.setInput('capabilities', [offered]);
    fixture.detectChanges();
  });

  function select(capability: ParameterCapability = offered): void {
    component.onCapabilityChange(capability.param_key);
    fixture.detectChanges();
  }

  it('renders only two steps with no action for arbitrary definitions', () => {
    expect(component.steps()).toHaveLength(2);
    expect(element.querySelector('generic-search-field')).toBeTruthy();
    expect(element.querySelector('generic-option-cards')).toBeTruthy();
    expect(element.textContent).not.toContain('Definir un ajuste propio');
    expect(element.querySelector('.rules-fieldset')).toBeNull();
    expect(element.querySelector('generic-combobox')).toBeNull();
  });

  it('requires an explicit offered selection', () => {
    expect(component.isStep0Valid()).toBe(false);
    component.nextStep();
    expect(component.currentStep()).toBe(0);
    select();
    component.nextStep();
    expect(component.currentStep()).toBe(1);
  });

  it.each(['__manual__', 'unknown.key'])('rejects %s on every submission path', key => {
    const created = vi.fn();
    component.created.subscribe(created);
    component.onCapabilityChange(key);
    expect(component.isStep0Valid()).toBe(false);
    component.onSubmit();
    component.confirmCreation();
    expect(created).not.toHaveBeenCalled();
    component.selectedCapabilityKey.set(key);
    component.onSubmit();
    component.confirmCreation();
    expect(created).not.toHaveBeenCalled();
  });

  it('filters by name and description using words without accents', () => {
    component.catalogSearch.set('retencion dispositivos');
    expect(component.visibleCapabilityOptions().map(option => option.title)).toEqual([
      offered.name,
    ]);
    component.catalogSearch.set('sin coincidencias');
    fixture.detectChanges();
    expect(component.visibleCapabilityOptions()).toEqual([]);
    expect(element.textContent).toContain('No hay par\u00e1metros que coincidan');
    expect(component.selectedCapabilityKey()).toBe('');
  });

  it('keeps the current selection visible when a search hides its option', () => {
    select();
    component.catalogSearch.set('another parameter');
    fixture.detectChanges();

    expect(element.textContent).toContain('Tenés seleccionado');
    expect(element.textContent).toContain(offered.name);
    expect(component.isStep0Valid()).toBe(true);
  });

  it('does not show a search-empty message when the catalog has no offered definitions', () => {
    fixture.componentRef.setInput('capabilities', []);
    fixture.detectChanges();

    expect(element.textContent).toContain(
      'El catálogo de esta área no ofrece parámetros disponibles',
    );
    expect(element.textContent).not.toContain('No hay parámetros que coincidan');
  });

  it('only offers organization-scoped definitions in an organization context', () => {
    const platformCapability: ParameterCapability = {
      ...offered,
      param_key: 'platform.setting',
      scope: 'PLATFORM',
    };
    const organizationCapability: ParameterCapability = {
      ...offered,
      param_key: 'organization.setting',
      scope: 'ORGANIZATION',
    };
    fixture.componentRef.setInput('organizationMode', true);
    fixture.componentRef.setInput('capabilities', [platformCapability, organizationCapability]);
    fixture.detectChanges();

    expect(component.offeredCapabilities().map(capability => capability.param_key)).toEqual([
      organizationCapability.param_key,
    ]);
    expect(component.visibleCapabilityOptions().map(option => option.value)).toEqual([
      organizationCapability.param_key,
    ]);
  });

  it('explains when organization context cannot create shared platform definitions', () => {
    fixture.componentRef.setInput('organizationMode', true);
    fixture.componentRef.setInput('capabilities', [{ ...offered, scope: 'PLATFORM' }]);
    fixture.detectChanges();

    expect(component.offeredCapabilities()).toEqual([]);
    expect(component.isStep0Valid()).toBe(false);
    expect(element.textContent).toContain('solo pueden crearse desde el contexto de plataforma');
  });

  it('does not offer unsupported catalog value types', () => {
    const unsupported = { ...offered, value_type: 'DATE' } as unknown as ParameterCapability;
    fixture.componentRef.setInput('capabilities', [unsupported]);
    fixture.detectChanges();

    expect(component.offeredCapabilities()).toEqual([]);
    expect(element.textContent).toContain('esta pantalla no admite');
  });

  it('reports the number of rejected catalog definitions and offers a retry', () => {
    fixture.componentRef.setInput('rejectedCapabilities', [
      { param_key: 'private.one', code: 'INVALID' },
      { param_key: 'private.two', code: 'INVALID' },
    ]);
    fixture.detectChanges();
    const retry = vi.fn();
    component.retryCapabilities.subscribe(retry);

    expect(element.textContent).toContain('2 ajustes de esta área');
    element.querySelector<HTMLButtonElement>('generic-callout generic-button button')?.click();
    expect(retry).toHaveBeenCalledOnce();
  });

  it('keeps catalog identifiers out of selectable labels', () => {
    expect(element.querySelector('generic-option-cards')?.textContent).toContain(offered.name);
    expect(element.querySelector('generic-option-cards')?.textContent).not.toContain(
      offered.param_key,
    );
  });

  it('omits deprecated and different-classification definitions', () => {
    fixture.componentRef.setInput('capabilities', [
      offered,
      { ...offered, param_key: 'system', parameter_type: 'SYSTEM' },
      { ...offered, param_key: 'old', status: 'DEPRECATED' },
    ]);
    expect(component.visibleCapabilityOptions().map(option => option.value)).toEqual([
      offered.param_key,
    ]);
    component.onCapabilityChange('system');
    expect(component.isStep0Valid()).toBe(false);
    component.onCapabilityChange('old');
    expect(component.isStep0Valid()).toBe(false);
  });

  it.each(['capabilitiesLoading', 'capabilitiesFailed'] as const)(
    'blocks creation during %s',
    input => {
      select();
      const created = vi.fn();
      component.created.subscribe(created);
      fixture.componentRef.setInput(input, true);
      fixture.detectChanges();
      expect(component.isStep0Valid()).toBe(false);
      component.onSubmit();
      component.confirmCreation();
      expect(created).not.toHaveBeenCalled();
    },
  );

  it('blocks creation until a catalog version is received', () => {
    select();
    fixture.componentRef.setInput('catalogVersion', null);
    const created = vi.fn();
    component.created.subscribe(created);
    expect(component.isStep0Valid()).toBe(false);
    component.onSubmit();
    component.confirmCreation();
    expect(created).not.toHaveBeenCalled();
  });

  it('invalidates a previous selection when an unknown key is requested', () => {
    select();
    component.onCapabilityChange('__manual__');
    const created = vi.fn();
    component.created.subscribe(created);
    component.onSubmit();
    component.confirmCreation();
    expect(component.isStep0Valid()).toBe(false);
    expect(created).not.toHaveBeenCalled();
  });

  it('cannot emit a canceled global confirmation', () => {
    const capability: ParameterCapability = { ...offered, parameter_type: 'SYSTEM' };
    fixture.componentRef.setInput('defaultClassification', 'SYSTEM');
    fixture.componentRef.setInput('capabilities', [capability]);
    select(capability);
    const created = vi.fn();
    component.created.subscribe(created);
    component.onSubmit();
    component.cancelConfirmation();
    component.confirmCreation();
    expect(created).not.toHaveBeenCalled();
  });

  it('emits authoritative metadata and only the editable value', () => {
    select();
    component.defaultValue.set('400');
    const created = vi.fn();
    component.created.subscribe(created);
    component.onSubmit();
    expect(created).toHaveBeenCalledExactlyOnceWith({
      param_key: offered.param_key,
      name: offered.name,
      description: offered.description,
      owner_microservice: 'T12_BACKOFFICE',
      parameter_type: 'COURSE',
      value_type: 'INTEGER',
      default_value: 400,
      validation_rules: offered.validation_rules,
    });
  });

  it.each(['29', '731', '3.5', 'invalid', ''])('rejects invalid integer value %s', value => {
    select();
    component.defaultValue.set(value);
    const created = vi.fn();
    component.created.subscribe(created);
    component.onSubmit();
    component.confirmCreation();
    expect(created).not.toHaveBeenCalled();
    expect(component.catalogDefaultError()).not.toBe('');
    expect(component.defaultValue()).toBe(value);
  });

  it.each(['30', '730'])('accepts the catalog boundary %s', value => {
    select();
    component.defaultValue.set(value);
    const created = vi.fn();
    component.created.subscribe(created);
    component.onSubmit();
    expect(created).toHaveBeenCalledOnce();
  });

  it.each([
    {
      value_type: 'DECIMAL',
      default_value: 1.5,
      text: '2.5',
      expected: 2.5,
      rules: { min: 1, max: 3 },
    },
    {
      value_type: 'STRING',
      default_value: 'start',
      text: ' next ',
      expected: ' next ',
      rules: { min_length: 2 },
    },
    {
      value_type: 'ARRAY',
      default_value: ['one'],
      text: '["two"]',
      expected: ['two'],
      rules: { min_items: 1 },
    },
    {
      value_type: 'OBJECT',
      default_value: { enabled: true },
      text: '{"enabled":false}',
      expected: { enabled: false },
      rules: { required_keys: ['enabled'] },
    },
  ] as const)(
    'parses catalog $value_type without editable metadata',
    ({ value_type, default_value, text, expected, rules }) => {
      const capability: ParameterCapability = {
        ...offered,
        value_type,
        default_value,
        validation_rules: rules,
      };
      fixture.componentRef.setInput('capabilities', [capability]);
      select(capability);
      component.defaultValue.set(text);
      const created = vi.fn();
      component.created.subscribe(created);
      component.onSubmit();
      expect(created).toHaveBeenCalledOnce();
      expect(created.mock.calls[0][0]).toMatchObject({
        value_type,
        default_value: expected,
        validation_rules: rules,
      });
    },
  );

  it('uses a switch and sends a boolean value for a catalog activation setting', () => {
    const capability: ParameterCapability = {
      ...offered,
      value_type: 'BOOLEAN',
      default_value: false,
      validation_rules: null,
    };
    fixture.componentRef.setInput('capabilities', [capability]);
    select(capability);
    expect(element.querySelector('generic-switch')).toBeTruthy();
    component.catalogBooleanValue.set(true);
    const created = vi.fn();
    component.created.subscribe(created);
    component.onSubmit();
    expect(created.mock.calls[0][0]).toMatchObject({ default_value: true, value_type: 'BOOLEAN' });
  });

  it('keeps the edited value when returning and reselecting the same parameter', () => {
    select();
    component.defaultValue.set('401');
    component.nextStep();
    component.previousStep();
    select();
    component.nextStep();
    expect(component.defaultValue()).toBe('401');
  });

  it('resets selection and draft when the area changes', () => {
    select();
    component.defaultValue.set('401');
    component.onOwnerMicroserviceChange('T01_USERS');
    expect(component.selectedCapabilityKey()).toBe('');
    expect(component.defaultValue()).toBe('');
    expect(component.isStep0Valid()).toBe(false);
  });

  it('does not erase a draft when the same area is selected', () => {
    select();
    component.defaultValue.set('401');
    component.onOwnerMicroserviceChange('T12_BACKOFFICE');
    expect(component.defaultValue()).toBe('401');
  });

  it('requires confirmation for a SYSTEM definition even with keyboard submit', () => {
    const capability: ParameterCapability = { ...offered, parameter_type: 'SYSTEM' };
    fixture.componentRef.setInput('defaultClassification', 'SYSTEM');
    fixture.componentRef.setInput('capabilities', [capability]);
    select(capability);
    component.nextStep();
    const created = vi.fn();
    component.created.subscribe(created);
    element.querySelector('form')?.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(component.confirmationOpen()).toBe(true);
    expect(created).not.toHaveBeenCalled();
    component.confirmCreation();
    expect(created).toHaveBeenCalledOnce();
  });

  it.each(['removed', 'loading', 'failed', 'unversioned', 'deprecated', 'classification'] as const)(
    'revalidates a pending confirmation when catalog becomes %s',
    state => {
      const capability: ParameterCapability = { ...offered, parameter_type: 'SYSTEM' };
      fixture.componentRef.setInput('defaultClassification', 'SYSTEM');
      fixture.componentRef.setInput('capabilities', [capability]);
      select(capability);
      const created = vi.fn();
      component.created.subscribe(created);
      component.onSubmit();
      expect(component.confirmationOpen()).toBe(true);
      if (state === 'removed') fixture.componentRef.setInput('capabilities', []);
      if (state === 'loading') fixture.componentRef.setInput('capabilitiesLoading', true);
      if (state === 'failed') fixture.componentRef.setInput('capabilitiesFailed', true);
      if (state === 'unversioned') fixture.componentRef.setInput('catalogVersion', null);
      if (state === 'deprecated')
        fixture.componentRef.setInput('capabilities', [{ ...capability, status: 'DEPRECATED' }]);
      if (state === 'classification')
        fixture.componentRef.setInput('defaultClassification', 'COURSE');
      component.confirmCreation();
      expect(created).not.toHaveBeenCalled();
    },
  );

  it('validates against changed rules again before confirming', () => {
    const capability: ParameterCapability = { ...offered, parameter_type: 'SYSTEM' };
    fixture.componentRef.setInput('defaultClassification', 'SYSTEM');
    fixture.componentRef.setInput('capabilities', [capability]);
    select(capability);
    const created = vi.fn();
    component.created.subscribe(created);
    component.onSubmit();
    fixture.componentRef.setInput('capabilities', [
      { ...capability, validation_rules: { min: 500 } },
    ]);
    component.confirmCreation();
    expect(created).not.toHaveBeenCalled();
  });

  it('advances instead of creating on Enter in the selection step', () => {
    select();
    const created = vi.fn();
    component.created.subscribe(created);
    component.onFormSubmit();
    expect(component.currentStep()).toBe(1);
    expect(created).not.toHaveBeenCalled();
  });

  it('submits the value step when the form receives a native submit event', () => {
    select();
    component.nextStep();
    const created = vi.fn();
    component.created.subscribe(created);
    element.querySelector('form')?.dispatchEvent(new Event('submit', { bubbles: true }));

    expect(created).toHaveBeenCalledOnce();
  });

  it('retains draft and displays a request failure for retry', () => {
    select();
    component.defaultValue.set('402');
    fixture.componentRef.setInput('requestError', 'Intent\u00e1 nuevamente');
    fixture.detectChanges();
    expect(element.querySelector('generic-callout')?.textContent).toContain(
      'Intent\u00e1 nuevamente',
    );
    expect(component.defaultValue()).toBe('402');
  });

  it('hides a stale request error once the selection or the value changes', () => {
    const other: ParameterCapability = { ...offered, param_key: 't01.other', name: 'Otro ajuste' };
    fixture.componentRef.setInput('capabilities', [offered, other]);
    select();
    fixture.componentRef.setInput('requestError', 'Fallo previo');
    fixture.detectChanges();
    expect(element.textContent).toContain('Fallo previo');

    component.onDefaultValueChange('400');
    fixture.detectChanges();
    expect(element.textContent).not.toContain('Fallo previo');

    fixture.componentRef.setInput('requestError', null);
    fixture.detectChanges();
    fixture.componentRef.setInput('requestError', 'Fallo previo');
    fixture.detectChanges();
    expect(element.textContent).toContain('Fallo previo');

    select(other);
    expect(element.textContent).not.toContain('Fallo previo');
  });

  it('shows already registered definitions as taken and refuses to select them', () => {
    fixture.componentRef.setInput('existingKeys', [offered.param_key]);
    fixture.detectChanges();
    expect(component.visibleCapabilityOptions()[0]).toMatchObject({
      value: offered.param_key,
      disabled: true,
      tag: 'Ya creado',
    });
    select();
    expect(component.selectedCapabilityKey()).toBe('');
    expect(component.isStep0Valid()).toBe(false);
  });

  it('keeps PLANNED offered definitions selectable with their warning', () => {
    fixture.componentRef.setInput('capabilities', [{ ...offered, readiness: 'PLANNED' }]);
    select();
    expect(component.isStep0Valid()).toBe(true);
    expect(element.textContent).toContain('todav\u00eda no est\u00e1 disponible en el \u00e1rea');
  });

  it('provides retry without a manual fallback on catalog failure', () => {
    fixture.componentRef.setInput('capabilitiesFailed', true);
    fixture.detectChanges();
    const retry = vi.fn();
    component.retryCapabilities.subscribe(retry);
    element.querySelector<HTMLButtonElement>('generic-callout generic-button button')?.click();
    expect(retry).toHaveBeenCalledOnce();
    expect(element.textContent).not.toContain('crear uno propio');
  });

  it('blocks repeated submission while saving', () => {
    select();
    fixture.componentRef.setInput('submitting', true);
    const created = vi.fn();
    component.created.subscribe(created);
    component.onSubmit();
    component.confirmCreation();
    expect(created).not.toHaveBeenCalled();
  });

  it('dismisses confirmation on external close and resets on reopening', () => {
    select();
    component.confirmationOpen.set(true);
    fixture.componentRef.setInput('open', false);
    fixture.detectChanges();
    expect(component.confirmationOpen()).toBe(false);
    expect(component.open()).toBe(false);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    expect(component.selectedCapabilityKey()).toBe('');
    expect(component.currentStep()).toBe(0);
  });
});
