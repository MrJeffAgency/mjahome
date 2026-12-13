'use strict';
// Web gamepad: the pad page on the second phone, its press/repeat sending, and the relay endpoint.
const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const {createMockServer} = require('./dashboard-mock/server.cjs');
const html = fs.readFileSync('app/src/main/assets/dashboard.html', 'utf8');
const script = html.split('<script>')[1].split('</script>')[0];
const slice = (from, to) => script.slice(script.indexOf(from), script.indexOf(to));
const BUTTONS = ['up', 'down', 'left', 'right', 'triangle', 'circle', 'square', 'cross', 'l', 'r', 'select', 'start'];

test('gamepad copy exists in every Movies page language', () => {
  const catalogues = slice('const libraryCopy = {', 'function libraryLang()');
  const libraryCopy = vm.runInContext(
    `(${catalogues.slice(catalogues.indexOf('{'), catalogues.lastIndexOf('}') + 1)})`, vm.createContext({}));
  for (const lang of ['en', 'pt-BR', 'it', 'de', 'ar']) {
    for (const key of ['gamepadTitle', 'gamepadHint', 'gamepadOn', 'gamepadOff']) {
      assert.equal(typeof libraryCopy[lang]?.[key], 'string', `${lang}.${key}`);
      assert.ok(libraryCopy[lang][key].trim().length > 0, `${lang}.${key} is empty`);
    }
  }
});

test('the pad has every button the relay understands', () => {
  const section = html.slice(html.indexOf('data-view="gamepad"'), html.indexOf('data-view="settings"'));
  const found = [...section.matchAll(/data-gp="([a-z]+)"/g)].map(m => m[1]).sort();
  assert.deepEqual(found, [...BUTTONS].sort());
  assert.match(html, /registerPage\('gamepad', renderGamepad, 0\)/);
});

test('holding a button taps at once, repeats while held, and stops on release', async () => {
  const code = slice('const gpx = {', 'async function renderGamepad()');
  const sent = [], intervals = new Map(), cleared = [];
  let nextTimer = 1;
  const context = {
    api: async (path, options) => { sent.push({path, options}); return {ok: true}; },
    toast: () => {},
    setInterval: (fn, ms) => { const id = nextTimer++; intervals.set(id, {fn, ms}); return id; },
    clearInterval: id => { cleared.push(id); intervals.delete(id); },
    Date,
  };
  vm.runInContext(`${code}\nthis.down = gpDown; this.up = gpUp;`, vm.createContext(context));
  const el = {classList: {add() {}, remove() {}}};
  context.down('right', el);
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(sent.length, 1);
  assert.equal(sent[0].path, 'gamepad');
  assert.equal(sent[0].options.method, 'POST');
  assert.equal(sent[0].options.body.button, 'right');
  const [[timerId, timer]] = [...intervals.entries()];
  assert.equal(timer.ms, 110);
  timer.fn();
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(sent.length, 2, 'holding repeats the press');
  context.up('right', el);
  assert.equal(intervals.size, 0, 'release stops the repeat');
  assert.ok(cleared.includes(timerId), 'release clears the repeat timer');
});

async function fixture(t) {
  const server = createMockServer({log: () => {}, delayMs: 20, jobStepMs: 1});
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  t.after(() => { server.closeAllConnections(); server.close(); });
  const request = async (route, method = 'GET', body) => {
    const res = await fetch(`${base}/api/${route}`, {method, headers: {Authorization: 'Bearer demo', ...(body === undefined ? {} : {'Content-Type': 'application/json'})}, body: body === undefined ? undefined : JSON.stringify(body)});
    return {status: res.status, data: await res.json()};
  };
  return {base, request};
}

test('the mock relay reports its service state and accepts known buttons only', async t => {
  const f = await fixture(t);
  const status = await f.request('gamepad');
  assert.equal(status.status, 200);
  assert.equal(status.data.service, true);
  const press = await f.request('gamepad', 'POST', {button: ' Cross '});
  assert.equal(press.status, 200);
  assert.deepEqual(press.data, {ok: true, button: 'cross'});
  const bad = await f.request('gamepad', 'POST', {button: 'turbo'});
  assert.equal(bad.status, 400);
  assert.equal(bad.data.error, 'Unknown button');
  const unauthenticated = await fetch(`${f.base}/api/gamepad`, {method: 'POST', headers: {'Content-Type': 'application/json'}, body: '{}'});
  assert.equal(unauthenticated.status, 401, 'a press needs the dashboard session');
});
