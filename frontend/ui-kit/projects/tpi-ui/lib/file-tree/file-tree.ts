import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  input,
  linkedSignal,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { GenericBadge } from '../badge/badge';
import { GenericIcon } from '../icon/icon';
import { GenericIconName } from '../icon/icon-names';

/** Node item in the hierarchical tree. */
export interface GenericTreeNode {
  readonly id: string;
  readonly label: string;
  readonly kind: 'file' | 'folder';
  readonly icon?: GenericIconName;
  readonly children?: readonly GenericTreeNode[];
  readonly disabled?: boolean;
  readonly badge?: string;
}

interface FlatVisibleNode {
  readonly node: GenericTreeNode;
  readonly parentId: string | null;
  readonly depth: number;
}

/**
 * GenericFileTree
 *
 * Accessible hierarchical directory and worktree file browser implementing the
 * WAI-ARIA Treeview pattern (role="tree", role="treeitem", role="group", roving tabindex,
 * and complete keyboard navigation with arrow keys, Enter, Space, Home, and End).
 */
@Component({
  selector: 'generic-file-tree',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet, GenericIcon, GenericBadge],
  templateUrl: './file-tree.html',
  styleUrl: './file-tree.css',
})
export class GenericFileTree {
  /** Hierarchical tree data. */
  readonly nodes = input.required<readonly GenericTreeNode[]>();

  /** ID of the currently selected node. */
  readonly selectedId = input<string | null>(null);

  /** IDs of expanded folder nodes. */
  readonly expandedIds = input<ReadonlySet<string>>(new Set<string>());

  /** Accessible label describing the file tree structure. */
  readonly ariaLabel = input.required<string>();

  /** Emits when a node is selected. */
  readonly nodeSelect = output<GenericTreeNode>();

  /** Emits when a folder is expanded or collapsed. */
  readonly nodeToggle = output<{ node: GenericTreeNode; expanded: boolean }>();

  private readonly treeContainer = viewChild<ElementRef<HTMLElement>>('treeRoot');

  /** ID of the item that currently holds roving tabindex="0". */
  readonly focusedId = signal<string | null>(null);

  /** Single expanded state: seeded from `expandedIds` and reset whenever the input changes. */
  protected readonly currentExpanded = linkedSignal<Set<string>>(() => new Set(this.expandedIds()));

  /** Item that holds the roving tabindex: the focused one, or the first when it is hidden. */
  protected readonly tabbableId = computed<string | null>(() => {
    const visible = this.flatVisibleNodes();
    const focused = this.focusedId();
    return visible.some(v => v.node.id === focused) ? focused : (visible[0]?.node.id ?? null);
  });

  /** Flattened array of currently visible nodes for arrow navigation. */
  protected readonly flatVisibleNodes = computed<FlatVisibleNode[]>(() => {
    const list: FlatVisibleNode[] = [];
    const expanded = this.currentExpanded();

    const traverse = (
      items: readonly GenericTreeNode[],
      parentId: string | null,
      depth: number,
    ): void => {
      for (const item of items) {
        list.push({ node: item, parentId, depth });
        if (item.kind === 'folder' && expanded.has(item.id) && item.children?.length) {
          traverse(item.children, item.id, depth + 1);
        }
      }
    };

    traverse(this.nodes(), null, 0);
    return list;
  });

  isExpanded(id: string): boolean {
    return this.currentExpanded().has(id);
  }

  isSelected(id: string): boolean {
    return this.selectedId() === id;
  }

  onNodeClick(node: GenericTreeNode, event: MouseEvent): void {
    event.stopPropagation();
    if (node.disabled) return;

    this.focusedId.set(node.id);
    this.nodeSelect.emit(node);

    if (node.kind === 'folder') {
      this.toggle(node);
    }
  }

  toggle(node: GenericTreeNode, event?: Event): void {
    if (event) event.stopPropagation();
    if (node.kind !== 'folder' || node.disabled) return;

    const isExp = this.isExpanded(node.id);
    const updated = new Set(this.currentExpanded());
    if (isExp) {
      updated.delete(node.id);
    } else {
      updated.add(node.id);
    }
    this.currentExpanded.set(updated);
    this.nodeToggle.emit({ node, expanded: !isExp });
  }

  onKeydown(event: KeyboardEvent, node: GenericTreeNode): void {
    // Nested treeitems sit inside their parent <li>: keep the event from reaching the ancestors.
    event.stopPropagation();
    const visible = this.flatVisibleNodes();
    const currentIndex = visible.findIndex(v => v.node.id === node.id);
    if (currentIndex === -1) return;

    switch (event.key) {
      case 'ArrowDown': {
        event.preventDefault();
        if (currentIndex < visible.length - 1) {
          const next = visible[currentIndex + 1].node;
          this.focusNode(next.id);
        }
        break;
      }
      case 'ArrowUp': {
        event.preventDefault();
        if (currentIndex > 0) {
          const prev = visible[currentIndex - 1].node;
          this.focusNode(prev.id);
        }
        break;
      }
      case 'ArrowRight': {
        event.preventDefault();
        if (node.kind === 'folder') {
          if (!this.isExpanded(node.id)) {
            this.toggle(node);
          } else if (node.children?.length) {
            this.focusNode(node.children[0].id);
          }
        }
        break;
      }
      case 'ArrowLeft': {
        event.preventDefault();
        if (node.kind === 'folder' && this.isExpanded(node.id)) {
          this.toggle(node);
        } else {
          const currentVisible = visible[currentIndex];
          if (currentVisible.parentId) {
            this.focusNode(currentVisible.parentId);
          }
        }
        break;
      }
      case 'Home': {
        event.preventDefault();
        if (visible.length > 0) {
          this.focusNode(visible[0].node.id);
        }
        break;
      }
      case 'End': {
        event.preventDefault();
        if (visible.length > 0) {
          this.focusNode(visible[visible.length - 1].node.id);
        }
        break;
      }
      case 'Enter':
      case ' ': {
        event.preventDefault();
        if (!node.disabled) {
          this.nodeSelect.emit(node);
          if (node.kind === 'folder') {
            this.toggle(node);
          }
        }
        break;
      }
    }
  }

  private focusNode(id: string): void {
    this.focusedId.set(id);
    // Compared in code, not in a selector: ids are often paths, with characters CSS would escape.
    const find = () =>
      Array.from(
        this.treeContainer()?.nativeElement.querySelectorAll<HTMLElement>('[data-node-id]') ?? [],
      ).find(el => el.dataset['nodeId'] === id);
    // Focus at once when the item is already rendered, so keys pressed in quick succession act on
    // the item they target; otherwise (a folder that is opening) wait for its render.
    const el = find();
    if (el) el.focus();
    else setTimeout(() => find()?.focus());
  }
}
