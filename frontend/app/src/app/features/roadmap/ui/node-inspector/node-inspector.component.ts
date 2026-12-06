import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericCallout,
  GenericCard,
  GenericIcon,
  GenericIconButton,
  GenericSectionCard,
  GenericStat,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { LocalDateTimePipe } from '../../../../core/format';
import { TPipe } from '../../../../core/i18n';
import type { Activity } from '../../data-access/roadmap/roadmap.models';
import { nodeGlyphOf } from '../../domain/region-theme';

/** Tabs of the node view: «Datos» (`data`) and «Desbloqueo» (`rule`). */
export type NodeInspectorTab = 'data' | 'rule';

/**
 * «¿Cómo se desbloquea?»: on its own (`auto`), or once the requirements are met (`rules`). The page
 * infers it from the draft; it is never stored on the node.
 */
export type UnlockChoice = 'auto' | 'rules';

/**
 * State shown by the fixed footer, also its `data-tone` for the styles: `clean` («Guardado»),
 * `dirty` («Sin guardar» with a dot), `busy` (saving) and `error` (the open tab's failure message).
 */
export type FooterTone = 'clean' | 'dirty' | 'busy' | 'error';

/** The footer status: its tone and its text. */
export interface FooterStatus {
  /** Style and dot of the status. */
  readonly tone: FooterTone;
  /** Translated status, or the open tab's failure. */
  readonly text: string;
}

/** One prerequisite connection, directed from leaf to owner. */
export interface InspectorConnection {
  readonly ownerId: string;
  readonly ownerKind: 'node' | 'section';
  readonly leafId: string;
  readonly leafKind: 'node' | 'section';
  /** Name of the other endpoint relative to the inspected element. */
  readonly name: string;
}

/** Read-only summary of a selected node and its saved connections. */
@Component({
  selector: 'app-node-inspector',
  standalone: true,
  imports: [
    GenericBadge,
    GenericCallout,
    GenericCard,
    GenericIcon,
    GenericIconButton,
    GenericSectionCard,
    GenericStat,
    GenericTitle,
    LocalDateTimePipe,
    TPipe,
  ],
  templateUrl: './node-inspector.component.html',
  styleUrl: './node-inspector.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NodeInspectorComponent {
  protected readonly nodeGlyphOf = nodeGlyphOf;
  readonly back = output<void>();
  readonly name = input.required<string>();
  readonly typeLabel = input('');
  readonly unitName = input('');
  readonly activity = input.required<Activity>();
  readonly order = input<number | null>(null);
  readonly challengeName = input('');
  readonly prerequisites = input<readonly InspectorConnection[]>([]);
  readonly dependents = input<readonly InspectorConnection[]>([]);
}
