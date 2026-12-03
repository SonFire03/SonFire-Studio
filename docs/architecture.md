# Architecture — SonFire Studio 0.9.0

## Choix

Kotlin 2.0.21, Compose et Material 3 déjà disponibles dans l’environnement. Projet Gradle indépendant. Pas de dépendance photo/IA tierce installée sans validation, ni de serveur ou permission Internet. Minimum API 29 pour un export MediaStore avec fichiers en attente, sans accès global au stockage.

`Project.kt` décrit des documents immuables, calques et recadrages normalisés, avec validation et historique borné. `ProjectStore.kt` encode un format JSON versionné, écrit via AtomicFile et garde les PNG normalisés dans le répertoire privé propre au projet. Les noms de fichiers sont des UUID validés ; aucun chemin utilisateur n’est utilisé directement. Les sélections du Photo Picker sont copiées : aucune dépendance à une permission URI temporaire après sauvegarde.

`PhotoRenderer.kt` utilise Android Canvas/Bitmap en logiciel, ImageDecoder pour le décodage orienté et borné, ColorMatrix pour les réglages, PorterDuff pour les trois fusions et Paint pour le texte. Le recadrage est une transformation de sortie, pas une destruction de la source. Prévisualisation 1 024 px, rendu final à la résolution du document, au maximum 2 048 px. Les images normalisées sont décodées séquentiellement et les bitmaps intermédiaires libérés explicitement. Les anciennes previews sont laissées au GC pour éviter de recycler une image encore utilisée par Compose.

`StudioModel.kt` orchestre import, historique, rendu et export via coroutines/StateFlow. Les écritures de projet sont séquencées ; les previews précédentes sont annulées. L’état « enregistré » n’est annoncé qu’après succès de l’écriture du document courant. Export : nouvelle entrée MediaStore en attente, écriture, publication ; en échec, suppression limitée à l’entrée créée par cet export. Jamais de suppression des sources/projets pour récupérer de l’espace. SAF conserve le document choisi ; la récupération/effacement d’un document partiel reste volontaire.

`StudioUi.kt` gère l’atelier et les dialogues ; les opérations de rendu/E/S passent sur Dispatchers.IO. Curseurs appliqués au relâchement ; un glissement de calque produit une seule étape d’historique à la fin. Pas de Room/DataStore nécessaire à ce format de document local initial.

## Sources Android vérifiées

- https://developer.android.com/training/data-storage/shared/photo-picker : sélection sans accès global à la galerie, contrat PickVisualMedia.
- https://developer.android.com/reference/android/graphics/ImageDecoder : allocation logicielle et dimensions cibles.
- https://developer.android.com/training/data-storage/shared/media : export MediaStore et IS_PENDING.
- APIs également vérifiées par compilation SDK 35 et essais Android sur fixtures.

## Périmètre

Les limites 2 048 px / 12 calques sont une protection de mémoire pour cette première tranche, pas une architecture finale comparable à Photoshop. Pas de moteur vidéo, d’IA ou d’outil simulé. Les masques manuels sont disponibles depuis la 0.2.0. Les étapes suivantes demandent leurs propres preuves de compilation et d’exécution. Aucun changement à SonFire Downloader ou à l’agent SonFire Control.

## Tracés et masques 0.2.0

`BrushStroke.kt` décrit des points, épaisseur, couleur, opacité et effacement immuables. Les coordonnées locales sont normalisées par la largeur du canevas ; la transformation inverse prend en compte recadrage, translation, rotation et échelle. Le rendu applique ensuite la transformation normale du calque. Les gestes longs sont simplifiés en conservant leurs extrémités.

Un calque PAINT est rendu dans une couche Canvas isolée : DST_OUT ne touche donc pas les calques inférieurs. Opacité et fusion du calque sont appliquées une seule fois à la composition de ses tracés. Pour l’image, un masque alpha indépendant commence blanc/opaque ; DST_OUT cache et SRC_OVER restaure avec l’opacité du pinceau. Le masque est appliqué par DST_IN avant la composition finale. Les sources PNG normalisées ne sont jamais modifiées.

Schéma JSON 2 écrit, schémas 1 et 2 lus. Pour les documents 1, les listes absentes deviennent vides et le masque est actif sans effet. Les calques et listes de tracés sont conservés dans les mêmes écritures atomiques que le reste du projet. La limite globale de points est vérifiée aussi lors d’une duplication.

Les gestes multipoints sont abandonnés pendant le dessin. Depuis la 0.3.0, le mode Zoom traite le pincement à deux doigts séparément. Un ACTION_CANCEL synthétique Compose est une levée déjà consommée : vérifier `isConsumed` avant toute validation du tracé. Ce cas a été découvert puis corrigé par injection contrôlée d’ACTION_CANCEL sur téléphone. Source AndroidX consultée : https://android.googlesource.com/platform/frameworks/support/+/refs/heads/androidx-main/compose/ui/ui/src/commonMain/kotlin/androidx/compose/ui/input/pointer/SuspendingPointerInputFilter.kt

## Vue et archives 0.3.0

`Viewport.kt` est indépendant du document : zoom 1–8 et décalages normalisés dans la zone de travail. Le zoom conserve le point focal du geste ; le pan est limité aux dimensions réelles de l’image agrandie. La couche graphique Compose porte la transformation et remet les coordonnées tactiles dans le repère local de la composition avant BrushGeometry. Le mode main/Zoom est séparé du dessin afin de ne pas transformer un début de pincement en tracé. Le modèle ne produit une preview 2 048 px qu’au passage au zoom agrandi ; les déplacements ne déclenchent pas de rendu de document.

`ProjectArchive.kt` utilise java.util.zip, sans dépendance supplémentaire. Seuls project.json et assets/UUID.png sont permis ; les noms sont validés avant toute écriture et aucune permission de fichier ZIP n’est appliquée. Budget de décompression par entrée et global, entrée compressée bornée, doublons et sources orphelines refusés. Les PNG sont décodés entièrement et leurs dimensions vérifiées avant publication.

L’import extrait dans un nouveau dossier temporaire privé sous projects/.import-UUID, non visible dans la bibliothèque. Le document est validé, puis réécrit avec un nouvel identifiant. Le dossier est renommé dans le même répertoire après succès, sans écraser de destination existante. Les erreurs normales nettoient uniquement ce dossier temporaire ; une interruption du processus peut laisser un dossier temporaire caché, sans projet faussement déclaré valide. L’export contient l’état courant et les sources référencées, sans historique ni sources retirées. Copie vers URI choisie par SAF après construction complète d’une archive temporaire privée.

Les archives lisent les schémas 1 et 2 déjà pris en charge ; le schéma de document reste 2. La compatibilité ne signifie pas qu’une archive arbitraire de photos ou un PSD sera accepté. Les tests d’URI utilisent des fichiers contrôlés MediaStore, pas un fournisseur cloud réel.

## Sélections 0.4.0

`Selection.kt` représente un polygone (3–128 sommets) et son inversion. La sélection active du document utilise des coordonnées [0,1]. Elle est validée, enregistrée dans le projet et modifiée par l’historique normal. Pendant le geste, les points restent seulement dans l’interface ; un geste interrompu ne remplace pas la sélection validée. Les points du lasso sont simplifiés de manière bornée.

Avant un nouveau tracé, la sélection du document est convertie dans le repère local du calque, puis copiée dans `BrushStroke.clip`. Le rendu limite réellement les pixels via clipPath dans un save/restore local ; l’inversion utilise INVERSE_EVEN_ODD. Les clips sont immuables : changer la sélection ne recompose pas les anciens tracés dans une autre région.

`Layer.selectionMask` est la région initiale d’un masque image. Le moteur remplit cette région (ou son extérieur), puis applique les tracés de masque existants ; les sources restent intactes. Le bouton de création remplace le masque seulement après confirmation s’il existe déjà. Réinitialiser efface région et tracés de masque, avec annulation possible. L’activation du masque s’applique aux deux.

Schéma 3 écrit, 1–3 lus. Les champs absents des documents précédents restent null. Les contours visibles sont uniquement une surcouche Compose et ne passent jamais au renderer d’export. Le budget global compte aussi sélection active, régions initiales et clips attachés aux tracés, y compris lors d’une duplication. Les archives gardent le même conteneur, mais transportent le schéma 3.

Rectangle et lasso ne sont pas une sélection intelligente de sujet et ne changent pas l’étendue des réglages colorimétriques globaux. L’interface l’indique. La barre d’outils et le panneau portent des libellés de sémantique pour faciliter leur défilement accessible et les essais instrumentés.

## Présentation 0.5.0

Refonte limitée à StudioUi, aux ressources et au numéro de version. Project, StudioModel, PhotoRenderer, ProjectStore, Selection, Viewport et ProjectArchive comparés octet par octet à une copie locale précédant cette étape : inchangés. Les actions restent branchées sur les mêmes méthodes.

Inspector encapsule un en-tête fixe et un corps défilant borné, repliable sans changer le document. Le choix d’un autre outil réouvre le panneau et réinitialise son défilement. En portrait, le panneau utilise au maximum 264 dp ; en disposition large, il occupe une colonne latérale réductible. Le fond quadrillé de la zone de travail est décoratif, séparé du damier de transparence et du renderer.

Les couleurs de sélection des outils ont une animation finie Compose. Icônes et illustration d’accueil dessinées en code/vecteurs, aucune image de stock ni dépendance ajoutée. Les cartes d’export gardent exactement les quatre callbacks existants. Welcome est visible en interne pour le rendu isolé de prévisualisation instrumentée ; la production conserve ses vrais callbacks d’import et de projets.

## Navigation et suppression 0.6.0

`home()` attend la chaîne de sauvegardes, retente l’écriture si le document n’est pas enregistré et ne ferme pas l’éditeur en cas d’échec. Puis annule/attend le dernier aperçu, libère historique et état d’édition pour afficher Welcome. Le document reste sur disque. Les actions courantes sont bloquées pendant ces transitions. Retour Android, icône Accueil et menu utilisent cette même méthode.

`ProjectDeletion.kt` ne manipule que des fichiers privés sous projects/ID. Validation de l’ID, du parent canonique, absence de lien symbolique et inspection de tous les enfants avant mutation. Seuls project.json et ses fichiers atomiques, ainsi que les PNG UUID et leurs fichiers atomiques, sont acceptés. Aucune URI ni chemin de galerie n’est suivi. Le dossier est renommé en .deleting-ID-UUID avant son nettoyage à plat. Les erreurs de nettoyage laissent un dossier caché pour une tentative ultérieure, sans réapparition d’un projet supprimé.

Le modèle attend les sauvegardes déjà programmées, et un Mutex protège le rendu et le retrait des sources pour attendre les lectures en cours. En supprimant le projet actif, l’aperçu est annulé/attendu et l’état courant vidé ; en supprimant un autre projet, l’état d’édition reste en place. La liste est rechargée, avec repli sur la liste précédente filtrée si son rechargement échoue après retrait effectif.

La confirmation est dans l’interface. `ProjectsDialog` et `ProjectRemovalDialog` peuvent recevoir des fixtures en mémoire dans le runner pour tester Annuler sans appeler la suppression réelle sur le téléphone. Le moteur de suppression est testé en JVM sur dossiers temporaires du PC. Le schéma de document reste 3 et les archives sont inchangées.

## Retouche et vidéo 0.7.0

`LocalAdjustment` stocke la région polygonale en coordonnées locales du calque, avec exposition, contraste et saturation validés. Budget de 32 corrections par calque et budget de points global maintenu. Le renderer applique d’abord les réglages globaux puis, dans l’ordre, chaque correction à une copie des pixels précédents limitée par clipPath, avant le masque, l’opacité et la fusion du calque. Les masques ne sont donc pas appliqués deux fois. Schéma 4, lecture 1–4, archives conservées.

`Project.original()` reconstruit uniquement la première image importée, sans réglages, transformations ou calques supplémentaires, avec le cadrage courant. L’aperçu de référence est calculé sous le même Mutex que le rendu courant. Le curseur de comparaison ne modifie pas le document.

`VideoActivity` est une activité interne indépendante, accessible depuis l’accueil, sans changement des projets photo. `VideoModel` conserve une liste de clips URI, bornes et ordre ; permissions SAF persistantes demandées lorsque le fournisseur les propose. Ce premier document vidéo n’est pas encore persisté. Le modèle produit une Composition Media3 avec une séquence de clips découpés, un OverlayEffect/TextOverlay facultatif, et une séquence audio bouclée facultative qui remplace l’audio source. Export via codecs du téléphone H.264/AAC dans un fichier temporaire privé puis MediaStore pending dans Movies/SonFire Studio. Annuler appelle Transformer.cancel et retire seulement le temporaire propre à cette transformation. Une copie galerie échouée garde le temporaire pour réessayer tant que le modèle reste vivant. Aucun nettoyage de fichiers utilisateur ni recherche globale de temporaires.

Le lecteur natif VideoView est libéré lors du retrait de la composition et mis en pause au passage en arrière-plan. Le contrôle périodique borne la lecture à la fin sélectionnée ; les contrôles du lecteur source restent ceux d’Android. L’aperçu ne rend pas le titre ni la musique. La transformation est annulée au ON_STOP, sans prétendre à un service d’arrière-plan ; la copie MediaStore déjà commencée est transactionnelle et n’est pas interrompue par Annuler.

Media3 Transformer **1.8.0**, vérifié dans l’AAR officiel : minCompileSdk=35, compatible avec l’AGP/SDK existants. Ce n’est pas la dernière version publiée (lint indique 1.11.1) ; choix conservateur évitant une migration du projet en même temps. API instable explicitement acceptée et signatures inspectées dans les AAR résolus. Sources : [Transformer](https://developer.android.com/media/media3/transformer/getting-started), [transformations](https://developer.android.com/media/media3/transformer/transformations), [versions](https://developer.android.com/jetpack/androidx/releases/media3). Dépendances et codecs système, aucun FFmpeg embarqué ; FFmpeg du PC sert uniquement à générer les deux fixtures H.264/AAC de test.

## Accueil 0.8.0

Welcome compose une bannière native Canvas et deux HomeAction réellement branchées sur l’import photo et l’activité vidéo. Les actions projets/import sont regroupées dans une Surface séparée. BoxWithConstraints choisit une disposition en deux colonnes à partir de 700 dp, avec défilement vertical dans les deux modes ; aucune hauteur maximale sur les textes. Les couleurs, bordures et icônes originales sont cohérentes avec l’inspecteur existant. Les animations/commandes et le portrait de l’éditeur ne changent pas.

Le callback vidéo optionnel de Welcome permet au runner de vérifier quatre routes avec des compteurs en mémoire, sans ouvrir de sélecteur ni manipuler de projet réel. La production garde l’ouverture de VideoActivity par défaut. Schéma 4 et moteurs photo/vidéo inchangés.

## Éditeur vidéo 0.9.0

Séparation : VideoDocument.kt (valeurs/validation/géométrie temporelle sans dépendance Android), VideoStore.kt (documents, JSON et sources), VideoModel.kt (état, historique, opérations/sauvegarde), VideoComposition.kt (compilation Media3 des effets et pistes), VideoScreen.kt (timeline/panneaux/lecteur), VideoExportService.kt (transformation/publication/récupération), VideoGif.kt et VideoWaveform.kt (traitements bornés). Aucun code moteur photo, Downloader ou Control n’est remplacé.

Le document vidéo a son propre schéma 1, sous files/video-projects/UUID.json via AtomicFile ; il conserve URI, bornes, ordre, styles, pistes, textes, habillages et réglages d’export. Les sauvegardes sont ordonnées et quitter l’activité attend l’opération média puis la sauvegarde. Les permissions SAF persistantes sont demandées ; sinon, copie privée. Les images sont normalisées logiciellement à 2 048 px et les miniatures sont bornées à 160 px. La suppression retire uniquement le JSON ; pas de collecte automatique des assets partagés/historiques.

Media3 **1.9.0** est retenu après inspection de son AAR officiel : minCompileSdk=35, sans migration AGP/SDK. CompositionPlayer de la 1.8.0 était RestrictedApi ; la 1.9.0 fournit la première API publique expérimentale documentée. Opt-in ExperimentalApi explicite, aucune suppression de RestrictedApi/lint. Ce choix n’affirme pas que 1.9.0 est la dernière version publiée. Sources officielles : [annonce 1.9](https://android-developers.googleblog.com/2025/12/media3-190-whats-new.html), [aperçu](https://developer.android.com/media/media3/transformer/compositionplayer), [compositions](https://developer.android.com/media/media3/transformer/composition).

Aperçu et export utilisent buildVideoComposition avec de nouveaux processeurs à chaque construction. Les durées source sont connues et fournies aux EditedMediaItem : indispensable au lecteur de composition. Le lecteur utilise MultipleInputVideoGraph, une SurfaceView et la gestion du focus audio. Sa présence suit le cycle de vie de l’activité : pas de nouvelle préparation lorsque l’écran est arrêté, et libération pendant un export pour réserver les décodeurs au traitement. L’ouverture depuis la notification réutilise l’activité vidéo existante plutôt que créer deux éditeurs du même document. Les légendes ont un raster borné, alloué seulement pendant leur intervalle ; police et contours utilisent Android Canvas/StaticLayout, pas des captures de texte simulées.

Le montage normal utilise une séquence principale. Pour les fondus enchaînés, les clips alternent entre deux séquences avec gaps temporels et mélange alpha. Le premier input Media3 est le plus haut : les superpositions sont donc enregistrées avant les séquences principales, et l’alpha de la piste principale supérieure pilote le fondu. Cette règle a été corrigée après un contrôle de pixels. Les clips PiP sont bornés à la durée principale et les sources audio supplémentaires sont découpées pour ne pas rallonger le montage. Les images deviennent des gaps silencieux lors de l’export audio seul.

VideoGain traite du PCM16 avec gains bornés et fondus, après gestion de la vitesse Media3. L’amplitude utilise MediaExtractor/MediaCodec, au plus une minute avec délai de calcul borné. Le microphone passe par MediaRecorder, après permission utilisateur ; le début de la voix est mémorisé au démarrage, et l’enregistrement s’arrête au ON_STOP, après une heure maximum ou manque de place selon la limite configurée.

L’export enregistre un snapshot privé indépendant puis démarre depuis une action utilisateur un service non exporté. Android 15+ : type mediaProcessing ; versions précédentes : dataSync. Notification et wakelock limité à six heures ; onTimeout annule proprement. Une transformation à la fois, avec annulation via notification ou bannière. Pas de relance automatique au boot. Sources : [types de service](https://developer.android.com/develop/background-work/services/fgs/service-types), [délais](https://developer.android.com/develop/background-work/services/fgs/timeout).

La transformation écrit un UUID privé. Un marqueur ready n’est créé qu’après succès, puis publication via MediaStore pending. Le fichier terminé reste disponible si la copie échoue ; le snapshot/nom validé permettent une relance de publication. Une entrée MediaStore partielle créée par cette opération est retirée si la copie échoue. Après arrêt de processus, sans ready valide on annonce une interruption, jamais une réussite. L’annulation d’une transformation retire seulement son temporaire et son snapshot ; une publication annulée garde son résultat pour réessayer. Les orphelins d’interruption ne font pas l’objet d’un nettoyage agressif.

GIF : conversion du MP4 rendu en GIF89a RGB332, trames successives et LZW littéral avec réinitialisations avant croissance du dictionnaire. Travail en mémoire borné à une trame ; 10 secondes/320 px/10 i/s pour éviter une charge et des fichiers incontrôlés. Aucun code d’encodeur tiers ni FFmpeg embarqué. Le résultat est testé avec le décodeur GIF Android.

La taille de sortie du compositeur est fixée d’après les métadonnées de la piste principale (rotation native et recadrage compris) et le ratio/hauteur choisis. Les listes de tailles reçues de Media3 pendant l’enregistrement des inputs peuvent être partielles ; elles ne sont jamais indexées par l’identifiant d’une séquence. Ce cas est couvert par un test dédié et un rendu PiP.
