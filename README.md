# MyTubeDesk

Appli Android (téléphone et Fire TV / Android TV) pour classer tes abonnements YouTube dans tes propres catégories, puis afficher uniquement les vidéos récentes des chaînes d'une catégorie. Les vidéos s'ouvrent dans l'appli YouTube officielle.

**Télécharger la dernière version :** https://github.com/pnicolas57/mytubedesk/releases/latest/download/mytubedesk.apk (code Downloader sur Fire TV : **4968383**)

Chaque push sur `main` compile un nouvel APK avec GitHub Actions et le publie dans les Releases. Le lien ci-dessus pointe toujours vers le plus récent.

## 1. Identifiants Google (une seule fois, ~10 min)

L'appli se connecte avec le « flux appareil » de Google : elle affiche un code que tu saisis sur google.com/device depuis ton téléphone ou ton PC. Ça marche aussi sur Fire TV, qui n'a pas les services Google. Tu ne donnes jamais ton mot de passe à l'appli.

1. Va sur https://console.cloud.google.com avec le compte Google de ta chaîne YouTube.
2. Sélecteur de projet > **Nouveau projet** > `MyTubeDesk` > **Créer**, puis sélectionne-le.
3. Menu ☰ > **API et services** > **Bibliothèque** > **YouTube Data API v3** > **Activer**. Fais de même pour **Google Drive API** (sert à synchroniser tes catégories entre tes appareils).
4. Menu ☰ > **Google Auth Platform** (ou « Écran de consentement OAuth ») > **Commencer** :
   nom `MyTubeDesk`, ton e-mail d'assistance, audience **Externe**, ton e-mail de contact, accepte > **Créer**.
5. **Audience** > **Utilisateurs test** > **Ajouter des utilisateurs** > ton adresse Gmail > **Enregistrer**.
6. **Clients** > **Créer un client** > type **TV et périphériques à saisie limitée** > nom `MyTubeDesk` > **Créer**.
   Note l'**ID client** et le **code secret du client**.

## 2. Mettre les identifiants dans l'APK (recommandé pour la Fire TV)

Pour ne rien taper à la télécommande, donne-les à GitHub, qui les intègre à l'APK :

1. Sur GitHub : **Settings** du dépôt > **Secrets and variables** > **Actions** > **New repository secret**.
2. Crée `GOOGLE_CLIENT_ID` (l'ID client) puis `GOOGLE_CLIENT_SECRET` (le code secret).
3. Onglet **Actions** > **APK Android** > **Run workflow** : une nouvelle version sort en 3 minutes environ.

Sinon, tu peux aussi les saisir dans l'écran **Réglages** de l'appli.

## 3. Installer

**Téléphone Android** : ouvre le lien de téléchargement ci-dessus, puis ouvre le fichier. Android demande d'autoriser l'installation depuis ton navigateur, accepte.

**Fire TV** (à faire une fois par Fire TV) :
1. Active les options pour développeurs : **Paramètres** > **Ma Fire TV** > **À propos** > clique 7 fois sur le nom de l'appareil.
2. Installe l'appli **Downloader** (AFTVnews) depuis l'Amazon Appstore.
3. **Paramètres** > **Ma Fire TV** > **Options pour les développeurs** > **Installer des applis inconnues** > active **Downloader**.
4. Dans Downloader, tape le code **4968383** > **Go** > **Installer**. Ce code pointe toujours vers la dernière version.

Une nouvelle version s'installe par-dessus l'ancienne, tes catégories sont conservées.

**Lecture dans l'appli (TV)** : une vidéo choisie dans MyTubeDesk se lit dans MyTubeDesk (lecteur YouTube TV intégré), sans ouvrir l'appli YouTube ; **Retour** revient à la liste.

**YouTube complet dans l'appli (TV)** : le bouton **▶ YouTube** en haut affiche l'interface YouTube pour TV (accueil, recommandations, recherche…) dans MyTubeDesk. Flèches, OK et Retour pilotent YouTube ; la touche **Menu (☰)** de la télécommande, ou un **appui long sur Retour**, revient à MyTubeDesk. La première fois, connecte-toi dans YouTube avec le code affiché (yt.be/activate). Ce n'est pas une intégration officielle de Google : elle peut cesser de marcher si YouTube change son interface.

**Mises à jour suivantes, sans Downloader** : l'appli vérifie à son ouverture s'il existe une version plus récente. Si oui, un bouton vert **⬆ Mettre à jour** apparaît en haut (et dans **Réglages** > **Mise à jour**). La première fois, Fire OS demande d'autoriser MyTubeDesk à installer des applis : active-la puis appuie sur Retour, la mise à jour reprend toute seule. Si l'écran ne s'ouvre pas : **Paramètres** > **Ma Fire TV** > **Options pour les développeurs** > **Installer des applis inconnues** > active **MyTubeDesk**.

## 4. Classer depuis ton PC (synchronisation)

Tes catégories sont enregistrées dans un fichier `mytubedesk.json` à la racine de ton Google Drive (ne le supprime pas). L'appli n'a accès qu'aux fichiers qu'elle a créés, jamais au reste de ton Drive, et rien n'est mis dans le dépôt public. Google refuse l'espace caché « données d'application » pour la connexion par code utilisée sur TV, d'où ce fichier visible. Toutes tes installations les partagent : classe sur ton PC ou ton téléphone, la TV les récupère à son ouverture.

Pour classer sur PC, ouvre simplement **https://pnicolas57.github.io/mytubedesk/** dans ton navigateur (rien à installer). Une seule fois :
1. Active la page : dépôt GitHub > **Settings** > **Pages** > Source : **GitHub Actions**. Puis onglet **Actions** > **Appli web (GitHub Pages)** > **Run workflow**.
2. Dans le même projet Google Cloud, **Clients** > **Créer un client** > type **Application Web** > Origines JavaScript autorisées : `https://pnicolas57.github.io` > **Créer**, copie l'ID client (pas besoin du code secret).
3. Ajoute cet ID client en secret GitHub `GOOGLE_WEB_CLIENT_ID` (Settings > Secrets and variables > Actions), relance le workflow « Appli web », puis sur la page **Se connecter à YouTube** (sinon, colle-le dans **Réglages**), puis classe dans **Classer mes abonnements**. Chaque changement est envoyé automatiquement.

Google refuse d'accorder YouTube et Drive dans la même autorisation : la synchro se valide donc à part. Sur la page web, **Réglages** > **Activer la synchro**. Sur la TV, après le code de connexion YouTube, un second code s'affiche pour la synchro (sinon **Réglages** > **Activer la synchro**).

## 5. Utilisation

- **Se connecter** : l'appli affiche un code et un QR code. Sur ton téléphone, ouvre google.com/device, saisis le code, choisis ton compte. Google affiche « Google n'a pas validé cette application » : **Continuer** (c'est ton appli).
- **Classer** : crée tes catégories (Politique, Jeux vidéo, Échecs, Foot, Counter-Strike…) puis touche le nom d'une catégorie sous chaque chaîne. Une chaîne peut être dans plusieurs catégories. « Non classées » aide à finir le tri.
- **Vidéos** : une pastille par catégorie, vidéos les plus récentes d'abord, période de 24 h à 30 jours.

## Bon à savoir

- Tant que l'appli Google est en mode « Test », Google déconnecte l'appli au bout de 7 jours. Pour l'éviter : **Google Auth Platform** > **Audience** > **Publier l'application** (pas besoin de validation par Google pour ton seul usage, l'avertissement « non validée » reste affiché à la connexion).
- Synchro : en cas de modification sur deux appareils en même temps, c'est la plus récente qui gagne. Réglages > **Synchroniser maintenant** force une mise à jour.
- Quota gratuit de l'API : 10 000 unités par jour. Une catégorie coûte 1 unité par chaîne, et les vidéos sont gardées en cache 30 min.
- Fire OS 5 (très anciennes Fire TV) n'est pas pris en charge : Android 6 minimum.

## Développement

- `app/` : appli Android en Kotlin + Jetpack Compose. Compilation locale : `./gradlew assembleRelease` (identifiants possibles dans `~/.gradle/gradle.properties` : `GOOGLE_CLIENT_ID=…`, `GOOGLE_CLIENT_SECRET=…`).
- `web/` : appli web publiée sur GitHub Pages (`web/Lancer.bat` permet aussi de la lancer en local sur http://localhost:8000).
