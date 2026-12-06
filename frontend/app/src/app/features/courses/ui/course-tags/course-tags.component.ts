import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { TPipe } from '../../../../core/i18n';

/** A course's tags as `#tag` chips. */
@Component({
  selector: 'app-course-tags',
  standalone: true,
  imports: [TPipe],
  template: `
    <div class="tags-group" [attr.aria-label]="'courses.card.tagsAria' | t">
      @for (tag of tags(); track tag) {
        <span class="tag-chip">#{{ tag }}</span>
      }
    </div>
  `,
  styleUrl: './course-tags.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseTagsComponent {
  readonly tags = input.required<readonly string[]>();
}
