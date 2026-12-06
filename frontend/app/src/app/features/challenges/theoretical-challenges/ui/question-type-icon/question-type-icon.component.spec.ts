import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { AppearanceService, GenericIcon } from '@2026-p4-fe/ui';
import { beforeEach, describe, expect, it } from 'vitest';

import { QuestionTypeIconComponent } from './question-type-icon.component';

describe('QuestionTypeIconComponent (HU122)', () => {
  let fixture: ComponentFixture<QuestionTypeIconComponent>;
  let appearance: AppearanceService;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const render = (type: string): void => {
    fixture.componentRef.setInput('type', type);
    fixture.detectChanges();
  };

  /** The `d` of the drawing of our own, in the appearance in use. */
  const drawing = (): string | null => host().querySelector('svg path')?.getAttribute('d') ?? null;

  beforeEach(() => {
    TestBed.configureTestingModule({});
    appearance = TestBed.inject(AppearanceService);
    fixture = TestBed.createComponent(QuestionTypeIconComponent);
  });

  it('uses the icon of the kit for a type the kit has one for', () => {
    appearance.set('arcade');
    render('MULTIPLE_CHOICE');

    const kit = fixture.debugElement.query(By.directive(GenericIcon))
      .componentInstance as GenericIcon;
    expect(kit.name()).toBe('quiz');
    // Its own drawing would be a direct child of the host, with the class icon.
    const ownSpan = Array.from(host().children).some(el => el.classList.contains('icon'));
    expect(ownSpan).toBe(false);
  });

  it('draws its own icon for a type the kit has none for, and each type gets a different one', () => {
    appearance.set('arcade');

    render('OPEN_ANSWER');
    const openAnswer = drawing();
    render('NUMERIC');
    const numeric = drawing();
    render('MISSING_WORD');
    const missingWord = drawing();

    expect(fixture.debugElement.query(By.directive(GenericIcon))).toBeNull();
    expect(openAnswer).toBeTruthy();
    expect(numeric).toBeTruthy();
    expect(missingWord).toBeTruthy();
    expect(new Set([openAnswer, numeric, missingWord]).size).toBe(3);
  });

  it('draws the line set of its own icons in the sober appearance, with strokes and no fill', () => {
    appearance.set('sober');
    render('NUMERIC');

    const path = host().querySelector<SVGPathElement>('svg path')!;
    expect(path.closest('svg')?.getAttribute('stroke')).toBe('currentColor');
    expect(path.getAttribute('fill')).toBeNull();
    expect(path.getAttribute('d')).toBeTruthy();
  });

  it('draws the pixel set of its own icons in the arcade appearance, filled', () => {
    appearance.set('arcade');
    render('NUMERIC');

    const path = host().querySelector<SVGPathElement>('svg path')!;
    expect(path.getAttribute('fill')).toBe('currentColor');
    expect(path.closest('svg')?.getAttribute('stroke')).toBeNull();
  });
});
