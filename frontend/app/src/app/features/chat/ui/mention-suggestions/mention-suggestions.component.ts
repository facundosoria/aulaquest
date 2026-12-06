import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { TPipe } from '../../../../core/i18n';
import { MentionCandidate } from '../../data-access/chat-mentions.logic';

/**
 * Listbox of the people that can be mentioned while typing `@` in the group composer
 * (HU3/16). It follows the APG combobox pattern: focus stays in the text field, which
 * moves the active option with the arrows and points at it with `aria-activedescendant`,
 * so the options are not focusable themselves. A pointer pick keeps the focus in the field.
 *
 * TODO(ui-kit#145): replace with the kit's mention/autocomplete component once it exists.
 */
@Component({
  selector: 'app-mention-suggestions',
  standalone: true,
  imports: [TPipe],
  template: `
    <ul
      class="mentions"
      role="listbox"
      [id]="listId()"
      [attr.aria-label]="'chat.mentions.listLabel' | t"
    >
      @for (candidate of suggestions(); track candidate.userId; let index = $index) {
        <li
          class="mentions-option"
          role="option"
          [id]="optionId(index)"
          [class.mentions-option-active]="index === activeIndex()"
          [attr.aria-selected]="index === activeIndex()"
          (mousedown)="$event.preventDefault(); picked.emit(candidate)"
        >
          <span class="mentions-name">{{ candidate.name }}</span>
          @if (roleKey(candidate.role); as key) {
            <span class="mentions-role">{{ key | t }}</span>
          }
        </li>
      }
    </ul>
  `,
  styleUrl: './mention-suggestions.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MentionSuggestionsComponent {
  /** `id` of the list, referenced by the field's `aria-controls`. */
  readonly listId = input.required<string>();
  readonly suggestions = input.required<readonly MentionCandidate[]>();
  /** Option highlighted from the keyboard. */
  readonly activeIndex = input(0);

  /** Person picked with the pointer. */
  readonly picked = output<MentionCandidate>();

  /** `id` of one option, referenced by the field's `aria-activedescendant`. */
  optionId(index: number): string {
    return `${this.listId()}-option-${index}`;
  }

  roleKey(role: string): string | null {
    switch (role) {
      case 'PROFESSOR':
        return 'chat.courseChannel.roleProfessor';
      case 'STUDENT':
        return 'chat.courseChannel.roleStudent';
      case 'AGENT':
        return 'agent.suggestionRole';
      default:
        return null;
    }
  }
}
