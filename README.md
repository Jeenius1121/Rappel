# Rappel

Application Android pour organiser ta journée **à la voix**, sans même ouvrir l'appli.

Tu appuies sur un raccourci (ou tu dis « Rappel »), tu parles :

> « Faire les courses demain à 18h »

…et c'est noté. S'il manque une information, une petite fenêtre te la demande
(« Pour quand ? », « À quelle heure ? ») avec des réponses en un geste
(« Ce soir 19h », « Demain 9h »…), et tu peux aussi répondre à voix haute.

## Ce que l'appli comprend

| Tu dis | Rappel enregistre |
| --- | --- |
| « Rappelle-moi d'appeler maman dans 2 heures » | Appeler maman · aujourd'hui, dans 2 h |
| « Dentiste lundi à 14h30 » | Dentiste · lundi 14h30 |
| « Rendez-vous chez le médecin le 15 décembre à 9h » | … · 15 déc. 9h |
| « Sport tous les mardis et jeudis à 19h » | rappel récurrent |
| « Réunion de 14h à 16h demain » | demain 14h, durée 2 h |
| « Payer le loyer le 5 de chaque mois » | tous les mois, le 5 |
| « Acheter du pain » | demande « Pour quand ? » (réponse possible : « Sans date ») |
| « Faire les courses ce soir, prévenir 30 minutes avant » | notification à 18h30 |

Les rappels sonnent à l'heure (alarme exacte), même téléphone en veille, avec les
boutons **Fait**, **+10 min** et **+1 h** dans la notification.
Par défaut, tu es aussi prévenu **la veille à la même heure** (désactivable dans
les réglages, ou rappel par rappel).

## Dicter sans ouvrir l'appli

À régler dans **Réglages → Dicter sans ouvrir l'appli** :

- **Touche de volume** : appui long (ou double appui) sur volume bas, même écran
  verrouillé. Un appui normal règle toujours le volume.
  Sur Android 13+, si « Paramètre restreint » s'affiche : *Infos de l'appli → menu ⋮
  → Autoriser les paramètres restreints*, puis réactive le service.
- **Mot-clé mains libres** : dis « Rappel » (modifiable), attends la vibration, parle.
  La détection est 100 % hors-ligne (modèle vocal de 41 Mo téléchargé à la
  première activation).
- **Tuile « Dicter »** dans les réglages rapides.
- **Widget** micro sur l'écran d'accueil, avec ton prochain rappel.
- **Icône « Dicter »** (et appui long sur l'icône Rappel → « Dicter »).
- **Bouton assistant** : choisis Rappel comme « appli d'assistance numérique ».

## Mises à jour automatiques

Plus besoin de réinstaller l'APK : à chaque modification publiée sur la branche
`main`, GitHub compile une nouvelle version et la publie dans les
[Releases](../../releases). L'appli vérifie toutes les 3 heures (et à chaque
ouverture), télécharge la nouvelle version et l'installe **quand tu n'es pas en
train de l'utiliser**.

- Android 12 ou plus récent : totalement silencieux, après avoir autorisé une fois
  Rappel à « installer des applis inconnues » (l'appli te le propose).
- Android 8 à 11 : Android demande de toucher « Mettre à jour » à chaque fois.

## Première installation

1. Télécharge `Rappel.apk` depuis les [Releases](../../releases/latest).
2. Ouvre-le et autorise l'installation depuis cette source si Android le demande.
3. Ouvre Rappel, accepte les notifications, puis règle ton raccourci préféré.

## Développement

```bash
./gradlew testDebugUnitTest   # tests (compréhension des phrases, rappels…)
./gradlew assembleRelease     # APK signé : app/build/outputs/apk/release/
```

- Kotlin + Jetpack Compose, Android 8.0 (API 26) minimum.
- `parse/FrenchParser.kt` : compréhension des dates et heures en français, hors-ligne.
- `capture/` : fenêtre de dictée · `reminders/` : alarmes et notifications ·
  `triggers/` : raccourcis (tuile, widget, touche volume, mot-clé) · `update/` : mises à jour.

### Clé de signature

Pour que chaque nouvelle version s'installe par-dessus l'ancienne, toutes les
versions doivent être signées avec la même clé. Elle est dans `keystore/` (dépôt
public) pour que la compilation automatique fonctionne sans configuration.
Contrepartie : quelqu'un qui récupère cette clé pourrait signer une fausse version
de Rappel. L'appli ne télécharge ses mises à jour que depuis les Releases de ce
dépôt, donc le risque se limite à installer à la main un APK venu d'ailleurs.
Pour plus de sécurité, on peut passer à une nouvelle clé gardée dans un *secret*
GitHub Actions : il faut alors réinstaller l'appli une fois (Android refuse une
mise à jour signée avec une autre clé).
