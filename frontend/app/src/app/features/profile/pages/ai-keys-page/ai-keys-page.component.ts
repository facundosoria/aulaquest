import { ChangeDetectionStrategy, Component } from '@angular/core';

import { GenericTitle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { MINE_SCOPE } from '../../../admin/slices/09-llm-providers/data-access/llm-provider.models';
import { LlmProvidersPanelComponent } from '../../../admin/slices/09-llm-providers/pages/llm-providers-panel/llm-providers-panel.component';

/**
 * Perfil → Mis keys de IA (decision of 2026-10-21): the teacher's personal API keys live in their
 * account. Only they see them; they are used only in the courses where the teacher turns them on,
 * from "IA del curso".
 */
@Component({
  selector: 'app-ai-keys-page',
  imports: [GenericTitle, LlmProvidersPanelComponent, TPipe],
  templateUrl: './ai-keys-page.component.html',
  styleUrl: './ai-keys-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AiKeysPageComponent {
  readonly mine = MINE_SCOPE;
}
