import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { CopilotPhaseView } from './copilot-journey';
import { CopilotPhaseBarComponent } from './copilot-phase-bar.component';

const phases = (done: number): readonly CopilotPhaseView[] => [
  {
    key: 'define',
    done,
    total: 4,
    complete: false,
    current: true,
    locked: false,
    segments: ['current', 'pending', 'pending', 'pending'],
  },
  {
    key: 'trials',
    done: 0,
    total: 2,
    complete: false,
    current: false,
    locked: true,
    segments: ['pending', 'pending'],
  },
  {
    key: 'review',
    done: 0,
    total: 1,
    complete: false,
    current: false,
    locked: true,
    segments: ['pending'],
  },
];

describe('CopilotPhaseBarComponent', () => {
  let fixture: ComponentFixture<CopilotPhaseBarComponent>;
  let scrollIntoView: ReturnType<typeof vi.fn>;
  let originalScrollIntoView: PropertyDescriptor | undefined;

  beforeEach(() => {
    originalScrollIntoView = Object.getOwnPropertyDescriptor(
      HTMLElement.prototype,
      'scrollIntoView',
    );
  });

  afterEach(() => {
    if (originalScrollIntoView) {
      Object.defineProperty(HTMLElement.prototype, 'scrollIntoView', originalScrollIntoView);
    } else {
      Reflect.deleteProperty(HTMLElement.prototype, 'scrollIntoView');
    }
  });

  async function render(): Promise<void> {
    scrollIntoView = vi.fn();
    Object.defineProperty(HTMLElement.prototype, 'scrollIntoView', {
      configurable: true,
      value: scrollIntoView,
    });
    TestBed.configureTestingModule({
      imports: [CopilotPhaseBarComponent],
      providers: [provideFakeI18n()],
    });
    fixture = TestBed.createComponent(CopilotPhaseBarComponent);
    fixture.componentRef.setInput('phases', phases(0));
    fixture.detectChanges();
    await fixture.whenStable();
  }

  it('scrolls the current phase on entry, but not when only its progress changes', async () => {
    await render();
    expect(scrollIntoView).toHaveBeenCalledTimes(1);

    fixture.componentRef.setInput('phases', phases(1));
    fixture.detectChanges();
    await fixture.whenStable();

    expect(scrollIntoView).toHaveBeenCalledTimes(1);
  });
});
