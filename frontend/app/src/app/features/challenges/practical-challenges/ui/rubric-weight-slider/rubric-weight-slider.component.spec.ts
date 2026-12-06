import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { RubricWeightSliderComponent } from './rubric-weight-slider.component';

describe('RubricWeightSliderComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ providers: [provideSpanishI18n()] }));

  interface Rendered {
    slider: RubricWeightSliderComponent;
    emitted: number[];
    root: HTMLElement;
  }

  const create = (value: number, disabled = false): Rendered => {
    const fixture = TestBed.createComponent(RubricWeightSliderComponent);
    fixture.componentRef.setInput('label', 'Correctness');
    fixture.componentRef.setInput('description', 'How much passing the tests weighs.');
    fixture.componentRef.setInput('value', value);
    fixture.componentRef.setInput('disabled', disabled);
    const emitted: number[] = [];
    fixture.componentInstance.valueChange.subscribe(next => emitted.push(next));
    fixture.detectChanges();
    return {
      slider: fixture.componentInstance,
      emitted,
      root: fixture.nativeElement as HTMLElement,
    };
  };
  const key = (name: string): KeyboardEvent =>
    new KeyboardEvent('keydown', { key: name, cancelable: true });

  it('writes the stepper value with the separators of the active language', () => {
    const fixture = TestBed.createComponent(RubricWeightSliderComponent);
    fixture.componentRef.setInput('label', 'Correctness');
    fixture.componentRef.setInput('layout', 'stepper');
    fixture.componentRef.setInput('value', 90.91);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('90,91');
  });

  it('draws the compact track only when the size is sm', () => {
    const fixture = TestBed.createComponent(RubricWeightSliderComponent);
    fixture.componentRef.setInput('label', 'Correctness');
    fixture.componentRef.setInput('value', 50);
    fixture.detectChanges();
    const track = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector('.track');
    expect(track()?.classList.contains('track-sm')).toBe(false);
    fixture.componentRef.setInput('size', 'sm');
    fixture.detectChanges();
    expect(track()?.classList.contains('track-sm')).toBe(true);
  });

  it('exposes the weight as an accessible slider with the name shown once', () => {
    const { root } = create(50);
    const track = root.querySelector('[role="slider"]');

    expect(track?.getAttribute('aria-valuenow')).toBe('50');
    expect(track?.getAttribute('aria-valuemin')).toBe('0');
    expect(track?.getAttribute('aria-valuemax')).toBe('100');
    expect(track?.getAttribute('tabindex')).toBe('0');
    expect(root.textContent).toContain('50%');
    expect(root.textContent?.match(/Correctness/g)?.length).toBe(1);
  });

  it('moves in steps of 5 with the arrow keys and jumps with Home and End', () => {
    const { slider, emitted } = create(50);

    slider.onKeydown(key('ArrowRight'));
    slider.onKeydown(key('ArrowLeft'));
    slider.onKeydown(key('Home'));
    slider.onKeydown(key('End'));

    expect(emitted).toEqual([55, 45, 0, 100]);
  });

  it('rounds an off-step value to the next step in the arrow direction', () => {
    const { slider, emitted } = create(34);

    slider.onKeydown(key('ArrowRight'));
    slider.onKeydown(key('ArrowLeft'));

    expect(emitted).toEqual([35, 30]);
  });

  it('does not emit past the ends or while read-only', () => {
    const atEnd = create(100);
    atEnd.slider.onKeydown(key('ArrowRight'));
    const readOnly = create(25, true);
    readOnly.slider.onKeydown(key('ArrowRight'));

    expect(atEnd.emitted).toEqual([]);
    expect(readOnly.emitted).toEqual([]);
    expect(readOnly.root.querySelector('[role="slider"]')?.getAttribute('tabindex')).toBeNull();
  });

  it('announces the read-only state with aria-readonly only while locked', () => {
    const editable = create(25);
    const locked = create(25, true);

    const editableTrack = editable.root.querySelector('[role="slider"]');
    const lockedTrack = locked.root.querySelector('[role="slider"]');

    expect(editableTrack?.getAttribute('aria-readonly')).toBeNull();
    expect(lockedTrack?.getAttribute('aria-readonly')).toBe('true');
    expect(lockedTrack?.getAttribute('aria-disabled')).toBe('true');
  });

  describe('stepper layout', () => {
    const createStepper = (value: number, disabled = false): Rendered => {
      const fixture = TestBed.createComponent(RubricWeightSliderComponent);
      fixture.componentRef.setInput('label', 'Correctness');
      fixture.componentRef.setInput('layout', 'stepper');
      fixture.componentRef.setInput('downLabel', 'Bajar el peso de Correctness');
      fixture.componentRef.setInput('upLabel', 'Subir el peso de Correctness');
      fixture.componentRef.setInput('value', value);
      fixture.componentRef.setInput('share', 33);
      fixture.componentRef.setInput('disabled', disabled);
      const emitted: number[] = [];
      fixture.componentInstance.valueChange.subscribe(next => emitted.push(next));
      fixture.detectChanges();
      return {
        slider: fixture.componentInstance,
        emitted,
        root: fixture.nativeElement as HTMLElement,
      };
    };

    it('moves the weight 5 points with the buttons and shows the resulting share', () => {
      const { root, emitted } = createStepper(50);

      root.querySelector<HTMLButtonElement>('[aria-label="Subir el peso de Correctness"]')?.click();
      root.querySelector<HTMLButtonElement>('[aria-label="Bajar el peso de Correctness"]')?.click();

      expect(emitted).toEqual([55, 45]);
      expect(root.querySelector('[role="slider"]')?.textContent).toContain('33');
    });

    it('locks both buttons when read-only and at the ends of the range', () => {
      const locked = createStepper(50, true).root;
      const atEnd = createStepper(100).root;

      expect(locked.querySelectorAll<HTMLButtonElement>('button')[0].disabled).toBe(true);
      expect(atEnd.querySelectorAll<HTMLButtonElement>('button')[1].disabled).toBe(true);
    });
  });

  describe('field layout', () => {
    const createField = (value: number, disabled = false): Rendered => {
      const fixture = TestBed.createComponent(RubricWeightSliderComponent);
      fixture.componentRef.setInput('label', 'Correctness');
      fixture.componentRef.setInput('layout', 'field');
      fixture.componentRef.setInput('value', value);
      fixture.componentRef.setInput('disabled', disabled);
      const emitted: number[] = [];
      fixture.componentInstance.valueChange.subscribe(next => emitted.push(next));
      fixture.detectChanges();
      return {
        slider: fixture.componentInstance,
        emitted,
        root: fixture.nativeElement as HTMLElement,
      };
    };

    it('draws the bar and a box with the exact weight, and no minus or plus buttons', () => {
      const { root } = createField(37.5);

      expect(root.querySelector('[role="slider"]')?.getAttribute('aria-valuenow')).toBe('37.5');
      expect(root.querySelector<HTMLInputElement>('input[type="number"]')?.value).toBe('37.5');
      expect(root.querySelector('button')).toBeNull();
    });

    it('moves one point per arrow key instead of five', () => {
      const { root, emitted } = createField(50);
      const track = root.querySelector('[role="slider"]')!;

      track.dispatchEvent(key('ArrowRight'));
      track.dispatchEvent(key('ArrowLeft'));

      expect(emitted).toEqual([51, 49]);
    });

    it('takes any typed weight, with a comma or a point, kept to two decimals', () => {
      const { slider, emitted } = createField(50);

      slider.onTyped('33');
      slider.onTyped('12,5');
      slider.onTyped('7.256');

      expect(emitted).toEqual([33, 12.5, 7.26]);
    });

    it('keeps a typed weight inside 0 to 100 and ignores an empty or unreadable box', () => {
      const { slider, emitted } = createField(50);

      slider.onTyped('150');
      slider.onTyped('-4');
      slider.onTyped('');
      slider.onTyped('abc');

      expect(emitted).toEqual([100, 0]);
    });

    it('ignores typing when read-only', () => {
      const { slider, emitted } = createField(50, true);

      slider.onTyped('20');

      expect(emitted).toEqual([]);
    });
  });
});
