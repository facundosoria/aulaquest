import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { LaunchConnectedComponent } from './launch-connected.component';

describe('LaunchConnectedComponent', () => {
  let fixture: ComponentFixture<LaunchConnectedComponent>;

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [LaunchConnectedComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(LaunchConnectedComponent);
    fixture.componentRef.setInput('canRequest', true);
    fixture.detectChanges();
  });

  it('shows the connected title and the three next steps', () => {
    expect(root().querySelector('.conn-hero')?.getAttribute('role')).toBe('status');
    expect(root().querySelectorAll('.next-card')).toHaveLength(3);
  });

  it('asks for another code when the app was closed', () => {
    let asked = 0;
    fixture.componentInstance.requestAnother.subscribe(() => (asked += 1));

    root().querySelector<HTMLButtonElement>('[data-testid="request-command"] button')?.click();

    expect(asked).toBe(1);
  });

  it('cannot ask for another code while the request is not allowed', () => {
    fixture.componentRef.setInput('canRequest', false);
    fixture.detectChanges();

    expect(
      root().querySelector<HTMLButtonElement>('[data-testid="request-command"] button')?.disabled,
    ).toBe(true);
  });
});
