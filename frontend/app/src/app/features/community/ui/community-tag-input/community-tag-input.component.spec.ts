import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { TagResponse } from '../../data-access/community.models';
import { CommunityTagInputComponent } from './community-tag-input.component';

describe('CommunityTagInputComponent (F-19)', () => {
  let fixture: ComponentFixture<CommunityTagInputComponent>;
  let component: CommunityTagInputComponent;

  const mockSuggestions: TagResponse[] = [
    { id: '1', name: 'spring', normalizedName: 'spring', usageCount: 15 },
    { id: '2', name: 'springboot', normalizedName: 'springboot', usageCount: 10 },
    { id: '3', name: 'java', normalizedName: 'java', usageCount: 25 },
  ];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CommunityTagInputComponent],
      providers: [
        provideFakeI18n({
          'community.postEditor.removeTag': 'Quitar etiqueta {{ tag }}',
          'community.postEditor.maxTagsReached': 'Límite de 5 etiquetas alcanzado',
          'community.postEditor.tagUsage': '{{ count }} preguntas',
          'community.postEditor.tagsCount': '{{ current }}/{{ max }} etiquetas',
          'community.postEditor.tagTooLong': 'Cada etiqueta debe tener entre 1 y 50 caracteres.',
          'community.questionEditor.suggestions': 'Sugerencias',
          'community.questionEditor.tagsLoading': 'Cargando...',
          'community.questionEditor.tagsFailure': 'Error al cargar sugerencias',
          'community.questionEditor.retry': 'Reintentar',
        }),
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(CommunityTagInputComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('renders initial tag chips with remove buttons', () => {
    fixture.componentRef.setInput('tags', ['java', 'spring']);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const chips = host.querySelectorAll('.tag-chip');
    expect(chips.length).toBe(2);
    expect(chips[0].textContent).toContain('#java');
    expect(chips[1].textContent).toContain('#spring');
  });

  it('removes a tag chip when clicking its remove button', () => {
    fixture.componentRef.setInput('tags', ['java', 'spring']);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const removeBtn = host.querySelector<HTMLButtonElement>('.chip-remove');
    expect(removeBtn).not.toBeNull();

    removeBtn?.click();
    fixture.detectChanges();

    expect(component.tags()).toEqual(['spring']);
  });

  it('adds a tag on Enter key and normalizes text', () => {
    fixture.componentRef.setInput('tags', ['java']);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const input = host.querySelector<HTMLInputElement>('.tag-text-input')!;

    input.value = '  Spring Boot  ';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', cancelable: true }));
    fixture.detectChanges();

    expect(component.tags()).toEqual(['java', 'spring-boot']);
    expect(component.inputText()).toBe('');
  });

  it('adds a tag on comma key', () => {
    fixture.componentRef.setInput('tags', []);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const input = host.querySelector<HTMLInputElement>('.tag-text-input')!;

    input.value = 'algorithms';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    input.dispatchEvent(new KeyboardEvent('keydown', { key: ',', cancelable: true }));
    fixture.detectChanges();

    expect(component.tags()).toEqual(['algorithms']);
    expect(component.inputText()).toBe('');
  });

  it('removes the last tag on Backspace when input is empty', () => {
    fixture.componentRef.setInput('tags', ['java', 'spring']);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const input = host.querySelector<HTMLInputElement>('.tag-text-input')!;

    expect(input.value).toBe('');
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Backspace' }));
    fixture.detectChanges();

    expect(component.tags()).toEqual(['java']);
  });

  it('prevents duplicate tags (case-insensitive / normalized)', () => {
    fixture.componentRef.setInput('tags', ['java']);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const input = host.querySelector<HTMLInputElement>('.tag-text-input')!;

    input.value = 'JAVA';
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', cancelable: true }));
    fixture.detectChanges();

    expect(component.tags()).toEqual(['java']);
  });

  it('enforces maximum 5 tags limit', () => {
    fixture.componentRef.setInput('tags', ['t1', 't2', 't3', 't4']);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const input = host.querySelector<HTMLInputElement>('.tag-text-input')!;

    input.value = 't5';
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', cancelable: true }));
    fixture.detectChanges();

    expect(component.tags()).toHaveLength(5);
    expect(component.isMaxReached()).toBe(true);

    // 6th tag must not be accepted
    const added = component.addTag('t6');
    expect(added).toBe(false);
    expect(component.tags()).toHaveLength(5);

    // Notice shown and input hidden
    expect(host.querySelector('.max-reached-notice')).not.toBeNull();
    expect(host.querySelector('.tag-text-input')).toBeNull();
  });

  it('shows autocomplete suggestions excluding already selected tags', () => {
    fixture.componentRef.setInput('tags', ['java']);
    fixture.componentRef.setInput('suggestions', mockSuggestions);
    component.inputText.set('sp');
    component.isDropdownOpen.set(true);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const items = host.querySelectorAll('.suggestion-item');
    expect(items.length).toBe(2); // spring and springboot (java is excluded)
    expect(items[0].textContent).toContain('#spring');
    expect(items[1].textContent).toContain('#springboot');
  });

  it('selects suggestion on mousedown and closes dropdown', () => {
    fixture.componentRef.setInput('tags', []);
    fixture.componentRef.setInput('suggestions', mockSuggestions);
    component.inputText.set('sp');
    component.isDropdownOpen.set(true);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const firstOption = host.querySelector<HTMLLIElement>('.suggestion-item')!;

    firstOption.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true }));
    fixture.detectChanges();

    expect(component.tags()).toEqual(['spring']);
    expect(component.isDropdownOpen()).toBe(false);
  });

  it('navigates suggestions with ArrowDown / ArrowUp and selects with Enter', () => {
    fixture.componentRef.setInput('tags', []);
    fixture.componentRef.setInput('suggestions', mockSuggestions);
    component.inputText.set('sp');
    component.isDropdownOpen.set(true);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const input = host.querySelector<HTMLInputElement>('.tag-text-input')!;

    // Arrow down to first item
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', cancelable: true }));
    fixture.detectChanges();
    expect(component.highlightedIndex()).toBe(0);

    // Arrow down to second item
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', cancelable: true }));
    fixture.detectChanges();
    expect(component.highlightedIndex()).toBe(1);

    // Enter to select
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', cancelable: true }));
    fixture.detectChanges();

    expect(component.tags()).toEqual(['springboot']);
  });

  it('closes suggestions on Escape key', () => {
    fixture.componentRef.setInput('suggestions', mockSuggestions);
    component.inputText.set('sp');
    component.isDropdownOpen.set(true);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const input = host.querySelector<HTMLInputElement>('.tag-text-input')!;

    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', cancelable: true }));
    fixture.detectChanges();

    expect(component.isDropdownOpen()).toBe(false);
  });

  describe('tag longer than 50 characters', () => {
    const longText = 'x'.repeat(52);

    const typeText = (text: string): HTMLInputElement => {
      const input = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
        '.tag-text-input',
      )!;
      input.value = text;
      input.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      return input;
    };

    const press = (input: HTMLInputElement, key: string): void => {
      input.dispatchEvent(new KeyboardEvent('keydown', { key, cancelable: true }));
      fixture.detectChanges();
    };

    const alertEl = (): HTMLElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector('.field-error');

    const expectRejectedWithAlert = (input: HTMLInputElement): void => {
      const el = alertEl();
      expect(el?.getAttribute('role')).toBe('alert');
      expect(el?.textContent).toContain('entre 1 y 50 caracteres');
      expect(input.getAttribute('aria-invalid')).toBe('true');
      expect(el?.id).toBeTruthy();
      expect(input.getAttribute('aria-describedby')).toBe(el?.id);
      expect(component.tags()).toEqual([]);
      expect(input.value).toBe(longText);
      expect(component.pendingText()).toBe(longText);
    };

    it('shows an alert and marks the field when the comma key rejects the tag', () => {
      const input = typeText(longText);
      press(input, ',');
      expectRejectedWithAlert(input);
    });

    it('shows the same alert when Enter rejects the tag', () => {
      const input = typeText(longText);
      press(input, 'Enter');
      expectRejectedWithAlert(input);
    });

    it('shows the same alert and keeps the text when a comma is typed or pasted', () => {
      const input = typeText(longText + ',');
      expectRejectedWithAlert(input);
    });

    it('shows the alert when a long suggestion is selected', () => {
      fixture.componentRef.setInput('suggestions', [
        { id: '9', name: longText, normalizedName: longText, usageCount: 1 },
      ]);
      const input = typeText('xx');
      fixture.detectChanges();
      const option = (fixture.nativeElement as HTMLElement).querySelector('[role="option"]')!;
      option.dispatchEvent(new MouseEvent('mousedown', { cancelable: true }));
      fixture.detectChanges();
      expect(component.tags()).toEqual([]);
      expect(alertEl()?.getAttribute('role')).toBe('alert');
      expect(input.getAttribute('aria-invalid')).toBe('true');
    });

    it('clears the message when the text changes or is emptied', () => {
      const input = typeText(longText);
      press(input, ',');
      expect(alertEl()).not.toBeNull();

      typeText(longText + 'y');
      expect(alertEl()).toBeNull();
      expect(input.getAttribute('aria-invalid')).toBe('false');
      expect(input.getAttribute('aria-describedby')).toBeNull();

      press(input, ',');
      expect(alertEl()).not.toBeNull();
      typeText('');
      expect(alertEl()).toBeNull();
    });

    it('clears the message when a valid tag is added', () => {
      const input = typeText(longText);
      press(input, ',');
      expect(alertEl()).not.toBeNull();

      component.addTag('java');
      fixture.detectChanges();
      expect(component.tags()).toEqual(['java']);
      expect(alertEl()).toBeNull();
    });

    it('shows no alert for a valid tag', () => {
      const input = typeText('java');
      press(input, ',');
      expect(component.tags()).toEqual(['java']);
      expect(alertEl()).toBeNull();
      expect(input.getAttribute('aria-invalid')).toBe('false');
    });

    it('accepts a 50-character tag and rejects a 51-character one', () => {
      const input = typeText('a'.repeat(50));
      press(input, ',');
      expect(component.tags()).toEqual(['a'.repeat(50)]);
      expect(alertEl()).toBeNull();

      typeText('b'.repeat(51));
      press(input, ',');
      expect(component.tags()).toEqual(['a'.repeat(50)]);
      expect(alertEl()).not.toBeNull();
    });

    it('lets the parent error take priority over its own message', () => {
      const input = typeText(longText);
      press(input, ',');
      fixture.componentRef.setInput('error', 'Ingresá al menos una etiqueta');
      fixture.detectChanges();
      expect(alertEl()?.textContent).toContain('Ingresá al menos una etiqueta');
    });
  });

  it('displays label, hint and error messages with proper accessibility', () => {
    fixture.componentRef.setInput('label', 'Etiquetas requeridas');
    fixture.componentRef.setInput('required', true);
    fixture.componentRef.setInput('hint', 'Máximo 5');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.field-label')?.textContent).toContain('Etiquetas requeridas');
    expect(host.querySelector('.required-indicator')).not.toBeNull();
    expect(host.querySelector('.field-hint')?.textContent).toContain('Máximo 5');

    fixture.componentRef.setInput('error', 'Ingresá al menos una etiqueta');
    fixture.detectChanges();

    const errorEl = host.querySelector('.field-error');
    expect(errorEl?.textContent).toContain('Ingresá al menos una etiqueta');
    expect(errorEl?.getAttribute('role')).toBe('alert');
  });
});
