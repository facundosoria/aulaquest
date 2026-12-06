import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericButtonStyle, GenericDropdown, type GenericMenuItem } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { Section } from '../../data-access/roadmap/roadmap.models';

export type GraphTreeKind = 'section' | 'node';
export interface GraphTreeSelection {
  id: string;
  kind: GraphTreeKind;
}

interface TreeItem extends GraphTreeSelection {
  name: string;
  level: number;
  parentId: string | null;
  hasChildren: boolean;
  count?: number;
  nodeType?: string;
}

@Component({
  selector: 'app-graph-structure-tree',
  imports: [GenericDropdown, GenericButtonStyle, TPipe],
  templateUrl: './graph-structure-tree.component.html',
  styleUrl: './graph-structure-tree.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GraphStructureTreeComponent {
  readonly sections = input.required<readonly Section[]>();
  readonly sectionMenus = input<ReadonlyMap<string, GenericMenuItem[]>>(new Map());
  readonly sectionAction = output<{ id: string; action: string }>();
  readonly nodeMenus = input<ReadonlyMap<string, GenericMenuItem[]>>(new Map());
  readonly nodeAction = output<{ id: string; action: string }>();
  readonly selectedId = input<string | null>(null);
  readonly collapsedIds = input<readonly string[]>([]);
  // The editor contract names this domain event select.
  // eslint-disable-next-line @angular-eslint/no-output-native
  readonly select = output<GraphTreeSelection>();
  // The editor contract names this domain event toggle.
  // eslint-disable-next-line @angular-eslint/no-output-native
  readonly toggle = output<string>();
  readonly allExpanded = computed(() => this.collapsedIds().length === 0);
  readonly expandAll = output<void>();
  readonly collapseAll = output<void>();

  private readonly items = computed(() => {
    const items: TreeItem[] = [];
    const countNodes = (section: Section): number =>
      section.activities.length +
      (section.subsections ?? []).reduce((sum, child) => sum + countNodes(child), 0);
    const visit = (sections: readonly Section[], level: number, parentId: string | null): void => {
      for (const section of sections) {
        items.push({
          id: section.id,
          kind: 'section',
          name: section.name,
          level,
          parentId,
          hasChildren: !!section.subsections?.length || !!section.activities.length,
          count: countNodes(section),
        });
        visit(section.subsections ?? [], level + 1, section.id);
        for (const node of section.activities) {
          items.push({
            id: node.id,
            kind: 'node',
            name: node.name,
            level: level + 1,
            parentId: section.id,
            hasChildren: false,
            nodeType: node.type,
          });
        }
      }
    };
    visit(this.sections(), 1, null);
    return items;
  });

  // Selected ancestors are expanded in the view only; their input state is never changed.
  // A forced-open ancestor cannot be collapsed until selection moves elsewhere.
  readonly forcedOpen = computed(() => {
    const items = this.items();
    const ancestors = new Set<string>();
    let item = items.find(candidate => candidate.id === this.selectedId());
    while (item?.parentId) {
      ancestors.add(item.parentId);
      item = items.find(candidate => candidate.id === item?.parentId);
    }
    return ancestors;
  });

  readonly visibleItems = computed(() => {
    const hidden = new Set<string>();
    return this.items().filter(item => {
      if (item.parentId && hidden.has(item.parentId)) {
        hidden.add(item.id);
        return false;
      }
      if (item.hasChildren && !this.isExpanded(item)) hidden.add(item.id);
      return true;
    });
  });

  readonly tabStopId = computed(() => {
    const items = this.visibleItems();
    return items.find(item => item.id === this.selectedId())?.id ?? items[0]?.id;
  });

  isExpanded(item: TreeItem): boolean {
    return this.forcedOpen().has(item.id) || !this.collapsedIds().includes(item.id);
  }

  onToggle(item: TreeItem): void {
    if (item.hasChildren && !this.forcedOpen().has(item.id)) this.toggle.emit(item.id);
  }

  onKeydown(event: KeyboardEvent, item: TreeItem): void {
    const items = this.visibleItems();
    const index = items.indexOf(item);
    let target: TreeItem | undefined;
    switch (event.key) {
      case 'ArrowDown':
        target = items[index + 1];
        break;
      case 'ArrowUp':
        target = items[index - 1];
        break;
      case 'Home':
        target = items[0];
        break;
      case 'End':
        target = items[items.length - 1];
        break;
      case 'ArrowRight':
        if (item.hasChildren && !this.isExpanded(item)) this.onToggle(item);
        else if (item.hasChildren) target = items[index + 1];
        break;
      case 'ArrowLeft':
        if (item.hasChildren && this.isExpanded(item) && !this.forcedOpen().has(item.id))
          this.onToggle(item);
        else target = items.find(candidate => candidate.id === item.parentId);
        break;
      case 'Enter':
        this.select.emit({ id: item.id, kind: item.kind });
        break;
      default:
        return;
    }
    event.preventDefault();
    if (target) {
      const tree = (event.currentTarget as HTMLElement).closest('[role="tree"]');
      const elements = tree?.querySelectorAll<HTMLElement>('[role="treeitem"]');
      elements?.[items.indexOf(target)]?.focus();
    }
  }
}
