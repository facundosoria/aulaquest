import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';

import { GenericIcon } from '@2026-p4-fe/ui';

import { provideEnglishI18n, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { MAX_DRAWN_HEARTS } from '../../data-access/teacher-panel.view';
import { TeacherPanelLivesHeartsComponent } from './lives-hearts.component';

describe('TeacherPanelLivesHeartsComponent', () => {
  let fixture: ComponentFixture<TeacherPanelLivesHeartsComponent>;

  async function create(english = false): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [TeacherPanelLivesHeartsComponent],
      providers: [english ? provideEnglishI18n() : provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(TeacherPanelLivesHeartsComponent);
  }

  function show(current: number, max: number, inputs: Record<string, unknown> = {}): void {
    fixture.componentRef.setInput('current', current);
    fixture.componentRef.setInput('max', max);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  }

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;

  /** Every heart drawn, as the kit icon name. */
  const hearts = (): string[] =>
    fixture.debugElement
      .queryAll(By.directive(GenericIcon))
      .map(icon => (icon.componentInstance as GenericIcon).name());

  /** The one sentence a screen reader hears for the whole group. */
  const spoken = (): string => element().querySelector('.tpi-sr-only')?.textContent?.trim() ?? '';

  describe('in Spanish', () => {
    beforeEach(async () => {
      await create();
    });

    it('hearts_belowTheMax_drawsTheBalanceFullAndTheRestEmpty', () => {
      // GIVEN: the cohort has PAR-12 with 5 maximum lives and the student has 3
      show(3, 5);

      // THEN
      expect(hearts()).toEqual(['heart', 'heart', 'heart', 'heart-empty', 'heart-empty']);
      expect(spoken()).toBe('3 de 5 vidas');
      expect(element().querySelector('.extra')).toBeNull();
    });

    it('hearts_atTheMax_drawsEveryHeartFull', () => {
      show(5, 5);

      expect(hearts()).toEqual(['heart', 'heart', 'heart', 'heart', 'heart']);
      expect(spoken()).toBe('5 de 5 vidas');
    });

    it('hearts_noLivesLeft_drawsEveryHeartEmpty', () => {
      show(0, 3);

      expect(hearts()).toEqual(['heart-empty', 'heart-empty', 'heart-empty']);
      expect(spoken()).toBe('0 de 3 vidas');
    });

    it('hearts_aboveTheMax_drawsTheMaxFullAndShowsTheRestAsPlusN', () => {
      // GIVEN: PAR-12 was lowered to 5 and the student kept 7 lives
      show(7, 5);

      // THEN: no endless row: the 5 hearts of the maximum and "+2"
      expect(hearts()).toEqual(['heart', 'heart', 'heart', 'heart', 'heart']);
      expect(element().querySelector('.extra')?.textContent?.trim()).toBe('+2');
      expect(spoken()).toBe('7 vidas, 2 más que el máximo de 5');
    });

    it('hearts_areHiddenFromAssistiveTechnology_andTheGroupHasOneSentence', () => {
      show(3, 5);

      const visual = element().querySelector('.hearts');
      expect(visual?.getAttribute('aria-hidden')).toBe('true');
      expect(visual?.querySelectorAll('generic-icon').length).toBe(5);
      expect(element().querySelectorAll('.tpi-sr-only').length).toBe(1);
    });

    it('value_isOnlyPrintedWhenAskedFor', () => {
      show(3, 5);
      expect(element().querySelector('.value')).toBeNull();

      show(3, 5, { showValue: true });
      expect(element().querySelector('.value')?.textContent?.trim()).toBe('3/5 vidas');
    });

    it('value_aboveTheMax_saysTheMaximumApart', () => {
      show(7, 5, { showValue: true });

      expect(element().querySelector('.value')?.textContent?.trim()).toBe('7 vidas (máximo 5)');
    });

    it('size_md_drawsLargerHearts', () => {
      show(1, 2);
      const small = fixture.debugElement.query(By.directive(GenericIcon))
        .componentInstance as GenericIcon;
      expect(small.size()).toBe(14);

      show(1, 2, { size: 'md' });
      const large = fixture.debugElement.query(By.directive(GenericIcon))
        .componentInstance as GenericIcon;
      expect(large.size()).toBe(18);
    });

    it('compact_aMaxTooLargeToDraw_drawsOneHeartAndTheNumbers', () => {
      show(4, MAX_DRAWN_HEARTS + 5);

      expect(hearts()).toEqual(['heart']);
      expect(element().querySelector('.value')?.textContent?.trim()).toBe(
        `4/${MAX_DRAWN_HEARTS + 5} vidas`,
      );
      expect(spoken()).toBe(`4 de ${MAX_DRAWN_HEARTS + 5} vidas`);
    });

    it('compact_withNoLivesLeft_drawsAnEmptyHeart', () => {
      show(0, MAX_DRAWN_HEARTS + 5);

      expect(hearts()).toEqual(['heart-empty']);
    });
  });

  describe('in English', () => {
    beforeEach(async () => {
      await create(true);
    });

    it('spoken_sentence_isTranslated', () => {
      show(3, 5);
      expect(spoken()).toBe('3 of 5 lives');

      show(7, 5);
      expect(spoken()).toBe('7 lives, 2 more than the maximum of 5');
    });
  });
});
