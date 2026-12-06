import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { CourseAiSettingsComponent } from '../../pages/course-ai-settings/course-ai-settings.component';

/**
 * The top of every tab of a course's AI area: the title with its "i" on the left and the AI
 * switches on the right, so the five tabs share one header.
 */
@Component({
  selector: 'app-course-ai-header',
  imports: [CourseAiSettingsComponent, HelpHintComponent, TPipe],
  templateUrl: './course-ai-header.component.html',
  styleUrl: './course-ai-header.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseAiHeaderComponent {
  /** Id of the heading, for the `aria-labelledby` of the page that holds it. */
  readonly headingId = input('course-ai-title');
  /** Whether the AI switches show: they belong to a course, not to the platform scope. */
  readonly withSwitches = input(true);
}
