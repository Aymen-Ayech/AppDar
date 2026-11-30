/*
 * Démarrage de DarTV.
 * L'appli (écrans ui.html, styles, code) est chargée depuis Internet (GitHub Pages) :
 * les mises à jour arrivent toutes seules au prochain lancement, sans réinstaller,
 * et la connexion enregistrée sur la télé est gardée.
 * Sans Internet, ou si la page ne répond pas, on prend la copie installée sur la télé.
 */
(function () {
  'use strict';
  var REMOTE = 'https://aymen-ayech.github.io/AppDar/samsung/';
  var FILES = ['css/app.css', 'js/logic.js', 'js/xtream.js', 'js/player.js', 'js/demo.js', 'js/app.js'];
  // Essai sur l'ordinateur (index.html?demo ou ?local) : toujours les fichiers du dossier.
  if (!window.webapis || /local|demo/.test(location.search)) REMOTE = '';

  function get(url, timeout, ok, fail) {
    var x = new XMLHttpRequest(), done = false;
    function end(f, v) { if (!done) { done = true; f(v); } }
    x.open('GET', url, true);
    x.timeout = timeout;
    x.onload = function () {
      // Fichier de la télé : statut 0 ; Internet : 200.
      if ((x.status === 200 || x.status === 0) && x.responseText) end(ok, x.responseText); else end(fail);
    };
    x.onerror = function () { end(fail); };
    x.ontimeout = function () { end(fail); };
    x.send();
  }

  function clearRemote() {
    var old = document.querySelectorAll('[data-remote]');
    for (var i = 0; i < old.length; i++) old[i].parentNode.removeChild(old[i]);
  }

  function loadAll(base, suffix, done, fail) {
    var i = 0;
    (function next() {
      if (i >= FILES.length) return done();
      var f = FILES[i++], url = base + f + suffix, el;
      if (/\.css$/.test(f)) {
        el = document.createElement('link'); el.rel = 'stylesheet'; el.href = url;
        document.head.appendChild(el);
      } else {
        el = document.createElement('script'); el.src = url;
        document.body.appendChild(el);
      }
      if (base) el.setAttribute('data-remote', '1');
      el.onload = next;
      el.onerror = fail;
    })();
  }

  function show(msg) { var m = document.getElementById('loading-msg') || document.getElementById('loading'); if (m) m.textContent = msg; }

  /** Écrans + fichiers depuis base ('' = copie de la télé). */
  function boot(base, suffix, fail) {
    get(base + 'ui.html' + suffix, base ? 5000 : 3000, function (html) {
      document.getElementById('app').innerHTML = html;
      loadAll(base, suffix, function () { window.DarApp.start(); }, fail);
    }, fail);
  }

  function local() {
    clearRemote();
    boot('', '', function () { show('Fichiers de l’appli manquants.'); });
  }

  if (!REMOTE) return local();

  // Numéro de la version en ligne (court délai : sans réponse, copie de la télé).
  get(REMOTE + 'version.json?t=' + Date.now(), 4000, function (txt) {
    var v;
    try { v = JSON.parse(txt).version; } catch (e) { return local(); }
    if (!v) return local();
    boot(REMOTE, '?v=' + encodeURIComponent(v), local);
  }, local);
})();
