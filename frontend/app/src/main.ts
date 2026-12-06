import { bootstrapApplication } from '@angular/platform-browser';
import { AppComponent } from './app/app.component';
import { appConfig } from './app/app.config';

bootstrapApplication(AppComponent, appConfig).catch((err: unknown) => {
  // eslint-disable-next-line no-console
  console.error(err);

  const container = document.createElement('div');
  container.setAttribute('role', 'alert');

  const message = document.createElement('p');
  message.textContent = 'No se pudo iniciar la aplicación.';

  const retry = document.createElement('button');
  retry.type = 'button';
  retry.textContent = 'Reintentar';
  retry.addEventListener('click', () => location.reload(), { once: true });

  container.append(message, retry);
  document.body.appendChild(container);
});
