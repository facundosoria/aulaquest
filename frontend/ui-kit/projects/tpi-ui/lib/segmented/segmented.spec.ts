import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericSegmented } from './segmented';
import { GenericSegmentedOption } from './segmented.models';

const OPTIONS: GenericSegmentedOption[] = [
  { value: 'all', label: 'Todos', count: 12 },
  { value: 'open', label: 'Abiertos' },
  { value: 'closed', label: 'Cerrados', disabled: true },
];

describe('GenericSegmented', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericSegmented);
    fixture.componentRef.setInput('options', OPTIONS);
    fixture.componentRef.setInput('label', 'Filtro de estado');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const buttons: HTMLButtonElement[] = Array.from(
      fixture.nativeElement.querySelectorAll('button'),
    );
    return { fixture, buttons };
  }

  it('should expose the group label and one button per option', () => {
    const { fixture, buttons } = setup();
    expect(fixture.nativeElement.querySelector('[role="group"]').getAttribute('aria-label')).toBe(
      'Filtro de estado',
    );
    expect(buttons.length).toBe(3);
  });

  it('should mark only the selected option as pressed', () => {
    const { buttons } = setup({ value: 'open' });
    expect(buttons.map(b => b.getAttribute('aria-pressed'))).toEqual(['false', 'true', 'false']);
  });

  it('should render the count only for options that define it', () => {
    const { buttons } = setup();
    expect(buttons[0].querySelector('.tpi-num')?.textContent).toContain('12');
    expect(buttons[1].querySelector('.tpi-num')).toBeNull();
  });

  it('should update the value model on click and ignore disabled options', () => {
    const { fixture, buttons } = setup();
    buttons[1].click();
    expect(fixture.componentInstance.value()).toBe('open');
    expect(buttons[2].disabled).toBe(true);
  });

  it('should distribute options equally when fullWidth is enabled', () => {
    const { fixture } = setup({ fullWidth: true });
    const group = fixture.nativeElement.querySelector('.tpi-seg');
    expect(group.classList).toContain('tpi-full-width');
  });

  it('should center the labels of the stretched buttons when fullWidth is enabled', () => {
    const { buttons } = setup({ fullWidth: true });
    expect(getComputedStyle(buttons[0]).justifyContent).toBe('center');
  });

  it('should size every option equally when equalWidth is enabled', () => {
    const { fixture } = setup({ equalWidth: true });
    expect(fixture.nativeElement.querySelector('.tpi-seg').classList).toContain('tpi-equal-width');
  });

  it('should fill the whole width with equal options when fullWidth and equalWidth are combined', () => {
    const { fixture } = setup({ fullWidth: true, equalWidth: true });
    const group = fixture.nativeElement.querySelector('.tpi-seg');
    expect(group.classList).toContain('tpi-full-width');
    expect(group.classList).toContain('tpi-equal-width');
    expect(getComputedStyle(group).display).toBe('grid');
  });

  it('should apply the primary tone class and keep group semantics', () => {
    const { fixture, buttons } = setup({ selectedTone: 'primary', value: 'open' });
    const group = fixture.nativeElement.querySelector('.tpi-seg');
    expect(group.classList).toContain('tpi-seg-primary');
    expect(group.getAttribute('role')).toBe('group');
    expect(buttons[1].getAttribute('aria-pressed')).toBe('true');
  });

  it('should not apply the primary tone class by default', () => {
    const { fixture } = setup();
    expect(fixture.nativeElement.querySelector('.tpi-seg').classList).not.toContain(
      'tpi-seg-primary',
    );
  });

  describe('size', () => {
    it('should default to md without sm or control classes', () => {
      const { fixture } = setup();
      const group = fixture.nativeElement.querySelector('.tpi-seg') as HTMLElement;
      expect(fixture.componentInstance.size()).toBe('md');
      expect(group.classList).not.toContain('tpi-sm');
      expect(group.classList).not.toContain('tpi-seg-control');
    });

    it('should apply the sm class when size is sm', () => {
      const { fixture } = setup({ size: 'sm' });
      const group = fixture.nativeElement.querySelector('.tpi-seg') as HTMLElement;
      expect(group.classList).toContain('tpi-sm');
      expect(group.classList).not.toContain('tpi-seg-control');
    });

    it('should apply the control-height class and control height token when size is control', () => {
      const { fixture } = setup({ size: 'control' });
      const group = fixture.nativeElement.querySelector('.tpi-seg') as HTMLElement;
      expect(group.classList).toContain('tpi-seg-control');
      expect(group.classList).not.toContain('tpi-sm');
      expect(getComputedStyle(group).boxSizing).toBe('border-box');
      expect(getComputedStyle(group).height).toBe('var(--control-height, 38px)');
    });

    it('should keep selection, disabled state, and group semantics at control size', () => {
      const { fixture, buttons } = setup({ size: 'control', value: 'all' });
      buttons[1].click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('open');
      expect(buttons.map(b => b.getAttribute('aria-pressed'))).toEqual(['false', 'true', 'false']);
      expect(buttons[2].disabled).toBe(true);
      expect(fixture.nativeElement.querySelector('[role="group"]')).toBeTruthy();
    });

    it('should combine control size with fullWidth and equalWidth', () => {
      const { fixture } = setup({ size: 'control', fullWidth: true, equalWidth: true });
      const group = fixture.nativeElement.querySelector('.tpi-seg') as HTMLElement;
      expect(group.classList).toContain('tpi-seg-control');
      expect(group.classList).toContain('tpi-full-width');
      expect(group.classList).toContain('tpi-equal-width');
      expect(getComputedStyle(group).display).toBe('grid');
    });
  });
});
