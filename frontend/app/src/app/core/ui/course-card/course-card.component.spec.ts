import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../i18n/i18n-testing';
import { CourseCardComponent } from './course-card.component';

describe('CourseCardComponent', () => {
  let fixture: ComponentFixture<CourseCardComponent>;
  let opened: string[];
  let roadmap: string[];

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CourseCardComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(CourseCardComponent);
    fixture.componentRef.setInput('course', { id: 'cohort-1', name: 'Metodología de Sistemas II' });
    fixture.componentRef.setInput('enterLabel', 'Continuar');
    opened = [];
    roadmap = [];
    fixture.componentInstance.opened.subscribe(id => opened.push(id));
    fixture.componentInstance.openRoadmap.subscribe(id => roadmap.push(id));
    fixture.detectChanges();
  });

  it('opens the course when the card itself is clicked', () => {
    element().querySelector<HTMLElement>('.name')!.click();

    expect(opened).toEqual(['cohort-1']);
    expect(roadmap).toEqual([]);
  });

  it('keeps the enter button opening the course, once per click', () => {
    element().querySelector<HTMLElement>('generic-button.enter')!.click();

    expect(opened).toEqual(['cohort-1']);
  });

  it('keeps the Adventure Mode button opening the roadmap without opening the course', () => {
    element().querySelector<HTMLElement>('generic-button.roadmap')!.click();

    expect(roadmap).toEqual(['cohort-1']);
    expect(opened).toEqual([]);
  });
});
