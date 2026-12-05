import { mkdir, writeFile } from 'node:fs/promises';
import { join } from 'node:path';

const cases = [
  ['home', '/'],
  ['home-repair-slide', '/', (page) => page.getByRole('button', { name: '隐患整改', exact: true }).click()],
  ['home-plan-slide', '/', (page) => page.getByRole('button', { name: '检查计划', exact: true }).click()],
  ['notices', '/notices'],
  ['notice-detail', '/notices/winter-inspection'],
  ['login', '/login'],
  ['todos', '/todos'],
  ['task-list', '/tasks'],
  ['task-publish', '/tasks/new'],
  ['task-archived', '/tasks/JC-001'],
  ['issue-list', '/issues'],
  ['issue-overdue', '/issues?late=1'],
  ['issue-report', '/issues/new'],
  ['issue-repair', '/issues/GD-001'],
  ['issue-review', '/issues/GD-002'],
  ['issue-photo', '/issues/GD-002', (page) => page.getByRole('button', { name: '清理后的通道', exact: true }).first().click()],
  ['stats', '/stats'],
  ['places', '/settings/places'],
  ['place-edit', '/settings/places/P-01'],
  ['place-new', '/settings/places/new'],
  ['templates', '/settings/templates'],
  ['template-edit', '/settings/templates/M-01'],
  ['template-new', '/settings/templates/new'],
  ['accounts', '/settings/accounts'],
  ['account-edit', '/settings/accounts/U-02'],
  ['account-new', '/settings/accounts/new'],
  ['unknown-route', '/missing'],
  ['inspector-task', (width) => width === 1440 ? '/tasks/JC-003' : '/tasks/JC-002', null, 'U-02'],
  ['urgent-form', '/issues/new', async (page) => {
    await page.getByLabel('场所').first().selectOption('P-02');
    await page.getByLabel('优先级').selectOption('紧急');
  }, 'U-02'],
  ['unauthorized', '/settings/places', null, 'U-02'],
  ['inspector-report', (width) => width === 1440 ? '/tasks/JC-003' : '/tasks/JC-002', async (page) => {
    await page.locator('.choice').filter({ hasText: '异常' }).first().click();
    await page.getByRole('button', { name: '保存并上报此项异常' }).click();
    await page.getByRole('heading', { name: '检查异常上报', exact: true }).waitFor();
  }, 'U-02'],
];

async function selectInspector(page, url) {
  await page.goto(url);
  await page.locator('.account-link').click();
  await page.getByLabel('选择账号').selectOption('U-02');
  await page.getByRole('button', { name: '切换到该账号' }).click();
  await page.locator('.account-link').filter({ hasText: '林晨' }).waitFor();
}

async function observe(page, url, state, destination) {
  await page.bringToFront();
  await page.goto(url, { waitUntil: 'networkidle' });
  await page.locator('main h1').waitFor();
  if (state) await state(page);
  await page.waitForLoadState('networkidle');
  await page.mouse.move(0, 0);
  await page.evaluate(async () => {
    await document.fonts.ready;
    await Promise.all([...document.images].map((image) => image.decode().catch(() => {})));
    window.scrollTo(0, 0);
    await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)));
  });
  const elements = await page.evaluate(() => {
    const boxes = {};
    for (const selector of ['.header-row', '.nav', 'main h1', '.cover', '.cover__band', '.news-grid', '.page-banner', '.filters', '.table-wrap', '.work-grid', '.auth', 'footer']) {
      const element = document.querySelector(selector);
      if (!element) continue;
      const { x, y, width, height } = element.getBoundingClientRect();
      const { backgroundColor, color, fontSize } = getComputedStyle(element);
      boxes[selector] = { x, y, width, height, backgroundColor, color, fontSize };
    }
    return {
      heading: document.querySelector('main h1').textContent.trim(),
      dialog: Boolean(document.querySelector('dialog[open]')),
      horizontalOverflow: document.documentElement.scrollWidth > innerWidth,
      boxes,
    };
  });
  const screenshot = await page.screenshot({ path: destination, fullPage: !elements.dialog, animations: 'disabled', caret: 'hide' });
  return { elements, bytes: screenshot.toString('base64') };
}

async function difference(page, expected, actual) {
  return page.evaluate(async ([expected, actual]) => {
    async function decode(bytes) {
      const image = new Image();
      image.src = 'data:image/png;base64,' + bytes;
      await image.decode();
      return image;
    }
    const images = await Promise.all([decode(expected), decode(actual)]);
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(...images.map((image) => image.width));
    canvas.height = Math.max(...images.map((image) => image.height));
    const context = canvas.getContext('2d', { willReadFrequently: true });
    const [left, right] = images.map((image) => {
      context.clearRect(0, 0, canvas.width, canvas.height);
      context.drawImage(image, 0, 0);
      return context.getImageData(0, 0, canvas.width, canvas.height).data;
    });
    const output = context.createImageData(canvas.width, canvas.height);
    let changed = 0;
    for (let index = 0; index < left.length; index += 4) {
      const same = left[index] === right[index] && left[index + 1] === right[index + 1]
        && left[index + 2] === right[index + 2] && left[index + 3] === right[index + 3];
      if (!same) changed++;
      output.data[index] = same ? 245 : 205;
      output.data[index + 1] = same ? 245 : 24;
      output.data[index + 2] = same ? 245 : 63;
      output.data[index + 3] = 255;
    }
    context.putImageData(output, 0, 0);
    return {
      changed, total: canvas.width * canvas.height,
      image: canvas.toDataURL('image/png').split(',')[1],
      dimensions: images.map(({ width, height }) => [width, height]),
    };
  }, [expected, actual]);
}

export async function verifyVisual(browser, app, reference, evidence, seedTime) {
  const folder = join(evidence, 'visual');
  await mkdir(folder);
  const rows = [];
  const compute = await browser.newPage();
  try {
    for (const [width, height] of [[1440, 900], [390, 844]]) {
      const options = { viewport: { width, height }, deviceScaleFactor: 1, locale: 'zh-CN', timezoneId: 'Asia/Shanghai' };
      const [implementation, baseline] = await Promise.all([browser.newPage(options), browser.newPage(options)]);
      const errors = [];
      try {
        for (const page of [implementation, baseline]) {
          await page.clock.setFixedTime(seedTime);
          page.setDefaultTimeout(5000);
          page.on('pageerror', (error) => errors.push(error.message));
        }
        let inspector = false;
        for (const [name, route, state, role] of cases) {
          const path = typeof route === 'function' ? route(width) : route;
          if (role && !inspector) {
            await Promise.all([
              selectInspector(implementation, app),
              selectInspector(baseline, reference),
            ]);
            inspector = true;
          }
          errors.length = 0;
          const key = width + '-' + name;
          const row = { key, path, account: inspector ? 'U-02' : 'U-01', viewport: [width, height] };
          const settled = [];
          for (const [page, origin, label] of [[baseline, reference, 'prototype'], [implementation, app, 'app']]) {
            const capture = await observe(page, origin + '?verify=' + name + '#' + path, state, join(folder, key + '-' + label + '.png'))
              .then((value) => ({ status: 'fulfilled', value }), (reason) => ({ status: 'rejected', reason }));
            settled.push(capture);
          }
          if (settled.some(({ status }) => status === 'rejected')) {
            row.status = 'ERROR';
            row.errors = settled.map((result) => result.status === 'rejected' ? result.reason.message : null);
          } else {
            const [{ value: expected }, { value: actual }] = settled;
            const { image, changed, total, dimensions } = await difference(compute, expected.bytes, actual.bytes);
            await writeFile(join(folder, key + '-diff.png'), Buffer.from(image, 'base64'));
            Object.assign(row, {
              status: errors.length ? 'ERROR' : changed || actual.elements.horizontalOverflow ? 'FAIL' : 'PASS',
              changed, total, dimensions, expected: expected.elements, actual: actual.elements, errors: [...errors],
            });
          }
          rows.push(row);
          await writeFile(join(folder, 'results.json'), JSON.stringify(rows, null, 2) + '\n');
          console.log(row.key, row.status, row.changed ?? '');
        }
      } finally {
        await Promise.all([implementation.context().close(), baseline.context().close()]);
      }
    }
  } finally {
    await compute.context().close();
  }
  return {
    status: rows.some((row) => row.status !== 'PASS') ? 'FAIL' : 'PASS',
    pass: rows.filter((row) => row.status === 'PASS').length,
    differences: rows.filter((row) => row.status === 'FAIL').length,
    errors: rows.filter((row) => row.status === 'ERROR').length,
    evidence: 'visual/results.json',
  };
}
