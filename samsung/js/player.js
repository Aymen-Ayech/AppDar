/*
 * Lecteur vidéo. Sur la télé : le lecteur Samsung « AVPlay » (rapide, lit le TS et le HLS).
 * Dans un navigateur d'ordinateur (essais) : la balise <video>.
 *
 * Rappels : play(url, {onReady, onError, onEnd, startMs}) ; stop() libère la connexion IPTV
 * (le fournisseur n'en autorise souvent qu'une à la fois).
 */
(function (root) {
  'use strict';

  var hasAvplay = !!(root.webapis && root.webapis.avplay);

  function Player(objectEl, videoEl) {
    this.obj = objectEl;
    this.video = videoEl;
    this.cb = {};
    this.token = 0;
  }

  Player.prototype.isTv = function () { return hasAvplay; };

  Player.prototype.play = function (url, cb) {
    var self = this, token = ++this.token;
    this.stop();
    this.cb = cb || {};
    if (hasAvplay) {
      var av = root.webapis.avplay;
      try {
        av.open(url);
        av.setListener({
          onbufferingstart: function () { if (token === self.token && self.cb.onBuffering) self.cb.onBuffering(true); },
          onbufferingcomplete: function () { if (token === self.token && self.cb.onBuffering) self.cb.onBuffering(false); },
          onstreamcompleted: function () { if (token === self.token && self.cb.onEnd) self.cb.onEnd(); },
          onerror: function (e) { if (token === self.token && self.cb.onError) self.cb.onError(String(e)); },
          oncurrentplaytime: function () {}
        });
        av.setDisplayRect(0, 0, 1920, 1080);
        av.setDisplayMethod('PLAYER_DISPLAY_MODE_LETTER_BOX');
        // Démarrage rapide pour le direct (1,5 s en mémoire), plus large pour les films.
        try {
          av.setBufferingParam('PLAYER_BUFFER_FOR_PLAY', 'PLAYER_BUFFER_SIZE_IN_SECOND', cb && cb.vod ? 4 : 2);
          av.setBufferingParam('PLAYER_BUFFER_FOR_RESUME', 'PLAYER_BUFFER_SIZE_IN_SECOND', cb && cb.vod ? 6 : 3);
        } catch (e) { /* réglage facultatif */ }
        av.prepareAsync(function () {
          if (token !== self.token) return;
          try {
            if (cb && cb.startMs > 0) av.seekTo(cb.startMs);
            av.play();
            if (self.cb.onReady) self.cb.onReady();
          } catch (e) { if (self.cb.onError) self.cb.onError(String(e)); }
        }, function (e) {
          if (token === self.token && self.cb.onError) self.cb.onError(String(e && e.name || e));
        });
      } catch (e) {
        if (this.cb.onError) this.cb.onError(String(e && e.name || e));
      }
    } else {
      var v = this.video;
      if (url === 'about:blank') { // mode démonstration : pas de vraie vidéo
        setTimeout(function () { if (token === self.token && self.cb.onReady) self.cb.onReady(); }, 300);
        return;
      }
      v.style.display = 'block';
      v.onplaying = function () { if (token === self.token && self.cb.onReady) { var f = self.cb.onReady; self.cb.onReady = null; f(); } };
      v.onerror = function () { if (token === self.token && self.cb.onError) self.cb.onError('video'); };
      v.onended = function () { if (token === self.token && self.cb.onEnd) self.cb.onEnd(); };
      v.src = url;
      if (cb && cb.startMs > 0) v.currentTime = cb.startMs / 1000;
      var p = v.play();
      if (p && p.catch) p.catch(function () {});
    }
  };

  Player.prototype.stop = function () {
    if (hasAvplay) {
      try { root.webapis.avplay.stop(); } catch (e) {}
      try { root.webapis.avplay.close(); } catch (e) {}
    } else if (this.video) {
      try { this.video.pause(); this.video.removeAttribute('src'); this.video.load(); } catch (e) {}
      this.video.style.display = 'none';
    }
  };

  Player.prototype.togglePause = function () {
    if (hasAvplay) {
      var av = root.webapis.avplay, st = av.getState();
      if (st === 'PLAYING') av.pause(); else if (st === 'PAUSED') av.play();
      return av.getState() === 'PAUSED';
    }
    if (this.video.paused) this.video.play(); else this.video.pause();
    return this.video.paused;
  };

  Player.prototype.isPaused = function () {
    if (hasAvplay) { try { return root.webapis.avplay.getState() === 'PAUSED'; } catch (e) { return false; } }
    return this.video.paused;
  };

  /** Position et durée en ms (films). */
  Player.prototype.position = function () {
    if (hasAvplay) { try { return root.webapis.avplay.getCurrentTime(); } catch (e) { return 0; } }
    return Math.round((this.video.currentTime || 0) * 1000);
  };

  Player.prototype.duration = function () {
    if (hasAvplay) { try { return root.webapis.avplay.getDuration(); } catch (e) { return 0; } }
    var d = this.video.duration;
    return isFinite(d) ? Math.round(d * 1000) : 0;
  };

  Player.prototype.seekBy = function (deltaMs) {
    var target = Math.max(0, this.position() + deltaMs), dur = this.duration();
    if (dur > 0) target = Math.min(target, dur - 2000);
    if (hasAvplay) {
      try { root.webapis.avplay.seekTo(target); } catch (e) {}
    } else {
      this.video.currentTime = target / 1000;
    }
    return target;
  };

  /** Quand on quitte l'appli (bouton Accueil), on coupe ; au retour l'appli relance. */
  Player.prototype.suspend = function () {
    if (hasAvplay) { try { root.webapis.avplay.suspend(); } catch (e) {} }
  };

  Player.prototype.restore = function () {
    if (hasAvplay) { try { root.webapis.avplay.restore(); } catch (e) {} }
  };

  root.DarPlayer = Player;
})(this);
