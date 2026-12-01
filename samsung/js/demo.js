/*
 * Faux serveur pour essayer DarTV dans un navigateur d'ordinateur (index.html?demo).
 * Aucune donnée réelle, aucun identifiant. Jamais utilisé sur la télé.
 */
(function (root) {
  'use strict';

  var CATS = [
    ['1', 'FR| GÉNÉRAL HD/4K'], ['2', 'FR| FRANCE SPORT ⱽᴵᴾ ᴿᴬᵂ'], ['3', 'FR| ENFANTS'], ['4', 'AR| BEIN SPORTS ⁸ᴷ & ᴴᴰ ⚽'],
    ['5', 'AR| TUNISIA 4K ▶ تونس'], ['6', 'AR| KIDS 4K ▶ أطفال'], ['7', 'FR| CINEMA'], ['8', 'AR| NEWS 4K ▶'],
    ['9', 'UK| SPORTS'], ['10', 'IT| GENERALE'], ['11', 'AR| TUNISIA +6H USA ⎋']
  ];
  var CH = {
    '1': ['FR: TF1 FHD', 'FR: France 2 HD', 'FR: France 3 HD', 'FR: CANAL+ HD', 'FR: M6 HD', 'FR: Arte HD', 'FR: France 5 HD', 'FR: TMC HD', 'FR: W9 HD', 'FR: BFM TV'],
    '2': ['VIP: beIN SPORTS 1 ᴴᴰ', 'VIP: beIN SPORTS 2 ᴴᴰ', 'VIP: CANAL+ SPORT ᴴᴰ', 'VIP: CANAL+ FOOT ᴴᴰ', 'VIP: RMC SPORT 1 ᴴᴰ', 'VIP: EUROSPORT 1 ᴴᴰ', 'VIP: L\'EQUIPE'],
    '3': ['FR: Gulli', 'FR: Tiji', 'FR: Canal J', 'FR: Disney Junior'],
    '4': ['AR: beIN SPORTS 1 ⁴ᴷ', 'AR: beIN SPORTS 2 HD', 'AR: beIN SPORTS 3 HD', 'AR: beIN SPORTS 4 HD', 'AR: beIN SPORTS 5 HD', 'AR: AL KASS 1', 'AR: SSC 1 HD', 'AR: AD SPORTS 1'],
    '5': ['TN: WATANIYA 1', 'TN: HANNIBAL TV', 'TN: ATTESSIA', 'TN: NESSMA', 'TN: EL HIWAR ETTOUNSI', 'TN: CARTHAGE+'],
    '6': ['AR: SPACETOON', 'AR: TOYOR AL JANNAH', 'AR: MBC 3'],
    '7': ['FR: CINE+ PREMIER', 'FR: CINE+ FRISSON', 'FR: TCM CINEMA', 'FR: PARAMOUNT CHANNEL'],
    '8': ['AR: AL JAZEERA', 'AR: AL ARABIYA', 'AR: SKY NEWS ARABIA'],
    '9': ['UK: SKY SPORTS MAIN EVENT', 'UK: TNT SPORTS 1'],
    '10': ['IT: RAI 1', 'IT: CANALE 5'],
    '11': ['TN: NESSMA +6H']
  };
  var MATCHES = {
    'VIP: beIN SPORTS 1 ᴴᴰ': ['Ligue 1 : PSG - Marseille', 21, 0, 110],
    'VIP: CANAL+ FOOT ᴴᴰ': ['Real Madrid vs Barcelone', 21, 0, 115],
    'AR: beIN SPORTS 3 HD': ['Al Ahly vs Zamalek - Egyptian League 2026/2027 - Week 12', 22, 0, 115],
    'AR: beIN SPORTS 2 HD': ['Espérance - Club Africain', -1, 0, 120],
    'VIP: RMC SPORT 1 ᴴᴰ': ['NBA : Lakers - Celtics', 23, 0, 150]
  };
  var SHOWS = ['Journal', 'Série', 'Magazine', 'Documentaire', 'Divertissement', 'Film', 'Météo', 'Talk-show'];

  var byId = {}, nextId = 100;
  Object.keys(CH).forEach(function (cat) {
    CH[cat] = CH[cat].map(function (name, i) {
      var c = { stream_id: nextId++, num: i + 1, name: name, stream_icon: '', category_id: cat };
      byId[c.stream_id] = c;
      return c;
    });
  });

  function later(v) { return new Promise(function (r) { setTimeout(function () { r(v); }, 60); }); }
  function b64(s) { return btoa(unescape(encodeURIComponent(s))); }

  function epgFor(id) {
    var c = byId[id], now = new Date(), out = [];
    var m = c && MATCHES[c.name];
    var base = new Date(now); base.setMinutes(0, 0, 0);
    var t = base.getTime() - 3600000;
    if (m) {
      var st = new Date(now);
      if (m[1] < 0) st = new Date(now.getTime() - 50 * 60000); else st.setHours(m[1], m[2], 0, 0);
      out.push({ title: 'Avant-match', s: st.getTime() - 3600000, e: st.getTime() });
      out.push({ title: m[0], s: st.getTime(), e: st.getTime() + m[3] * 60000 });
      out.push({ title: 'Le débrief', s: st.getTime() + m[3] * 60000, e: st.getTime() + (m[3] + 45) * 60000 });
    } else {
      for (var i = 0; i < 6; i++) {
        var len = (40 + ((id * 7 + i * 13) % 5) * 20) * 60000;
        out.push({ title: SHOWS[(id + i) % SHOWS.length] + ' ' + (i + 1), s: t, e: t + len });
        t += len;
      }
    }
    return out.map(function (x) {
      return { title: b64(x.title), description: b64('Programme de démonstration.'), start_timestamp: String(x.s / 1000), stop_timestamp: String(x.e / 1000), start: '', end: '' };
    });
  }

  var VCATS = [['1093', 'FR - LE DRENIER AJOUTEE'], ['1895', 'FR - LE DRENIER AJOUTEE ᴰᴼᴸᴮʸ ᴬᵁᴰᴵᴼ'], ['50', 'FR - BOX OFFICE'], ['1254', 'أفلام تونسيه'],
    ['669', 'أفلام عربية حديثه'], ['60', 'FR - COMEDIE'], ['400', 'FR - ENFANTS'], ['70', 'FR - ANIMEE'], ['80', 'EN - DRAMA']];
  var TITLES = ['Le Dernier Voyage', 'Nuit Blanche', 'La Grande Évasion', 'Sous le Soleil de Tunis', 'Mission Alpha', 'Les Rois du Désert', 'Code Rouge',
    'L’Île Perdue', 'Retour à Carthage', 'Le Secret du Phare', 'Vitesse Max', 'Petit Prince des Sables'];

  function movies(cat) {
    return TITLES.map(function (t, i) {
      return { stream_id: String(Number(cat) * 100 + i), name: 'FR - ' + t + ' (' + (2026 - (i % 4)) + ')', stream_icon: '', rating: String(5 + (i % 5)), container_extension: 'mp4', added: String(1790000000 + i * 1000) };
    });
  }

  var Demo = {
    offset: 0,
    login: function () { return later({ status: 'Active' }); },
    liveCategories: function () { return later(CATS.map(function (c) { return { id: c[0], name: c[1] }; })); },
    liveStreams: function (cat) {
      return later((CH[cat] || []).map(function (o) { return { id: o.stream_id, num: o.num, name: o.name, icon: null, categoryId: cat }; }));
    },
    shortEpg: function (id) {
      var L = root.DarLogic;
      return later(epgFor(id).map(function (o) {
        return { title: L.decodeBase64(o.title), start: o.start_timestamp * 1000, end: o.stop_timestamp * 1000, description: L.decodeBase64(o.description) };
      }));
    },
    vodCategories: function () { return later(VCATS.map(function (c) { return { id: c[0], name: c[1] }; })); },
    vodStreams: function (cat) { return later(root.DarLogic.parseMovies(movies(cat), cat)); },
    vodInfo: function () { return later({ plot: 'Un film de démonstration pour essayer DarTV sur l’ordinateur.', genre: 'Aventure', duration: '01:52:00', year: '2026' }); },
    seriesCategories: function () {
      return later([['153', 'FRANCE SÉRIES'], ['1709', 'مسلسلات تونسية'], ['214', 'FRANCE ENFANTS'], ['90', 'EN - SERIES']].map(function (c) { return { id: c[0], name: c[1] }; }));
    },
    seriesList: function (cat) {
      var names = ['Le Bureau', 'Nouba', 'Choufli Hal', 'La Casa', 'Les Mystères', 'Ouled Moufida', 'Dar Lakhwet', 'Le Phare'];
      return later(root.DarLogic.parseSeriesList(names.map(function (n, i) {
        return { series_id: Number(cat) * 100 + i, name: 'FR - ' + n + ' (' + (2020 + i % 5) + ')', cover: '', plot: 'Une série de démonstration.', genre: 'Drame', last_modified: String(1790000000 + i * 1000), rating: '7' };
      }), cat));
    },
    seriesEpisodes: function () {
      var eps = {};
      for (var s = 1; s <= 3; s++) {
        eps[s] = [];
        for (var e = 1; e <= 8; e++) eps[s].push({ id: String(s * 100 + e), episode_num: e, season: s, title: 'X - S0' + s + 'E0' + e + ' - Épisode ' + e, container_extension: 'mp4', info: { duration: '00:42:00', plot: 'Résumé de démonstration.' } });
      }
      return later(root.DarLogic.parseEpisodes({ episodes: eps }));
    },
    episodeUrl: function () { return 'about:blank'; },
    streamUrl: function () { return 'about:blank'; },
    movieUrl: function () { return 'about:blank'; }
  };

  root.DemoXtream = { create: function () { return Demo; } };
})(this);
