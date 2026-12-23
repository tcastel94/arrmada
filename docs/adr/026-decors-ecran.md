# ADR-026 : Écran d'appoint, un décor par pièce

- **Statut** : accepté
- **Date** : 2026-12-21
- **Prolonge** : [ADR-023](023-widgets-ecran.md) (widgets par créneau, Home Assistant en lecture)

## Contexte

La page `/ecran` avait le même visage partout. Dans le salon, on veut voir la
maison d'un coup d'œil ; dans une salle de cinéma, un écran sombre avec les
ambiances lumineuses à portée de main. Fallait-il deux applis ?

## Options étudiées

| Option | Pour | Contre |
|---|---|---|
| Deux applis Android | Chacune libre | Deux APK à construire, signer et mettre à jour pour la même WebView |
| Deux pages web | Simple au départ | Deux copies de la séance, de la télécommande, de « Ce soir » |
| **Un réglage `decor` par écran** | Une appli, chaque écran connaît déjà sa pièce | L'écran au repos a trois rendus à maintenir |

## Décision

1. **`decor` dans `devices.screen_layout`** (`services/screen_decor.py`) :
   `classic` (l'affichage d'avant, par défaut), `house` ou `cinema`, et les
   entités reliées à chaque élément dessiné. Rien de propre à une maison n'est
   écrit dans le code : un élément non relié n'est pas affiché.

2. **La tablette ne reçoit toujours que des valeurs** (`decor` de
   `GET /api/ambient`), jamais un identifiant d'entité.

3. **Première écriture vers Home Assistant**, limitée à deux ordres
   (`scene.turn_on`, `light.turn_off`) dans `homeassistant.order()`. La
   tablette envoie un **rang** (`{"scene": 1}`) dans la liste choisie par
   l'administrateur : une tablette volée ne peut rien lancer d'autre.

4. **Inconnu n'est pas éteint.** Une ampoule injoignable (interrupteur mural
   coupé) est annoncée comme telle. Un groupe Home Assistant peut dire « off »
   alors qu'aucune de ses ampoules ne répond : relier les ampoules une à une.

5. **Serveur éteint** (90 s sans réponse) : la page reste en mémoire et
   n'affiche que ce qui reste vrai. L'heure et la hauteur du soleil sont
   calculées sur la tablette ; passé minuit, la couleur Tempo « de demain »
   devient celle du jour, puis disparaît.

6. **Dessin fixe, animations à part** : l'écran est allumé toute la journée.
   Le dessin n'est refait que si ce qu'il montre change ; pluie, neige et
   guirlandes sont des calques animés en `transform` et `opacity` seulement.

7. **Suggestions** (`ambient_tonight.py`) : calcul local, sans service
   extérieur. Goût (genres des films vus et des séries suivies) + note +
   tirage du jour. Une série n'est proposée que si sa saison 1 est complète,
   pour que « Lancer » marche à coup sûr.

8. **Page intégrée** (`decor.page`, décor Maison) : une adresse `http(s)`
   ouverte dans un cadre isolé (`sandbox`), chargé seulement quand on l'ouvre.
   ArrMada ne la contacte pas et ne partage rien avec elle. Un cadre ne laisse
   pas passer les touchers : la page peut signaler qu'on s'en sert avec
   `parent.postMessage({ type: "arrmada:activity" }, "*")`, sinon elle est
   refermée au bout de 2 minutes. Son adresse peut porter une clé : elle est
   envoyée à ce seul écran, et lisible par les administrateurs.

9. **Vraie maison à la place du dessin** (`decor.scene_url`, décor Maison) : une
   page du réseau local, posée dans le cadre du dessin, sans touchers. Elle
   dessine la maison entière, son milieu à 68 % de la largeur (l'heure et les
   pastilles sont à gauche), et s'annonce avec
   `parent.postMessage({ type: "arrmada:scene-ready" }, "*")`. Avant ce signal,
   ou si sa machine est éteinte, le dessin d'ArrMada reste affiché. Ce qu'elle
   montre reste hors d'ArrMada : dépôt public, maisons privées.

## Conséquences

- Si la tablette **redémarre** pendant que le serveur est éteint, la page ne
  peut pas se charger. Une adresse de secours demanderait une évolution de
  l'appli Android.
- Le jeton Home Assistant doit pouvoir appeler `scene.turn_on` et
  `light.turn_off` ; un utilisateur dédié non administrateur suffit.
- Une page web ne peut pas éteindre la dalle : « Écran noir » affiche du noir
  et baisse le rétroéclairage au minimum.
