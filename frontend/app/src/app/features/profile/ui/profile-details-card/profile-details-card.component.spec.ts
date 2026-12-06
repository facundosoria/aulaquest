import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericDrawer } from '@2026-p4-fe/ui';
import { vi } from 'vitest';

import { provideEnglishI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  ProfileDetails,
  UpdateProfileDetailsRequest,
} from '../../data-access/profile-details.models';
import { ProfileDetailsCardComponent } from './profile-details-card.component';

const FILLED: ProfileDetails = {
  country: 'AR',
  city: 'Córdoba',
  timeZone: 'America/Argentina/Cordoba',
  description: 'Estudiante de la TUP',
  emailVisibleToCourse: true,
  firstAccessAt: null,
  lastAccessAt: null,
  workplace: 'Mercado Libre',
  socialLinks: ['https://linkedin.com/in/ana-gomez', 'https://ana.dev/proyectos'],
};

/** Same profile from Uruguay: outside Argentina the city is typed by hand, not picked from a list. */
const ABROAD: ProfileDetails = { ...FILLED, country: 'UY', city: 'Montevideo' };

const NEVER_SET: ProfileDetails = {
  country: null,
  city: null,
  timeZone: null,
  description: null,
  emailVisibleToCourse: false,
  firstAccessAt: null,
  lastAccessAt: null,
  workplace: null,
  socialLinks: [],
};

describe('ProfileDetailsCardComponent', () => {
  let fixture: ComponentFixture<ProfileDetailsCardComponent>;

  function setUp(details: ProfileDetails, editing = false): HTMLElement {
    TestBed.configureTestingModule({
      imports: [ProfileDetailsCardComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(ProfileDetailsCardComponent);
    fixture.componentRef.setInput('details', details);
    fixture.componentRef.setInput('editing', editing);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  /** Types into a real field, like a person would, so the OnPush card re-renders. */
  function typeInto(root: HTMLElement, selector: string, value: string): void {
    const field = root.querySelector<HTMLInputElement | HTMLTextAreaElement>(selector);
    if (!field) throw new Error(`No field matches "${selector}"`);
    field.value = value;
    field.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  }

  function buttonByText(root: HTMLElement, text: string): HTMLElement {
    const found = Array.from(root.querySelectorAll('generic-button')).find(button =>
      button.textContent?.includes(text),
    );
    if (!found) throw new Error(`No button with text "${text}"`);
    return found as HTMLElement;
  }

  function drawerDialog(root: HTMLElement): HTMLElement | null {
    return root.querySelector<HTMLElement>('generic-drawer [role="dialog"]');
  }

  function footerButton(root: HTMLElement, text: string): HTMLButtonElement {
    const found = Array.from(root.querySelectorAll<HTMLButtonElement>('.actions button')).find(
      button => button.textContent?.trim() === text,
    );
    if (!found) throw new Error(`No footer button with text "${text}"`);
    return found;
  }

  describe('read view', () => {
    it('shows every stored field with a readable label', () => {
      const root = setUp(FILLED);
      const text = root.textContent ?? '';

      expect(text).toContain('Datos del perfil');
      expect(text).toContain('Argentina');
      expect(text).toContain('Córdoba');
      // The zone reads with its GMT offset and a name, not as the raw IANA id.
      expect(text).toContain('GMT-03:00 · Argentina');
      expect(text).not.toContain('America/Argentina/Cordoba');
      expect(text).toContain('Mercado Libre');
      expect(text).toContain('LinkedIn');
      expect(text).toContain('linkedin.com/in/ana-gomez');
      expect(text).toContain('Sitio web');
      expect(text).toContain('ana.dev/proyectos');
      expect(text).toContain('GitHub');
      expect(text).toContain('Instagram');
      expect(text).not.toContain('https://');
      // The description is part of the answer but not shown yet (task #4489).
      expect(text).not.toContain('Estudiante de la TUP');
      expect(text).not.toContain('Descripción');
      expect(text).toContain('Mostrar mi email');
      expect(text).toContain('Sí');
    });

    it('shows "Sin especificar" for a profile that was never filled, without failing', () => {
      const root = setUp(NEVER_SET);

      const rows = Array.from(root.querySelectorAll('dd')).map(dd => dd.textContent?.trim());
      expect(rows).toEqual([
        'Sin especificar',
        'Sin especificar',
        'Sin especificar',
        'Sin especificar',
        'No',
      ]);
      expect(root.querySelectorAll('.social-link-empty').length).toBe(4);
      expect(
        Array.from(root.querySelectorAll('.social-name')).map(name => name.textContent?.trim()),
      ).toEqual(['GitHub', 'LinkedIn', 'Sitio web', 'Instagram']);
      expect(root.querySelectorAll('.social-visible')[0]?.textContent?.trim()).toBe(
        'Sin especificar',
      );
      expect(root.textContent).toContain('LinkedIn');
      expect(root.textContent).toContain('GitHub');
      expect(root.textContent).toContain('Instagram');
      expect(root.textContent).toContain('Sitio web');
    });

    it('treats a blank city (cleared by the user) as not specified', () => {
      const root = setUp({ ...FILLED, city: '' });

      expect(root.textContent).toContain('Sin especificar');
    });

    it('shows the time zone alone, without the current time next to it', () => {
      const root = setUp(FILLED);

      expect(root.textContent).toContain('GMT-03:00 · Argentina');
      expect(root.textContent).not.toMatch(/ahora son las/);
      expect(root.querySelector('.extra')).toBeNull();
    });

    it('asks to edit when the button is pressed', () => {
      const root = setUp(FILLED);
      let requested = false;
      fixture.componentInstance.editRequested.subscribe(() => (requested = true));

      buttonByText(root, 'Editar datos').click();

      expect(requested).toBe(true);
    });
  });

  describe('edit view', () => {
    it('keeps the drawer closed with no form shown when editing is false', () => {
      const root = setUp(FILLED, false);

      expect(drawerDialog(root)).toBeNull();
      expect(root.querySelector('form')).toBeNull();
      expect(root.querySelector('dl')).toBeTruthy();
    });

    it('keeps the read view visible and opens the drawer with the form while editing', () => {
      const root = setUp(FILLED, true);
      const dialog = drawerDialog(root);
      const drawer = fixture.debugElement.query(By.directive(GenericDrawer))
        .componentInstance as GenericDrawer;

      expect(root.querySelector('dl')).toBeTruthy();
      expect(buttonByText(root, 'Editar datos')).toBeTruthy();
      expect(dialog).toBeTruthy();
      expect(dialog?.querySelector('form#profile-details-form')).toBeTruthy();
      expect(drawer.side()).toBe('right');
      expect(drawer.size()).toBe('lg');
      expect(root.textContent).toContain('Guardar cambios');
      expect(root.textContent).toContain('Cancelar');
    });

    it('puts Cancelar before Guardar cambios in the drawer footer, with ghost before primary', () => {
      const root = setUp(FILLED, true);

      const buttons = Array.from(root.querySelectorAll<HTMLButtonElement>('.actions button'));

      expect(buttons.map(button => button.textContent?.trim())).toEqual([
        'Cancelar',
        'Guardar cambios',
      ]);
      expect(buttons[0].classList.contains('tpi-btn-ghost')).toBe(true);
      expect(buttons[1].classList.contains('tpi-btn-primary')).toBe(true);
    });

    it('discards the edits when Cancelar is pressed: its native button must not submit the form', () => {
      const root = setUp(ABROAD, true);
      const saved: UpdateProfileDetailsRequest[] = [];
      let cancelled = false;
      fixture.componentInstance.saved.subscribe(body => saved.push(body));
      fixture.componentInstance.cancelled.subscribe(() => (cancelled = true));
      typeInto(root, '#profile-city', 'Rosario');

      const cancelButton = footerButton(root, 'Cancelar');
      expect(cancelButton.getAttribute('type')).toBe('button');
      cancelButton.click();

      expect(cancelled).toBe(true);
      expect(saved).toEqual([]);
    });

    it('emits cancelled when the drawer closes via the close button or openChange false', () => {
      const root = setUp(FILLED, true);
      let cancelledCount = 0;
      fixture.componentInstance.cancelled.subscribe(() => cancelledCount++);

      const closeButton = root.querySelector<HTMLButtonElement>(
        'generic-drawer button[aria-label="Cerrar"]',
      );
      expect(closeButton).toBeTruthy();
      closeButton?.click();
      fixture.detectChanges();
      expect(cancelledCount).toBe(1);

      fixture.componentRef.setInput('editing', false);
      fixture.detectChanges();
      fixture.componentRef.setInput('editing', true);
      fixture.detectChanges();

      fixture.debugElement
        .query(By.directive(GenericDrawer))
        .triggerEventHandler('openChange', false);
      expect(cancelledCount).toBe(2);
    });

    it('does not emit cancelled and blocks dismissal while saving', () => {
      const root = setUp(FILLED, true);
      let cancelled = false;
      fixture.componentInstance.cancelled.subscribe(() => (cancelled = true));
      fixture.componentRef.setInput('saving', true);
      fixture.detectChanges();

      const drawer = fixture.debugElement.query(By.directive(GenericDrawer))
        .componentInstance as GenericDrawer;
      expect(drawer.dismissable()).toBe(false);
      expect(root.querySelector('generic-drawer button[aria-label="Cerrar"]')).toBeNull();

      const cancelButton = footerButton(root, 'Cancelar');
      const saveButton = footerButton(root, 'Guardando…');
      expect(cancelButton.disabled).toBe(true);
      expect(saveButton.disabled).toBe(true);
      cancelButton.click();
      fixture.debugElement
        .query(By.directive(GenericDrawer))
        .triggerEventHandler('openChange', false);

      expect(cancelled).toBe(false);
    });

    it('wires the footer Save button as type="submit" for profile-details-form and submits', () => {
      const root = setUp(ABROAD, true);
      document.body.appendChild(root);
      try {
        const emitted: UpdateProfileDetailsRequest[] = [];
        fixture.componentInstance.saved.subscribe(body => emitted.push(body));
        typeInto(root, '#profile-city', 'Rosario');

        const saveButton = footerButton(root, 'Guardar cambios');
        expect(saveButton.getAttribute('type')).toBe('submit');
        expect(saveButton.getAttribute('form')).toBe('profile-details-form');
        expect(saveButton.form).toBe(root.querySelector('form#profile-details-form'));

        saveButton.click();
        fixture.detectChanges();

        expect(emitted).toEqual([{ city: 'Rosario' }]);
      } finally {
        root.remove();
      }
    });

    it('closes without a request when nothing changed', () => {
      setUp(FILLED, true);
      const emitted: UpdateProfileDetailsRequest[] = [];
      let cancelled = false;
      fixture.componentInstance.saved.subscribe(body => emitted.push(body));
      fixture.componentInstance.cancelled.subscribe(() => (cancelled = true));

      (fixture.nativeElement as HTMLElement)
        .querySelector('form')
        ?.dispatchEvent(new Event('submit'));

      expect(emitted).toEqual([]);
      expect(cancelled).toBe(true);
    });

    it('emits only what changed', () => {
      const root = setUp(FILLED, true);
      const emitted: UpdateProfileDetailsRequest[] = [];
      fixture.componentInstance.saved.subscribe(body => emitted.push(body));
      const form = (fixture.componentInstance as unknown as { form: FormShape }).form;

      form.controls.city.setValue('  Villa   María ');
      form.controls.emailVisibleToCourse.setValue(false);
      root.querySelector('form')?.dispatchEvent(new Event('submit'));

      expect(emitted).toEqual([{ city: 'Villa María', emailVisibleToCourse: false }]);
    });

    /** The kit's searchable combobox of a field: the country is the first, the time zone the second. */
    function combobox(root: HTMLElement, field: 'country' | 'timeZone'): HTMLElement {
      const found =
        root.querySelectorAll<HTMLElement>('generic-combobox')[field === 'country' ? 0 : 1];
      if (!found) throw new Error(`No combobox for ${field}`);
      return found;
    }

    /** The text field of a combobox: it carries the name, shows the selection and filters. */
    function comboboxField(root: HTMLElement, field: 'country' | 'timeZone'): HTMLInputElement {
      const input = combobox(root, field).querySelector<HTMLInputElement>('input');
      if (!input) throw new Error(`No text field in the ${field} combobox`);
      return input;
    }

    /** The province list, the kit's select, drawn only while the country is Argentina. */
    function provinceSelect(root: HTMLElement): HTMLElement {
      const select = root.querySelector<HTMLElement>('generic-select');
      if (!select) throw new Error('No province select');
      return select;
    }

    /** Opens a kit picker's listbox with a click, like a person would. */
    function open(picker: HTMLElement): void {
      picker.querySelector<HTMLElement>('input, button')?.click();
      fixture.detectChanges();
    }

    function optionTexts(picker: HTMLElement): string[] {
      return Array.from(picker.querySelectorAll('[role="option"]')).map(
        option => option.textContent?.trim() ?? '',
      );
    }

    /** Opens the listbox of a kit picker and picks the option that contains the text. */
    function pickIn(picker: HTMLElement, text: string): void {
      open(picker);
      const option = Array.from(picker.querySelectorAll<HTMLElement>('[role="option"]')).find(
        candidate => candidate.textContent?.includes(text),
      );
      if (!option) throw new Error(`No option with "${text}"`);
      option.click();
      fixture.detectChanges();
    }

    it('offers the short list of zones, each with its GMT offset', () => {
      const root = setUp(ABROAD, true);
      const zone = combobox(root, 'timeZone');

      open(zone);

      // No empty entry: a zone can only be changed, never cleared.
      const labels = optionTexts(zone);
      expect(labels.length).toBe(34);
      expect(labels[0]).toMatch(/^GMT-03:00 · Argentina$/);
      // Chile changes its offset with daylight saving time, so only the shape is fixed.
      expect(labels.some(label => /^GMT-0[34]:00 · Chile$/.test(label))).toBe(true);
      // Only the country after the offset: no IANA path in any option.
      expect(labels.every(label => /^GMT[+-]\d{2}:\d{2} · [^/]+$/.test(label))).toBe(true);
    });

    it('shows a saved Argentine zone as Argentina and keeps it when something else is saved', () => {
      const root = setUp({ ...ABROAD, timeZone: 'America/Argentina/Buenos_Aires' }, true);
      const emitted: UpdateProfileDetailsRequest[] = [];
      fixture.componentInstance.saved.subscribe(body => emitted.push(body));
      const form = (fixture.componentInstance as unknown as { form: FormShape }).form;

      const shown = comboboxField(root, 'timeZone').value;
      expect(shown).toContain('GMT-03:00 · Argentina');
      expect(shown).not.toContain('America');

      form.controls.city.setValue('Rosario');
      root.querySelector('form')?.dispatchEvent(new Event('submit'));

      // The stored id is untouched: only the city goes in the update.
      expect(emitted).toEqual([{ city: 'Rosario' }]);
    });

    it('saves the zone picked in the combobox', () => {
      const root = setUp(ABROAD, true);
      const emitted: UpdateProfileDetailsRequest[] = [];
      fixture.componentInstance.saved.subscribe(body => emitted.push(body));

      pickIn(combobox(root, 'timeZone'), 'Perú');
      root.querySelector('form')?.dispatchEvent(new Event('submit'));

      expect(emitted).toEqual([{ timeZone: 'America/Lima' }]);
    });

    it('filters the countries while typing and saves the one picked with Enter', () => {
      const root = setUp(ABROAD, true);
      const emitted: UpdateProfileDetailsRequest[] = [];
      fixture.componentInstance.saved.subscribe(body => emitted.push(body));
      const field = comboboxField(root, 'country');

      typeInto(root, 'generic-combobox input', 'chil');

      expect(optionTexts(combobox(root, 'country'))).toEqual(['Chile']);
      field.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
      fixture.detectChanges();
      root.querySelector('form')?.dispatchEvent(new Event('submit'));

      expect(field.value).toBe('Chile');
      expect(emitted).toEqual([{ country: 'CL', city: '' }]);
    });

    it('says so when no country matches what was typed, and keeps the stored one', () => {
      const root = setUp(ABROAD, true);
      const form = (fixture.componentInstance as unknown as { form: FormShape }).form;

      typeInto(root, 'generic-combobox input', 'zzzz');

      const country = combobox(root, 'country');
      expect(optionTexts(country)).toEqual([]);
      expect(country.textContent).toContain('Ningún país coincide con lo que escribiste.');
      expect(form.controls.country.value).toBe('UY');
    });

    it('shows the placeholder in the empty search field of a profile never filled', () => {
      const root = setUp(NEVER_SET, true);

      expect(comboboxField(root, 'country').value).toBe('');
      expect(comboboxField(root, 'country').placeholder).toBe('Elegí un país');
      expect(comboboxField(root, 'timeZone').value).toBe('');
      expect(comboboxField(root, 'timeZone').placeholder).toBe('Elegí una zona horaria');
    });

    it('marks the field the user picked in the combobox as edited and touched', () => {
      const root = setUp(ABROAD, true);
      const form = (fixture.componentInstance as unknown as { form: FormShape }).form;
      expect(form.controls.timeZone.dirty).toBe(false);
      expect(form.controls.timeZone.touched).toBe(false);

      pickIn(combobox(root, 'timeZone'), 'Perú');

      expect(form.controls.timeZone.dirty).toBe(true);
      expect(form.controls.timeZone.touched).toBe(true);
      expect(form.controls.country.dirty).toBe(false);
    });

    it('leaves the field pristine when the combobox re-emits the value it already holds', () => {
      const root = setUp(ABROAD, true);
      const form = (fixture.componentInstance as unknown as { form: FormShape }).form;

      // Argentina is the stored zone: picking it again is not an edit.
      pickIn(combobox(root, 'timeZone'), 'Argentina');

      expect(form.controls.timeZone.dirty).toBe(false);
      expect(form.controls.timeZone.value).toBe('America/Argentina/Cordoba');
    });

    it('marks the field touched when focus leaves the combobox, not when it moves inside it', () => {
      const hasFocus = vi.spyOn(document, 'hasFocus').mockReturnValue(true);
      const root = setUp(ABROAD, true);
      const form = (fixture.componentInstance as unknown as { form: FormShape }).form;
      const zone = combobox(root, 'timeZone');
      const field = comboboxField(root, 'timeZone');

      // From the field to something inside the same combobox (its listbox): still in it.
      zone.dispatchEvent(new FocusEvent('focusout', { relatedTarget: field, bubbles: true }));
      expect(form.controls.timeZone.touched).toBe(false);

      // To nothing, or to another field: it left.
      zone.dispatchEvent(new FocusEvent('focusout', { relatedTarget: null, bubbles: true }));
      expect(form.controls.timeZone.touched).toBe(true);
      expect(form.controls.country.touched).toBe(false);
      hasFocus.mockRestore();
    });

    it('does not mark the field touched when the window loses focus (alt-tab)', () => {
      const hasFocus = vi.spyOn(document, 'hasFocus').mockReturnValue(false);
      const root = setUp(FILLED, true);
      const form = (fixture.componentInstance as unknown as { form: FormShape }).form;

      // The browser fires focusout with no related target, but the focus never left the combobox.
      combobox(root, 'timeZone').dispatchEvent(
        new FocusEvent('focusout', { relatedTarget: null, bubbles: true }),
      );

      expect(form.controls.timeZone.touched).toBe(false);
      hasFocus.mockRestore();
    });

    it('still draws the classes the card restyles on the province select', () => {
      // These are the kit's internals the card's `.kit-select` rules reach (ui-kit#194): if a kit
      // upgrade renames them the styling would stop applying silently, so this fails instead.
      const select = provinceSelect(setUp(FILLED, true));

      expect(select.querySelector('.tpi-field')).not.toBeNull();
      expect(select.querySelector('.tpi-field > label')).not.toBeNull();
      expect(select.querySelector('.tpi-control')).not.toBeNull();
      expect(select.querySelector('.tpi-messages')).not.toBeNull();
    });

    it('gives each combobox a text field with the combobox role to focus', () => {
      const root = setUp(FILLED, true);

      // The focus after a failed save goes to the country's field by its role.
      for (const field of ['country', 'timeZone'] as const) {
        expect(combobox(root, field).querySelector('[role="combobox"]')).toBe(
          comboboxField(root, field),
        );
      }
    });

    it('reads the GMT offsets at the date the card is used, not the one it was created at', () => {
      // Chile is on GMT-03:00 in January and GMT-04:00 in July.
      vi.useFakeTimers({ toFake: ['Date'] });
      try {
        vi.setSystemTime(new Date('2026-01-15T12:00:00Z'));
        const root = setUp({ ...FILLED, timeZone: 'America/Santiago' });
        expect(root.textContent).toContain('GMT-03:00 · Chile');

        // A tab left open across the change: the next time the editor opens it reads the new date.
        vi.setSystemTime(new Date('2026-07-15T12:00:00Z'));
        fixture.componentRef.setInput('editing', true);
        fixture.detectChanges();

        expect(comboboxField(root, 'timeZone').value).toContain('GMT-04:00 · Chile');
      } finally {
        vi.useRealTimers();
      }
    });

    it('shows a country code that is not an ISO one as it is, like the public profile', () => {
      const root = setUp({ ...FILLED, country: 'zz' });

      expect(root.textContent).toContain('zz');
    });

    it('names the countries in the language of the page, in the list and in the read view', () => {
      TestBed.configureTestingModule({
        imports: [ProfileDetailsCardComponent],
        providers: [provideEnglishI18n()],
      });
      fixture = TestBed.createComponent(ProfileDetailsCardComponent);
      fixture.componentRef.setInput('details', { ...FILLED, country: 'BR' });
      fixture.componentRef.setInput('editing', false);
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;
      expect(root.textContent).toContain('Brazil');
      expect(root.textContent).not.toContain('Brasil');

      fixture.componentRef.setInput('editing', true);
      fixture.detectChanges();
      const country = combobox(root, 'country');
      expect(comboboxField(root, 'country').value).toBe('Brazil');
      open(country);
      const names = optionTexts(country);
      expect(names).toContain('Brazil');
      expect(names).not.toContain('Brasil');
    });

    describe('place', () => {
      it('offers the Argentine provinces, named as a province, when the country is Argentina', () => {
        const root = setUp(FILLED, true);

        expect(root.querySelector('#profile-city')).toBeNull();
        const province = provinceSelect(root);
        expect(province.textContent).toContain('Provincia');
        expect(province.textContent).not.toContain('Ciudad');
        expect(province.querySelector('button')?.textContent).toContain('Córdoba');
        open(province);
        const names = optionTexts(province);
        expect(names).toContain('Tucumán');
        expect(names).toContain('Ciudad Autónoma de Buenos Aires');
        // Provinces only: no city is offered.
        expect(names).not.toContain('Rosario');
        expect(names).not.toContain('Ushuaia');
      });

      it('lists the 24 provinces A to Z, each once', () => {
        const province = provinceSelect(setUp(FILLED, true));
        open(province);

        const names = optionTexts(province).filter(name => name && !name.startsWith('Elegí'));

        expect(names.length).toBe(24);
        expect(names).toEqual([...names].sort((a, b) => a.localeCompare(b, 'es')));
        expect(new Set(names).size).toBe(names.length);
      });

      it('saves the province picked from the list', () => {
        const root = setUp(FILLED, true);
        const emitted: UpdateProfileDetailsRequest[] = [];
        fixture.componentInstance.saved.subscribe(body => emitted.push(body));

        pickIn(provinceSelect(root), 'Mendoza');
        root.querySelector('form')?.dispatchEvent(new Event('submit'));

        expect(emitted).toEqual([{ city: 'Mendoza' }]);
      });

      it('keeps a stored place that is not a province (a city from before), so editing does not hide it', () => {
        const root = setUp({ ...FILLED, city: 'Rosario' }, true);

        expect(provinceSelect(root).querySelector('button')?.textContent).toContain('Rosario');
      });

      it('keeps the free-text field, named City, for any other country', () => {
        const root = setUp(ABROAD, true);

        expect(root.querySelector('#profile-city')?.tagName).toBe('INPUT');
        expect(root.querySelector('label[for="profile-city"]')?.textContent).toContain('Ciudad');
      });

      it('clears the place when the country changes to any other one, so it is typed again', () => {
        const root = setUp(FILLED, true);
        const form = (fixture.componentInstance as unknown as { form: FormShape }).form;

        pickIn(combobox(root, 'country'), 'Uruguay');

        const input = root.querySelector<HTMLInputElement>('#profile-city');
        expect(input?.tagName).toBe('INPUT');
        expect(form.controls.city.value).toBe('');
      });

      it('clears a typed city when the country changes to Argentina, which needs a province', () => {
        const root = setUp(ABROAD, true);
        const form = (fixture.componentInstance as unknown as { form: FormShape }).form;

        pickIn(combobox(root, 'country'), 'Argentina');

        expect(root.querySelector('#profile-city')).toBeNull();
        expect(form.controls.city.value).toBe('');
      });
    });

    it('shows the stored country in the combobox and saves the one picked', () => {
      const root = setUp(FILLED, true);
      const emitted: UpdateProfileDetailsRequest[] = [];
      fixture.componentInstance.saved.subscribe(body => emitted.push(body));

      expect(comboboxField(root, 'country').value).toBe('Argentina');
      pickIn(combobox(root, 'country'), 'Uruguay');
      root.querySelector('form')?.dispatchEvent(new Event('submit'));

      // The city belonged to the old country, so it is cleared with it.
      expect(emitted).toEqual([{ country: 'UY', city: '' }]);
    });

    it('blocks the submit and explains when the address is not an allowed network', () => {
      const root = setUp(FILLED, true);
      const emitted: UpdateProfileDetailsRequest[] = [];
      fixture.componentInstance.saved.subscribe(body => emitted.push(body));

      typeInto(root, '#profile-linkedin', 'https://translate.google.com/?hl=es');
      root.querySelector('form')?.dispatchEvent(new Event('submit'));
      fixture.detectChanges();

      expect(root.textContent).toContain(
        'Ingresá un perfil de LinkedIn (linkedin.com/in/usuario).',
      );
      expect(emitted).toEqual([]);
    });

    it('blocks the submit and explains when a LinkedIn address is not a profile', () => {
      const root = setUp(FILLED, true);
      const emitted: UpdateProfileDetailsRequest[] = [];
      fixture.componentInstance.saved.subscribe(body => emitted.push(body));

      typeInto(root, '#profile-linkedin', 'https://linkedin.com/company/acme');
      root.querySelector('form')?.dispatchEvent(new Event('submit'));
      fixture.detectChanges();

      expect(root.textContent).toContain(
        'Ingresá un perfil de LinkedIn (linkedin.com/in/usuario).',
      );
      expect(emitted).toEqual([]);
    });

    it('blocks the submit and explains when the city contains HTML', () => {
      const root = setUp(ABROAD, true);
      const emitted: UpdateProfileDetailsRequest[] = [];
      fixture.componentInstance.saved.subscribe(body => emitted.push(body));

      typeInto(root, '#profile-city', '<script>alert(1)</script>');
      root.querySelector('form')?.dispatchEvent(new Event('submit'));
      fixture.detectChanges();

      expect(root.textContent).toContain('No se permite código HTML.');
      expect(emitted).toEqual([]);
    });

    it('has no description field: that belongs to task #4489', () => {
      const root = setUp(FILLED, true);

      expect(root.querySelector('textarea')).toBeFalsy();
      expect(root.textContent).not.toContain('Descripción');
    });

    it('locks the pickers while the save is in flight', () => {
      TestBed.configureTestingModule({
        imports: [ProfileDetailsCardComponent],
        providers: [provideSpanishI18n()],
      });
      fixture = TestBed.createComponent(ProfileDetailsCardComponent);
      fixture.componentRef.setInput('details', FILLED);
      fixture.componentRef.setInput('editing', true);
      fixture.componentRef.setInput('saving', true);
      fixture.detectChanges();

      // Country and time zone are the kit's comboboxes and the city (a list in Argentina) its
      // select: their own control locks.
      const controls = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
          'generic-combobox input, generic-select button',
        ),
      );
      expect(controls.length).toBe(3);
      for (const control of controls) {
        expect(control.matches(':disabled')).toBe(true);
      }
    });

    it('shows the error the page gives it', () => {
      TestBed.configureTestingModule({
        imports: [ProfileDetailsCardComponent],
        providers: [provideSpanishI18n()],
      });
      fixture = TestBed.createComponent(ProfileDetailsCardComponent);
      fixture.componentRef.setInput('details', FILLED);
      fixture.componentRef.setInput('editing', true);
      fixture.componentRef.setInput(
        'errorMessage',
        'No pudimos guardar los cambios. Probá de nuevo.',
      );
      fixture.detectChanges();

      expect((fixture.nativeElement as HTMLElement).textContent).toContain(
        'No pudimos guardar los cambios. Probá de nuevo.',
      );
    });

    it('associates a visible label with every field', () => {
      const root = setUp(ABROAD, true);

      const labelOf = (id: string): string | undefined =>
        root.querySelector(`label[for="${id}"]`)?.textContent?.trim();
      expect(labelOf('profile-city')).toBe('Ciudad');
      // Country and time zone are the kit's comboboxes: the visible label above each one names
      // its text field through `ariaLabel`, since the kit's own label would sit inside the field.
      for (const [field, name] of [
        ['country', 'País'],
        ['timeZone', 'Zona horaria'],
      ] as const) {
        const label = combobox(root, field).parentElement?.querySelector('.label');
        expect(label?.textContent?.trim()).toBe(name);
        expect(comboboxField(root, field).getAttribute('aria-label')).toBe(name);
      }
      expect(labelOf('profile-linkedin')).toBe('LinkedIn');
      expect(labelOf('profile-github')).toBe('GitHub');
      expect(labelOf('profile-instagram')).toBe('Instagram');
      expect(labelOf('profile-website')).toBe('Sitio web');
      expect(root.querySelector('select')).toBeNull();
      expect(root.querySelector('#profile-city')?.tagName).toBe('INPUT');
    });

    it('marks a valid city as valid, with no description pointing at an error', () => {
      const root = setUp(ABROAD, true);
      const city = root.querySelector('#profile-city');

      expect(city?.hasAttribute('aria-invalid')).toBe(false);
      expect(city?.hasAttribute('aria-describedby')).toBe(false);
    });

    it('ties the city error to its field so screen readers read it', () => {
      const root = setUp(ABROAD, true);

      typeInto(root, '#profile-city', '<b>Córdoba</b>');

      const city = root.querySelector('#profile-city');
      expect(city?.getAttribute('aria-invalid')).toBe('true');
      const errorId = city?.getAttribute('aria-describedby');
      expect(errorId).toBeTruthy();
      expect(root.querySelector(`#${errorId}`)?.textContent?.trim()).toBe(
        'No se permite código HTML.',
      );
    });

    it('announces the city error through an alert region that exists before the error', () => {
      const root = setUp(ABROAD, true);
      // Screen readers only announce content changes inside an existing live region,
      // not a new element that arrives already filled.
      const region = root.querySelector('#profile-city-error');
      expect(region?.getAttribute('role')).toBe('alert');
      expect(region?.textContent?.trim()).toBe('');

      typeInto(root, '#profile-city', '<b>Córdoba</b>');

      expect(root.querySelector('#profile-city-error')).toBe(region);
      expect(region?.textContent?.trim()).toBe('No se permite código HTML.');
    });

    it('keeps the save-error alert region in place and empty until there is an error', () => {
      const root = setUp(FILLED, true);
      const region = root.querySelector('#profile-save-error');
      expect(region?.textContent?.trim()).toBe('');

      fixture.componentRef.setInput('errorMessage', 'Ese país no existe.');
      fixture.detectChanges();

      expect(root.querySelector('#profile-save-error')).toBe(region);
      expect(region?.textContent).toContain('Ese país no existe.');
    });

    it('brings focus back to the form when the save fails, since disabling it dropped focus', () => {
      const root = setUp(FILLED, true);
      document.body.appendChild(root);
      fixture.componentRef.setInput('saving', true);
      fixture.detectChanges();

      fixture.componentRef.setInput('saving', false);
      fixture.componentRef.setInput('errorMessage', 'No pudimos guardar los cambios.');
      fixture.detectChanges();

      // The country is the first field: focus lands on its combobox text field.
      expect(document.activeElement).toBe(root.querySelector('generic-combobox input'));
      root.remove();
    });

    it('moves focus to the invalid city when the submit is blocked', () => {
      const root = setUp(ABROAD, true);
      document.body.appendChild(root);

      typeInto(root, '#profile-city', '<b>Córdoba</b>');
      root.querySelector('form')?.dispatchEvent(new Event('submit'));

      expect(document.activeElement).toBe(root.querySelector('#profile-city'));
      root.remove();
    });

    it('starts from the stored values every time the edit opens', () => {
      setUp(FILLED, true);
      const form = (fixture.componentInstance as unknown as { form: FormShape }).form;
      form.controls.city.setValue('Rosario');

      fixture.componentRef.setInput('editing', false);
      fixture.detectChanges();
      fixture.componentRef.setInput('editing', true);
      fixture.detectChanges();

      expect(form.controls.city.value).toBe('Córdoba');
    });
  });
});

/** The slice of the protected form these tests drive. */
interface FormShape {
  controls: {
    country: { value: string; dirty: boolean; touched: boolean };
    timeZone: { value: string; dirty: boolean; touched: boolean };
    city: { value: string; setValue(value: string): void };
    emailVisibleToCourse: { value: boolean; setValue(value: boolean): void };
  };
}
