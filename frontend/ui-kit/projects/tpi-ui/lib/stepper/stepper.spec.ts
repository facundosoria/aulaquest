import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericStep, GenericStepper } from './stepper';

describe('GenericStepper', () => {
  it('marks the active step and emits enabled step clicks only', () => {
    const fixture = TestBed.createComponent(GenericStepper);
    const steps: GenericStep[] = [
      { id: 'one', label: 'One' },
      { id: 'two', label: 'Two' },
      { id: 'three', label: 'Three', locked: true },
    ];
    fixture.componentRef.setInput('steps', steps);
    fixture.componentRef.setInput('currentIndex', 1);
    fixture.detectChanges();
    const nodes = fixture.nativeElement.querySelectorAll(
      '.tpi-wizard-step',
    ) as NodeListOf<HTMLElement>;
    expect(nodes[0].classList.contains('tpi-completed')).toBe(true);
    expect(nodes[1].getAttribute('aria-current')).toBe('step');
    expect(nodes[1].querySelector('button')?.getAttribute('aria-label')).toBe('Two');
    expect(nodes[2].querySelector('button')?.disabled).toBe(true);
    const clicked = vi.fn();
    fixture.componentInstance.stepClick.subscribe(clicked);
    (nodes[0].querySelector('button') as HTMLButtonElement).click();
    expect(clicked).toHaveBeenCalledWith({ step: steps[0], index: 0 });
  });

  it('keeps every step label in the accessible name', () => {
    const fixture = TestBed.createComponent(GenericStepper);
    const steps: GenericStep[] = [
      { id: 'one', label: 'One' },
      { id: 'two', label: 'Two' },
      { id: 'three', label: 'Three' },
    ];
    fixture.componentRef.setInput('steps', steps);
    fixture.detectChanges();

    const buttons = fixture.nativeElement.querySelectorAll(
      '.tpi-step-btn',
    ) as NodeListOf<HTMLButtonElement>;
    expect([...buttons].map(button => button.getAttribute('aria-label'))).toEqual([
      'One',
      'Two',
      'Three',
    ]);
  });

  it('renders step description with aria-describedby in vertical orientation', () => {
    const fixture = TestBed.createComponent(GenericStepper);
    const steps: GenericStep[] = [
      { id: 'step-1', label: 'Consigna', description: 'Qué debe resolver' },
      { id: 'step-2', label: 'Tablas', description: 'Con qué va a trabajar' },
      { id: 'step-3', label: 'Sin descripción' },
    ];
    fixture.componentRef.setInput('steps', steps);
    fixture.componentRef.setInput('orientation', 'vertical');
    fixture.detectChanges();

    const buttons = fixture.nativeElement.querySelectorAll(
      '.tpi-step-btn',
    ) as NodeListOf<HTMLButtonElement>;
    expect(buttons.length).toBe(3);

    const desc1 = buttons[0].querySelector('.tpi-step-desc') as HTMLElement;
    expect(desc1).toBeTruthy();
    expect(desc1.textContent?.trim()).toBe('Qué debe resolver');
    expect(buttons[0].getAttribute('aria-describedby')).toBe(desc1.id);

    const desc2 = buttons[1].querySelector('.tpi-step-desc') as HTMLElement;
    expect(desc2).toBeTruthy();
    expect(buttons[1].getAttribute('aria-describedby')).toBe(desc2.id);

    expect(buttons[2].querySelector('.tpi-step-desc')).toBeNull();
    expect(buttons[2].getAttribute('aria-describedby')).toBeNull();
  });

  it('omits aria-describedby on horizontal orientation', () => {
    const fixture = TestBed.createComponent(GenericStepper);
    const steps: GenericStep[] = [
      { id: 'step-1', label: 'Consigna', description: 'Qué debe resolver' },
    ];
    fixture.componentRef.setInput('steps', steps);
    fixture.componentRef.setInput('orientation', 'horizontal');
    fixture.detectChanges();

    const button = fixture.nativeElement.querySelector('.tpi-step-btn') as HTMLButtonElement;
    expect(button.getAttribute('aria-describedby')).toBeNull();
  });

  it('renders steps as plain text without buttons when readonly', () => {
    const fixture = TestBed.createComponent(GenericStepper);
    fixture.componentRef.setInput('steps', [
      { id: 'one', label: 'Pedir' },
      { id: 'two', label: 'Revisar' },
    ] satisfies GenericStep[]);
    fixture.componentRef.setInput('currentIndex', 1);
    fixture.componentRef.setInput('readonly', true);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('button')).toBeNull();
    expect(el.querySelector('[tabindex]')).toBeNull();
    expect(el.textContent).toContain('Pedir');
    expect(el.querySelectorAll('.tpi-wizard-step')[1].getAttribute('aria-current')).toBe('step');

    const clicked = vi.fn();
    fixture.componentInstance.stepClick.subscribe(clicked);
    (el.querySelector('.tpi-step-btn') as HTMLElement).click();
    expect(clicked).not.toHaveBeenCalled();
  });

  it('defaults to default density and auto labels', () => {
    const fixture = TestBed.createComponent(GenericStepper);
    fixture.componentRef.setInput('steps', [
      { id: 'one', label: 'One' },
      { id: 'two', label: 'Two' },
    ]);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    const ol = el.querySelector('ol')!;
    expect(el.classList.contains('density-compact')).toBe(false);
    expect(el.classList.contains('labels-always')).toBe(false);
    expect(ol.className).not.toMatch(/density-|labels-/);
  });

  it('supports compact density and always labels', () => {
    const fixture = TestBed.createComponent(GenericStepper);
    fixture.componentRef.setInput('steps', [
      { id: 'code', label: 'Code' },
      { id: 'answer', label: 'Answer' },
    ]);
    fixture.componentRef.setInput('density', 'compact');
    fixture.componentRef.setInput('labels', 'always');
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    const ol = el.querySelector('ol')!;
    expect(el.classList.contains('density-compact')).toBe(true);
    expect(el.classList.contains('labels-always')).toBe(true);
    expect(ol.className).not.toMatch(/density-|labels-/);
  });
});
