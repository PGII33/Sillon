---
name: Sillon
description: Une application de musique classique, où les pochettes portent la couleur
colors:
  indigo: "#4F5BD5"
  on-indigo: "#FFFFFF"
  indigo-voile: "#DDE0FA"
  on-indigo-voile: "#2B359C"
  ambre-voile: "#FFE0B8"
  on-ambre-voile: "#5C3600"
  ambre: "#8A5200"
  alerte: "#BA1A1A"
  alerte-voile: "#FFE1DD"
  fond: "#FFFFFF"
  bloc: "#ECEEFB"
  barre: "#F3F3FA"
  encre: "#1B1B1F"
  encre-discrete: "#5B5D6B"
  contour: "#777A92"
  nuit-fond: "#13131A"
  nuit-bloc: "#252733"
  nuit-barre: "#1D1E28"
  nuit-encre: "#E5E4EC"
  nuit-indigo: "#BDC2FF"
typography:
  headline:
    fontFamily: "Roboto"
    fontSize: "28sp"
    fontWeight: 700
    lineHeight: "36sp"
    letterSpacing: "0sp"
  bilan:
    fontFamily: "Roboto"
    fontSize: "24sp"
    fontWeight: 500
    lineHeight: "32sp"
    letterSpacing: "0sp"
  title:
    fontFamily: "Roboto"
    fontSize: "22sp"
    fontWeight: 700
    lineHeight: "28sp"
    letterSpacing: "0sp"
  item:
    fontFamily: "Roboto"
    fontSize: "16sp"
    fontWeight: 500
    lineHeight: "24sp"
    letterSpacing: "0sp"
  body:
    fontFamily: "Roboto"
    fontSize: "16sp"
    fontWeight: 400
    lineHeight: "24sp"
    letterSpacing: "0sp"
  detail:
    fontFamily: "Roboto"
    fontSize: "14sp"
    fontWeight: 400
    lineHeight: "20sp"
    letterSpacing: "0sp"
rounded:
  etiquette: "6dp"
  pochette: "12dp"
  bloc: "16dp"
spacing:
  marge: "16dp"
  marge-large: "24dp"
  ligne: "12dp"
components:
  bloc:
    backgroundColor: "{colors.bloc}"
    textColor: "{colors.encre}"
    rounded: "{rounded.bloc}"
    padding: "16dp"
  bouton-principal:
    backgroundColor: "{colors.indigo}"
    textColor: "{colors.on-indigo}"
  bouton-secondaire:
    textColor: "{colors.indigo}"
  etiquette:
    backgroundColor: "{colors.ambre-voile}"
    textColor: "{colors.on-ambre-voile}"
    rounded: "{rounded.etiquette}"
    padding: "3dp 8dp"
  onglet-actif:
    backgroundColor: "{colors.indigo-voile}"
    textColor: "{colors.on-indigo-voile}"
---

# Design System: Sillon

## Overview

**Creative North Star: "L'application de musique familière"**

Sillon a l'air d'une application de musique que l'on connaît déjà, au niveau de finition de YouTube Music. Ce choix est voulu : l'utilisateur a préféré la version classique à deux pistes plus marquées. La qualité tient à la précision, pas à la surprise.

Material 3 donne la structure et les contrôles, sur téléphone comme sur PC. Le code des valeurs est dans `ui/src/commonMain/kotlin/sillon/ui/Theme.kt`, celui des éléments dans `Elements.kt`.

**Key Characteristics:**
- Fond neutre, un seul accent, des pochettes partout où il y a un morceau.
- Un bloc teinté en tête d'écran : où l'on en est, et la chose à faire.
- Des titres courts et des compteurs plutôt que des explications.

## Colors

Une palette retenue : l'interface reste neutre pour laisser parler les pochettes.

### Primary
- **Indigo** (#4F5BD5) : bouton principal, liens d'action, cases cochées, progression. Éclairci en #BDC2FF dans le thème sombre.

### Tertiary
- **Ambre** (#8A5200, voile #FFE0B8) : ce qui mérite un coup d'œil sans être un échec : « À compléter », « Correction », « À réparer ».

### Neutral
- **Blanc** (#FFFFFF) et **Nuit** (#13131A) : fonds des deux thèmes, choisis par le système.
- **Bloc** (#ECEEFB) et **Barre** (#F3F3FA) : les deux seules surfaces teintées.

### Named Rules
**La règle des pochettes.** La couleur vive vient de la musique. Aucun aplat décoratif dans l'interface.
**La règle du mot.** Une couleur d'état est toujours doublée d'un mot ou d'une icône.

## Typography

**Police :** Roboto, celle du système sur Android, fournie par la fenêtre sur PC. Les tailles suivent l'échelle Material 3, sans interlettrage ajouté.

### Hierarchy
- **Headline** (700, 28sp) : nom de l'onglet.
- **Bilan** (500, 24sp) : première ligne d'un bloc de tête.
- **Title** (700, 22sp) : sections et écrans ouverts.
- **Item** (500, 16sp) : titre d'un morceau ou d'un réglage.
- **Detail** (400, 14sp) : artiste, album, date, dans l'encre discrète.

## Layout

- Sous 600dp : barre de navigation en bas, marges de 16dp, une colonne.
- À partir de 600dp : barre latérale à icônes, marges de 24dp, murs de pochettes de 156dp au moins, commandes de lecture en bas sur toute la largeur.
- À partir de 760dp de contenu : morceaux en tableau (titre, artiste, album, durée), champ de recherche et choix sur la même ligne, lecture en deux volets.
- À partir de 1100dp : menu latéral avec ses noms.
- Le contenu ne dépasse pas 1280dp et reste centré ; titre, listes et pochettes partagent les mêmes bords (`Format.marge`). Réglages et listes d'actions gardent une colonne de 760dp, alignée à gauche.
- Tout se fait à la souris sans défilement horizontal, et une barre de défilement se tient au bord.
- Sur téléphone, les rangées de pochettes défilent jusqu'aux bords de l'écran.
- Ce qui tourne s'affiche juste au-dessus de la navigation, visible depuis tous les écrans.

## Elevation & Depth

Aucune ombre portée. La profondeur vient des surfaces teintées. Seuls les dialogues et messages passagers flottent.

## Shapes

Coins doux et constants : 6dp pour les petites pochettes et les étiquettes, 12dp pour les grandes pochettes, 16dp pour les blocs. Boutons en pilule, comme Material. Icônes tracées à 2dp, bouts ronds, dans `Icones.kt`.

## Components

- **Bloc de tête :** un constat, un détail, puis au plus un bouton principal et un secondaire. En rouge voilé s'il manque quelque chose pour continuer.
- **Ligne :** pochette de 48dp ou icône, titre, détail, puis une étiquette ou une action. 64dp de haut au moins.
- **Vignette :** pochette de 136dp, ou de la largeur d'une colonne en grand, titre et détail dessous. Pour un album, une barre dit la part déjà présente.
- **Clavier (PC) :** Espace pour lire, Ctrl+←/→ pour changer de morceau, Ctrl+F pour chercher, Ctrl+1 à 5 pour les onglets, Ctrl+, pour les réglages, Échap pour revenir.
- **Boutons :** plein pour l'action principale ; contour (`BoutonSecondaire`) à côté ; texte dans les lignes et les titres.
- **Vérification :** le morceau en grand change à chaque case cochée, l'avant et l'après restent alignés, les trois réponses sont fixes en bas. Entrée, flèches et Suppr sur PC.
- **Barre de lecture (grand écran) :** morceau à gauche, commandes et position au centre, paroles et suite à droite.
- **Lecteur réduit (téléphone) :** au-dessus de la navigation dès qu'un morceau est choisi. L'ouvrir montre la grande pochette, la position et la suite.
- **Conseil :** une ligne et trois icônes, toujours dans le même ordre : ignorer, plus tard, télécharger (seule en indigo). La ligne reste en place pendant et après le téléchargement.
- **Essai :** le bouton Écouter d'un conseil est posé sur sa pochette, sous un voile sombre. La lecture propose alors de télécharger. Un anneau autour du bouton Pause montre qu'il charge, au départ et après un saut.
- **Recherche à télécharger :** le champ en tête de Conseillés. Ses résultats remplacent les listes ; ceux que seul YouTube connaît viennent après, sous leur titre.
- **Paroles :** un écran ouvert depuis la lecture. La ligne chantée est en indigo, les autres discrètes, à la même taille. Toucher une ligne y saute ; défiler suspend le suivi.
- **État vide :** une icône, ce que l'écran montrera, et l'action qui le remplit.

## Do's and Don'ts

### Do:
- **Do** montrer la pochette de chaque morceau, et la note neutre quand il n'y en a pas.
- **Do** réserver l'indigo aux actions et à la sélection.
- **Do** vérifier chaque écran avec `./gradlew :bureau:test -Pcaptures` (téléphone, fenêtres moyenne, normale et grande, clair, sombre).

### Don't:
- **Don't** ajouter une phrase d'explication quand un titre et un compteur suffisent.
- **Don't** cocher d'avance la correction d'un champ déjà rempli.
- **Don't** utiliser les couleurs dynamiques d'Android : la palette est la même sur tous les appareils.
- **Don't** interrompre par un dialogue, sauf question de la récolte ou action à confirmer.
