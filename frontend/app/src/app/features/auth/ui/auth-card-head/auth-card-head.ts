import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/** Title and lead line at the top of an auth stage card; the lead line is projected. */
@Component({
  selector: 'app-auth-card-head',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1 [id]="titleId()">{{ title() }}</h1>
    <p><ng-content /></p>
  `,
  styleUrl: './auth-card-head.css',
})
export class AuthCardHead {
  readonly title = input.required<string>();
  /** Id of the heading, so the step's form can reference it with `aria-labelledby`. */
  readonly titleId = input.required<string>();
}
