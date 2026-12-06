import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { courseMarketContextDouble } from '../../../../testing/course-market-context.testing';
import { elementOf } from '../../../../testing/dom.testing';
import { ManageMarketSection } from '../../ui/manage-market-header/manage-market-header.component';
import { ManageMarketNavComponent } from './manage-market-nav.component';

describe('ManageMarketNavComponent', () => {
  let fixture: ComponentFixture<ManageMarketNavComponent>;

  async function render(section: ManageMarketSection): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [ManageMarketNavComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        courseMarketContextDouble(signal(false), { name: signal('Programación II') }),
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(ManageMarketNavComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.componentRef.setInput('section', section);
    fixture.detectChanges();
  }

  afterEach(() => TestBed.resetTestingModule());

  it('heads the page with the section and the course name from the context', async () => {
    await render('goals');
    expect(elementOf(fixture).querySelector('h1')?.textContent?.trim()).toBe(
      'Metas colectivas · Programación II',
    );
  });
});
