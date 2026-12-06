import { Injectable } from '@angular/core';

import type { ResourceEditTarget } from './resource-wizard.edit';
import type { WizardPanelRow } from './resource-wizard.state';

/** What the section hands to the page of the resource wizard when it leaves for it. */
export interface ResourceWizardHandoff {
  /** The rows of the unit as its list shows them, for the panel that draws how it will look. */
  readonly unitRows: readonly WizardPanelRow[];
  /** The resource to change, with its node; null adds new ones. */
  readonly edit: ResourceEditTarget | null;
}

/**
 * Carries the section's rows and the resource to edit across the navigation to the wizard page.
 * The router writes the history entry only after the page is created, so the page cannot count on
 * reading them from there when it starts; the entry still keeps them for a reload.
 */
@Injectable({ providedIn: 'root' })
export class ResourceWizardHandoffService {
  private pending: ResourceWizardHandoff | null = null;

  /** Leaves the data for the page that is about to open. */
  put(handoff: ResourceWizardHandoff): void {
    this.pending = handoff;
  }

  /** Takes the data once: a later page does not find what an earlier one left. */
  take(): ResourceWizardHandoff | null {
    const handoff = this.pending;
    this.pending = null;
    return handoff;
  }
}
