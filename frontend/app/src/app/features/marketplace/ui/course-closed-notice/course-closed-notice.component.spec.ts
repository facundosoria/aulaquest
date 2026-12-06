import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { textOf } from '../../../../testing/dom.testing';
import { CourseClosedNoticeComponent } from './course-closed-notice.component';

describe('CourseClosedNoticeComponent', () => {
  let fixture: ComponentFixture<CourseClosedNoticeComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CourseClosedNoticeComponent],
      providers: [provideSpanishI18n(), provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(CourseClosedNoticeComponent);
  });

  it('says in text that the course is closed and announces itself politely', () => {
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('[role="status"]')).not.toBeNull();
    expect(textOf(fixture)).toContain('Curso cerrado');
  });

  it('tells a student that purchases are over but the history stays', () => {
    fixture.componentRef.setInput('audience', 'student');
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('ya no se pueden hacer compras nuevas');
  });

  it('tells a professor that publishing and editing are over', () => {
    fixture.componentRef.setInput('audience', 'professor');
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('no se pueden publicar ni editar ofertas');
  });
});
