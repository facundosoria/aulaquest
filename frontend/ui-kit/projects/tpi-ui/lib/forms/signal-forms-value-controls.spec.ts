import { Component, Type, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { disabled, form, FormField } from '@angular/forms/signals';
import { describe, expect, it } from 'vitest';
import { GenericChipSelect } from '../chip-select/chip-select';
import { GenericColorField } from '../color-field/color-field';
import { GenericCombobox } from '../combobox/combobox';
import { GenericFilterChips } from '../filter-chips/filter-chips';
import { GenericIconPicker } from '../icon-picker/icon-picker';
import { GenericMarkdownEditor } from '../markdown-editor/markdown-editor';
import { GenericMentionInput } from '../mention-input/mention-input';
import { GenericMultipleChoice } from '../multiple-choice/multiple-choice';
import { GenericOptionCards } from '../option-cards/option-cards';
import { GenericOtpInput } from '../otp-input/otp-input';
import { GenericPalettePicker } from '../palette-picker/palette-picker';
import { GenericSearchField } from '../search-field/search-field';
import { GenericSegmented } from '../segmented/segmented';
import { GenericSlider } from '../slider/slider';
import { GenericStarRating } from '../star-rating/star-rating';
import { GenericSwitch } from '../switch/switch';
import { GenericTagInput } from '../tag-input/tag-input';

@Component({
  imports: [
    FormField,
    GenericSwitch,
    GenericSegmented,
    GenericChipSelect,
    GenericTagInput,
    GenericColorField,
    GenericOtpInput,
    GenericSearchField,
    GenericMentionInput,
    GenericMarkdownEditor,
    GenericMultipleChoice,
    GenericOptionCards,
    GenericStarRating,
    GenericSlider,
    GenericCombobox,
    GenericIconPicker,
    GenericPalettePicker,
    GenericFilterChips,
  ],
  template: `
    <generic-switch label="Switch" [formField]="f.on" />
    <generic-segmented
      label="Segmented"
      [options]="[
        { value: 'a', label: 'A' },
        { value: 'b', label: 'B' },
      ]"
      [formField]="f.seg"
    />
    <generic-chip-select
      ariaLabel="Chip"
      [options]="[
        { value: 'a', label: 'A' },
        { value: 'b', label: 'B' },
      ]"
      [formField]="f.chip"
    />
    <generic-tag-input label="Tags" [formField]="f.tags" />
    <generic-color-field label="Color" [formField]="f.color" />
    <generic-otp-input [formField]="f.otp" />
    <generic-search-field [formField]="f.query" />
    <generic-mention-input [formField]="f.mention" />
    <generic-markdown-editor label="Body" [formField]="f.body" />
    <generic-multiple-choice
      question="Pick"
      [options]="[
        { id: 'x', label: 'X' },
        { id: 'y', label: 'Y' },
      ]"
      [formField]="f.choice"
    />
    <generic-option-cards
      label="Cards"
      [options]="[
        { value: 'a', title: 'A' },
        { value: 'b', title: 'B' },
      ]"
      [formField]="f.card"
    />
    <generic-star-rating label="Rating" [formField]="f.stars" />
    <generic-slider label="Volume" [formField]="f.volume" />
    <generic-combobox
      label="Combo"
      [options]="[
        { value: 'a', label: 'A' },
        { value: 'b', label: 'B' },
      ]"
      [formField]="f.combo"
    />
    <generic-icon-picker label="Icon" [formField]="f.icon" />
    <generic-palette-picker ariaLabel="Palette" [formField]="f.palette" />
    <generic-filter-chips
      label="Filters"
      [multiple]="true"
      [options]="[
        { value: 'a', label: 'A' },
        { value: 'b', label: 'B' },
      ]"
      [formField]="f.filters"
    />
  `,
})
class Host {
  readonly model = signal({
    on: true,
    seg: 'a',
    chip: 'a',
    tags: ['one'],
    color: '#112233',
    otp: '12',
    query: 'abc',
    mention: 'hi',
    body: '# Title',
    choice: 'x' as string | null,
    card: 'a',
    stars: 2,
    volume: 20,
    combo: 'a',
    icon: '',
    palette: 'ocean',
    filters: ['a'],
  });
  readonly locked = signal(false);
  readonly f = form(this.model, path => {
    for (const field of [
      path.on,
      path.seg,
      path.chip,
      path.tags,
      path.color,
      path.otp,
      path.query,
      path.mention,
      path.body,
      path.choice,
      path.card,
      path.volume,
      path.combo,
      path.filters,
    ]) {
      disabled(field as never, () => this.locked());
    }
  });
}

interface ValueControl {
  readonly type: Type<unknown>;
  readonly key: string;
  /** The model signal of the component, `value` or `checked`. */
  readonly prop: 'value' | 'checked';
  readonly initial: unknown;
  readonly next: unknown;
  readonly disables: boolean;
}

const CONTROLS: readonly ValueControl[] = [
  { type: GenericSwitch, key: 'on', prop: 'checked', initial: true, next: false, disables: true },
  { type: GenericSegmented, key: 'seg', prop: 'value', initial: 'a', next: 'b', disables: true },
  { type: GenericChipSelect, key: 'chip', prop: 'value', initial: 'a', next: 'b', disables: true },
  {
    type: GenericTagInput,
    key: 'tags',
    prop: 'value',
    initial: ['one'],
    next: ['one', 'two'],
    disables: true,
  },
  {
    type: GenericColorField,
    key: 'color',
    prop: 'value',
    initial: '#112233',
    next: '#445566',
    disables: true,
  },
  { type: GenericOtpInput, key: 'otp', prop: 'value', initial: '12', next: '1234', disables: true },
  {
    type: GenericSearchField,
    key: 'query',
    prop: 'value',
    initial: 'abc',
    next: 'abcd',
    disables: true,
  },
  {
    type: GenericMentionInput,
    key: 'mention',
    prop: 'value',
    initial: 'hi',
    next: 'hi there',
    disables: true,
  },
  {
    type: GenericMarkdownEditor,
    key: 'body',
    prop: 'value',
    initial: '# Title',
    next: '# Other',
    disables: true,
  },
  {
    type: GenericMultipleChoice,
    key: 'choice',
    prop: 'value',
    initial: 'x',
    next: 'y',
    disables: true,
  },
  {
    type: GenericOptionCards,
    key: 'card',
    prop: 'value',
    initial: 'a',
    next: 'b',
    disables: true,
  },
  { type: GenericStarRating, key: 'stars', prop: 'value', initial: 2, next: 4, disables: false },
  { type: GenericSlider, key: 'volume', prop: 'value', initial: 20, next: 60, disables: true },
  { type: GenericCombobox, key: 'combo', prop: 'value', initial: 'a', next: 'b', disables: true },
  {
    type: GenericIconPicker,
    key: 'icon',
    prop: 'value',
    initial: '',
    next: 'star',
    disables: false,
  },
  {
    type: GenericPalettePicker,
    key: 'palette',
    prop: 'value',
    initial: 'ocean',
    next: 'forest',
    disables: false,
  },
  {
    type: GenericFilterChips,
    key: 'filters',
    prop: 'value',
    initial: ['a'],
    next: ['a', 'b'],
    disables: true,
  },
];

interface ModelLike {
  (): unknown;
  set(value: unknown): void;
}
interface Instance {
  [key: string]: unknown;
  touch: { subscribe(fn: () => void): unknown };
  disabled?: () => boolean;
}

describe('Signal Forms: remaining value controls', () => {
  function setup() {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const host = fixture.componentInstance;
    const instance = (type: Type<unknown>) => {
      const debug = fixture.debugElement.query(By.directive(type));
      return { debug, component: debug.componentInstance as Instance };
    };
    return { fixture, host, instance };
  }

  const field = (host: Host, key: string) =>
    (host.f as unknown as Record<string, () => { value: ModelLike; touched(): boolean }>)[key]();

  for (const control of CONTROLS) {
    describe(control.type.name, () => {
      it('receives the form value', () => {
        const { host, instance } = setup();
        const model = instance(control.type).component[control.prop] as ModelLike;
        expect(model()).toEqual(control.initial);
        field(host, control.key).value.set(control.next);
        expect(field(host, control.key).value()).toEqual(control.next);
      });

      it('writes its value back into the form', () => {
        const { fixture, host, instance } = setup();
        (instance(control.type).component[control.prop] as ModelLike).set(control.next);
        fixture.detectChanges();
        expect(field(host, control.key).value()).toEqual(control.next);
      });

      it('marks the field as touched when focus leaves it', () => {
        const { fixture, host, instance } = setup();
        const { debug } = instance(control.type);
        expect(field(host, control.key).touched()).toBe(false);
        debug.nativeElement.dispatchEvent(
          new FocusEvent('focusout', { bubbles: true, relatedTarget: null }),
        );
        fixture.detectChanges();
        expect(field(host, control.key).touched()).toBe(true);
      });

      it('does not touch the field while focus stays inside it', () => {
        const { fixture, host, instance } = setup();
        const { debug } = instance(control.type);
        debug.nativeElement.dispatchEvent(
          new FocusEvent('focusout', { bubbles: true, relatedTarget: debug.nativeElement }),
        );
        fixture.detectChanges();
        expect(field(host, control.key).touched()).toBe(false);
      });

      if (control.disables) {
        it('is disabled by a form rule', () => {
          const { fixture, host, instance } = setup();
          host.locked.set(true);
          fixture.detectChanges();
          expect(instance(control.type).component.disabled?.()).toBe(true);
        });
      }
    });
  }

  it('lets the star rating read a missing max as five stars', () => {
    const fixture = TestBed.createComponent(GenericStarRating);
    fixture.componentRef.setInput('max', undefined);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).getAttribute('aria-valuemax')).toBe('5');
  });
});
