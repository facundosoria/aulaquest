import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { GenericTooltip } from './tooltip';
import { TooltipCoordinator } from './tooltip-coordinator';

@Component({
  imports: [GenericTooltip],
  template: `
    <generic-tooltip text="Uno"><button type="button">A</button></generic-tooltip>
    <generic-tooltip text="Dos"><button type="button">B</button></generic-tooltip>
  `,
})
class PairHost {}

describe('TooltipCoordinator', () => {
  let fixture: ComponentFixture<PairHost>;
  const tips = () =>
    fixture.nativeElement.querySelectorAll('generic-tooltip') as NodeListOf<HTMLElement>;
  const visible = (i: number) =>
    (fixture.debugElement.children[i].componentInstance as GenericTooltip).visible();
  const setup = () => {
    fixture = TestBed.createComponent(PairHost);
    fixture.detectChanges();
  };
  const enter = (i: number) => {
    tips()[i].dispatchEvent(new MouseEvent('mouseenter'));
    fixture.detectChanges();
  };

  afterEach(() => {
    vi.useRealTimers();
    (document.activeElement as HTMLElement | null)?.blur();
  });

  it('closes the previous tooltip at once when another opens, without waiting for a timer', () => {
    vi.useFakeTimers();
    setup();
    enter(0);
    tips()[0].dispatchEvent(new MouseEvent('mouseleave', { relatedTarget: tips()[1] }));
    enter(1);
    expect(visible(0)).toBe(false);
    expect(visible(1)).toBe(true);
    vi.advanceTimersByTime(500);
    expect(visible(1)).toBe(true);
  });

  it('closes a hovered tooltip when another one takes focus', () => {
    setup();
    enter(0);
    (tips()[1].querySelector('button') as HTMLElement).focus();
    fixture.detectChanges();
    expect(visible(0)).toBe(false);
    expect(visible(1)).toBe(true);
  });

  it('restores a keyboard-focused tooltip and its aria-describedby when another hovered tooltip closes', () => {
    setup();
    const buttonA = tips()[0].querySelector('button') as HTMLElement;
    const tipA = fixture.debugElement.children[0].componentInstance as GenericTooltip;

    buttonA.focus();
    fixture.detectChanges();
    expect(visible(0)).toBe(true);
    expect(buttonA.getAttribute('aria-describedby')).toContain(tipA.tooltipId);

    // Moving the pointer over B hides A while keeping DOM focus on buttonA.
    enter(1);
    expect(visible(0)).toBe(false);
    expect(visible(1)).toBe(true);

    // Leaving B closes B and brings back A along with its aria-describedby.
    tips()[1].dispatchEvent(new MouseEvent('mouseleave'));
    fixture.detectChanges();
    expect(visible(1)).toBe(false);
    expect(visible(0)).toBe(true);
    expect(buttonA.getAttribute('aria-describedby')).toContain(tipA.tooltipId);
  });

  it('releases the active tooltip when it is destroyed', () => {
    setup();
    enter(0);
    const coordinator = TestBed.inject(TooltipCoordinator);
    const spy = vi.spyOn(coordinator, 'release');
    fixture.destroy();
    expect(spy).toHaveBeenCalled();
  });
});
