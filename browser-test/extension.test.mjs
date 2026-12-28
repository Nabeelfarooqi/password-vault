// Loads the real extension in Chromium against the real local API.
// Run from the repo root: mvn test-compile && npm --prefix browser-test test
import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { createServer } from 'node:http';
import { mkdtemp } from 'node:fs/promises';
import { createRequire } from 'node:module';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { createInterface } from 'node:readline';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const extension = path.join(root, 'browser-extension');
const classes = process.env.VAULT_CLASSES ?? ['target/classes', 'target/test-classes']
  .map(folder => path.join(root, folder)).join(path.delimiter);
const PAGE = `<!doctype html><title>Login</title><form onsubmit="return false">
  <input name="username"><input type="password" name="password"><button>Sign in</button></form>`;

let api, lines, code, site, url, context, extensionId;

async function nextLine(prefix) {
  for (;;) {
    const { value, done } = await lines.next();
    if (done) throw new Error('The API stopped');
    if (value.startsWith(prefix)) return value.slice(prefix.length).trim();
  }
}

before(async () => {
  api = spawn('java', ['-cp', classes, 'com.nabeel.vault.BrowserTestServer'], { stdio: ['pipe', 'pipe', 'inherit'] });
  lines = createInterface({ input: api.stdout })[Symbol.asyncIterator]();
  code = await nextLine('CODE');
  site = createServer((request, response) => response.setHeader('Content-Type', 'text/html').end(PAGE));
  await new Promise(resolve => site.listen(0, '127.0.0.1', resolve));
  url = `http://localhost:${site.address().port}/`;
  context = await chromium.launchPersistentContext(await mkdtemp(path.join(tmpdir(), 'vault-browser-')), {
    channel: 'chromium',
    args: [`--disable-extensions-except=${extension}`, `--load-extension=${extension}`]
  });
  const worker = context.serviceWorkers()[0] ?? await context.waitForEvent('serviceworker');
  extensionId = new URL(worker.url()).host;
});

after(async () => {
  await context?.close();
  site?.close();
  api?.stdin.end();
});

async function openLogin() {
  const page = await context.newPage();
  await page.goto(url);
  return page;
}

// The buttons are in a closed shadow root, so find them the way a person does: by where they are.
async function pressFillButton(page) {
  await page.waitForTimeout(1000);
  const box = await page.locator('input[type=password]').boundingBox();
  await page.mouse.click(box.x + box.width + 20, box.y + box.height / 2);
  await page.waitForTimeout(200);
  await page.mouse.click(box.x + 30, box.y + box.height + 28);
}

test('an unpaired extension gets nothing', async () => {
  const page = await openLogin();
  await pressFillButton(page);
  assert.equal(await page.inputValue('input[type=password]'), '');
  await page.close();
});

test('the popup rejects a wrong code and connects with the right one', async () => {
  const popup = await context.newPage();
  await popup.goto(`chrome-extension://${extensionId}/popup.html`);
  await popup.fill('#pairCode', 'wrong');
  await popup.click('#pairForm button');
  await popup.getByText("That code didn't work").waitFor();
  await popup.fill('#pairCode', code);
  await popup.click('#pairForm button');
  await popup.locator('#pair').waitFor({ state: 'hidden' });
  await popup.close();
});

test('choosing a login fills the form', async () => {
  const page = await openLogin();
  await pressFillButton(page);
  await page.waitForFunction(() => document.querySelector('[type=password]').value);
  assert.equal(await page.inputValue('input[type=password]'), 'saved-login-secret');
  assert.equal(await page.inputValue('input[name=username]'), 'nabeel');
  await page.close();
});

test('a hostile page cannot get a password', async () => {
  const page = await openLogin();
  await page.waitForTimeout(1000);
  const result = await page.evaluate(async stolenCode => {
    const attempts = {};
    for (const [name, headers] of Object.entries({ plain: {}, withCode: { Authorization: `Bearer ${stolenCode}` } })) {
      attempts[name] = await fetch('http://127.0.0.1:17431/logins', {
        method: 'POST', headers, body: new URLSearchParams({ page: 'https://github.com' })
      }).then(response => response.text(), () => 'blocked');
    }
    // Pretend to click everything the extension drew.
    for (const node of document.documentElement.children) node.click?.();
    const host = [...document.documentElement.children].at(-1);
    host.dispatchEvent(new MouseEvent('click', { bubbles: true, composed: true }));
    await new Promise(resolve => setTimeout(resolve, 500));
    return { attempts, shadow: host.shadowRoot, extensionApi: typeof chrome.storage, value: document.querySelector('[type=password]').value };
  }, code);
  assert.deepEqual(result, {
    attempts: { plain: 'blocked', withCode: 'blocked' }, shadow: null, extensionApi: 'undefined', value: ''
  });
  await page.close();
});

test('locking the vault cuts off the browser', async () => {
  api.stdin.write('\n');
  await nextLine('LOCKED');
  const page = await openLogin();
  await pressFillButton(page);
  assert.equal(await page.inputValue('input[type=password]'), '');
  await page.close();
});

test('generated passwords have every character type', () => {
  const { generatePassword } = createRequire(import.meta.url)('../browser-extension/generator.js');
  for (let i = 0; i < 500; i++) {
    assert.match(generatePassword(), /^(?=.*[A-Z])(?=.*[a-z])(?=.*\d)(?=.*[!@#$()]).{20}$/);
  }
});
