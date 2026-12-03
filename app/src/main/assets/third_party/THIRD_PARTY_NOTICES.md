# Notices — SonFire Studio 0.9.0

Dépendances directes Android : AndroidX Core KTX 1.13.1, Activity Compose 1.9.3, Lifecycle ViewModel Compose et Runtime Compose 2.8.7, Compose UI 1.7.4, Material 3 1.3.0, Kotlin Coroutines Android 1.9.0. Projets sous Apache-2.0. Le graphe résolu Gradle peut sélectionner des versions transitives différentes ; consulter le rapport `docs/dependencies-debug.txt`.

Outils de compilation : Kotlin et plugin Compose 2.0.21, AGP 8.6.1 et Gradle Wrapper 8.7, sous Apache-2.0. JUnit 4.13.2, EPL-1.0, tests JVM uniquement, non distribué dans l’APK. Le runner Android de fixture est écrit dans le projet et ne nécessite pas de bibliothèque de tests supplémentaire.

Texte de la licence Apache-2.0 : `docs/licenses/Apache-2.0.txt`. Cette liste de dépendances directes ne constitue pas un audit exhaustif des fichiers NOTICE/licences des artefacts transitifs. Avant une distribution publique, compléter cet audit à partir des artefacts résolus.

Les icônes sont des vecteurs originaux créés dans le projet ; police système, aucun fichier Flaticon, image de stock ou police tierce distribué. Aucun composant de SonFire Downloader (yt-dlp, Python, FFmpeg) ou de l’agent PC n’est embarqué. Les captures de tests montrent une fixture synthétique, pas une photo personnelle.

0.2.0 : pinceaux et masques réalisés avec les API Canvas/Bitmap de la plateforme et Compose déjà déclarées ; aucun composant, modèle, binaire, image ou police tiers supplémentaire. Les nouvelles icônes sont des vecteurs originaux.

0.3.0 : vue agrandie Compose et archives java.util.zip de la plateforme Android. Aucune nouvelle dépendance ni binaire ; nouveaux pictogrammes vectoriels originaux. Le rapport des dépendances résolues reste identique à celui de la 0.1.0.

0.4.0 : sélections, clips et régions de masque réalisés avec Kotlin, Compose Path et les API Canvas/Path existantes de la plateforme. Aucune dépendance ni binaire supplémentaire. Icône Sélection originale.

0.5.0 : présentation Compose remaniée, illustration d’accueil native et chevron vectoriel originaux. Police système et mêmes dépendances Android ; aucun nouvel asset tiers ou binaire.

0.6.0 : navigation Compose/BackHandler existants et opérations de fichiers java.io/java.nio de la plateforme. Icône Accueil originale, aucune nouvelle dépendance ni binaire.

0.7.0 : AndroidX Media3 Transformer, Common, Container, Database, Datasource, Decoder, Effect, ExoPlayer, Extractor et Muxer **1.8.0**, Apache-2.0 d’après leurs POM officiels résolus. Copyright The Android Open Source Project. [Sources Media3](https://github.com/androidx/media), [licence](https://github.com/androidx/media/blob/release/LICENSE). Transitives nouvelles : Guava **33.3.1-android**, failureaccess **1.0.2**, listenablefuture **9999.0-empty-to-avoid-conflict-with-guava** ; licence Apache-2.0 héritée des POM parents Guava. Copyright The Guava Authors. [Sources Guava](https://github.com/google/guava). Graphe actuel : `docs/dependencies-0.7.txt` (le rapport dependencies-debug.txt est historique).

L’APK contient uniquement comme bibliothèques natives libandroidx.graphics.path.so pour les quatre ABI, issues de Compose/AndroidX déjà utilisés ; aucun binaire FFmpeg n’est distribué. Les deux MP4 synthétiques rouge/bleu avec sinus ont été générés localement via FFmpeg et sont dans l’APK de test uniquement ; ni contenus téléchargés ni médias personnels. Le vérificateur PCM utilise MediaCodec de la plateforme. Conserver les notices et le texte Apache-2.0 lors de redistribution ; l’audit exhaustif de toutes les notices transitives reste à compléter avant publication publique.

0.8.0 : bannière Canvas et icônes Vidéo/Import vectorielles originales, aucune ressource Flaticon ni dépendance supplémentaire. Graphe résolu inchangé depuis la 0.7.0.

0.9.0 : tous les modules AndroidX Media3 résolus passent à **1.9.0** (Transformer, Common, Container, Database, Datasource, Decoder, Effect, ExoPlayer, Extractor, Muxer, et modules transitifs exacts dans `docs/dependencies-0.9.txt`), licence Apache-2.0 déclarée par leurs POM officiels. CompositionPlayer est accepté comme API expérimentale. Guava reste 33.3.1-android et failureaccess 1.0.2, Apache-2.0 ; pas de nouvelle dépendance directe hors cette mise à jour. Le traitement GIF et les panneaux vidéo sont du code original ; aucun binaire FFmpeg, modèle IA ou bibliothèque GIF tierce ajouté. MediaRecorder, MediaCodec, ImageDecoder, Canvas, StaticLayout et MediaStore sont fournis par Android.

Les notices historiques ci-dessus conservent les versions des anciennes livraisons. Le graphe 0.9 remplace les anciens rapports pour cette APK. La vérification des licences directes/POM n’est pas un audit exhaustif des notices de tous les composants transitifs.

## Icônes Its Hover — 0.9.1

Copyright 2026 itshover. Apache-2.0. Tracés modifiés pour un rendu natif Compose. Révision 98237f797ee2bae270ca61d95527b14e201f69e8. Licence intégrale et provenance embarquées dans assets/third_party/itshover ; voir docs/itshover.md. Les mentions antérieures d’icônes originales décrivent les anciennes versions. Les ressources Flaticon déjà distribuées conservent leurs crédits.
