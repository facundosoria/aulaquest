import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { GenericTextarea } from '@2026-p4-fe/ui';

import { AutoGrowTextareaDirective } from './auto-grow-textarea.directive';

@Component({
  imports: [GenericTextarea, AutoGrowTextareaDirective],
  template: `
    <generic-textarea
      appAutoGrow
      label="Motivo"
      resize="none"
      [rows]="3"
      [maxLength]="500"
      [(value)]="text"
    />
  `,
})
class HostComponent {
  readonly text = signal('');
}

/**
 * The test runner does no layout (every box measures zero), so the sizes are given to the field:
 * what the directive does with them is what is checked here. The real height is seen in the app.
 */
function measure(area: HTMLTextAreaElement, sizes: { content: number; box: number }): void {
  Object.defineProperty(area, 'scrollHeight', { configurable: true, get: () => sizes.content });
  Object.defineProperty(area, 'clientHeight', { configurable: true, get: () => sizes.box - 2 });
  Object.defineProperty(area, 'offsetHeight', { configurable: true, get: () => sizes.box });
}

describe('AutoGrowTextareaDirective', () => {
  let fixture: ComponentFixture<HostComponent>;

  const area = (): HTMLTextAreaElement =>
    (fixture.nativeElement as HTMLElement).querySelector('textarea')!;

  const settle = async (): Promise<void> => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  };

  beforeEach(async () => {
    TestBed.configureTestingModule({ imports: [HostComponent] });
    fixture = TestBed.createComponent(HostComponent);
    await settle();
  });

  afterEach(() => fixture.destroy());

  it('hidesTheScrollBar_theFieldGrowsInsteadOfScrolling', () => {
    expect(area().style.overflowY).toBe('hidden');
    expect(area().getAttribute('rows')).toBe('3');
  });

  it('growsToTheHeightOfTheTextPlusItsBorders', async () => {
    measure(area(), { content: 180, box: 62 });

    fixture.componentInstance.text.set('S'.repeat(500));
    await settle();

    // 180 of content and 2 of borders (62 box - 60 inner): nothing is left to scroll to.
    expect(area().style.height).toBe('182px');
  });

  it('followsTheTextWhenItIsDeleted', async () => {
    measure(area(), { content: 180, box: 62 });
    fixture.componentInstance.text.set('S'.repeat(500));
    await settle();

    measure(area(), { content: 60, box: 62 });
    fixture.componentInstance.text.set('');
    await settle();

    expect(area().style.height).toBe('62px');
  });

  it('keepsTheScrollOfTheContainerWhileItMeasures', async () => {
    // The container is the body of the document, which the whole test process shares: the
    // stand-in for its scroll position is removed at the end so no later spec inherits it.
    const container = (fixture.nativeElement as HTMLElement).parentElement!;
    let top = 120;
    Object.defineProperty(container, 'scrollTop', {
      configurable: true,
      get: () => top,
      set: (value: number) => (top = value),
    });
    try {
      // The page gets shorter while the field is collapsed: the browser clamps the scroll to 0.
      const style = area().style;
      let height = '';
      Object.defineProperty(style, 'height', {
        configurable: true,
        get: () => height,
        set: (value: string) => {
          height = value;
          if (value === 'auto') top = 0;
        },
      });
      measure(area(), { content: 180, box: 62 });

      fixture.componentInstance.text.set('S'.repeat(500));
      await settle();

      expect(top).toBe(120);
    } finally {
      Reflect.deleteProperty(container, 'scrollTop');
    }
  });

  it('leavesTheHeightToTheStylesheetWhileTheFieldIsHidden', async () => {
    measure(area(), { content: 0, box: 0 });

    fixture.componentInstance.text.set('hola');
    await settle();

    expect(area().style.height).toBe('');
  });
});
