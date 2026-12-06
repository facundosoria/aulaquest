import { bootstrapApplication } from '@angular/platform-browser';
import { provideZonelessChangeDetection } from '@angular/core';
import { provideRouter, withInMemoryScrolling } from '@angular/router';
import { Showcase } from './app/showcase';
import { ROUTES } from './app/routes';

/**
 * Replaces the empty showcase with a visible notice and a reload button when the app cannot start.
 * Built with plain DOM APIs: Angular is not running. The styles come from `styles.css`, which loads
 * even when the bootstrap fails.
 */
function showBootFailure(error: unknown): void {
  console.error(error);

  const notice = document.createElement('div');
  notice.className = 'boot-failure';
  notice.setAttribute('role', 'alert');

  const message = document.createElement('p');
  message.textContent =
    'No pudimos iniciar la aplicación. Por favor, recargá la página o intentá nuevamente en unos minutos.';

  const reload = document.createElement('button');
  reload.type = 'button';
  reload.className = 'tpi-btn tpi-btn-primary';
  reload.textContent = 'Recargar';
  reload.addEventListener('click', () => location.reload());

  notice.append(message, reload);
  const host = document.querySelector('tpi-showcase') ?? document.body;
  host.replaceChildren(notice);
  reload.focus();
}

bootstrapApplication(Showcase, {
  providers: [
    provideZonelessChangeDetection(),
    provideRouter(
      ROUTES,
      withInMemoryScrolling({ anchorScrolling: 'enabled', scrollPositionRestoration: 'top' }),
    ),
  ],
}).catch(showBootFailure);
