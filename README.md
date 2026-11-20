# Boussole · Contrôle parental, version 0.1

Application indépendante inspirée du périmètre fonctionnel public de Qustodio. L’équivalence complète n’est pas atteinte.

## Disponible

- Espace parent privé, profils enfants persistants et protection par identité propriétaire.
- Règles hebdomadaires, routines traversant minuit, pauses préparées et bonus quotidiens.
- Accès aux applications web, limites par site, listes de domaines et exceptions.
- Extension Chrome/Edge Manifest V3 à charger manuellement sur ordinateur.
- Code parent local, mesure de navigation active, historique des pages, pages YouTube et blocages.
- Transfert manuel des règles et rapports, import validé, contrôle de versions, export CSV.
- Mode exemple séparé des données réelles, sans effet sur aucun appareil.
- Écran de couverture détaillant les fonctionnalités non disponibles.

## Utiliser

Créer un profil dans l’application, personnaliser les règles et les enregistrer. Ouvrir « Installer la protection » pour télécharger l’extension et les règles. Suivre les instructions et vérifier le blocage de example.com. Un rapport exporté depuis l’extension peut être importé dans « Activité & rapports ».

## Limites explicites

Pas d’application Android/iOS, de blocage des applications installées, de localisation, d’appels/SMS, d’analyse des conversations, d’alertes IA, de SOS, de notifications ou de rapports par e-mail. Pas de synchronisation à distance, de partage avec un second parent ou de résistance à la désinstallation.

Le suivi YouTube concerne les pages ouvertes. Les catégories sont des listes finies et non un classement général du Web. Les durées sont approximatives, par navigateur, et un changement exige un transfert manuel. L’extension peut être retirée ou contournée. Elle n’envoie aucune donnée automatiquement. Lire extension/LISEZ-MOI.md.

## Architecture

- app/family-app.tsx : espace parent interactif.
- app/panels.tsx : vues et réglages.
- app/api/family/route.ts : API authentifiée, requêtes liées au propriétaire.
- db/schema.ts + drizzle : profils et instantanés de rapports en D1.
- lib/model.ts : validation partagée des profils et rapports.
- extension/ : composant navigateur, sans serveur distant.
- public/downloads/boussole-chrome.zip : extension installable manuellement.
- tests/policy.test.mjs : moteur de règles et contrat d’import/export.

Les API rejettent une identité absente. Les modifications utilisent une révision attendue pour prévenir l’écrasement concurrent. Les imports de rapports sont des instantanés locaux non certifiés : ils ne prouvent pas l’intégrité d’un appareil.

## Hébergement

Le site est publié sur ChatGPT Sites (compilation par défaut). Une seconde cible, Cloudflare Workers avec Cloudflare Access pour la connexion du parent, est préparée mais non déployée : voir cloudflare/LISEZ-MOI.md. Elle se compile à part avec `node scripts/cloudflare.mjs build` et ne modifie pas la version ChatGPT Sites. L’application Android est décrite dans android-app/README.md.

## Vérifications exécutées

- 20 tests de logique : domaines, quotas, exceptions, routines, minuit, changement d’heure, conservation et export/import.
- TypeScript : contrôle de types réussi.
- Migration SQLite : création, filtres de propriétaire, révision concurrente et suppression liée vérifiés.
- Syntaxe JavaScript et intégrité du ZIP vérifiées.
- L’interface n’a pas été testée visuellement dans un navigateur.
- L’extension n’a pas été installée sur un véritable navigateur utilisateur ; son fonctionnement réel reste à vérifier.
- Outils WebMCP de lecture/navigation présents ; validation dans un contexte WebMCP non disponible.

Commande des tests : node --experimental-strip-types --test tests/policy.test.mjs

## Références consultées le 11 septembre 2026

- https://www.qustodio.com/fr/product-features/
- https://developer.chrome.com/docs/extensions/reference/api/declarativeNetRequest
- https://developer.chrome.com/docs/extensions/reference/api/alarms
- https://developer.apple.com/documentation/familycontrols
- https://developer.android.com/reference/android/app/usage/UsageStatsManager

Le code de Boussole est original. Les noms de services servent uniquement à identifier les sites concernés.
