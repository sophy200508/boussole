# Boussole · extension expérimentale 0.1

Cette extension est un premier composant de contrôle parental pour Chrome ou Edge sur ordinateur. Elle ne couvre pas les fonctionnalités mobiles de Qustodio. Aucune promesse de résistance au contournement : elle peut être désactivée ou supprimée.

## Installation

1. Décompresser le ZIP.
2. Ouvrir `chrome://extensions` (Chrome) ou `edge://extensions` (Edge), sur le profil de navigateur de l’enfant.
3. Activer le mode développeur. Choisir « Charger l’extension non empaquetée », puis ce dossier (qui contient manifest.json).
4. Ouvrir Boussole, puis « Réglages parent ».
5. Télécharger les règles d’un profil depuis le tableau de bord Boussole.
6. Dans l’extension, choisir un code parent de 6 à 12 chiffres, sélectionner ce fichier, puis cliquer sur « Importer et appliquer ».
7. Ajouter example.com comme domaine bloqué dans le tableau de bord, enregistrer, réimporter les règles, puis essayer d’ouvrir https://example.com. Le navigateur doit afficher la page Boussole.

## Utilisation

- Les changements du tableau de bord sont transférés MANUELLEMENT : télécharger les nouvelles règles puis les importer. Aucune synchronisation à distance.
- Exporter le rapport depuis l’extension avec le code parent, puis l’importer dans « Activité & rapports ».
- L’extension conserve au plus 30 jours de durées et 1 500 événements. Rien n’est envoyé sur Internet par son code.
- Le code parent est dérivé avec PBKDF2/SHA-256 et un sel, pas stocké en clair. Il ne protège pas contre la suppression de l’extension ou les outils développeur.
- Les titres des pages et les termes des recherches YouTube peuvent être consignés si la collecte des pages est active. Les URLs complètes, fragments, mots de passe et messages privés ne sont pas conservés dans les rapports.
- Désactiver la collecte dans le tableau de bord puis importer la règle efface les événements locaux. Les durées par domaine restent nécessaires aux quotas. Effacer les rapports du tableau de bord séparément.
- Le journal des tentatives bloquées utilise l’API de diagnostic disponible pour les extensions chargées manuellement. Une distribution future par une boutique demandera une autre implémentation de cette journalisation.

## Limites

Les durées sont des estimations de navigation active dans une fenêtre au premier plan, avec détection d’inactivité. Le contrôle périodique est d’environ 30 secondes ; le navigateur peut retarder les alarmes. Une longue suspension est ignorée pour éviter de compter le sommeil de l’ordinateur. Les quotas sont indépendants par navigateur. Pas de quota global multiappareil.

Les règles visent les pages principales HTTP(S), avec fermeture des onglets déjà ouverts qui deviennent interdits. Le cache, d’autres navigateurs, une application installée, les extensions supprimées, les accès par adresse IP, un service proxy et des pages locales peuvent contourner cette protection. Les catégories couvrent uniquement les domaines listés. Pas de moteur de classification universel, de recherche sécurisée, de lecture des messageries, de GPS, de SOS ou d’alertes push.

Les sources et les tests de logique sont fournis. L’installation réelle et les autorisations du navigateur restent à vérifier sur votre ordinateur. Ce composant ne constitue pas encore une solution de protection équivalente à Qustodio.
