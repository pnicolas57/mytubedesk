# MyTubeDesk : MVP web

Classe tes abonnements YouTube dans tes propres catégories, puis affiche uniquement les vidéos récentes des chaînes d'une catégorie. Les vidéos s'ouvrent sur YouTube (ou dans l'appli YouTube sur téléphone).

Contenu du dossier :
- `index.html` : l'appli (tout est dedans).
- `Lancer.bat` : double-clic pour démarrer l'appli sur http://localhost:8000 (petit serveur PowerShell, rien à installer).
- `start.ps1` : le serveur utilisé par `Lancer.bat`.

## 1. Créer tes identifiants Google (une seule fois, ~10 min)

Tu restes seul maître de ton compte : je n'ai jamais besoin de ton mot de passe, et l'ID client n'est pas un secret.

1. Va sur https://console.cloud.google.com et connecte-toi avec le compte Google de ta chaîne YouTube.
2. En haut, sélecteur de projet > **Nouveau projet** > nom `MyTubeDesk` > **Créer**, puis sélectionne-le.
3. Menu ☰ > **API et services** > **Bibliothèque** > cherche **YouTube Data API v3** > **Activer**.
4. Menu ☰ > **Google Auth Platform** (ou « Écran de consentement OAuth ») > **Commencer** :
   - Nom de l'appli : `MyTubeDesk`, e-mail d'assistance : ton adresse.
   - Audience : **Externe**.
   - Coordonnées : ton adresse. Accepte les conditions > **Créer**.
5. Dans **Audience** > **Utilisateurs test** > **Ajouter des utilisateurs** > ajoute l'adresse Gmail de ton compte YouTube > **Enregistrer**. (L'appli reste en mode « Test », c'est normal et suffisant pour toi.)
6. Dans **Clients** > **Créer un client** :
   - Type d'application : **Application Web**.
   - Origines JavaScript autorisées > **Ajouter un URI** : `http://localhost:8000`
   - **Créer**, puis copie l'**ID client** (il finit par `.apps.googleusercontent.com`). Le code secret ne sert pas.

## 2. Lancer l'appli

1. Double-clique sur `Lancer.bat` : une fenêtre s'ouvre et ton navigateur affiche http://localhost:8000. Garde la fenêtre ouverte pendant que tu utilises l'appli.
2. Onglet **Réglages** : colle l'ID client > **Enregistrer**.
3. **Se connecter à YouTube** > choisis ton compte. Google affiche « Google n'a pas validé cette application » : clique **Continuer** (c'est ton appli à toi), puis autorise la lecture de ton compte YouTube.
4. Tes abonnements se chargent dans **Classer mes abonnements**.

## 3. Utilisation

- **Classer mes abonnements** : crée tes catégories (Politique, Jeux vidéo, Échecs, Foot, Counter-Strike…), puis clique sur le nom d'une catégorie à côté de chaque chaîne pour l'y ranger (une chaîne peut être dans plusieurs catégories). La case « Seulement les non classées » aide à finir le tri.
- **Vidéos** : un onglet par catégorie, vidéos les plus récentes d'abord, période réglable (24 h à 30 jours).
- **Réglages** : export / import de tes catégories en JSON (sauvegarde, et réutilisation dans la future appli Android / Fire TV).

## Bon à savoir

- Tes catégories sont stockées dans le navigateur (localStorage de http://localhost:8000). Exporte-les de temps en temps.
- La connexion dure environ 1 h, ensuite l'appli te redemande de te connecter (un clic).
- Quota gratuit de l'API : 10 000 unités par jour. Charger les abonnements coûte ~1 unité par tranche de 50, et une catégorie coûte 1 unité par chaîne. Les vidéos sont gardées en cache 30 min. Tu es très loin de la limite.
- Les Shorts apparaissent aussi pour l'instant.
