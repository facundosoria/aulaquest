import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { RouterLink } from '@angular/router';

import {
  GenericButtonStyle,
  GenericCard,
  GenericIcon,
  GenericIconName,
  ViewMode,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { HelpTone } from '../../data-access/help-guides';
import { HelpGuideArtComponent } from '../help-guide-art/help-guide-art.component';

/**
 * One guide as the list shows it. `number` and `chapter` come from the manual (its numbering and
 * the title of its chapter); a hand-written guide has neither. `tone`, `icon` and `scheme` are the
 * look of the guide: its own for a hand-written one, its chapter's for a manual one.
 */
export interface HelpGuideItemView {
  readonly id: string;
  readonly number: string | null;
  readonly chapter?: string | null;
  readonly title: string;
  readonly purpose: string;
  readonly tone?: HelpTone;
  readonly icon?: GenericIconName;
  /** File name of the illustration under `assets/help/schemes/`; none shows the icon panel. */
  readonly scheme?: string | null;
}

/**
 * The guides in the layout the person picked: rows or cards, each with the illustration of the
 * guide. Presentational: the page owns the search, the filter and the page.
 */
@Component({
  selector: 'app-help-guide-list',
  imports: [
    NgTemplateOutlet,
    RouterLink,
    GenericButtonStyle,
    GenericCard,
    GenericIcon,
    HelpGuideArtComponent,
    TPipe,
  ],
  templateUrl: './help-guide-list.component.html',
  styleUrl: './help-guide-list.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HelpGuideListComponent {
  readonly guides = input.required<readonly HelpGuideItemView[]>();
  readonly layout = input<ViewMode>('list');
}
