# Déployer l'appli web MyTubeDesk sur la VM `debian-java`

L'appli « PC » (`web/index.html`) est une page statique : pas de base, pas de Java. Sur la VM elle tourne dans un petit conteneur nginx (~5 Mo de RAM, CPU quasi nul), derrière le Caddy existant, à l'adresse :

**https://pierrenicolas57.freeboxos.fr/mytubedesk/**

Jobtracker reste à la racine, sans changement.

```
GitHub (push web/**) --Actions ubuntu-24.04-arm--> ghcr.io/pnicolas57/mytubedesk-web:main
Komodo (Stack mytubedesk-web) --> VM : conteneur mytubedesk-web (réseau jobtracker_default, aucun port publié)
Caddy : /mytubedesk/* --> mytubedesk-web:80 ; le reste --> jobtracker-app:8080
```

## 1. Première image (GitHub)

1. Pousser le dépôt : le workflow **« Image web (VM debian-java) »** construit l'image ARM64 et la publie sur GHCR.
2. Une seule fois : github.com/pnicolas57 > **Packages** > `mytubedesk-web` > **Package settings** > **Change visibility** > **Public** (la VM n'a alors besoin d'aucun identifiant).

## 2. Sur la VM (`pierre@debian-java`)

```bash
mkdir -p ~/mytubedesk-web
nano ~/mytubedesk-web/compose.yaml      # coller deploy/vm/compose.yaml
```

## 3. Komodo (http://192.168.1.55:9120)

Nouvelle **Stack** `mytubedesk-web` :
- Server : `debian-java`, mode **Files on Server**
- Run Directory : `/home/pierre/mytubedesk-web`, File Paths : `compose.yaml`
- Environment : `IMAGE_TAG=main`
- **Save** > **Deploy**

Contrôle : `docker ps | grep mytubedesk-web`

## 4. Caddy

```bash
cp ~/caddy/Caddyfile ~/caddy/Caddyfile.avant-mytubedesk
nano ~/caddy/Caddyfile                  # coller deploy/vm/Caddyfile
cd ~/caddy && docker compose exec caddy caddy validate --config /etc/caddy/Caddyfile
docker compose restart caddy
```

Retour arrière : recopier `Caddyfile.avant-mytubedesk` puis `docker compose restart caddy`.

## 5. Google Cloud (projet `mytubedesk`)

API et services > Identifiants > client **« Application Web »** > **Origines JavaScript autorisées** > ajouter :

```
https://pierrenicolas57.freeboxos.fr
```

(l'origine ne contient pas le chemin `/mytubedesk/`). Garder `https://pnicolas57.github.io` et `http://localhost:8000` si tu veux continuer à les utiliser. La prise en compte peut prendre quelques minutes.

## 6. Premier lancement

1. Ouvrir https://pierrenicolas57.freeboxos.fr/mytubedesk/
2. **Se connecter** : l'ID client Web est intégré à l'image (secret GitHub `GOOGLE_WEB_CLIENT_ID`). S'il manque, le coller dans **Réglages**.
3. Les catégories se récupèrent via la synchro Google Drive (ou import JSON) : le stockage du navigateur est propre à chaque adresse, donc rien n'est repris automatiquement depuis localhost ou github.io.

## Mises à jour

Chaque push qui touche `web/` reconstruit `:main`. Dans Komodo : Stack `mytubedesk-web` > **Deploy** (pull + up). Pour figer une version : tag Git `vX.Y.Z` puis `IMAGE_TAG=X.Y.Z`.
