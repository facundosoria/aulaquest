import { ComponentFixture, TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';

import { SearchableSelectComponent } from './searchable-select.component';

describe('SearchableSelectComponent', () => {
  let fixture: ComponentFixture<SearchableSelectComponent>;
  let picked: string[];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [SearchableSelectComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(SearchableSelectComponent);
    fixture.componentRef.setInput('label', 'Curso');
    fixture.componentRef.setInput('options', [
      { value: 'c1', label: 'Programación II' },
      { value: 'c2', label: 'Bases de Datos' },
      { value: 'c3', label: 'Programación III' },
    ]);
    picked = [];
    fixture.componentInstance.valueChange.subscribe(value => picked.push(value));
    fixture.detectChanges();
  });

  function input(): HTMLInputElement {
    return (fixture.nativeElement as HTMLElement).querySelector('input')!;
  }

  function options(): string[] {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('[role="option"]'),
    ).map(option => option.textContent?.trim() ?? '');
  }

  function type(text: string): void {
    input().value = text;
    input().dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function press(key: string): void {
    input().dispatchEvent(new KeyboardEvent('keydown', { key }));
    fixture.detectChanges();
  }

  it('layout_usesTheKitFieldAndControlClasses', () => {
    const element = fixture.nativeElement as HTMLElement;

    expect(element.querySelector('.field')?.classList.contains('tpi-field')).toBe(true);
    expect(element.querySelector('.control')?.classList.contains('tpi-control')).toBe(true);
  });

  it('escape_whileOpen_closesTheListWithoutReachingTheRestOfThePage', () => {
    const reachedThePage = vi.fn();
    document.addEventListener('keydown', reachedThePage);
    try {
      input().click();
      fixture.detectChanges();

      input().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();

      expect(options()).toEqual([]);
      // A drawer around the picker listens to Escape on the document: it must stay open.
      expect(reachedThePage).not.toHaveBeenCalled();
    } finally {
      document.removeEventListener('keydown', reachedThePage);
    }
  });

  it('escape_whileClosed_isLeftToTheRestOfThePage', () => {
    const reachedThePage = vi.fn();
    document.addEventListener('keydown', reachedThePage);
    try {
      input().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));

      expect(reachedThePage).toHaveBeenCalledTimes(1);
    } finally {
      document.removeEventListener('keydown', reachedThePage);
    }
  });

  describe('when the host narrows the options itself', () => {
    let queries: string[];

    beforeEach(() => {
      queries = [];
      fixture.componentInstance.queryChange.subscribe(query => queries.push(query));
    });

    it('type_withLocalFilteringOn_tellsTheHostWhatWasTyped', () => {
      type('prog');

      expect(queries).toEqual(['prog']);
      expect(options()).toEqual(['Programación II', 'Programación III']);
    });

    it('type_withLocalFilteringOff_keepsEveryOptionTheHostSent', () => {
      fixture.componentRef.setInput('filterLocally', false);

      type('zzz');

      expect(queries).toEqual(['zzz']);
      expect(options()).toEqual(['Programación II', 'Bases de Datos', 'Programación III']);
    });

    it('pick_afterTyping_tellsTheHostTheSearchEnded', () => {
      type('bases');
      queries.length = 0;

      press('Enter');

      expect(picked).toEqual(['c2']);
      expect(queries).toEqual(['']);
    });

    it('escape_afterTyping_tellsTheHostTheSearchEnded', () => {
      type('bases');
      queries.length = 0;

      press('Escape');

      expect(queries).toEqual(['']);
    });

    it('close_withNothingTyped_staysSilent', () => {
      input().click();
      fixture.detectChanges();

      press('Escape');

      expect(queries).toEqual([]);
    });
  });

  it('open_withAHint_hangsTheListFromTheControlAndNotFromTheHint', () => {
    fixture.componentRef.setInput('hint', 'Una ayuda larga que ocupa varias líneas');
    fixture.detectChanges();

    input().click();
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    const anchor = element.querySelector('.anchor')!;
    expect(anchor.contains(element.querySelector('.control'))).toBe(true);
    expect(anchor.contains(element.querySelector('[role="listbox"]'))).toBe(true);
    expect(anchor.contains(element.querySelector('.field-hint'))).toBe(false);
  });

  it('open_withADescription_showsItUnderTheLabelOfThatOptionOnly', () => {
    fixture.componentRef.setInput('options', [
      { value: 'c1', label: 'Programación II', description: 'Legajo 100' },
      { value: 'c2', label: 'Bases de Datos' },
    ]);
    fixture.detectChanges();

    input().click();
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    const items = element.querySelectorAll('[role="option"]');
    expect(items[0].querySelector('.option-description')?.textContent?.trim()).toBe('Legajo 100');
    expect(items[1].querySelector('.option-description')).toBeNull();
  });

  it('click_opensTheWholeList', () => {
    input().click();
    fixture.detectChanges();

    expect(options()).toEqual(['Programación II', 'Bases de Datos', 'Programación III']);
  });

  function chevron(): HTMLButtonElement {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'button.chevron-btn',
    )!;
  }

  it('chevronButton_togglesTheListAndAnnouncesItsStateUnderAFixedName', () => {
    // GIVEN
    const toggle = chevron();
    expect(toggle.type).toBe('button');
    expect(toggle.getAttribute('aria-haspopup')).toBe('listbox');
    expect(toggle.getAttribute('aria-label')).toBe('Desplegar opciones');
    expect(toggle.getAttribute('aria-expanded')).toBe('false');

    // WHEN
    toggle.click();
    fixture.detectChanges();

    // THEN
    expect(options()).toEqual(['Programación II', 'Bases de Datos', 'Programación III']);
    expect(toggle.getAttribute('aria-label')).toBe('Desplegar opciones');
    expect(toggle.getAttribute('aria-expanded')).toBe('true');

    // WHEN
    toggle.click();
    fixture.detectChanges();

    // THEN
    expect(options()).toEqual([]);
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
  });

  it('chevronButton_leavesTheFocusInTheInputWhenItOpensAndWhenItClosesTheList', () => {
    const toggle = chevron();

    // WHEN
    toggle.click();
    fixture.detectChanges();

    // THEN
    expect(document.activeElement).toBe(input());

    // WHEN: the chevron is out of the tab sequence, a focus left on it would make Tab skip the field
    toggle.focus();
    toggle.click();
    fixture.detectChanges();

    // THEN
    expect(document.activeElement).toBe(input());
  });

  it('chevronButton_closingWithAPickedOption_selectsItsNameSoTypingReplacesIt', () => {
    // GIVEN
    fixture.componentRef.setInput('value', 'c2');
    fixture.detectChanges();
    chevron().click();
    fixture.detectChanges();

    // WHEN
    chevron().click();
    fixture.detectChanges();

    // THEN
    expect(input().value).toBe('Bases de Datos');
    expect(input().selectionStart).toBe(0);
    expect(input().selectionEnd).toBe('Bases de Datos'.length);
  });

  it('focus_withAPickedOption_selectsItsNameSoTypingReplacesIt', () => {
    // GIVEN
    fixture.componentRef.setInput('value', 'c2');
    fixture.detectChanges();

    // WHEN: the field is reached with Tab, the list still closed
    input().focus();

    // THEN
    expect(input().selectionStart).toBe(0);
    expect(input().selectionEnd).toBe('Bases de Datos'.length);
  });

  it('ariaAttributes_closedList_pointToNoListAndDeclareTheListboxPopup', () => {
    // GIVEN / WHEN: closed, the list is not in the page
    // THEN
    expect(input().getAttribute('aria-haspopup')).toBe('listbox');
    expect(input().getAttribute('aria-controls')).toBeNull();
    expect(chevron().getAttribute('aria-controls')).toBeNull();

    // WHEN
    input().click();
    fixture.detectChanges();

    // THEN
    const list = (fixture.nativeElement as HTMLElement).querySelector('[role="listbox"]');
    expect(input().getAttribute('aria-controls')).toBe(list?.id ?? null);
    expect(chevron().getAttribute('aria-controls')).toBe(list?.id ?? null);
  });

  it('disabled_whileTheListIsOpen_closesIt', () => {
    // GIVEN
    input().click();
    fixture.detectChanges();

    // WHEN
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.isOpen()).toBe(false);
    expect(options()).toEqual([]);
  });

  it('arrowDown_scrollsTheActiveOptionIntoView', () => {
    // GIVEN
    const scrolled: string[] = [];
    const original = Object.getOwnPropertyDescriptor(HTMLElement.prototype, 'scrollIntoView');
    Object.defineProperty(HTMLElement.prototype, 'scrollIntoView', {
      configurable: true,
      writable: true,
      value: function (this: HTMLElement): void {
        scrolled.push(this.id);
      },
    });
    try {
      input().click();
      fixture.detectChanges();

      // WHEN
      press('ArrowDown');

      // THEN
      expect(scrolled.at(-1)).toBe(fixture.componentInstance.activeOptionId() ?? undefined);
      expect(scrolled.at(-1)).toMatch(/-option-1$/);
    } finally {
      if (original) {
        Object.defineProperty(HTMLElement.prototype, 'scrollIntoView', original);
      } else {
        Reflect.deleteProperty(HTMLElement.prototype, 'scrollIntoView');
      }
    }
  });

  it('chevronButton_disabled_doesNotOpenTheList', () => {
    // GIVEN
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();

    // WHEN
    chevron().click();
    fixture.detectChanges();

    // THEN
    expect(chevron().disabled).toBe(true);
    expect(options()).toEqual([]);
  });

  it('typing_filtersIgnoringCaseAndAccents', () => {
    type('PROGRAMACION');

    expect(options()).toEqual(['Programación II', 'Programación III']);
  });

  it('typing_matchesTheKeywordsOfAnOptionWithoutShowingThem', () => {
    fixture.componentRef.setInput('options', [
      { value: 'c1', label: 'Programación II', keywords: 'PROG2 base-17' },
      { value: 'c2', label: 'Bases de Datos' },
    ]);
    type('base-17');

    expect(options()).toEqual(['Programación II']);
  });

  it('typing_matchesAKeywordOnlyFromItsStart', () => {
    fixture.componentRef.setInput('options', [
      { value: 'c1', label: 'Programación II', keywords: 'PROG2 9ca1f0e2' },
      { value: 'c2', label: 'Bases de Datos', keywords: 'BD 1b2ca7d4' },
    ]);
    type('ca');

    expect(options()).toEqual([]);

    type('9ca');

    expect(options()).toEqual(['Programación II']);
  });

  describe('clearable', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('value', 'c2');
      fixture.detectChanges();
    });

    function eraseAndTab(): void {
      input().click();
      fixture.detectChanges();
      type('Ba');
      type('');
      press('Tab');
    }

    it('erasingAndLeaving_clearsTheChoice', () => {
      fixture.componentRef.setInput('clearable', true);
      eraseAndTab();

      expect(picked).toEqual(['']);
    });

    it('erasingAndLeavingByAClickOutside_clearsTheChoice', () => {
      fixture.componentRef.setInput('clearable', true);
      input().click();
      fixture.detectChanges();
      type('');
      document.body.click();
      fixture.detectChanges();

      expect(picked).toEqual(['']);
    });

    it('openingAndLeavingWithoutTyping_keepsTheChoice', () => {
      fixture.componentRef.setInput('clearable', true);
      input().click();
      fixture.detectChanges();
      press('Tab');

      expect(picked).toEqual([]);
    });

    it('erasingAndPressingEscape_keepsTheChoice', () => {
      fixture.componentRef.setInput('clearable', true);
      input().click();
      fixture.detectChanges();
      type('');
      press('Escape');

      expect(picked).toEqual([]);
    });

    it('pickingAfterTypingThenTab_keepsTheNewChoice', () => {
      fixture.componentRef.setInput('clearable', true);
      input().click();
      fixture.detectChanges();
      type('Prog');
      press('Enter');
      fixture.detectChanges();
      press('Tab');

      expect(picked).toEqual(['c1']);
    });

    it('erasingThenEscapeThenTab_keepsTheChoice', () => {
      fixture.componentRef.setInput('clearable', true);
      input().click();
      fixture.detectChanges();
      type('');
      press('Escape');
      fixture.detectChanges();
      press('Tab');

      expect(picked).toEqual([]);
    });

    it('opening_keepsThePickedNameSelectedSoAMouseUserCanEraseIt', () => {
      fixture.componentRef.setInput('clearable', true);
      input().click();
      fixture.detectChanges();

      const field = input();
      expect(field.value).toBe('Bases de Datos');
      expect([field.selectionStart, field.selectionEnd]).toEqual([0, field.value.length]);
      expect(options().length).toBeGreaterThan(1);
    });

    it('notClearable_erasingAndLeaving_keepsTheChoice', () => {
      eraseAndTab();

      expect(picked).toEqual([]);
    });
  });

  it('typing_noMatch_saysSo', () => {
    type('zzz');

    expect(options()).toEqual([]);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Sin coincidencias');
  });

  it('enter_openListWithNoMatch_doesNotSubmitTheForm', () => {
    // GIVEN
    type('zzz');
    const enter = new KeyboardEvent('keydown', { key: 'Enter', cancelable: true });

    // WHEN
    input().dispatchEvent(enter);

    // THEN
    expect(enter.defaultPrevented).toBe(true);
    expect(picked).toEqual([]);
  });

  it('enter_closedList_isLeftToTheForm', () => {
    // GIVEN
    const enter = new KeyboardEvent('keydown', { key: 'Enter', cancelable: true });

    // WHEN
    input().dispatchEvent(enter);

    // THEN
    expect(enter.defaultPrevented).toBe(false);
  });

  it('texts_notGivenByTheHost_comeFromTheDictionary', () => {
    // GIVEN / WHEN
    type('zzz');

    // THEN
    expect(input().placeholder).toBe('Buscar…');
    expect(fixture.componentInstance.noResultsText()).toBe('Sin coincidencias');
    expect(fixture.componentInstance.requiredText()).toBe('obligatorio');
  });

  it('arrowsAndEnter_pickTheActiveOption', () => {
    type('prog');
    press('ArrowDown');
    press('Enter');

    expect(picked).toEqual(['c3']);
    expect(options()).toEqual([]);
  });

  it('escape_closesWithoutPicking', () => {
    type('bases');
    press('Escape');

    expect(picked).toEqual([]);
    expect(fixture.componentInstance.isOpen()).toBe(false);
  });

  it('closed_showsThePickedOptionLabel', () => {
    fixture.componentRef.setInput('value', 'c2');
    fixture.detectChanges();

    expect(fixture.componentInstance.text()).toBe('Bases de Datos');
  });

  describe('hint, error and required', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

    it('noHintNoError_leavesTheInputWithoutValidationAttributes', () => {
      expect(input().getAttribute('aria-invalid')).toBeNull();
      expect(input().getAttribute('aria-describedby')).toBeNull();
      expect(input().getAttribute('aria-required')).toBeNull();
      expect(host().querySelector('.field-hint, .field-error')).toBeNull();
    });

    it('hint_isShownAndDescribesTheInput', () => {
      fixture.componentRef.setInput('hint', 'Dejalo vacío para ver todos.');
      fixture.detectChanges();

      const hint = host().querySelector('.field-hint');
      expect(hint?.textContent?.trim()).toBe('Dejalo vacío para ver todos.');
      expect(input().getAttribute('aria-describedby')).toBe(hint?.id ?? null);
      expect(input().getAttribute('aria-invalid')).toBeNull();
    });

    it('error_marksTheInputInvalidAndIsAnnouncedAsAnAlert', () => {
      fixture.componentRef.setInput('error', 'El curso es obligatorio.');
      fixture.detectChanges();

      const error = host().querySelector('.field-error');
      expect(error?.textContent?.trim()).toBe('El curso es obligatorio.');
      expect(error?.getAttribute('role')).toBe('alert');
      expect(input().getAttribute('aria-invalid')).toBe('true');
      expect(input().getAttribute('aria-describedby')).toBe(error?.id ?? null);
    });

    it('error_replacesTheHintInsteadOfStackingBoth', () => {
      fixture.componentRef.setInput('hint', 'Una ayuda.');
      fixture.componentRef.setInput('error', 'Un error.');
      fixture.detectChanges();

      expect(host().querySelector('.field-hint')).toBeNull();
      expect(host().querySelectorAll('.field-error').length).toBe(1);
    });

    it('required_isSaidInTextAndToAssistiveTechnology', () => {
      fixture.componentRef.setInput('required', true);
      fixture.detectChanges();

      expect(input().getAttribute('aria-required')).toBe('true');
      expect(host().querySelector('label')?.textContent).toContain('obligatorio');
    });

    it('requiredLabel_canBeTranslated', () => {
      fixture.componentRef.setInput('required', true);
      fixture.componentRef.setInput('requiredLabel', 'required');
      fixture.detectChanges();

      expect(host().querySelector('label')?.textContent).toContain('required');
    });
  });
});
