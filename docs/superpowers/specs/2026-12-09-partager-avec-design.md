# Bouton « Partager avec… » sur la fiche d'un titre

Date : 2026-12-09 · Statut : validé par le propriétaire · Suite de l'ADR-024 (§ 7)

## Intention

Ajouter ou retirer un film (ou une série) de la sélection d'un invité sans
quitter sa fiche, au lieu de passer par *Réglages › Partages* et une recherche.

## Ce qui est construit

- Fiche d'un film ou d'une série, menu « ⋯ » : entrée **Partager avec…**,
  dans la web app uniquement (décision du propriétaire).
- Fenêtre « Partager « Titre » avec… » : une ligne par invité.
  - Invité en mode « sélection de titres » : case à cocher (cochée si le
    titre est déjà dans sa sélection).
  - Autres invités : grisés, avec la raison (« Voit déjà toute la
    médiathèque », « Limité à des bibliothèques entières »). Les cocher
    changerait leur périmètre par effet de bord : cela reste dans
    *Réglages › Partages*.
  - Compte introuvable dans Jellyfin : grisé.
  - Aucun invité en mode sélection : message et lien vers *Réglages › Partages*.
- **Enregistrer** n'écrit que les invités dont la case a changé, par la route
  existante `PATCH /api/shares/{id}` avec la sélection complète mise à jour.
- L'entrée du menu est absente si le titre n'a pas d'identifiant (TMDB pour
  un film, TVDB pour une série) : sans lui, pas de correspondance dans Jellyfin.

## Approches

| Approche | Verdict |
|---|---|
| **Interface seule, route `PATCH` existante** | ✅ Retenue : aucun code serveur en plus ; étiquettes, mesure et rattrapage déjà en place |
| Route serveur « ajouter / retirer un titre » | ❌ Éviterait qu'un second onglet écrase une modification, mais un seul administrateur : du code à maintenir pour un cas improbable |
| Cocher aussi les invités « tout » ou « bibliothèques » | ❌ Changerait leur périmètre sans le dire |

## Hors périmètre

Choix par saison ou épisode ; partage depuis la grille de la médiathèque ;
application TV.

## Tests

Playwright : cocher un invité envoie sa sélection augmentée ; décocher la
réduit ; un invité qui voit tout est grisé ; rien n'est envoyé pour un invité
inchangé.
