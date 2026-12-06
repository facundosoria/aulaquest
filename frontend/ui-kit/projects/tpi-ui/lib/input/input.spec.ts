import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericInput } from './input';

describe('GenericInput', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture: ComponentFixture<GenericInput> = TestBed.createComponent(GenericInput);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    const root: HTMLElement = fixture.nativeElement;
    return {
      fixture,
      root,
      control: root.querySelector('input.tpi-control') as HTMLInputElement,
      label: root.querySelector('label'),
      reveal: () => root.querySelector('button.reveal') as HTMLButtonElement | null,
    };
  }

  it('supports a borderless centered variant without removing focusability', () => {
    const { fixture, control, root } = setup({ variant: 'borderless', align: 'center' });
    expect(fixture.nativeElement.classList).toContain('is-borderless');
    expect(fixture.nativeElement.classList).toContain('is-centered');
    expect(getComputedStyle(control).textAlign).toBe('center');
    expect(control.disabled).toBe(false);
    expect(root.querySelector('.tpi-control')).toBe(control);
  });

  describe('labelling', () => {
    it('should associate the label with the control through for/id', () => {
      const { control, label } = setup({ label: 'Correo' });
      expect(label?.getAttribute('for')).toBe(control.id);
      expect(control.id).toBeTruthy();
      expect(label?.textContent?.trim()).toBe('Correo');
    });

    it('should give each instance a unique control id', () => {
      const first = setup({ label: 'A' });
      const second = setup({ label: 'B' });
      expect(first.control.id).not.toBe(second.control.id);
    });

    it('should not render a label element when there is no label', () => {
      expect(setup().label).toBeNull();
    });

    it('should mark the label as required', () => {
      const { label, control } = setup({ label: 'Correo', required: true });
      expect(label?.classList.contains('tpi-req')).toBe(true);
      expect(control.required).toBe(true);
    });

    it('should name the control with ariaLabel when there is no visible label', () => {
      const { control } = setup({ ariaLabel: 'Valor de la opción' });
      expect(control.getAttribute('aria-label')).toBe('Valor de la opción');
    });

    it('should ignore ariaLabel when a visible label is set', () => {
      const { control } = setup({ label: 'Valor', ariaLabel: 'Valor de la opción' });
      expect(control.hasAttribute('aria-label')).toBe(false);
    });

    it('should not nest the control inside a label element', () => {
      const { control } = setup({ label: 'Correo' });
      expect(control.closest('label')).toBeNull();
    });
  });

  describe('description', () => {
    it('should point aria-describedby at the hint', () => {
      const { control, root } = setup({ hint: 'Mínimo 8 caracteres' });
      const hint = root.querySelector('.tpi-hint') as HTMLElement;
      expect(hint.id).toBeTruthy();
      expect(control.getAttribute('aria-describedby')).toBe(hint.id);
    });

    it('should point aria-describedby at the error and mark the control invalid', () => {
      const { control, root } = setup({ error: 'Campo obligatorio' });
      const error = root.querySelector('.tpi-err') as HTMLElement;
      expect(error.id).toBeTruthy();
      expect(control.getAttribute('aria-describedby')).toBe(error.id);
      expect(control.getAttribute('aria-invalid')).toBe('true');
    });

    it('should keep the hint next to the error, error first', () => {
      const { control, root } = setup({ hint: 'Pista', error: 'Error' });
      const error = root.querySelector('.tpi-err') as HTMLElement;
      const hint = root.querySelector('.tpi-hint') as HTMLElement;
      expect(control.getAttribute('aria-describedby')).toBe(`${error.id} ${hint.id}`);
      expect(error.parentElement?.getAttribute('aria-live')).toBe('polite');
      expect(error.compareDocumentPosition(hint) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    });

    it('should append external ids after the error and the hint', () => {
      const { control, root } = setup({
        hint: 'Pista',
        error: 'Error',
        ariaDescribedBy: 'duration-help  duration-rule',
      });
      const error = root.querySelector('.tpi-err') as HTMLElement;
      const hint = root.querySelector('.tpi-hint') as HTMLElement;
      expect(control.getAttribute('aria-describedby')).toBe(
        `${error.id} ${hint.id} duration-help duration-rule`,
      );
    });

    it('should drop repeated external ids', () => {
      const { control } = setup({ ariaDescribedBy: 'help shared help' });
      expect(control.getAttribute('aria-describedby')).toBe('help shared');
    });

    it('should describe the control with external ids alone', () => {
      const { control } = setup({ ariaDescribedBy: ' shared-help ' });
      expect(control.getAttribute('aria-describedby')).toBe('shared-help');
    });

    it('should omit aria-describedby when there is nothing to describe', () => {
      const { control } = setup();
      expect(control.hasAttribute('aria-describedby')).toBe(false);
      expect(control.hasAttribute('aria-invalid')).toBe(false);
    });
  });

  describe('forwarded native attributes', () => {
    it('should forward autocomplete, name, inputmode, minlength and maxlength', () => {
      const { control } = setup({
        autocomplete: 'one-time-code',
        name: 'code',
        inputmode: 'numeric',
        minlength: 3,
        maxlength: 6,
      });
      expect(control.getAttribute('minlength')).toBe('3');
      expect(control.getAttribute('autocomplete')).toBe('one-time-code');
      expect(control.getAttribute('name')).toBe('code');
      expect(control.getAttribute('inputmode')).toBe('numeric');
      expect(control.getAttribute('maxlength')).toBe('6');
    });

    it('should forward min, max and step for dates and numbers', () => {
      const date = setup({ type: 'date', min: '2026-03-01', max: '2026-07-31' }).control;
      expect(date.getAttribute('min')).toBe('2026-03-01');
      expect(date.getAttribute('max')).toBe('2026-07-31');

      const number = setup({ type: 'number', min: 0, max: 10, step: 0.5 }).control;
      expect(number.getAttribute('min')).toBe('0');
      expect(number.getAttribute('max')).toBe('10');
      expect(number.getAttribute('step')).toBe('0.5');
    });

    it('should omit the forwarded attributes when they are not set', () => {
      const { control } = setup();
      for (const attribute of [
        'autocomplete',
        'name',
        'inputmode',
        'minlength',
        'maxlength',
        'min',
        'max',
        'step',
      ]) {
        expect(control.hasAttribute(attribute)).toBe(false);
      }
    });
  });

  describe('password reveal', () => {
    it('should not render the toggle by default', () => {
      expect(setup({ type: 'password' }).reveal()).toBeNull();
    });

    it('should ignore revealable on a type other than password', () => {
      expect(setup({ type: 'text', revealable: true }).reveal()).toBeNull();
    });

    it('should expose the toggle as an unpressed button with an accessible name', () => {
      const { reveal } = setup({ type: 'password', revealable: true });
      expect(reveal()?.getAttribute('type')).toBe('button');
      expect(reveal()?.getAttribute('aria-pressed')).toBe('false');
      expect(reveal()?.getAttribute('aria-label')).toBe('Mostrar contraseña');
    });

    it('should swap the control type and the label when toggled', () => {
      const { fixture, control, reveal } = setup({ type: 'password', revealable: true });
      expect(control.getAttribute('type')).toBe('password');

      reveal()?.click();
      fixture.detectChanges();
      expect(control.getAttribute('type')).toBe('text');
      expect(reveal()?.getAttribute('aria-pressed')).toBe('true');
      expect(reveal()?.getAttribute('aria-label')).toBe('Ocultar contraseña');

      reveal()?.click();
      fixture.detectChanges();
      expect(control.getAttribute('type')).toBe('password');
      expect(reveal()?.getAttribute('aria-pressed')).toBe('false');
    });

    it('should use the configured labels', () => {
      const { fixture, reveal } = setup({
        type: 'password',
        revealable: true,
        revealLabel: 'Show password',
        hideLabel: 'Hide password',
      });
      expect(reveal()?.getAttribute('aria-label')).toBe('Show password');
      reveal()?.click();
      fixture.detectChanges();
      expect(reveal()?.getAttribute('aria-label')).toBe('Hide password');
    });

    it('should disable the toggle together with the control', () => {
      const { reveal } = setup({ type: 'password', revealable: true, disabled: true });
      expect(reveal()?.disabled).toBe(true);
    });
  });

  describe('prefix and unit', () => {
    it('should not render affixes by default', () => {
      const { root } = setup();
      expect(root.querySelector('.affix')).toBeNull();
      expect(root.querySelector('.control-slot')?.classList.contains('has-affix')).toBe(false);
    });

    it('should draw the prefix before and the unit after the control', () => {
      const { root, control } = setup({ prefix: '±', unit: '%' });
      const [prefix, unit] = Array.from(root.querySelectorAll('.affix'));
      expect(prefix.textContent?.trim()).toBe('±');
      expect(unit.textContent?.trim()).toBe('%');
      expect(
        prefix.compareDocumentPosition(control) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
      expect(control.compareDocumentPosition(unit) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      expect(root.querySelector('.control-slot')?.classList.contains('has-affix')).toBe(true);
    });

    it('should describe the control with the affixes after the error and before the hint', () => {
      const { control, root } = setup({ unit: 'XP', prefix: '+', hint: 'Pista', error: 'Error' });
      const [prefix, unit] = Array.from(root.querySelectorAll('.affix'));
      const error = root.querySelector('.tpi-err') as HTMLElement;
      const hint = root.querySelector('.tpi-hint') as HTMLElement;
      expect(control.getAttribute('aria-describedby')).toBe(
        `${error.id} ${prefix.id} ${unit.id} ${hint.id}`,
      );
    });

    it('should keep the affixes out of the reading order, reached only by description', () => {
      const { root } = setup({ unit: 'XP' });
      expect(root.querySelector('.affix')?.getAttribute('aria-hidden')).toBe('true');
    });

    it('should place the reveal toggle after the unit inside the same slot', () => {
      const { root, reveal } = setup({ type: 'password', revealable: true, unit: 'PIN' });
      const slot = root.querySelector('.control-slot') as HTMLElement;
      const unit = root.querySelector('.affix') as HTMLElement;
      expect(slot.classList.contains('has-affix')).toBe(true);
      expect(slot.classList.contains('has-reveal')).toBe(true);
      expect(slot.lastElementChild).toBe(reveal());
      expect(
        unit.compareDocumentPosition(reveal() as Node) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
    });

    it('should move focus to the control when an affix is clicked', () => {
      const { fixture, root, control } = setup({ prefix: '±', unit: '%' });
      document.body.appendChild(fixture.nativeElement);
      for (const affix of Array.from(root.querySelectorAll<HTMLElement>('.affix'))) {
        control.blur();
        affix.click();
        expect(document.activeElement).toBe(control);
      }
      fixture.nativeElement.remove();
    });

    it('should leave the reveal toggle focused when it is clicked next to an affix', () => {
      const { fixture, reveal } = setup({ type: 'password', revealable: true, unit: 'PIN' });
      document.body.appendChild(fixture.nativeElement);
      reveal()?.focus();
      reveal()?.click();
      expect(document.activeElement).toBe(reveal());
      fixture.nativeElement.remove();
    });

    it('should not redirect slot clicks when there are no affixes', () => {
      const { fixture, root, control } = setup();
      document.body.appendChild(fixture.nativeElement);
      (root.querySelector('.control-slot') as HTMLElement).click();
      expect(document.activeElement).not.toBe(control);
      fixture.nativeElement.remove();
    });
  });

  describe('inline', () => {
    it('should keep a block field at the full width by default', () => {
      const { root } = setup({ label: 'Nombre' });
      expect(root.classList.contains('is-inline')).toBe(false);
      expect(root.classList.contains('has-chars')).toBe(false);
      expect(root.style.getPropertyValue('--tpi-chars')).toBe('');
      expect(getComputedStyle(root).display).toBe('block');
    });

    it('should flow on the line and keep the hint and error for assistive technology only', () => {
      const { root, control } = setup({
        label: 'Blanco 1',
        inline: true,
        hint: 'Pista',
        error: 'Error',
      });
      const messages = root.querySelector('.tpi-messages') as HTMLElement;
      expect(root.classList.contains('is-inline')).toBe(true);
      expect(getComputedStyle(root).display).toBe('inline-block');
      expect(messages.classList.contains('tpi-sr-only')).toBe(true);
      expect(messages.getAttribute('aria-live')).toBe('polite');
      const error = root.querySelector('.tpi-err') as HTMLElement;
      const hint = root.querySelector('.tpi-hint') as HTMLElement;
      expect(control.getAttribute('aria-describedby')).toBe(`${error.id} ${hint.id}`);
      expect(control.getAttribute('aria-invalid')).toBe('true');
    });

    it('should keep a visible label beside an inline control unless it is hidden', () => {
      const { root } = setup({ label: 'Cantidad', inline: true });
      expect(root.querySelector('label')?.classList.contains('tpi-sr-only')).toBe(false);
    });

    it('should fit an inline field to its value or placeholder, at least four characters', () => {
      const { fixture, root, control } = setup({ inline: true });
      expect(root.style.getPropertyValue('--tpi-chars')).toBe('5');

      fixture.componentRef.setInput('placeholder', 'Blanco 12');
      fixture.detectChanges();
      expect(root.style.getPropertyValue('--tpi-chars')).toBe('10');

      control.value = 'System.out.println';
      control.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      expect(root.style.getPropertyValue('--tpi-chars')).toBe('19');
    });

    it('should count an emoji once when fitting an inline field', () => {
      const { root } = setup({ inline: true, value: '😀😀😀😀😀😀' });
      expect(root.style.getPropertyValue('--tpi-chars')).toBe('7');
    });

    it('should accept chars as a plain attribute string and drop invalid values', () => {
      const { fixture, root } = setup({ chars: '6' });
      expect(root.style.getPropertyValue('--tpi-chars')).toBe('6');
      fixture.componentRef.setInput('chars', '');
      fixture.detectChanges();
      expect(root.classList.contains('has-chars')).toBe(false);
      expect(root.style.getPropertyValue('--tpi-chars')).toBe('');
    });

    it('should use chars as a fixed width, inline or not', () => {
      const inline = setup({ inline: true, chars: 12, value: 'a much longer value' }).root;
      expect(inline.style.getPropertyValue('--tpi-chars')).toBe('12');
      const block = setup({ chars: 6 }).root;
      expect(block.classList.contains('has-chars')).toBe(true);
      expect(block.style.getPropertyValue('--tpi-chars')).toBe('6');
    });
  });

  describe('labelHidden', () => {
    it('should hide the label visually and keep it as the accessible name', () => {
      const { control, label } = setup({ label: 'Blanco 1', labelHidden: true });
      expect(label?.classList.contains('tpi-sr-only')).toBe(true);
      expect(control.labels?.[0]).toBe(label);
      expect(control.hasAttribute('aria-label')).toBe(false);
    });

    it('should accept the bare attribute form', () => {
      const { label } = setup({ label: 'Blanco 1', labelHidden: '' });
      expect(label?.classList.contains('tpi-sr-only')).toBe(true);
    });
  });

  it('should move focus to the native control through focus()', () => {
    const { fixture, control } = setup({ label: 'Valor' });
    document.body.appendChild(fixture.nativeElement);
    fixture.componentInstance.focus();
    expect(document.activeElement).toBe(control);
    fixture.nativeElement.remove();
  });

  it('should write typed text back into the value model', () => {
    const { fixture, control } = setup();
    control.value = 'hola';
    control.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('hola');
  });

  it('replaces the spin arrows of a number field with − and + buttons bound by min and max', () => {
    const { fixture, root, control } = setup({ type: 'number', min: 1, max: 3, value: '2' });
    const [minus, plus] = Array.from(
      root.querySelectorAll<HTMLButtonElement>('button.tpi-input-stepper'),
    );
    expect(minus.getAttribute('aria-label')).toBe('Disminuir');
    expect(plus.getAttribute('aria-label')).toBe('Aumentar');
    expect(plus.tabIndex).toBe(-1);

    plus.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('3');
    expect(control.value).toBe('3');
    expect(plus.disabled).toBe(true);

    minus.click();
    minus.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('1');
    expect(minus.disabled).toBe(true);
  });

  it('keeps the stepper off text, inline and opted-out number fields', () => {
    expect(setup({ type: 'text' }).root.querySelector('.tpi-input-stepper')).toBeNull();
    expect(
      setup({ type: 'number', inline: true }).root.querySelector('.tpi-input-stepper'),
    ).toBeNull();
    expect(
      setup({ type: 'number', stepper: false }).root.querySelector('.tpi-input-stepper'),
    ).toBeNull();
  });

  describe('quick amounts and coin', () => {
    const quick = (root: HTMLElement) =>
      Array.from(root.querySelectorAll<HTMLButtonElement>('button.quick-amount'));

    it('does not render quick amounts by default or on a non-number field', () => {
      expect(quick(setup({ type: 'number' }).root)).toHaveLength(0);
      expect(quick(setup({ type: 'text', quickAmounts: [10] }).root)).toHaveLength(0);
      expect(quick(setup({ type: 'number', inline: true, quickAmounts: [10] }).root)).toHaveLength(
        0,
      );
    });

    it('draws one named button per amount inside a group named after the field', () => {
      const { root } = setup({
        label: 'Tu puja',
        type: 'number',
        quickAmounts: [10, 50],
        quickAmountAriaLabel: 'Sumar {amount} monedas',
      });
      const buttons = quick(root);
      expect(buttons.map(b => b.textContent?.trim())).toEqual(['+10', '+50']);
      expect(buttons[0].getAttribute('aria-label')).toBe('Sumar 10 monedas');
      expect(buttons[0].type).toBe('button');
      const group = root.querySelector('.quick-amounts');
      expect(group?.getAttribute('role')).toBe('group');
      expect(group?.getAttribute('aria-label')).toBe('Tu puja');
    });

    it('adds the amount to the value, starting from min when empty, and announces it', () => {
      const { fixture, root } = setup({ type: 'number', min: 20, quickAmounts: [10] });
      quick(root)[0].click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('30');
      quick(root)[0].click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('40');
      const live = root.querySelector('.tpi-messages');
      expect(live?.getAttribute('aria-live')).toBe('polite');
      expect(live?.textContent?.trim()).toBe('Valor: 40');
      expect(root.querySelectorAll('[aria-live]')).toHaveLength(1);
    });

    it('changes the announcement text when the same value is set again', () => {
      const { fixture, root } = setup({ type: 'number', max: 50, maxAmountLabel: 'Todo' });
      const live = () => root.querySelector('.tpi-messages')?.textContent ?? '';
      const [all] = quick(root);
      all.click();
      fixture.detectChanges();
      const first = live();
      fixture.componentRef.setInput('value', '10');
      fixture.detectChanges();
      all.click();
      fixture.detectChanges();
      expect(live().trim()).toBe('Valor: 50');
      expect(live()).not.toBe(first);
    });

    it('drops the announcement when the value is typed by hand', () => {
      const { fixture, root, control } = setup({ type: 'number', quickAmounts: [10] });
      quick(root)[0].click();
      fixture.detectChanges();
      control.value = '7';
      control.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('7');
      expect(root.querySelector('.tpi-messages')?.textContent?.trim()).toBe('');
    });

    it('rounds decimals instead of keeping floating point noise', () => {
      const { fixture, root } = setup({ type: 'number', step: 0.1, quickAmounts: [0.2] });
      fixture.componentRef.setInput('value', '0.1');
      fixture.detectChanges();
      quick(root)[0].click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('0.3');
    });

    it('snaps the result down to the step grid counted from min', () => {
      const { fixture, root } = setup({ type: 'number', step: 5, quickAmounts: [10] });
      fixture.componentRef.setInput('value', '3');
      fixture.detectChanges();
      quick(root)[0].click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('10');
    });

    it('never adds more than the amount and disables amounts that would not move the value', () => {
      const { fixture, root } = setup({
        type: 'number',
        min: 160,
        max: 1000,
        step: 10,
        quickAmounts: [1, 5, 25],
      });
      fixture.componentRef.setInput('value', '400');
      fixture.detectChanges();
      const [one, five, twentyFive] = quick(root);
      expect(one.disabled).toBe(true);
      expect(five.disabled).toBe(true);
      twentyFive.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('420');
    });

    it('keeps max on the grid when the ratio rounds up', () => {
      for (const [min, max] of [
        [160, 405],
        [0, 407],
      ]) {
        const { fixture, root } = setup({
          type: 'number',
          min,
          max,
          step: 10,
          quickAmounts: [50],
          maxAmountLabel: 'Todo',
        });
        const [fifty, all] = quick(root);
        all.click();
        fixture.detectChanges();
        expect(fixture.componentInstance.value()).toBe(String(max - (max % 10) + (min % 10)));
        const control = root.querySelector('input') as HTMLInputElement;
        expect(control.validity.rangeOverflow).toBe(false);
        expect(control.validity.stepMismatch).toBe(false);
        expect(fifty.disabled).toBe(true);
      }
    });

    it('compares the buttons and the clamp against the same top', () => {
      const { fixture, root } = setup({
        type: 'number',
        min: 0,
        max: 405,
        step: 10,
        quickAmounts: [10],
      });
      fixture.componentRef.setInput('value', '395');
      fixture.detectChanges();
      const [ten] = quick(root);
      expect(ten.disabled).toBe(false);
      ten.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('400');
      expect(ten.disabled).toBe(true);
    });

    it('drops the announcement when − or + changes the value', () => {
      const { fixture, root } = setup({ type: 'number', quickAmounts: [10] });
      quick(root)[0].click();
      fixture.detectChanges();
      fixture.componentInstance.stepBy(1);
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('11');
      expect(root.querySelector('.tpi-messages')?.textContent?.trim()).toBe('');
    });

    it('keeps the value at max when min is above max', () => {
      const { fixture, root } = setup({ type: 'number', min: 50, max: 40, maxAmountLabel: 'Todo' });
      quick(root)[0].click();
      fixture.detectChanges();
      expect(Number(fixture.componentInstance.value())).toBeLessThanOrEqual(40);
    });

    it('ignores amounts that are not positive', () => {
      const { root } = setup({ type: 'number', quickAmounts: [-10, 0, Number.NaN, 5] });
      expect(quick(root).map(b => b.textContent?.trim())).toEqual(['+5']);
    });

    it('counts the decimals of a tiny step written in exponent form', () => {
      const { fixture, root } = setup({ type: 'number', step: 1e-7, quickAmounts: [1e-7] });
      quick(root)[0].click();
      fixture.detectChanges();
      expect(Number(fixture.componentInstance.value())).toBe(1e-7);
    });

    it('adds from min when the value is below it', () => {
      const { fixture, root } = setup({ type: 'number', min: 160, quickAmounts: [10] });
      fixture.componentRef.setInput('value', '5');
      fixture.detectChanges();
      quick(root)[0].click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('170');
    });

    it('leaves the max button to bring back a value above max', () => {
      const { fixture, root } = setup({
        type: 'number',
        max: 400,
        quickAmounts: [10],
        maxAmountLabel: 'Todo',
      });
      fixture.componentRef.setInput('value', '500');
      fixture.detectChanges();
      const [ten, all] = quick(root);
      expect(ten.disabled).toBe(true);
      expect(all.disabled).toBe(false);
      all.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('400');
    });

    it('renders repeated amounts and every placeholder occurrence', () => {
      const { root } = setup({
        type: 'number',
        quickAmounts: [10, 10],
        quickAmountAriaLabel: 'Sumar {amount} ({amount})',
      });
      const buttons = quick(root);
      expect(buttons).toHaveLength(2);
      expect(buttons[1].getAttribute('aria-label')).toBe('Sumar 10 (10)');
    });

    it('disables an amount that would pass max and keeps the others', () => {
      const { fixture, root } = setup({ type: 'number', max: 100, quickAmounts: [10, 50] });
      fixture.componentRef.setInput('value', '60');
      fixture.detectChanges();
      const [ten, fifty] = quick(root);
      expect(ten.disabled).toBe(false);
      expect(fifty.disabled).toBe(true);
    });

    it('sets the value to max with the max button and disables it there', () => {
      const { fixture, root } = setup({
        type: 'number',
        max: 120,
        maxAmountLabel: 'Todo',
        maxAmountAriaLabel: 'Usar todo el saldo',
      });
      const [all] = quick(root);
      expect(all.textContent?.trim()).toBe('Todo');
      expect(all.getAttribute('aria-label')).toBe('Usar todo el saldo');
      all.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('120');
      expect(all.disabled).toBe(true);
    });

    it('disables the max button without a max', () => {
      const { root } = setup({ type: 'number', maxAmountLabel: 'Todo' });
      expect(quick(root)[0].disabled).toBe(true);
    });

    it('disables every quick amount on a disabled or readonly field', () => {
      for (const locked of [{ disabled: true }, { readonly: true }]) {
        const { root } = setup({
          type: 'number',
          max: 100,
          quickAmounts: [10],
          maxAmountLabel: 'Todo',
          ...locked,
        });
        expect(quick(root).every(b => b.disabled)).toBe(true);
      }
    });

    it('draws a decorative coin inside the box', () => {
      const { root } = setup({ type: 'number', coin: true });
      const slot = root.querySelector('.control-slot');
      const coin = slot?.querySelector('generic-item-icon.coin');
      expect(slot?.classList).toContain('has-affix');
      expect(coin).toBeTruthy();
      const svg = coin?.querySelector('svg');
      expect(svg?.getAttribute('aria-hidden')).toBe('true');
      expect(svg?.getAttribute('role')).toBeNull();
      expect(svg?.getAttribute('width')).toBe('18');
      const control = root.querySelector('input');
      const coinText = root.querySelector(`#${control?.getAttribute('aria-describedby')}`);
      expect(coinText?.textContent?.trim()).toBe('monedas');
      expect(coinText?.classList).toContain('tpi-sr-only');
    });

    it('reads the coin after the prefix and before the unit and the hint', () => {
      const { root, control } = setup({
        type: 'number',
        coin: true,
        coinLabel: 'créditos',
        prefix: '±',
        unit: 'por alumno',
        hint: 'Saldo: 400',
      });
      const texts = (control.getAttribute('aria-describedby') ?? '')
        .split(' ')
        .map(id => root.querySelector(`#${id}`)?.textContent?.trim());
      expect(texts).toEqual(['±', 'créditos', 'por alumno', 'Saldo: 400']);
    });

    it('leaves the coin out of the description with an empty coinLabel', () => {
      const { control } = setup({ type: 'number', coin: true, coinLabel: '' });
      expect(control.getAttribute('aria-describedby')).toBeNull();
    });

    it('rounds a decimal quick amount on a decimal value', () => {
      const { fixture, root } = setup({ type: 'number', step: 0.1, quickAmounts: [0.1] });
      fixture.componentRef.setInput('value', '0.2');
      fixture.detectChanges();
      quick(root)[0].click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('0.3');
    });

    it('keeps the max button and the clamp on the step grid', () => {
      const { fixture, root } = setup({
        type: 'number',
        min: 160,
        max: 401,
        step: 10,
        quickAmounts: [50],
        maxAmountLabel: 'Todo',
      });
      const [fifty, all] = quick(root);
      all.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('400');
      expect(all.disabled).toBe(true);
      expect((root.querySelector('input') as HTMLInputElement).validity.stepMismatch).toBe(false);
      fixture.componentRef.setInput('value', '350');
      fixture.detectChanges();
      expect(fifty.disabled).toBe(false);
      fifty.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('400');
    });

    it('marks the large size on the host', () => {
      const { fixture, root } = setup({ type: 'number', size: 'lg', coin: true });
      expect(fixture.nativeElement.classList).toContain('is-lg');
      expect(root.querySelector('generic-item-icon.coin svg')?.getAttribute('width')).toBe('24');
    });
  });
});
