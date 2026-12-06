import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';

import { GENERIC_MASCOTS } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { MASCOT_SETTINGS_OFF, MascotSettings } from '../../../../core/mascot/mascot.models';
import { MascotSettingsFieldsComponent } from './mascot-settings-fields.component';

interface Harness {
  fixture: ComponentFixture<MascotSettingsFieldsComponent>;
  /** The handlers the template calls, which are not part of the public API. */
  component: {
    pick: (kind: string) => void;
    setPlace: (place: 'onSignIn' | 'forStudents' | 'forStaff', checked: boolean) => void;
  };
  current: () => MascotSettings;
}

/** The selector and the three places, as every screen that edits the mascot shows them. */
describe('MascotSettingsFieldsComponent', () => {
  afterEach((): void => {
    TestBed.resetTestingModule();
  });

  async function setup(
    value: MascotSettings = MASCOT_SETTINGS_OFF,
    dictionary: Record<string, string> = {},
  ): Promise<Harness> {
    TestBed.configureTestingModule({
      imports: [MascotSettingsFieldsComponent],
      providers: [provideFakeI18n(dictionary)],
    });
    const fixture = TestBed.createComponent(MascotSettingsFieldsComponent);
    fixture.componentRef.setInput('value', value);
    await fixture.whenStable();
    const component = fixture.componentInstance as unknown as Harness['component'];
    return { fixture, component, current: (): MascotSettings => fixture.componentInstance.value() };
  }

  it('starts on "no mascot" with every place off', async () => {
    const { current } = await setup();

    expect(current()).toEqual({
      mascot: 'NONE',
      onSignIn: false,
      forStudents: false,
      forStaff: false,
    });
  });

  it('offers "no mascot" and every mascot of the UI kit, and has no on/off switch', async () => {
    const { fixture } = await setup();
    const element = fixture.nativeElement as HTMLElement;

    expect(element.querySelector('generic-switch')).toBeNull();
    expect(element.querySelector('generic-select')).not.toBeNull();
    expect(element.querySelectorAll('generic-checkbox')).toHaveLength(3);
    const text = element.textContent ?? '';
    expect(text).toContain('mascot.settings.none');
    for (const option of GENERIC_MASCOTS) {
      expect(text).toContain(option.label);
    }
  });

  it('shows the translated name of a mascot when there is one', async () => {
    const { fixture } = await setup(MASCOT_SETTINGS_OFF, { 'mascot.kinds.dev': 'Developer' });
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(text).toContain('Developer');
    expect(text).not.toContain('Desarrollador');
  });

  it('previews the picked mascot, and nothing while there is none', async () => {
    const { fixture, component } = await setup();
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('.preview generic-mascot')).toBeNull();

    component.pick('DOCKER');
    await fixture.whenStable();
    expect(element.querySelector('.preview svg')?.getAttribute('data-kind')).toBe('DOCKER');

    component.pick('NONE');
    await fixture.whenStable();
    expect(element.querySelector('.preview')).toBeNull();
  });

  it('checks every place when a mascot is picked', async () => {
    const { component, current } = await setup();

    component.pick('ROBOT');

    expect(current()).toEqual({
      mascot: 'ROBOT',
      onSignIn: true,
      forStudents: true,
      forStaff: true,
    });
  });

  it('picks a mascot that only the UI kit knows about', async () => {
    const { component, current } = await setup();

    component.pick('DOCKER');

    expect(current().mascot).toBe('DOCKER');
  });

  it('keeps the places that were unchecked when the mascot changes while it is on', async () => {
    const { component, current } = await setup({
      mascot: 'ROBOT',
      onSignIn: true,
      forStudents: false,
      forStaff: true,
    });

    component.pick('ROBOT');

    expect(current()).toEqual({
      mascot: 'ROBOT',
      onSignIn: true,
      forStudents: false,
      forStaff: true,
    });
  });

  it('unchecks every place when going back to "no mascot"', async () => {
    const { component, current } = await setup({
      mascot: 'ROBOT',
      onSignIn: true,
      forStudents: true,
      forStaff: true,
    });

    component.pick('NONE');

    expect(current()).toEqual(MASCOT_SETTINGS_OFF);
  });

  it('lets each place be unchecked on its own', async () => {
    const { component, current } = await setup({
      mascot: 'ROBOT',
      onSignIn: true,
      forStudents: true,
      forStaff: true,
    });

    component.setPlace('forStaff', false);

    expect(current()).toEqual({
      mascot: 'ROBOT',
      onSignIn: true,
      forStudents: true,
      forStaff: false,
    });
  });

  it('ignores a mascot that is not in the catalog', async () => {
    const { component, current } = await setup();

    component.pick('DRAGON');

    expect(current()).toEqual(MASCOT_SETTINGS_OFF);
  });

  it('disables the three places while there is no mascot', async () => {
    const { fixture } = await setup();
    const boxes = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
        'generic-checkbox input',
      ),
    );

    expect(boxes).toHaveLength(3);
    expect(boxes.every(box => box.disabled)).toBe(true);
  });

  it('enables the three places once a mascot is on', async () => {
    const { fixture } = await setup({
      mascot: 'ROBOT',
      onSignIn: true,
      forStudents: true,
      forStaff: true,
    });
    const boxes = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
        'generic-checkbox input',
      ),
    );

    expect(boxes.every(box => !box.disabled)).toBe(true);
  });

  it('shows its own help only when asked to', async () => {
    const { fixture } = await setup();
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('app-help-hint')).not.toBeNull();

    fixture.componentRef.setInput('showHint', false);
    await fixture.whenStable();

    expect(element.querySelector('app-help-hint')).toBeNull();
  });
});
