import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { pickableIconVariants } from '../../data-access/item-icon';
import { ItemIconPickerComponent, TINT_EMIT_MS } from './item-icon-picker.component';

/** The palette picker's handlers, reached as the template calls them. */
interface PickerHandlers {
  onTint(hex: string): void;
  selectVariant(option: string): void;
  shownColor(): string;
}

describe('ItemIconPickerComponent while a free colour is dragged', () => {
  let picker: ItemIconPickerComponent & PickerHandlers;
  let emitted: string[];

  beforeEach(async () => {
    vi.useFakeTimers();
    await TestBed.configureTestingModule({
      imports: [ItemIconPickerComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(ItemIconPickerComponent);
    fixture.componentRef.setInput('kind', 'ai-token');
    fixture.componentRef.setInput('variants', pickableIconVariants('AI_CREDITS'));
    fixture.componentRef.setInput('allowTint', true);
    fixture.detectChanges();
    picker = fixture.componentInstance as ItemIconPickerComponent & PickerHandlers;
    emitted = [];
    picker.variantSelect.subscribe(color => emitted.push(color));
  });

  afterEach(() => vi.useRealTimers());

  it('draws every colour at once but hands the form at most one per interval, and the last', () => {
    for (const hex of ['#ff0000', '#ee0000', '#dd0000', '#cc0000']) picker.onTint(hex);

    expect(picker.shownColor()).toBe('#cc0000');
    expect(emitted).toEqual(['#ff0000']);

    vi.advanceTimersByTime(TINT_EMIT_MS);
    expect(emitted).toEqual(['#ff0000', '#cc0000']);

    vi.advanceTimersByTime(TINT_EMIT_MS * 3);
    expect(emitted).toEqual(['#ff0000', '#cc0000']);
  });

  it('drops a pending colour when a kit palette is picked', () => {
    picker.onTint('#ff0000');
    picker.onTint('#00ff00');
    picker.selectVariant('emerald');
    vi.advanceTimersByTime(TINT_EMIT_MS * 2);

    expect(emitted).toEqual(['#ff0000', 'emerald']);
  });
});
