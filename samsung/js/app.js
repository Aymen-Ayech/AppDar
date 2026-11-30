/*
 * DarTV pour Samsung — écrans et télécommande.
 * Même organisation que l'appli Android :
 *   interrupteur DIRECT | À LA DEMANDE (toujours sur Direct au démarrage) ;
 *   Direct : Accueil, France, Tunisie·Arabe, Sport, Cinéma, Enfants, Plus, Guide, Réglages ;
 *   À la demande : Reprendre, Films, Séries, Enfants, Parcourir.
 *
 * Légèreté : on ne dessine que ce qui est à l'écran (quelques rangées, quelques cartes),
 * et on ne demande le programme TV que pour les chaînes visibles.
 */
(function (root) {
  'use strict';
  var L = root.DarLogic;
  var VERSION = '1.1.0';

  // ---------- Stockage (sur la télé seulement) ----------
  function load(key, def) {
    try { var v = localStorage.getItem('dartv.' + key); return v === null ? def : JSON.parse(v); } catch (e) { return def; }
  }
  function save(key, v) { try { localStorage.setItem('dartv.' + key, JSON.stringify(v)); } catch (e) {} }

  // ---------- Éléments ----------
  function $(id) { return document.getElementById(id); }
  function esc(s) {
    return String(s === null || s === undefined ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }

  var KEY = { LEFT: 37, UP: 38, RIGHT: 39, DOWN: 40, ENTER: 13, BACK: 10009, ESC: 27, BACKSPACE: 8,
    CH_UP: 427, CH_DOWN: 428, PLAY_PAUSE: 10252, PLAY: 415, PAUSE: 19, STOP: 413, FF: 417, RW: 412,
    IME_DONE: 65376, IME_CANCEL: 65385, RED: 403 };

  var LIVE_TABS = L.TABS;
  var VOD_TABS = [
    { key: 'resume', label: 'Reprendre' }, { key: 'films', label: 'Films' }, { key: 'series', label: 'Séries' },
    { key: 'vkids', label: 'Enfants' }, { key: 'browse', label: 'Parcourir' }
  ];

  // ---------- État ----------
  var S = {
    api: null,
    demo: false,
    world: 'live',             // toujours le direct au démarrage
    tab: { live: 0, vod: 1 },
    zone: 'rows',              // 'top' | 'rows' | 'list'
    topIndex: 1,
    pos: {},                   // position par onglet : { row, col, rowFirst, colFirst: {} }
    categories: [], catById: {}, channelsByCat: {}, catLoading: {},
    sectionRows: {}, sectionsReady: false,
    versions: {},              // clé de chaîne → ids (pour emprunter le programme d'une autre version)
    epg: {}, epgAt: {}, epgPending: {}, epgQueue: [], epgActive: 0,
    matches: [], matchesScanning: false, matchesAt: 0,
    favorites: load('favorites', []), recent: load('recent', []),
    format: load('format', 'ts'),
    vodCats: null, vodRows: {}, vodLoading: {}, moviesByCat: {}, movieInfo: {},
    resume: load('resume', []),
    screen: 'loading',         // loading | login | home | live | movie
    exitArmed: 0
  };

  var player;

  // ---------- Petites aides d'affichage ----------
  var SUPERS = /[ᴬ-ᵪᶜ-ᶿ⁰-₟ⱼⱽ²³¹]+/g;
  var nameCache = {};
  /** « VIP: CANAL+ SPORT 1 ᴴᴰ » → « CANAL+ SPORT 1 » (casse d'origine gardée). */
  function displayName(name) {
    if (nameCache[name]) return nameCache[name];
    var n = String(name || '').replace(SUPERS, ' ').replace(/⚽️?/g, 'O')
      .replace(/^([A-Za-z0-9+]{1,5}\s*){1,2}[:|]\s*/, '')
      .replace(/\b(8K|4K|UHD|FHD|HD|SD|LQ|HQ|HEVC|H ?265|RAW|VIP|\d{2}FPS|\d{3,4}P|BACKUP)\b/gi, ' ')
      .replace(/[▶◀►◄⎋▼▲|]/g, ' ').replace(/\s+/g, ' ').trim();
    return (nameCache[name] = n || name);
  }

  function nowEntry(id) {
    var list = S.epg[id], t = Date.now();
    if (!list) return null;
    for (var i = 0; i < list.length; i++) if (list[i].start <= t && list[i].end > t) return { cur: list[i], next: list[i + 1] || null };
    for (var j = 0; j < list.length; j++) if (list[j].start > t) return { cur: null, next: list[j] };
    return null;
  }

  function progress(e) {
    if (!e) return 0;
    return Math.max(0, Math.min(100, Math.round((Date.now() - e.start) * 100 / (e.end - e.start))));
  }

  function fmtDur(ms) {
    var s = Math.floor(ms / 1000), h = Math.floor(s / 3600), m = Math.floor(s % 3600 / 60), ss = s % 60;
    return (h > 0 ? h + ':' + L.pad2(m) : m) + ':' + L.pad2(ss);
  }

  var toastTimer;
  function toast(msg, ms) {
    var t = $('toast');
    t.textContent = msg;
    t.classList.remove('hidden');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { t.classList.add('hidden'); }, ms || 2500);
  }

  // ---------- Démarrage ----------
  function start() {
    player = new root.DarPlayer($('av'), $('video'));
    S.demo = !player.isTv() && /demo/.test(location.search);
    if (S.demo) document.body.classList.add('demo');
    registerKeys();
    document.addEventListener('keydown', onKey);
    document.addEventListener('visibilitychange', onVisibility);
    setInterval(tickClock, 15000);
    tickClock();
    if (S.demo) { connect(root.DemoXtream.create()); return; }
    var acc = load('account', null);
    if (acc && acc.server) connect(new root.Xtream(acc), true);
    else showLogin('');
  }

  function registerKeys() {
    if (!root.tizen || !root.tizen.tvinputdevice) return;
    ['MediaPlayPause', 'MediaPlay', 'MediaPause', 'MediaStop', 'MediaFastForward', 'MediaRewind',
      'ChannelUp', 'ChannelDown', 'ColorF0Red'].forEach(function (k) {
      try { root.tizen.tvinputdevice.registerKey(k); } catch (e) {}
    });
  }

  function tickClock() {
    var d = new Date();
    $('clock').textContent = L.pad2(d.getHours()) + ':' + L.pad2(d.getMinutes());
    if (S.screen === 'home') renderRowsSoft();
  }

  // ---------- Connexion ----------
  var loginFocus = 0;
  function showLogin(err, prefill) {
    S.screen = 'login';
    $('loading').classList.add('hidden');
    $('ui').classList.add('hidden');
    $('login').classList.remove('hidden');
    var acc = prefill || load('account', null) || {};
    if (acc.server) $('in-server').value = acc.server;
    if (acc.username) $('in-user').value = acc.username;
    $('login-err').textContent = err || '';
    loginFocus = acc.server ? (acc.username ? 2 : 1) : 0;
    renderLoginFocus();
  }

  function loginItems() { return [$('in-server'), $('in-user'), $('in-pass'), $('btn-show'), $('btn-login')]; }
  var LOGIN_LAST = 4;

  function renderLoginFocus() {
    loginItems().forEach(function (el, i) { el.classList.toggle('f', i === loginFocus); });
  }

  function loginKey(k) {
    var items = loginItems(), active = document.activeElement;
    var typing = active && active.tagName === 'INPUT';
    if (typing) {
      if (k === KEY.IME_DONE || k === KEY.ENTER || k === KEY.DOWN) { active.blur(); loginFocus = Math.min(loginFocus + 1, LOGIN_LAST); renderLoginFocus(); return true; }
      if (k === KEY.IME_CANCEL || k === KEY.BACK || k === KEY.UP) { active.blur(); if (k === KEY.UP) { loginFocus = Math.max(0, loginFocus - 1); renderLoginFocus(); } return true; }
      return false; // la saisie continue
    }
    if (k === KEY.UP) loginFocus = Math.max(0, loginFocus - 1);
    else if (k === KEY.DOWN) loginFocus = Math.min(LOGIN_LAST, loginFocus + 1);
    else if (k === KEY.ENTER) {
      if (loginFocus < 3) { items[loginFocus].focus(); return true; }
      if (loginFocus === 3) {
        // Voir ce qu'on tape : utile pour un long mot de passe.
        var pass = $('in-pass'), shown = pass.type === 'password';
        pass.type = shown ? 'text' : 'password';
        $('btn-show').innerHTML = '👁 Afficher le mot de passe : <b>' + (shown ? 'oui' : 'non') + '</b>';
        return true;
      }
      var acc = { server: $('in-server').value.trim(), username: $('in-user').value.trim(), password: $('in-pass').value };
      if (!acc.server || !acc.username || !acc.password) { $('login-err').textContent = 'Remplissez les trois champs'; return true; }
      $('login-err').textContent = 'Connexion…';
      connect(new root.Xtream(acc), false, acc);
      return true;
    } else if (k === KEY.BACK) { exitApp(); return true; }
    renderLoginFocus();
    return true;
  }

  function connect(api, silent, accToSave) {
    S.api = api;
    if (silent) $('loading').classList.remove('hidden');
    api.login().then(function () {
      if (accToSave) save('account', accToSave);
      $('in-pass').value = '';
      $('in-pass').type = 'password';
      $('login').classList.add('hidden');
      return loadLive();
    }).catch(function (e) {
      $('loading').classList.add('hidden');
      showLogin(e.message, accToSave);
    });
  }

  // ---------- Chaînes du direct ----------
  /** Charge les groupes utiles aux rangées DarTV (pas toute la liste). */
  function loadLive() {
    $('loading-msg').textContent = 'Chargement des chaînes…';
    $('loading').classList.remove('hidden');
    return S.api.liveCategories().then(function (cats) {
      S.categories = cats.filter(function (c) { return !L.isAdult(c.name); });
      S.catById = {};
      S.categories.forEach(function (c) { S.catById[c.id] = c; });
      var needed = S.categories.filter(function (c) { return L.usedBySections(c.name); });
      var done = 0;
      return runLimited(needed, 4, function (c) {
        return loadCategory(c.id).then(function () {
          done++;
          $('loading-msg').textContent = 'Chargement des chaînes… ' + Math.round(done * 100 / needed.length) + ' %';
        });
      });
    }).then(function () {
      buildSections();
      $('loading').classList.add('hidden');
      showHome();
      setTimeout(scanMatches, 1500);
    }).catch(function (e) {
      $('loading').classList.add('hidden');
      showLogin('Chargement impossible : ' + e.message);
    });
  }

  function runLimited(items, n, fn) {
    var i = 0;
    return new Promise(function (resolve) {
      var running = 0;
      function next() {
        if (i >= items.length && running === 0) return resolve();
        while (running < n && i < items.length) {
          running++;
          fn(items[i++]).catch(function () {}).then(function () { running--; next(); });
        }
      }
      next();
    });
  }

  function loadCategory(id) {
    if (S.channelsByCat[id]) return Promise.resolve(S.channelsByCat[id]);
    if (S.catLoading[id]) return S.catLoading[id];
    var p = S.api.liveStreams(id).then(function (list) {
      S.channelsByCat[id] = list;
      indexVersions(list);
      delete S.catLoading[id];
      return list;
    }, function (e) { delete S.catLoading[id]; throw e; });
    S.catLoading[id] = p;
    return p;
  }

  function areaOf(catId) {
    var c = S.catById[catId];
    if (!c) return '';
    var n = L.normalize(c.name);
    return n.indexOf('FR') === 0 ? 'FR' : (n.indexOf('AR') === 0 ? 'AR' : n.substring(0, 3));
  }

  function indexVersions(list) {
    for (var i = 0; i < list.length; i++) {
      var ch = list[i], k = areaOf(ch.categoryId) + '|' + L.channelKey(ch.name);
      (S.versions[k] || (S.versions[k] = [])).push(ch.id);
    }
  }

  function otherVersions(ch) {
    var k = areaOf(ch.categoryId) + '|' + L.channelKey(ch.name);
    return (S.versions[k] || []).filter(function (id) { return id !== ch.id; });
  }

  function buildSections() {
    S.sectionRows = {};
    L.SECTIONS.forEach(function (s) { S.sectionRows[s.key] = L.buildSection(s, S.categories, S.channelsByCat, {}); });
    S.sectionsReady = true;
  }

  // ---------- Programme TV ----------
  /** Programme d'une chaîne (file d'attente, 4 à la fois, gardé 30 min). */
  function requestEpg(ch, urgent) {
    if (!ch || S.demo && !S.api.shortEpg) return;
    var id = ch.id;
    if (S.epg[id] && Date.now() - (S.epgAt[id] || 0) < 30 * 60000) return;
    if (S.epgPending[id]) {
      if (urgent) { var i = S.epgQueue.indexOf(ch); if (i > 0) { S.epgQueue.splice(i, 1); S.epgQueue.unshift(ch); } }
      return;
    }
    S.epgPending[id] = true;
    if (urgent) S.epgQueue.unshift(ch); else S.epgQueue.push(ch);
    pumpEpg();
  }

  function pumpEpg() {
    while (S.epgActive < 4 && S.epgQueue.length) {
      var ch = S.epgQueue.shift();
      S.epgActive++;
      fetchEpgWithFallback(ch).then(function (pair) {
        S.epg[pair.ch.id] = pair.list;
        S.epgAt[pair.ch.id] = Date.now();
        delete S.epgPending[pair.ch.id];
        S.epgActive--;
        onEpgArrived(pair.ch.id);
        pumpEpg();
      });
    }
  }

  /** Pas de programme pour la version 4K : on prend celui d'une autre version de la chaîne. */
  function fetchEpgWithFallback(ch) {
    function get(id) { return S.api.shortEpg(id, 8).catch(function () { return []; }); }
    return get(ch.id).then(function (list) {
      if (list.length) return { ch: ch, list: list };
      var alts = otherVersions(ch).slice(0, 3), k = 0;
      function tryNext() {
        if (k >= alts.length) return { ch: ch, list: [] };
        return get(alts[k++]).then(function (l2) { return l2.length ? { ch: ch, list: l2 } : tryNext(); });
      }
      return tryNext();
    });
  }

  var epgRenderTimer;
  function onEpgArrived(id) {
    clearTimeout(epgRenderTimer);
    epgRenderTimer = setTimeout(function () {
      if (S.screen === 'home') { renderRowsSoft(); renderHero(); }
      if (S.screen === 'live') { renderBanner(); if (Z.open) renderZap(); }
    }, 250);
  }

  // ---------- Matchs du jour ----------
  var MAJOR = /BEIN|CANAL|RMC|EUROSPORT|EQUIPE|DAZN|SSC|KASS|AD SPORT|ABU DHABI|DUBAI|ON TIME|ARRYADIA|SPORT ?TV|PREMIER|LIGUE|FOOT/;

  function scanMatches() {
    if (S.matchesScanning || Date.now() - S.matchesAt < 10 * 60000) return;
    var lists = ['s_fr_sport', 's_canal', 's_ar_sport'].map(function (k) { return S.sectionRows[k] || []; });
    var mixed = [], seen = {}, max = 0;
    lists.forEach(function (l) { max = Math.max(max, l.length); });
    for (var i = 0; i < max; i++) lists.forEach(function (l) { var c = l[i]; if (c && !seen[c.id]) { seen[c.id] = 1; mixed.push(c); } });
    var major = mixed.filter(function (c) { return MAJOR.test(L.normalize(c.name)); });
    var rest = mixed.filter(function (c) { return !MAJOR.test(L.normalize(c.name)); });
    var chans = major.concat(rest).slice(0, 150);
    if (!chans.length) return;
    S.matchesScanning = true;
    chans.forEach(function (c) { requestEpg(c, false); });
    var rounds = 0;
    (function poll() {
      rounds++;
      var now = Date.now(), end = new Date(); end.setHours(23, 59, 59, 0);
      S.matches = L.collectMatches(chans.map(function (c) { return { channel: c, entries: S.epg[c.id] || [] }; }), now, end.getTime());
      if (S.screen === 'home') renderRowsSoft();
      var waiting = chans.some(function (c) { return S.epgPending[c.id]; });
      if (waiting && rounds < 120) setTimeout(poll, 2000);
      else { S.matchesScanning = false; S.matchesAt = Date.now(); }
    })();
  }

  // ---------- Rangées de l'écran ----------
  function tabKey() { return S.world === 'live' ? LIVE_TABS[S.tab.live].key : VOD_TABS[S.tab.vod].key; }
  function posOf() {
    var k = S.world + ':' + tabKey();
    return S.pos[k] || (S.pos[k] = { row: 0, col: 0, rowFirst: 0, colFirst: {} });
  }

  function chRow(key, title, list) { return { key: key, title: title, type: 'ch', items: list }; }

  function liveRows() {
    var t = LIVE_TABS[S.tab.live], rows = [];
    if (t.key === 'home' || t.key === 'sport') {
      if (S.matches.length) rows.push({ key: 'matches', title: '⚽ Matchs du jour', type: 'match', items: S.matches });
    }
    if (t.key === 'home') {
      if (S.favorites.length) rows.push(chRow('fav', 'Favoris', S.favorites));
      if (S.recent.length) rows.push(chRow('recent', 'Regardées récemment', S.recent));
    }
    if (t.pick || t.key === 'home') {
      L.SECTIONS.forEach(function (s) {
        if (t.pick && !t.pick(s)) return;
        var list = S.sectionRows[s.key] || [];
        if (list.length) rows.push(chRow(s.key, s.title, list));
      });
    }
    if (t.key === 'more') {
      S.categories.forEach(function (c) {
        if (L.covers(c.name)) return;
        rows.push({ key: 'cat:' + c.id, title: c.name, type: 'ch', items: S.channelsByCat[c.id] || null, catId: c.id });
      });
    }
    return rows;
  }

  function vodRows() {
    var k = VOD_TABS[S.tab.vod].key;
    if (k === 'resume') return S.resume.length ? [{ key: 'resume', title: 'Reprendre', type: 'mv', items: S.resume.map(function (r) { return r.movie; }) }] : [];
    if (k === 'films' || k === 'vkids') return S.vodRows[k === 'films' ? 'films' : 'kids'] || [];
    if (k === 'browse') {
      return (S.vodCats ? L.browseOrder(S.vodCats) : []).map(function (c) {
        return { key: 'vcat:' + c.id, title: c.name, type: 'mv', items: S.moviesByCat[c.id] || null, vodCatId: c.id };
      });
    }
    return [];
  }

  function currentRows() { return S.world === 'live' ? liveRows() : vodRows(); }

  // ---------- Accueil ----------
  /** Le clavier de la télé fait défiler la page vers le haut : on la remet en place. */
  function resetScroll() {
    try { root.scrollTo(0, 0); } catch (e) {}
    document.body.scrollTop = 0;
    document.documentElement.scrollTop = 0;
    $('ui').scrollTop = 0;
  }

  function showHome() {
    S.screen = 'home';
    if (document.activeElement && document.activeElement.blur) document.activeElement.blur();
    resetScroll();
    setTimeout(resetScroll, 300);
    document.body.classList.remove('playing', 'zap');
    $('ui').classList.remove('hidden');
    $('player-ui').classList.add('hidden');
    renderTop();
    renderBody();
  }

  function renderTop() {
    var tabs = S.world === 'live' ? LIVE_TABS : VOD_TABS, sel = S.world === 'live' ? S.tab.live : S.tab.vod;
    var h = '';
    tabs.forEach(function (t, i) {
      var cls = 'tab' + (i === sel ? ' sel' : '') + (S.zone === 'top' && S.topIndex === i + 1 ? ' f' : '');
      h += '<div class="' + cls + '">' + esc(t.label) + '</div>';
    });
    $('tabs').innerHTML = h;
    $('sw-live').className = S.world === 'live' ? 'on' : '';
    $('sw-vod').className = S.world === 'vod' ? 'on' : '';
    $('switch').className = 'switch' + (S.zone === 'top' && S.topIndex === 0 ? ' f' : '');
  }

  var bodyMode = '';
  function renderBody() {
    var k = tabKey();
    if (S.world === 'vod') ensureVod(k);
    if (k === 'guide') { bodyMode = 'guide'; renderGuide(); return; }
    if (k === 'settings') { bodyMode = 'settings'; renderSettings(); return; }
    if (k === 'series') {
      bodyMode = 'msg';
      $('hero').classList.add('hidden');
      $('rows').className = '';
      $('rows').innerHTML = '<div class="empty">Les séries arrivent dans la prochaine version de DarTV pour Samsung.</div>';
      return;
    }
    bodyMode = 'rows';
    renderRows(true);
    resetScroll();
  }

  function visibleRowCount() {
    if (S.world === 'vod') return 2;
    return showHeroHere() ? 3 : 4;
  }

  function showHeroHere() { return S.world === 'vod' || tabKey() === 'home'; }

  var lastSig = '';
  /** Dessine les rangées visibles ; force=false : ne redessine que si nécessaire. */
  function renderRows(force) {
    if (bodyMode !== 'rows') return;
    var rows = currentRows(), p = posOf(), vis = visibleRowCount();
    // Une rangée apparue au-dessus (Matchs du jour) ne doit pas déplacer la sélection.
    if (p.rowKey && (!rows[p.row] || rows[p.row].key !== p.rowKey)) {
      for (var q = 0; q < rows.length; q++) if (rows[q].key === p.rowKey) { p.rowFirst += q - p.row; p.row = q; break; }
      if (p.rowFirst < 0) p.rowFirst = 0;
    }
    if (p.row >= rows.length) p.row = Math.max(0, rows.length - 1);
    if (rows[p.row]) p.rowKey = rows[p.row].key;
    if (p.row < p.rowFirst) p.rowFirst = p.row;
    if (p.row >= p.rowFirst + vis) p.rowFirst = p.row - vis + 1;
    $('hero').classList.toggle('hidden', !showHeroHere());
    $('rows').className = S.world === 'vod' ? 'rows-vod' : '';
    if (!rows.length) {
      var msg = S.world === 'vod'
        ? (tabKey() === 'resume' ? 'Aucun film commencé pour l’instant.' : 'Chargement du catalogue…')
        : (tabKey() === 'more' ? 'Aucun autre groupe.' : 'Aucune chaîne dans cet onglet.');
      $('rows').innerHTML = '<div class="empty">' + msg + '</div>';
      lastSig = '';
      renderHero();
      return;
    }
    var h = '', want = [];
    for (var r = p.rowFirst; r < Math.min(rows.length, p.rowFirst + vis); r++) {
      var row = rows[r];
      if (row.items === null) {
        // Groupe pas encore chargé (onglet Plus, Parcourir) : on le charge maintenant.
        want.push(row);
        h += '<div class="row"><h2>' + esc(row.title) + '</h2><div class="empty">Chargement…</div></div>';
        continue;
      }
      var focused = S.zone === 'rows' && r === p.row;
      var per = cardsPerRow(row);
      var col = focused ? p.col : (p.colFirst[row.key] || 0);
      if (col >= row.items.length) col = Math.max(0, row.items.length - 1);
      var first = p.colFirst[row.key] || 0;
      if (focused) {
        if (col < first) first = col;
        if (col >= first + per - 1) first = Math.max(0, col - per + 2);
        p.colFirst[row.key] = first;
      }
      h += '<div class="row"><h2>' + esc(row.title) + ' <small>' + row.items.length + '</small></h2><div class="cards">';
      for (var c = first; c < Math.min(row.items.length, first + per); c++) {
        h += card(row, row.items[c], focused && c === col);
      }
      h += '</div></div>';
    }
    $('rows').innerHTML = h;
    lastSig = sig();
    renderHero();
    want.forEach(loadRowItems);
    scheduleVisibleEpg();
  }

  function sig() { var p = posOf(); return S.world + tabKey() + p.row + ':' + p.col + ':' + p.rowFirst + S.zone; }

  /** Redessin léger (programme arrivé, horloge) ; ne bouge pas la sélection. */
  function renderRowsSoft() { if (S.screen === 'home' && bodyMode === 'rows') renderRows(true); else if (bodyMode === 'guide') renderGuide(); }

  function cardsPerRow(row) {
    if (row.type === 'mv') return 9;
    if (row.type === 'match') return 6;
    return 7;
  }

  function card(row, it, f) {
    var cls = 'card' + (f ? ' f' : '');
    if (row.type === 'match') {
      var live = L.isLive(it, Date.now());
      var chn = it.channels[0] ? displayName(it.channels[0].name) : '';
      return '<div class="' + cls + ' m"><div class="t">' + L.hhmm(it.start) + ' · ' + (live ? '<span class="live">DIRECT</span> ' : '') + esc(chn) +
        '</div><div class="n">' + esc(it.home + ' – ' + it.away) + '</div><div class="p">' + esc(it.competition || '') +
        '</div><div class="bar"><i style="width:' + (live ? progress(it) : 0) + '%"></i></div></div>';
    }
    if (row.type === 'mv') {
      var r = resumeOf(it.id), bar = r && r.dur ? '<div class="bar"><i style="width:' + Math.round(r.pos * 100 / r.dur) + '%"></i></div>' : '';
      var title = esc(L.cleanTitle(it.name));
      if (it.icon) return '<div class="' + cls + ' mv"><img src="' + esc(it.icon) + '" onerror="this.parentNode.className+=\' noimg\';this.remove()"><div class="ttl">' + title + '</div>' + bar + '</div>';
      return '<div class="' + cls + ' mv noimg"><div class="ttl">' + title + '</div>' + bar + '</div>';
    }
    var e = nowEntry(it.id), cur = e && e.cur;
    var logo = it.icon ? '<img class="lg" src="' + esc(it.icon) + '" onerror="this.remove()">' : '';
    return '<div class="' + cls + (logo ? ' has-logo' : '') + '">' + logo + '<div class="n">' + esc(displayName(it.name)) + '</div><div class="p">' +
      esc(cur ? cur.title : (e && e.next ? 'Ensuite ' + L.hhmm(e.next.start) + ' · ' + e.next.title : '')) +
      '</div><div class="bar"><i style="width:' + progress(cur) + '%"></i></div></div>';
  }

  function loadRowItems(row) {
    if (row.catId) {
      loadCategory(row.catId).then(function () { if (S.screen === 'home') renderRows(true); }, function () {
        S.channelsByCat[row.catId] = [];
      });
    } else if (row.vodCatId) {
      loadMovies(row.vodCatId).then(function () { if (S.screen === 'home') renderRows(true); });
    }
  }

  var epgTimer;
  /** Programme des cartes visibles, demandé quand on s'arrête un instant (pas en défilant). */
  function scheduleVisibleEpg() {
    clearTimeout(epgTimer);
    epgTimer = setTimeout(function () {
      if (S.world !== 'live' || S.screen !== 'home') return;
      var rows = currentRows(), p = posOf(), vis = visibleRowCount();
      for (var r = p.rowFirst; r < Math.min(rows.length, p.rowFirst + vis); r++) {
        var row = rows[r];
        if (row.type !== 'ch' || !row.items) continue;
        var first = p.colFirst[row.key] || 0;
        for (var c = first; c < Math.min(row.items.length, first + cardsPerRow(row)); c++) requestEpg(row.items[c], r === p.row);
      }
    }, 350);
  }

  function focusedItem() {
    var rows = currentRows(), p = posOf(), row = rows[p.row];
    if (!row || !row.items) return null;
    return { row: row, item: row.items[Math.min(p.col, row.items.length - 1)] };
  }

  var heroInfoTimer;
  function renderHero() {
    if (!showHeroHere()) return;
    var hero = $('hero'), f = focusedItem();
    hero.classList.toggle('poster', S.world === 'vod');
    if (!f || !f.item) {
      hero.innerHTML = S.world === 'live' ? '<div class="k">DARTV</div><h1>Bienvenue</h1><div class="s">Choisissez une chaîne avec les flèches, puis OK.</div>'
        : '<div class="k">À LA DEMANDE</div><h1>Films</h1><div class="s">Choisissez un film avec les flèches, puis OK.</div>';
      return;
    }
    var it = f.item, h;
    if (f.row.type === 'match') {
      var live = L.isLive(it, Date.now());
      h = '<div class="k">' + (live ? 'EN DIRECT' : 'AUJOURD’HUI ' + L.hhmm(it.start)) + ' · ' + esc(it.channels.map(function (c) { return displayName(c.name); }).slice(0, 3).join(' · ')) + '</div>' +
        '<h1>' + esc(it.home + ' vs ' + it.away) + '</h1><div class="s">' + esc((it.competition ? it.competition + ' · ' : '') + L.hhmm(it.start) + ' – ' + L.hhmm(it.end)) + '</div>' +
        '<div class="w">' + esc(displayName(it.channels[0].name)) + '</div>';
    } else if (f.row.type === 'mv') {
      var info = S.movieInfo[it.id], year = L.movieYear(it.name);
      var sub = [year, info && info.genre, info && info.duration, it.rating ? '★ ' + it.rating : ''].filter(Boolean).join(' · ');
      var r = resumeOf(it.id);
      h = '<div class="k">' + (r ? 'REPRENDRE À ' + fmtDur(r.pos) : 'FILM') + '</div><h1>' + esc(L.cleanTitle(it.name)) + '</h1><div class="s">' + esc(sub) + '</div>' +
        '<div class="d">' + esc(info ? info.plot : '') + '</div>' + (it.icon ? '<div class="w"><img src="' + esc(it.icon) + '"></div>' : '');
      clearTimeout(heroInfoTimer);
      if (!info) heroInfoTimer = setTimeout(function () { loadMovieInfo(it.id); }, 600);
    } else {
      var e = nowEntry(it.id), cur = e && e.cur;
      h = '<div class="k">EN DIRECT · ' + esc(displayName(it.name).toUpperCase()) + '</div><h1>' + esc(cur ? cur.title : displayName(it.name)) + '</h1>' +
        '<div class="s">' + esc(cur ? L.hhmm(cur.start) + ' – ' + L.hhmm(cur.end) + (e.next ? ' · ensuite : ' + e.next.title : '') : (e && e.next ? 'Ensuite ' + L.hhmm(e.next.start) + ' : ' + e.next.title : 'Programme non disponible')) + '</div>' +
        '<div class="w">' + (it.icon ? '<img src="' + esc(it.icon) + '" onerror="this.parentNode.textContent=\'' + esc(displayName(it.name)).replace(/'/g, '') + '\'">' : esc(displayName(it.name))) + '</div>';
    }
    hero.innerHTML = h;
  }

  // ---------- Guide ----------
  var G = { index: 0, first: 0 };
  function guideLines() {
    var lines = [];
    L.SECTIONS.forEach(function (s) {
      var list = S.sectionRows[s.key] || [];
      if (!list.length) return;
      lines.push({ head: s.title });
      list.forEach(function (c) { lines.push({ ch: c, list: list, title: s.title }); });
    });
    return lines;
  }

  function renderGuide() {
    $('hero').classList.add('hidden');
    $('rows').className = '';
    var lines = guideLines(), vis = 11;
    if (!lines.length) { $('rows').innerHTML = '<div class="empty">Aucune chaîne.</div>'; return; }
    if (lines[G.index] && lines[G.index].head) G.index = Math.min(lines.length - 1, G.index + 1);
    if (G.index < G.first) G.first = G.index;
    if (G.index >= G.first + vis) G.first = G.index - vis + 1;
    var h = '<div class="list">';
    for (var i = G.first; i < Math.min(lines.length, G.first + vis); i++) {
      var ln = lines[i];
      if (ln.head) { h += '<div class="line head">' + esc(ln.head) + '</div>'; continue; }
      var e = nowEntry(ln.ch.id), f = S.zone === 'rows' && i === G.index;
      requestEpg(ln.ch, f);
      h += '<div class="line' + (f ? ' f' : '') + '"><div class="c1">' + esc(displayName(ln.ch.name)) + '</div><div class="c2">' +
        (e && e.cur ? '<span class="tm">' + L.hhmm(e.cur.start) + '</span>' + esc(e.cur.title) : '<span class="tm">—</span>') + '</div><div class="c3">' +
        (e && e.next ? '<span class="tm">' + L.hhmm(e.next.start) + '</span>' + esc(e.next.title) : '') + '</div></div>';
    }
    $('rows').innerHTML = h + '</div>';
  }

  function guideKey(k) {
    var lines = guideLines();
    if (k === KEY.UP) {
      var i = G.index - 1;
      while (i >= 0 && lines[i].head) i--;
      if (i < 0) { S.zone = 'top'; S.topIndex = S.tab.live + 1; renderTop(); renderGuide(); return; }
      G.index = i;
    } else if (k === KEY.DOWN) {
      var j = G.index + 1;
      while (j < lines.length && lines[j].head) j++;
      if (j < lines.length) G.index = j;
    } else if (k === KEY.ENTER) {
      var ln = lines[G.index];
      if (ln && ln.ch) playLive(ln.list, ln.list.indexOf(ln.ch), ln.title);
      return;
    }
    renderGuide();
  }

  // ---------- Réglages ----------
  var SET = { index: 0 };
  function settingsItems() {
    return [
      { label: 'Format des chaînes', val: S.format === 'ts' ? 'TS (conseillé)' : 'HLS', act: function () { S.format = S.format === 'ts' ? 'm3u8' : 'ts'; save('format', S.format); } },
      { label: 'Recharger la liste des chaînes', val: '', act: function () { S.channelsByCat = {}; S.epg = {}; S.epgAt = {}; S.matchesAt = 0; S.versions = {}; loadLive(); } },
      { label: 'Vider « Regardées récemment »', val: S.recent.length + ' chaîne(s)', act: function () { S.recent = []; save('recent', []); } },
      { label: 'Changer de compte', val: '', act: function () { var a = load('account', {}); save('account', null); player.stop(); showLogin('', { server: a.server, username: a.username }); } },
      { label: 'Mémoire de la télé (libre / totale)', val: memoryText(), act: function () {} },
      { label: 'Mémoire utilisée par DarTV', val: appMemoryText(), act: function () {} },
      { label: 'Chaînes en mémoire', val: loadedChannels() + ' (' + Object.keys(S.channelsByCat).length + ' groupes sur ' + S.categories.length + ')', act: function () {} },
      { label: 'Version de DarTV pour Samsung', val: VERSION, act: function () {} }
    ];
  }

  function mb(bytes) { return Math.round(bytes / 1048576) + ' Mo'; }

  /** Mémoire vive de la télé (API Samsung ; absente sur ordinateur). */
  function memoryText() {
    try {
      var si = root.tizen.systeminfo;
      return mb(si.getAvailableMemory()) + ' / ' + mb(si.getTotalMemory());
    } catch (e) { return 'disponible sur la télé seulement'; }
  }

  function appMemoryText() {
    var m = root.performance && root.performance.memory;
    return m && m.usedJSHeapSize ? mb(m.usedJSHeapSize) : 'inconnue';
  }

  function loadedChannels() {
    var n = 0;
    for (var k in S.channelsByCat) if (S.channelsByCat.hasOwnProperty(k)) n += S.channelsByCat[k].length;
    return n;
  }

  function renderSettings() {
    $('hero').classList.add('hidden');
    $('rows').className = '';
    var h = '<div class="list">';
    settingsItems().forEach(function (it, i) {
      h += '<div class="line' + (S.zone === 'rows' && i === SET.index ? ' f' : '') + '"><div>' + esc(it.label) + '</div><div class="val">' + esc(it.val) + '</div></div>';
    });
    h += '</div><div class="note">Le format TS démarre plus vite. Si une chaîne ne marche pas, DarTV essaie l’autre format tout seul.<br>' +
      'Vos identifiants restent sur cette télé.</div>';
    $('rows').innerHTML = h;
  }

  function settingsKey(k) {
    var items = settingsItems();
    if (k === KEY.UP) { if (SET.index === 0) { S.zone = 'top'; S.topIndex = S.tab.live + 1; renderTop(); } else SET.index--; }
    else if (k === KEY.DOWN) SET.index = Math.min(items.length - 1, SET.index + 1);
    else if (k === KEY.ENTER) { items[SET.index].act(); if (S.screen !== 'home') return; }
    renderSettings();
  }

  // ---------- Navigation à l'accueil ----------
  function homeKey(k) {
    if (S.zone === 'top') return topKey(k);
    var tk = tabKey();
    if (tk === 'guide') return guideKey(k);
    if (tk === 'settings') return settingsKey(k);
    var rows = currentRows(), p = posOf(), row = rows[p.row];
    if (k === KEY.UP) {
      if (p.row === 0 || !rows.length) { S.zone = 'top'; S.topIndex = (S.world === 'live' ? S.tab.live : S.tab.vod) + 1; renderTop(); renderRows(true); return; }
      p.row--; p.col = rows[p.row] ? (p.colFirst[rows[p.row].key] || 0) : 0;
    } else if (k === KEY.DOWN) {
      if (p.row < rows.length - 1) { p.row++; p.col = p.colFirst[rows[p.row].key] || 0; }
    } else if (k === KEY.LEFT) {
      if (p.col > 0) p.col--;
    } else if (k === KEY.RIGHT) {
      if (row && row.items && p.col < row.items.length - 1) p.col++;
    } else if (k === KEY.ENTER) {
      openItem(); return;
    } else if (k === KEY.RED) {
      toggleFavorite(); return;
    } else return;
    // La rangée choisie à la main devient la référence (sinon renderRows la remettait à l'ancienne).
    if (rows[p.row]) p.rowKey = rows[p.row].key;
    renderRows(true);
  }

  function topKey(k) {
    var tabs = S.world === 'live' ? LIVE_TABS : VOD_TABS;
    if (k === KEY.LEFT && S.topIndex > 0) S.topIndex--;
    else if (k === KEY.RIGHT && S.topIndex < tabs.length) S.topIndex++;
    else if (k === KEY.DOWN) { S.zone = 'rows'; renderTop(); renderBody(); return; }
    else if (k === KEY.ENTER) {
      if (S.topIndex === 0) { switchWorld(); return; }
      S.zone = 'rows'; renderTop(); renderBody(); return;
    } else return;
    // Le contenu suit l'onglet survolé.
    if (S.topIndex > 0) {
      if (S.world === 'live') S.tab.live = S.topIndex - 1; else S.tab.vod = S.topIndex - 1;
    }
    renderTop();
    clearTimeout(tabTimer);
    tabTimer = setTimeout(renderBody, 180);
  }
  var tabTimer;

  function switchWorld() {
    S.world = S.world === 'live' ? 'vod' : 'live';
    S.topIndex = 0;
    S.zone = 'top';
    renderTop();
    renderBody();
  }

  function openItem() {
    var f = focusedItem();
    if (!f || !f.item) return;
    if (f.row.type === 'match') return playLive(f.item.channels, 0, f.item.home + ' – ' + f.item.away);
    if (f.row.type === 'mv') return askMovie(f.item);
    playLive(f.row.items, f.row.items.indexOf(f.item), f.row.title, f.row.key);
  }

  function toggleFavorite(ch) {
    if (!ch) { var f = focusedItem(); if (!f || f.row.type !== 'ch') return; ch = f.item; }
    var i = indexById(S.favorites, ch.id);
    if (i >= 0) { S.favorites.splice(i, 1); toast('Retirée des favoris'); }
    else { S.favorites.push(slim(ch)); toast('Ajoutée aux favoris'); }
    save('favorites', S.favorites);
    if (S.screen === 'home') renderRows(true);
  }

  function slim(ch) { return { id: ch.id, name: ch.name, icon: ch.icon, categoryId: ch.categoryId }; }
  function indexById(list, id) { for (var i = 0; i < list.length; i++) if (list[i].id === id) return i; return -1; }

  // ---------- Lecture du direct + panneau de zapping ----------
  var P = { list: [], index: 0, title: '', ext: 'ts', attempt: 0, wasPlaying: false, triedOther: false, retryTimer: null, bannerTimer: null };
  var Z = { open: false, groups: [], g: 0, index: 0, first: 0, closeTimer: null };

  function playLive(list, index, title, rowKey) {
    if (!list || !list.length) return;
    P.list = list; P.index = Math.max(0, index); P.title = title || ''; P.rowKey = rowKey;
    S.screen = 'live';
    document.body.classList.add('playing');
    $('player-ui').classList.remove('hidden');
    $('mbar').classList.add('hidden');
    startChannel();
  }

  function currentChannel() { return P.list[P.index]; }

  function startChannel() {
    var ch = currentChannel();
    P.ext = S.format; P.attempt = 0; P.wasPlaying = false; P.triedOther = false;
    clearTimeout(P.retryTimer);
    markRecent(ch);
    requestEpg(ch, true);
    showBanner('');
    openStream();
  }

  function openStream() {
    var ch = currentChannel();
    $('spinner').classList.remove('hidden');
    var url = S.api.streamUrl(ch.id, P.ext);
    player.play(url, {
      onReady: function () { P.wasPlaying = true; P.attempt = 0; $('spinner').classList.add('hidden'); if (P.ext !== S.format) { S.format = P.ext; save('format', P.ext); } },
      onBuffering: function (on) { $('spinner').classList.toggle('hidden', !on); },
      onError: onLiveError,
      onEnd: onLiveError
    });
  }

  function onLiveError() {
    if (S.screen !== 'live') return;
    P.attempt++;
    if (P.wasPlaying && P.attempt <= 5) { showBanner('Reconnexion…'); retryLater(1500); }
    else if (!P.wasPlaying && P.attempt <= 2) retryLater(900); // le serveur n'a peut-être pas libéré la chaîne précédente
    else if (!P.wasPlaying && !P.triedOther) { P.triedOther = true; P.attempt = 0; P.ext = P.ext === 'ts' ? 'm3u8' : 'ts'; retryLater(300); }
    else { $('spinner').classList.add('hidden'); showBanner('Chaîne indisponible pour le moment. OK pour réessayer, ▲▼ pour changer.', true); }
  }

  function retryLater(ms) { clearTimeout(P.retryTimer); P.retryTimer = setTimeout(function () { if (S.screen === 'live') openStream(); }, ms); }

  function markRecent(ch) {
    var i = indexById(S.recent, ch.id);
    if (i >= 0) S.recent.splice(i, 1);
    S.recent.unshift(slim(ch));
    S.recent = S.recent.slice(0, 15);
    save('recent', S.recent);
  }

  var bannerMsg = '';
  function showBanner(msg, sticky) {
    bannerMsg = msg || '';
    $('banner').classList.remove('hidden');
    renderBanner();
    clearTimeout(P.bannerTimer);
    if (!sticky && !Z.open) P.bannerTimer = setTimeout(function () { $('banner').classList.add('hidden'); }, 5000);
  }

  function renderBanner() {
    var ch = Z.open ? Z.groups[Z.g].items[Z.index] : currentChannel();
    if (!ch) return;
    var e = nowEntry(ch.id), cur = e && e.cur, num = (Z.open ? Z.index : P.index) + 1;
    $('banner').innerHTML = '<div class="s">' + (cur ? '<span class="live">DIRECT</span> &nbsp;' : '') + num + ' · ' + esc(displayName(ch.name)) +
      (cur ? ' · ' + L.hhmm(cur.start) + ' – ' + L.hhmm(cur.end) : '') + (isFav(ch.id) ? ' · ★' : '') + '</div>' +
      '<h3>' + esc(cur ? cur.title : displayName(ch.name)) + '</h3>' +
      (cur && cur.description ? '<div class="s">' + esc(cur.description.substring(0, 160)) + '</div>' : '') +
      '<div class="bar2"><i style="width:' + progress(cur) + '%"></i></div>' +
      '<div class="next">' + (e && e.next ? '<b>Ensuite ' + L.hhmm(e.next.start) + '</b> · ' + esc(e.next.title) : 'Programme non disponible') + '</div>' +
      (bannerMsg ? '<div class="msg">' + esc(bannerMsg) + '</div>' : '');
  }

  function isFav(id) { return indexById(S.favorites, id) >= 0; }

  var zapTimer;
  function zap(d) {
    P.index = (P.index + d + P.list.length) % P.list.length;
    showBanner('');
    $('spinner').classList.remove('hidden');
    player.stop();
    // On attend un court instant : zapper vite ne lance pas dix flux.
    clearTimeout(zapTimer);
    zapTimer = setTimeout(startChannel, 350);
  }

  function liveKey(k) {
    if (Z.open) return zapKey(k);
    if (k === KEY.UP || k === KEY.CH_UP) zap(-1);
    else if (k === KEY.DOWN || k === KEY.CH_DOWN) zap(1);
    else if (k === KEY.ENTER) {
      if (bannerMsg && !P.wasPlaying) { startChannel(); return; }
      if ($('banner').classList.contains('hidden')) showBanner(''); else $('banner').classList.add('hidden');
    } else if (k === KEY.RIGHT || k === KEY.RED) { toggleFavorite(currentChannel()); showBanner(''); }
    else if (k === KEY.LEFT || k === KEY.BACK || k === KEY.ESC || k === KEY.BACKSPACE) openZap();
    else if (k === KEY.STOP) closeLive();
  }

  /** Groupes du panneau : la liste d'où vient la chaîne, puis les rangées DarTV. */
  function openZap() {
    var groups = [{ key: P.rowKey || 'cur', title: P.title || 'Chaînes', items: P.list }];
    if (S.favorites.length && P.rowKey !== 'fav') groups.push({ key: 'fav', title: 'Favoris', items: S.favorites });
    L.SECTIONS.forEach(function (s) {
      var l = S.sectionRows[s.key] || [];
      if (l.length && s.key !== P.rowKey) groups.push({ key: s.key, title: s.title, items: l });
    });
    Z.groups = groups; Z.g = 0; Z.index = P.index; Z.first = Math.max(0, P.index - 4); Z.open = true;
    document.body.classList.add('zap');
    $('zap').classList.remove('hidden');
    $('hint').classList.remove('hidden');
    renderZap();
    showBanner('', true);
    armZapClose();
  }

  function closeZap() {
    Z.open = false;
    document.body.classList.remove('zap');
    $('zap').classList.add('hidden');
    $('hint').classList.add('hidden');
    $('banner').classList.add('hidden');
  }

  function armZapClose() { clearTimeout(Z.closeTimer); Z.closeTimer = setTimeout(function () { if (Z.open) closeZap(); }, 12000); }

  function renderZap() {
    var g = Z.groups[Z.g], vis = 11, cur = currentChannel();
    if (Z.index < Z.first) Z.first = Z.index;
    if (Z.index >= Z.first + vis) Z.first = Z.index - vis + 1;
    var h = '<div class="g">◀ ' + esc(g.title) + ' ▶ &nbsp;·&nbsp; <b>' + g.items.length + ' chaînes</b></div>';
    for (var i = Z.first; i < Math.min(g.items.length, Z.first + vis); i++) {
      var ch = g.items[i], e = nowEntry(ch.id);
      requestEpg(ch, i === Z.index);
      h += '<div class="ch' + (i === Z.index ? ' f' : '') + (cur && ch.id === cur.id ? ' play' : '') + '"><span class="num">' + (i + 1) + '</span><span class="nm">' +
        esc(displayName(ch.name)) + '</span><span class="pr">' + esc(e && e.cur ? e.cur.title : '') + '</span></div>';
    }
    $('zap').innerHTML = h;
    renderBanner();
  }

  function zapKey(k) {
    var g = Z.groups[Z.g];
    armZapClose();
    if (k === KEY.UP) Z.index = Math.max(0, Z.index - 1);
    else if (k === KEY.DOWN) Z.index = Math.min(g.items.length - 1, Z.index + 1);
    else if (k === KEY.LEFT || k === KEY.RIGHT) {
      Z.g = (Z.g + (k === KEY.RIGHT ? 1 : -1) + Z.groups.length) % Z.groups.length;
      Z.index = 0; Z.first = 0;
    } else if (k === KEY.CH_UP) Z.index = Math.max(0, Z.index - 10);
    else if (k === KEY.CH_DOWN) Z.index = Math.min(g.items.length - 1, Z.index + 10);
    else if (k === KEY.ENTER) {
      var ch = g.items[Z.index], same = currentChannel() && ch.id === currentChannel().id;
      P.list = g.items; P.index = Z.index; P.title = g.title; P.rowKey = g.key;
      closeZap();
      if (!same) { player.stop(); startChannel(); } else showBanner('');
      return;
    } else if (k === KEY.BACK || k === KEY.ESC || k === KEY.BACKSPACE) { closeLive(); return; }
    renderZap();
  }

  function closeLive() {
    clearTimeout(P.retryTimer); clearTimeout(zapTimer);
    player.stop();
    closeZap();
    $('spinner').classList.add('hidden');
    showHome();
    setTimeout(scanMatches, 2000);
  }

  // ---------- À la demande ----------
  function ensureVod(k) {
    if (!S.vodCats && !S.vodLoading.cats) {
      S.vodLoading.cats = true;
      S.api.vodCategories().then(function (cats) {
        S.vodCats = cats.filter(function (c) { return !L.isAdult(c.name); });
        S.vodLoading.cats = false;
        if (S.screen === 'home' && S.world === 'vod') renderBody();
      }, function () { S.vodLoading.cats = false; toast('Catalogue des films indisponible'); });
      return;
    }
    if (!S.vodCats) return;
    var group = k === 'films' ? 'films' : (k === 'vkids' ? 'kids' : null);
    if (!group || S.vodRows[group] || S.vodLoading[group]) return;
    S.vodLoading[group] = true;
    var picks = L.pickVod(S.vodCats, group), rows = [];
    // Les rangées apparaissent l'une après l'autre.
    picks.reduce(function (p, pick) {
      return p.then(function () {
        return loadMovies(pick.category.id).then(function (movies) {
          if (movies.length) {
            rows.push({ key: pick.rule.key, title: pick.rule.title, type: 'mv', items: L.newest(movies, 30) });
            S.vodRows[group] = rows.slice();
            if (S.screen === 'home' && S.world === 'vod') renderRows(true);
          }
        });
      });
    }, Promise.resolve()).then(function () {
      S.vodRows[group] = rows.slice();
      S.vodLoading[group] = false;
      if (S.screen === 'home' && S.world === 'vod') renderRows(true);
    });
  }

  function loadMovies(catId) {
    if (S.moviesByCat[catId]) return Promise.resolve(S.moviesByCat[catId]);
    return S.api.vodStreams(catId).then(function (list) {
      S.moviesByCat[catId] = L.newest(list, 500);
      return S.moviesByCat[catId];
    }, function () { S.moviesByCat[catId] = []; return []; });
  }

  function loadMovieInfo(id) {
    if (S.movieInfo[id]) return;
    S.api.vodInfo(id).then(function (info) {
      S.movieInfo[id] = info;
      var f = focusedItem();
      if (S.screen === 'home' && f && f.item && f.item.id === id) renderHero();
    }, function () { S.movieInfo[id] = { plot: '', genre: '', duration: '', year: '' }; });
  }

  function resumeOf(id) { for (var i = 0; i < S.resume.length; i++) if (S.resume[i].movie.id === id) return S.resume[i]; return null; }

  // Choix « Reprendre / Depuis le début ».
  var D = { open: false, opts: [], index: 0 };
  function askMovie(m) {
    var r = resumeOf(m.id);
    if (!r) return playMovie(m, 0);
    D.opts = [{ label: 'Reprendre à ' + fmtDur(r.pos), act: function () { playMovie(m, r.pos); } },
      { label: 'Depuis le début', act: function () { playMovie(m, 0); } }];
    D.index = 0; D.open = true;
    renderDialog(L.cleanTitle(m.name));
  }

  function renderDialog(title) {
    if (title !== undefined) D.title = title;
    var h = '<div class="box"><h3>' + esc(D.title) + '</h3>';
    D.opts.forEach(function (o, i) { h += '<div class="opt' + (i === D.index ? ' f' : '') + '">' + esc(o.label) + '</div>'; });
    $('dialog').innerHTML = h + '</div>';
    $('dialog').classList.remove('hidden');
  }

  function dialogKey(k) {
    if (k === KEY.UP) D.index = Math.max(0, D.index - 1);
    else if (k === KEY.DOWN) D.index = Math.min(D.opts.length - 1, D.index + 1);
    else if (k === KEY.ENTER) { D.open = false; $('dialog').classList.add('hidden'); D.opts[D.index].act(); return; }
    else if (k === KEY.BACK || k === KEY.ESC || k === KEY.BACKSPACE) { D.open = false; $('dialog').classList.add('hidden'); return; }
    renderDialog();
  }

  var M = { movie: null, saveTimer: null, barTimer: null, seekTarget: null, seekTimer: null };
  function playMovie(m, startMs) {
    M.movie = m;
    S.screen = 'movie';
    document.body.classList.add('playing');
    $('player-ui').classList.remove('hidden');
    $('banner').classList.add('hidden');
    $('spinner').classList.remove('hidden');
    player.play(S.api.movieUrl(m.id, m.ext), {
      vod: true,
      startMs: startMs,
      onReady: function () { $('spinner').classList.add('hidden'); showMovieBar(); },
      onBuffering: function (on) { $('spinner').classList.toggle('hidden', !on); },
      onError: function () { $('spinner').classList.add('hidden'); toast('Ce film ne peut pas être lu.', 4000); closeMovie(false); },
      onEnd: function () { closeMovie(true); }
    });
    clearInterval(M.saveTimer);
    M.saveTimer = setInterval(saveResume, 30000);
  }

  function saveResume(finished) {
    if (!M.movie) return;
    var pos = player.position(), dur = player.duration(), id = M.movie.id;
    S.resume = S.resume.filter(function (r) { return r.movie.id !== id; });
    if (!finished && dur > 0 && pos > 120000 && pos < dur * 0.95) {
      S.resume.unshift({ movie: { id: id, name: M.movie.name, icon: M.movie.icon, ext: M.movie.ext, categoryId: M.movie.categoryId }, pos: pos, dur: dur });
    }
    S.resume = S.resume.slice(0, 20);
    save('resume', S.resume);
  }

  function showMovieBar() {
    $('mbar').classList.remove('hidden');
    renderMovieBar();
    clearTimeout(M.barTimer);
    M.barTimer = setTimeout(function () { if (!player.isPaused()) $('mbar').classList.add('hidden'); }, 5000);
  }

  function renderMovieBar() {
    if (!M.movie) return;
    var pos = M.seekTarget !== null ? M.seekTarget : player.position(), dur = player.duration();
    $('mbar').innerHTML = '<h3>' + (player.isPaused() ? '❚❚ ' : '') + esc(L.cleanTitle(M.movie.name)) + '</h3><div class="track"><i style="width:' +
      (dur ? Math.min(100, pos * 100 / dur) : 0) + '%"></i></div><div class="tm"><span>' + fmtDur(pos) + '</span><span>◀ −10 s · OK pause · +30 s ▶</span><span>' + (dur ? fmtDur(dur) : '') + '</span></div>';
  }

  /** Les appuis rapprochés s'additionnent ; on saute une seule fois à la fin. */
  function seek(delta) {
    var base = M.seekTarget !== null ? M.seekTarget : player.position(), dur = player.duration();
    M.seekTarget = Math.max(0, base + delta);
    if (dur) M.seekTarget = Math.min(M.seekTarget, dur - 3000);
    showMovieBar();
    clearTimeout(M.seekTimer);
    M.seekTimer = setTimeout(function () {
      var t = M.seekTarget; M.seekTarget = null;
      player.seekBy(t - player.position());
    }, 700);
  }

  function movieKey(k) {
    if (k === KEY.ENTER || k === KEY.PLAY_PAUSE || k === KEY.PLAY || k === KEY.PAUSE) { player.togglePause(); showMovieBar(); }
    else if (k === KEY.LEFT || k === KEY.RW) seek(-10000);
    else if (k === KEY.RIGHT || k === KEY.FF) seek(30000);
    else if (k === KEY.UP || k === KEY.DOWN) showMovieBar();
    else if (k === KEY.BACK || k === KEY.ESC || k === KEY.BACKSPACE || k === KEY.STOP) closeMovie(false);
  }

  function closeMovie(finished) {
    if (S.screen !== 'movie') return;
    saveResume(finished);
    clearInterval(M.saveTimer);
    player.stop();
    M.movie = null;
    $('mbar').classList.add('hidden');
    $('spinner').classList.add('hidden');
    S.world = 'vod';
    showHome();
  }

  // ---------- Touches ----------
  function onKey(ev) {
    var k = ev.keyCode;
    if (S.screen === 'login') { if (loginKey(k)) ev.preventDefault(); return; }
    ev.preventDefault();
    if (D.open) return dialogKey(k);
    if (S.screen === 'live') return liveKey(k);
    if (S.screen === 'movie') return movieKey(k);
    if (S.screen !== 'home') { if (k === KEY.BACK) exitApp(); return; }
    if (k === KEY.BACK || k === KEY.ESC || k === KEY.BACKSPACE) return homeBack();
    homeKey(k);
  }

  /** Retour : rangées → barre du haut → Direct → quitter (deux appuis). */
  function homeBack() {
    if (S.zone === 'rows') { S.zone = 'top'; S.topIndex = (S.world === 'live' ? S.tab.live : S.tab.vod) + 1; renderTop(); renderBody(); return; }
    if (S.world === 'vod') { S.world = 'live'; S.topIndex = 0; renderTop(); renderBody(); return; }
    if (Date.now() - S.exitArmed < 2500) return exitApp();
    S.exitArmed = Date.now();
    toast('Appuyez encore sur Retour pour quitter DarTV');
  }

  function exitApp() {
    player.stop();
    try { root.tizen.application.getCurrentApplication().exit(); } catch (e) { toast('Au revoir !'); }
  }

  /** Bouton Accueil de la télé : on coupe le flux (connexion IPTV libérée), on relance au retour. */
  function onVisibility() {
    if (document.hidden) {
      if (S.screen === 'live') { clearTimeout(P.retryTimer); player.stop(); }
      if (S.screen === 'movie' && M.movie) { M.paused = { movie: M.movie, pos: player.position() }; saveResume(false); player.stop(); }
    } else {
      if (S.screen === 'live') startChannel();
      if (S.screen === 'movie' && M.paused) { var r = M.paused; M.paused = null; playMovie(r.movie, r.pos); }
    }
  }

  root.DarApp = { start: start, version: VERSION };
})(this);
