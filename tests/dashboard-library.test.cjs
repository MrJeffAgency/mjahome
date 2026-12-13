'use strict';
// Movies & TV: the page's copy catalogue, rendering helpers, the external-player handoff,
// and the mock phone endpoints the page talks to.
const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const {createMockServer} = require('./dashboard-mock/server.cjs');
const html = fs.readFileSync('app/src/main/assets/dashboard.html', 'utf8');
const script = html.split('<script>')[1].split('</script>')[0];
const slice = (from, to) => script.slice(script.indexOf(from), script.indexOf(to));

// ---- The page's copy and rendering ---------------------------------------------------------

function libraryPage() {
  const elements = new Map();
  const element = () => {
    const el = {innerHTML: '', hidden: false, textContent: '', placeholder: '', setAttribute() {}, removeAttribute() {}};
    el.classList = {toggle: (name, on) => { el.hidden = on; }};
    return el;
  };
  const $ = selector => { if (!elements.has(selector)) elements.set(selector, element()); return elements.get(selector); };
  const catalogues = slice('const libraryCopy = {', 'function libraryLang()');
  const page = slice('function libraryLang()', 'function libSettings()');
  const ctx = vm.createContext({
    libraryCopy: vm.runInContext(`(${catalogues.slice(catalogues.indexOf('{'), catalogues.lastIndexOf('}') + 1)})`, vm.createContext({})),
    stored: key => ctx.saved?.[key] ?? null, saved: {}, navigator: {language: 'en-GB'},
    $, $$: () => [], esc: s => String(s ?? '').replace(/[&<>"']/g, c => ({'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'}[c])),
    icon: name => `<i-${name}/>`, apiBase: () => '/api/',
    setHTML: (el, html) => { el.innerHTML = html; return true; },
    notice: (kind, text, extra = '') => `<div class="notice ${kind}">${text}${extra}</div>`,
    emptyState: (ic, text, action = '') => `<div class="empty">${text}${action}</div>`,
  });
  vm.runInContext(`${catalogues}\n${page}\nthis.lib = {libraryCopy, libraryLang, libText, libMovieCard, libEpisodeRow, libShowCard, libShows, drawLibrary, libx, libPosterInner, localizeLibrary};`, ctx);
  return {...ctx.lib, $, elements, ctx};
}

const poster = seed => require('node:crypto').createHash('sha256').update(seed).digest('hex').slice(0, 32) + '.jpg';
const movie = (id, title, extra = {}) => ({id, title, displayTitle: title, kind: 'movie', source: 'folder', size: 1_000_000_000, meta: {poster: poster(title)}, ...extra});
const episode = (id, series, season, number, extra = {}) => ({id, title: `Episode ${number}`, series, kind: 'episode', season, episode: number, source: 'folder', meta: {poster: poster(series)}, ...extra});

test('Movies & TV copy has the same keys and placeholders in every language', () => {
  const {libraryCopy} = libraryPage();
  const keys = Object.keys(libraryCopy.en).sort();
  assert.deepEqual(Object.keys(libraryCopy).sort(), ['ar', 'de', 'en', 'it', 'pt-BR']);
  const placeholders = text => [...String(text).matchAll(/\{\d+\}/g)].map(m => m[0]).sort();
  for (const lang of Object.keys(libraryCopy)) {
    assert.deepEqual(Object.keys(libraryCopy[lang]).sort(), keys, lang);
    for (const key of keys) {
      assert.equal(typeof libraryCopy[lang][key], 'string', `${lang}.${key}`);
      assert.ok(libraryCopy[lang][key].trim().length > 0, `${lang}.${key} is empty`);
      assert.deepEqual(placeholders(libraryCopy[lang][key]), placeholders(libraryCopy.en[key]), `${lang}.${key} placeholders`);
    }
  }
});

test('the page language follows the browser and remembers the picker', () => {
  const page = libraryPage();
  assert.equal(page.ctx.navigator.language, 'en-GB');
  assert.equal(page.libraryLang(), 'en');
  page.ctx.navigator.language = 'pt-BR';
  assert.equal(page.libraryLang(), 'pt-BR');
  page.ctx.navigator.language = 'it-IT';
  assert.equal(page.libraryLang(), 'it');
  page.ctx.navigator.language = 'de-DE';
  assert.equal(page.libraryLang(), 'de');
  page.ctx.navigator.language = 'ar-EG';
  assert.equal(page.libraryLang(), 'ar');
  page.ctx.saved.libLang = 'de';
  assert.equal(page.libraryLang(), 'de', 'the picker wins over the browser');
  page.ctx.saved.libLang = 'xx';
  page.ctx.navigator.language = 'en-US';
  assert.equal(page.libraryLang(), 'en', 'an unknown saved value falls back to the browser');
});

test('movie cards show the poster, a resume bar and the watched badge', () => {
  const page = libraryPage();
  const card = page.libMovieCard(movie('m1', 'Big Buck Bunny', {displayYear: 2008, position: 240, duration: 600}));
  assert.match(card, /\/api\/library\/poster\/[a-f0-9]{32}\.jpg/);
  assert.match(card, /Big Buck Bunny/);
  assert.match(card, /width:40%/, '240 of 600 seconds is 40%');
  assert.doesNotMatch(card, /lib-badge/, 'not watched yet');
  const watched = page.libMovieCard(movie('m2', 'Sintel', {watched: true}));
  assert.match(watched, /lib-badge/);
  assert.match(watched, /Watched/);
  // A missing poster keeps the play fallback rather than an empty <img>.
  const noPoster = page.libMovieCard(movie('m3', 'Untitled', {meta: null}));
  assert.doesNotMatch(noPoster, /<img/);
  assert.match(noPoster, /lib-fallback/);
});

test('episodes group into shows and expand into one row each', () => {
  const page = libraryPage();
  const items = [episode('e1', 'Planet Earth', 1, 1, {meta: {poster: poster('Planet Earth'), overview: 'Poles', runtime: 58}}),
    episode('e2', 'Planet Earth', 1, 2), movie('m1', 'Sintel')];
  const shows = page.libShows(items);
  assert.equal(shows.length, 1);
  assert.equal(shows[0].name, 'Planet Earth');
  assert.equal(shows[0].items.length, 2);
  assert.match(page.libShowCard(shows[0]), /2 episodes/);
  assert.doesNotMatch(page.libShowCard(shows[0]), /lib-ep-num/, 'a closed show hides its episodes');
  page.libx.open.add('planet earth');
  const open = page.libShowCard(shows[0]);
  assert.match(open, /S01E01/);
  assert.match(open, /S01E02/);
  assert.match(open, /Episode 1/);
});

test('the gallery filters by search, type and sort order', () => {
  const page = libraryPage();
  const bunny = movie('m1', 'Big Buck Bunny', {displayYear: 2008, modified: 100});
  const sintel = movie('m2', 'Sintel', {displayYear: 2010, modified: 300});
  const show = episode('e1', 'Planet Earth', 1, 1);
  page.libx.data = {items: [bunny, sintel, show], settings: {hasKey: true}};
  page.drawLibrary();
  assert.match(page.$('#libMovies').innerHTML, /Big Buck Bunny/);
  assert.match(page.$('#libMovies').innerHTML, /Sintel/);
  assert.match(page.$('#libShows').innerHTML, /Planet Earth/);

  page.libx.q = 'sintel';
  page.drawLibrary();
  assert.match(page.$('#libMovies').innerHTML, /Sintel/);
  assert.doesNotMatch(page.$('#libMovies').innerHTML, /Big Buck Bunny/);
  assert.equal(page.$('#libShowsBox').hidden, true, 'the show no longer matches');

  page.libx.q = '';
  page.libx.filter = 'movie';
  page.drawLibrary();
  assert.equal(page.$('#libShowsBox').hidden, true);
  page.libx.filter = 'episode';
  page.drawLibrary();
  assert.equal(page.$('#libMoviesBox').hidden, true);
  assert.match(page.$('#libShows').innerHTML, /Planet Earth/);

  page.libx.filter = 'all';
  page.libx.sort = 'newest';
  page.drawLibrary();
  const order = [...page.$('#libMovies').innerHTML.matchAll(/data-id="([^"]+)"/g)].map(m => m[1]);
  assert.deepEqual(order, ['m2', 'm1']);
});

test('an empty library offers the settings dialog, and a missing key is announced', () => {
  const page = libraryPage();
  page.libx.data = {items: [], settings: {hasKey: false}};
  page.drawLibrary();
  assert.match(page.$('#libEmpty').innerHTML, /library is empty/);
  assert.match(page.$('#libNotice').innerHTML, /TMDB API key/);
  page.libx.data = {items: [movie('m1', 'Sintel')], settings: {hasKey: true}};
  page.libx.q = 'nothing matches';
  page.drawLibrary();
  assert.match(page.$('#libEmpty').innerHTML, /Nothing matches/);
});

// ---- The external player --------------------------------------------------------------------

test('the signed link is handed to VLC in the app and opened as a tab in a browser', async () => {
  const page = slice('function libStreamUrl(link)', 'function libSaveProgress(force)');
  const external = slice('function libExternal(id)', 'function libOpenDetails(id)');
  const context = {location: {href: 'http://phone.local:8800/#movies'}, apiBase: () => '/api/',
    libFind: id => ({id, title: 'Sintel'}), libx: {item: {id: 'm1'}, link: {path: '/api/library/stream/m1?e=9&s=abc'}},
    libText: () => ({playerOpening: 'Opening your player…'}), toast: () => {}, URL,
    navigator: {userAgent: 'Mozilla/5.0 MjaHomeApp'}, window: {open() { throw new Error('the app must not open a tab'); }}};
  vm.runInContext(`${page}\n${external}\nthis.go = libExternal; this.url = libStreamUrl;`, vm.createContext(context));
  assert.equal(context.url({path: '/api/library/stream/m1?e=9&s=abc'}), 'http://phone.local:8800/api/library/stream/m1?e=9&s=abc');
  context.go('m1');
  assert.equal(context.location.href, 'mjahome://play?url=' + encodeURIComponent('http://phone.local:8800/api/library/stream/m1?e=9&s=abc'));

  const tabs = [];
  context.navigator.userAgent = 'Mozilla/5.0 (Linux; Android 13)';
  context.location.href = 'http://phone.local:8800/#movies';
  context.window.open = (...args) => tabs.push(args);
  context.go('m1');
  assert.deepEqual(tabs, [['http://phone.local:8800/api/library/stream/m1?e=9&s=abc', '_blank', 'noopener']]);
});

test('the player is near full-screen on a TV and its Fullscreen button fills the screen', () => {
  assert.match(html, /#libPlayer \{ width: min\(98vw, 1700px\);/);
  assert.match(html, /data-act="libFullscreen"/);
  const method = slice('  libFullscreen() {', '\n  libFilter(b) {').replace(/,\s*$/, '');
  const calls = [];
  const context = {
    $: selector => selector === '#libVideo'
      ? {requestFullscreen() { calls.push('video'); return Promise.resolve(); }}
      : {requestFullscreen() { calls.push('dialog'); }},
  };
  vm.runInContext(`const ACT = {${method}};\nthis.go = ACT.libFullscreen;`, vm.createContext(context));
  context.go();
  assert.deepEqual(calls, ['video'], 'the video itself goes fullscreen first');
  // A browser with no video fullscreen falls back to the whole player dialog.
  context.$ = selector => selector === '#libVideo' ? {} : {requestFullscreen() { calls.push('dialog'); }};
  context.go();
  assert.deepEqual(calls, ['video', 'dialog']);
});

// ---- The mock phone -------------------------------------------------------------------------

const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
async function fixture(t) {
  const server = createMockServer({log: () => {}, delayMs: 20, jobStepMs: 1});
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  t.after(() => { server.closeAllConnections(); server.close(); });
  const request = async (route, method = 'GET', body) => {
    const res = await fetch(`${base}/api/${route}`, {method, headers: {Authorization: 'Bearer demo', ...(body === undefined ? {} : {'Content-Type': 'application/json'})}, body: body === undefined ? undefined : JSON.stringify(body)});
    return {status: res.status, data: await res.json(), headers: res.headers};
  };
  return {base, request};
}

test('the mock phone serves the library, settings, matches and progress', async t => {
  const f = await fixture(t);
  const view = await f.request('library');
  assert.equal(view.status, 200);
  assert.equal(view.data.total, 5);
  assert.equal(view.data.settings.hasKey, true);
  assert.deepEqual(view.data.settings.folders, ['/storage/emulated/0/Movies', '/storage/emulated/0/TV Shows']);
  const bunny = view.data.items.find(x => x.title === 'Big Buck Bunny');
  assert.equal(bunny.displayTitle, 'Big Buck Bunny');
  assert.equal(bunny.displayYear, 2008);
  assert.equal(bunny.position, 240);
  assert.equal(bunny.duration, 600);
  assert.match(bunny.meta.poster, /^[a-f0-9]{32}\.jpg$/);
  assert.equal(view.data.items.filter(x => x.kind === 'episode').length, 2);

  const settings = await f.request('library/settings');
  assert.equal(settings.status, 200);
  assert.equal(settings.data.storage.access, true);

  const saved = await f.request('library/settings', 'POST', {folders: ['/storage/emulated/0/Movies'], streams: 'Film | https://example.com/film.mp4', tmdbKey: 'a'.repeat(32)});
  assert.equal(saved.status, 200);
  assert.deepEqual(saved.data.folders, ['/storage/emulated/0/Movies']);
  assert.equal(saved.data.streams, 'Film | https://example.com/film.mp4');
  assert.equal(saved.data.hasKey, true);
  assert.equal((await f.request('library/settings', 'POST', {tmdbKey: 'not-a-key'})).status, 400);

  // A movie with no TMDB match yet: correct it, then forget it.
  const sintel = view.data.items.find(x => x.title === 'Sintel');
  assert.equal(sintel.meta, undefined);
  const matched = await f.request('library/match', 'POST', {id: sintel.id, query: 'Sintel', type: 'movie'});
  assert.equal(matched.status, 200);
  assert.equal(matched.data.meta.title, 'Sintel');
  assert.equal(matched.data.displayTitle, 'Sintel');
  const forgotten = await f.request('library/forget', 'POST', {id: sintel.id});
  assert.equal(forgotten.data.meta, undefined);

  assert.equal((await f.request('library/test', 'POST', {key: 'bad'})).data.ok, false);
  assert.equal((await f.request('library/test', 'POST', {key: 'a'.repeat(32)})).data.ok, true);

  const planet = view.data.items.find(x => x.series === 'Planet Earth');
  assert.equal((await f.request('library/progress', 'POST', {id: planet.id, seconds: 1200, duration: 1200})).status, 200);
  const after = await f.request('library');
  const watched = after.data.items.find(x => x.id === planet.id);
  assert.equal(watched.watched, true);
  assert.equal(watched.position, 1200);
});

test('a signed playback link works without a session, with byte ranges, and posters are images', async t => {
  const f = await fixture(t);
  const view = await f.request('library');
  const item = view.data.items.find(x => x.source === 'folder');
  const link = await f.request('library/link', 'POST', {id: item.id});
  assert.equal(link.status, 200);
  assert.match(link.data.path, /^\/api\/library\/stream\/[a-f0-9]+\?e=\d+&s=[a-f0-9]+$/);

  const open = await fetch(f.base + link.data.path);
  assert.equal(open.status, 200, 'no session is needed for the signed link');
  assert.equal(open.headers.get('accept-ranges'), 'bytes');
  assert.match(open.headers.get('content-type'), /^video\//);
  assert.match(open.headers.get('content-disposition'), /^inline;/);
  await open.arrayBuffer();

  const ranged = await fetch(f.base + link.data.path, {headers: {Range: 'bytes=2-5'}});
  assert.equal(ranged.status, 206);
  assert.match(ranged.headers.get('content-range'), /^bytes 2-5\/\d+$/);
  assert.equal((await ranged.arrayBuffer()).byteLength, 4);

  const download = await fetch(f.base + link.data.path + '&download=1');
  assert.match(download.headers.get('content-disposition'), /^attachment;/);
  await download.arrayBuffer();

  const poster = await fetch(`${f.base}/api/library/poster/${item.meta.poster}`, {headers: {Authorization: 'Bearer demo'}});
  assert.equal(poster.status, 200);
  assert.equal(poster.headers.get('content-type'), 'image/jpeg');
  await poster.arrayBuffer();
  assert.equal((await fetch(`${f.base}/api/library/poster/not-a-poster`, {headers: {Authorization: 'Bearer demo'}})).status, 404);
});

test('a rescan reports progress and the page sees it finish', async t => {
  const f = await fixture(t);
  const scan = await f.request('library/scan', 'POST', {});
  assert.equal(scan.status, 200);
  assert.equal(scan.data.scanning, true);
  const deadline = performance.now() + 3000;
  do {
    const view = await f.request('library');
    if (!view.data.scanning) {
      assert.ok(view.data.scannedAt > 0);
      return;
    }
    await sleep(10);
  } while (performance.now() < deadline);
  assert.fail('the scan never finished');
});
