<h1 align="center">SonFire Studio</h1>

<p align="center">
  <img src="assets/banner.svg" width="880" alt="SonFire Studio, éditeur photo et vidéo Android">
</p>

<p align="center">
  <strong>Retouche une image par calques ou monte tes clips sur Android, sans compte.</strong>
  <br>
  Code 0.9.1 · Android 10+ · Kotlin / Jetpack Compose
</p>

## Du masque au projet modifiable

![Avant/après illustré du phare : seule la zone du phare a été éclaircie.](assets/phare-avant-apres.png)

- **Photo** : calques, pinceau, masques, sélection au lasso, corrections localisées et recadrage non destructif.
- **Projets** : archive photo modifiable `.sfs.zip` et export d’image en PNG ou JPEG.
- **Vidéo** : montage local, découpe, textes, habillage, mixage audio et export MP4.

Pour la démo **Le phare**, le calque d’origine reste intact. Le second éclaircit le phare dans un masque. Dans Studio 0.9.0, l’import sur téléphone a conservé les deux calques et le masque. Le visuel est une illustration, pas une capture de l’interface.

## Compiler

JDK 17 et SDK Android 35. Configure le SDK dans Android Studio ou avec `ANDROID_HOME`.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Aucune APK ni archive de projet personnelle n’est incluse dans le dépôt.

[Architecture](docs/architecture.md) · [Compatibilité](docs/compatibility.md) · [Notices des composants tiers](THIRD_PARTY_NOTICES.md) · [SonFire Library](https://github.com/SonFire03/SonFire-Library)
