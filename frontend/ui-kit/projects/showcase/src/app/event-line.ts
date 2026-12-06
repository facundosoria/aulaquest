import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/** Shows the last event a showcase section's components emitted, so the demo is not silent. */
@Component({
  selector: 'tpi-event',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './event-line.html',
})
export class EventLine {
  /** Description of the last event, empty until the reader interacts. */
  readonly text = input('');
}
