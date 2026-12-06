# generic-file-tree

Árbol jerárquico de carpetas y archivos para navegación de repositorios, exploradores de código y árboles de trabajo (`worktree`). Cumple 100% con el patrón WAI-ARIA Treeview (`role="tree"`, `role="treeitem"`, `role="group"`, `aria-expanded`, `aria-selected` y roving `tabindex`).

## Cuándo usarlo

- Exploradores de directorios y repositorios de código.
- Árbol de archivos en editores de plantillas y desafíos prácticos.
- Jerarquías estructuradas de documentos y carpetas.

## API

| Input         | Tipo                                     | Default | Descripción                                       |
| ------------- | ---------------------------------------- | ------- | ------------------------------------------------- |
| `nodes`       | `readonly GenericTreeNode[]` (requerido) | —       | Datos jerárquicos de nodos (carpetas y archivos). |
| `selectedId`  | `string \| null`                         | `null`  | ID del nodo actualmente seleccionado.             |
| `expandedIds` | `ReadonlySet<string>`                    | `Set()` | IDs de carpetas expandidas.                       |
| `ariaLabel`   | `string` (requerido)                     | —       | Nombre accesible para la estructura del árbol.    |

| Output       | Tipo                                           | Descripción                                      |
| ------------ | ---------------------------------------------- | ------------------------------------------------ |
| `nodeSelect` | `GenericTreeNode`                              | Emite al seleccionar un nodo por clic o teclado. |
| `nodeToggle` | `{ node: GenericTreeNode; expanded: boolean }` | Emite al expandir o colapsar una carpeta.        |

### Modelo `GenericTreeNode`

```typescript
export interface GenericTreeNode {
  readonly id: string;
  readonly label: string;
  readonly kind: 'file' | 'folder';
  readonly icon?: GenericIconName;
  readonly children?: readonly GenericTreeNode[];
  readonly disabled?: boolean;
  readonly badge?: string;
}
```

## Navegación por teclado (Roving Tabindex)

- **`ArrowDown` / `ArrowUp`**: desplaza el foco al siguiente/anterior nodo visible.
- **`ArrowRight`**: en carpeta cerrada la expande; en carpeta abierta mueve el foco a su primer hijo; en archivo no hace nada.
- **`ArrowLeft`**: en carpeta abierta la colapsa; en carpeta cerrada o archivo salta al nodo padre.
- **`Home` / `End`**: enfoca el primer / último elemento visible del árbol.
- **`Enter` / `Space`**: selecciona el nodo activo y alterna carpetas.

## Uso

```html
<generic-file-tree
  [nodes]="projectFiles"
  [selectedId]="activeFileId"
  ariaLabel="Archivos del proyecto"
  (nodeSelect)="openFile($event)"
  (nodeToggle)="onFolderToggle($event)"
/>
```
