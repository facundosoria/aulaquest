# Form helpers

Helpers livianos para lógica de formularios repetida. Trabajan solo sobre el DOM y el estado de los controles: sin HTTP, sin DTOs y sin importar `@angular/forms` (las instancias de `AbstractControl` de Angular cumplen `FormControlLike` estructuralmente).

## focusFirstInvalid

```ts
import { focusFirstInvalid } from '@2026-p4-fe/ui';

onSubmit() {
  if (this.form.invalid) {
    focusFirstInvalid(this.host.nativeElement, {
      summary: count => `${count} fields need attention`,
    });
    return;
  }
}
```

- Un control cuenta como inválido cuando tiene `aria-invalid="true"`, la clase `ng-invalid` (`input`, `select`, `textarea` nativos) o falla la validación nativa. Se omiten los controles deshabilitados, `hidden`, `inert` y `type="hidden"`.
- Un contenedor con `aria-invalid` (un grupo de radios, por ejemplo) enfoca su primer descendiente enfocable.
- Hace scroll hasta el control (`scroll: false` lo desactiva) y devuelve el elemento enfocado, o `null` cuando nada es inválido.
- Con `summary`, el mensaje se anuncia de forma educada (`role="status"`, `aria-live="polite"`) mediante una única región compartida, oculta visualmente, en `document.body`. `announcePolitely(message)` se exporta para reutilizarlo.
- `findInvalidControls(root)` devuelve los elementos coincidentes sin mover el foco.

## Vinculación de errores del servidor

```ts
import { applyServerErrors, clearServerErrors, serverErrorMessage } from '@2026-p4-fe/ui';

const { unmatched } = applyServerErrors(this.form, {
  email: 'Already registered',
  'address.zip': ['Invalid'],
});
// los paths sin coincidencia (sin control) pueden ir a un callout de resumen
serverErrorMessage(this.form.get('email')); // 'Already registered'
clearServerErrors(this.form);
```

- `applyServerErrors(form, errors, { key = 'server' })` busca cada control con `form.get(path)` (funcionan paths con puntos e índices de array), fusiona `{ server: { message, messages } }` en sus errores y lo marca como touched. Se ignoran los mensajes vacíos.
- El error desaparece cuando el control se revalida (el usuario lo edita) o después de `clearServerErrors`, que deja intactos los demás errores de validación.
- Pasá `serverErrorMessage(control)` al input `error` de un campo del kit para que lo renderice y ponga `aria-invalid`.
