import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseTagsComponent } from './course-tags.component';

describe('CourseTagsComponent', () => {
  it('renders each tag as a #chip inside a labelled group', async () => {
    await TestBed.configureTestingModule({
      imports: [CourseTagsComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(CourseTagsComponent);
    fixture.componentRef.setInput('tags', ['angular', 'utn']);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const chips = [...host.querySelectorAll('.tag-chip')].map(chip => chip.textContent?.trim());
    expect(chips).toEqual(['#angular', '#utn']);
    expect(host.querySelector('.tags-group')?.getAttribute('aria-label')).toBeTruthy();
  });
});
