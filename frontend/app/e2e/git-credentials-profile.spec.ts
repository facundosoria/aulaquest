import { join } from 'node:path';

import {
  FakeGitProfileBackend,
  cloneEditUrl,
  expect,
  gitProfileUrl,
  test,
  type GitWrite,
} from './fixtures/git-credentials/git-profile.fixtures';

const VISUAL_DIR = '/home/kron/orca/artifacts/teacher-git-profile-frontend/visual';

test.describe('profile · My Git credentials (v1 contract fixtures)', () => {
  test.describe.configure({ timeout: 180_000 });
  test('opens from the account menu, lists, filters, inspects and revokes selected', async ({
    page,
    backend,
  }) => {
    await page.setViewportSize({ width: 1919, height: 906 });
    await page.goto(`/o/${process.env['E2E_ORG_SLUG'] ?? 'tup'}/dashboard`);

    await page.getByRole('button', { name: /Menú de cuenta/ }).click();
    const menuItem = page.getByRole('link', { name: 'Mis credenciales de Git' });
    await expect(menuItem).toBeVisible();
    await menuItem.click();

    await expect(page).toHaveURL(new RegExp(`${gitProfileUrl}$`));
    await expect(
      page.getByRole('heading', { name: 'Mis credenciales de Git', level: 1 }),
    ).toBeVisible();
    // Every credential of the seed, the revoked one too, fits the first page.
    await expect(page.locator('generic-table tbody tr')).toHaveCount(9);
    await expect(page.getByText('Notebook personal').first()).toBeVisible();
    await expect(page.getByText('Sin expiración').first()).toBeVisible();

    await page.screenshot({ path: join(VISUAL_DIR, 'profile-1919x906-light.png'), fullPage: true });

    const search = page.getByLabel('Buscar credenciales');
    await search.fill('PC');
    await expect(page.locator('generic-table tbody tr')).toHaveCount(1);
    await expect(page.getByText('PC escritorio').first()).toBeVisible();
    await search.fill('');
    await expect(page.locator('generic-table tbody tr')).toHaveCount(9);

    await page.getByRole('button', { name: 'Ver detalle de Notebook personal' }).click();
    const drawer = page.getByRole('dialog');
    await expect(drawer).toBeVisible();
    await expect(drawer.getByRole('textbox', { name: /^Nombre/ })).toHaveValue('Notebook personal');
    await expect(drawer.getByText('secreto no se muestra', { exact: false })).toBeVisible();
    await expect(drawer.locator('generic-code-block')).toHaveCount(0);
    await page.screenshot({ path: join(VISUAL_DIR, 'profile-detail-drawer.png'), fullPage: false });
    await page.keyboard.press('Escape');
    await expect(drawer).not.toBeVisible();

    await page.getByRole('checkbox', { name: 'Seleccionar Notebook personal' }).check();
    await page.getByRole('checkbox', { name: 'Seleccionar Equipo 4' }).check();
    await expect(page.getByText('2 seleccionadas')).toBeVisible();
    await page.getByRole('button', { name: 'Revocar seleccionadas' }).click();
    const confirm = page.getByRole('alertdialog');
    await expect(confirm).toBeVisible();
    await expect(
      confirm.getByText('Se revocarán las 2 credenciales seleccionadas actualmente.'),
    ).toBeVisible();
    const focused = await page.evaluate(() => document.activeElement?.textContent?.trim() ?? '');
    expect(focused).toContain('Cancelar');
    await page.screenshot({
      path: join(VISUAL_DIR, 'profile-revoke-confirm.png'),
      fullPage: false,
    });
    await confirm.getByRole('button', { name: 'Revocar seleccionadas' }).click();

    await expect
      .poll(() => backend.writes.find(write => write.path.endsWith('/revocations'))?.body)
      .toEqual({
        scope: 'SELECTED',
        authorization_ids: [
          '11111111-1111-4111-8111-111111111111',
          '11111111-1111-4111-8111-111111111200',
        ],
      });
    await expect(page.getByText('Revocada').first()).toBeVisible();

    await page.screenshot({ path: join(VISUAL_DIR, 'profile-after-revoke.png'), fullPage: true });
  });

  test('creates a group from the selection and moves credentials to an existing one', async ({
    page,
    backend,
  }) => {
    await page.setViewportSize({ width: 1919, height: 906 });
    await page.goto(gitProfileUrl);
    await expect(page.locator('generic-table tbody tr')).toHaveCount(9);

    // Groups are made from the selection bar: «Agrupar» creates one and moves the rows into it.
    await page.getByRole('checkbox', { name: 'Seleccionar Equipo 4' }).check();
    await page.getByRole('checkbox', { name: 'Seleccionar Equipo 5' }).check();
    await expect(page.getByText('2 seleccionadas')).toBeVisible();
    await page.getByRole('button', { name: 'Agrupar' }).click();
    // The kit popover panel and the assign panel inside it share the name: use the inner one.
    const assign = page.getByRole('dialog', { name: 'Mover a un grupo' }).last();
    await expect(assign).toBeVisible();
    await assign.getByLabel('Nombre del grupo').fill('Nuevo grupo');
    await assign.getByRole('button', { name: 'Crear', exact: true }).click();

    await expect
      .poll(
        () =>
          backend.writes.find(
            write => write.method === 'POST' && write.path.endsWith('/credential-groups'),
          )?.body,
      )
      .toEqual({ name: 'Nuevo grupo' });
    const created = backend.groups.find(group => group.name === 'Nuevo grupo')!.group_id;
    await expect
      .poll(() =>
        backend.writes
          .filter(write => write.method === 'PATCH' && /\/authorizations\/[^/]+$/.test(write.path))
          .map(write => write.body),
      )
      .toEqual([{ group_id: created }, { group_id: created }]);
    await expect(
      page.getByText('Se creó el grupo Nuevo grupo y se movieron 2 credenciales.'),
    ).toBeVisible();
    await expect(page.getByRole('row', { name: /Equipo 4/ })).toContainText('Nuevo grupo');

    // An existing group from the same popover.
    await page.getByRole('checkbox', { name: 'Seleccionar Equipo 6' }).check();
    await page.getByRole('button', { name: 'Agrupar' }).click();
    await page
      .getByRole('dialog', { name: 'Mover a un grupo' })
      .last()
      .getByRole('button', { name: 'Escritorio', exact: true })
      .click();
    await expect(page.getByText('Se movieron 1 credenciales.')).toBeVisible();
    await expect(page.getByRole('row', { name: /Equipo 6/ })).toContainText('Escritorio');
  });

  test('filters the paginated history and localizes unknown outcomes', async ({
    page,
    backend,
  }) => {
    await page.setViewportSize({ width: 1919, height: 906 });
    await page.goto(gitProfileUrl);
    await page.getByRole('tab', { name: 'Historial' }).click();

    const history = page.getByRole('table', { name: 'Historial de credenciales de Git' });
    await expect(history.locator('tbody tr')).toHaveCount(4);
    for (const text of [
      'Push al repositorio',
      'Rechazado',
      'Fallo técnico',
      'Lectura del repositorio',
      'Acción desconocida',
      'Sin resultado confirmado',
    ]) {
      await expect(history.getByText(text).first()).toBeVisible();
    }

    // The filters live in a popover next to the tabs.
    await page.getByRole('button', { name: 'Filtros del historial' }).click();
    const filters = page.getByRole('group', { name: 'Filtros del historial' });
    await filters.getByLabel('Acción', { exact: true }).selectOption('GIT_WRITE');
    await expect(history.locator('tbody tr')).toHaveCount(1);
    await expect(history.getByText('Push al repositorio')).toBeVisible();
    await filters.getByRole('button', { name: 'Limpiar filtros' }).click();
    await expect(history.locator('tbody tr')).toHaveCount(4);

    await page.screenshot({
      path: join(VISUAL_DIR, 'profile-history-1919x906.png'),
      fullPage: true,
    });
  });

  test('keyboard, dark theme, reduced motion and reflow evidence', async ({ page, backend }) => {
    await page.setViewportSize({ width: 1919, height: 906 });
    await page.goto(gitProfileUrl);
    await expect(
      page.getByRole('heading', { name: 'Mis credenciales de Git', level: 1 }),
    ).toBeVisible();

    await page.screenshot({
      path: join(VISUAL_DIR, 'profile-1919x906-light-2.png'),
      fullPage: true,
    });
    await page.setViewportSize({ width: 1280, height: 800 });
    await page.screenshot({ path: join(VISUAL_DIR, 'profile-1280x800.png'), fullPage: true });
    const measure = async (featureSelector?: string) =>
      page.evaluate(selector => {
        const width = window.innerWidth;
        const selected = selector ? [...document.querySelectorAll<HTMLElement>(selector)] : [];
        const offenders = selected
          .filter(element => element.getBoundingClientRect().right > width + 1)
          .map(element => ({
            tag: element.tagName.toLowerCase(),
            className: element.className,
            right: Math.round(element.getBoundingClientRect().right),
          }))
          .slice(0, 8);
        const wide = selected
          .filter(element => element.scrollWidth > width + 1)
          .map(element => ({
            tag: element.tagName.toLowerCase(),
            className: element.className,
            scroll: element.scrollWidth,
          }))
          .slice(0, 8);
        return { width, scroll: document.documentElement.scrollWidth, offenders, wide };
      }, featureSelector);

    // The snapshot shell/topbar (base 6b922dc) overflows at 390 and at 200% zoom; the feature must
    // not increase that document width or paint outside the viewport. This measures the same shell.

    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto(`/o/${process.env['E2E_ORG_SLUG'] ?? 'tup'}/dashboard`);
    await expect(page.getByRole('button', { name: /Menú de cuenta/ })).toBeVisible();
    const baseline390 = await measure();
    await page.goto(gitProfileUrl);
    await expect(
      page.getByRole('heading', { name: 'Mis credenciales de Git', level: 1 }),
    ).toBeVisible();
    const diag390 = await page.evaluate(() => {
      const viewport = window.innerWidth;
      const rectOf = (element: Element) => {
        const rect = element.getBoundingClientRect();
        const node = element as HTMLElement;
        return {
          tag: element.tagName.toLowerCase(),
          className: node.className,
          left: Math.round(rect.left),
          right: Math.round(rect.right),
          width: Math.round(rect.width),
          scroll: node.scrollWidth,
          client: node.clientWidth,
        };
      };
      const wide = [...document.querySelectorAll('*')]
        .filter(element => element.getBoundingClientRect().right > viewport + 1)
        .slice(0, 12)
        .map(rectOf);
      const topbar = document.querySelector('generic-topbar');
      const bar = topbar?.querySelector('.bar') ?? null;
      const breadcrumb = topbar?.querySelector('nav') ?? null;
      const page = document.querySelector('app-git-credentials-page');
      const section = document.querySelector('app-git-credentials-page .page');
      return {
        viewport,
        scroll: document.documentElement.scrollWidth,
        pageCount: document.querySelectorAll('app-git-credentials-page').length,
        sectionCount: document.querySelectorAll('app-git-credentials-page .page').length,
        headingCount: document.querySelectorAll('h1').length,
        page: page ? rectOf(page) : null,
        section: section ? rectOf(section) : null,
        topbar: topbar ? rectOf(topbar) : null,
        bar: bar ? rectOf(bar) : null,
        breadcrumb: breadcrumb ? rectOf(breadcrumb) : null,
        wide,
      };
    });
    console.log('reflow390', JSON.stringify({ baseline390, diag390 }));
    expect(diag390.pageCount).toBeGreaterThan(0);
    expect(diag390.scroll).toBeLessThanOrEqual(diag390.viewport);
    await page.screenshot({ path: join(VISUAL_DIR, 'profile-390x844.png'), fullPage: true });

    // Original 200% acceptance case: CSS zoom 2 on a 390 viewport (document width must fit).
    await page.goto(`/o/${process.env['E2E_ORG_SLUG'] ?? 'tup'}/dashboard`);
    await expect(page.getByRole('button', { name: /Menú de cuenta/ })).toBeVisible();
    await page.evaluate(() => {
      document.documentElement.style.zoom = '2';
    });
    const baselineZoom = await measure();
    await page.evaluate(() => {
      document.documentElement.style.zoom = '';
    });
    await page.goto(gitProfileUrl);
    await expect(
      page.getByRole('heading', { name: 'Mis credenciales de Git', level: 1 }),
    ).toBeVisible();
    await page.evaluate(() => {
      document.documentElement.style.zoom = '2';
    });
    const diagZoom = await page.evaluate(() => {
      const viewport = window.innerWidth;
      const rectOf = (element: Element) => {
        const rect = element.getBoundingClientRect();
        const node = element as HTMLElement;
        return {
          tag: element.tagName.toLowerCase(),
          className: node.className,
          right: Math.round(rect.right),
          scroll: node.scrollWidth,
          client: node.clientWidth,
        };
      };
      const topbar = document.querySelector('generic-topbar');
      const bar = topbar?.querySelector('.bar') ?? null;
      const breadcrumb = topbar?.querySelector('nav') ?? null;
      const own = [
        ...document.querySelectorAll(
          'app-git-credentials-page, app-git-credentials-page .page, app-git-credentials-page .filters, app-git-credentials-page .filters > *, app-git-credentials-page .toolbar > *',
        ),
      ].map(rectOf);
      const wide = [...document.querySelectorAll('*')]
        .filter(element => element.getBoundingClientRect().right > viewport + 1)
        .slice(0, 20)
        .map(rectOf);
      return {
        viewport,
        scroll: document.documentElement.scrollWidth,
        pageCount: document.querySelectorAll('app-git-credentials-page').length,
        topbar: topbar ? rectOf(topbar) : null,
        bar: bar ? rectOf(bar) : null,
        breadcrumb: breadcrumb ? rectOf(breadcrumb) : null,
        own,
        wide,
      };
    });
    console.log('reflow200', JSON.stringify({ baselineZoom, diagZoom }));
    await page.screenshot({ path: join(VISUAL_DIR, 'profile-200pct-zoom.png'), fullPage: true });
    expect(diagZoom.pageCount).toBeGreaterThan(0);
    expect(diagZoom.scroll).toBeLessThanOrEqual(diagZoom.viewport);
    await page.evaluate(() => {
      document.documentElement.style.zoom = '';
    });

    // Additional diagnostic only: 195 CSS px approximates a 200% browser zoom of a 390 pane.
    // It is not the acceptance case and its screenshot is not labelled as the 200% run.
    await page.setViewportSize({ width: 195, height: 422 });
    await page.goto(`/o/${process.env['E2E_ORG_SLUG'] ?? 'tup'}/dashboard`);
    await expect(page.getByRole('button', { name: /Menú de cuenta/ })).toBeVisible();
    const baseline195 = await measure();
    await page.goto(gitProfileUrl);
    await expect(
      page.getByRole('heading', { name: 'Mis credenciales de Git', level: 1 }),
    ).toBeVisible();
    const diag195 = await measure(
      'app-git-credentials-page, app-git-credentials-page .page, app-git-credentials-page .filters, app-git-credentials-page .filters > *, app-git-credentials-page .toolbar > *',
    );
    console.log('reflow195-diagnostic', JSON.stringify({ baseline195, diag195 }));
    await page.screenshot({
      path: join(VISUAL_DIR, 'profile-195-reflow-diagnostic.png'),
      fullPage: true,
    });
    await page.setViewportSize({ width: 390, height: 844 });
    await page.setViewportSize({ width: 1919, height: 906 });
    await page.goto(gitProfileUrl);
    await expect(
      page.getByRole('heading', { name: 'Mis credenciales de Git', level: 1 }),
    ).toBeVisible();

    await page.getByRole('button', { name: /Menú de cuenta/ }).click();
    await page.screenshot({
      path: join(VISUAL_DIR, 'profile-account-menu.png'),
      fullPage: false,
    });
    await page.getByRole('button', { name: 'Oscuro' }).first().click();
    await page.screenshot({ path: join(VISUAL_DIR, 'profile-1919x906-dark.png'), fullPage: true });

    await page.emulateMedia({ reducedMotion: 'reduce' });
    const viewDetail = page.getByRole('button', { name: 'Ver detalle de Notebook personal' });
    await expect(viewDetail).toBeVisible();

    await viewDetail.focus();
    await page.keyboard.press('Enter');
    await expect(page.getByRole('dialog')).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(page.getByRole('dialog')).not.toBeVisible();
    await expect(viewDetail).toBeFocused();

    await page.getByRole('button', { name: 'Revocar todas mis credenciales' }).click();
    const confirm = page.getByRole('alertdialog');
    await expect(confirm).toBeVisible();
    const focused = await page.evaluate(() => document.activeElement?.textContent?.trim() ?? '');
    expect(focused).toContain('Cancelar');
    await page.keyboard.press('Escape');
    await expect(confirm).not.toBeVisible();
    await page.screenshot({
      path: join(VISUAL_DIR, 'profile-dark-reduced-motion.png'),
      fullPage: true,
    });
  });

  test('the edit page Clonar drawer creates a group and sends the exact v1 request', async ({
    page,
    backend,
  }) => {
    const editor = new FakeGitProfileBackend();
    await editor.installEditor(page);
    await page.setViewportSize({ width: 1919, height: 906 });
    await page.goto(cloneEditUrl);

    const cloneButton = page.getByRole('button', { name: 'Clonar', exact: true });
    await expect(cloneButton).toBeVisible({ timeout: 90_000 });
    await cloneButton.click();

    const drawer = page.getByRole('dialog');
    await expect(drawer).toBeVisible();
    await drawer.getByRole('textbox', { name: 'Nombre del dispositivo' }).fill('Notebook E2E');
    await drawer.getByRole('button', { name: 'Solo lectura' }).click();

    const groupPicker = drawer.getByRole('combobox', { name: 'Grupo' });
    await groupPicker.fill('Grupo E2E');
    await expect(drawer.getByRole('option', { name: 'Crear grupo «Grupo E2E»' })).toBeVisible();
    await groupPicker.press('Enter');

    await expect
      .poll(
        () =>
          editor.writes.find(
            write => write.method === 'POST' && write.path.endsWith('/credential-groups'),
          )?.body,
      )
      .toEqual({ name: 'Grupo E2E' });

    await drawer.getByRole('combobox', { name: 'Vencimiento' }).selectOption('custom');
    const date = drawer.getByRole('textbox', { name: 'Fecha' });
    await date.fill('20/12/2099');
    await expect(date).toHaveValue('20/12/2099');
    const timeZone = await page.evaluate(
      () => Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC',
    );

    await page.screenshot({
      path: join(VISUAL_DIR, 'clone-drawer-form.png'),
      fullPage: false,
    });
    await drawer.getByRole('button', { name: 'Generar comando' }).click();

    await expect
      .poll(
        () =>
          editor.writes.find(
            write => write.method === 'POST' && write.path.endsWith('/git-local/authorizations'),
          )?.body,
      )
      .toEqual({
        device_label: 'Notebook E2E',
        group_id: editor.groups.at(-1)?.group_id,
        access_mode: 'READ_ONLY',
        expiration: {
          mode: 'DATE',
          expires_on: '2099-12-20',
          time_zone: timeZone,
        },
      });

    await drawer.getByRole('button', { name: 'Windows (PowerShell)' }).click();
    await expect(drawer.getByText('short windows')).toBeVisible();
    await page.screenshot({ path: join(VISUAL_DIR, 'clone-drawer-1919x906.png'), fullPage: false });
  });

  test('clone drawer sends the default, every day preset and NEVER with exact bodies', async ({
    page,
    backend,
  }) => {
    test.setTimeout(180_000);
    const editor = new FakeGitProfileBackend();
    await editor.installEditor(page);
    await page.setViewportSize({ width: 1919, height: 906 });
    await page.goto(cloneEditUrl);
    const cloneButton = page.getByRole('button', { name: 'Clonar', exact: true });
    await expect(cloneButton).toBeVisible({ timeout: 90_000 });

    const authWrites = (): GitWrite[] =>
      editor.writes.filter(write => write.path.endsWith('/git-local/authorizations'));

    async function openAndName(): Promise<ReturnType<typeof page.getByRole>> {
      await cloneButton.click();
      const drawer = page.getByRole('dialog');
      await expect(drawer).toBeVisible();
      await drawer.getByRole('textbox', { name: 'Nombre del dispositivo' }).fill('Notebook E2E');
      return drawer;
    }

    async function issue(selectValue?: string): Promise<Record<string, unknown>> {
      const drawer = await openAndName();
      if (selectValue) {
        await drawer.getByRole('combobox', { name: 'Vencimiento' }).selectOption(selectValue);
      }
      const before = authWrites().length;
      await drawer.getByRole('button', { name: 'Generar comando' }).click();
      await expect.poll(() => authWrites().length).toBe(before + 1);
      const body = authWrites().at(-1)?.body as Record<string, unknown>;
      await page.keyboard.press('Escape');
      await expect(drawer).not.toBeVisible();
      return body;
    }

    expect(await issue()).toEqual({
      device_label: 'Notebook E2E',
      group_id: null,
      access_mode: 'READ_WRITE',
      expiration: { mode: 'DAYS', days: 180 },
    });

    for (const days of [7, 15, 30, 90, 180]) {
      expect(await issue(String(days))).toEqual({
        device_label: 'Notebook E2E',
        group_id: null,
        access_mode: 'READ_WRITE',
        expiration: { mode: 'DAYS', days },
      });
    }

    expect(await issue('never')).toEqual({
      device_label: 'Notebook E2E',
      group_id: null,
      access_mode: 'READ_WRITE',
      expiration: { mode: 'NEVER' },
    });
  });

  test('the kit calendar is keyboard operable and focus returns to its trigger', async ({
    page,
    backend,
  }) => {
    const editor = new FakeGitProfileBackend();
    await editor.installEditor(page);
    await page.setViewportSize({ width: 1919, height: 906 });
    await page.goto(cloneEditUrl);
    const cloneButton = page.getByRole('button', { name: 'Clonar', exact: true });
    await expect(cloneButton).toBeVisible({ timeout: 90_000 });
    await cloneButton.click();

    const drawer = page.getByRole('dialog');
    await expect(drawer).toBeVisible();
    await drawer.getByRole('textbox', { name: 'Nombre del dispositivo' }).fill('Notebook E2E');
    await drawer.getByRole('combobox', { name: 'Vencimiento' }).selectOption('custom');

    const picker = drawer.getByRole('button', { name: 'Abrir calendario' });
    await picker.click();
    const calendar = page.getByRole('grid');
    await expect(calendar).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(calendar).not.toBeVisible();
    await expect(picker).toBeFocused();

    await picker.click();
    await expect(calendar).toBeVisible();
    await page.keyboard.press('PageDown');
    await page.keyboard.press('Enter');
    await expect(calendar).not.toBeVisible();
    const date = drawer.getByRole('textbox', { name: 'Fecha' });
    await expect(date).not.toHaveValue('');
    const typed = await date.inputValue();
    const [day, month, year] = typed.split('/');
    const expiresOn = `${year}-${month}-${day}`;
    const timeZone = await page.evaluate(
      () => Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC',
    );
    await drawer.getByRole('button', { name: 'Generar comando' }).click();
    await expect
      .poll(
        () => editor.writes.find(write => write.path.endsWith('/git-local/authorizations'))?.body,
      )
      .toEqual({
        device_label: 'Notebook E2E',
        group_id: null,
        access_mode: 'READ_WRITE',
        expiration: { mode: 'DATE', expires_on: expiresOn, time_zone: timeZone },
      });
  });

  test('a failed inline group create blocks the bootstrap until an explicit ungrouped choice', async ({
    page,
    backend,
  }) => {
    const editor = new FakeGitProfileBackend();
    editor.groupCreateFailure = true;
    await editor.installEditor(page);
    await page.setViewportSize({ width: 1919, height: 906 });
    await page.goto(cloneEditUrl);
    const cloneButton = page.getByRole('button', { name: 'Clonar', exact: true });
    await expect(cloneButton).toBeVisible({ timeout: 90_000 });
    await cloneButton.click();

    const drawer = page.getByRole('dialog');
    await expect(drawer).toBeVisible();
    await drawer.getByRole('textbox', { name: 'Nombre del dispositivo' }).fill('Notebook E2E');
    const groupPicker = drawer.getByRole('combobox', { name: 'Grupo' });
    await groupPicker.fill('Grupo E2E');
    await expect(drawer.getByRole('option', { name: 'Crear grupo «Grupo E2E»' })).toBeVisible();
    await groupPicker.press('Enter');

    await page.screenshot({
      path: join(VISUAL_DIR, 'clone-group-create-failure.png'),
      fullPage: false,
    });
    await expect(
      drawer.getByText('Ya existe un grupo con ese nombre', { exact: false }),
    ).toBeVisible();
    const generate = drawer.getByRole('button', { name: 'Generar comando' });
    await expect(generate).toBeDisabled();
    expect(editor.writes.filter(write => write.path.endsWith('/git-local/authorizations'))).toEqual(
      [],
    );

    await groupPicker.click();
    await drawer.getByRole('option', { name: 'Sin grupo' }).click();
    await expect(generate).toBeEnabled();
    await generate.click();
    await expect
      .poll(
        () => editor.writes.find(write => write.path.endsWith('/git-local/authorizations'))?.body,
      )
      .toEqual({
        device_label: 'Notebook E2E',
        group_id: null,
        access_mode: 'READ_WRITE',
        expiration: { mode: 'DAYS', days: 180 },
      });
  });

  test('a later-page group and a failed next page keep the chosen group', async ({
    page,
    backend,
  }) => {
    const editor = new FakeGitProfileBackend();
    editor.groups = Array.from({ length: 9 }, (_, index) => ({
      group_id: `77777777-7777-4777-8777-${String(index + 1).padStart(12, '0')}`,
      name: `Grupo ${index + 1}`,
      created_at: '2026-11-01T13:00:00Z',
      updated_at: '2026-11-01T13:00:00Z',
      credential_count: 0,
      active_count: 0,
      expired_count: 0,
      revoked_count: 0,
      pending_bootstrap_count: 0,
    }));
    await editor.installEditor(page);
    await page.setViewportSize({ width: 1919, height: 906 });
    await page.goto(cloneEditUrl);
    const cloneButton = page.getByRole('button', { name: 'Clonar', exact: true });
    await expect(cloneButton).toBeVisible({ timeout: 90_000 });
    await cloneButton.click();

    const drawer = page.getByRole('dialog');
    await expect(drawer).toBeVisible();
    await drawer.getByRole('textbox', { name: 'Nombre del dispositivo' }).fill('Notebook E2E');
    await drawer.getByRole('button', { name: 'Página siguiente' }).click();
    const groupSelect = drawer.getByRole('combobox', { name: 'Grupo' });
    await groupSelect.click();
    await drawer.getByRole('option', { name: 'el equipo del módulo' }).click();

    editor.groupListFailure = true;
    await groupSelect.fill('grupo');
    await expect(drawer.getByText('No se pudieron cargar tus credenciales de Git')).toBeVisible();
    await expect(groupSelect).toHaveValue('grupo');

    await drawer.getByRole('button', { name: 'Generar comando' }).click();
    await expect
      .poll(
        () => editor.writes.find(write => write.path.endsWith('/git-local/authorizations'))?.body,
      )
      .toEqual({
        device_label: 'Notebook E2E',
        group_id: '77777777-7777-4777-8777-000000000009',
        access_mode: 'READ_WRITE',
        expiration: { mode: 'DAYS', days: 180 },
      });
  });
});
