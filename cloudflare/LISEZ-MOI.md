# Boussole sur votre compte Cloudflare

Ce dossier contient l’hébergement de Boussole sur **votre propre compte Cloudflare**, à la place de ChatGPT Sites.

État au 21 novembre 2026 : **les deux services sont déployés sur votre compte, Cloudflare Access protège le tableau de bord, tous les réglages sont posés et votre connexion de parent ouvre le tableau de bord et le Galaxy S22 est associé (confirmés par vous) ; la tablette reste à associer et les essais de fonctionnement restent à faire.** Depuis le 23 novembre 2026, le tableau de bord déployé est la **version 0.4** (durée par application) ; depuis le 26 novembre 2026, la **version 0.5** (alertes et protection contre la désinstallation). Le détail de ce qui a été contrôlé, et de ce qui ne l’a pas été, se trouve dans `outputs/Boussole-Cloudflare-migration-verification.txt`.

## Avancement

| Étape | État |
|---|---|
| 1. Compte, R2, Zero Trust, connexion de l’outil | fait par le parent |
| 2. Base de données et stockage | fait : base `boussole-famille` (juridiction Union européenne), migrations 0000 à 0003 appliquées, stockage `boussole-famille` (Europe de l’Ouest) |
| 3. Compiler et contrôler | fait |
| 4. Déployer le tableau de bord | fait : `https://boussole-famille.sophy200583.workers.dev` (version 0.3 le 21 novembre 2026, version 0.4 le 23 novembre 2026) |
| 5. Activer Cloudflare Access | fait par le parent : tout le trafic, règle préconfigurée « Cloudflare account » (seuls les membres du compte Cloudflare entrent), session de 7 jours |
| 6. Déployer le service de connexion | fait : `https://boussole-connexion.sophy200583.workers.dev` |
| 7. Poser les secrets | fait : clé partagée, `BOUSSOLE_DEVICE_URL`, `ACCESS_TEAM_DOMAIN`, `ACCESS_AUD` |
| 8. Vérifier l’accès parent | fait : le parent confirme que le tableau de bord s’ouvre après sa connexion (le refus d’une personne étrangère au compte n’a pas été essayé) |
| 9. Réassocier les Samsung | Galaxy S22 : associé en version 0.3.0, confirmé par le parent le 21 novembre 2026. Galaxy Tab S8 Ultra : **à faire par le parent** |

Vérifié en ligne après l’activation d’Access : toute requête non connectée vers le tableau de bord (pages, données, APK, y compris avec un faux jeton) est renvoyée vers la page de connexion de l’équipe Access ; le service de connexion des Samsung, lui, atteint toujours le tableau de bord par la liaison interne (un code d’association inconnu reçoit « Code incorrect ou expiré », un appareil inconnu « Cette association a été retirée »). Le repli par jeton de service évoqué à l’étape 9 n’est donc pas nécessaire.

**Mise à jour du 23 novembre 2026 :** le tableau de bord 0.4 a remplacé le 0.3, à la demande du parent. Seul le Worker `boussole-famille` a été redéployé (étapes 3 et 4 ci-dessous, version `19fc5e16-829f-4574-bb98-b862e0c3a1de`) ; le service de connexion, Access, les secrets et la base n’ont pas été touchés, et aucune migration n’était nécessaire. Revérifié en ligne juste après : sans connexion, pages, données et APK (0.4.0 compris) renvoient toujours vers la page de connexion Access ; le service de connexion ne relaie toujours que `POST /pair` et `POST /sync` et atteint le tableau de bord. Non observé depuis l’ordinateur : l’affichage du tableau de bord 0.4 une fois le parent connecté.

**Mise à jour du 23 novembre 2026 (correctif) :** redéploiement du seul Worker `boussole-famille` (version `e732673f-dbe0-49e9-9aa1-eac9815f78cd`) pour permettre de supprimer un appareil relié et les codes d’association non utilisés depuis l’onglet « Android & iPhone ». Connexion, Access, secrets et base inchangés ; aucune migration. Revérifié en ligne : sans connexion, tout renvoie toujours vers Access ; le service de connexion répond comme avant.

**Mise à jour du 23 novembre 2026 (temps d’écran) :** redéploiement du seul Worker `boussole-famille` (version `e6f642aa-2dc3-4ffd-9a25-229358bd07c5`) : suppression d’un profil enfant depuis l’onglet « Android & iPhone », et bouton « Reprendre ces durées » qui recopie les durées du profil sur un Samsung et y active les limites horaires. Connexion, Access, secrets et base inchangés ; aucune migration. Revérifié en ligne : sans connexion, tout renvoie toujours vers Access ; le service de connexion répond comme avant.

**Mise à jour du 24 novembre 2026 (durées à la minute près) :** redéploiement du seul Worker `boussole-famille` (version `e0db305f-ef97-418a-9f1f-47b2f2720309`), à la demande du parent : la durée de chaque jour, la limite par application et la pause se saisissent en heures et minutes, à la minute près, au lieu de listes fixes. Connexion, Access, secrets et base inchangés ; aucune migration ; aucun nouvel APK. Revérifié en ligne : sans connexion, page, données et APK renvoient toujours vers Access ; le service de connexion répond comme avant.

**Mise à jour du 26 novembre 2026 (tableau de bord 0.5) :** redéploiement du seul Worker `boussole-famille` (version `da30a6ca-b9e9-456c-9cfe-1a44df62be18`), à la demande du parent : la carte de chaque Samsung affiche l’état de la protection contre la désinstallation et des alertes (aucune nouvelle depuis 4 h ou 24 h, protection retirée, accessibilité ou statistiques d’usage manquantes alors que des règles en ont besoin) ; le tableau de bord accepte le nouveau champ `uninstallProtection` envoyé par l’application 0.5.0, et toujours les rapports des versions 0.2 à 0.4.4. Connexion, Access, secrets et base inchangés ; aucune migration. Ce déploiement **précède** l’installation de l’APK 0.5.0, comme il le faut (le format des rapports est strict). Revérifié en ligne : sans connexion, page, données et APK (même avec un faux jeton) renvoient toujours vers Access ; le service de connexion relaie toujours l’association (un code inconnu reçoit « Code incorrect ou expiré ») et refuse une synchronisation sans identifiants (401). Non observé depuis l’ordinateur : l’affichage des alertes une fois le parent connecté.

Avec la règle « Cloudflare account », **toute personne invitée sur le compte Cloudflare obtiendrait aussi l’accès au tableau de bord parent** : n’invitez personne. La règle transmet bien votre adresse e-mail vérifiée à Boussole (votre connexion ouvre le tableau de bord). Si vous deviez un jour partager le compte Cloudflare, remplacez-la d’abord par une règle limitée à votre adresse précise, créée dans Zero Trust.

Les APK sont maintenant derrière Access : ils ne se téléchargent plus sans connexion parent.

Le sous-domaine `sophy200583.workers.dev` a été choisi dans le tableau de bord Cloudflare et le parent a décidé de le garder (21 novembre 2026). S’il change un jour, les deux adresses ci-dessus changent avec lui : il faudra reposer `BOUSSOLE_DEVICE_URL` et réassocier les Samsung.

Dans **Workers & Pages**, n’activez pas l’interrupteur « Accès Cloudflare » qui applique une règle à **tout le compte** : il fermerait aussi `boussole-connexion`, que les Samsung doivent joindre sans se connecter. Access se règle uniquement sur `boussole-famille` (étape 5).

## Ce qui change, ce qui ne change pas

| | ChatGPT Sites (actuel) | Cloudflare (préparé) |
|---|---|---|
| Tableau de bord parent | `boussole-famille…chatgpt.site` | Worker `boussole-famille` |
| Connexion du parent | compte ChatGPT | Cloudflare Access (code reçu par e-mail) |
| Service de connexion des Samsung | `boussole-connexion…chatgpt.site` | Worker `boussole-connexion` |
| Lien connexion → parent | adresse publique + jeton d’accès au site | liaison de service interne `PARENT` |
| Base de données, fichiers | D1 et R2 gérés par Sites | D1 et R2 de votre compte |
| Secrets | variables du service Sites | secrets Cloudflare (`wrangler secret put`) |

Inchangés : l’application Android 0.3.0 (aucune recompilation), le contrat `/pair` et `/sync`, la clé `X-Boussole-Gateway-Key`, les migrations `drizzle/0000` à `0003`, toutes les fonctions du tableau de bord.

L’ancien site reste en ligne et intact : la compilation habituelle (`node scripts/run-framework.mjs build`) produit toujours la version ChatGPT Sites. La version Cloudflare se compile à part avec `BOUSSOLE_HOSTING=cloudflare`.

## À savoir avant de commencer

- **Les données ne suivent pas.** La base actuelle reste chez ChatGPT Sites ; la base Cloudflare démarre vide. Il faudra recréer les profils enfants et réassocier les deux Samsung.
- **Le tableau de bord reste privé.** Sur Cloudflare, seul un jeton Cloudflare Access vérifié (signature, émetteur, audience, date, adresse e-mail) ouvre l’espace parent. Sans Access configuré, le site refuse tout : page « Accès parent non vérifié » et réponses 401.
- **Votre identité parent = votre adresse e-mail** validée par Access. Si vous changez d’adresse, l’espace parent associé à l’ancienne adresse n’est plus visible.
- **Coût.** Les offres gratuites de Workers, D1, R2 et Access (moins de 50 utilisateurs) devraient suffire pour une famille. Non confirmé : Cloudflare peut demander une carte bancaire pour activer R2, et la limite de 10 ms de calcul par requête de l’offre gratuite n’a pas été mesurée sur Boussole (repli : offre payante à 5 $ par mois).
- **Synchronisation.** Comme aujourd’hui, l’envoi toutes les quinze minutes par Android n’est pas garanti.
- **Téléchargement de l’APK.** Les APK sont servis par le tableau de bord, donc derrière Cloudflare Access une fois celui-ci activé. Ne vous connectez pas à Access dans le navigateur du Samsung de l’enfant : la session resterait ouverte sur son appareil et donnerait accès à l’espace parent. Transférez plutôt l’APK depuis `outputs/` (câble USB, ou fichier partagé que vous supprimez ensuite).

## Ce que vous seul pouvez faire

Créer le compte Cloudflare, accepter ses conditions, activer R2 et Zero Trust (Access), autoriser l’outil avec `wrangler login`, choisir qui a le droit d’ouvrir le tableau de bord (étape 5). Aucune de ces étapes ne peut être faite à votre place.

## Étapes

Toutes les commandes se lancent depuis le dossier `work` d’une copie qui contient `node_modules` (sur cet ordinateur : `C:\Users\sophy\AppData\Local\BoussoleCache\work`, après synchronisation depuis Drive). `wrangler` désigne `node node_modules/wrangler/bin/wrangler.js`.

### 1. Compte et connexion

1. Créez un compte sur cloudflare.com.
2. Dans le tableau de bord Cloudflare : activez **R2**, puis ouvrez **Zero Trust** une première fois et choisissez un nom d’équipe (il donne `votre-equipe.cloudflareaccess.com`) avec l’offre gratuite.
3. Connectez l’outil :

```powershell
node node_modules/wrangler/bin/wrangler.js login
```

### 2. Base de données et stockage

```powershell
node node_modules/wrangler/bin/wrangler.js d1 create boussole-famille --jurisdiction eu
```

Copiez le `database_id` affiché dans [famille/wrangler.jsonc](famille/wrangler.jsonc), à la place de `00000000-0000-4000-8000-000000000000`. Ce n’est pas un secret. (Déjà fait : le fichier contient l’identifiant de la base créée le 21 novembre 2026.)

```powershell
node node_modules/wrangler/bin/wrangler.js d1 migrations apply boussole-famille --remote -c cloudflare/famille/wrangler.jsonc
```

```powershell
node node_modules/wrangler/bin/wrangler.js r2 bucket create boussole-famille --location weur
```

### 3. Compiler et contrôler

```powershell
node scripts/cloudflare.mjs build
```

```powershell
node scripts/cloudflare.mjs check --deploy
```

Le contrôle refuse de continuer si un secret figure dans la configuration, si le code de connexion ChatGPT Sites est présent dans la version Cloudflare, si un APK manque ou si l’identifiant de base n’est pas renseigné.

### 4. Déployer le tableau de bord (encore fermé)

```powershell
node node_modules/wrangler/bin/wrangler.js deploy
```

Au tout premier déploiement, Cloudflare demande d’abord de choisir un sous-domaine `…workers.dev` (tableau de bord > Workers & Pages) ; l’adresse peut ensuite refuser la connexion sécurisée pendant quelques minutes, le temps que son certificat soit prêt.

À ce stade le site répond, mais refuse tout le monde : c’est voulu. Ouvrez son adresse `…workers.dev` : vous devez voir « Accès parent non vérifié ».

### 5. Activer Cloudflare Access

1. Tableau de bord Cloudflare > **Workers & Pages** > `boussole-famille` > onglet **Access** > « Protect this Worker behind Access » > **All traffic**.
2. Choisissez une règle (« Add policy ») qui ne laisse entrer que vous. Le 21 novembre 2026, la fenêtre ne proposait que deux règles toutes faites : « Cloudflare account » (seuls les membres de votre compte Cloudflare ; c’est celle qui a été retenue) et « Email domain » (toute adresse d’un domaine, à ne pas utiliser avec une adresse Gmail ou iCloud : elle ouvrirait la porte à tout le domaine). Pour limiter l’accès à une adresse e-mail précise, la règle se crée d’abord dans Zero Trust, puis apparaît dans cette liste.
3. Relevez l’**Application Audience (AUD) Tag** : Zero Trust > Access controls > Applications > votre application > Edit > Additional settings.

Les libellés peuvent avoir changé depuis la rédaction de ce guide.

### 6. Déployer le service de connexion

```powershell
node node_modules/wrangler/bin/wrangler.js deploy -c cloudflare/connexion/wrangler.jsonc
```

Notez l’adresse `…workers.dev` affichée : c’est la nouvelle adresse à saisir sur les Samsung. Ce service est public par nature (les Samsung doivent le joindre) mais ne relaie que `POST /pair` et `POST /sync`, et reste fermé (réponse 503) tant que la clé partagée n’est pas posée. **N’activez pas Access dessus.**

### 7. Poser les secrets

Clé partagée entre les deux services (créée au hasard, transmise directement à Cloudflare, jamais affichée ni enregistrée) :

```powershell
node scripts/cloudflare.mjs gateway-key
```

Puis, pour le tableau de bord (chaque commande demande la valeur) :

```powershell
node node_modules/wrangler/bin/wrangler.js secret put ACCESS_TEAM_DOMAIN --name boussole-famille
```

Valeur : `votre-equipe.cloudflareaccess.com`

```powershell
node node_modules/wrangler/bin/wrangler.js secret put ACCESS_AUD --name boussole-famille
```

Valeur : l’AUD relevé à l’étape 5.

```powershell
node node_modules/wrangler/bin/wrangler.js secret put BOUSSOLE_DEVICE_URL --name boussole-famille
```

Valeur : l’adresse publique de `boussole-connexion` notée à l’étape 6, par exemple `https://boussole-connexion.votre-sous-domaine.workers.dev`.

### 8. Vérifier l’accès parent

Ouvrez l’adresse du tableau de bord dans une fenêtre privée : Cloudflare doit demander de vous connecter ; ensuite, le tableau de bord s’ouvre (confirmé par le parent le 21 novembre 2026). Une personne qui n’est pas membre du compte Cloudflare doit être refusée (non essayé).

### 9. Réassocier les Samsung

Dans le tableau de bord : recréez les profils enfants, puis générez un code d’association (valable dix minutes) pour chaque appareil.

Sur chaque Samsung, dans Boussole (0.2.0 ou 0.3.0), « Accès et réglages parent » avec le code parent Boussole :

1. Si l’appareil est déjà associé à l’ancien site : « Retirer cette association ». Les règles locales (blocages, limites horaires) sont alors effacées jusqu’à la nouvelle association ; le code parent Boussole est conservé.
2. « Associer au compte parent » : le champ d’adresse propose encore l’ancienne adresse `…chatgpt.site`. **Remplacez-la** par l’adresse notée à l’étape 6, saisissez le code, expliquez à l’enfant ce qui est transmis, cochez l’activation, puis « Associer ».

Les autorisations et rôles Android déjà accordés restent en place. L’application accepte toute adresse HTTPS : aucune recompilation n’est nécessaire.

**Vérifié le 21 novembre 2026 :** la liaison de service `PARENT` atteint bien le tableau de bord alors qu’Access le protège (essais avec un code et un appareil inconnus ; pas encore avec un vrai Samsung). Si une association réelle renvoyait malgré tout « Connexion parent momentanément indisponible », n’ouvrez pas le tableau de bord au public : signalez-le, le repli serait un jeton de service Access à ajouter au code.

**Ne vous connectez pas à Access dans le navigateur du Samsung de l’enfant** pour y télécharger l’APK : la session parent y resterait ouverte 7 jours. Téléchargez l’APK depuis votre appareil de parent et transférez le fichier (câble, Quick Share, clé USB).

## Revenir en arrière

Rien n’est supprimé côté ChatGPT Sites. Pour revenir, retirez l’association sur le Samsung puis réassociez-le avec l’ancienne adresse de connexion et un code créé sur l’ancien tableau de bord. Pour retirer la version Cloudflare : `wrangler delete --name boussole-connexion`, puis `wrangler delete --name boussole-famille`, puis supprimez la base D1 et le stockage R2 depuis le tableau de bord Cloudflare (suppression définitive des données qu’ils contiennent).

## Fichiers

- [famille/wrangler.jsonc](famille/wrangler.jsonc) — tableau de bord parent : D1, R2, aucun secret.
- [connexion/wrangler.jsonc](connexion/wrangler.jsonc), [connexion/src/index.js](connexion/src/index.js) — service de connexion des Samsung.
- [../lib/access-auth.ts](../lib/access-auth.ts) — vérification du jeton Cloudflare Access.
- [../scripts/cloudflare.mjs](../scripts/cloudflare.mjs) — compilation, contrôle, clé partagée.
- Tests : `node --experimental-strip-types --test tests/access-auth.test.mjs tests/cloudflare-connexion.test.mjs`
