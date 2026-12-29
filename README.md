# Essence Studio 0.6.2

Application Android qui filme une prise caméra tout en lisant le son d’un post TikTok partagé.

## Fonctionnalités

- Reconnaît les liens TikTok de type vidéo (`/video/<id>`) et photo (`/photo/<id>`).
- Résout les liens courts `vm.tiktok.com` et `vt.tiktok.com`.
- Pour les vidéos : utilise une copie locale correspondante quand elle est accessible, ou le lecteur TikTok intégré.
- Pour les posts photo : lit `music.playUrl` dans un WebView caché pendant la prise.
- Conserve l’original muet et, lorsqu’un fichier audio local est disponible, exporte une version `Final` avec la piste AAC.
- Affiche `Lien non vérifié · réessayez ou partagez la vidéo depuis Galerie` si les métadonnées ne peuvent pas être validées.
- Propose le repli silencieux `Filmer sans son` quand aucune source audio n’est disponible.

## Structure

- `src/main/java/ee/studio/` : code Android.
- `src/main/res/` : ressources.
- `src/androidTest/` : vérifications sur appareil.
- `Check.java` : contrôles locaux des liens et des métadonnées MP4.
- `verify_take.py` : vérification FFmpeg d’une prise et de son export.

## Compilation

Prérequis : JDK 21, Gradle 8.14, Android SDK 35 et Build Tools 35.0.0.

```powershell
gradle assembleDebug assembleDebugAndroidTest lintDebug
javac -encoding UTF-8 -d build/plain-tests src/main/java/ee/studio/SoundLink.java src/main/java/ee/studio/Mp4Tag.java Check.java
java -cp build/plain-tests ee.studio.Check
```

L’APK de débogage est produit dans `build/outputs/apk/debug/`.