import { ChangeDetectionStrategy, Component } from '@angular/core';

/** Dashboard layout shell. Takes no inputs: the regions are filled by the projected content. */
@Component({
  selector: 'generic-dashboard',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './dashboard.html',
  styleUrl: './dashboard.css',
})
export class GenericDashboard {}
