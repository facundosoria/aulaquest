import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericFilterChips } from './filter-chips';

describe('GenericFilterChips', () => {
  function setup(multiple = false) {
    const fixture = TestBed.createComponent(GenericFilterChips);
    fixture.componentRef.setInput('label', 'Types');
    fixture.componentRef.setInput('multiple', multiple);
    fixture.componentRef.setInput('options', [
      { value: 'a', label: 'First', count: 0 },
      { value: 'b', label: 'Second' },
      { value: 'c', label: 'Locked', disabled: true },
    ]);
    fixture.detectChanges();
    return fixture;
  }

  it('uses accessible native buttons and replaces single selection', () => {
    const fixture = setup();
    const change = vi.fn();
    fixture.componentInstance.value.subscribe(change);
    const buttons: NodeListOf<HTMLButtonElement> = fixture.nativeElement.querySelectorAll('button');
    expect(buttons[0].textContent).toContain('(0)');
    buttons[0].click();
    buttons[1].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toEqual(['b']);
    expect(buttons[1].getAttribute('aria-pressed')).toBe('true');
    expect(change).toHaveBeenLastCalledWith(['b']);
    buttons[2].click();
    expect(fixture.componentInstance.value()).toEqual(['b']);
  });

  it('adds and removes values in multiple mode and respects group disabling', () => {
    const fixture = setup(true);
    const buttons: NodeListOf<HTMLButtonElement> = fixture.nativeElement.querySelectorAll('button');
    buttons[0].click();
    buttons[1].click();
    expect(fixture.componentInstance.value()).toEqual(['a', 'b']);
    buttons[0].click();
    expect(fixture.componentInstance.value()).toEqual(['b']);
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();
    buttons[0].click();
    expect(fixture.componentInstance.value()).toEqual(['b']);
  });

  it('normalizes multiple incoming values in single mode and when switching modes', () => {
    const fixture = setup(true);
    fixture.componentRef.setInput('value', ['a', 'b']);
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toEqual(['a', 'b']);
    fixture.componentRef.setInput('multiple', false);
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toEqual(['a']);
    fixture.componentRef.setInput('value', ['b', 'a']);
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toEqual(['b']);
  });

  describe('pill appearance', () => {
    function pill(inputs: Record<string, unknown> = {}) {
      const fixture = setup(true);
      fixture.componentRef.setInput('appearance', 'pill');
      for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
      fixture.componentInstance.value.set(['a']);
      fixture.detectChanges();
      return fixture;
    }

    it('should keep the filter look by default', () => {
      const fixture = setup();
      expect(fixture.nativeElement.classList).not.toContain('pill');
      expect(fixture.nativeElement.querySelector('generic-icon')).toBeNull();
    });

    it('should add the pill class and size class to the host', () => {
      const fixture = pill();
      expect(fixture.nativeElement.classList).toContain('pill');
      expect(fixture.nativeElement.classList).not.toContain('pill-sm');
      fixture.componentRef.setInput('size', 'sm');
      fixture.detectChanges();
      expect(fixture.nativeElement.classList).toContain('pill-sm');
    });

    it('should ignore size outside the pill appearance', () => {
      const fixture = setup();
      fixture.componentRef.setInput('size', 'sm');
      fixture.detectChanges();
      expect(fixture.nativeElement.classList).not.toContain('pill-sm');
    });

    it('should show a check only on selected chips, not by colour alone', () => {
      const fixture = pill();
      const buttons: NodeListOf<HTMLButtonElement> =
        fixture.nativeElement.querySelectorAll('button');
      expect(buttons[0].querySelector('generic-icon svg')?.getAttribute('aria-hidden')).toBe(
        'true',
      );
      expect(buttons[1].querySelector('generic-icon')).toBeNull();
    });

    it('should keep toggle semantics and independent selection', () => {
      const fixture = pill();
      const buttons: NodeListOf<HTMLButtonElement> =
        fixture.nativeElement.querySelectorAll('button');
      buttons[1].click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toEqual(['a', 'b']);
      expect(buttons[1].getAttribute('aria-pressed')).toBe('true');
      buttons[0].click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toEqual(['b']);
      expect(fixture.nativeElement.querySelector('[role="group"]').getAttribute('aria-label')).toBe(
        'Types',
      );
    });
  });
});
