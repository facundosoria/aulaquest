import { ChangeDetectionStrategy, Component, inject } from '@angular/core';

import { GenericDisclosure } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { RegionalFormatService } from '../../../../../../core/format';
import { EVIDENCE_EVENT_CATALOG, EVIDENCE_GROUPS } from '../../evidence-catalog';
import { EvidenceEventHelpComponent } from '../evidence-event-help/evidence-event-help.component';

@Component({
  selector: 'app-evidence-catalog',
  imports: [GenericDisclosure, EvidenceEventHelpComponent, TPipe],
  template: `
    <section aria-labelledby="evidence-catalog-title">
      <h2 id="evidence-catalog-title">{{ 'evidencePanel.catalog.title' | t }}</h2>
      @for (group of groups; track group.key) {
        <generic-disclosure [title]="groupTitle(group.key, group.events.length)">
          <ul>
            @for (event of group.events; track event.type) {
              <li>
                <app-evidence-event-help
                  [type]="event.type"
                  [helpId]="'catalog-help-' + event.key"
                />
              </li>
            }
          </ul>
        </generic-disclosure>
      }
    </section>
  `,
  styles: `
    ul {
      list-style: none;
      margin: 0;
      padding: 0;
    }
    h2 {
      font-size: 1.125rem;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceCatalogComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  readonly groups = EVIDENCE_GROUPS.map(key => ({
    key,
    events: Object.entries(EVIDENCE_EVENT_CATALOG)
      .filter(([, entry]) => entry.group === key)
      .map(([type, entry]) => ({ type, key: entry.key })),
  }));

  groupName(group: string): string {
    this.i18n.lang();
    return this.i18n.t(`evidencePanel.catalog.groups.${group}`);
  }

  /** Keep counts in the readable public title, not the kit's muted count pill. */
  groupTitle(group: string, count: number): string {
    return this.i18n.t('evidencePanel.catalog.sectionCount', {
      title: this.groupName(group),
      count: this.regionalFormat.number(count),
    });
  }
}
