import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { createHash } from 'node:crypto';
import { once } from 'node:events';
import { createWriteStream } from 'node:fs';
import { mkdir, mkdtemp, readFile, readdir, stat, writeFile } from 'node:fs/promises';
import { createServer } from 'node:http';
import { createRequire } from 'node:module';
import { join } from 'node:path';
import { setTimeout as delay } from 'node:timers/promises';
import { fileURLToPath } from 'node:url';
import { verifyVisual } from './visual.mjs';
import { verifyJourneys } from './journeys.mjs';
import { verifyDesign } from './design.mjs';
import { verifyAccountNotices } from './account-notices.mjs';

const root = fileURLToPath(new URL('../', import.meta.url));
const mode = process.argv[2] ?? 'all';
assert(['doctor', 'visual', 'journeys', 'design', 'account-notices', 'all'].includes(mode), 'Use doctor, visual, journeys, design, account-notices or all.');
const audit = join(root, '.audit');
await mkdir(audit, { recursive: true });
const evidence = await mkdtemp(join(audit, 'nfcc-verify-'));
console.log(evidence);

const artifact = 'server/target/nfcc-server-1.0.0.jar';
const jar = join(root, artifact);
const dist = await readdir(join(root, 'web/dist'), { recursive: true })
  .catch(() => { throw new Error('Build the frontend before verification.'); });
const files = [
  artifact,
  'prototype/nfcc-spa.html',
  'prototype/overview.css',
  'prototype/overview-fire.webp',
  'docs/消防安全自查系统设计.md',
  ...dist.map((file) => join('web/dist', file)).sort(),
];
const manifest = { node: process.version, mode, sha256: {} };
for (const file of files) {
  const target = join(root, file);
  if ((await stat(target)).isFile()) {
    manifest.sha256[file.replaceAll('\\', '/')] = createHash('sha256').update(await readFile(target)).digest('hex');
  }
}
const log = createWriteStream(join(evidence, 'server.log'));
const backend = spawn(process.env.NFCC_JAVA ?? 'java', [
  '-jar', jar, '--spring.profiles.active=demo', '--server.address=127.0.0.1', '--server.port=0',
  '--spring.datasource.url=jdbc:h2:mem:nfcc_verify;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1',
  '--nfcc.secure-cookie=false', '--nfcc.upload-dir=' + join(evidence, 'uploads'),
], { cwd: join(root, 'server'), windowsHide: true });
const backendClosed = once(backend, 'close').catch(() => {});
backend.stdout.pipe(log, { end: false });
backend.stderr.pipe(log, { end: false });
let startup = '';
backend.stdout.on('data', (chunk) => { startup += chunk; });

let vite;
let prototype;
let browser;
const outcomes = {};
try {
  let api;
  for (let attempt = 0; attempt < 100 && !api; attempt++) {
    if (backend.exitCode !== null || backend.pid === undefined) throw new Error('Backend failed to start. See server.log.');
    const port = /Tomcat started on port (\d+)/.exec(startup)?.[1];
    if (port) {
      const url = 'http://127.0.0.1:' + port;
      const accounts = await fetch(url + '/api/demo/accounts', { signal: AbortSignal.timeout(1500) })
        .then((response) => response.json()).catch(() => []);
      if (accounts?.some?.((account) => account.id === 'U-08')) api = url;
    }
    if (!api) await delay(300);
  }
  assert(api, 'Timed out waiting for demo seed. See server.log.');

  const web = join(root, 'web');
  const { preview } = await import('../web/node_modules/vite/dist/node/index.js');
  process.env.NFCC_API_TARGET = api;
  vite = await preview({ root: web, configFile: join(web, 'vite.config.js'), preview: { host: '127.0.0.1', port: 0 } });
  const app = 'http://127.0.0.1:' + vite.httpServer.address().port + '/';
  const assets = new Map([
    ['/', ['nfcc-spa.html', 'text/html; charset=utf-8']],
    ['/overview.css', ['overview.css', 'text/css']],
    ['/overview-fire.webp', ['overview-fire.webp', 'image/webp']],
  ]);
  prototype = createServer(async (request, response) => {
    const asset = assets.get(new URL(request.url, 'http://127.0.0.1').pathname);
    if (!asset) { response.writeHead(404).end(); return; }
    try {
      const body = await readFile(join(root, 'prototype', asset[0]));
      response.writeHead(200, { 'Content-Type': asset[1] }).end(body);
    } catch (error) {
      response.writeHead(500).end(error.message);
    }
  });
  prototype.listen(0, '127.0.0.1');
  await once(prototype, 'listening');
  const reference = 'http://127.0.0.1:' + prototype.address().port + '/';

  assert.equal((await fetch(app)).status, 200);
  assert.equal((await fetch(reference)).status, 200);
  const session = await fetch(app + 'api/auth/demo', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ account: 'U-01' }),
  });
  assert.equal(session.status, 200);
  const { token } = await session.json();
  const tasks = await fetch(app + 'api/tasks', { headers: { Authorization: 'Bearer ' + token } });
  assert.equal(tasks.status, 200);
  const seedTask = (await tasks.json()).find((task) => task.id === 'JC-001');
  assert(seedTask?.submitted, 'Demo task JC-001 must be archived.');
  const seedTime = new Date(Date.parse(seedTask.submitted) + 48 * 60 * 60 * 1000);
  manifest.visualSeedTime = seedTime.toISOString();
  outcomes.doctor = { status: 'PASS', app, api, reference, account: 'U-01', task: 'JC-001' };

  if (['all', 'visual', 'journeys', 'account-notices'].includes(mode)) {
    const dependencies = process.env.NFCC_BROWSER_DEPS ?? join(root, 'server/target/browser');
    const require = createRequire(join(dependencies, 'package.json'));
    const { chromium } = require('playwright-core');
    browser = await chromium.launch({
      headless: true,
      args: ['--disable-gpu'],
      ...(process.env.NFCC_CHROME ? { executablePath: process.env.NFCC_CHROME } : { channel: 'chrome' }),
    });
    manifest.chromium = browser.version();
    manifest.playwrightCore = require('playwright-core/package.json').version;
  }
  const suite = {
    visual: () => verifyVisual(browser, app, reference, evidence, seedTime),
    journeys: () => verifyJourneys(browser, app, root, evidence),
    'account-notices': () => verifyAccountNotices(browser, app, root, evidence),
    design: () => verifyDesign(api, root, evidence),
  };
  for (const name of ['visual', 'design', 'journeys', 'account-notices']) {
    if (mode !== 'all' && mode !== name) continue;
    try {
      outcomes[name] = await suite[name]();
    } catch (error) {
      outcomes[name] = { status: 'ERROR', error: error.stack };
    }
    console.log(name, outcomes[name].status);
  }
} catch (error) {
  outcomes.startup = { status: 'ERROR', error: error.stack };
  console.error(error.message);
} finally {
  await browser?.close().catch(console.error);
  if (prototype?.listening) await new Promise((resolve) => prototype.close(resolve));
  if (vite?.httpServer.listening) await new Promise((resolve) => vite.httpServer.close(resolve));
  if (backend.exitCode === null) backend.kill();
  await backendClosed;
  log.end();
  await once(log, 'finish');
  await writeFile(join(evidence, 'manifest.json'), JSON.stringify(manifest, null, 2) + '\n');
  await writeFile(join(evidence, 'result.json'), JSON.stringify(outcomes, null, 2) + '\n');
}
if (Object.values(outcomes).some(({ status }) => status !== 'PASS')) process.exitCode = 1;
