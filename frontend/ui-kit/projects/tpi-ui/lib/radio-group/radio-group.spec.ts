import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericRadioGroup } from './radio-group';

describe('GenericRadioGroup', () => {
  it('groups options by name and updates the selected model', () => {
    const fixture = TestBed.createComponent(GenericRadioGroup);
    fixture.componentRef.setInput('name', 'plan');
    fixture.componentRef.setInput('label', 'Choose a plan');
    fixture.componentRef.setInput('options', [
      { value: 'basic', label: 'Basic' },
      { value: 'pro', label: 'Pro', disabled: true },
    ]);
    fixture.detectChanges();
    const radios = fixture.nativeElement.querySelectorAll('input') as NodeListOf<HTMLInputElement>;
    expect(fixture.nativeElement.querySelector('legend')?.textContent).toBe('Choose a plan');
    expect(radios[0].name).toBe('plan');
    expect(radios[1].disabled).toBe(true);
    radios[0].checked = true;
    radios[0].dispatchEvent(new Event('change'));
    expect(fixture.componentInstance.value()).toBe('basic');
  });

  it('links the error and the required state to every radio', () => {
    const fixture = TestBed.createComponent(GenericRadioGroup);
    fixture.componentRef.setInput('name', 'plan');
    fixture.componentRef.setInput('options', [
      { value: 'basic', label: 'Basic' },
      { value: 'pro', label: 'Pro' },
    ]);
    fixture.componentRef.setInput('required', true);
    fixture.componentRef.setInput('error', 'Choose one');
    fixture.detectChanges();
    const error = fixture.nativeElement.querySelector('.tpi-err') as HTMLElement;
    const radios = fixture.nativeElement.querySelectorAll('input') as NodeListOf<HTMLInputElement>;
    for (const radio of Array.from(radios)) {
      expect(radio.required).toBe(true);
      expect(radio.getAttribute('aria-invalid')).toBe('true');
      expect(radio.getAttribute('aria-describedby')).toBe(error.id);
    }
  });

  it('stacks the options unless orientation is horizontal', () => {
    const fixture = TestBed.createComponent(GenericRadioGroup);
    fixture.componentRef.setInput('name', 'restart');
    fixture.componentRef.setInput('options', [
      { value: 'yes', label: 'Sí' },
      { value: 'no', label: 'No' },
    ]);
    fixture.detectChanges();
    const group: HTMLFieldSetElement = fixture.nativeElement.querySelector('fieldset');
    expect(group.classList.contains('is-horizontal')).toBe(false);

    fixture.componentRef.setInput('orientation', 'horizontal');
    fixture.detectChanges();
    expect(group.classList.contains('is-horizontal')).toBe(true);
    expect(group.querySelectorAll('input[type="radio"][name="restart"]')).toHaveLength(2);
  });

  it('uses equal columns only when requested for horizontal groups', () => {
    const fixture = TestBed.createComponent(GenericRadioGroup);
    fixture.componentRef.setInput('name', 'task');
    fixture.componentRef.setInput('options', [
      { value: 'query', label: 'Consultar' },
      { value: 'update', label: 'Modificar' },
    ]);
    fixture.componentRef.setInput('orientation', 'horizontal');
    fixture.componentRef.setInput('distribute', 'equal');
    fixture.detectChanges();

    const group = fixture.nativeElement.querySelector('fieldset');
    expect(group.classList.contains('is-horizontal')).toBe(true);
    expect(group.classList.contains('is-equal')).toBe(true);
  });

  it('renders decorative icons and associates disabled reasons with radios', () => {
    const fixture = TestBed.createComponent(GenericRadioGroup);
    fixture.componentRef.setInput('name', 'stack');
    fixture.componentRef.setInput('options', [
      { value: 'spring', label: 'Spring', icon: 'code' },
      {
        value: 'dotnet',
        label: 'ASP.NET',
        icon: { kind: 'image', src: '/aspnet.svg' },
        disabled: true,
        disabledReason: 'Not available',
      },
    ]);
    fixture.detectChanges();
    const radios = fixture.nativeElement.querySelectorAll('input') as NodeListOf<HTMLInputElement>;
    const reason = fixture.nativeElement.querySelector('[id$="-disabled-reason"]') as HTMLElement;
    expect(fixture.nativeElement.querySelector('generic-icon')).not.toBeNull();
    const image = fixture.nativeElement.querySelector('img') as HTMLImageElement;
    expect(image.getAttribute('alt')).toBe('');
    expect(image.getAttribute('width')).toBe('24');
    expect(image.getAttribute('height')).toBe('24');
    expect(radios[1].getAttribute('aria-describedby')).toContain(reason.id);
  });
});
