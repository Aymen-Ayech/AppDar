/*
 * Client Xtream Codes (player_api.php), comme XtreamApi.kt.
 * Les identifiants sont tapés par l'utilisateur sur la télé et gardés seulement sur la télé.
 *
 * Différence avec l'Android : on ne télécharge jamais la liste complète des chaînes
 * (plusieurs dizaines de Mo, trop lourd pour une télé de 2018). On charge les groupes
 * un par un, seulement ceux qu'on affiche.
 */
(function (root) {
  'use strict';
  var L = root.DarLogic;

  function Xtream(account) {
    this.account = account;
    this.offset = null; // décalage horaire du serveur (ms), voir DarLogic.fixEpgTime
    var s = (account.server || '').replace(/^\s+|\s+$/g, '').replace(/\/+$/, '');
    if (!/^https?:\/\//i.test(s)) s = 'http://' + s;
    this.base = s;
  }

  Xtream.prototype.apiUrl = function (action, extra) {
    var a = this.account;
    var u = this.base + '/player_api.php?username=' + encodeURIComponent(a.username) +
      '&password=' + encodeURIComponent(a.password);
    if (action) u += '&action=' + action;
    return u + (extra || '');
  };

  /** Requête JSON ; erreurs en français, compréhensibles. */
  Xtream.prototype.get = function (url, timeoutMs) {
    return new Promise(function (resolve, reject) {
      var x = new XMLHttpRequest();
      x.open('GET', url, true);
      x.timeout = timeoutMs || 30000;
      x.onload = function () {
        if (x.status === 401 || x.status === 403) return reject(new Error('Accès refusé par le serveur (' + x.status + ')'));
        if (x.status < 200 || x.status > 299) return reject(new Error('Erreur du serveur (' + x.status + ')'));
        var data;
        try { data = JSON.parse(x.responseText); } catch (e) { return reject(new Error('Réponse du serveur invalide')); }
        resolve(data);
      };
      x.onerror = function () { reject(new Error('Serveur injoignable. Vérifiez l’adresse et Internet.')); };
      x.ontimeout = function () { reject(new Error('Le serveur met trop de temps à répondre.')); };
      x.send();
    });
  };

  /** Vérifie les identifiants et retient le décalage horaire du serveur. */
  Xtream.prototype.login = function () {
    var self = this;
    return this.get(this.apiUrl(null), 20000).then(function (json) {
      var info = json && json.user_info;
      if (!info || String(info.auth) !== '1') throw new Error('Identifiants incorrects');
      var status = info.status || 'Active';
      if (String(status).toLowerCase() !== 'active') throw new Error('Compte : ' + status);
      self.offset = L.serverOffset(json.server_info);
      return {
        status: status,
        expiresAt: parseInt(info.exp_date, 10) > 0 ? parseInt(info.exp_date, 10) * 1000 : null,
        maxConnections: parseInt(info.max_connections, 10) || null,
        activeConnections: parseInt(info.active_cons, 10) || 0,
        trial: String(info.is_trial) === '1'
      };
    });
  };

  function parseCategories(arr) {
    var out = [];
    if (!arr || !arr.length) return out;
    for (var i = 0; i < arr.length; i++) {
      var o = arr[i];
      if (o && o.category_id !== undefined && o.category_id !== null && o.category_id !== '') {
        out.push({ id: String(o.category_id), name: String(o.category_name || '').trim() });
      }
    }
    return out;
  }

  function parseChannels(arr, catId) {
    var out = [];
    if (!arr || !arr.length) return out;
    for (var i = 0; i < arr.length; i++) {
      var o = arr[i];
      if (!o) continue;
      var id = parseInt(o.stream_id, 10);
      if (isNaN(id)) continue;
      var icon = String(o.stream_icon || '');
      out.push({
        id: id,
        num: parseInt(o.num, 10) || i + 1,
        name: String(o.name || '').trim(),
        icon: icon.indexOf('http') === 0 ? icon : null,
        categoryId: catId || String(o.category_id || '')
      });
    }
    return out;
  }

  Xtream.prototype.liveCategories = function () {
    return this.get(this.apiUrl('get_live_categories')).then(parseCategories);
  };

  Xtream.prototype.liveStreams = function (catId) {
    return this.get(this.apiUrl('get_live_streams', '&category_id=' + encodeURIComponent(catId)), 60000)
      .then(function (arr) { return parseChannels(arr, catId); });
  };

  /** Programme d'une chaîne : [{title, start, end, description}] avec heures corrigées. */
  Xtream.prototype.shortEpg = function (streamId, limit) {
    var off = this.offset;
    return this.get(this.apiUrl('get_short_epg', '&stream_id=' + streamId + '&limit=' + (limit || 6)), 20000)
      .then(function (json) {
        var arr = (json && json.epg_listings) || [], out = [];
        for (var i = 0; i < arr.length; i++) {
          var o = arr[i];
          var s = parseInt(o.start_timestamp, 10), e = parseInt(o.stop_timestamp, 10);
          if (isNaN(s) || isNaN(e)) continue;
          out.push({
            title: L.decodeBase64(o.title),
            start: L.fixEpgTime(s * 1000, o.start, off),
            end: L.fixEpgTime(e * 1000, o.end || o.stop, off),
            description: L.decodeBase64(o.description)
          });
        }
        return out;
      });
  };

  Xtream.prototype.vodCategories = function () {
    return this.get(this.apiUrl('get_vod_categories')).then(parseCategories);
  };

  Xtream.prototype.vodStreams = function (catId) {
    return this.get(this.apiUrl('get_vod_streams', '&category_id=' + encodeURIComponent(catId)), 60000)
      .then(function (arr) { return L.parseMovies(arr, catId); });
  };

  Xtream.prototype.vodInfo = function (id) {
    return this.get(this.apiUrl('get_vod_info', '&vod_id=' + id)).then(function (json) {
      var info = (json && json.info) || {};
      function s(k) { var v = info[k]; return (v === null || v === undefined || v === 'null') ? '' : String(v).trim(); }
      return { plot: s('plot') || s('description'), genre: s('genre'), duration: s('duration'), year: (s('releasedate').substring(0, 4) || s('year')) };
    });
  };

  // ---------- Séries ----------
  Xtream.prototype.seriesCategories = function () {
    return this.get(this.apiUrl('get_series_categories')).then(parseCategories);
  };

  Xtream.prototype.seriesList = function (catId) {
    return this.get(this.apiUrl('get_series', '&category_id=' + encodeURIComponent(catId)), 60000)
      .then(function (arr) { return L.parseSeriesList(arr, catId); });
  };

  Xtream.prototype.seriesEpisodes = function (id) {
    return this.get(this.apiUrl('get_series_info', '&series_id=' + id), 60000).then(L.parseEpisodes);
  };

  Xtream.prototype.episodeUrl = function (id, ext) {
    var a = this.account;
    return this.base + '/series/' + encodeURIComponent(a.username) + '/' + encodeURIComponent(a.password) + '/' + id + '.' + ext;
  };

  Xtream.prototype.streamUrl = function (id, ext) {
    var a = this.account;
    return this.base + '/live/' + encodeURIComponent(a.username) + '/' + encodeURIComponent(a.password) + '/' + id + '.' + ext;
  };

  Xtream.prototype.movieUrl = function (id, ext) {
    var a = this.account;
    return this.base + '/movie/' + encodeURIComponent(a.username) + '/' + encodeURIComponent(a.password) + '/' + id + '.' + ext;
  };

  root.Xtream = Xtream;
})(this);
