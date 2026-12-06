import { ChangeDetectionStrategy, Component } from '@angular/core';
import {
  GENERIC_ICON_NAMES,
  GenericIcon,
  GenericSubtitle,
  GenericText,
  GenericTitle,
} from '@2026-p4-fe/ui/public-api';

/** Showcase page: Fundamentos. */
import { KitUses } from '../kit-uses';

@Component({
  selector: 'tpi-showcase-foundations',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [KitUses, GenericIcon, GenericSubtitle, GenericText, GenericTitle],
  templateUrl: './foundations.page.html',
})
export class FoundationsPage {
  readonly iconNames = GENERIC_ICON_NAMES;

  readonly tokens = [
    '--bg-app',
    '--bg-surface',
    '--bg-surface-alt',
    '--border-subtle',
    '--border-highlight',
    '--text-primary',
    '--text-muted',
    '--accent-primary-fill',
    '--accent-secondary-fill',
    '--accent-gold-fill',
    '--accent-success-fill',
    '--accent-danger-fill',
  ];
}
