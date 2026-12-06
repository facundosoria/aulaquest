import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { NumberStepperComponent } from './number-stepper.component';

describe('NumberStepperComponent', () => {
  let fixture: ComponentFixture<NumberStepperComponent>;
  let component: NumberStepperComponent;

  async function setup(kind: 'attempts' | 'time' | 'number'): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [NumberStepperComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(NumberStepperComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', kind);
    fixture.detectChanges();
  }

  it('clamps attempts to 0..99', async () => {
    await setup('attempts');
    const input = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[type=number]',
    )!;
    input.value = '105';
    input.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
    expect(component.value()).toBe(99);
    input.value = '0';
    input.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
    expect(component.value()).toBe(0);
  });

  it('preserves an empty time as null and clamps at 10080', async () => {
    await setup('time');
    const input = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[type=number]',
    )!;
    expect(input.placeholder).toBe('Sin límite');
    expect(component.value()).toBeNull();
    input.value = '12000';
    input.dispatchEvent(new Event('input', { bubbles: true }));
    expect(component.value()).toBe(10080);
    input.value = '';
    input.dispatchEvent(new Event('input', { bubbles: true }));
    expect(component.value()).toBeNull();
  });

  it('clamps and updates attempts value', async () => {
    await setup('attempts');
    const root = fixture.nativeElement as HTMLElement;
    const input = root.querySelector<HTMLInputElement>('input[type=number]')!;
    input.value = '4';
    input.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
    expect(component.value()).toBe(4);
  });
});
