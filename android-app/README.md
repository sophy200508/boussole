# Boussole Android — version d’essai 0.7.3

Application Android native pour les appareils des enfants, avec compte parent consultable dans Safari sur iPhone. Android 10 (API 29) minimum ; appareils ciblés pour les prochains essais : Samsung Galaxy S22 et Galaxy Tab S8 Ultra Wi-Fi sous Android 16 / One UI 8. Aucun compte Google Family Link ni partage familial Apple n’est nécessaire.

## État de livraison

**La version 0.7.3 va chercher seule la réponse du parent** (essai 0.7.2 du 7 décembre 2026 : l’accord n’arrivait qu’après « Vérifier la réponse »). Après une demande de temps en plus, la réponse est cherchée une fois par minute pendant 30 minutes, même si l’écran de pause est fermé, et une synchronisation demandée tout de suite ne peut plus être repoussée de plus de 10 secondes par Android. versionCode 15, même certificat, mêmes permissions, même format de rapport. **Installée sur le Galaxy S22 le 7 décembre 2026 : accord reçu tout seul en une minute environ, écran de pause fermé.** Compte rendu : `outputs/Boussole-Android-0.7.3-verification.txt`.

**La version 0.7.2 corrige l’écran de pause qui ne s’affichait pas** (essai 0.7.1 du 7 décembre 2026 : YouTube arrêté, mais aucun écran d’explication). 1) L’écran de pause s’ouvre directement par-dessus l’application arrêtée, sans passer d’abord par l’accueil (Android peut retarder ou refuser un écran ouvert juste après un retour à l’accueil). 2) Une application arrêtée qui revient moins de 1,5 s après est revérifiée au lieu d’être laissée ouverte. 3) Le journal « Dernières vérifications » indique quand l’écran de pause s’affiche ou se referme, et garde dix lignes. versionCode 14, même certificat, mêmes permissions, même format de rapport. **Installée sur le Galaxy S22 le 7 décembre 2026 : l’écran de pause s’affiche bien quand la limite est atteinte.** Compte rendu : `outputs/Boussole-Android-0.7.2-verification.txt`.

**La version 0.7.1 corrige trois défauts vus pendant l’essai du 7 décembre 2026 sur le Galaxy S22** (l’essai demande → accord avait réussi). 1) Au moment exact où la limite est atteinte, l’écran de pause se refermait aussitôt : il garde maintenant la raison transmise pendant 15 secondes et la revérifie toutes les 2 secondes (Android publie la fin d’utilisation de l’application avec un peu de retard). 2) « Temps en plus accordé » ne s’affichait pas : une notification « Temps en plus accordé : N min » est envoyée dès la réception de l’accord, et l’écran de pause rouvert dans les 10 minutes l’annonce aussi. 3) Tableau de bord : la rubrique « Temps en plus » indique que la demande s’affiche tout en haut de la fiche de l’appareil, et signale une demande en attente. versionCode 13, même certificat, mêmes permissions, même format de rapport (pas besoin de remettre le site en ligne avant l’APK ; le texte du tableau de bord demande une mise en ligne à part). **Compilée et contrôlée sur ordinateur le 7 décembre 2026, pas encore installée.** Compte rendu : `outputs/Boussole-Android-0.7.1-verification.txt`.

**La version 0.7.0 ajoute la demande de temps en plus.** Demande du parent du 30 novembre 2026 (« Demande de temps en plus »). Quand une plage horaire, la durée du jour ou la durée d’une application met une application en pause, l’écran de pause propose à l’enfant de demander 15 min, 30 min ou 1 h. La demande part au tableau de bord à la synchronisation suivante ; le parent l’accorde ou la refuse dans la rubrique « Temps en plus » de l’appareil, ou donne du temps sans demande. Un accord lève les plages horaires et les durées pendant le temps accordé, à partir de sa réception par le Samsung ; la pause immédiate et les applications bloquées restent bloquées. Détails dans « Temps en plus (0.7.0) » plus bas. **Le tableau de bord 0.7 doit être mis en ligne avant d’installer l’APK 0.7.0** : fait le 2 décembre 2026 (version 9c00632a). Mêmes permissions (11), même certificat. **Compilée et contrôlée sur ordinateur le 30 novembre 2026, pas encore installée.** Compte rendu : `outputs/Boussole-Android-0.7.0-verification.txt`.

**La version 0.6.0 ajoute la localisation : dernière position du téléphone seulement.** Demande du parent du 29 novembre 2026 (« Localisation du téléphone » : position précise, dernière position seule). La localisation reste **désactivée tant que le parent ne l’active pas** dans le tableau de bord (rubrique « Localisation de cet appareil », en ligne depuis le 29 novembre 2026, version 0aa49d63 : **rien à mettre en ligne** pour la 0.6.0). Une fois activée, l’enfant voit sur l’accueil une carte « Localisation » qui explique ce qui est transmis, puis autorise « Position exacte » et « Toujours autoriser ». À chaque synchronisation, Boussole lit la position et envoie seulement la dernière (latitude, longitude, précision, heure) avec l’état de l’autorisation. Pas d’historique, pas de suivi en direct, pas de zones ni d’alertes d’arrivée. Trois permissions de localisation s’ajoutent (11 au total) ; même certificat. **Compilée et contrôlée sur ordinateur le 29 novembre 2026, pas encore installée.** Compte rendu : `outputs/Boussole-Android-0.6.0-verification.txt`.

**La version 0.5.1 corrige l’adresse proposée au moment de l’association.** Le 26 novembre 2026, après une désinstallation par l’enfant puis une réinstallation, l’association du Galaxy S22 était refusée (« code … déjà utilisé ») : le champ « URL HTTPS de connexion » était prérempli avec l’ancienne adresse ChatGPT Sites, dont la base ne connaît pas les codes créés sur Cloudflare. Aucune requête du Samsung n’arrivait chez Cloudflare. Depuis la 0.5.1, ce champ est prérempli avec `https://boussole-connexion.sophy200583.workers.dev` (constante `SyncClient.DEFAULT_BASE_URL`) ; le parent peut toujours le modifier. Rien d’autre ne change : mêmes permissions (8), même certificat, mêmes échanges avec le tableau de bord, **pas de mise en ligne nécessaire** (le tableau de bord 0.5 en ligne depuis le 26 novembre 2026 accepte la 0.5.1). Un appareil déjà associé garde l’adresse qu’il connaît. **Compilée et contrôlée sur ordinateur le 26 novembre 2026, pas encore installée.** Compte rendu : `outputs/Boussole-Android-0.5.1-verification.txt`.

**La version 0.5.0 ajoute une protection contre la désinstallation et des alertes dans le tableau de bord.** Demande du 25 novembre 2026 : « si mon fils désinstalle l’application Boussole sur son téléphone, il n’y a plus de contrôle parental ». Deux mesures, détaillées plus bas dans « Protection contre la désinstallation (0.5.0) » :

- **sur le Samsung**, le parent peut activer, depuis les réglages protégés par son code, une protection qui fait de Boussole une « application d’administration de l’appareil » **sans aucun droit** (ni verrouillage, ni effacement, ni lecture de l’écran). Android demande alors de retirer cette protection avant de désinstaller Boussole. Le retrait reste toujours possible dans les paramètres Android : il est **signalé au parent**, pas empêché ;
- **dans le tableau de bord**, la carte de chaque Samsung affiche l’état de la protection et des alertes : aucune nouvelle depuis 4 h (orange) ou 24 h (rouge), protection retirée (rouge), accessibilité désactivée alors que des règles en ont besoin (orange), statistiques d’usage refusées alors que des durées sont réglées (orange).

Aucune nouvelle permission Android (toujours 8). Un seul champ nouveau est transmis : l’état de la protection (`off`, `active` ou `removed`). **Le tableau de bord doit être mis en ligne avant d’installer l’APK 0.5.0** : l’ancien tableau de bord refuserait ce champ et la synchronisation échouerait. Pas de migration de base de données (l’état est rangé avec les autres états de l’appareil). Cette protection **ralentit et signale** une désinstallation ; elle ne la rend pas impossible. **Compilée et contrôlée sur ordinateur le 26 novembre 2026, pas encore installée sur un appareil ; tableau de bord correspondant pas encore mis en ligne.** Compte rendu : `outputs/Boussole-Android-0.5.0-verification.txt`.

**La version 0.4.4 prévient l’enfant environ dix minutes avant la mise en pause d’une application.** Demande du 25 novembre 2026, après la confirmation que la 0.4.3 fonctionne sur le Galaxy S22. En 0.4.4 :

- à chaque vérification (ouverture d’une application, puis environ toutes les trente secondes), Boussole calcule le prochain arrêt prévisible de l’application utilisée : fin de la plage horaire autorisée, durée du jour, durée propre à l’application, ou minuit quand le lendemain est à 0 minute ou commence hors plage ;
- quand cet arrêt est à **dix minutes ou moins**, Boussole affiche une **notification** « Boussole · plus que N min » et un **message à l’écran**, par exemple « Il reste environ 8 min d’utilisation de YouTube aujourd’hui. Ensuite, YouTube sera mis en pause (limite fixée par le parent). » ; l’application en fenêtre flottante est prévenue de la même façon ;
- l’avertissement est donné **une seule fois par arrêt prévu et par jour** ; si la première vérification a lieu à moins de dix minutes de l’arrêt, il indique le temps réellement restant ;
- la notification utilise un canal Android dédié, « Avertissement avant la fin du temps d’écran », et disparaît d’elle-même à l’heure prévue de l’arrêt. Si les notifications de Boussole ne sont pas autorisées, seul le message à l’écran apparaît ;
- la carte « Dernières vérifications » affiche une ligne « avertissement » : l’application, le délai annoncé, la raison et la façon dont l’enfant a été prévenu.

Aucune nouvelle permission (l’autorisation des notifications était déjà demandée pour la synchronisation), aucune donnée nouvelle collectée ou transmise, aucun champ du rapport ni aucune règle ne changent : le tableau de bord 0.4 en ligne convient tel quel. Une pause décidée par le parent reste immédiate et n’est pas annoncée. **Compilée et contrôlée sur ordinateur le 25 novembre 2026, pas encore installée sur un appareil.** Compte rendu : `outputs/Boussole-Android-0.4.4-verification.txt`.

**La version 0.4.3 traite la vidéo qui continue en petite fenêtre flottante.** Constat du 24 novembre 2026 sur le Galaxy S22 en 0.4.2 : la vidéo YouTube ne s’arrête toujours pas à la limite. La carte « Dernières vérifications » montre que la vérification automatique a bien lieu, mais qu’elle examine l’écran d’accueil : quand Boussole renvoie à l’accueil (ou quand l’enfant y revient), YouTube continue la vidéo en **image dans l’image** (petite fenêtre par-dessus l’écran), et cette fenêtre n’était jamais examinée. En 0.4.3 :

- le compteur repère l’application restée en fenêtre flottante, par déduction à partir des statistiques d’utilisation déjà autorisées : une application mise en pause par Android mais pas arrêtée depuis au moins quinze secondes (un changement d’application ordinaire l’arrête en général en moins d’une seconde, au plus une dizaine quand Android le retarde). Son temps continue d’être compté ;
- la vérification automatique examine aussi cette fenêtre. Si l’application doit être arrêtée (limite atteinte, plage horaire, pause…), Boussole **met la lecture en pause** par la commande multimédia « pause », comme le bouton d’un casque, et prévient l’enfant par un message ;
- **si la lecture est relancée** alors que la fenêtre est toujours là, Boussole **ferme la fenêtre** : Android ne permet pas de fermer directement la fenêtre d’une autre application, donc l’application est ramenée en plein écran puis arrêtée comme à l’ouverture (retour à l’accueil et écran « Application en pause ») ;
- lors de tout arrêt, une lecture en cours est d’abord mise en pause, pour que la vidéo ne reparte pas en petite fenêtre au retour à l’accueil ;
- la carte « Dernières vérifications » affiche des lignes « fenêtre flottante » : l’application, les minutes comptées, la décision et ce qui a été fait (lecture mise en pause, aucune lecture en cours, ou relecture suivie de la fermeture).

Aucune nouvelle permission : Boussole sait seulement si un son est en cours sur l’appareil (sans savoir lequel) et ne lit jamais le contenu de l’écran. Aucun champ du rapport et aucune règle ne changent : le tableau de bord 0.4 en ligne convient tel quel. Compilée et contrôlée sur ordinateur le 25 novembre 2026, installée sur le S22 le 25 novembre 2026 : le parent confirme qu’elle fonctionne. Désactiver l’image dans l’image pour YouTube (Paramètres > Applications > YouTube > Image dans l’image) reste une précaution utile. Compte rendu : `outputs/Boussole-Android-0.4.3-verification.txt`.

**La version 0.4.2 corrige l’arrêt pendant la lecture d’une vidéo.** Constat du 24 novembre 2026 sur le Galaxy S22 en 0.4.1 : YouTube s’arrête bien à l’ouverture quand la durée du jour est atteinte, mais une vidéo déjà en cours continue au-delà de la limite ; l’arrêt n’a lieu qu’au changement de vidéo. Cause retenue : Android publie parfois l’ouverture d’une application avec retard. La lecture rapide des statistiques d’utilisation, faite à chaque vérification, ne relisait qu’une seconde et demie en arrière et manquait cet événement, qui n’était récupéré qu’à la relecture complète faite toutes les dix minutes. Entre-temps, Boussole croyait ouverte l’application précédente (souvent l’écran d’accueil) : le temps de la vidéo n’était pas compté et la vérification automatique portait sur une application non limitée. Le changement de vidéo, lui, déclenche une vérification « à l’ouverture » sur YouTube, d’où l’arrêt à ce moment-là. En 0.4.2 :

- la lecture rapide relit la dernière minute et écarte les événements déjà comptés ; un événement arrivé en retard et antérieur aux autres déclenche une relecture complète ;
- le service d’accessibilité signale au compteur l’application qu’il voit affichée (son nom seulement, jamais le contenu de l’écran). Quand Android ne déclare ouverte aucune application comptée, le temps de l’application affichée est compté depuis ce signal, écran allumé et déverrouillé, et la vérification automatique porte sur elle ;
- la vérification automatique ne s’exécute plus écran verrouillé ;
- la page « Temps d’écran » de l’application affiche une carte « Dernières vérifications » : les six dernières, avec l’heure, l’application examinée, celle qu’Android déclare ouverte, les minutes comptées et la décision. Ce journal reste sur l’appareil, visible par l’enfant, et n’est jamais envoyé au parent.

Aucune permission, aucun champ du rapport et aucune règle ne changent : le tableau de bord 0.4 en ligne convient tel quel. Compilée et contrôlée sur ordinateur le 24 novembre 2026, installée sur le S22 le 24 novembre 2026 : la vidéo ne s’arrêtait toujours pas, car elle continuait en fenêtre flottante au-dessus de l’accueil (traité en 0.4.3, à confirmer). Compte rendu : `outputs/Boussole-Android-0.4.2-verification.txt`.

**La version 0.4.1 corrige l’arrêt d’une application quand la limite est atteinte pendant son utilisation.** Constat du 23 novembre 2026 sur le Galaxy S22 en 0.4.0 : avec un jour réglé à 0 minute, YouTube s’arrêtait bien à l’ouverture ; avec une limite de 15 minutes dépassée pendant que YouTube restait ouvert (20 minutes comptées), YouTube ne s’arrêtait pas. La revérification des trente secondes examinait la dernière fenêtre vue par le service d’accessibilité, qui peut être une fenêtre système (panneau latéral, bulle…) alors que l’enfant regarde toujours la même application ; un calcul interrompu par une erreur inattendue pouvait aussi empêcher toutes les vérifications suivantes. En 0.4.1, la revérification demande à Android, par les statistiques d’utilisation déjà autorisées, quelle application est réellement ouverte, et un calcul interrompu ou resté sans réponse deux minutes ne bloque plus la suite. Aucune permission, aucun champ du rapport et aucune règle ne changent : le tableau de bord 0.4 déjà en ligne convient tel quel. Compilée et contrôlée sur ordinateur le 23 novembre 2026, installée sur le S22 le 24 novembre 2026 : l’arrêt à l’ouverture y fonctionne, l’arrêt pendant une vidéo YouTube en cours non (corrigé en 0.4.2, à confirmer). Compte rendu : `outputs/Boussole-Android-0.4.1-verification.txt`.

**La version 0.4.0 ajoute la durée d’utilisation par application** : pour chaque application, la durée au premier plan, jour par jour, sur sept jours, visible dans l’onglet « Applis » de l’activité reçue. Elle est compilée et contrôlée sur ordinateur le 23 novembre 2026 ; **le tableau de bord 0.4 correspondant est déployé sur Cloudflare depuis le 23 novembre 2026 (il n’est pas publié sur ChatGPT Sites), mais l’application 0.4.0 n’est encore installée sur aucun appareil** à cette date. La lecture réelle des statistiques d’utilisation d’Android 16 / One UI 8 n’a donc pas été observée. Détail dans la section « Durée par application (0.4.0) ».

**La version 0.3.0 avait ajouté les limites horaires Android** (pause temporaire, plages autorisées, durée quotidienne, durée par application) à la synchronisation automatique de la version 0.2.0. Elle est compilée et contrôlée sur ordinateur ; **le parent a confirmé le 21 novembre 2026 son installation sur le Galaxy S22 et son association au tableau de bord Cloudflare ; la synchronisation, les blocages et les limites horaires n’y ont pas encore été essayés** et le tableau de bord 0.3 correspondant **n’est pas publié sur ChatGPT Sites** (il est déployé sur Cloudflare depuis le 21 novembre 2026, voir plus bas).

- Espace parent en service : https://boussole-famille.sophy200583.workers.dev (Cloudflare, derrière Cloudflare Access).
- URL de connexion à saisir dans l’application enfant : https://boussole-connexion.sophy200583.workers.dev (préremplie à partir de la 0.5.1 ; avec une version plus ancienne, effacer le champ et la taper).
- Anciennes adresses ChatGPT Sites (version 0.2, plus utilisées par le S22) : https://boussole-famille.sophy20.chatgpt.site/#mobile et https://boussole-connexion.sophy20.chatgpt.site. Un Samsung associé à cette ancienne adresse n’apparaît pas dans le tableau de bord Cloudflare.
- L’APK est une version d’essai compilée, distribuée en installation privée. Elle n’est pas publiée sur Google Play.
- Les APK 0.2.0, 0.3.0, 0.4.0, 0.4.1, 0.4.2, 0.4.3, 0.4.4, 0.5.0, 0.5.1 et 0.6.0, 0.7.0, 0.7.1 et 0.7.2 restent fournis à côté de l’APK 0.7.3 ; ils ne sont ni modifiés ni remplacés. Les APK 0.5.1, 0.6.0, 0.7.0, 0.7.1, 0.7.2 et 0.7.3 (`outputs/Boussole-Android-0.7.3-essai.apk`) ne sont pas proposés au téléchargement depuis le tableau de bord : il se transfère à la main sur le Samsung.
- Sur le S22, seuls les essais décrits ci-dessus ont été faits ; la Tab S8 Ultra n’a pas encore été essayée. La compilation et les contrôles automatisés ne prouvent ni l’octroi des permissions ni le comportement des blocages et des limites sur ces modèles.

### Mise à jour vers la 0.7.3

1. Installer l’APK 0.7.3 **par-dessus** la 0.7.2, sans désinstaller (même certificat). Aucune nouvelle autorisation ; le rapport ne change pas.
2. Sur le Samsung, « Demander une actualisation », puis vérifier dans le tableau de bord que la version 0.7.3 est indiquée.

### Mise à jour vers la 0.7.2

1. Installer l’APK 0.7.2 **par-dessus** la 0.7.1, sans désinstaller (même certificat). Aucune nouvelle autorisation ; le rapport ne change pas.
2. Sur le Samsung, « Demander une actualisation », puis vérifier dans le tableau de bord que la version 0.7.2 est indiquée.

### Mise à jour vers la 0.7.1

1. Installer l’APK 0.7.1 **par-dessus** la 0.7.0, sans désinstaller (même certificat). Aucune nouvelle autorisation ; le rapport ne change pas.
2. Sur le Samsung, « Demander une actualisation », puis vérifier dans le tableau de bord que la version 0.7.1 est indiquée.
3. Le nouveau texte du tableau de bord (rubrique « Temps en plus ») demande une mise en ligne à part, avec l’accord du parent.

### Mise à jour vers la 0.7.0

1. **D’abord** mettre en ligne le tableau de bord 0.7 sur Cloudflare (accord du parent). Le tableau de bord en ligne (0.6) refuserait les rapports d’un Samsung 0.7.0 qui contiennent une demande ; l’APK 0.7.0 n’envoie ces champs que si le tableau de bord lui répond au nouveau format, mais l’ordre reste conseillé.
2. Installer l’APK 0.7.0 **par-dessus** la 0.6.0 (ou une version antérieure), sans la désinstaller (même certificat). Aucune nouvelle autorisation.
3. Sur le Samsung, « Demander une actualisation », puis vérifier dans le tableau de bord que la version 0.7.0 est indiquée et que la rubrique « Temps en plus » ne demande plus de mise à jour.
4. Essai : régler une durée courte (par exemple 5 minutes pour une application), l’atteindre, demander 15 min sur l’écran de pause, puis accorder dans le tableau de bord ; l’application doit se rouvrir après la synchronisation suivante, puis se remettre en pause à la fin du temps accordé.

### Mise à jour vers la 0.6.0

1. Le tableau de bord 0.6 est déjà en ligne : rien à mettre en ligne pour la 0.6.0.
2. Installer l’APK 0.6.0 **par-dessus** la version présente (0.4.x, 0.5.0 ou 0.5.1), sans la désinstaller (même certificat de développement). Si Boussole n’est plus associé, suivre l’étape 3 de la mise à jour vers la 0.5.1 ci-dessous.
3. Dans le tableau de bord, rubrique « Localisation de cet appareil » : activer la localisation et enregistrer. Sur le Samsung, « Demander une actualisation » pour recevoir la règle.
4. Sur le Samsung, carte « Localisation » de l’accueil : « Autoriser la localisation », choisir « Position exacte », puis « Toujours autoriser » sur la page Position de Boussole.
5. Après la synchronisation suivante, vérifier dans le tableau de bord la position, sa précision et son heure. La position peut dater : la synchronisation toutes les 15 minutes n’est pas garantie.

### Mise à jour vers la 0.5.1

1. Le tableau de bord 0.5 est déjà en ligne : rien à mettre en ligne pour la 0.5.1.
2. Installer l’APK 0.5.1 **par-dessus** la version présente (0.4.x ou 0.5.0), sans la désinstaller (même certificat de développement).
3. Si Boussole n’est pas (ou plus) associé : dans le tableau de bord, créer un code (valable 10 minutes) ; sur le Samsung, « Associer » : le champ d’adresse doit afficher `https://boussole-connexion.sophy200583.workers.dev` ; saisir le code.
4. Revoir ensuite les règles du Samsung dans le tableau de bord (durées, applications, plages), puis activer la protection contre la désinstallation (étape 4 de la mise à jour vers la 0.5.0 ci-dessous).

### Mise à jour vers la 0.5.0

1. **D’abord**, mettre en ligne le tableau de bord 0.5 (Cloudflare), avec l’accord du parent. Tant que ce n’est pas fait, ne pas installer l’APK 0.5.0 : ses synchronisations seraient refusées.
2. Installer l’APK 0.5.0 **par-dessus** la version présente (0.4.3 ou 0.4.4), sans la désinstaller (même certificat de développement : association, code parent et règles conservés en principe). La 0.5.0 contient aussi l’avertissement dix minutes avant de la 0.4.4.
3. Vérifier dans Paramètres > Accessibilité que Boussole est toujours activé, et que les notifications de Boussole sont autorisées.
4. Dans Boussole : « Accès et réglages parent » (code parent), puis « Protection contre la désinstallation » > « Activer la protection », et accepter l’écran Android « Activer l’application d’administration de l’appareil ». Si Android indique un **paramètre restreint**, ouvrir Paramètres > Applications > Boussole, menu à trois points, « Autoriser les paramètres restreints », puis recommencer.
5. Après une synchronisation, la carte du Samsung dans le tableau de bord doit afficher « Protection contre la désinstallation : activée ».

### Mise à jour vers la 0.4.4

Installer l’APK 0.4.4 **par-dessus** la 0.4.3, sans la désinstaller (même certificat de développement : association, code parent et règles conservés en principe). Rien à faire côté tableau de bord. Après l’installation, vérifier dans Paramètres > Accessibilité que Boussole est toujours activé, et dans Paramètres > Applications > Boussole > Notifications que les notifications sont autorisées (sinon seul le message à l’écran apparaît).

### Mise à jour vers la 0.4.3

Installer l’APK 0.4.3 **par-dessus** la 0.4.2, sans la désinstaller (même certificat de développement : association, code parent et règles conservés en principe). Rien à faire côté tableau de bord. Après l’installation, vérifier dans Paramètres > Accessibilité que Boussole est toujours activé.

### Mise à jour vers la 0.4.2

Installer l’APK 0.4.2 **par-dessus** la 0.4.1, sans la désinstaller (même certificat de développement : association, code parent et règles conservés en principe). Rien à faire côté tableau de bord. Après l’installation, vérifier dans Paramètres > Accessibilité que Boussole est toujours activé.

### Mise à jour vers la 0.4.1

Installer l’APK 0.4.1 **par-dessus** la 0.4.0, sans la désinstaller (même certificat de développement : association, code parent, règles et validation de la nouveauté 0.4 conservés en principe). Rien à faire côté tableau de bord. Après l’installation, vérifier dans Paramètres > Accessibilité que Boussole est toujours activé.

### Ordre de mise en service de la version 0.4

1. Déployer d’abord le tableau de bord parent 0.4 (fait sur Cloudflare le 23 novembre 2026). **L’ordre compte** : le format du rapport est strict, un tableau de bord resté en 0.3 refuse un rapport contenant la durée par application, et la synchronisation de l’appareil échoue alors jusqu’à la mise à jour du tableau de bord.
2. Installer ensuite l’APK 0.4.0 **par-dessus** la 0.3.0 (ou la 0.2.0), sans la désinstaller : même certificat de développement, association, code parent et règles conservés en principe. La mise à jour sur place reste à confirmer sur les Samsung.
3. Sur le Samsung, ouvrir Boussole : la carte « Nouveauté de la version 0.4 » explique ce qui sera transmis. La lire avec l’enfant, puis toucher « J’ai compris, activer ce détail ». Tant que ce bouton n’a pas été touché, l’application 0.4.0 envoie un rapport de même forme que la 0.3.0, sans durée par application.
4. Le tableau de bord 0.4 continue de servir les appareils restés en 0.3.0 ou 0.2.0 : leurs rapports, sans durée par application, restent acceptés, et l’onglet « Applis » indique alors que le détail est absent.

### Ordre de mise en service de la version 0.3 (rappel)

1. Publier d’abord le tableau de bord parent 0.3 (il continue de servir les appareils en 0.2.0 : une application antérieure à 0.3 reçoit toujours le format de règles `boussole-device-policy-v1`, sans limites horaires).
2. Installer ensuite l’APK 0.3.0 **par-dessus** la 0.2.0, sans la désinstaller. Les deux APK sont signés avec le même certificat de développement ; la mise à jour sur place reste à confirmer sur les Samsung.
3. Une application 0.3.0 reliée à un tableau de bord resté en 0.2 continue de fonctionner comme la 0.2.0 : elle ne reçoit simplement aucune limite horaire.

### Autre hébergement : Cloudflare (déployé le 21 novembre 2026)

Le tableau de bord parent (version 0.4 depuis le 23 novembre 2026, 0.3 auparavant) et le service de connexion sont **déployés sur le compte Cloudflare personnel du parent, mais pas encore utilisés** : Cloudflare Access protège le tableau de bord, le parent a confirmé que sa connexion l’ouvre et que le Galaxy S22 y est associé ; la tablette ne l’est pas encore. Les adresses ChatGPT Sites (version 0.2) restaient alors les seules réellement en service ; depuis, le S22 est passé sur Cloudflare (voir l’état de la 0.5.1 en haut de ce document). Le guide et l’avancement se trouvent dans `../cloudflare/LISEZ-MOI.md`.

- Nouvelle adresse du service de connexion, à saisir sur les Samsung au moment de la réassociation : `https://boussole-connexion.sophy200583.workers.dev` (elle change si le sous-domaine Cloudflare est modifié).
- Nouvelle adresse du tableau de bord parent : `https://boussole-famille.sophy200583.workers.dev`.

- Le passage à Cloudflare n’a demandé aucune modification de l’application Android : les APK 0.2.0, 0.3.0 et 0.4.0 y sont valables, les routes `/pair` et `/sync` sont les mêmes, aucune permission n’est ajoutée.
- Depuis le 23 novembre 2026, Cloudflare sert le tableau de bord 0.4, déployé à la demande du parent (Worker `boussole-famille` seul, version `19fc5e16-829f-4574-bb98-b862e0c3a1de`). Le service de connexion, Cloudflare Access, les secrets et la base n’ont pas été touchés ; aucune migration. Contrôlé en ligne juste après : sans connexion parent, pages, données et APK renvoient toujours vers la connexion Access, et le service de connexion répond toujours aux Samsung. L’affichage du tableau de bord 0.4 après connexion parent n’a pas été observé depuis l’ordinateur de développement.
- L’adresse du service de connexion se saisit au moment de l’association et accepte toute adresse HTTPS. Jusqu’à la 0.5.0, le champ est prérempli avec l’adresse `…chatgpt.site` : il faut la remplacer à la main. À partir de la 0.5.1, il est prérempli avec l’adresse Cloudflare.
- Un appareil déjà associé devra être dissocié (« Retirer cette association », qui efface les règles locales) puis réassocié avec la nouvelle adresse et un nouveau code. Les données déjà reçues restent sur l’ancien site ; elles ne sont pas transférées.
- Une fois Cloudflare Access activé, l’APK servi par le tableau de bord n’est plus téléchargeable sans connexion parent : ne pas se connecter à l’espace parent depuis le Samsung de l’enfant, transférer le fichier autrement.
- Vérifié en ligne le 21 novembre 2026 : sans connexion, tout le tableau de bord (APK compris) renvoie vers la page de connexion Access ; le service de connexion ne relaie que `/pair` et `/sync` et atteint toujours le tableau de bord ; avant l’activation d’Access, les APK 0.2.0 et 0.3.0 servis étaient identiques aux fichiers locaux. Confirmé par le parent : sa connexion par Access ouvre le tableau de bord ; le Galaxy S22 est associé. Contrôlé dans la base en ligne : une première synchronisation réelle du S22 (0.3.0) est arrivée et la révision de règles a été reçue ; l’appareil déclarait alors l’accès aux statistiques d’utilisation et l’accessibilité non accordés, donc aucune durée mesurée et aucun blocage appliqué. Une deuxième synchronisation, vingt minutes plus tard (21 novembre 2026, 17 h 16, heure de Paris), déclare les deux accès accordés et transmet la liste des applications installées (42) ; le parent ne voyait pourtant « toujours rien » : l’activité Android n’apparaît que dans l’onglet « Android & iPhone », sous « Consulter l’activité reçue », et la 0.3.0 n’envoie pas de durée par application (seulement le total YouTube sur sept jours, les appels et SMS si autorisés, et le temps d’écran du jour lorsque les limites horaires sont activées). Non confirmé : l’application réelle des règles (blocage, pause, limites), et le caractère automatique de cette deuxième synchronisation (demande manuelle ou cycle périodique, la base ne le distingue pas).

## Fonctions implémentées

- Association d’un appareil au profil choisi par le parent, avec un code valable dix minutes. Le profil provient du compte parent.
- Synchronisation automatique demandée à Android toutes les quinze minutes, lorsque le réseau le permet. Le déclenchement peut être retardé par Android, Samsung, la veille et l’économie d’énergie. « Demander une actualisation » crée une demande d’exécution ; ce bouton ne garantit pas un transfert immédiat.
- Rapports des appels téléphoniques **émis** et des SMS reçus/envoyés encore accessibles : trente derniers jours, au maximum 1 000 entrées par catégorie. Permissions manquantes et troncatures signalées.
- Temps d’utilisation au premier plan de YouTube/YouTube Kids sur sept jours, si l’accès aux statistiques est accordé. Il ne s’agit pas de l’historique des vidéos.
- **Temps en plus (0.7.0)** : demande de l’enfant depuis l’écran de pause, réponse du parent dans le tableau de bord, décrite ci-dessous.
- **Localisation (0.6.0)** : dernière position seulement, si le parent l’active et que l’enfant l’autorise, décrite ci-dessous.
- **Durée par application (0.4.0)** : durée au premier plan de chaque application, jour par jour sur sept jours, décrite ci-dessous. Nom de l’application et durée seulement.
- Inventaire des applications lançables, après exclusion des applications essentielles, pour choisir les blocages et les limites dans l’espace parent.
- Réception d’une politique versionnée d’appels, d’applications et, depuis la 0.3.0, de limites horaires. Une politique invalide ou plus ancienne ne remplace pas la dernière politique valide.
- Blocage de numéros complets via les rôles Android de filtrage entrant et de redirection sortante. Les décisions d’appel sont locales et ne dépendent pas d’une requête réseau au moment de l’appel. Les urgences sont préservées.
- Retour à l’accueil et écran explicatif lors de l’ouverture d’une application bloquée, si le service d’accessibilité visible est autorisé. Seul le package de l’application est observé, sans lire le contenu de l’écran.
- **Limites horaires (0.3.0)**, décrites ci-dessous.
- Code parent local indépendant du code de déverrouillage de l’enfant : six à soixante-quatre chiffres, attente de cinq minutes après cinq erreurs.
- Pause des transferts, retrait local de l’association et conservation de copies chiffrées facultatives. Les exports manuels ne sont plus nécessaires au fonctionnement automatique.

## Temps en plus (0.7.0)

### Ce que l’enfant voit

- L’écran de pause affiche une rubrique « Temps en plus » seulement si la pause vient d’une plage horaire, de la durée du jour ou de la durée d’une application, si le tableau de bord gère le temps en plus (règles au format v4) et si les transferts ne sont pas en pause. Rien n’est proposé pour la pause immédiate du parent ni pour une application bloquée.
- Trois boutons : 15 min, 30 min, 1 h. Une note indique ce qui est transmis au parent.
- Après l’envoi : « demande en attente », bouton « Vérifier la réponse ». Tant que l’écran reste ouvert, la réponse est vérifiée toutes les 10 secondes et une synchronisation est demandée au plus une fois par minute, pendant 10 minutes.
- Accord : « Temps en plus accordé … jusqu’à HH:MM », boutons « Ouvrir <application> » et « Retourner à l’accueil ». Dix minutes avant la fin, l’avertissement habituel annonce la fin du temps en plus.
- 0.7.3 : après une demande de temps en plus, réponse cherchée une fois par minute pendant 30 minutes, même écran de pause fermé ; synchronisation immédiate lancée sous 10 secondes au plus.
- 0.7.2 : l’écran de pause s’ouvre directement par-dessus l’application arrêtée ; une application revenue moins de 1,5 s après son arrêt est revérifiée ; le journal local note l’affichage et la fermeture de l’écran de pause.
- 0.7.1 : à la réception de l’accord, notification « Temps en plus accordé : N min » (si les notifications sont autorisées), retirée à la fin du temps accordé ; l’écran de pause rouvert ou relancé dans les 10 minutes qui suivent l’accord l’annonce aussi.
- 0.7.1 : juste après son ouverture, l’écran de pause garde pendant 15 secondes la raison transmise (plage horaire, durée du jour, durée d’une application), revérifiée toutes les 2 secondes, sauf temps en plus en cours. Avant, il pouvait se refermer aussitôt au moment exact où la limite était atteinte.
- Refus : message de refus ; nouvelle demande possible quinze minutes après (heure affichée). Une seule demande en attente à la fois ; une demande sans réponse expire après trois heures.
- La carte « Un suivi visible » de l’accueil mentionne la demande de temps en plus et ce qu’elle transmet.

### Ce que le parent voit

- Dans la fiche de l’appareil, une demande en attente s’affiche tout en haut (encadré « Demande de temps en plus ») avec la durée, la raison, le nom de l’application et l’heure : boutons « Accorder <durée demandée> » ou « Refuser ».
- Rubrique « Temps en plus » : temps en cours (heure de fin selon le Samsung), dernière réponse, et « Donner du temps en plus maintenant » sans attendre de demande (boutons 15 min, 30 min, 1 h ; le serveur accepte 5 minutes à 4 heures). Un tel accord répond aussi à une demande en attente. Depuis le site 0.7.1, la rubrique rappelle qu’une demande attend et renvoie vers l’encadré du haut de la fiche.
- Pas de notification sur le téléphone du parent : la demande apparaît sur la page, actualisée toutes les 30 secondes, une fois le Samsung synchronisé.
- Si le Samsung a une version antérieure à 0.7.0, la rubrique demande d’installer la 0.7.0 et le serveur refuse la réponse.

### Ce qui est transmis (contrat Android ↔ tableau de bord)

- Règles reçues par une application 0.7.0 : format `boussole-device-policy-v4` = format v3 + clé `extraTime` toujours présente : `null`, ou `{id, decision ("granted" | "refused"), minutes, requestId, decidedAt}` (5 clés exactement ; accord : 5 à 240 minutes ; refus : 0 minute et `requestId` obligatoire). Une valeur invalide rend toute la règle invalide (la précédente reste active). Les versions 0.6.0 et antérieures continuent de recevoir v3, v2 ou v1, sans cette clé.
- Rapport de l’appareil, seulement si les dernières règles reçues sont v4 : `timeRequest` = `{id, minutes, reason ("schedule" | "daily" | "app"), appLabel (facultatif), requestedAt}` tant qu’une demande attend (moins de 3 h), et `extraTimeUntil` = fin du temps en plus en cours (heure du Samsung).
- Réponse du parent : action `extraTime` sur `/api/devices` (connexion parent Cloudflare Access), enregistrée comme nouvelle révision des règles ; un enregistrement ordinaire des règles conserve la dernière réponse.
- Le Samsung applique chaque réponse une seule fois (par son `id`). L’âge de la décision est calculé avec l’heure du serveur renvoyée à la synchronisation (`serverTime`) : un accord de plus de trois heures est ignoré. La fenêtre commence à la réception sur le Samsung et remplace un temps en plus en cours.

### Limites connues du temps en plus

- Le délai de réponse dépend de la synchronisation, qui n’est pas garantie toutes les quinze minutes ; l’écran de pause ouvert accélère seulement la vérification.
- Le parent ne peut pas arrêter un temps en plus déjà commencé (seule la pause immédiate reste possible).
- Le temps en plus ne lève ni la pause immédiate ni les applications bloquées, et ne change pas les blocages d’appels.
- Si l’heure du Samsung recule avant le début du temps accordé, le temps en plus s’arrête (pas de prolongation par changement d’heure).
- Le journal des vérifications du Samsung indique la raison de la pause, sans préciser « fin du temps en plus ».
- Essai demande → accord réussi le 7 décembre 2026 sur le Galaxy S22 (0.7.0). Corrections 0.7.1 non encore essayées sur appareil réel ; refus non essayé.

## Localisation (0.6.0)

### Ce que l’enfant voit

- Tant que le parent n’a pas activé la localisation : une carte « Localisation » indique que la position n’est ni lue ni transmise. Aucune autorisation n’est demandée.
- Une fois activée : la carte explique ce qui est transmis (dernière position seule, environ toutes les 15 minutes sans garantie, pas d’historique, pas de suivi en direct, pas d’adresse), l’état de l’autorisation et la dernière position lue. Un bouton guide l’étape suivante : « Autoriser la localisation », « Activer la localisation du téléphone », « Autoriser « Toujours » » ou « Gérer l’accès à la position ».
- Avant chaque demande Android, un message explique ce qui va se passer. Refuser est possible ; le parent voit alors « autorisation refusée ».
- Le texte « Un suivi visible », la carte « Localisation » des explications et le consentement d’association mentionnent la position.
- Espace parent sur le Samsung : ligne « Position · … » dans les autorisations de l’appareil.

### Ce qui est transmis (contrat Android ↔ tableau de bord)

Seulement si la dernière règle valide est au format `boussole-device-policy-v3` avec `location.enabled = true` (le tableau de bord n’envoie ce format qu’aux applications 0.6 et suivantes). Le rapport porte alors `status.location` : `state` (`ok`, `off`, `denied`, `background`, `unavailable`) et, ensemble ou pas du tout, `latitude`, `longitude` (arrondies à 5 décimales, environ un mètre), `accuracyMeters` (entier, plafonné à 100 000) et `capturedAt` (heure de la mesure, en millisecondes). « ok » sans position devient « unavailable ». Une position hors bornes n’est jamais envoyée.

- `denied` : ni position exacte ni approximative autorisée ; `off` : localisation du téléphone coupée ; `background` : autorisée seulement pendant l’utilisation (pas « Toujours ») ; `unavailable` : tout est autorisé mais Android n’a donné aucune position.
- Lecture : Android 11 et plus demande une position actuelle (fournisseur fusionné, sinon réseau, sinon GPS), attendue au plus 15 secondes dans la tâche de synchronisation ; à défaut, et sous Android 10, la dernière position connue d’Android. Une position simulée par une application est ignorée. Aucun service Google Play n’est utilisé.
- Une seule position est gardée sur le téléphone (stockage chiffré des règles), pour l’afficher et la renvoyer si Android n’en donne pas de nouvelle. Elle est effacée quand le parent désactive la localisation, au retrait de l’association et avec les données de l’application.
- Pendant le retrait de la protection contre la désinstallation, la synchronisation envoyée ne fait pas de nouvelle mesure (dernière position connue seulement), pour rester rapide.

### Limites connues de la localisation

- Ce n’est ni un suivi en direct ni un historique : le parent voit la dernière position reçue et son heure. Pas de zones, pas d’alertes d’arrivée ou de départ, pas d’adresse calculée par Boussole.
- La position peut dater (veille Android ou Samsung, économie d’énergie, pas de réseau) ou être imprécise (intérieur, Wi-Fi seul, position approximative choisie).
- Sans « Toujours autoriser », Android ne donne pas la position quand Boussole est fermée : l’état « background » est alors transmis.
- L’enfant peut retirer l’autorisation ou couper la localisation à tout moment ; Boussole le signale, il ne le contourne pas.
- Pas encore essayée sur le Galaxy S22 ni sur la Tab S8 Ultra.

## Protection contre la désinstallation (0.5.0)

### Sur le Samsung

- La carte « Protection contre la désinstallation » se trouve dans « Accès et réglages parent », donc derrière le code parent. Elle indique l’état (activée, non activée, retirée avec la date) et propose « Activer la protection », « Désactiver la protection » ou, après un retrait, « Ne plus signaler ce retrait ».
- L’activation passe par l’écran officiel d’Android, qui explique la demande. Le fichier `res/xml/device_admin.xml` ne déclare **aucune politique** : Boussole ne peut ni verrouiller, ni effacer, ni imposer un mot de passe, ni rien lire de plus.
- Tant que la protection est active, Android refuse de désinstaller Boussole et demande d’abord de la retirer (Paramètres > Sécurité et confidentialité > Autres paramètres de sécurité > Applications d’administration de l’appareil, selon One UI). Au moment du retrait, Android affiche le message de Boussole : « Le parent a activé cette protection. Si vous la retirez, Boussole pourra être désinstallée et le parent en sera informé à la prochaine synchronisation. »
- Si la protection est retirée sans passer par le code parent, Boussole note l’heure, tente aussitôt une synchronisation (8 secondes au plus) et demande une synchronisation Android en secours.
- « Désactiver la protection » depuis les réglages parent n’est pas signalé comme un retrait : le tableau de bord affiche « non activée ».
- La page « Comprendre les limites » et l’accueil de l’application expliquent cette protection à l’enfant, et indiquent que son état est transmis au parent.

### Dans le tableau de bord

- La carte de chaque Samsung associé affiche « Protection contre la désinstallation : activée / retirée sur le Samsung / non activée », ou « disponible à partir de la version 0.5 » pour une application plus ancienne.
- Des alertes apparaissent en haut de la carte : aucune nouvelle depuis **4 h** (orange) puis **24 h** (rouge) ; protection retirée (rouge) ; accessibilité désactivée alors que des applications bloquées, des limites horaires ou une pause sont en place (orange) ; statistiques d’usage refusées alors que des durées sont réglées (orange). Elles sont calculées par `deviceWarnings()` dans `lib/device-model.ts`.

### Limites connues de la protection

- Elle **ralentit** la désinstallation et la **signale** ; elle ne l’empêche pas. Le retrait reste possible dans les paramètres Android, comme Android l’exige, et Boussole ne le cache pas.
- Elle n’empêche ni le mode sans échec, ni la réinitialisation du téléphone, ni l’arrêt forcé, ni le retrait de l’accessibilité ou des notifications.
- Le signalement n’est pas garanti : sans réseau, ou si Boussole est désinstallée juste après le retrait, l’état « retirée » peut ne jamais arriver. C’est alors l’alerte de **silence** (4 h puis 24 h) qui avertit le parent.
- Le silence ne dit pas pourquoi l’appareil ne répond plus : téléphone éteint, sans réseau, en veille prolongée, notifications coupées, synchronisation en pause ou Boussole désinstallée. Une nuit sans synchronisation peut déclencher l’alerte orange. La synchronisation toutes les quinze minutes n’est pas garantie par Android.
- Les alertes ne sont visibles qu’à l’ouverture du tableau de bord : **aucun e-mail ni notification n’est envoyé au parent**.
- Les « paramètres restreints » d’Android 15/16 et l’emplacement exact du réglage sous One UI 8 restent à vérifier sur le S22 et la Tab S8 Ultra.

## Durée par application (0.4.0)

### Ce que le parent voit

Dans l’espace parent, onglet « Android & iPhone », « Consulter l’activité reçue », un onglet **« Applis »** s’ouvre en premier lorsque le rapport contient ce détail :

- un bouton par jour (aujourd’hui et les six jours précédents, dans le fuseau de l’appareil) et un bouton « Les 7 jours », chacun avec le total des applications listées ;
- pour la période choisie, la liste des applications classées par durée, avec une barre proportionnelle ;
- un rappel des limites de la mesure, affiché sous la liste.

Le jour en cours s’arrête à l’heure du dernier rapport reçu : la page n’est pas mise à jour en continu.

### Ce que l’enfant voit, et ce qui déclenche l’envoi

- Sur un appareil déjà associé, l’accueil de Boussole affiche une carte **« Nouveauté de la version 0.4 »** qui décrit la donnée transmise. Le détail par application n’est collecté et envoyé qu’après un appui sur **« J’ai compris, activer ce détail »**, à faire parent et enfant ensemble. Sans cet appui, rien ne change par rapport à la 0.3.0.
- Pour une nouvelle association, le texte de consentement mentionne la « durée d’utilisation de chaque application » : l’association vaut alors information, sans carte supplémentaire.
- La carte « Un suivi visible » de l’accueil indique si ce détail est transmis ou non. « Ce que fait cette version » contient une carte « Durée par application ».
- Dans « Rapports » (copie locale), un onglet « Applis » montre à l’enfant et au parent exactement ce qui est transmis : une carte par jour, avec le nom et la durée de chaque application.
- Retirer l’accès aux statistiques d’utilisation dans les réglages Android arrête cette transmission dès le rapport suivant.

### Ce qui est transmis (contrat Android ↔ tableau de bord)

Le rapport reste au format `boussole-android-v1`. Le bloc `usage` reçoit deux champs **facultatifs, toujours présents ensemble** :

- `appsDay` : date locale de l’appareil au moment du rapport (`AAAA-MM-JJ`) ;
- `apps` : au plus 350 lignes (50 applications × 7 jours), chacune de la forme `{ packageName, label, day, foregroundMs }`.

Règles vérifiées des deux côtés, tout écart faisant rejeter le rapport entier : aucun autre champ dans une ligne ; libellé de 1 à 100 caractères ; un seul couple application-jour ; `day` compris entre `appsDay` et les six jours précédents ; durée d’une minute à vingt-quatre heures ; `appsDay` à deux jours au plus de la date du rapport ; liste vide si l’accès aux statistiques d’utilisation n’est pas accordé. Un rapport sans ces deux champs reste valide (applications 0.2.0 et 0.3.0, ou nouveauté pas encore validée). Aucune migration de base n’a été nécessaire : le détail est rangé dans le rapport chiffré déjà stocké.

### Limites connues de la durée par application

- **Ce sont des estimations d’Android** (temps au premier plan, écran allumé), plutôt basses que hautes ; elles peuvent différer de « Bien-être numérique ».
- Ne sont listées que les applications ayant une icône de lancement et utilisées **au moins une minute** dans la journée, **50 au plus par jour**. Boussole et l’écran d’accueil ne sont pas comptés. Le total affiché est celui des applications listées, pas un temps d’écran exhaustif.
- En écran partagé ou en fenêtre pop-up, une seule application est comptée à la fois.
- Android ne conserve le détail des événements que quelques jours : les jours les plus anciens peuvent être incomplets ou vides, en particulier juste après l’activation.
- Un intervalle dont le début ou la fin est inconnu (redémarrage brutal, événements déjà effacés) n’est pas compté.
- L’horloge et le fuseau de l’appareil font foi pour le découpage en jours.
- **Aucune information sur ce qui est fait dans les applications** : ni pages, ni vidéos, ni recherches, ni messages. La durée YouTube n’est toujours pas un historique des vidéos.
- La mise à jour dépend de la synchronisation, demandée à Android toutes les quinze minutes sans garantie de délai.
- Non essayé sur appareil réel au 23 novembre 2026.

## Limites horaires (0.3.0)

### Ce que le parent règle

Dans l’espace parent, par appareil :

- **Pause temporaire** de l’appareil pour une durée choisie (de 1 minute à 23 h 59). Elle se termine seule et fonctionne même si les autres limites sont désactivées.
- **Plages autorisées** : jusqu’à quatre plages par jour de la semaine. Un jour sans plage n’a pas de restriction horaire. Une plage ne traverse pas minuit : pour une soirée prolongée, créer une plage jusqu’à 24:00 et une autre le lendemain à partir de 00:00.
- **Durée quotidienne** par jour de la semaine, de 0 minute à « sans limite ». Depuis le 24 novembre 2026, le tableau de bord la fait saisir à la minute près (heures + minutes, jusqu’à 23 h 59) au lieu d’une liste fixe ; 0 h 00 signifie « aucun temps ce jour-là ». Le format des règles et l’application Android sont inchangés : ils acceptaient déjà toute valeur entière.
  - Attention : les durées de « Chaque jour, sa durée » (profil de l’enfant) ne valent que pour les navigateurs équipés de l’extension. Chaque Samsung a ses propres limites, désactivées par défaut. Depuis le 23 novembre 2026, le bouton « Reprendre ces durées » (onglet « Android & iPhone », « Régler le temps d’écran de cet appareil ») recopie les durées du profil sur ce Samsung et active ses limites horaires ; il faut ensuite « Enregistrer les règles ». Plages, règles par application et pause ne changent pas. Chaque appareil compte son propre temps : les durées ne s’additionnent pas entre le téléphone et la tablette.
- **Durée par application** (jusqu’à 50 applications), choisie dans l’inventaire reçu de l’appareil ; durée saisie à la minute près, de 1 minute à 23 h 59.
- **Applications toujours autorisées** (jusqu’à 50) : elles échappent à la pause, aux plages et aux durées, et leur temps n’est pas compté dans la durée du jour.
- **Fuseau horaire** des règles. Les jours, minuit et les plages sont évalués dans ce fuseau, pas dans celui que l’enfant choisirait sur l’appareil. Le tableau de bord affiche le fuseau déclaré par le Samsung et propose de l’utiliser.

### Ce que l’enfant voit

- Une page « Temps d’écran » dans Boussole, accessible sans code parent : règles reçues, pause en cours, horaires et durée prévus aujourd’hui, temps déjà compté, et accès Android manquants. Elle indique aussi que les durées sont des estimations d’Android.
- Quand une limite s’applique, l’application est renvoyée à l’accueil et un écran explique la raison exacte : « Pause demandée par votre parent », « En dehors des horaires prévus », « Temps d’écran du jour terminé » ou « Durée de cette application terminée ». L’écran rappelle que le téléphone, les appels d’urgence et les réglages restent disponibles.
- La description du service d’accessibilité Android mentionne les limites horaires.

### Règle reçue et règle réellement active

Le tableau de bord sépare trois informations, qui ne se déduisent pas l’une de l’autre :

1. la règle **enregistrée** dans le compte parent (« Enregistrées · pas encore reçues par le Samsung ») ;
2. la révision **reçue** par l’appareil, confirmée lors d’une synchronisation ultérieure. Après réception de nouvelles règles, l’application demande à Android un passage supplémentaire quelques secondes plus tard pour accuser réception ; Android peut le retarder ;
3. l’état **déclaré par l’application** : `active` (accessibilité et, si nécessaire, accès d’usage disponibles), `partial` (pause et plages appliquées, durées non mesurables faute d’accès aux statistiques d’utilisation), `inactive` (accessibilité désactivée : rien n’est appliqué) ou `off` (aucune limite en vigueur).

L’état déclaré date de la dernière synchronisation. Il ne prouve pas qu’un blocage a effectivement eu lieu : seul un essai sur l’appareil le montre.

### Fonctionnement hors ligne

Les règles sont enregistrées sur l’appareil et les décisions sont locales : pause, plages et durées continuent de s’appliquer sans réseau, y compris sur la tablette Wi-Fi hors connexion. En revanche, une nouvelle règle, une levée de pause ou un allongement de durée décidés par le parent n’arrivent qu’à la prochaine synchronisation réussie. Une pause programmée se termine à l’heure prévue même sans réseau.

### Limites connues des limites horaires

- **Elles reposent sur le service d’accessibilité**, que l’enfant peut désactiver dans les réglages Android. Le tableau de bord l’indique alors (« Reçues · non appliquées ») à la synchronisation suivante, pas avant.
- **Les durées sont des estimations** tirées des statistiques d’utilisation d’Android. Sans cet accès, les durées ne sont pas appliquées ; la pause, les plages et un jour à 0 minute le restent.
- **Une durée inconnue ne bloque jamais** : avant le premier déverrouillage après un redémarrage, ou si Android ne fournit pas les événements, les limites de durée ne s’appliquent pas.
- **L’horloge de l’appareil fait foi.** Un enfant qui change la date ou l’heure du Samsung peut décaler les plages, la fin de la pause et le compteur du jour. Le changement de fuseau, lui, est sans effet sur les règles.
- **Écran partagé et fenêtre pop-up** : une seule application est considérée comme « en cours » ; le temps compté et le blocage peuvent être incomplets.
- La vérification pendant l’utilisation d’une application a lieu environ toutes les trente secondes : un dépassement de cet ordre est normal. Depuis la 0.4.1, elle porte sur l’application qu’Android déclare ouverte ; sans accès aux statistiques d’utilisation, elle porte, comme avant, sur la dernière fenêtre vue. Depuis la 0.4.2, quand Android n’a pas encore publié l’ouverture de l’application affichée, la vérification porte sur l’application vue par le service d’accessibilité et son temps est compté depuis qu’elle est affichée. Ce temps provisoire peut être sous-estimé : il repart du dernier événement d’usage (déverrouillage, par exemple) jusqu’à la relecture complète des dix minutes, qui rétablit le compte d’Android. Un arrêt pendant une vidéo peut donc survenir une minute environ après la limite. Android peut retarder ou suspendre ce minuteur (économie d’énergie, service d’accessibilité arrêté par le système) : le délai n’est pas garanti. La carte « Dernières vérifications » permet de constater sur l’appareil si les vérifications ont lieu.
- **Fenêtre flottante (image dans l’image, 0.4.3)** : elle est déduite des statistiques d’utilisation (application mise en pause sans être arrêtée depuis quinze secondes) ; du temps peut donc être compté à une application restée derrière une fenêtre transparente ou une boîte de dialogue. Une seule fenêtre flottante est suivie. La commande « pause » vise le lecteur actif de l’appareil : une musique d’une application autorisée peut être mise en pause par erreur, et un son d’une autre application peut déclencher la fermeture de la fenêtre bloquée. Android ne permet pas de fermer directement la fenêtre d’une autre application : elle est ramenée en plein écran puis arrêtée, ce qui l’affiche brièvement. Le comportement écran éteint (Android peut alors arrêter l’application) n’est pas vérifié. Désactiver l’image dans l’image pour l’application concernée dans les Paramètres reste la solution la plus sûre.
- **Avertissement dix minutes avant (0.4.4)** : pour une durée, l’heure annoncée est une estimation qui suppose que l’application reste utilisée sans interruption ; si l’enfant change d’application ou s’arrête, l’arrêt réel vient plus tard. Il n’y a pas d’avertissement si le temps compté rattrape d’un coup la limite (relecture complète des dix minutes, par exemple) ni si aucune vérification n’a lieu dans les dix dernières minutes (minuteur retardé par Android, écran éteint). Si le parent change une limite après l’avertissement, le même arrêt n’est pas annoncé une seconde fois ce jour-là. Une pause décidée par le parent n’est pas annoncée. Minuit n’est annoncé que si le lendemain est à 0 minute ou commence hors plage. Sans accès aux statistiques d’utilisation, seules la fin de plage et minuit sont annoncées. Le message à l’écran peut être masqué par certains réglages Samsung ; la notification dépend de l’autorisation donnée à Boussole. La ligne « avertissement » du journal disparaît après six vérifications (trois minutes environ pendant l’utilisation).
- Ne sont **jamais limités** : téléphone et appels d’urgence, réglages Android, écran d’accueil, composants de sécurité reconnus, claviers, horloge/alarmes et Boussole. Les applications sans icône de lanceur ne sont pas limitées.
- L’application SMS et les contacts sont concernés par la pause et les plages, sauf si le parent les place dans « toujours autorisées ».
- Si le Samsung ne connaît pas le fuseau horaire choisi, il refuse la règle entière et conserve la précédente.
- Une application restée ouverte sans aucun événement pendant plus de trois heures avant minuit peut ne pas être comptée jusqu’à son prochain événement ; après un arrêt brutal de l’appareil, l’intervalle en cours est abandonné.
- Le délai entre l’enregistrement d’une règle et son application dépend de la synchronisation ; il n’est pas garanti.
- La désinstallation, l’arrêt forcé ou le retrait des accès restent possibles. Boussole ne prétend pas les empêcher.

## Couverture et limites

Cette version n’est pas un équivalent complet de Qustodio. Elle n’implémente qu’une dernière position (depuis la 0.6.0, sans historique ni suivi en direct), ni zones ni alertes de lieu, ni filtrage Web/VPN, ni blocage des SMS, ni rapports détaillés au-delà de la durée par application (pas de sites visités, de recherches, d’alertes ni de synthèse hebdomadaire). Elle ne lit pas toutes les messageries : WhatsApp, Signal, Snapchat, Instagram, iMessage et les conversations RCS/MMS ne constituent pas un flux SMS universel accessible à l’application. Elle ne récupère ni titres de vidéos ni recherches YouTube, ni contenu effacé avant une collecte. Les limites horaires existent depuis la 0.3.0 et la durée par application depuis la 0.4.0, mais elles n’ont pas été essayées sur appareil réel.

Les permissions SMS et journal d’appels sont restreintes par Android et l’installateur. Une installation privée ne garantit pas leur octroi. Un accès refusé reste indisponible ; il n’est pas contourné. Sur la Tab Wi-Fi, il est normal de ne pas avoir de journal cellulaire ou de SMS accessibles.

Le filtrage entrant des contacts enregistrés nécessite `READ_CONTACTS`. Les appels Internet, certains appels masqués ou avec passerelle, et les appels non transmis par Android aux services ne sont pas couverts. La liste ne garantit pas la suppression des messages vocaux.

Le service d’accessibilité est révocable et ne suspend pas les applications au niveau système. Le composeur, les urgences, les lanceurs, les réglages Android, les composants de sécurité reconnus et Boussole sont exclus des blocages. La désinstallation, l’arrêt forcé ou le retrait des accès restent possibles. Depuis la 0.5.0, la protection contre la désinstallation, si le parent l’active, oblige seulement à la retirer d’abord, et ce retrait est signalé au parent quand le réseau le permet. Le PIN protège les réglages Boussole ; il ne protège pas le système Android contre leur révocation.

Les versions 0.3.0 et 0.4.0 ne demandent aucune permission Android supplémentaire par rapport à la 0.2.0. La durée par application utilise l’accès aux statistiques d’utilisation déjà prévu pour le temps YouTube et les limites horaires.

## Installation et association

1. Sur l’iPhone parent, ouvrir l’espace parent dans Safari, se connecter au compte privé et sélectionner le bon enfant. Générer un code d’association pour l’appareil concerné ; il expire après dix minutes.
2. Sur le Samsung de cet enfant, ouvrir l’APK 0.4.0 fourni. Si Android demande l’autorisation d’installation depuis l’application de fichiers utilisée, suivre le dialogue normal du système. Ne pas désinstaller une ancienne version pour forcer une mise à jour : cela peut supprimer ses clés et copies locales. Un appareil déjà associé en 0.2.0 ou 0.3.0 reste associé après la mise à jour ; il n’y a pas de nouveau code à saisir, mais la carte « Nouveauté de la version 0.4 » doit être validée sur l’appareil pour que la durée par application soit transmise.
3. Ouvrir Boussole, puis « Associer avec le code du parent ». Créer le code parent Boussole, distinct du code de l’enfant, et le confirmer.
4. Autoriser les notifications. Elles rendent le suivi visible ; leur refus ou la désactivation du canal suspend les transferts automatiques.
5. Dans « Associer au compte parent », saisir l’URL de connexion ci-dessus et le code créé sur l’iPhone. Expliquer à l’enfant les données et règles concernées, cocher l’activation explicite, puis toucher « Associer ».
6. Ouvrir « Accès et réglages parent », puis « Données et autorisations ». Autoriser séparément les catégories voulues : appels émis, SMS et usage. Vérifier chaque état affiché. Si un accès est refusé, cette catégorie n’est pas collectée. L’accès aux statistiques d’utilisation sert à la fois au temps YouTube, à la durée par application et aux durées des limites horaires.
7. Dans « Blocage des appels et applications », attribuer à Boussole les rôles « Appels sortants » et « Appels entrants » voulus. L’accès « Contacts » est nécessaire au filtrage entrant des numéros déjà enregistrés. Pour les applications et les limites horaires, lire l’explication puis ouvrir les réglages d’« Accessibilité » et autoriser Boussole si souhaité. Sur le Galaxy S22 (Android 16), la ligne Boussole est apparue grisée dans « Applications installées » (observé par le parent le 21 novembre 2026) : c’est la protection Android « paramètre restreint » des applications installées hors Play Store. Toucher une fois la ligne grisée, puis ouvrir Paramètres > Applications > Boussole > trois points > « Autoriser les paramètres restreints », confirmer avec le code du téléphone et revenir activer Boussole dans l’accessibilité. Ce geste est celui prévu par Android et reste à la main du parent ; le libellé exact sur One UI 8 n’a pas été relevé.
8. Revenir dans Safari parent pour choisir les règles. Elles seront reçues lors d’une prochaine synchronisation. La révision reçue et les autorisations Android sont deux informations différentes : une règle reçue sans rôle, accessibilité ou permission adéquate n’est pas un blocage effectif.
9. Répéter l’association pour l’autre Samsung, avec son propre profil et son propre code d’association. Ne pas attendre des appels/SMS cellulaires de la tablette Wi-Fi.

Le code parent est conservé localement sous forme d’empreinte dérivée ; il n’est pas le mot de passe du compte parent. Le menu « Changer le code parent » permet de le modifier depuis les réglages parent. Aucune récupération automatique d’un PIN oublié n’est proposée dans cette version.

## Pause, révocation et retrait

- « Mettre la synchronisation en pause » arrête les prochains transferts et conserve les règles locales, limites horaires comprises. Un envoi déjà engagé peut avoir été reçu. « Réactiver la synchronisation » redemande une exécution et exige des notifications autorisées. Cette pause des transferts n’est pas la « pause de l’appareil » réglée par le parent.
- Dans l’espace parent, onglet « Android & iPhone », le bouton « Supprimer cet appareil » (en haut de la carte de l’appareil, avec confirmation) retire l’appareil de la liste et **efface définitivement l’activité reçue de cet appareil** (rapports et fichiers stockés) ; l’activité des autres appareils n’est pas touchée. L’appareil ne peut plus envoyer de rapport ni recevoir de règles : lors de la prochaine tentative, l’application suspend la synchronisation. Pour le suivre à nouveau, il faut un nouveau code d’association. **Les dernières règles locales restent en place**, limites horaires comprises : la suppression distante ne les efface pas et ne désinstalle pas l’application. (Depuis le 23 novembre 2026, ce bouton remplace « Retirer l’association », qui ne faisait que bloquer l’appareil sans le retirer de la liste.)
- Les codes d’association créés mais jamais utilisés sont listés dans « Codes d’association non utilisés », avec leur échéance (« Code en attente » ou « Code expiré ») ; « Annuler ce code » ou « Supprimer » les efface. Un code supprimé ne peut plus servir.
- Un profil enfant ajouté par erreur se supprime avec « Supprimer le profil de … », en bas de l’onglet « Android & iPhone » (ou dans « Réglages »), avec confirmation : le profil, ses règles, ses rapports, ses Samsung associés et l’activité reçue d’eux sont effacés. Les règles déjà reçues restent actives sur les Samsung jusqu’à leur retrait sur place.
- Pour désactiver aussi les règles locales, ouvrir Boussole sur le Samsung, saisir le PIN parent puis choisir « Retirer cette association ». Les blocages et les limites horaires locales sont effacés. Le PIN et les copies locales restent présents ; les rôles Android ne sont pas changés. Les rapports déjà reçus dans le compte parent ne sont pas effacés (seul « Supprimer cet appareil » dans l’espace parent les efface).
- « Réinitialiser une connexion incomplète » retire une connexion locale endommagée ou inachevée et les règles locales ; le code parent est conservé.

## Données et sécurité

Le jeton d’appareil est créé puis enregistré avant le premier échange, afin qu’une reprise d’association n’en crée pas un autre. Il est chiffré par Android Keystore dans le stockage exclu des sauvegardes. Les rapports locaux sont chiffrés ; les transferts utilisent HTTPS. Les rapports transmis sont conservés par le service dans l’espace du parent pour leur consultation : ce n’est pas un chiffrement de bout en bout empêchant le service d’y accéder.

Pour les limites horaires, l’appareil transmet au compte parent : l’état de l’accès aux statistiques d’utilisation, le fuseau horaire de l’appareil, l’état déclaré des limites, le nombre de minutes comptées le jour en cours et la date de ce compteur. Depuis la 0.4.0, une fois la nouveauté validée sur l’appareil, il transmet aussi la durée d’utilisation de chaque application par jour sur sept jours (identifiant de l’application, nom affiché, jour, durée). Il ne transmet ni l’heure à laquelle chaque application a été ouverte, ni ce qui y est fait, ni le contenu de l’écran. La validation de la nouveauté est mémorisée sur l’appareil ; elle est effacée avec les données de l’application. Depuis la 0.6.0, si le parent active la localisation et que l’enfant l’autorise, il transmet aussi la dernière position (latitude, longitude, précision, heure de la mesure) et l’état de l’autorisation, jamais d’historique des positions. Depuis la 0.7.0, une demande de temps en plus transmet la durée souhaitée, la raison de la pause, le nom de l’application en pause et l’heure de la demande ; l’appareil transmet aussi l’heure de fin du temps en plus en cours. L’APK ne contient aucun secret de service ni jeton parent.

Le PIN utilise PBKDF2-HMAC-SHA256 avec 210 000 itérations et un sel aléatoire. Les exports facultatifs `.boussole` utilisent une phrase secrète distincte d’au moins douze caractères. Cette phrase n’est pas conservée : sans elle, un export ne peut pas être ouvert.

## Vérification à réaliser sur les Samsung

Avec l’APK 0.4.0 et le tableau de bord parent 0.4, vérifier séparément sur chaque appareil : mise à jour par-dessus la 0.3.0 (ou la 0.2.0) sans perte d’association, association au bon profil, notification visible, autorisations refusées et accordées, date de réception dans Safari, règle reçue puis comportement effectif, redémarrage suivi du premier déverrouillage, veille, perte de réseau, reconnexion, pause et retrait d’association. Tester les appels uniquement entre numéros ordinaires maîtrisés, jamais avec un numéro d’urgence. Tester une application sans rôle essentiel, puis retirer son blocage et vérifier le retour à un usage normal.

Pour le temps en plus (0.7.0), après la mise en ligne du tableau de bord 0.7, vérifier en plus :

- mise à jour par-dessus la 0.6.0 sans perte d’association ; version 0.7.0 affichée dans le tableau de bord ;
- pause par durée d’application, par durée du jour et par plage horaire : rubrique « Temps en plus » présente ; pause immédiate et application bloquée : rubrique absente ;
- demande de 15 min : affichée dans le tableau de bord après synchronisation (durée, raison, application, heure) ;
- accord : l’application se rouvre, avertissement 10 minutes avant la fin, nouvelle pause à l’heure annoncée ;
- refus : message sur le Samsung, nouvelle demande bloquée quinze minutes ;
- temps donné sans demande ; écran de pause laissé ouvert : réponse visible sans action ;
- transferts en pause : aucune demande possible.

Pour la localisation (0.6.0), vérifier en plus :

- localisation désactivée dans le tableau de bord : aucune demande d’autorisation, aucune position reçue ;
- activation, puis « Position exacte » et « Toujours autoriser » : position, précision et heure reçues, lien carte cohérent ;
- refus, position approximative, « seulement pendant l’utilisation », localisation coupée : état affiché sur le Samsung et alerte dans le tableau de bord ;
- écran éteint pendant une heure : âge des positions reçues (veille Samsung) ;
- désactivation par le parent : la position disparaît du tableau de bord et de la carte du Samsung.

Pour les limites horaires, vérifier en plus :

- pause immédiate, puis levée de la pause depuis l’espace parent, puis fin automatique d’une pause sans réseau ;
- plage autorisée : application ouverte juste avant la fin de la plage, puis après ;
- durée quotidienne courte (par exemple 5 minutes) et durée par application : écart entre le temps réel et le temps compté par Android ;
- passage de minuit et remise à zéro du compteur ;
- téléphone, appels d’urgence (sans appeler), réglages, clavier et horloge restés utilisables pendant une pause ;
- accessibilité désactivée puis réactivée, accès aux statistiques d’utilisation refusé puis accordé : état affiché sur le Samsung et dans Safari ;
- économie de batterie Samsung, mise en veille prolongée et notifications désactivées : le service d’accessibilité reste-t-il actif ?
- écran partagé et fenêtre pop-up de One UI ;
- redémarrage : comportement avant et après le premier déverrouillage ;
- tablette Wi-Fi hors connexion : limites appliquées localement, règle modifiée reçue seulement au retour du Wi-Fi.

Pour la durée par application, vérifier en plus :

- avant validation de la carte « Nouveauté de la version 0.4 » : le rapport reçu ne contient pas d’onglet « Applis » renseigné ;
- après validation : l’onglet « Applis » apparaît dans Safari après la synchronisation suivante, et l’onglet « Applis » des rapports locaux montre les mêmes lignes ;
- comparaison d’une journée avec « Bien-être numérique » de Samsung pour deux ou trois applications : ordre de grandeur de l’écart ;
- nombre de jours réellement renseignés juste après l’activation, puis une semaine plus tard ;
- passage de minuit, redémarrage, écran partagé et fenêtre pop-up ;
- accès aux statistiques d’utilisation retiré puis rendu : message affiché dans l’onglet « Applis », puis retour du détail ;
- tablette Wi-Fi restée hors connexion plusieurs jours : détail reçu au retour du Wi-Fi.

Pour l’arrêt pendant l’utilisation (0.4.2), vérifier en plus :

- durée du jour réglée quelques minutes au-dessus du temps déjà compté, puis une vidéo YouTube laissée en lecture sans y toucher : arrêt attendu environ une minute après la limite ;
- même essai avec une durée propre à YouTube ;
- carte « Dernières vérifications » : une ligne « automatique » environ toutes les trente secondes pendant la lecture, et l’application déclarée par Android ;
- écran verrouillé pendant la lecture audio : pas de vérification ni de temps compté ;
- ouverture de YouTube depuis une notification ou un lien, et en fenêtre pop-up.

Pour la fenêtre flottante (0.4.3), vérifier en plus :

- vidéo YouTube passée en petite fenêtre (bouton Accueil pendant la lecture), limite atteinte : lecture mise en pause et message de Boussole dans la minute environ, ligne « fenêtre flottante · lecture mise en pause » dans « Dernières vérifications » ;
- relance de la lecture dans la petite fenêtre : YouTube revient en plein écran puis s’arrête, écran « Application en pause », ligne « relecture : fenêtre ramenée puis fermée » ;
- arrêt pendant une vidéo plein écran : la vidéo ne doit pas repartir en petite fenêtre ;
- musique d’une application autorisée pendant qu’une fenêtre bloquée est en pause : noter si elle est interrompue (limite connue) ;
- écran éteint puis rallumé avec la petite fenêtre : noter si elle est toujours repérée.

Pour l’avertissement (0.4.4), vérifier en plus :

- durée du jour réglée environ douze minutes au-dessus du temps déjà compté, puis une application limitée laissée ouverte : notification « Boussole · plus que N min » et message à l’écran environ dix minutes avant l’arrêt, ligne « avertissement » dans « Dernières vérifications » ;
- même essai avec une durée propre à YouTube, puis avec la fin d’une plage horaire (heure de fin annoncée) ;
- avertissement pendant une vidéo plein écran et pendant une petite fenêtre flottante : noter si la notification et le message sont visibles ;
- aucun second avertissement pour le même arrêt, y compris après avoir fermé puis rouvert l’application ;
- notifications de Boussole désactivées : seul le message à l’écran apparaît, et la ligne du journal l’indique ;
- arrêt effectif à l’heure annoncée, comme en 0.4.3.

Pour la protection contre la désinstallation (0.5.0), après la mise en ligne du tableau de bord, vérifier en plus :

- installation par-dessus la 0.4.x : association, code parent et règles conservés, synchronisation acceptée, version 0.5.0 affichée dans le tableau de bord ;
- activation depuis « Accès et réglages parent » : écran Android d’administration de l’appareil, éventuel blocage « paramètre restreint » et façon de le lever, puis « activée » dans le tableau de bord ;
- tentative de désinstallation (appui long sur l’icône, puis Désinstaller ; puis depuis Paramètres > Applications) : Android doit refuser ou demander de retirer la protection ;
- retrait dans les paramètres Android : message de Boussole affiché, puis « Protection contre la désinstallation retirée » en rouge dans le tableau de bord (noter le délai) ;
- même retrait en mode avion : rien n’arrive tant que le réseau est coupé ; l’alerte arrive au retour du réseau, ou le silence est signalé après 4 h ;
- « Désactiver la protection » par le parent : « non activée », sans alerte rouge ; « Ne plus signaler ce retrait » efface l’alerte après synchronisation ;
- accessibilité de Boussole désactivée avec une limite active : alerte orange dans le tableau de bord ;
- même parcours sur la Tab S8 Ultra.

Les résultats physiques restent à consigner ; ne pas présenter ces essais comme déjà réussis. Sur la Tab Wi-Fi, concentrer les essais sur applications, limites horaires, usage YouTube et synchronisation réseau.

## Développement

Java natif, Android SDK 36, JDK 17 ou supérieur, Android Gradle Plugin 8.11.1 et Gradle 8.13. Ouvrir ce dossier dans Android Studio ; ne pas partager `local.properties`, les clés de signature ni les secrets de connexion.

```text
gradlew.bat assembleDebug
gradlew.bat lintDebug
gradlew.bat assembleDebugAndroidTest
gradlew.bat connectedDebugAndroidTest
```

Lancer ces tâches l’une après l’autre, pas en parallèle. En ligne de commande, sans `local.properties`, indiquer d’abord l’emplacement du SDK Android par la variable d’environnement `ANDROID_HOME` ; sinon Gradle s’arrête sur « SDK location not found ». `connectedDebugAndroidTest` exige un appareil ou un émulateur connecté.

Fichiers ajoutés ou modifiés pour les limites horaires :

- `ScreenTimeRules.java` : validation stricte du bloc `screenTime` et décision (pause, plage, durée du jour, durée de l’application), sans dépendance Android ;
- `UsageTally.java` : calcul du temps au premier plan à partir des événements d’usage, sans dépendance Android ;
- `ScreenTime.java` : lien entre les règles, `UsageStatsManager` et la liste des applications qu’il est permis de limiter ;
- `RemotePolicy.java` : format `boussole-device-policy-v2` (le format v1 reste accepté) ;
- `AppBlockAccessibilityService.java`, `BlockedAppActivity.java`, `MainActivity.java`, `SyncClient.java`, `SyncJobService.java`.

Fichiers ajoutés ou modifiés pour la 0.7.1 (corrections après l’essai du 7 décembre 2026) :

- `ExtraTime.java` : `settled` (raison transmise gardée 15 s après l’ouverture de l’écran de pause), `recentGrant` (accord reçu depuis moins de 10 min), titre et texte de la notification d’accord ;
- `BlockedAppActivity.java` : revérification toutes les 2 s pendant les 15 premières secondes ; « Temps en plus accordé » aussi après réouverture ;
- `GrantNotice.java` (nouveau) : notification « Temps en plus accordé » à la réception de l’accord (canal `boussole_extra_time`) ; `SyncClient.java` : appel après la synchronisation, version déclarée 0.7.1 ;
- `app/build.gradle` (`versionCode 13`, `versionName 0.7.1`), `../package-android.ps1` (APK et sources 0.7.1, sans écraser la 0.7.0) ;
- `../android-jvm-tests/SyncJvmTest.java` : 5 tests de plus (raison gardée, fermeture après le délai ou avec temps en plus, raison recalculée prioritaire, accord récent, texte de la notification) ; version 0.7.1 ;
- Site : `../app/device-extra-time.tsx` (texte de la rubrique « Temps en plus », rappel d’une demande en attente).

Fichiers ajoutés ou modifiés pour la 0.7.0 (temps en plus) :

- `ExtraTime.java` (nouveau) : validation de la réponse du parent, fenêtre de temps en plus, demande en attente, délais (3 h, 15 min après un refus) ; partie pure testée sans Android ;
- `RemotePolicy.java` : format `boussole-device-policy-v4` (`extraTime` obligatoire, dans le condensé), `supportsExtraTime` ;
- `ScreenTime.java` : le temps en plus lève plages horaires et durées et annonce sa fin comme prochain arrêt ; `TimeWarning.java` : texte de fin du temps en plus ;
- `SyncClient.java` : version déclarée 0.7.0, `timeRequest` et `extraTimeUntil` envoyés seulement avec des règles v4, réponse appliquée après chaque synchronisation ;
- `BlockedAppActivity.java` : écran de pause réécrit (défilement, rubrique « Temps en plus », attente, accord, refus) ; `MainActivity.java` : texte « Un suivi visible » ;
- `app/build.gradle` (`versionCode 12`, `versionName 0.7.0`), `../package-android.ps1` (APK et sources 0.7.0, sans écraser la 0.6.0) ;
- `../android-jvm-tests/SyncJvmTest.java` : 29 tests (format de la réponse, rejets, âge selon l’heure du serveur, fenêtre, raisons levées, prochain arrêt, délais de demande, corps transmis, texte d’avertissement, rangs des formats, version) ;
- Tableau de bord : `lib/device-model.ts` (format v4, schémas `extraTime` et `timeRequest`, `pendingTimeRequest`), `app/api/devices/route.ts` (action `extraTime`), `app/device-extra-time.tsx` (nouveau), `app/automatic-android.tsx`, `app/globals.css`, `../.sites-runtime/checks/device.test.mjs` (5 contrôles).

Fichiers ajoutés ou modifiés pour la 0.6.0 (localisation) :

- `DeviceLocation.java` (nouveau) : lecture de la position avec `LocationManager`, état de l’autorisation, position gardée, objet `status.location` ; arrondis et format testables sans Android ;
- `RemotePolicy.java` : format `boussole-device-policy-v3` (`location.enabled`), mise à niveau v1/v2 → v3 à la même révision, effacement de la position quand la localisation est désactivée ;
- `SyncClient.java` : version déclarée 0.6.0, `status.location` envoyé seulement si la localisation est activée ; `UninstallGuard.java` : pas de nouvelle mesure pendant le retrait ;
- `MainActivity.java` : carte « Localisation », demandes d’autorisation expliquées, ligne « Position » dans l’espace parent, textes « Un suivi visible », consentement et explications ;
- `AndroidManifest.xml` : `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION` (11 permissions), matériel de localisation facultatif ;
- `app/build.gradle` (`versionCode 11`, `versionName 0.6.0`), `../package-android.ps1` (APK et sources 0.6.0, sans écraser la 0.5.1) ;
- `../android-jvm-tests/SyncJvmTest.java` : 10 tests (arrondis, précision, format strict, bornes, ordre des états, rangs des formats, version).

Fichiers modifiés pour la 0.5.1 (adresse préremplie à l’association) :

- `SyncClient.java` : version déclarée 0.5.1 et constante `DEFAULT_BASE_URL` (adresse Cloudflare du service de connexion) ;
- `MainActivity.java` : le dialogue d’association préremplit cette constante au lieu de l’ancienne adresse ChatGPT Sites ;
- `app/build.gradle` (`versionCode 10`, `versionName 0.5.1`), `../package-android.ps1` (APK et sources 0.5.1, sans écraser la 0.5.0) ;
- `../android-jvm-tests/SyncJvmTest.java` : un test de l’adresse par défaut (HTTPS, déjà normalisée, pas d’adresse ChatGPT Sites).

Fichiers ajoutés ou modifiés pour la 0.5.0 (protection contre la désinstallation et alertes) :

- `UninstallProtection.java` (nouveau) : état `off` / `active` / `removed` (`effective()` sans dépendance Android), mémoire du souhait du parent et de l’heure du retrait, désactivation par le parent ;
- `UninstallGuard.java` (nouveau) : récepteur d’administration de l’appareil, message affiché au retrait, synchronisation immédiate bornée à 8 s puis tâche de secours ;
- `res/xml/device_admin.xml` (nouveau) : aucune politique déclarée ;
- `AndroidManifest.xml` : déclaration du récepteur (protégé par `BIND_DEVICE_ADMIN`), aucune nouvelle permission ;
- `MainActivity.java` : carte « Protection contre la désinstallation » dans les réglages parent, explications à l’enfant (accueil et « Comprendre les limites ») ;
- `SyncClient.java` : version déclarée 0.5.0 et champ `uninstallProtection` dans l’état envoyé ;
- `app/build.gradle` (`versionCode 9`, `versionName 0.5.0`), `../package-android.ps1` (APK et sources 0.5.0, sans écraser la 0.4.4) ;
- `../android-jvm-tests/SyncJvmTest.java` : trois tests de l’état transmis ;
- tableau de bord : `../lib/device-model.ts` (champ `uninstallProtection` accepté, `deviceWarnings()`), `../app/automatic-android.tsx` (alertes et état sur la carte du Samsung), `../app/globals.css`, `../.sites-runtime/checks/device.test.mjs` (deux contrôles).

Fichiers ajoutés ou modifiés pour la 0.4.4 (avertissement dix minutes avant) :

- `ScreenTimeRules.java` : `upcoming()` calcule le prochain arrêt prévisible d’une application autorisée (fin de plage, plages bout à bout réunies, minuit, durée du jour, durée de l’application), sans dépendance Android ;
- `TimeWarning.java` (nouveau) : choix du moment (dix minutes ou moins), mémoire des avertissements du jour, texte montré à l’enfant, sans dépendance Android ;
- `ScreenTime.java` : `check()` donne la décision et le prochain arrêt ; `reason()` est inchangée pour l’écran « Application en pause » ;
- `AppBlockAccessibilityService.java` : avertissement depuis la vérification (application ouverte et fenêtre flottante), notification sur un canal dédié et message à l’écran ;
- `CheckLog.java` : lignes « avertissement » du journal ;
- `MainActivity.java` : explication de ces lignes et de l’avertissement dans la page « Temps d’écran » ;
- `SyncClient.java` (version déclarée 0.4.4), `app/build.gradle` (`versionCode 8`, `versionName 0.4.4`), `../package-android.ps1` (APK et sources 0.4.4, sans écraser la 0.4.3) ;
- `../android-jvm-tests/ScreenTimeJvmTest.java` : onze tests de l’avertissement.

Fichiers modifiés pour la 0.4.3 (fenêtre flottante) :

- `UsageTally.java` : repérage de l’application restée en fenêtre flottante (mise en pause sans arrêt depuis quinze secondes), dont le temps continue d’être compté, y compris en chevauchement avec une autre application, écran éteint ou verrouillé exclu ;
- `ScreenTime.java` : `floatingPackage()` donne l’application en fenêtre flottante ;
- `AppBlockAccessibilityService.java` : examen de la fenêtre flottante, mise en pause de la lecture, fermeture en cas de relecture (écoute des changements de son sans permission), mise en pause avant chaque retour à l’accueil ;
- `CheckLog.java` : lignes « fenêtre flottante » du journal ;
- `MainActivity.java` : explication de ces lignes dans la carte « Dernières vérifications » ;
- `SyncClient.java` (version déclarée 0.4.3), `app/build.gradle` (`versionCode 7`, `versionName 0.4.3`), `../package-android.ps1` (APK et sources 0.4.3, sans écraser la 0.4.2) ;
- `../android-jvm-tests/ScreenTimeJvmTest.java` : neuf tests de la fenêtre flottante ; les anciens tests ajoutent l’arrêt qu’Android envoie après une mise en pause ordinaire.

Fichiers ajoutés ou modifiés pour la 0.4.2 (arrêt pendant la lecture d’une vidéo) :

- `UsageFeed.java` (nouveau) : relecture de la dernière minute d’événements, sans doublon, et détection d’un événement arrivé en retard, sans dépendance Android ;
- `CheckLog.java` (nouveau) : journal local des six dernières vérifications et sa mise en forme, sans dépendance Android ;
- `UsageTally.java` : indication de l’application affichée, comptée seulement si Android ne déclare ouverte aucune application comptée, écran allumé et déverrouillé ;
- `ScreenTime.java` : lecture rapide avec chevauchement, transmission de l’application affichée au compteur, minutes de la dernière vérification ;
- `AppBlockAccessibilityService.java` : signalement de l’application affichée, choix de l’application examinée, pas de vérification écran verrouillé, inscription au journal ;
- `MainActivity.java` : carte « Dernières vérifications » dans la page « Temps d’écran » ;
- `SyncClient.java` (version déclarée 0.4.2), `app/build.gradle` (`versionCode 6`, `versionName 0.4.2`), `../package-android.ps1` (APK et sources 0.4.2, sans écraser la 0.4.1) ;
- `../android-jvm-tests/ScreenTimeJvmTest.java` : dix tests de l’indication de fenêtre, de la relecture et du journal.

Fichiers modifiés pour la 0.4.1 (arrêt à la limite pendant l’utilisation) :

- `AppBlockAccessibilityService.java` : la revérification des trente secondes examine l’application qu’Android déclare ouverte ; le calcul rend toujours la main (même après une erreur), un calcul sans réponse depuis deux minutes est abandonné et un résultat périmé n’arrête rien ;
- `ScreenTime.java` : `foregroundPackage()`, application au premier plan d’après les statistiques d’utilisation ; `UsageTally.java` : accès à l’application ouverte en dernier ;
- `SyncClient.java` (version déclarée 0.4.1), `app/build.gradle` (`versionCode 5`, `versionName 0.4.1`), `../package-android.ps1` (APK et sources 0.4.1, sans écraser la 0.4.0) ;
- `../android-jvm-tests/ScreenTimeJvmTest.java` : un test de l’application ouverte en dernier.

Fichiers ajoutés ou modifiés pour la durée par application (0.4.0) :

- `AppUsageDays.java` (nouveau) : calcul de la durée par application et par jour à partir des événements d’usage, sans dépendance Android ;
- `ReportStore.java` : ajout de `appsDay` et `apps` au rapport, seulement après validation de la nouveauté sur l’appareil ; si la lecture échoue, le rapport part sans ce détail ;
- `ReportCrypto.java` : validation stricte des deux nouveaux champs ;
- `ScreenTime.java`, `SyncClient.java` (version déclarée 0.4.0), `MainActivity.java` (carte « Nouveauté », consentement, onglet « Applis », textes d’information), `app/build.gradle` (`versionCode 4`, `versionName 0.4.0`).

Les tests purement Java se trouvent dans `../android-jvm-tests` (`AppUsageJvmTest`, `ScreenTimeJvmTest`, `SyncJvmTest`, `CryptoJvmTest`) ; les tests instrumentés dans `app/src/androidTest`. Ils n’envoient pas de SMS ni ne passent d’appels réels. Le résultat exact de la dernière validation est à consulter dans le compte rendu de livraison (`outputs/Boussole-Android-0.4-verification.txt`), sans le déduire de la présence des tests.

L’APK d’essai est signé avec une clé de développement. Une diffusion durable exige une signature de publication conservée par le propriétaire et une stratégie de mise à jour compatible avec les appareils déjà installés.

## Références officielles

- Filtrage entrant : https://developer.android.com/reference/android/telecom/CallScreeningService
- Contrôle sortant : https://developer.android.com/reference/android/telecom/CallRedirectionService
- Statistiques d’utilisation : https://developer.android.com/reference/android/app/usage/UsageStatsManager
- Événements d’usage : https://developer.android.com/reference/android/app/usage/UsageEvents.Event
- Accessibilité : https://developer.android.com/reference/android/accessibilityservice/AccessibilityService
- Ordonnancement Android : https://developer.android.com/reference/android/app/job/JobScheduler
- Restrictions et veille Samsung : https://developer.samsung.com/mobile/app-management.html
