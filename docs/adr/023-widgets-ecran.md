# ADR-023 : Écran d'appoint, widgets par créneau horaire et Home Assistant

- **Statut** : accepté
- **Date** : 2026-11-28

## Contexte

La tablette sous la TV (page `/ecran`, Pixel Tablet sous Fully Kiosk)
affichait toujours la même chose au repos : horloge, « Ce soir », À venir,
téléchargements, ampli. On veut choisir quoi afficher, et en changer selon
l'heure (météo le matin, « Ce soir » le soir, horloge seule la nuit), avec
en plus la météo et quelques capteurs de la maison (Home Assistant).

## Décision

1. **Une mise en page par écran**, en JSON dans `devices.screen_layout`
   (`services/screen_layout.py`) : une liste de widgets « le reste du temps »
   et jusqu'à 12 créneaux `HH:MM → HH:MM` (un créneau 23:00 → 07:00 passe
   minuit ; le premier qui contient l'heure l'emporte). Réglage dans la web
   app : Réglages › Kodi › Appareils › l'écran › « Affichage au repos ».
   Sans réglage, ou valeur abîmée en base : l'affichage d'avant.

2. **La tablette choisit le créneau**, pas le serveur : elle reçoit toute la
   mise en page dans `GET /api/ambient` (`layout`) et regarde sa propre
   horloge chaque seconde. Pas de souci de fuseau horaire du conteneur, et
   la bascule se fait à la minute près au lieu d'attendre un relevé.

3. **Home Assistant est un service** (Réglages › Services, type
   `homeassistant`) : adresse et jeton d'accès longue durée, chiffré comme
   les clés API. ArrMada ne fait que LIRE : `GET /api/`, `/api/config`,
   `/api/states[/<id>]`, et `weather.get_forecasts` avec `return_response`
   (un « service » HA qui répond sans rien modifier). Conseil : un
   utilisateur HA dédié, non administrateur.

4. **La tablette ne parle jamais à HA** et ne reçoit pas les identifiants
   d'entités : le serveur lit les entités choisies et envoie des valeurs déjà
   mises en forme (« Ouverte », « 21,5 °C », ton à colorer). La liste
   complète des entités n'est servie qu'à l'administrateur
   (`GET /api/devices/ha/entities`). Données HA gardées 20 s pour toutes
   les tablettes ; panne de HA → message dans le widget, le reste de l'écran
   continue.

5. **Pendant un film, la séance passe toujours devant** : la mise en page ne
   concerne que l'écran au repos.

## Conséquences

- Widgets : Horloge, Ce soir, À venir, Téléchargements, Ampli, Météo, Maison
  (8 capteurs au plus). « Horloge » seule : grande horloge centrée.
- **Mode écran de l'appli Android** (remplace Fully Kiosk, dont la
  luminosité et le pilotage à distance demandent la licence PLUS) : la page
  `/ecran` dans une WebView plein écran, toujours allumée ; l'appli expose à
  la page le même pont `window.fully.setScreenBrightness` que Fully, la page
  n'a donc pas changé. Démarrage avec la tablette en devenant l'appli
  d'accueil d'Android (alias désactivé hors mode écran). Pas de verrouillage
  strict : il exigerait une tablette réinitialisée. Le verrouillage pendant
  un film par Fully (`fully_kiosk.py`) reste possible pour qui a la licence.
