import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import {
  GenericIconPicker,
  GenericIconPickerOption,
  GenericIconPickerPreview,
} from './icon-picker';

const OPTIONS: GenericIconPickerOption[] = [
  { value: 'sword', label: 'Sword' },
  { value: 'shield', label: 'Shield' },
  { value: 'potion', label: 'Potion', disabled: true },
  { value: 'crown', label: 'Crown' },
];

@Component({
  imports: [GenericIconPicker, GenericIconPickerPreview],
  template: `
    <generic-icon-picker label="Challenge icon" [options]="options" [(value)]="value">
      <ng-template genericIconPickerPreview let-option let-selected="selected">
        <b class="art" [attr.data-selected]="selected">{{ option.value }}</b>
      </ng-template>
    </generic-icon-picker>
  `,
})
class Host {
  readonly options = OPTIONS;
  readonly value = signal('shield');
}

describe('GenericIconPicker', () => {
  function setup() {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const radios = () => Array.from(el.querySelectorAll<HTMLButtonElement>('[role=radio]'));
    const key = (index: number, k: string) => {
      radios()[index].dispatchEvent(
        new KeyboardEvent('keydown', { key: k, bubbles: true, cancelable: true }),
      );
      fixture.detectChanges();
    };
    return { fixture, el, radios, key };
  }

  it('is a named radio group with one named radio per option', () => {
    const { el, radios } = setup();
    const group = el.querySelector('[role=radiogroup]') as HTMLElement;
    expect(group.getAttribute('aria-label')).toBe('Challenge icon');
    expect(radios().map(radio => radio.getAttribute('aria-label'))).toEqual([
      'Sword',
      'Shield',
      'Potion',
      'Crown',
    ]);
    expect(radios()[0].getAttribute('title')).toBe('Sword');
  });

  it('projects the preview per option, decorative, with the selected state', () => {
    const { radios } = setup();
    const art = radios()[1].querySelector('.art') as HTMLElement;
    expect(art.textContent).toBe('shield');
    expect(art.getAttribute('data-selected')).toBe('true');
    expect(radios()[0].querySelector('.art')?.getAttribute('data-selected')).toBe('false');
    expect(radios()[0].querySelector('.preview')?.getAttribute('aria-hidden')).toBe('true');
  });

  it('marks the selected radio with aria-checked and a non-colour check', () => {
    const { radios } = setup();
    expect(radios().map(radio => radio.getAttribute('aria-checked'))).toEqual([
      'false',
      'true',
      'false',
      'false',
    ]);
    expect(radios()[1].querySelector('.check')).toBeTruthy();
    expect(radios()[0].querySelector('.check')).toBeNull();
  });

  it('has a single tab stop on the selected option', () => {
    const { radios } = setup();
    expect(radios().map(radio => radio.tabIndex)).toEqual([-1, 0, -1, -1]);
  });

  it('falls back to the first enabled option as tab stop when nothing is selected', () => {
    const fixture = TestBed.createComponent(GenericIconPicker);
    fixture.componentRef.setInput('label', 'Icons');
    fixture.componentRef.setInput('options', OPTIONS);
    fixture.detectChanges();
    const radios = fixture.nativeElement.querySelectorAll('[role=radio]');
    expect(radios[0].tabIndex).toBe(0);
    expect(fixture.componentInstance.value()).toBe('');
  });

  it('selects on click and writes the model', () => {
    const { fixture, radios } = setup();
    radios()[3].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('crown');
    expect(radios()[3].getAttribute('aria-checked')).toBe('true');
  });

  it('moves selection and focus with arrows, wrapping and skipping disabled options', () => {
    const { fixture, radios, key } = setup();
    key(1, 'ArrowRight');
    expect(fixture.componentInstance.value()).toBe('crown');
    expect(document.activeElement).toBe(radios()[3]);
    key(3, 'ArrowRight');
    expect(fixture.componentInstance.value()).toBe('sword');
    key(0, 'ArrowLeft');
    expect(fixture.componentInstance.value()).toBe('crown');
    key(3, 'ArrowUp');
    expect(fixture.componentInstance.value()).toBe('shield');
    key(1, 'Home');
    expect(fixture.componentInstance.value()).toBe('sword');
    key(0, 'End');
    expect(fixture.componentInstance.value()).toBe('crown');
  });

  it('moves to the neighbour enabled option when the focus sits on a disabled one', () => {
    // A click leaves the focus on a disabled (aria-disabled) button: arrows go from there.
    const { fixture, radios, key } = setup();
    radios()[2].focus();
    key(2, 'ArrowRight');
    expect(fixture.componentInstance.value()).toBe('crown');
    expect(document.activeElement).toBe(radios()[3]);
    radios()[2].focus();
    key(2, 'ArrowLeft');
    expect(fixture.componentInstance.value()).toBe('shield');
    expect(document.activeElement).toBe(radios()[1]);
    key(2, 'ArrowDown');
    expect(fixture.componentInstance.value()).toBe('crown');
    key(2, 'ArrowUp');
    expect(fixture.componentInstance.value()).toBe('shield');
  });

  it('never selects a disabled option', () => {
    const { fixture, radios } = setup();
    expect(radios()[2].getAttribute('aria-disabled')).toBe('true');
    radios()[2].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('shield');
  });

  it('draws the label as text when no preview is projected', () => {
    const fixture = TestBed.createComponent(GenericIconPicker);
    fixture.componentRef.setInput('label', 'Icons');
    fixture.componentRef.setInput('options', OPTIONS);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.fallback')?.textContent).toBe('Sword');
  });

  it('ignores clicks and keys when the whole picker is disabled', () => {
    const fixture = TestBed.createComponent(GenericIconPicker);
    fixture.componentRef.setInput('label', 'Icons');
    fixture.componentRef.setInput('options', OPTIONS);
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();
    const radios = fixture.nativeElement.querySelectorAll('[role=radio]');
    radios[0].click();
    radios[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('');
    expect(radios[0].getAttribute('aria-disabled')).toBe('true');
  });

  it('ignores arrow keys when every option is individually disabled', () => {
    const fixture = TestBed.createComponent(GenericIconPicker);
    fixture.componentRef.setInput('label', 'Icons');
    fixture.componentRef.setInput('options', [{ value: 'a', label: 'A', disabled: true }]);
    fixture.detectChanges();
    const radio = fixture.nativeElement.querySelector('[role=radio]') as HTMLButtonElement;
    radio.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('');
  });
});
