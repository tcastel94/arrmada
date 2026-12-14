# ADR-019 : Versions automatiques par genre, dès l'ajout

- **Statut** : accepté
- **Date** : 2026-12-13
- **Suite de** : [ADR-018](018-version-par-titre.md) (version par titre)

## Contexte

Demande : « pour les films d'animation pour enfants, quand je lance un
téléchargement, cherche automatiquement les releases MULTi avec VFF et VO ».

Avec l'ADR-018, on choisit la version d'un titre **après** son ajout. Pour un
film d'enfant, c'est trop tard : Radarr a déjà lancé sa première recherche
avec le profil par défaut, souvent récupéré une VO, et le changement de
version provoque un second téléchargement.

## Décision

Des règles « genre → version », appliquées **avant** l'envoi du titre à
Radarr / Sonarr : le titre part directement avec le profil de la version,
et la toute première recherche est déjà la bonne.

- **Où** : chaque point d'ajout d'ArrMada appelle
  `version_rules.apply_to_add()` juste avant le `POST /movie` ou `/series` :
  demandes de la web app (`request_service`), sagas (`sagas.complete`),
  appli TV (`tv_download`), Kodi (`kodi.add_media_for_addon`).
- **Correspondance** : genres Radarr / Sonarr (en anglais), insensibles à la
  casse. Un genre de la liste suffit, un genre exclu écarte le titre. La
  première règle qui correspond l'emporte.
- **Règle livrée** : « Animation & famille ». Elle couvre Animation, Family,
  Children et Kids, sauf Anime, et vise VF (VFF) en gardant la qualité
  habituelle du titre. Anime est exclu parce que Sonarr classe aussi les
  animes en Animation, et qu'ils se regardent souvent en VOSTFR.
- **Choix explicite prioritaire** : un profil choisi à la main (Kodi, demande
  avec profil) n'est jamais remplacé.
- **Jamais bloquant** : si TRaSH n'est pas disponible, si Radarr ne répond
  pas ou si la version manque, le titre est ajouté avec le profil habituel et
  un avertissement est écrit dans les logs.
- **Filet de sécurité** (désactivable) : les webhooks `MovieAdded` /
  `SeriesAdd` couvrent les titres ajoutés hors d'ArrMada (Radarr seul,
  Jellyseerr, saga suivie complétée par Radarr). Le titre est basculé sur le
  bon profil puis recherché à nouveau, en tâche de fond. Pour qu'il ne
  repasse pas derrière un ajout d'ArrMada, un registre en mémoire garde 15 min
  les titres déjà décidés (clé `movie:tmdb:<id>` / `series:tvdb:<id>`).
- **Stockage** : `DATA_DIR/version_rules.json`, écrit de façon atomique
  (fichier temporaire puis renommage). Sans fichier, la règle livrée
  s'applique. Si le fichier est illisible, **aucune** règle ne s'applique
  plutôt que des règles devinées, et une erreur est loguée.
- **Interface** : Paramètres › Versions automatiques. Chaque modification est
  enregistrée immédiatement (`PUT /api/media-version/rules`, liste entière).

### Pourquoi « VF (VFF) » et pas « MULTi » pour « MULTi avec VFF et VO »

Dans les profils TRaSH français :

| Profil | Sans français | Sans VO | Français + VO |
|---|---|---|---|
| MULTi.VF (choix « VF ») | refusé (−10000) | accepté (0) | +500 |
| MULTi.VO (choix « MULTi ») | accepté (0) | refusé (−10000) | +500 |

« MULTi.VF » vise d'abord une release MULTi (VF + VO), se rabat sur une VF
seule et n'accepte jamais une VO seule, ce qu'un enfant qui ne lit pas encore
ne peut pas regarder. « MULTi.VO » accepterait une VOSTFR. La variante VFF
(+200 / VFQ −200) départage ensuite les doublages. Une release MULTi.VFF
(score 700) finit donc par remplacer tout le reste.

## Conséquences

- La règle n'agit que sur les **nouveaux** ajouts. Pour les titres déjà
  présents, on passe par l'action groupée de la médiathèque (ADR-018).
- Avec le filet de sécurité, un titre ajouté hors d'ArrMada peut avoir été
  téléchargé une première fois avec l'ancien profil, puis remplacé : c'est le
  prix d'une correction faite après l'ajout.
- Le registre en mémoire est perdu au redémarrage. Un webhook arrivé après un
  redémarrage d'ArrMada réévalue simplement la règle, ce qui donne le même
  résultat sauf si un profil avait été choisi à la main juste avant.
- Pas de règle sur la certification (« Tous publics ») : Radarr ne la remplit
  pas toujours et sa valeur dépend du pays. Les genres sont plus fiables.

## Complément : choisir la version au moment de l'ajout

Les règles couvrent les cas récurrents ; pour un titre isolé, l'utilisateur
peut choisir la version **avant** l'ajout (aperçu « Version… », ajout manuel).
Le choix passe par le même chemin que les règles : une règle synthétique
« choix à l'ajout » (tous genres) est résolue en profil TRaSH, puis posée sur
le `qualityProfileId` du POST /movie ou /series.

- **Priorité** : choix à la main > profil explicite > règles > profil habituel.
- **Mémoire** : le nom du profil appliqué est écrit dans `quality_profile` de
  la demande, donc une relance garde la version ; le titre est aussi inscrit
  dans le registre « décidé récemment » pour que le webhook MovieAdded ne
  le rebascule pas selon les règles.
- **Jamais bloquant** : version absente des données TRaSH ou Radarr
  injoignable → ajout avec le profil habituel et `version_warning` renvoyé.
- Le « + » rapide reste sans question : ajouter doit rester un clic.

