import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';

import { GLOBAL_SCOPE } from '../../data-access/llm-provider.models';
import { LlmProvidersPanelComponent } from '../llm-providers-panel/llm-providers-panel.component';

/**
 * Backoffice → IA → Proveedores (ADMIN): the platform-wide providers. Each course can load
 * its own keys from its settings with the same panel (ADR-027).
 */
@Component({
  selector: 'app-llm-providers-page',
  imports: [LlmProvidersPanelComponent],
  templateUrl: './llm-providers-page.component.html',
  styleUrl: './llm-providers-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LlmProvidersPageComponent {
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  readonly scope = GLOBAL_SCOPE;

  /** "Ir a Funciones" when a provider cannot be removed because a function uses it. */
  goToModels(): void {
    void this.router.navigate(['../models'], { relativeTo: this.route });
  }
}
