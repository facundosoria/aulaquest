import type { ComponentFixture } from '@angular/core/testing';
import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import es from '../../../../../assets/i18n/es.json';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { OutOfLivesModalComponent } from './out-of-lives-modal.component';

describe('OutOfLivesModalComponent', () => {
  let fixture: ComponentFixture<OutOfLivesModalComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  async function open(hasRecovery: boolean): Promise<HTMLElement> {
    fixture = TestBed.createComponent(OutOfLivesModalComponent);
    fixture.componentRef.setInput('hasRecovery', hasRecovery);
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function buttons(root: HTMLElement): string[] {
    return [...root.querySelectorAll('generic-button button')].map(
      button => button.textContent?.trim() ?? '',
    );
  }

  it('says the student ran out of lives and offers the way back', async () => {
    const root = await open(false);

    expect(root.textContent).toContain(es.outOfLives.title);
    expect(root.textContent).toContain(es.outOfLives.body);
    // Without a recovery node the course cannot offer one: only the way back is left.
    expect(root.textContent).toContain(es.outOfLives.noRecovery);
    expect(buttons(root)).toEqual([es.outOfLives.backToRoadmap]);
  });

  it('offers the recovery node when the course has one', async () => {
    const root = await open(true);

    expect(root.textContent).toContain(es.outOfLives.recoveryHint);
    expect(buttons(root)).toEqual([es.outOfLives.goToRecovery, es.outOfLives.backToRoadmap]);
  });

  it('keeps the two ways out in the same row', async () => {
    const root = await open(true);

    const row = root.querySelector('.out-of-lives-actions');
    expect(row).not.toBeNull();
    // Both actions live in the row: a button left outside it would stack under the other one.
    expect(row?.querySelectorAll('generic-button')).toHaveLength(2);
    expect(root.querySelectorAll('footer generic-button')).toHaveLength(2);
  });

  it('tells the host which way the student chose', async () => {
    const root = await open(true);
    let recovery = 0;
    let back = 0;
    fixture.componentInstance.goToRecovery.subscribe(() => (recovery += 1));
    fixture.componentInstance.backToRoadmap.subscribe(() => (back += 1));

    const [recoveryButton, backButton] = [...root.querySelectorAll('generic-button button')];
    recoveryButton?.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    backButton?.dispatchEvent(new MouseEvent('click', { bubbles: true }));

    expect(recovery).toBe(1);
    expect(back).toBe(1);
  });
});
