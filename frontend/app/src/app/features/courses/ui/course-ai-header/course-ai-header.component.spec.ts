import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { TPipe } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { CourseAiHeaderComponent } from './course-ai-header.component';

@Component({ selector: 'app-course-ai-settings', template: '<span class="switches">pills</span>' })
class SwitchesStubComponent {}

describe('CourseAiHeaderComponent', () => {
  let fixture: ComponentFixture<CourseAiHeaderComponent>;

  function render(inputs: Record<string, unknown> = {}): HTMLElement {
    TestBed.overrideComponent(CourseAiHeaderComponent, {
      set: { imports: [SwitchesStubComponent, HelpHintComponent, TPipe] },
    });
    TestBed.configureTestingModule({
      imports: [CourseAiHeaderComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(CourseAiHeaderComponent);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('showsTheTitleWithItsHelpAndTheSwitches', () => {
    const host = render();

    expect(host.querySelector('h2')?.textContent?.trim()).toBe('IA del curso');
    expect(host.querySelector('h2')?.id).toBe('course-ai-title');
    expect(host.querySelectorAll('app-help-hint').length).toBe(1);
    expect(host.querySelector('.switches')).not.toBeNull();
  });

  it('usesTheHeadingIdItIsGiven_andCanHideTheSwitches', () => {
    const host = render({ headingId: 'ai-title', withSwitches: false });

    expect(host.querySelector('h2')?.id).toBe('ai-title');
    expect(host.querySelector('.switches')).toBeNull();
  });
});
