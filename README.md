# DarTV

Lecteur IPTV (Xtream Codes) simple et rapide pour Android TV / Google TV (ex. Xiaomi TV Box S).

- Interface façon Apple TV : onglets Accueil, Info, Sport, Films, Plus, Réglages ; grande vignette de la chaîne sélectionnée avec le programme en cours ; rangées de chaînes.
- Au premier lancement, on ne voit que **France + Tunisie/arabe** dans les groupes **Info, Sport et Films** (dans cet ordre).
- Les autres groupes ne sont **jamais supprimés**, seulement masqués : ils restent dans l'onglet **Plus** et se gèrent dans **Réglages → Gérer les groupes**.
- **Favoris** : appui long sur OK sur une chaîne (ou → pendant la lecture).
- **Guide TV** : listes déroulantes Pays / Thème / Groupe, recherche par nom, et grille des programmes (← → pour avancer dans le temps, OK pour regarder).
- **Télécommande téléphone** : quand DarTV est ouvert, ouvrez l'adresse affichée dans Réglages sur un téléphone du même Wi-Fi et entrez le code à 6 chiffres. Recherche, favoris, flèches/OK/Retour, capture de l'écran. API JSON documentée sur `/api` (utilisable par une session Claude sur un PC du même réseau).
- **Contrôle de la box** (sans mode développeur) : une fois activé dans Paramètres → Accessibilité → « DarTV – Contrôle de la box », la page du téléphone pilote **toute la box** : écran en direct (touchez l'image pour cliquer), flèches/OK/Retour/Accueil, texte dans n'importe quel champ, liste et ouverture des applis. Uniquement depuis le Wi-Fi de la maison, avec le code à 6 chiffres (blocage progressif après 5 erreurs).
- **Réglages** : option « Dernière chaîne au démarrage » et écran **Diagnostic** (version, réseau, état du compte, temps de chargement, dernières erreurs) à prendre en photo pour signaler un problème.
- **Lecture** : ↑/↓ pour changer de chaîne, OK pour le bandeau (programme en cours et suivant), Retour pour la liste.
- Les identifiants sont saisis **sur la box** et ne sont stockés que dans l'appli. Ils ne sont pas dans ce dépôt.

## Installer sur la box

1. Sur la box, installez **Downloader** depuis le Play Store.
2. Autorisez Downloader à installer des applis : *Paramètres → Applications → Sécurité et restrictions → Sources inconnues*.
3. Dans Downloader, ouvrez :
   `https://github.com/Aymen-Ayech/AppDar/releases/download/dartv-latest/DarTV.apk`
   (l'ancien lien avec `Nutrition-` redirige aussi).
4. Installez, puis ouvrez **DarTV** et entrez serveur, utilisateur et mot de passe.

## Développement

L'APK est construit automatiquement par GitHub Actions à chaque push (`.github/workflows/build-apk.yml`)
et publié dans la release `dartv-latest`.

Localement : `./gradlew assembleRelease` (Android SDK 35, JDK 17+).

## Aperçu

Captures générées à partir du vrai code de l'appli, avec des chaînes d'exemple
(`ROBOLECTRIC_REPO=… ./gradlew recordRoborazziDebug`).

| Accueil | Onglet Sport |
|---|---|
| ![Accueil](captures/1-accueil.png) | ![Sport](captures/2-sport.png) |

| Réglages | Lecture |
|---|---|
| ![Réglages](captures/5-reglages.png) | ![Lecture](captures/4-lecture.png) |

| Guide TV | Diagnostic |
|---|---|
| ![Guide](captures/7-guide.png) | ![Diagnostic](captures/6-diagnostic.png) |

<img src="captures/8-telecommande-telephone.png" width="300" alt="Télécommande téléphone">
