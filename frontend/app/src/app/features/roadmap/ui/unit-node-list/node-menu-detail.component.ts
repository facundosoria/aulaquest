import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { GenericBadge, GenericButton, GenericIcon, GenericModal } from '@2026-p4-fe/ui';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';
import { MissingRuleComponent } from '../missing-rule/missing-rule.component';
import type { NodeRow } from './unit-node-list.component';

/** The central detail is explicitly requested by the student to keep the map uncluttered. */
@Component({
  selector: 'app-node-menu-detail',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericBadge,
    GenericButton,
    GenericIcon,
    GenericModal,
    OverlayFocusDirective,
    MissingRuleComponent,
    TPipe,
  ],
  styleUrl: './node-menu-detail.component.css',
  template: `
    <generic-modal
      class="node-menu-modal rm-dark"
      [open]="row() !== null"
      (openChange)="!$event && dismissed.emit()"
      [title]="row()?.title ?? ''"
      [closeLabel]="'common.actions.close' | t"
      size="sm"
    >
      @if (row(); as node) {
        <div class="node-menu-detail">
          <generic-badge [tone]="node.statusTone">
            <generic-icon [name]="node.statusIcon" [size]="14" />
            {{ node.statusLabel }}
          </generic-badge>
          @if (node.detailMeta || node.meta) {
            <p>{{ node.detailMeta || node.meta }}</p>
          }
          @if (node.availability; as availability) {
            <generic-badge [tone]="availability.tone">
              <generic-icon [name]="availability.icon" [size]="14" />
              {{ availability.label }}
            </generic-badge>
          }
          @if (node.next) {
            <p>{{ 'unitNodeList.next' | t }}</p>
          }
          <!-- A date lock is already said by the notice above; repeating it only contradicts it. -->
          @if (node.reason && !(node.dateLocked && node.availability)) {
            <p>{{ node.reason }}</p>
          }
          @if (node.missingRule; as rule) {
            <app-missing-rule
              [explained]="rule.explained"
              [missing]="rule.missing"
              [names]="names()"
            />
          } @else {
            @for (note of node.notes; track note) {
              <p>{{ note }}</p>
            }
          }
          @if (node.fog) {
            <p>{{ node.fog }}</p>
          }
        </div>
      }
      <div footer class="node-menu-detail-actions">
        <generic-button variant="ghost" (click)="dismissed.emit()">
          {{ 'common.actions.close' | t }}
        </generic-button>
        @if (row()?.readable; as readable) {
          <generic-button variant="primary" (click)="read.emit(row()!.id)">
            {{ (readable.reread ? 'nodeMenu.reread' : 'nodeMenu.read') | t }}
          </generic-button>
        }
        @if (row()?.action ?? row()?.locate; as action) {
          <generic-button variant="success" (click)="navigate.emit(action.targetId)">
            {{ (action.button ? 'nodeMenu.goPrerequisite' : 'nodeMenu.go') | t }}
            <generic-icon name="arrow-right" [size]="16" />
          </generic-button>
        }
      </div>
    </generic-modal>
  `,
})
export class NodeMenuDetailComponent {
  readonly row = input<NodeRow | null>(null);
  readonly names = input<ReadonlyMap<string, string>>(new Map());
  readonly dismissed = output<void>();
  readonly navigate = output<string>();
  /** The student asks to read this content node: the world walks there and opens the reading. */
  readonly read = output<string>();
}
