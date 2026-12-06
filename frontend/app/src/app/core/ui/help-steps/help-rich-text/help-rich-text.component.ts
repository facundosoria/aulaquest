import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

// TODO(ui-kit#507): replace with GenericStepsCarousel once its steps take inline bold, details and an app-rendered image
@Component({
  selector: 'app-help-rich-text',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './help-rich-text.component.html',
  styleUrl: './help-rich-text.component.css',
})
export class HelpRichTextComponent {
  readonly text = input.required<string>();
  protected readonly parts = computed(() => {
    const text = this.text();
    const parts: { text: string; bold: boolean }[] = [];
    let position = 0;
    while (position < text.length) {
      const start = text.indexOf('**', position);
      const end = start < 0 ? -1 : text.indexOf('**', start + 2);
      if (end < 0) {
        parts.push({ text: text.slice(position), bold: false });
        break;
      }
      if (start > position) parts.push({ text: text.slice(position, start), bold: false });
      parts.push({ text: text.slice(start + 2, end), bold: true });
      position = end + 2;
    }
    return parts;
  });
}
