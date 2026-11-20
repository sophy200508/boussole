# Boussole sur votre compte Cloudflare

Ce dossier prépare l’hébergement de Boussole sur **votre propre compte Cloudflare**, à la place de ChatGPT Sites. Rien n’est déployé tant que vous n’avez pas lancé vous-même les commandes ci-dessous.

État : **préparé et vérifié localement, jamais essayé sur un vrai compte Cloudflare.** Les points marqués « à vérifier » ne peuvent l’être qu’au premier déploiement. Le détail de ce qui a été contrôlé, et de ce qui ne l’a pas été, se trouve dans `outputs/Boussole-Cloudflare-migration-verification.txt`.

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

Créer le compte Cloudflare, accepter ses conditions, activer R2 et Zero Trust (Access), vous connecter avec `wrangler login`, saisir les secrets. Aucune de ces étapes ne peut être faite à votre place.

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
node node_modules/wrangler/bin/wrangler.js d1 create boussole-famille
```

Copiez le `database_id` affiché dans [famille/wrangler.jsonc](famille/wrangler.jsonc), à la place de `00000000-0000-4000-8000-000000000000`. Ce n’est pas un secret.

```powershell
node node_modules/wrangler/bin/wrangler.js d1 migrations apply boussole-famille --remote -c cloudflare/famille/wrangler.jsonc
```

```powershell
node node_modules/wrangler/bin/wrangler.js r2 bucket create boussole-famille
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

À ce stade le site répond, mais refuse tout le monde : c’est voulu. Ouvrez son adresse `…workers.dev` : vous devez voir « Accès parent non vérifié ».

### 5. Activer Cloudflare Access

1. Tableau de bord Cloudflare > **Workers & Pages** > `boussole-famille` > onglet **Access** > « Protect this Worker behind Access » > **All traffic**.
2. Créez une règle (« Authentication policy ») qui **n’autorise que votre adresse e-mail**, avec la connexion par code à usage unique.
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

Ouvrez l’adresse du tableau de bord dans une fenêtre privée : Cloudflare doit demander votre adresse e-mail et envoyer un code ; après saisie, le tableau de bord s’ouvre. Avec une autre adresse e-mail, l’accès doit être refusé.

### 9. Réassocier les Samsung

Dans le tableau de bord : recréez les profils enfants, puis générez un code d’association (valable dix minutes) pour chaque appareil.

Sur chaque Samsung, dans Boussole (0.2.0 ou 0.3.0), « Accès et réglages parent » avec le code parent Boussole :

1. Si l’appareil est déjà associé à l’ancien site : « Retirer cette association ». Les règles locales (blocages, limites horaires) sont alors effacées jusqu’à la nouvelle association ; le code parent Boussole est conservé.
2. « Associer au compte parent » : le champ d’adresse propose encore l’ancienne adresse `…chatgpt.site`. **Remplacez-la** par l’adresse notée à l’étape 6, saisissez le code, expliquez à l’enfant ce qui est transmis, cochez l’activation, puis « Associer ».

Les autorisations et rôles Android déjà accordés restent en place. L’application accepte toute adresse HTTPS : aucune recompilation n’est nécessaire.

**À vérifier à ce moment-là :** que la liaison de service `PARENT` atteint bien le tableau de bord alors qu’Access le protège. C’est le comportement attendu, mais la documentation ne le dit pas explicitement. Si l’association renvoie « Connexion parent momentanément indisponible », n’ouvrez pas le tableau de bord au public : le repli prévu est un jeton de service Access, à ajouter au code avant de continuer.

## Revenir en arrière

Rien n’est supprimé côté ChatGPT Sites. Pour revenir, retirez l’association sur le Samsung puis réassociez-le avec l’ancienne adresse de connexion et un code créé sur l’ancien tableau de bord. Pour retirer la version Cloudflare : `wrangler delete --name boussole-connexion`, puis `wrangler delete --name boussole-famille`, puis supprimez la base D1 et le stockage R2 depuis le tableau de bord Cloudflare (suppression définitive des données qu’ils contiennent).

## Fichiers

- [famille/wrangler.jsonc](famille/wrangler.jsonc) — tableau de bord parent : D1, R2, aucun secret.
- [connexion/wrangler.jsonc](connexion/wrangler.jsonc), [connexion/src/index.js](connexion/src/index.js) — service de connexion des Samsung.
- [../lib/access-auth.ts](../lib/access-auth.ts) — vérification du jeton Cloudflare Access.
- [../scripts/cloudflare.mjs](../scripts/cloudflare.mjs) — compilation, contrôle, clé partagée.
- Tests : `node --experimental-strip-types --test tests/access-auth.test.mjs tests/cloudflare-connexion.test.mjs`
