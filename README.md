# Essence Studio 0.6.2

Essence Studio filme une prise pendant la lecture du son d’une publication TikTok. Partagez un lien depuis TikTok, cadrez votre vidéo et lancez la prise. Quand la piste audio est disponible, l’application conserve l’original muet et crée une seconde vidéo avec le son synchronisé.

**Android 11 ou plus récent** · `ee.studio` · version Android `0.6.2` · code de version `9`

## Première prise

1. Dans TikTok, ouvrez une publication vidéo ou photo. Touchez **Partager**, puis choisissez **Essence Studio** dans le menu de partage Android.
2. Autorisez la caméra. Si vous souhaitez utiliser une copie déjà présente sur le téléphone, donnez accès à la vidéo dans **Galerie** ou choisissez son **Dossier**.
3. Attendez que le son soit prêt. Vérifiez le cadrage et le minuteur, puis touchez le bouton vert menthe. Par défaut, le décompte dure trois secondes.
4. Pendant la prise, les commandes s’effacent. Le bouton central permet d’arrêter la vidéo. L’anneau indique le temps de lecture restant lorsque la durée du son est connue.
5. Touchez **Revoir** pour ouvrir la dernière prise. Les vidéos se trouvent dans `Movies/Earth Essence/`.

| Fichier | Contenu |
| --- | --- |
| `Essence-…-Original.mp4` | Vidéo muette de la caméra avec les effets choisis |
| `Essence-…-Final.mp4` | Vidéo avec la piste AAC synchronisée après un export réussi |

**Pour essayer la caméra**, ouvrez l’application depuis son icône. Le mode d’essai utilise huit bips. Pour filmer sur un son TikTok, ouvrez la publication via le menu de partage.

## Nouveautés de la caméra dans la version 0.6.2

Touchez le résumé du format en haut à droite pour ouvrir **Vidéo**, ou l’icône de réglages près du zoom pour ouvrir **Prise de vue**.

| Commande | Utilisation |
| --- | --- |
| Mise au point et exposition | Touchez un détail du sujet, puis ajustez la luminosité. Maintenez le doigt sur l’aperçu pour verrouiller le point et l’exposition. Touchez le bandeau de verrouillage pour les libérer. |
| Suivi autofocus | Activez **Suivi autofocus** dans **Prise de vue**, puis touchez le sujet. Si le suivi se perd, choisissez un détail bien éclairé et contrasté. |
| Aides au cadrage | Activez la grille ou le niveau d’horizon. Le niveau devient vert menthe quand le cadre est droit et affiche une cible pour les vues de dessus. Ces guides restent dans l’aperçu. |
| Caméra et zoom | Touchez **Inverser** pour changer de caméra. Utilisez les paliers de zoom ou pincez l’aperçu. **Miroir avant** s’applique à l’aperçu et à la vidéo. |
| Vidéo | Choisissez le format 9:16, 3:4 ou 1:1, la résolution, la cadence et la stabilisation selon les capacités de la caméra active. |
| Éclairage | Choisissez **Désactivé**, **Auto** ou **Activé**. À l’arrière, la lampe éclaire en continu. À l’avant, le pourtour de l’écran s’illumine. |
| Effets | Réglez l’intensité des six filtres, le lissage et l’éclat. L’onglet **Portrait** regroupe le cadrage automatique et le flou d’arrière-plan. |
| Minuteur | Choisissez 0, 3, 5 ou 10 secondes dans **Prise de vue**. |
| Touches de volume | Dans **Options**, activez ou désactivez le déclenchement avec les touches de volume. Une pression démarre la prise, annule le décompte ou arrête la vidéo selon l’état du bouton central. |
| Paume | Activez **Déclenchement par la paume** dans **Options**, puis fermez les réglages. Face à la caméra avant, montrez la main ouverte environ une seconde. Baissez-la avant de recommencer. Cette option est désactivée par défaut. |
| Réglages à conserver | Dans **Options**, choisissez séparément la dernière caméra, les effets et l’exposition par caméra. Le flash et le verrouillage de la mise au point se désactivent en quittant la caméra. |

### Limites observées sur le Galaxy S21 Ultra

Sur le modèle SM-G998U testé, CameraX propose au maximum la **FHD à l’avant** et l’**UHD à l’arrière**. Le profil UHD arrière annoncé par le téléphone est de 3 840 × 2 160 à 30 images/s. Les interfaces Android accessibles à Essence n’exposent ni profil UHD avant ni flux 8K arrière. Les choix affichés dépendent des capacités de chaque appareil. Un format recadré peut réduire les dimensions de la vidéo.

## Son et dépannage

Les liens `/video/<id>`, `/photo/<id>` et les liens courts `vm.tiktok.com` et `vt.tiktok.com` sont pris en charge.

- **Copie locale disponible** — L’application cherche d’abord la vidéo correspondante dans les fichiers accessibles et utilise sa piste audio.
- **Lien seul** — Après vérification de la publication, l’application charge le début de la piste MP3 fournie par `music.playUrl`, même si la page ne fournit pas de champ `videoID`. Elle mesure le décalage de lecture et convertit la partie utilisée en AAC pour l’export.
- **Aucune piste exploitable** — Le lecteur intégré peut prendre le relais selon la publication. Avec ce lecteur ou avec **Filmer sans son**, seule la vidéo muette est conservée.
- **Lien non vérifié** — Réessayez le partage, ou partagez la vidéo depuis la galerie. Si un export échoue, vérifiez l’espace disponible et recherchez le fichier `Original`.

La caméra et la détection de gestes fonctionnent sur le téléphone. Le traitement d’un lien TikTok nécessite une connexion Internet. L’application ne demande pas l’accès au microphone.

## Compilation et installation

Utilisez le JDK 21, Gradle 8.14, le SDK Android 35 et les Build Tools 35.0.0. Lancez les commandes depuis la racine du dépôt avec Gradle et les outils Android accessibles dans le `PATH`.

```powershell
gradle assembleDebug assembleDebugAndroidTest lintDebug
adb install -r build/outputs/apk/debug/Essence-debug.apk
```

L’APK de débogage est généré dans `build/outputs/apk/debug/Essence-debug.apk`. L’option `-r` conserve les données lors d’une mise à jour avec la même signature.

## Vérifications

### Sur ordinateur

```powershell
javac -encoding UTF-8 -d build/plain-tests src/main/java/ee/studio/SoundLink.java src/main/java/ee/studio/Mp4Tag.java Check.java
java -cp build/plain-tests ee.studio.Check
```

La suite locale vérifie les liens et les métadonnées MP4. La version 0.6.2 a passé 118 contrôles.

### Sur téléphone, sans enregistrer

Installez l’APK de test après celui de l’application. **LookCheck** utilise des images de test et des scènes générées en mémoire. Il vérifie aussi les profils vidéo annoncés par Android.

```powershell
adb install -r -t build/outputs/apk/androidTest/debug/Essence-debug-androidTest.apk
adb shell am instrument -w ee.studio.test/ee.studio.LookCheck
```

Pour **ControlsCheck**, sélectionnez la caméra avant, activez **Dernière caméra utilisée** et laissez le téléphone déverrouillé. Le test remplace temporairement l’action du déclencheur par un compteur. Montrez votre paume pendant le compte à rebours de test.

```powershell
adb shell am instrument -w -e seconds 120 ee.studio.test/ee.studio.ControlsCheck
```

Sur le S21 Ultra, **LookCheck** a renvoyé `gpu_checks=120`. Pour **ControlsCheck**, vérifiez `previewOnly=true`, `volumeClicks=2` et `actualHandClicks=1` pour un geste réel. La valeur `palmShortcutClicks` vérifie séparément la commande simulée. Un code d’instrumentation `-1` indique que la suite a réussi. Vérifiez toujours le compteur de gestes réels, même si la suite réussit.

### Enregistrement et export

**DeviceCheck** effectue une prise avec des images synthétiques et écrit des vidéos sur le téléphone. Exécutez-le séparément pour vérifier la prise et l’export avec la source de test locale.

```powershell
adb shell am instrument -w -e share true ee.studio.test/ee.studio.DeviceCheck
```

Pour analyser une paire de fichiers de l’essai à huit bips, installez Python, FFmpeg et ffprobe, puis passez à `verify_take.py` le préfixe commun aux deux chemins, sans les suffixes `-Original.mp4` et `-Final.mp4`.

## Repères dans le dépôt

| Chemin | Rôle |
| --- | --- |
| [Studio.java](src/main/java/ee/studio/Studio.java) | Activité Android, partage et coordination d’une prise |
| [CameraUi.java](src/main/java/ee/studio/CameraUi.java) et [QuickSettings.java](src/main/java/ee/studio/QuickSettings.java) | Viseur, commandes et réglages |
| [CameraSetup.java](src/main/java/ee/studio/CameraSetup.java) et [CameraAids.java](src/main/java/ee/studio/CameraAids.java) | Configuration CameraX, mise au point et raccourcis |
| [LookProcessor.java](src/main/java/ee/studio/LookProcessor.java) et [camera_look.frag](src/main/res/raw/camera_look.frag) | Traitement commun à l’aperçu et à la vidéo |
| [src/androidTest/](src/androidTest/) | Vérifications sur appareil et images de test |

La segmentation des personnes utilise ML Kit. Le [modèle de reconnaissance de gestes MediaPipe](https://storage.googleapis.com/mediapipe-models/gesture_recognizer/gesture_recognizer/float16/1/gesture_recognizer.task) est inclus dans `src/main/assets/`. Les images MediaPipe [main fermée](https://storage.googleapis.com/mediapipe-assets/fist.jpg), [mains ouvertes](https://storage.googleapis.com/mediapipe-assets/right_hands.jpg) et [mains au repos](https://storage.googleapis.com/mediapipe-assets/woman_hands.jpg) sont réservées à l’APK de test.
