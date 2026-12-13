# Partager ta médiathèque : ouvrir Jellyfin sur Internet

Avec *Réglages › Partages*, tu invites un proche à regarder tes films et tes
séries depuis chez lui. ArrMada lui crée un compte Jellyfin aux droits
verrouillés ; lui installe l'appli **Jellyfin** sur sa TV ou son téléphone.

Avant d'inviter quelqu'un, une seule chose est à faire de ton côté : rendre
**Jellyfin** joignable depuis Internet. Ce guide explique comment, et
surtout quoi ne pas faire.

> **La règle d'or : tu publies Jellyfin, jamais ArrMada.**
> ArrMada pilote toute ton installation (téléchargements, fichiers, clés).
> Son port ne doit jamais être ouvert sur Internet. Le partage n'en a pas
> besoin : tes invités ne parlent qu'à Jellyfin.

## 1. Ce qu'il te faut

| Élément | À quoi ça sert |
|---|---|
| Un **nom de domaine** (ou un nom gratuit type DuckDNS) | l'adresse que tes invités saisiront, par exemple `films.exemple.fr` |
| Un **reverse proxy** avec HTTPS | le « concierge » : il reçoit les visiteurs à la porte, vérifie qu'ils parlent en chiffré, et les conduit à Jellyfin |
| Le **port 443** ouvert sur ta box, redirigé vers le reverse proxy | la seule porte ouverte sur Internet |

Si tu as un Synology, le reverse proxy est déjà là : *Panneau de
configuration › Portail de connexion › Avancé › Proxy inversé*. Sur Unraid ou
Linux, les plus simples sont **Caddy** et **Nginx Proxy Manager** : ils
obtiennent et renouvellent le certificat HTTPS tout seuls.

Le reverse proxy doit envoyer `https://films.exemple.fr` vers
`http://<adresse du NAS>:8096` (le port de Jellyfin), avec les **WebSockets
activés**.

**HTTPS est obligatoire** : ArrMada refuse une adresse en `http://`. Sans
chiffrement, le mot de passe de tes invités circulerait en clair.

## 2. Déclarer le reverse proxy dans Jellyfin (important)

Dans Jellyfin : *Tableau de bord › Réseau › Proxys connus*, ajoute l'adresse
IP de ton reverse proxy, puis redémarre Jellyfin.

**Pourquoi c'est important.** Sans ce réglage, Jellyfin croit que toutes les
connexions viennent du reverse proxy, donc de chez toi. Résultat : il prend
tes invités pour des appareils de la maison et **n'applique pas le plafond
de débit**. Rien ne te prévient, sauf ArrMada : la page Partages affiche un
avertissement tant qu'aucun proxy n'est déclaré.

## 3. Saisir l'adresse dans ArrMada

*Réglages › Partages › Adresse depuis Internet* : saisis
`https://films.exemple.fr`, **Enregistrer**, puis **Tester**.

Le test vérifie que cette adresse mène bien à **ton** Jellyfin.

**Le test échoue alors que tout est bien réglé ?** C'est fréquent : le test
part de ton serveur, et certaines box refusent qu'un appareil de la maison
joigne la maison par son adresse Internet (le « hairpin »). Vérifie depuis
un téléphone en 4G, Wi-Fi coupé : si l'adresse affiche Jellyfin, c'est bon.
L'échec du test n'empêche pas d'inviter.

## 4. Inviter

**Inviter quelqu'un** : un prénom, ce qu'il peut regarder, et c'est tout.
ArrMada te donne un texte à lui envoyer (adresse, identifiant, mot de passe).

- **Le mot de passe n'est affiché qu'une fois.** Perdu ? *Nouveau mot de
  passe* en génère un autre ; l'ancien ne marche plus.
- **Débit maximum** (8 Mb/s par défaut) : une bonne image en 1080p. Tes
  films 4K sont bien trop lourds pour sortir de chez toi tels quels : le
  serveur les convertit à la volée.
- **Appareils connectés en même temps** (2 par défaut) : par exemple sa TV
  et son téléphone. Attention, Jellyfin compte les appareils *connectés*,
  pas les lectures en cours.
- **Fin de l'accès** : facultative. Passé la date, le compte est coupé tout
  seul (dans le quart d'heure).

### Ce qu'il peut regarder : trois choix

- **Toute la médiathèque**.
- **Certaines bibliothèques** : par exemple « Films » mais pas « Séries ».
- **Une sélection de titres** : seulement les films et séries que tu choisis.
  Après la création, clique sur l'icône de liste de sa ligne (*Choisir les
  titres*), cherche un titre, **Ajouter**, puis **Enregistrer**. Pour une
  série, tous les épisodes sont inclus, y compris ceux qui sortiront plus
  tard. 500 titres au plus par invité.

Plus rapide pour un titre précis : sur la fiche du film ou de la série,
menu **⋯ › Partager avec…**, coche les invités concernés, **Enregistrer**.
Seuls les invités limités à une sélection de titres sont cochables ; pour les
autres, le périmètre se change dans *Réglages › Partages*.

**Les mêmes titres pour plusieurs invités : les listes.** Dans *Réglages ›
Partages › Listes de titres*, **Nouvelle liste** (« Dessins animés »), puis
choisis ses titres. Pour abonner un invité, ouvre *Choisir les titres* sur sa
ligne et coche la liste. Ensuite tu ne touches plus qu'à la liste : un titre
ajouté ou retiré vaut pour tous les abonnés. Un invité voit ses titres propres
**plus** ceux de ses listes. Supprimer une liste retire ses titres à ses
abonnés, pas ceux que tu leur avais choisis à part.

À savoir sur la sélection de titres :

- Tant que tu n'as rien choisi, l'invité **ne voit rien** (jamais tout).
- Un titre marqué **« pas encore disponible »** n'est pas encore dans
  Jellyfin (en cours de téléchargement, ou pas encore analysé). Il apparaîtra
  chez l'invité tout seul, dans le quart d'heure qui suit son arrivée.
- Pour y arriver, ArrMada pose une étiquette `arrmada-invite-…` sur les
  fiches concernées dans Jellyfin. Ne les retire pas à la main : elles sont
  reposées automatiquement. Tes propres étiquettes ne sont pas touchées.
- Si tu repasses l'invité sur « Toute la médiathèque » ou sur des
  bibliothèques, sa sélection est gardée de côté : tu la retrouves en
  revenant.

Ce qu'un invité ne peut pas faire : télécharger, supprimer, régler quoi que
ce soit, voir les autres comptes. Il n'a aucun accès à ArrMada.

## 5. Les pièges

| Piège | Ce qui se passe | Quoi faire |
|---|---|---|
| Pas de carte graphique (ni Quick Sync) | chaque lecture d'invité au-dessus du plafond est convertie par le processeur : une seule peut charger ta machine | active le transcodage matériel dans Jellyfin, ou limite le nombre d'invités |
| Débit montant faible (ADSL, 4G) | image qui se fige chez l'invité, et chez toi quand il regarde | baisse le débit maximum à 4 ou 2 Mb/s |
| Port d'ArrMada ouvert « pour tester » | toute ton installation est exposée | referme-le : le partage n'en a pas besoin |
| Compte supprimé à la main dans Jellyfin | l'invité apparaît « Introuvable dans Jellyfin » | supprime-le dans ArrMada, puis réinvite |
| Cinq mots de passe faux de suite | Jellyfin bloque le compte ; l'invité apparaît « Bloqué dans Jellyfin » | clique sur Débloquer, et génère un nouveau mot de passe s'il a perdu le sien |
| « Jellyfin n'a pas tout appliqué » après un choix de titres | la sélection est enregistrée, mais certaines fiches n'ont pas pu être étiquetées | rien : ArrMada réessaie seul toutes les 15 minutes |
| Invité « Bloqué par sécurité » | ArrMada a compté ce que ce compte voit dans Jellyfin : plus que sa sélection. Ta version de Jellyfin n'applique pas la restriction par titres ; le compte est coupé plutôt que de tout montrer | mets Jellyfin à jour. En attendant, modifie l'invité et passe-le sur « Certaines bibliothèques » : le blocage est levé aussitôt |
| Film remplacé par une meilleure version | il disparaît chez l'invité limité à des titres, le temps qu'ArrMada réétiquette la nouvelle fiche | rien : c'est rattrapé dans le quart d'heure |
| Jellyfin éteint | la page Partages l'indique ; rien ne peut être modifié ni supprimé | redémarre Jellyfin |

## 6. À qui partager

Ce partage est fait pour tes proches. Diffuser des œuvres protégées en
dehors de ton foyer n'est pas couvert par la copie privée : c'est à toi de
t'assurer que tu as le droit de partager ce que tu partages.

Technique : [ADR-024](adr/024-partage-invites.md).
