# Compatibilité — SonFire Studio 0.9.0

## Vidéo 0.9.0 — validation dédiée sur S23+ Android 17

| Fonction | Implémentation | Vérification effectuée | Limites/non exécuté |
|---|---|---|---|
| Projets vidéo persistants | AtomicFile, JSON vidéo schéma 1 | Aller-retour complet styles/textes/audio et lecture Store ; documents existants conservés | Arrêt forcé en pleine sauvegarde non exécuté |
| Timeline miniature/zoom/réordre | Oui, 40 clips maximum | Miniatures réelles et réordre via modèle, rendu portrait | Glissement long et curseurs au doigt non couverts exhaustivement |
| Découpe/assemblage/vitesse | Oui | Durée, ordre rouge/bleu et signal PCM de sortie contrôlés | H.264/AAC synthétiques ; autres codecs non garantis |
| Aperçu du montage | CompositionPlayer public expérimental 1.9.0 | Première image visible, lecture/tête avançante et pause | Tous les effets en lecture combinée et longue durée non couverts |
| Mixage musique/audio | Oui | Composition avec audio externe et PCM non nul | Pas de mesure de loudness ni d’écoute au haut-parleur |
| Voix off microphone | MediaRecorder et permission explicite | Compilation/lint | Capture micro réelle non exécutée ; arrêter en changeant d’écran |
| Amplitude audio | MediaExtractor/MediaCodec | Pics non nuls sur sinus contrôlé | Au plus 60 s et calcul borné ; pas un waveform intégral de longs fichiers |
| Fondu enchaîné / PiP | Compositeur avec séquences/gaps | Pixels des deux sources au chevauchement et aux positions attendues | Décodeurs simultanés limités par le téléphone |
| Fondu au noir | Effet temporel | Pixels sombres au bord et rouges au milieu | Entrée glissée compilée, pas de contrôle de référence dédié |
| Photos / arrêt sur image | ImageDuration et extraction native | Photo fixe et miroir dans MP4 ; séquence photo en audio seul avec musique | Bouton d’extraction et grandes photos de galerie non exécutés manuellement |
| Textes/sous-titres | 80 éléments, temps/position/style/contour/fondu | X réellement incrusté ; absent avant/après son intervalle | Tous les choix de police/couleur/animation non comparés à une référence |
| Images clés | Deux poses linéaires | Pixels changés par zoom entre début/fin | Pas de courbes ou points intermédiaires |
| Images/logos/stickers | Overlay bitmap, temps/position/taille | Compilation et pipeline partagé avec les effets | Import d’un sticker de galerie non exécuté |
| MP4 / M4A / GIF | Oui | Export vidéo, audio sans piste vidéo, GIF89a décodé en animation | GIF limité à 10 s/320 px/10 i/s/256 couleurs |
| Arrière-plan | FGS, notification, wakelock limité | Résultat MediaStore obtenu après mise en arrière-plan de l’activité | Écran éteint prolongé, visibilité de notification si permission refusée, quotas système non exécutés |
| Annulation du service | Annulation moteur et fichiers propres | Sources et résultats antérieurs conservés | Échec de publication réel et reprise après redémarrage non injectés sur stockage personnel |
| Format/qualité/résolution | Hauteur, fréquence plafond, débit et ratios | Paramètres compilés et export 480/720 sur fixtures | 1080/2160, 60 i/s, HDR réel et toutes les rotations non validés |

Aucun modèle IA ni fonction automatique de détourage, transcription ou tracking n’est présenté comme disponible. Les tests photo historiques restent distincts ; le runner photo gestuel complet n’a pas été réexécuté à cette étape.

## Présentation 0.8.0

Accueil et fenêtre projets remaniés. Moteurs, format et limites fonctionnelles conservés. Compilation complète, tests JVM et lint réussis. Accueil inspecté sur S23+ en portrait et paysage via preview isolée ; quatre routes d’action validées. Grandes polices et TalkBack complet restent à essayer. Le scénario complet a échoué sur le pilotage de contrôles de l’éditeur ; voir testing.md. Les résultats 0.7.0 ci-dessous décrivent la validation fonctionnelle antérieure et ne constituent pas une nouvelle validation exhaustive sur des médias personnels.

## Ajouts 0.7.0 — session du 8 novembre 2026

| Parcours | État | Preuve sur S23+ Android 17 | Limites |
|---|---|---|---|
| Réglages dans une région | Implémenté | Pixels : intérieur désaturé, extérieur conservé, inversion ; aller-retour schéma 4 | Validation via Appliquer, pas de prévisualisation des valeurs locales avant validation ; 32 corrections/calque |
| Comparaison avant/après | Implémenté | Boutons réels ouvrir/fermer, état du document identique ; capture inspectée | Curseur de séparation compilé ; geste complet du curseur et TalkBack non exécutés |
| Découpe et assemblage vidéo | Implémenté | Transformation de deux fixtures H.264/AAC ; durée et couleurs dans le bon ordre | Pas de matrice universelle des codecs, HDR ou longues vidéos |
| Titre vidéo | Implémenté | Pixels blancs réellement incrustés dans le MP4 de sortie | Un titre statique centré pour tout le montage ; pas de placement/animation |
| Musique vidéo | Implémenté | Composition avec audio externe décodée en PCM non nul | Remplace le son, pas de mixage ; test sur fixture vidéo contenant de l’audio, sélection SAF audio réelle à essayer |
| Annulation vidéo | Implémenté | Transformer.cancel exécuté sur sortie distincte, sources et autre sortie conservées | Passage en arrière-plan/copie MediaStore encore à tester manuellement |
| Galerie vidéo | Implémenté | Export réel MediaStore puis lecture et décodage PCM de l’URI copiée | Écoute au haut-parleur, ouverture dans une app tierce et échec réel de publication non exécutés |
| Écran vidéo | Implémenté | Activité ouverte sur deux fixtures ; découpe/ordre par modèle, capture contrôlée | Sélecteur SAF et manipulation des curseurs au doigt non exécutés |
| Sauvegarde vidéo | Non implémenté | Non | Montage en mémoire, perdu en quittant l’activité ; aucun projet photo modifié |

Les essais sont contrôlés sur petits médias synthétiques. Aucun média personnel ni plateforme distante utilisé. La présence et le décodage d’un signal audio ne constituent pas une écoute physique au haut-parleur.

## Parcours hérités — résultats conservés de la 0.6.0

Le runner complet réexécute également ces contrôles sur la 0.7.0 ; les descriptions historiques ci-dessous conservent les limites de leur première validation.

| Parcours | Implémenté | Validation historique sur S23+ | Limites |
|---|---|---|---|
| Installation et lancement | Oui | Oui, Android 17 | Android 10+ déclaré ; autres versions non exécutées |
| Import photo via sélecteur | Oui | Décodage fichier et URI MediaStore sur fixture | Choix utilisateur dans le Photo Picker non exécuté |
| Rendu logiciel | Oui | Pixels sur fixture | sRGB, 2 048 px max, pas HDR/RAW |
| Réglages luminosité/contraste/saturation | Oui | Désaturation vérifiée par pixels | Autres réglages compilés, non comparés à une référence colorimétrique |
| Six presets | Oui | Monochrome par moteur | Tous les boutons non réessayés manuellement |
| Calques image/texte/peinture | Oui | Rendu texte, empilement et gestes de peinture | 12 maximum ; pas de groupes |
| Opacité et fusions | Oui | Masquage/transparence ; fusion Normal | Produit/Écran compilés, pas de référence de pixels testée |
| Translation/échelle/rotation | Oui | Translation vérifiée par pixels | Geste au doigt, échelle/rotation visuelles non exécutés |
| Recadrage | Oui | Carré vérifié ; calculs des ratios en JVM | Cadrages centrés, pas de poignées libres |
| Historique | Oui | Annulation/sauvegarde et tests JVM | 30 étapes en mémoire, pas après arrêt du processus |
| Projets privés persistants | Oui | Aller-retour, sauvegarde auto, backups simulés | Export portable disponible ; pas de suppression de projets |
| Export PNG/JPEG MediaStore | Oui | Oui, export réel de fixtures | Premier plan, pas de reprise après arrêt forcé |
| SAF / ouvrir / partager | Oui | Échec de fournisseur testé | Parcours fournisseur réel et application destinataire non exécutés |
| Interface adaptative/accessibilité | Partiel | Portrait, panneau replié et export inspectés ; accueil en prévisualisation isolée | Paysage, grandes polices et TalkBack à tester |
| Pinceau / gomme | Oui | Pixels, opacité et gestes réels sur fixture | Bords ronds ; six couleurs, sans pression ni dureté réglable |
| Masques manuels image | Oui | Cacher/révéler, opacité, activation et geste réel | Pas de sélection automatique ni masque sur texte |
| Persistance des tracés / ancien format | Oui | Round-trip schéma 2 et lecture schéma 1 | Ancienne APK 0.1.0 ne lit pas le schéma 2 |
| Annulation de geste Android | Oui | ACTION_CANCEL injecté : aucun tracé ajouté | Multitouch abandonné pendant le dessin ; pincement dans Zoom |
| Vue de 100 à 800 %, pan et remise à l’échelle | Oui | Boutons, pan, pincement à deux doigts et tracé en zoom | Aperçu 2 048 px max, pas d’augmentation de résolution d’export |
| Archive .sfs.zip complète | Oui | Sauvegarde/réimport et égalité des pixels sur fixture | État courant seulement, pas l’historique ni les images retirées |
| Import d’archives invalides | Oui | Traversée de chemin, doublon, absence, corruption, troncature, budget | Limites de taille documentées, pas un audit universel de tous les ZIP possibles |
| SAF projet / partage projet | Oui | Flux réels via URI MediaStore | Sélecteur SAF/cloud, destinataire de partage et second téléphone non exécutés |
| Rectangle / lasso / inversion | Oui | Géométrie JVM, gestes réels et rectangle en zoom | Une zone, 128 sommets, pas de contour progressif |
| Limitation locale du pinceau et de la gomme | Oui | Pixels intérieurs/extérieurs, snapshot persistant, geste réel | Réglages colorimétriques encore globaux au calque |
| Création d’un masque depuis une sélection | Oui | Pixels, image tournée, méthode modèle, annulation | Remplacement protégé par confirmation ; dialogue UI testé en annulation |
| Sélections dans projets et archives | Oui | Round-trip schéma 3 et archive portable | Schémas 1/2 lus ; APK ancienne incompatible avec le schéma 3 |
| Retour Accueil | Oui | Attente de sauvegarde, réouverture et bouton réel sur fixture | Fermeture différée pendant une opération ; reste dans l’éditeur si sauvegarde impossible |
| Suppression de projet | Oui | Moteur sur dossiers temporaires JVM ; confirmation annulée sur fixture Android en mémoire | Effacement réel sur Android non exécuté ; aucune donnée personnelle utilisée |
| Sélections automatiques, RAW, PSD, IA | Non | Non | Étapes futures ; aucune simulation |

Les essais de SonFire Control et Downloader ne constituent aucune preuve pour Studio. Il n’existe pas de retour utilisateur de retouche sur cette version au moment de cette livraison.
