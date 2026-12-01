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
  var VERSION = '1.4.1';

  // ---------- Stockage (sur la télé seulement) ----------
  function load(key, def) {
    try { var v = localStorage.getItem('dartv.' + key); return v === null ? def : JSON.parse(v); } catch (e) { return def; }
  }
  function save(key, v) { try { localStorage.setItem('dartv.' + key, JSON.stringify(v)); } catch (e) {} }
  function drop(key) { try { localStorage.removeItem('dartv.' + key); } catch (e) {} }

  // ---------- Fournisseurs (plusieurs comptes Xtream) ----------
  // Chaque fournisseur garde ses favoris, chaînes récentes, reprises et format (les numéros
  // de chaînes et de films ne se ressemblent pas d'un fournisseur à l'autre).
  var PER_ACCOUNT = ['favorites', 'recent', 'resume', 'seriesResume', 'format'];

  function hostOf(server) {
    var m = /^(?:https?:\/\/)?([^\/:?#]+)/i.exec(String(server || '').trim());
    return m ? m[1] : String(server || '');
  }

  /** Liste des fournisseurs ; reprend l'ancien compte unique (et ses données) la première fois. */
  function accounts() {
    var list = load('accounts', null);
    if (list) return list;
    list = [];
    var old = load('account', null);
    if (old && old.server) {
      list.push({ id: 'a1', label: hostOf(old.server), server: old.server, username: old.username, password: old.password });
      PER_ACCOUNT.forEach(function (k) { var v = load(k, null); if (v !== null) { save('a1.' + k, v); drop(k); } });
      save('activeAccount', 'a1');
    }
    drop('account');
    save('accounts', list);
    return list;
  }

  function activeAccount() {
    var list = accounts(), id = load('activeAccount', null);
    for (var i = 0; i < list.length; i++) if (list[i].id === id) return list[i];
    return list[0] || null;
  }

  function accKey(k) { return (S.accountId || 'demo') + '.' + k; }
  function loadAcc(k, def) { return load(accKey(k), def); }
  function saveAcc(k, v) { save(accKey(k), v); }

  /** Nom affiché : l'adresse du serveur, plus l'identifiant si deux comptes ont le même serveur. */
  function labelFor(acc, list) {
    var host = hostOf(acc.server), same = 0;
    list.forEach(function (a) { if (a !== acc && hostOf(a.server) === host) same++; });
    return same ? host + ' · ' + acc.username : host;
  }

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
    { key: 'vkids', label: 'Enfants' }, { key: 'browse', label: 'Parcourir' }, { key: 'search', label: '🔍 Rechercher' }
    // Recherche : une seule demande par liste (voir loadFull). La 1.3.0 parcourait des centaines
    // de catégories et avait fait bloquer la connexion de la maison par le serveur.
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
    accountId: null, accountLabel: '',
    favorites: [], recent: [], format: 'ts', resume: [], seriesResume: [],
    vodCats: null, vodRows: {}, vodLoading: {}, moviesByCat: {}, movieInfo: {},
    seriesCats: null, seriesRows: {}, seriesLoading: {}, seriesByCat: {},
    loginMode: null,           // null | { mode: 'add' } | { mode: 'edit', id }
    screen: 'loading',         // loading | login | home | live | movie | series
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
    if (S.demo) { useAccount({ id: 'demo', label: 'Démo' }); connect(root.DemoXtream.create()); return; }
    var acc = activeAccount();
    if (acc) { useAccount(acc); connect(new root.Xtream(acc), true); }
    else showLogin('');
  }

  /** Données propres au fournisseur choisi. */
  function useAccount(acc) {
    S.accountId = acc.id;
    S.accountLabel = acc.label || hostOf(acc.server);
    S.favorites = loadAcc('favorites', []);
    S.recent = loadAcc('recent', []);
    S.resume = loadAcc('resume', []);
    S.seriesResume = loadAcc('seriesResume', []);
    S.format = loadAcc('format', 'ts');
  }

  /** Oublie tout ce qui vient du fournisseur précédent (chaînes, programme, catalogue). */
  function resetCatalog() {
    S.categories = []; S.catById = {}; S.channelsByCat = {}; S.catLoading = {};
    S.sectionRows = {}; S.sectionsReady = false; S.versions = {};
    S.epg = {}; S.epgAt = {}; S.epgPending = {}; S.epgQueue = [];
    S.matches = []; S.matchesAt = 0;
    S.vodCats = null; S.vodRows = {}; S.vodLoading = {}; S.moviesByCat = {}; S.movieInfo = {};
    S.seriesCats = null; S.seriesRows = {}; S.seriesLoading = {}; S.seriesByCat = {};
    S.pos = {}; S.world = 'live'; S.tab = { live: 0, vod: 1 }; S.zone = 'rows';
  }

  function switchAccount(id) {
    var list = accounts(), acc = null;
    for (var i = 0; i < list.length; i++) if (list[i].id === id) acc = list[i];
    if (!acc || acc.id === S.accountId) return;
    player.stop();
    save('activeAccount', acc.id);
    resetCatalog();
    useAccount(acc);
    $('ui').classList.add('hidden');
    connect(new root.Xtream(acc), true);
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
    var acc = prefill || {};
    $('in-server').value = acc.server || '';
    $('in-user').value = acc.username || '';
    $('in-pass').value = '';
    $('login-title').textContent = S.loginMode && S.loginMode.mode === 'add'
      ? 'Ajouter un fournisseur IPTV (Xtream Codes). Retour pour annuler.'
      : 'Connectez votre abonnement IPTV (Xtream Codes).';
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
    } else if (k === KEY.BACK) {
      // Ajout d'un fournisseur annulé : retour au fournisseur en cours.
      if (S.loginMode && S.loginMode.mode === 'add' && S.sectionsReady) { S.loginMode = null; $('login').classList.add('hidden'); showHome(); return true; }
      exitApp(); return true;
    }
    renderLoginFocus();
    return true;
  }

  function connect(api, silent, accToSave) {
    if (silent) $('loading').classList.remove('hidden');
    api.login().then(function (info) {
      S.accountInfo = info || null;
      if (accToSave) {
        var acc = rememberAccount(accToSave);
        if (acc.id !== S.accountId) { resetCatalog(); useAccount(acc); }
      }
      S.api = api;
      S.loginMode = null;
      $('in-pass').value = '';
      $('in-pass').type = 'password';
      $('login').classList.add('hidden');
      return loadLive();
    }).catch(function (e) {
      // Serveur ou Internet momentanément absent : on réessaie, sans redemander le mot de passe.
      if (!accToSave && S.accountId && S.accountId !== 'demo' && !/Identifiants|Accès refusé|Compte/.test(e.message)) return offline(api, e.message);
      $('loading').classList.add('hidden');
      // Connexion refusée au démarrage : on corrige ce compte-là.
      if (!accToSave && S.accountId && S.accountId !== 'demo') S.loginMode = { mode: 'edit', id: S.accountId };
      var prefill = accToSave || activeAccount() || {};
      showLogin(e.message, { server: prefill.server, username: prefill.username });
    });
  }

  var offlineTimer;
  function offline(api, msg) {
    S.screen = 'offline';
    $('loading').classList.remove('hidden');
    var left = 15;
    (function tick() {
      $('loading-msg').innerHTML = esc(msg) + '<br><br>Nouvel essai dans ' + left + ' s · OK : réessayer maintenant<br>Retour : changer de fournisseur';
      clearTimeout(offlineTimer);
      if (left-- <= 0) { S.screen = 'loading'; connect(api, true); return; }
      offlineTimer = setTimeout(tick, 1000);
    })();
    S.offlineApi = api;
  }

  function offlineKey(k) {
    if (k === KEY.ENTER) { clearTimeout(offlineTimer); S.screen = 'loading'; $('loading-msg').textContent = 'Connexion…'; connect(S.offlineApi, true); }
    else if (k === KEY.BACK || k === KEY.ESC || k === KEY.BACKSPACE) {
      clearTimeout(offlineTimer);
      $('loading').classList.add('hidden');
      var list = accounts();
      if (list.length > 1) { S.screen = 'home'; $('ui').classList.add('hidden'); openAccounts(); }
      else { var a = activeAccount() || {}; S.loginMode = { mode: 'edit', id: S.accountId }; showLogin('', { server: a.server, username: a.username }); }
    }
  }

  /** Enregistre un compte qui vient de se connecter (nouveau, ou corrigé) et le rend actif. */
  function rememberAccount(a) {
    var list = accounts(), acc = null, m = S.loginMode;
    if (m && m.mode === 'edit') for (var i = 0; i < list.length; i++) if (list[i].id === m.id) acc = list[i];
    // Même serveur et même identifiant : c'est le même compte (mot de passe changé).
    if (!acc) for (var j = 0; j < list.length; j++) if (hostOf(list[j].server) === hostOf(a.server) && list[j].username === a.username) acc = list[j];
    if (!acc) { acc = { id: 'a' + Date.now() }; list.push(acc); }
    acc.server = a.server; acc.username = a.username; acc.password = a.password;
    list.forEach(function (x) { x.label = labelFor(x, list); });
    save('accounts', list);
    save('activeAccount', acc.id);
    return acc;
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
      // Fin d'abonnement proche : on prévient (une fois par lancement).
      var n = daysLeft();
      if (n !== null && n <= 7) setTimeout(function () { toast(n < 0 ? 'Abonnement IPTV terminé' : 'Abonnement IPTV : fin dans ' + n + ' jour' + (n > 1 ? 's' : '') + ' (' + subscriptionText().split(' (')[0] + ')', 8000); }, 2500);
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
    var sr = S.seriesResume.length ? [{ key: 'sresume', title: 'Séries en cours', type: 'sr', items: S.seriesResume.map(function (r) { return r.series; }) }] : [];
    var mr = S.resume.length ? [{ key: 'resume', title: k === 'resume' ? 'Films commencés' : 'Reprendre', type: 'mv', items: S.resume.map(function (r) { return r.movie; }) }] : [];
    if (k === 'resume') return sr.concat(mr);
    if (k === 'films') return mr.concat(S.vodRows.films || []);
    if (k === 'series') return sr.concat(S.seriesRows.series || []);
    if (k === 'vkids') return (S.vodRows.kids || []).concat(S.seriesRows.kids_series || []);
    if (k === 'search') {
      var out = [];
      if (Q.films.length) out.push({ key: 'qfilms', title: 'Films trouvés', type: 'mv', items: Q.films });
      if (Q.series.length) out.push({ key: 'qseries', title: 'Séries trouvées', type: 'sr', items: Q.series });
      return out;
    }
    if (k === 'browse') {
      var films = (S.vodCats ? L.browseOrder(S.vodCats) : []).map(function (c) {
        return { key: 'vcat:' + c.id, title: c.name, type: 'mv', items: S.moviesByCat[c.id] || null, vodCatId: c.id };
      });
      var series = (S.seriesCats ? L.browseOrder(S.seriesCats) : []).map(function (c) {
        return { key: 'scat:' + c.id, title: 'Séries · ' + c.name, type: 'sr', items: S.seriesByCat[c.id] || null, srCatId: c.id };
      });
      return films.concat(series);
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
    $('seriesView').classList.add('hidden');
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
    // Bouton Utilisateur : fournisseur en cours (OK pour en changer ou en ajouter un).
    $('user').className = 'user' + (S.zone === 'top' && S.topIndex === tabs.length + 1 ? ' f' : '');
    $('user').textContent = '👤 ' + S.accountLabel;
  }

  var bodyMode = '';
  function renderBody() {
    var k = tabKey();
    if (S.world === 'vod') { ensureVod(k); ensureSeries(k); }
    if (k === 'guide') { bodyMode = 'guide'; renderGuide(); return; }
    if (k === 'settings') { bodyMode = 'settings'; renderSettings(); return; }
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
      var tk = tabKey(), msg = S.world === 'vod'
        ? (tk === 'search' ? searchStatus(true) : tk === 'resume' ? 'Rien de commencé pour l’instant.'
          : (tk === 'series' && S.seriesCats && !S.seriesLoading.series ? 'Aucune série trouvée pour votre abonnement.' : 'Chargement du catalogue…'))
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
    if (row.type === 'mv' || row.type === 'sr') return 9;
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
    if (row.type === 'mv' || row.type === 'sr') {
      var r = row.type === 'mv' ? resumeOf(it.id) : null, bar = r && r.dur ? '<div class="bar"><i style="width:' + Math.round(r.pos * 100 / r.dur) + '%"></i></div>' : '';
      if (row.type === 'sr') { var sres = seriesResumeOf(it.id); if (sres) bar = '<div class="epl">S' + sres.s + ' E' + sres.e + '</div>'; }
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
    } else if (row.srCatId) {
      loadSeriesCat(row.srCatId).then(function () { if (S.screen === 'home') renderRows(true); });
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
    if (tabKey() === 'search' && S.world === 'vod') return renderSearchBox();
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
    } else if (f.row.type === 'sr') {
      var res = seriesResumeOf(it.id);
      var ssub = [it.year, it.genre, it.rating ? '★ ' + it.rating : ''].filter(Boolean).join(' · ');
      h = '<div class="k">' + (res ? 'REPRENDRE · SAISON ' + res.s + ' ÉPISODE ' + res.e : 'SÉRIE') + '</div><h1>' + esc(L.cleanTitle(it.name)) + '</h1><div class="s">' + esc(ssub) + '</div>' +
        '<div class="d">' + esc(it.plot || '') + '</div>' + (it.icon ? '<div class="w"><img src="' + esc(it.icon) + '"></div>' : '');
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
      { label: 'Format des chaînes', val: S.format === 'ts' ? 'TS (conseillé)' : 'HLS', act: function () { S.format = S.format === 'ts' ? 'm3u8' : 'ts'; saveAcc('format', S.format); } },
      { label: 'Recharger la liste des chaînes', val: '', act: function () { S.channelsByCat = {}; S.epg = {}; S.epgAt = {}; S.matchesAt = 0; S.versions = {}; loadLive(); } },
      { label: 'Vider « Regardées récemment »', val: S.recent.length + ' chaîne(s)', act: function () { S.recent = []; saveAcc('recent', []); } },
      { label: 'Fournisseur IPTV', val: S.accountLabel + ' (' + accounts().length + ' en tout)', act: openAccounts },
      { label: 'Fin de l’abonnement', val: subscriptionText(), act: function () {} },
      { label: 'Connexions simultanées autorisées', val: S.accountInfo && S.accountInfo.maxConnections ? String(S.accountInfo.maxConnections) : 'inconnu', act: function () {} },
      { label: 'Supprimer ce fournisseur de la télé', val: '', act: askDeleteAccount },
      { label: 'Mémoire de la télé (libre / totale)', val: memoryText(), act: function () {} },
      { label: 'Mémoire utilisée par DarTV', val: appMemoryText(), act: function () {} },
      { label: 'Chaînes en mémoire', val: loadedChannels() + ' (' + Object.keys(S.channelsByCat).length + ' groupes sur ' + S.categories.length + ')', act: function () {} },
      { label: 'Version de DarTV pour Samsung', val: VERSION, act: function () {} }
    ];
  }

  // ---------- Menu Utilisateur (fournisseurs) ----------
  function openAccounts() {
    var list = accounts();
    D.opts = list.map(function (a) {
      var on = a.id === S.accountId;
      return { label: (on ? '✓ ' : '      ') + a.label + (on ? '  (en cours)' : ''), act: function () {
        if (!on) switchAccount(a.id);
        else if (!S.sectionsReady) connect(new root.Xtream(a), true); // pas encore connecté : on réessaie
      } };
    });
    D.opts.push({ label: '＋ Ajouter un fournisseur', act: addAccount });
    D.index = 0;
    for (var i = 0; i < list.length; i++) if (list[i].id === S.accountId) D.index = i;
    D.open = true;
    D.onBack = S.sectionsReady ? null : function () { var acc = activeAccount(); if (acc) connect(new root.Xtream(acc), true); };
    renderDialog('Fournisseur IPTV');
  }

  function addAccount() {
    player.stop();
    S.loginMode = { mode: 'add' };
    showLogin('');
  }

  function askDeleteAccount() {
    if (S.demo) return;
    D.opts = [
      { label: 'Non, garder ' + S.accountLabel, act: function () {} },
      { label: 'Oui, supprimer ' + S.accountLabel + ' de cette télé', act: deleteAccount }
    ];
    D.index = 0; D.open = true;
    renderDialog('Supprimer ce fournisseur ? Ses identifiants, favoris et reprises seront effacés de la télé.');
  }

  function deleteAccount() {
    var id = S.accountId, list = accounts().filter(function (a) { return a.id !== id; });
    PER_ACCOUNT.forEach(function (k) { drop(id + '.' + k); });
    list.forEach(function (x) { x.label = labelFor(x, list); });
    save('accounts', list);
    player.stop();
    resetCatalog();
    if (list.length) { save('activeAccount', list[0].id); S.accountId = null; switchAccount(list[0].id); }
    else { drop('activeAccount'); S.accountId = null; S.loginMode = null; showLogin(''); }
  }

  function daysLeft() {
    var exp = S.accountInfo && S.accountInfo.expiresAt;
    return exp ? Math.floor((exp - Date.now()) / 86400000) : null;
  }

  /** « 15/03/2027 (dans 104 jours) », d'après ce que le fournisseur envoie à la connexion. */
  function subscriptionText() {
    var info = S.accountInfo;
    if (!info) return 'inconnue';
    if (!info.expiresAt) return 'illimité (pas de date de fin)';
    var d = new Date(info.expiresAt), n = daysLeft();
    var txt = L.pad2(d.getDate()) + '/' + L.pad2(d.getMonth() + 1) + '/' + d.getFullYear();
    txt += n < 0 ? ' (terminé)' : (n === 0 ? ' (aujourd’hui)' : ' (dans ' + n + ' jour' + (n > 1 ? 's' : '') + ')');
    return txt + (info.trial ? ' · essai' : '');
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
    if (S.zone === 'search') return searchZoneKey(k);
    if (tk === 'guide') return guideKey(k);
    if (tk === 'settings') return settingsKey(k);
    var rows = currentRows(), p = posOf(), row = rows[p.row];
    if (k === KEY.UP) {
      if ((p.row === 0 || !rows.length) && tk === 'search' && S.world === 'vod') { S.zone = 'search'; renderSearchBox(); renderRows(true); return; }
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
    var userIndex = tabs.length + 1;
    if (k === KEY.LEFT && S.topIndex > 0) S.topIndex--;
    else if (k === KEY.RIGHT && S.topIndex < userIndex) S.topIndex++;
    else if (k === KEY.DOWN) { S.zone = searchTabOpen() ? 'search' : 'rows'; renderTop(); renderBody(); return; }
    else if (k === KEY.ENTER) {
      if (S.topIndex === 0) { switchWorld(); return; }
      if (S.topIndex === userIndex) { openAccounts(); return; }
      S.zone = searchTabOpen() ? 'search' : 'rows'; renderTop(); renderBody(); return;
    } else return;
    // Le contenu suit l'onglet survolé.
    if (S.topIndex > 0 && S.topIndex < userIndex) {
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
    if (f.row.type === 'sr') return openSeries(f.item);
    playLive(f.row.items, f.row.items.indexOf(f.item), f.row.title, f.row.key);
  }

  function toggleFavorite(ch) {
    if (!ch) { var f = focusedItem(); if (!f || f.row.type !== 'ch') return; ch = f.item; }
    var i = indexById(S.favorites, ch.id);
    if (i >= 0) { S.favorites.splice(i, 1); toast('Retirée des favoris'); }
    else { S.favorites.push(slim(ch)); toast('Ajoutée aux favoris'); }
    saveAcc('favorites', S.favorites);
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
      onReady: function () { P.wasPlaying = true; P.attempt = 0; $('spinner').classList.add('hidden'); if (P.ext !== S.format) { S.format = P.ext; saveAcc('format', P.ext); } },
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
    saveAcc('recent', S.recent);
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

  // ---------- Recherche (films et séries) ----------
  // Le fournisseur n'a pas de recherche : on parcourt ses catégories (françaises d'abord, puis
  // arabes, puis le reste) et on ne garde qu'un petit index des titres. La première recherche
  // prend un peu de temps ; les suivantes sont immédiates.
  var Q = { text: '', films: [], series: [], token: 0, running: false, done: 0, total: 0, idx: { mv: {}, sr: {} } };
  var MAX_FOUND = 120;
  var SEARCH_ENABLED = true; // interrupteur de sécurité
  var SEARCH_MIN_FREE_MB = 500;
  function freeMemoryMb() {
    try { return Math.round(root.tizen.systeminfo.getAvailableMemory() / 1048576); } catch (e) { return null; }
  }

  function searchTabOpen() { return S.world === 'vod' && tabKey() === 'search'; }

  function searchStatus(empty) {
    if (Q.blocked) return Q.blocked;
    if (!Q.text) return 'Tapez un titre (film ou série), puis OK.';
    if (Q.running) return Q.step ? 'Première recherche : téléchargement de la liste des ' + Q.step + '… ' + (Q.prepared ? Q.prepared + ' titres prêts' : '(une seule fois)') : 'Recherche de « ' + Q.text + ' »…';
    if (empty) return 'Aucun film ni série pour « ' + Q.text + ' ».';
    return Q.films.length + ' film(s) et ' + Q.series.length + ' série(s) pour « ' + Q.text + ' »';
  }

  function renderSearchBox() {
    var hero = $('hero');
    hero.classList.remove('poster');
    if (!$('q')) {
      hero.innerHTML = '<div class="k">RECHERCHER UN FILM OU UNE SÉRIE</div><input id="q" type="text" autocomplete="off" placeholder="Titre, acteur…">' +
        '<div class="s" id="qstatus"></div><div class="d" id="qhint"></div>';
      $('q').value = Q.text;
    }
    $('q').className = S.zone === 'search' ? 'f' : '';
    $('qstatus').textContent = searchStatus(false);
    var f = focusedItem();
    $('qhint').textContent = S.zone === 'search' ? 'OK : écrire · ▼ : résultats' : (f && f.item ? L.cleanTitle(f.item.name) : '');
  }

  function searchZoneKey(k) {
    if (k === KEY.UP) { S.zone = 'top'; S.topIndex = S.tab.vod + 1; renderTop(); renderSearchBox(); return; }
    if (k === KEY.DOWN) { if (Q.films.length || Q.series.length) { S.zone = 'rows'; var p = posOf(); p.row = 0; p.col = 0; renderRows(true); } return; }
    if (k === KEY.ENTER) { $('q').focus(); }
  }

  /** Pendant la saisie (clavier de la télé) : OK / Terminé lance la recherche. */
  function searchTypingKey(k) {
    var q = $('q');
    if (k === KEY.ENTER || k === KEY.IME_DONE || k === KEY.DOWN) { q.blur(); runSearch(q.value); return true; }
    if (k === KEY.IME_CANCEL || k === KEY.BACK || k === KEY.UP) { q.blur(); return true; }
    return false;
  }

  function wordsOf(text) {
    return L.normalize(text).replace(/[^A-Z0-9؀-ۿ ]/g, ' ').split(/\s+/).filter(function (w) { return w.length > 0; });
  }

  // Liste complète des films (ou des séries) : UNE seule demande au serveur, comme IPTV Smarters,
  // faite seulement quand on lance une recherche, puis gardée jusqu'à la fermeture de DarTV.
  // Pas de nouvelle tentative automatique : après un échec, on attend 10 minutes.
  var FULL = { mv: null, sr: null }, FULL_LOADING = { mv: null, sr: null }, FULL_FAILED = { mv: 0, sr: 0 };

  /** [id, titre normalisé, nom, affiche, extension ou année, catégorie, note] : le strict nécessaire. */
  function compact(type, o) {
    var id = parseInt(type === 'mv' ? o.stream_id : o.series_id, 10);
    if (isNaN(id)) return null;
    var name = String(o.name || '').trim(), icon = String((type === 'mv' ? o.stream_icon : o.cover) || '');
    var rating = parseFloat(o.rating);
    return [id, ' ' + wordsOf(name).join(' ') + ' ', name, icon.indexOf('http') === 0 ? icon : null,
      type === 'mv' ? (String(o.container_extension || '') || 'mp4') : String(o.releaseDate || o.release_date || '').substring(0, 4),
      String(o.category_id || ''), rating > 0 ? rating : null];
  }

  function loadFull(type) {
    if (FULL[type]) return Promise.resolve(FULL[type]);
    if (FULL_LOADING[type]) return FULL_LOADING[type];
    if (Date.now() - FULL_FAILED[type] < 10 * 60000) return Promise.reject(new Error('Liste indisponible, réessayez dans quelques minutes.'));
    FULL_LOADING[type] = new Promise(function (resolve, reject) {
      if (!S.api.apiUrl) return resolve(demoFull(type)); // mode démonstration
      var x = new XMLHttpRequest();
      x.open('GET', S.api.apiUrl(type === 'mv' ? 'get_vod_streams' : 'get_series'), true);
      x.timeout = 180000;
      x.onload = function () {
        if (x.status !== 200) { fail('Erreur du serveur (' + x.status + ')'); return; }
        // Lecture objet par objet (sans tout transformer d'un coup) : moins de mémoire.
        var text = x.responseText, re = /\{[^{}]*\}/g, out = [], m, n = 0;
        x = null;
        (function step() {
          var stop = n + 3000;
          while (n < stop && (m = re.exec(text))) {
            n++;
            var o; try { o = JSON.parse(m[0]); } catch (e) { continue; }
            if (L.isAdult(String(o.name || ''))) continue;
            var c = compact(type, o);
            if (c) out.push(c);
          }
          Q.prepared = out.length;
          if (m) { if (searchTabOpen() && S.screen === 'home') renderSearchBox(); setTimeout(step, 0); return; }
          text = null;
          FULL[type] = out; FULL_LOADING[type] = null;
          resolve(out);
        })();
      };
      function fail(msg) { FULL_FAILED[type] = Date.now(); FULL_LOADING[type] = null; reject(new Error(msg)); }
      x.onerror = function () { fail('Serveur injoignable.'); };
      x.ontimeout = function () { fail('Le serveur met trop de temps à répondre.'); };
      x.send();
    });
    return FULL_LOADING[type];
  }

  /** Démonstration : quelques catégories du faux serveur. */
  function demoFull(type) {
    var cats = type === 'mv' ? ['1093', '50', '60'] : ['153', '1709'];
    return Promise.all(cats.map(function (c) { return type === 'mv' ? S.api.vodStreams(c) : S.api.seriesList(c); })).then(function (lists) {
      var out = [];
      lists.forEach(function (l) { l.forEach(function (it) {
        out.push([it.id, ' ' + wordsOf(it.name).join(' ') + ' ', it.name, it.icon, type === 'mv' ? it.ext : (it.year || ''), it.categoryId, it.rating]);
      }); });
      FULL[type] = out; FULL_LOADING[type] = null;
      return out;
    });
  }

  function itemFrom(type, e) {
    return type === 'mv'
      ? { id: e[0], name: e[2], icon: e[3], ext: e[4], categoryId: e[5], rating: e[6] }
      : { id: e[0], name: e[2], icon: e[3], year: e[4] || null, categoryId: e[5], rating: e[6], plot: '', genre: '' };
  }

  function runSearch(text) {
    if (!SEARCH_ENABLED) return;
    text = String(text || '').trim();
    var words = wordsOf(text), token = ++Q.token;
    Q.text = text; Q.films = []; Q.series = []; Q.prepared = 0;
    S.zone = 'search';
    if (!words.length) { Q.running = false; renderBody(); return; }
    // Garde-fou mémoire : la liste complète prend environ 300 Mo (mesuré sur la UE55NU7402).
    // Sur une télé qui n'a pas assez de mémoire libre, on ne télécharge rien.
    if (!FULL.mv || !FULL.sr) {
      var free = freeMemoryMb();
      if (free !== null && free < SEARCH_MIN_FREE_MB) {
        Q.running = false;
        Q.blocked = 'Recherche indisponible sur cette télé : pas assez de mémoire libre (' + free + ' Mo, il en faut ' + SEARCH_MIN_FREE_MB + '). Utilisez « Parcourir ».';
        renderBody();
        return;
      }
    }
    Q.blocked = '';
    Q.running = true;
    Q.step = FULL.mv ? '' : 'films';
    renderBody();
    function find(type) {
      var list = FULL[type], out = [];
      for (var i = 0; i < list.length && out.length < MAX_FOUND; i++) {
        var e = list[i], ok = true;
        for (var w = 0; w < words.length; w++) if (e[1].indexOf(words[w]) < 0) { ok = false; break; }
        if (ok) out.push(itemFrom(type, e));
      }
      return out;
    }
    // Films puis séries, l'un après l'autre (jamais deux demandes en même temps).
    loadFull('mv').then(function () {
      if (token !== Q.token) return;
      Q.films = find('mv');
      Q.step = FULL.sr ? '' : 'séries';
      renderBody();
      return loadFull('sr').then(function () {
        if (token !== Q.token) return;
        Q.series = find('sr');
      });
    }).then(function () {
      if (token !== Q.token) return;
      Q.running = false; Q.step = '';
      if (S.screen === 'home' && searchTabOpen()) renderBody();
    }, function (e) {
      if (token !== Q.token) return;
      Q.running = false; Q.step = '';
      toast(e.message || 'Recherche impossible pour le moment', 5000);
      if (S.screen === 'home' && searchTabOpen()) renderBody();
    });
  }

  // ---------- Séries ----------
  /** Catégories de séries (une fois), puis les rangées d'un onglet : « series » ou « kids_series ». */
  function ensureSeries(k) {
    if (k !== 'series' && k !== 'vkids' && k !== 'browse') return;
    if (!S.seriesCats) {
      if (S.seriesLoading.cats) return;
      S.seriesLoading.cats = true;
      S.api.seriesCategories().then(function (cats) {
        S.seriesCats = cats.filter(function (c) { return !L.isAdult(c.name); });
        S.seriesLoading.cats = false;
        if (S.screen === 'home' && S.world === 'vod') renderBody();
      }, function () { S.seriesLoading.cats = false; S.seriesCats = []; if (S.screen === 'home') renderRows(true); });
      return;
    }
    var group = k === 'series' ? 'series' : (k === 'vkids' ? 'kids_series' : null);
    if (!group || S.seriesRows[group] || S.seriesLoading[group]) return;
    S.seriesLoading[group] = true;
    var rows = [];
    L.pickVod(S.seriesCats, group).reduce(function (p, pick) {
      return p.then(function () {
        return loadSeriesCat(pick.category.id).then(function (list) {
          if (list.length) {
            rows.push({ key: pick.rule.key, title: pick.rule.title, type: 'sr', items: L.newestSeries(list, 30) });
            S.seriesRows[group] = rows.slice();
            if (S.screen === 'home' && S.world === 'vod') renderRows(true);
          }
        });
      });
    }, Promise.resolve()).then(function () {
      S.seriesRows[group] = rows.slice();
      S.seriesLoading[group] = false;
      if (S.screen === 'home' && S.world === 'vod') renderRows(true);
    });
  }

  function loadSeriesCat(catId) {
    if (S.seriesByCat[catId]) return Promise.resolve(S.seriesByCat[catId]);
    return S.api.seriesList(catId).then(function (list) {
      S.seriesByCat[catId] = L.newestSeries(list, 500);
      return S.seriesByCat[catId];
    }, function () { S.seriesByCat[catId] = []; return []; });
  }

  function seriesResumeOf(id) { for (var i = 0; i < S.seriesResume.length; i++) if (S.seriesResume[i].series.id === id) return S.seriesResume[i]; return null; }

  // Fiche série : zone 'seasons' (◀ ▶) ou 'episodes' (▲ ▼).
  var SV = { series: null, episodes: null, seasons: [], season: 0, index: 0, first: 0, zone: 'episodes', error: '' };

  function openSeries(s) {
    SV.series = s; SV.episodes = null; SV.error = ''; SV.zone = 'episodes';
    S.screen = 'series';
    $('seriesView').classList.remove('hidden');
    renderSeries();
    S.api.seriesEpisodes(s.id).then(function (eps) {
      if (SV.series !== s) return;
      SV.episodes = eps;
      SV.seasons = [];
      eps.forEach(function (e) { if (SV.seasons.indexOf(e.season) < 0) SV.seasons.push(e.season); });
      // On se place sur l'épisode en cours, sinon sur le premier.
      var r = seriesResumeOf(s.id), at = 0;
      if (r) for (var i = 0; i < eps.length; i++) if (eps[i].id === r.ep) at = i;
      SV.season = eps.length ? SV.seasons.indexOf(eps[at].season) : 0;
      SV.index = eps.length ? at - firstOfSeason(SV.seasons[SV.season]) : 0;
      SV.first = Math.max(0, SV.index - 3);
      if (S.screen === 'series') renderSeries();
    }, function () {
      SV.episodes = []; SV.error = 'Épisodes indisponibles pour le moment.';
      if (S.screen === 'series') renderSeries();
    });
  }

  function firstOfSeason(season) {
    for (var i = 0; i < SV.episodes.length; i++) if (SV.episodes[i].season === season) return i;
    return 0;
  }

  function seasonEpisodes() {
    var season = SV.seasons[SV.season];
    return (SV.episodes || []).filter(function (e) { return e.season === season; });
  }

  function renderSeries() {
    var s = SV.series, r = seriesResumeOf(s.id);
    var meta = [s.year, s.genre, s.rating ? '★ ' + s.rating : ''].filter(Boolean).join(' · ');
    var h = '<div class="side"><div class="poster">' + (s.icon ? '<img src="' + esc(s.icon) + '" onerror="this.remove()">' : esc(L.cleanTitle(s.name))) + '</div>' +
      '<h1>' + esc(L.cleanTitle(s.name)) + '</h1><div class="meta">' + esc(meta) + '</div><div class="plot">' + esc(s.plot || '') + '</div></div><div class="main">';
    if (!SV.episodes) h += '<div class="empty">Chargement des épisodes…</div>';
    else if (!SV.episodes.length) h += '<div class="empty">' + esc(SV.error || 'Aucun épisode pour cette série.') + '</div>';
    else {
      h += '<div class="seasons">';
      var sFirst = Math.max(0, Math.min(SV.season - 2, SV.seasons.length - 7));
      for (var i = sFirst; i < SV.seasons.length && i < sFirst + 7; i++) {
        h += '<div class="season' + (i === SV.season ? ' sel' : '') + (i === SV.season && SV.zone === 'seasons' ? ' f' : '') + '">Saison ' + SV.seasons[i] + '</div>';
      }
      h += '</div>';
      var list = seasonEpisodes(), vis = 9;
      if (SV.index >= list.length) SV.index = list.length - 1;
      if (SV.index < SV.first) SV.first = SV.index;
      if (SV.index >= SV.first + vis) SV.first = SV.index - vis + 1;
      for (var j = SV.first; j < Math.min(list.length, SV.first + vis); j++) {
        var e = list[j], cur = r && r.ep === e.id;
        var dur = e.duration ? e.duration.replace(/^00:/, '').replace(/^0/, '') : '';
        h += '<div class="ep' + (SV.zone === 'episodes' && j === SV.index ? ' f' : '') + '"><div class="no">E' + e.num + '</div><div class="tt">' +
          (cur ? '▶ ' : '') + esc(L.episodeTitle(e, s)) + '</div><div class="du">' + esc(dur) + '</div>' +
          (cur && r.dur ? '<div class="bar"><i style="width:' + Math.min(100, Math.round(r.pos * 100 / r.dur)) + '%"></i></div>' : '') + '</div>';
      }
    }
    $('seriesView').innerHTML = h + '</div>';
  }

  function seriesKey(k) {
    if (k === KEY.BACK || k === KEY.ESC || k === KEY.BACKSPACE) return closeSeries();
    if (!SV.episodes || !SV.episodes.length) return;
    var list = seasonEpisodes();
    if (k === KEY.LEFT || k === KEY.RIGHT) {
      var ns = SV.season + (k === KEY.RIGHT ? 1 : -1);
      if (ns >= 0 && ns < SV.seasons.length) { SV.season = ns; SV.index = 0; SV.first = 0; }
    } else if (k === KEY.UP) {
      if (SV.zone === 'episodes' && SV.index > 0) SV.index--; else SV.zone = 'seasons';
    } else if (k === KEY.DOWN) {
      if (SV.zone === 'seasons') SV.zone = 'episodes'; else if (SV.index < list.length - 1) SV.index++;
    } else if (k === KEY.CH_UP) SV.index = Math.max(0, SV.index - 9);
    else if (k === KEY.CH_DOWN) SV.index = Math.min(list.length - 1, SV.index + 9);
    else if (k === KEY.ENTER) {
      if (SV.zone === 'seasons') { SV.zone = 'episodes'; renderSeries(); return; }
      return askEpisode(SV.episodes.indexOf(list[SV.index]));
    } else return;
    renderSeries();
  }

  function closeSeries() {
    SV.series = null;
    $('seriesView').classList.add('hidden');
    S.world = 'vod';
    showHome();
  }

  /** Un épisode sous forme de « film » pour le lecteur, avec la suite de la série. */
  function episodeItem(s, all, index) {
    var e = all[index];
    return { id: e.id, name: L.cleanTitle(s.name) + ' · S' + e.season + ' E' + e.num, icon: e.image || s.icon, ext: e.ext,
      seriesId: s.id, season: e.season, episode: e.num, series: s, all: all, index: index };
  }

  function askEpisode(index) {
    var s = SV.series, all = SV.episodes, e = all[index], r = seriesResumeOf(s.id), m = episodeItem(s, all, index);
    if (!r || r.ep !== e.id || r.pos < 60000) return playMovie(m, 0);
    D.opts = [{ label: 'Reprendre à ' + fmtDur(r.pos), act: function () { playMovie(m, r.pos); } },
      { label: 'Depuis le début', act: function () { playMovie(m, 0); } }];
    D.index = 0; D.open = true;
    renderDialog(m.name);
  }

  /** Série : on retient l'épisode même tout juste commencé, pour reprendre au bon endroit. */
  function saveSeriesResume(m, pos, dur) {
    var s = m.series;
    S.seriesResume = S.seriesResume.filter(function (r) { return r.series.id !== s.id; });
    S.seriesResume.unshift({ series: { id: s.id, name: s.name, icon: s.icon, categoryId: s.categoryId, plot: (s.plot || '').substring(0, 400), genre: s.genre, year: s.year },
      ep: m.id, s: m.season, e: m.episode, pos: Math.max(0, pos), dur: dur });
    S.seriesResume = S.seriesResume.slice(0, 20);
    saveAcc('seriesResume', S.seriesResume);
  }

  /** Dernier épisode fini : la série sort de « Séries en cours ». */
  function finishSeries(id) {
    S.seriesResume = S.seriesResume.filter(function (r) { return r.series.id !== id; });
    saveAcc('seriesResume', S.seriesResume);
  }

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
    else if (k === KEY.ENTER) { D.open = false; D.onBack = null; $('dialog').classList.add('hidden'); D.opts[D.index].act(); return; }
    else if (k === KEY.BACK || k === KEY.ESC || k === KEY.BACKSPACE) {
      D.open = false; $('dialog').classList.add('hidden');
      var back = D.onBack; D.onBack = null; if (back) back();
      return;
    }
    renderDialog();
  }

  var M = { movie: null, saveTimer: null, barTimer: null, seekTarget: null, seekTimer: null };
  function playMovie(m, startMs) {
    M.movie = m;
    S.screen = 'movie';
    $('seriesView').classList.add('hidden');
    document.body.classList.add('playing');
    $('player-ui').classList.remove('hidden');
    $('banner').classList.add('hidden');
    $('spinner').classList.remove('hidden');
    player.play(m.seriesId ? S.api.episodeUrl(m.id, m.ext) : S.api.movieUrl(m.id, m.ext), {
      vod: true,
      startMs: startMs,
      onReady: function () { $('spinner').classList.add('hidden'); showMovieBar(); },
      onBuffering: function (on) { $('spinner').classList.toggle('hidden', !on); },
      onError: function () { $('spinner').classList.add('hidden'); toast(m.seriesId ? 'Cet épisode ne peut pas être lu.' : 'Ce film ne peut pas être lu.', 4000); closeMovie(false); },
      onEnd: function () { if (!playNextEpisode()) closeMovie(true); }
    });
    clearInterval(M.saveTimer);
    M.saveTimer = setInterval(saveResume, 30000);
  }

  function saveResume(finished) {
    if (!M.movie) return;
    var pos = player.position(), dur = player.duration(), id = M.movie.id;
    if (M.movie.seriesId) {
      if (finished) finishSeries(M.movie.seriesId);
      else if (pos > 0 || dur > 0) saveSeriesResume(M.movie, pos, dur);
      return;
    }
    S.resume = S.resume.filter(function (r) { return r.movie.id !== id; });
    if (!finished && dur > 0 && pos > 120000 && pos < dur * 0.95) {
      S.resume.unshift({ movie: { id: id, name: M.movie.name, icon: M.movie.icon, ext: M.movie.ext, categoryId: M.movie.categoryId }, pos: pos, dur: dur });
    }
    S.resume = S.resume.slice(0, 20);
    saveAcc('resume', S.resume);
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

  /** Fin d'un épisode : le suivant démarre (sa reprise part de zéro). */
  function playNextEpisode() {
    var m = M.movie;
    if (!m || !m.seriesId || m.index + 1 >= m.all.length) return false;
    var next = episodeItem(m.series, m.all, m.index + 1);
    saveSeriesResume(next, 0, 0);
    clearInterval(M.saveTimer);
    player.stop();
    toast('Épisode suivant : ' + next.name, 3500);
    playMovie(next, 0);
    return true;
  }

  function closeMovie(finished) {
    if (S.screen !== 'movie') return;
    var m = M.movie;
    saveResume(finished);
    clearInterval(M.saveTimer);
    player.stop();
    M.movie = null;
    $('mbar').classList.add('hidden');
    $('spinner').classList.add('hidden');
    S.world = 'vod';
    if (m && m.seriesId && SV.series && SV.series.id === m.seriesId) {
      // Retour à la fiche de la série, sur l'épisode qu'on regardait.
      document.body.classList.remove('playing');
      $('player-ui').classList.add('hidden');
      S.screen = 'series';
      var list = seasonEpisodes(), at = -1;
      for (var i = 0; i < list.length; i++) if (list[i].id === m.id) at = i;
      if (at < 0 && SV.episodes) { SV.season = SV.seasons.indexOf(m.season); list = seasonEpisodes(); for (var j = 0; j < list.length; j++) if (list[j].id === m.id) at = j; }
      if (at >= 0) SV.index = at;
      $('seriesView').classList.remove('hidden');
      renderSeries();
      return;
    }
    showHome();
  }

  // ---------- Touches ----------
  function onKey(ev) {
    var k = ev.keyCode;
    if (S.screen === 'login') { if (loginKey(k)) ev.preventDefault(); return; }
    if (document.activeElement && document.activeElement.id === 'q') { if (searchTypingKey(k)) ev.preventDefault(); return; }
    ev.preventDefault();
    if (S.screen === 'offline') return offlineKey(k);
    if (D.open) return dialogKey(k);
    if (S.screen === 'live') return liveKey(k);
    if (S.screen === 'movie') return movieKey(k);
    if (S.screen === 'series') return seriesKey(k);
    if (S.screen !== 'home') { if (k === KEY.BACK) exitApp(); return; }
    if (k === KEY.BACK || k === KEY.ESC || k === KEY.BACKSPACE) return homeBack();
    homeKey(k);
  }

  /** Retour : rangées → barre du haut → Direct → quitter (deux appuis). */
  function homeBack() {
    if (S.zone === 'rows' || S.zone === 'search') { S.zone = 'top'; S.topIndex = (S.world === 'live' ? S.tab.live : S.tab.vod) + 1; renderTop(); renderBody(); return; }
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

  /**
   * Diagnostic en lecture seule : noms des catégories du fournisseur (direct, films, séries),
   * et lesquelles DarTV utilise déjà. Aucun identifiant n'est renvoyé.
   * Résultat dans window.__catalogue quand c'est prêt.
   */
  function catalogue() {
    if (!S.api) return 'pas connecté';
    root.__catalogue = null;
    function names(list, used) { return (list || []).map(function (c) { return { id: c.id, nom: c.name, utilise: used(c) }; }); }
    var usedVod = {}, usedSeries = {};
    Promise.all([
      S.vodCats ? Promise.resolve(S.vodCats) : S.api.vodCategories(),
      S.seriesCats ? Promise.resolve(S.seriesCats) : S.api.seriesCategories()
    ]).then(function (r) {
      ['films', 'kids'].forEach(function (g) { L.pickVod(r[0], g).forEach(function (p) { usedVod[p.category.id] = p.rule.title; }); });
      ['series', 'kids_series'].forEach(function (g) { L.pickVod(r[1], g).forEach(function (p) { usedSeries[p.category.id] = p.rule.title; }); });
      root.__catalogue = {
        direct: names(S.categories, function (c) { return L.covers(c.name) ? 'rangée' : (L.usedBySections(c.name) ? 'extrait' : ''); }),
        films: names(r[0], function (c) { return usedVod[c.id] || ''; }),
        series: names(r[1], function (c) { return usedSeries[c.id] || ''; })
      };
    }, function (e) { root.__catalogue = { erreur: e.message }; });
    return 'en cours';
  }

  root.DarApp = { start: start, version: VERSION, catalogue: catalogue };
})(this);
