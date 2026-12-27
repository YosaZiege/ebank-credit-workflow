import assert from 'node:assert/strict';
import { execFileSync, spawnSync } from 'node:child_process';
import { mkdirSync } from 'node:fs';
import { test } from 'node:test';
import { setTimeout as wait } from 'node:timers/promises';
import { chromium } from 'playwright';

const gateway = 'http://localhost:9999';
const tokenUrl = 'http://localhost:8080/realms/ebank/protocol/openid-connect/token';
const topic = 'credit.events.v1';
const screenshotDir = new URL('../../docs/screenshots/', import.meta.url);
const compose = (args, opts = {}) => execFileSync('docker', ['compose', ...args], { encoding: 'utf8', timeout: 25000, ...opts });
const kafka = (script, ...args) => ['exec', '-T', 'kafka', `/opt/kafka/bin/${script}.sh`, '--bootstrap-server', 'kafka:29092', ...args];
const body = async (response, code = 200) => {
  assert.equal(response.status, code, `${response.url}: expected HTTP ${code}`);
  return response.json();
};

async function until(fn, message) {
  for (let i = 0; i < 35; i++) {
    try { if (await fn()) return; } catch { /* allow startup and Kafka rebalance */ }
    await wait(750);
  }
  assert.fail(message);
}

async function login(browser, username, password) {
  const page = await browser.newPage({ viewport: { width: 1440, height: 1080 } });
  await page.goto('http://localhost:4200/credits');
  await page.getByRole('button', { name: 'Se connecter' }).click();
  await page.locator('#username').fill(username);
  await page.locator('#password').fill(password);
  const tokenResponse = page.waitForResponse(r => r.url() === tokenUrl && r.status() === 200);
  await page.locator('#kc-login').click();
  const { access_token: token } = await (await tokenResponse).json();
  await page.getByRole('button', { name: 'Se déconnecter' }).waitFor();
  return { page, token };
}

const request = (token, path, data) => fetch(`${gateway}${path}`, {
  method: data === undefined ? 'GET' : 'POST',
  headers: { ...(token ? { Authorization: `Bearer ${token}` } : {}), 'Content-Type': 'application/json' },
  ...(data === undefined ? {} : { body: JSON.stringify(data) })
});

function rpc(token, method, params, id) {
  const out = compose(['exec', '-T', 'credit-service', 'curl', '-sfS', '--max-time', '8',
    '-H', `Authorization: Bearer ${token}`, '-H', 'Content-Type: application/json',
    '-H', 'Accept: application/json, text/event-stream', '-H', 'MCP-Protocol-Version: 2025-03-26',
    '--data-binary', '@-', 'http://127.0.0.1:8084/mcp'],
  { input: JSON.stringify({ jsonrpc: '2.0', method, params, ...(id ? { id } : {}) }) });
  if (!out.trim()) return;
  const sse = out.split('\n').find(line => line.startsWith('data:'));
  const reply = JSON.parse(sse ? sse.slice(5).trim() : out);
  assert.ok(!reply.error, JSON.stringify(reply.error));
  return reply.result;
}

function tool(token, name, args) {
  const result = rpc(token, 'tools/call', { name, arguments: args }, 2);
  assert.ok(!result.isError, JSON.stringify(result));
  const text = result.content.find(content => content.type === 'text').text;
  try { return JSON.parse(text); } catch { return text; }
}

test('credit demo: PKCE, two channels, roles, restart, replay and Telegram status', { timeout: 180000 }, async (t) => {
  await until(async () => {
    const [frontend, oidc, api] = await Promise.all([
      fetch('http://localhost:4200/credits', { signal: AbortSignal.timeout(2000) }),
      fetch('http://localhost:8080/realms/ebank/.well-known/openid-configuration', { signal: AbortSignal.timeout(2000) }),
      fetch(`${gateway}/api/credit/client/requests`, { signal: AbortSignal.timeout(2000) })
    ]);
    return frontend.ok && oidc.ok && api.status === 401;
  }, 'Angular, Keycloak and the credit gateway must be running before the demo');
  const browser = await chromium.launch();
  t.after(() => browser.close());
  const client = await login(browser, 'client-demo', 'ClientDemo-2026!');
  const advisor = await login(browser, 'conseiller-demo', 'ConseillerDemo-2026!');
  const other = await login(browser, 'autre-client', 'AutreDemo-2026!');
  const { page } = client;
  const mine = '/api/credit/client/requests';
  assert.equal((await request(null, mine)).status, 401);
  const existing = await body(await request(client.token, mine));

  await page.getByLabel('Montant (MAD)').fill('18500.50');
  await page.getByLabel('Durée (mois)').fill('24');
  await page.getByRole('button', { name: 'Vérifier la demande' }).click();
  assert.equal((await body(await request(client.token, mine))).length, existing.length);
  const angularResponse = page.waitForResponse(r => r.url() === gateway + mine && r.status() === 201);
  await page.getByRole('button', { name: 'Confirmer le dépôt' }).click();
  const angular = await (await angularResponse).json();

  const linkResponse = page.waitForResponse(r => r.url().endsWith('/telegram-link') && r.status() === 201);
  await page.getByRole('button', { name: 'Générer un code' }).click();
  const { code } = await (await linkResponse).json();
  const secret = process.env.CREDIT_BOT_SECRET || 'local-demo-only-change-me';
  const bot = (await body(await fetch(tokenUrl, { method: 'POST', headers: {
    Authorization: `Basic ${Buffer.from(`credit-telegram:${secret}`).toString('base64')}`,
    'Content-Type': 'application/x-www-form-urlencoded'
  }, body: 'grant_type=client_credentials' }))).access_token;
  rpc(bot, 'initialize', { protocolVersion: '2025-03-26', capabilities: {}, clientInfo: { name: 'credit-e2e', version: '1' } }, 1);
  rpc(bot, 'notifications/initialized', {});
  assert.equal((await request(bot, mine)).status, 403);
  assert.match(tool(bot, 'link_telegram', { telegramId: 99900123, code }), /associé\.$/);
  assert.match(tool(bot, 'link_telegram', { telegramId: 99900124, code }), /invalide/);
  const otherCode = await body(await request(other.token, '/api/credit/client/telegram-link', {}), 201);
  assert.match(tool(bot, 'link_telegram', { telegramId: 99900124, code: otherCode.code }), /associé\.$/);
  const args = { telegramId: 99900123, amount: 27000, durationMonths: 36, confirmationId: crypto.randomUUID() };
  const telegram = tool(bot, 'submit_credit', args);
  assert.ok(telegram.reference);
  assert.equal(tool(bot, 'submit_credit', args).reference, telegram.reference);
  assert.equal((await body(await request(client.token, mine))).length, existing.length + 2);
  assert.equal((await request(other.token, `${mine}/${telegram.reference}`)).status, 404);
  assert.equal((await request(client.token, '/api/credit/advisor/dashboard')).status, 403);
  const decisionPath = `/api/credit/advisor/requests/${telegram.reference}/decision`;
  const decision = { status: 'ACCEPTED', reason: 'Dossier fictif complet' };
  assert.equal((await request(client.token, decisionPath, decision)).status, 403);
  const initial = await body(await request(advisor.token, '/api/credit/advisor/dashboard'));
  const filter = '?from=2090-01-01T00:00:00Z&until=2090-02-01T00:00:00Z';
  assert.deepEqual(await body(await request(advisor.token, `/api/credit/advisor/dashboard${filter}`)),
    { pending: 0, accepted: 0, refused: 0, averageDecisionSeconds: null });

  compose(['stop', 'credit-notifications']);
  try {
    await advisor.page.getByRole('button', { name: 'Actualiser' }).click();
    await advisor.page.getByRole('row').filter({ hasText: angular.reference }).waitFor();
    await advisor.page.getByRole('row').filter({ hasText: telegram.reference }).getByRole('button', { name: 'Traiter' }).click();
    await advisor.page.getByLabel('Motif').fill(decision.reason);
    await advisor.page.getByRole('button', { name: 'Enregistrer la décision' }).click();
    await advisor.page.getByText('Décision enregistrée.').waitFor();
    assert.equal((await request(advisor.token, decisionPath, decision)).status, 409);
  } finally { compose(['start', 'credit-notifications']); }
  const updated = await body(await request(advisor.token, '/api/credit/advisor/dashboard'));
  assert.equal(updated.pending, initial.pending - 1);
  assert.equal(updated.accepted, initial.accepted + 1);
  assert.ok(updated.averageDecisionSeconds >= 0);
  assert.match(tool(bot, 'credit_status', { telegramId: 99900123, reference: telegram.reference }), /Acceptée/);
  assert.equal(tool(bot, 'credit_status', { telegramId: 99900124, reference: telegram.reference }), 'Demande introuvable.');

  const inbox = async () => (await body(await request(client.token, '/api/notifications'))).filter(n => n.reference === telegram.reference);
  await until(async () => (await inbox()).length === 1, 'notification after restart');
  const records = spawnSync('docker', ['compose', ...kafka('kafka-console-consumer', '--topic', topic,
    '--from-beginning', '--timeout-ms', '3500', '--property', 'print.key=true')], { encoding: 'utf8', timeout: 20000 }).stdout;
  const line = records.split('\n').find(line => line.startsWith(`${telegram.reference}\t`) && line.includes('"type":"DECIDED"'));
  for (const ref of [angular.reference, telegram.reference]) {
    assert.ok(records.split('\n').some(line => line.startsWith(`${ref}\t`) && line.includes('"type":"CREATED"')),
      'Kafka creation with the reference as the key');
  }
  assert.ok(line, 'Kafka decision with the reference as the key');
  compose(kafka('kafka-console-producer', '--topic', topic, '--property', 'parse.key=true', '--property', 'key.separator=|'),
    { input: `${line.replace('\t', '|')}\n` });
  await until(() => {
    const group = compose(kafka('kafka-consumer-groups', '--describe', '--group', 'credit-notifications-v1'));
    const rows = group.split('\n').filter(row => row.startsWith('credit-notifications-v1'));
    return rows.length === 3 && rows.every(row => row.trim().split(/\s+/)[5] === '0');
  }, 'notifications consumer caught up after replay');
  assert.equal((await inbox()).length, 1);
  assert.equal((await body(await request(other.token, '/api/notifications'))).filter(n => n.reference === telegram.reference).length, 0);

  await page.reload(); // removes the one-time link code from the screen
  await page.getByRole('button', { name: 'Se connecter', exact: true }).click();
  await page.getByRole('row').filter({ hasText: telegram.reference }).getByText('Acceptée').waitFor();
  await page.getByRole('article').filter({ hasText: telegram.reference }).waitFor();
  if (process.env.CREDIT_SCREENSHOTS === '1') {
    mkdirSync(screenshotDir, { recursive: true });
    await page.screenshot({ path: new URL('espace-client.png', screenshotDir).pathname, fullPage: true });
    await advisor.page.screenshot({ path: new URL('tableau-conseiller.png', screenshotDir).pathname, fullPage: true });
  }
});
