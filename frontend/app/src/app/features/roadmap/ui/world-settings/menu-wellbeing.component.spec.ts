import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { fakeHttpResource } from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import {
  WELLBEING_COURSE_ID,
  WELLBEING_SAD_EXCLUDED,
} from '../../../notifications/wellbeing/data-access/wellbeing.fixtures';
import { WellbeingService } from '../../../notifications/wellbeing/data-access/wellbeing.service';
import { MenuWellbeingComponent } from './menu-wellbeing.component';

describe('MenuWellbeingComponent', () => {
  let fixture: ComponentFixture<MenuWellbeingComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [MenuWellbeingComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: WellbeingService,
          useValue: {
            getMyWellbeing: (): unknown => fakeHttpResource(WELLBEING_SAD_EXCLUDED),
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(MenuWellbeingComponent);
    fixture.componentRef.setInput('courseId', WELLBEING_COURSE_ID);
    fixture.detectChanges();
  });

  function selectTab(id: string): void {
    const tabs = fixture.componentInstance as unknown as { selected: { set(val: string): void } };
    tabs.selected.set(id);
    fixture.detectChanges();
  }

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  it('renders wellbeing tabs and starts on score', () => {
    const tabButtons = root().querySelectorAll('[role="tab"]');
    expect(tabButtons.length).toBe(4);
    expect(root().querySelector('app-wellbeing-hero')).not.toBeNull();
  });

  it('paginates pillars showing one pillar per page', () => {
    selectTab('pillars');

    // Page 1: First pillar is Avance
    const pillarName = root().querySelector('.world-menu-pillar-name');
    expect(pillarName?.textContent).toContain('Avance');

    // Should render a single pillar card, not a 2x2 grid of 4 cards
    const cards = root().querySelectorAll('.world-menu-pillars-section generic-card');
    expect(cards.length).toBe(1);

    // Pager controls
    const pager = root().querySelector('.world-menu-improvement-pager');
    expect(pager).not.toBeNull();

    const pageButtons = root().querySelectorAll<HTMLButtonElement>('.world-menu-page-number');
    expect(pageButtons.length).toBe(4);
    expect(pageButtons[0].getAttribute('aria-current')).toBe('page');

    // Click page 4 (IA, which is excluded)
    pageButtons[3].click();
    fixture.detectChanges();

    const fourthPillarName = root().querySelector('.world-menu-pillar-name');
    expect(fourthPillarName?.textContent).toContain('Uso de IA');
    expect(root().querySelector('.world-menu-pillar-excluded')).not.toBeNull();
    expect(root().querySelector('.world-menu-pillar-excluded-title')?.textContent).toContain(
      'No cuenta por ahora',
    );
    expect(root().querySelector('.world-menu-pillar-excluded-hint')?.textContent).toContain(
      'Su peso se reparte entre los demás pilares.',
    );

    // Click previous arrow to return to page 3
    const arrows = root().querySelectorAll<HTMLButtonElement>('.world-menu-page-arrow');
    const prevArrow = arrows[0];
    prevArrow.click();
    fixture.detectChanges();

    const thirdPillarName = root().querySelector('.world-menu-pillar-name');
    expect(thirdPillarName?.textContent).toContain('Vidas y Constancia');
  });
});
