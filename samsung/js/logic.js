/*
 * DarTV pour Samsung (Tizen 4.0) — logique reprise de l'appli Android :
 * rangées (Sections.kt), matchs du jour (Matches.kt), heures du programme (EpgTime.kt),
 * films (Vod.kt).
 *
 * Écrit en JavaScript « ancien » (ES5) : le navigateur des télés Samsung de 2018
 * ne comprend pas les écritures récentes (\p{…}, ?., async…).
 */
(function (root) {
  'use strict';

  // ---------- Normalisation ----------
  // Marques combinantes (accents, harakat arabes, hamza, sélecteurs de variante ⚽️).
  var MARKS = /[̀-ͯؐ-ًؚ-ٰٟۖ-ۭ᪰-᫿᷀-᷿⃐-⃿︀-️︠-︯]+/g;
  var normCache = {};

  /** Majuscules, sans accents, exposants remis en lettres normales (ᴴᴰ → HD). */
  function normalize(s) {
    s = s || '';
    var hit = normCache[s];
    if (hit !== undefined) return hit;
    var n = s;
    try { n = s.normalize('NFKD'); } catch (e) { /* très vieux moteur : tant pis */ }
    n = n.replace(MARKS, '').toUpperCase();
    normCache[s] = n;
    return n;
  }

  function rx(p, f) { return new RegExp(p, f || ''); }

  // ---------- Rangées (Sections.kt) ----------
  var AREA = { FR: 'FR', AR: 'AR' };
  var THEME = { GENERAL: 'GENERAL', SPORT: 'SPORT', KIDS: 'KIDS', FILMS: 'FILMS', NEWS: 'NEWS', ENT: 'ENTERTAINMENT', DOCS: 'DOCS' };

  function Source(group, channel, exceptGroup) {
    this.groupRx = rx(group);
    this.exceptRx = exceptGroup ? rx(exceptGroup) : null;
    this.channelRx = channel ? rx(channel) : null;
    this.wholeGroup = !channel;
  }
  Source.prototype.matchesGroup = function (n) {
    return this.groupRx.test(n) && !(this.exceptRx && this.exceptRx.test(n));
  };

  function S(key, title, area, theme, sources) {
    return { key: key, title: title, area: area, theme: theme, sources: sources };
  }

  var SECTIONS = [
    S('s_fr_general', 'Général France', AREA.FR, THEME.GENERAL, [new Source('^FR\\|\\s*GENERAL')]),
    S('s_fr_sport', 'Sport France', AREA.FR, THEME.SPORT, [
      new Source('^FR\\|\\s*(SPORT|FRANCE SPORT|EURO ?SPORT)'),
      new Source('^CA\\|\\s*SPORTS? FR')]),
    S('s_fr_kids', 'Enfants France', AREA.FR, THEME.KIDS, [new Source('^FR\\|\\s*(ENFANTS|KIDS|JEUNESSE)')]),
    S('s_canal', 'Canal+', AREA.FR, THEME.GENERAL, [
      new Source('^FR\\|\\s*(GENERAL|SPORT|FRANCE SPORT|CINEMA|FRANCE VIP|FRANCE HEVC)', 'CANAL\\s*\\+|CANAL PLUS')]),
    S('s_ar_sport', 'Sport arabe', AREA.AR, THEME.SPORT, [new Source('^AR\\|.*SPORT')]),
    S('s_tn', 'Tunisie', AREA.AR, THEME.GENERAL, [new Source('^AR\\|\\s*TUNISIA', null, '\\+\\s*\\d+\\s*H')]),
    S('s_ar_kids', 'Enfants arabe', AREA.AR, THEME.KIDS, [
      new Source('^AR\\|\\s*KIDS'),
      new Source('^AR\\|\\s*STC EXCLUSIVE', 'SPACETOON'),
      new Source('^AR\\|\\s*MBC 4K', 'MBC ?3\\b')]),
    S('s_fr_films', 'Films France', AREA.FR, THEME.FILMS, [
      new Source('^FR\\|\\s*(CINEMA|24/7 BEIN CINEMA)'),
      new Source('^CA\\|\\s*CINEMA FR'),
      new Source('^FR\\|\\s*GENERAL', '\\bOCS\\b')]),
    S('s_ar_films', 'Films arabe', AREA.AR, THEME.FILMS, [
      new Source('^AR\\|\\s*(SHAHID\\.? ?CINEMA|NETFLIX MOVIES|CINE 24|ROTANA)'),
      new Source('^AR\\|\\s*MBC 4K', 'MBC ?(2|MAX|ACTION|BOLLYWOOD)\\b')]),
    S('s_ar_news', 'Info arabe', AREA.AR, THEME.NEWS, [new Source('^AR\\|\\s*NEWS')]),
    S('s_ar_ent', 'Divertissement arabe', AREA.AR, THEME.ENT, [
      new Source('^AR\\|\\s*BEIN (ENTERTAINMENT|OD)'),
      new Source('^AR\\|\\s*MBC 4K', 'MBC ?(1|4|5|DRAMA|MASR)\\b')]),
    S('s_fr_docs', 'Documentaires', AREA.FR, THEME.DOCS, [new Source('^FR\\|\\s*DOCUMENTAIRE')])
  ];

  /** Ce groupe est-il entièrement repris dans une rangée ? */
  function covers(groupName) {
    var n = normalize(groupName);
    for (var i = 0; i < SECTIONS.length; i++) {
      var src = SECTIONS[i].sources;
      for (var j = 0; j < src.length; j++) if (src[j].wholeGroup && src[j].matchesGroup(n)) return true;
    }
    return false;
  }

  /** Ce groupe sert-il à au moins une rangée (entier ou par extrait) ? */
  function usedBySections(groupName) {
    var n = normalize(groupName);
    for (var i = 0; i < SECTIONS.length; i++) {
      var src = SECTIONS[i].sources;
      for (var j = 0; j < src.length; j++) if (src[j].matchesGroup(n)) return true;
    }
    return false;
  }

  var PREFIX = /^([A-Z0-9+]{1,5}\s*){1,2}[:|]\s*/;
  var QUALITY = /\b(8K|4K|UHD|FHD|HD|SD|LQ|HQ|HEVC|H ?265|RAW|VIP|PLUS VIP|\d{2}FPS|\d{3,4}P|BACKUP|MULTI ?AUDIO|MULTI|LIVE|TV)\b/g;
  var JUNK = /[^A-Z0-9+&؀-ۿ ]/g;
  var SPACES = /\s+/g;
  var keyCache = {};

  function bare(name) { return normalize(name).replace(/⚽/g, 'O').replace(PREFIX, ''); }

  /** « VIP: CANAL+ SPORT 1 ᴴᴰ » → « CANAL+ SPORT 1 ». */
  function channelKey(name) {
    var hit = keyCache[name];
    if (hit !== undefined) return hit;
    var k = bare(name).replace(JUNK, ' ').replace(QUALITY, ' ').replace(SPACES, ' ').trim();
    keyCache[name] = k;
    return k;
  }

  var Q4K = /\b(8K|4K|UHD|2160P|3840P)\b/, QFHD = /\b(FHD|1080P)\b/, QHD = /\bHD\b|720P/,
    QSD = /\bSD\b/, QLQ = /\bLQ\b/, QHEVC = /\b(HEVC|H ?265)\b/;

  function tagScore(n) {
    if (Q4K.test(n)) return 8;
    if (QFHD.test(n)) return 6;
    if (QHD.test(n)) return 4;
    if (QSD.test(n)) return 2;
    if (QLQ.test(n)) return 0;
    return null;
  }

  function qualityScore(name, groupName) {
    var n = bare(name), g = normalize(groupName || '');
    var base = tagScore(n);
    if (base === null) base = tagScore(g);
    if (base === null) base = 3;
    return base - ((QHEVC.test(n) || QHEVC.test(g)) ? 1 : 0);
  }

  function isSeparator(name) { return name.indexOf('###') >= 0 || channelKey(name) === ''; }

  /**
   * Chaînes d'une rangée, ordre du fournisseur, une version par chaîne (la meilleure).
   * channelsByCat : { idGroupe: [chaînes] } ; hidden : { idGroupe: true }.
   */
  function buildSection(section, categories, channelsByCat, hidden) {
    var out = [], scores = [], slot = {};
    hidden = hidden || {};
    for (var s = 0; s < section.sources.length; s++) {
      var src = section.sources[s];
      for (var c = 0; c < categories.length; c++) {
        var cat = categories[c];
        if (!src.matchesGroup(normalize(cat.name))) continue;
        if (src.wholeGroup && hidden[cat.id]) continue;
        var list = channelsByCat[cat.id] || [];
        for (var i = 0; i < list.length; i++) {
          var ch = list[i];
          if (isSeparator(ch.name)) continue;
          if (src.channelRx && !src.channelRx.test(normalize(ch.name))) continue;
          var key = channelKey(ch.name), score = qualityScore(ch.name, cat.name);
          var at = slot[key];
          if (at === undefined) {
            slot[key] = out.length; out.push(ch); scores.push(score);
          } else if (score > scores[at]) {
            out[at] = ch; scores[at] = score;
          }
        }
      }
    }
    return out;
  }

  // Onglets du direct → rangées.
  var TABS = [
    { key: 'home', label: 'Accueil' },
    { key: 'fr', label: 'France', pick: function (s) { return s.area === AREA.FR; } },
    { key: 'ar', label: 'Tunisie·Arabe', pick: function (s) { return s.area === AREA.AR; } },
    { key: 'sport', label: 'Sport', pick: function (s) { return s.theme === THEME.SPORT; } },
    { key: 'films', label: 'Cinéma', pick: function (s) { return s.theme === THEME.FILMS; } },
    { key: 'kids', label: 'Enfants', pick: function (s) { return s.theme === THEME.KIDS; } },
    { key: 'more', label: 'Plus' },
    { key: 'guide', label: 'Guide' },
    { key: 'settings', label: 'Réglages' }
  ];

  // ---------- Classement des groupes (GroupRules.kt, version courte) ----------
  var ADULT = /XXX|ADULT|\+18|18\+|PORN/;
  function isAdult(name) { return ADULT.test(normalize(name)); }

  // ---------- Heures du programme (EpgTime.kt) ----------
  /** « 2026-11-29 17:30:00 » lu comme s'il était en UTC (ms), ou null. */
  function textAsUtc(text) {
    var m = /^\s*(\d{4})-(\d{2})-(\d{2})[ T](\d{2}):(\d{2})(?::(\d{2}))?/.exec(text || '');
    if (!m) return null;
    return Date.UTC(+m[1], +m[2] - 1, +m[3], +m[4], +m[5], +(m[6] || 0));
  }

  /**
   * Décalage du fuseau du serveur (ms), lu dans server_info : heure texte « time_now »
   * moins horodatage « timestamp_now », arrondi au quart d'heure. Pas besoin des fuseaux
   * du navigateur (incomplets sur les vieilles télés).
   */
  function serverOffset(serverInfo) {
    if (!serverInfo) return null;
    var local = textAsUtc(serverInfo.time_now), ts = parseInt(serverInfo.timestamp_now, 10);
    if (local === null || !ts) return null;
    var q = 15 * 60000;
    return Math.round((local - ts * 1000) / q) * q;
  }

  /**
   * Le serveur écrit l'heure locale dans l'horodatage comme si c'était l'UTC :
   * quand l'écart entre horodatage et heure texte vaut exactement le décalage, on prend le texte.
   */
  function fixEpgTime(timestampMs, text, offsetMs) {
    if (offsetMs === null || offsetMs === undefined || !text) return timestampMs;
    var asUtc = textAsUtc(text);
    if (asUtc === null) return timestampMs;
    var local = asUtc - offsetMs;
    return (offsetMs !== 0 && timestampMs - local === offsetMs) ? local : timestampMs;
  }

  // ---------- Matchs du jour (Matches.kt) ----------
  var EXCLUDED = new RegExp(
    '\\b(BASKET\\w*|NBA|EUROLEAGUE|EUROCUP|BETCLIC|HAND\\w*|STARLIGUE|RUGBY|TOP 14|TENNIS|NFL|VOLLEY\\w*|HOCKEY|NHL|FORMULE ?1|F1|MOTO ?GP|GOLF|BOXE|UFC|MMA|' +
    'CYCLISME|SNOOKER|DARTS|FLECHETTES|WWE|CATCH|NATATION|ATHLETISME|SKI|BIATHLON|CRICKET|BASEBALL|MLB|PADEL|E-?SPORT|' +
    'MAGAZINE|RESUME|RESUMES|REPLAY|HIGHLIGHTS|REDIFFUSION|DIFFERE|AVANT-MATCH|AVANT MATCH|APRES-MATCH|APRES MATCH|DEBRIEF|' +
    'PLATEAU|TALK|JOURNAL|BEST OF|DOCUMENTAIRE)\\b|إعادة|ملخص|كرة السلة|كرة اليد|التنس');
  var SEP = /\s+(?:\/|-|–|—|VS\.?|V|X|×|CONTRE|ضد)\s+/i;
  var STRONG = /\s+(?:VS\.?|V|X|×|CONTRE|ضد)\s+/i;
  var DASH = /\s+[-–—]\s+/;
  var SEASON = /\s*\b\d{4}\s*\/\s*\d{2,4}\b/;
  var NOISE = /^\s*(?:\(?(?:EN )?DIRECT\b\)?|LIVE\b|EXCLU\w*)\s*[:\-–]?\s*|\s*[\(\[][^)\]]*[\)\]]\s*$|\s*[-–]\s*(?:EN )?DIRECT\s*$|\s*\bLIVE\s*$/i;
  var LETTER = /[A-Za-zÀ-ɏ؀-ۿ]/;
  var parseCache = {};

  function looksLikeTeam(s) {
    return s.length >= 2 && s.length <= 32 && LETTER.test(s) && s.split(' ').length <= 5 && !/^\d/.test(s);
  }

  /** Équipes et compétition lues dans un titre, ou null si ce n'est pas un match. */
  function parseMatch(title, description) {
    description = (description || '').substring(0, 200);
    var ck = title + '\u0000' + description;
    if (parseCache.hasOwnProperty(ck)) return parseCache[ck];
    var r = doParse(title, description);
    parseCache[ck] = r;
    return r;
  }

  function doParse(title, description) {
    if (EXCLUDED.test(normalize(title)) || EXCLUDED.test(normalize(description))) return null;
    var t = (title || '').trim();
    for (var i = 0; i < 3; i++) t = t.replace(NOISE, '').trim();
    var competition = null;
    var colon = t.indexOf(':');
    if (colon >= 1 && colon < t.length - 1) {
      competition = t.substring(0, colon).trim();
      t = t.substring(colon + 1).trim();
    }
    var home, away, vs = STRONG.exec(t);
    if (vs) {
      home = t.substring(0, vs.index).trim();
      var rest = t.substring(vs.index + vs[0].length).split(DASH);
      away = rest[0].trim();
      if (competition === null && rest.length > 1) competition = rest[1].replace(SEASON, '').trim();
    } else {
      var parts = t.split(SEP);
      if (parts.length < 2 || parts.length > 3) return null;
      home = parts[0].trim();
      away = parts[1].trim();
      if (parts.length === 3 && competition === null) competition = parts[2].trim();
    }
    if (!looksLikeTeam(home) || !looksLikeTeam(away)) return null;
    if (competition !== null && (!competition || competition.length > 40)) competition = null;
    return { home: home, away: away, competition: competition };
  }

  function teamKey(t) {
    var strip = /[^A-Z0-9À-ɏ؀-ۿ]/g;
    return normalize(t.home).replace(strip, '') + '|' + normalize(t.away).replace(strip, '');
  }

  var H45 = 45 * 60000;

  /**
   * programmes : [{ channel, entries: [{title, start, end, description}] }].
   * Matchs pas finis qui commencent avant dayEnd ; une rediffusion n'est gardée qu'une fois.
   */
  function collectMatches(programmes, now, dayEnd) {
    var byKey = {}, order = [];
    for (var p = 0; p < programmes.length; p++) {
      var ch = programmes[p].channel, list = programmes[p].entries || [];
      for (var i = 0; i < list.length; i++) {
        var e = list[i];
        if (e.end <= now || e.start >= dayEnd || e.end - e.start > 5 * 3600000) continue;
        var teams = parseMatch(e.title, e.description);
        if (!teams) continue;
        var key = teamKey(teams), acc = byKey[key];
        if (!acc) {
          acc = byKey[key] = { teams: teams, start: e.start, end: e.end, channels: [ch], starts: {} };
          acc.starts[ch.id] = e.start;
          order.push(key);
        } else if (e.start < acc.start - H45) {
          // Diffusion plus tôt : elle devient la référence.
          acc.start = e.start; acc.end = e.end;
          acc.channels = acc.channels.filter(function (c) { return (acc.starts[c.id] || 0) - e.start < H45; });
          if (!containsId(acc.channels, ch.id)) acc.channels.push(ch);
          acc.starts[ch.id] = e.start;
        } else if (e.start <= acc.start + H45) {
          if (!containsId(acc.channels, ch.id)) { acc.channels.push(ch); acc.starts[ch.id] = e.start; }
          if (acc.teams.competition === null && teams.competition !== null) acc.teams = teams;
        }
      }
    }
    var out = order.map(function (k) {
      var a = byKey[k];
      return { home: a.teams.home, away: a.teams.away, competition: a.teams.competition, start: a.start, end: a.end, channels: a.channels };
    });
    out.sort(function (a, b) {
      var la = isLive(a, now) ? 0 : 1, lb = isLive(b, now) ? 0 : 1;
      return la !== lb ? la - lb : a.start - b.start;
    });
    return out;
  }

  function containsId(list, id) {
    for (var i = 0; i < list.length; i++) if (list[i].id === id) return true;
    return false;
  }

  function isLive(m, now) { return now >= m.start && now < m.end; }

  // ---------- Films (Vod.kt) ----------
  function Rule(key, title, pattern, group) { return { key: key, title: title, rx: rx(pattern), group: group || 'films' }; }

  var VOD_RULES = [
    Rule('v_new', 'Nouveautés', '^FR - (LE )?D[ER]+NIER AJOUT'),
    Rule('v_box', 'Box-office', '^FR - BOX OFFICE'),
    Rule('v_excl', 'Exclusivités', '^FR - EXCLUSIVIT'),
    Rule('v_tn', 'Films tunisiens', 'افلام تونسي'),
    Rule('v_ar', 'Films arabes récents', 'افلام عربية حديث'),
    Rule('v_eg', 'Films égyptiens', 'افلام مصري'),
    Rule('v_netflix', 'Netflix', '^FR - NETFLIX FILMS'),
    Rule('v_comedy', 'Comédies', '^FR - COMEDIE'),
    Rule('v_action', 'Action', '^FR - ACTION'),
    Rule('k_fr', 'Films pour enfants', '^FR - ENFANTS', 'kids'),
    Rule('k_anim', 'Animation', '^FR - ANIMEE', 'kids'),
    Rule('k_ar_dub', 'Dessins animés en arabe', 'افلام اطفال مدبلج', 'kids'),
    Rule('k_netflix', 'Netflix Kids', '^NETFLIX KIDS', 'kids'),
    Rule('k_disney', 'Disney+', '^DISNEY\\+ KIDS MOVIES', 'kids'),
    Rule('k_ar_sub', 'Enfants (arabe sous-titré)', 'افلام اطفال مترجم', 'kids'),
    Rule('s_fr_new', 'Nouveaux épisodes', '^FRANCE DERNIER AJOUT', 'series'),
    Rule('s_fr', 'Séries françaises', '^FRANCE SERIES', 'series'),
    Rule('s_tn', 'Séries tunisiennes', 'مسلسلات تونسي', 'series'),
    Rule('s_ar_now', 'En ce moment (arabe)', 'يعرض الان عربي', 'series'),
    Rule('s_ramadan', 'Ramadan : Tunisie, Algérie, Libye', 'رمضانك تونسي', 'series'),
    Rule('s_tr_dub', 'Séries turques (doublées)', 'مسلسلات تركية مدبلج', 'series'),
    Rule('s_tr_now', 'Turques en ce moment (sous-titrées)', 'يعرض الان تركي مترجم', 'series'),
    Rule('s_eg', 'Séries égyptiennes', 'مسلسلات مصري', 'series'),
    Rule('s_netflix', 'Netflix', '^FRANCE NETFLIX', 'series'),
    Rule('s_doc', 'Documentaires', '^FRANCE DOCUMENTAIRE', 'series'),
    Rule('ks_fr', 'Séries pour enfants', '^FRANCE ENFANTS', 'kids_series'),
    Rule('ks_ar', 'Dessins animés en arabe (séries)', 'مسلسلات اطفال مدبلج', 'kids_series'),
    Rule('ks_tn', 'Séries enfants tunisiennes', 'مسلسلات اطفال تونسي', 'kids_series')
  ];

  var HEAVY = /4K|3840|DOLBY|HDR|UHD/;

  /** [{rule, category}] pour les règles d'un groupe qui trouvent une catégorie (sans 4K/Dolby). */
  function pickVod(categories, group) {
    group = group || 'films';
    var out = [];
    for (var r = 0; r < VOD_RULES.length; r++) {
      var rule = VOD_RULES[r];
      if (rule.group !== group) continue;
      for (var c = 0; c < categories.length; c++) {
        var n = normalize(categories[c].name);
        if (rule.rx.test(n) && !HEAVY.test(n)) { out.push({ rule: rule, category: categories[c] }); break; }
      }
    }
    return out;
  }

  /** Catégories à parcourir : françaises, puis arabes, puis le reste ; sans adultes. */
  function browseOrder(categories) {
    function rank(c) {
      var n = normalize(c.name);
      if (n.indexOf('FR') === 0) return 0;
      if (/افلام|مسلسلات|مسرحي|يعرض|رمضان/.test(n)) return 1;
      return 2;
    }
    return categories
      .filter(function (c) { return !isAdult(c.name); })
      .map(function (c, i) { return { c: c, r: rank(c), i: i }; })
      .sort(function (a, b) { return a.r - b.r || a.i - b.i; })
      .map(function (x) { return x.c; });
  }

  var VPREFIX = /^\s*[A-Z0-9]{1,4}(?:-[A-Z0-9]{1,4}){0,2}\s*[-:|]\s+/;
  var VYEAR = /\((\d{4})\)/;
  var VTRAIL = /\s*\((?:\d{4}|[A-Z]{2})\)/g;

  function cleanTitle(name) {
    var t = (name || '').replace(VPREFIX, '').replace(VTRAIL, '').trim();
    return t || (name || '').trim();
  }

  function movieYear(name) { var m = VYEAR.exec(name || ''); return m ? m[1] : null; }

  function parseMovies(arr, categoryId) {
    var out = [];
    if (!arr || !arr.length) return out;
    for (var i = 0; i < arr.length; i++) {
      var o = arr[i];
      if (!o) continue;
      var id = parseInt(o.stream_id, 10);
      if (isNaN(id)) continue;
      var icon = String(o.stream_icon || '');
      var rating = parseFloat(o.rating);
      out.push({
        id: id,
        name: String(o.name || '').trim(),
        icon: icon.indexOf('http') === 0 ? icon : null,
        rating: rating > 0 ? rating : null,
        ext: String(o.container_extension || '') || 'mp4',
        added: parseInt(o.added, 10) || 0,
        categoryId: categoryId
      });
    }
    return out;
  }

  function newest(movies, limit) {
    return movies.slice().sort(function (a, b) { return b.added - a.added; }).slice(0, limit);
  }

  // ---------- Séries (Series.kt) ----------
  function str(v) { return (v === null || v === undefined || v === 'null') ? '' : String(v).trim(); }

  /** Liste de séries d'une catégorie (résumé, genre et année sont déjà dans la liste). */
  function parseSeriesList(arr, categoryId) {
    var out = [];
    if (!arr || !arr.length) return out;
    for (var i = 0; i < arr.length; i++) {
      var o = arr[i];
      if (!o) continue;
      var id = parseInt(o.series_id, 10);
      if (isNaN(id)) continue;
      var cover = str(o.cover), rating = parseFloat(str(o.rating));
      var y = (str(o.releaseDate) || str(o.release_date)).substring(0, 4);
      out.push({
        id: id,
        name: str(o.name),
        icon: cover.indexOf('http') === 0 ? cover : null,
        rating: rating > 0 ? rating : null,
        modified: parseInt(str(o.last_modified), 10) || 0,
        categoryId: categoryId,
        plot: str(o.plot),
        genre: str(o.genre),
        year: /^\d{4}$/.test(y) ? y : movieYear(str(o.name))
      });
    }
    return out;
  }

  /** Séries mises à jour récemment d'abord (nouveaux épisodes). */
  function newestSeries(list, limit) {
    return list.slice().sort(function (a, b) { return b.modified - a.modified; }).slice(0, limit);
  }

  /** Épisodes de toutes les saisons, dans l'ordre (saison puis numéro). */
  function parseEpisodes(json) {
    var out = [], eps = json && json.episodes;
    function add(seasonKey, arr) {
      for (var i = 0; i < arr.length; i++) {
        var o = arr[i];
        if (!o) continue;
        var id = parseInt(o.id, 10);
        if (isNaN(id)) continue;
        var info = o.info || {}, img = str(info.movie_image);
        out.push({
          id: id,
          season: parseInt(o.season, 10) || seasonKey,
          num: parseInt(o.episode_num, 10) || (i + 1),
          title: str(o.title),
          ext: str(o.container_extension) || 'mp4',
          duration: str(info.duration),
          plot: str(info.plot),
          image: img.indexOf('http') === 0 ? img : null
        });
      }
    }
    if (eps && typeof eps === 'object') {
      if (eps.length !== undefined) {
        for (var s = 0; s < eps.length; s++) if (eps[s] && eps[s].length !== undefined) add(s + 1, eps[s]);
      } else {
        for (var k in eps) if (eps.hasOwnProperty(k) && eps[k] && eps[k].length !== undefined) add(parseInt(k, 10) || 0, eps[k]);
      }
    }
    out.sort(function (a, b) { return a.season - b.season || a.num - b.num; });
    return out;
  }

  /** « Ma Série - S01E03 - Le retour » → « Le retour » ; sinon le titre tel quel. */
  function episodeTitle(e, series) {
    var t = e.title, m = /S\d{1,2}\s*E\d{1,3}\s*[-:]?\s*/i.exec(t);
    if (m) t = t.substring(m.index + m[0].length);
    if (series && series.name && t.indexOf(series.name) === 0) t = t.substring(series.name.length);
    t = t.replace(/^[\s\-:·]+|[\s\-:·]+$/g, '');
    return t || ('Épisode ' + e.num);
  }

  // ---------- Petites aides ----------
  function decodeBase64(s) {
    if (!s) return '';
    try {
      return decodeURIComponent(escape(atob(s))).trim();
    } catch (e) {
      return s;
    }
  }

  function pad2(n) { return (n < 10 ? '0' : '') + n; }
  function hhmm(ms) { var d = new Date(ms); return pad2(d.getHours()) + ':' + pad2(d.getMinutes()); }

  var api = {
    normalize: normalize,
    SECTIONS: SECTIONS, TABS: TABS, AREA: AREA, THEME: THEME,
    covers: covers, usedBySections: usedBySections,
    channelKey: channelKey, qualityScore: qualityScore, isSeparator: isSeparator, buildSection: buildSection,
    isAdult: isAdult,
    textAsUtc: textAsUtc, serverOffset: serverOffset, fixEpgTime: fixEpgTime,
    parseMatch: parseMatch, collectMatches: collectMatches, isLive: isLive,
    VOD_RULES: VOD_RULES, pickVod: pickVod, browseOrder: browseOrder,
    cleanTitle: cleanTitle, movieYear: movieYear, parseMovies: parseMovies, newest: newest,
    parseSeriesList: parseSeriesList, newestSeries: newestSeries, parseEpisodes: parseEpisodes, episodeTitle: episodeTitle,
    decodeBase64: decodeBase64, hhmm: hhmm, pad2: pad2
  };
  root.DarLogic = api;
})(this);
