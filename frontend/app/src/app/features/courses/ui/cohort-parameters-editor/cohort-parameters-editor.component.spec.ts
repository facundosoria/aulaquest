import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { vi } from 'vitest';

import { GenericDrawer, GenericLabelInfo } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type {
  CohortParameterKey,
  CohortParametersConfiguration,
} from '../../data-access/cohort-parameters.models';
import { CohortParametersEditorComponent } from './cohort-parameters-editor.component';

describe('CohortParametersEditorComponent', () => {
  let fixture: ComponentFixture<CohortParametersEditorComponent>;
  let component: CohortParametersEditorComponent;

  const configuration: CohortParametersConfiguration = {
    courseCohortId: 'cohort-1',
    revision: 3,
    parameters: {
      'PAR-01': {
        value: { easy: 80, medium: 202, hard: 500 },
        globalVersion: 1,
        mode: 'DEFAULT',
        overridden: false,
        basedOnGlobalVersion: 1,
        updatedBy: null,
        updatedAt: null,
      },
      'PAR-03': {
        value: { optional: 60, mandatory: 100 },
        globalVersion: 2,
        mode: 'OVERRIDDEN',
        overridden: true,
        basedOnGlobalVersion: 1,
        updatedBy: 'professor-1',
        updatedAt: '2026-10-18T12:00:00Z',
      },
    },
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortParametersEditorComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(CohortParametersEditorComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('configuration', configuration);
    fixture.detectChanges();
  });

  it('keeps canonical parameter keys and exposes their default/custom status', () => {
    const rows = component.rows(configuration);

    expect(rows.some(row => row['key'] === 'PAR-01' && row['overridden'] === false)).toBe(true);
    expect(rows.some(row => row['key'] === 'PAR-03' && row['overridden'] === true)).toBe(true);

    const rendered = fixture.nativeElement as HTMLElement;
    expect(rendered.textContent).toContain('Default global');
    expect(rendered.textContent).toContain('Personalizado');
    expect(rendered.textContent).toContain('PAR-03');
  });

  it('opens the generic drawer when a parameter edit action is selected', () => {
    component.runRowAction('PAR-03', 'edit');
    fixture.detectChanges();

    const drawer = (fixture.nativeElement as HTMLElement).querySelector('generic-drawer');
    expect(drawer).toBeTruthy();
    expect(component.selectedKey()).toBe('PAR-03');
    expect(component.selectedParameter()?.overridden).toBe(true);
  });

  it('opens the drawer from a row and closes it when the save succeeds', () => {
    const rendered = fixture.nativeElement as HTMLElement;
    const editButton = Array.from(
      rendered.querySelectorAll<HTMLElement>('tbody generic-button'),
    ).find(button => button.closest('tr')?.textContent?.includes('PAR-03'));
    editButton?.querySelector('button')?.click();
    fixture.detectChanges();

    expect(component.selectedKey()).toBe('PAR-03');
    expect(rendered.querySelector('generic-drawer')).toBeTruthy();

    fixture.componentRef.setInput('mutationSuccessVersion', 1);
    fixture.detectChanges();

    expect(component.selectedKey()).toBeNull();
    expect(rendered.querySelector('generic-drawer')).toBeNull();
  });

  it('emits saveRequested when saveCurrent is invoked with valid value', () => {
    const saveSpy = vi.spyOn(component.saveRequested, 'emit');
    component.runRowAction('PAR-03', 'edit');
    fixture.detectChanges();

    component.saveCurrent();

    expect(saveSpy).toHaveBeenCalledWith({
      parameters: { 'PAR-03': { optional: 60, mandatory: 100 } },
    });
  });

  describe('restoring the default of an overridden parameter', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const dialog = (): Element | null =>
      host().querySelector('generic-confirm-modal [role="alertdialog"]');
    const openRestore = (): void => {
      component.runRowAction('PAR-03', 'edit');
      fixture.detectChanges();
      host()
        .querySelector<HTMLElement>('generic-drawer generic-button[variant="secondary"]')!
        .click();
      fixture.detectChanges();
    };

    it('asks before restoring and emits restoreRequested only on confirm', () => {
      const restoreSpy = vi.spyOn(component.restoreRequested, 'emit');
      openRestore();

      expect(dialog()).not.toBeNull();
      expect(dialog()!.textContent).toContain('Restaurar valor por defecto');
      expect(restoreSpy).not.toHaveBeenCalled();

      const buttons = Array.from(dialog()!.querySelectorAll<HTMLButtonElement>('button'));
      buttons[buttons.length - 1].click();
      fixture.detectChanges();

      expect(restoreSpy).toHaveBeenCalledTimes(1);
      expect(restoreSpy).toHaveBeenCalledWith('PAR-03');
      expect(dialog()).toBeNull();
    });

    it('keeps the override when the restore is cancelled', () => {
      const restoreSpy = vi.spyOn(component.restoreRequested, 'emit');
      openRestore();

      dialog()!.querySelector<HTMLButtonElement>('button')!.click();
      fixture.detectChanges();

      expect(restoreSpy).not.toHaveBeenCalled();
      expect(dialog()).toBeNull();
      expect(host().querySelector('generic-drawer')).not.toBeNull();
    });
  });

  it('prevents editing or selecting when readOnly is true', () => {
    fixture.componentRef.setInput('readOnly', true);
    fixture.detectChanges();

    component.runRowAction('PAR-03', 'edit');
    fixture.detectChanges();

    expect(component.selectedKey()).toBeNull();
  });
  it('displays dynamic parameters returned by Courses without breaking and allows editing them', () => {
    const parameterKey: CohortParameterKey = 't10.unit.characters_limit';
    const dynamicConfig: CohortParametersConfiguration = {
      courseCohortId: 'cohort-1',
      revision: 4,
      parameters: {
        [parameterKey]: {
          value: 6,
          globalVersion: 1,
          mode: 'DEFAULT',
          overridden: false,
          basedOnGlobalVersion: null,
          updatedBy: null,
          updatedAt: null,
          name: 'Límite de personajes por unidad',
          description: 'Cantidad máxima de personajes',
          valueType: 'INTEGER',
        },
      },
    };

    const rows = component.rows(dynamicConfig);
    expect(rows.length).toBe(1);
    expect(rows[0]['key']).toBe('t10.unit.characters_limit');
    expect(rows[0]['name']).toBe('Límite de personajes por unidad');
    expect(rows[0]['description']).toBe('Cantidad máxima de personajes');

    component.runRowAction('t10.unit.characters_limit', 'edit');
    fixture.detectChanges();
    expect(component.selectedKey()).toBe('t10.unit.characters_limit');
  });

  it('does not emit an invalid dynamic override outside the constraints returned by Courses', () => {
    const parameterKey = 't10.unit.characters_limit';
    const dynamicConfig: CohortParametersConfiguration = {
      courseCohortId: 'cohort-1',
      revision: 4,
      parameters: {
        [parameterKey]: {
          value: 6,
          globalVersion: 1,
          mode: 'DEFAULT',
          overridden: false,
          basedOnGlobalVersion: null,
          updatedBy: null,
          updatedAt: null,
          name: 'Límite de personajes por unidad',
          valueType: 'INTEGER',
          constraints: { min: 1, max: 12 },
        },
      },
    };
    const saveSpy = vi.spyOn(component.saveRequested, 'emit');
    fixture.componentRef.setInput('configuration', dynamicConfig);
    fixture.detectChanges();

    component.runRowAction(parameterKey, 'edit');
    fixture.detectChanges();
    component.valueDraft.setValue(13);
    component.saveCurrent();

    expect(component.valueDraft.valueErrorKey()).toBe(
      'courses.parameters.dynamicValue.errors.numberRange',
    );
    expect(saveSpy).not.toHaveBeenCalled();
  });

  it('shows a parameter of a micro by its catalog name, never its technical key as a code', () => {
    fixture.componentRef.setInput('configuration', {
      courseCohortId: 'cohort-1',
      revision: 5,
      parameters: {
        't08.coin_grants.max_amount': {
          value: 500,
          name: 'Tope de monedas por ajuste',
          globalVersion: 1,
          mode: 'DEFAULT',
          overridden: false,
          basedOnGlobalVersion: null,
          updatedBy: null,
          updatedAt: null,
        },
      },
    } satisfies CohortParametersConfiguration);
    fixture.detectChanges();

    const rendered = fixture.nativeElement as HTMLElement;
    expect(rendered.textContent).toContain('Tope de monedas por ajuste');
    expect(rendered.textContent).not.toContain('t08.coin_grants.max_amount');
    expect(rendered.querySelector('.parameter-key')?.textContent?.trim()).toBe('—');
    const info = fixture.debugElement.query(By.directive(GenericLabelInfo))?.componentInstance as
      GenericLabelInfo | undefined;
    expect(info?.text()).toBe('t08.coin_grants.max_amount');
    expect(rendered.querySelector('generic-label-info button')?.getAttribute('aria-label')).toBe(
      'Clave técnica de Tope de monedas por ajuste',
    );
    expect(rendered.querySelector('.parameter-title strong')?.hasAttribute('tabindex')).toBe(false);
  });

  it('subtitles the edit drawer of a parameter of a micro with its catalog name', () => {
    fixture.componentRef.setInput('configuration', {
      courseCohortId: 'cohort-1',
      revision: 5,
      parameters: {
        't08.coin_grants.max_amount': {
          value: 500,
          name: 'Tope de monedas por ajuste',
          globalVersion: 1,
          mode: 'DEFAULT',
          overridden: false,
          basedOnGlobalVersion: null,
          updatedBy: null,
          updatedAt: null,
        },
      },
    } satisfies CohortParametersConfiguration);
    fixture.detectChanges();

    fixture.componentInstance.select('t08.coin_grants.max_amount');
    fixture.detectChanges();

    const drawer = fixture.debugElement.query(By.directive(GenericDrawer))?.componentInstance as
      GenericDrawer | undefined;
    expect(drawer?.subtitle()).toBe('Tope de monedas por ajuste');
  });

  it('displays dynamic parameters without metadata using the key as the name', () => {
    const dynamicConfig: CohortParametersConfiguration = {
      courseCohortId: 'cohort-1',
      revision: 4,
      parameters: {
        'custom.key.without.meta': {
          value: 123,
          globalVersion: 1,
          mode: 'DEFAULT',
          overridden: false,
          basedOnGlobalVersion: null,
          updatedBy: null,
          updatedAt: null,
        },
      },
    };

    const rows = component.rows(dynamicConfig);
    expect(rows.length).toBe(1);
    expect(rows[0]['key']).toBe('custom.key.without.meta');
    expect(rows[0]['name']).toBe('custom.key.without.meta');
    expect(rows[0]['description']).toBe('');
  });

  it('displays dynamic parameter without name/description gracefully using key as name', () => {
    const dynamicConfig: CohortParametersConfiguration = {
      courseCohortId: 'cohort-1',
      revision: 4,
      parameters: {
        'custom.key.without.meta': {
          value: 123,
          globalVersion: 1,
          mode: 'DEFAULT',
          overridden: false,
          basedOnGlobalVersion: null,
          updatedBy: null,
          updatedAt: null,
        },
      },
    };

    const rows = component.rows(dynamicConfig);
    expect(rows.length).toBe(1);
    expect(rows[0]['key']).toBe('custom.key.without.meta');
    expect(rows[0]['name']).toBe('custom.key.without.meta');
    expect(rows[0]['description']).toBe('');
  });
});
