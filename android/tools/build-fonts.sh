#!/bin/bash
#===============================================================================
# @name        : build-fonts.sh
# @description : Fabrique les polices embarquées dans l'appli (thèmes Cinéma,
#                Rail, Mosaïque) à partir des polices variables de Google Fonts :
#                une graisse fixe par fichier, réduite aux caractères latins.
# @author      : ArrMada
# @version     : 1.0.0
# @date        : 2026-12-11
# @usage       : ./tools/build-fonts.sh
#===============================================================================
#
# Pourquoi ce script : les fichiers de app/src/main/res/font/ sont des
# dérivés (une police variable complète pèse 150 à 900 Ko, un dérivé 45 à
# 85 Ko). Le script garde la recette : à relancer pour ajouter une graisse
# ou un caractère, pas à chaque build (les .ttf produits sont dans git).
#
# Prérequis : python3, accès à raw.githubusercontent.com et à PyPI
#             (fonttools est installé dans un environnement jetable).
# Variable  : FONT_PYTHON  python qui a déjà fonttools (évite l'installation)
#
# Licence   : toutes ces polices sont sous SIL OFL 1.1 (android/licenses/).
#             « Playfair Display » est un nom réservé : le dérivé est renommé
#             « ArrMada Display » dans le fichier, comme la licence l'exige.
#
# Codes retour : 0 succès | 1 erreur | 3 dépendance manquante
#===============================================================================

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
readonly SCRIPT_DIR
readonly OUT_DIR="${SCRIPT_DIR}/../app/src/main/res/font"
readonly SOURCE="https://raw.githubusercontent.com/google/fonts/main/ofl"
# Latin de base et étendu (accents français, œ, Œ…), ponctuation, €, ™, flèches, −, ×, …
readonly UNICODES="U+0020-007E,U+00A0-017F,U+2010-2027,U+2030-203A,U+20AC,U+2122,U+2190-2193,U+2212,U+00D7"

log_info()  { printf '%s [INFO ] %s\n' "$(date '+%F %T')" "$*"; }
log_error() { printf '%s [ERROR] %s\n' "$(date '+%F %T')" "$*" >&2; }

WORK_DIR="$(mktemp -d)"
readonly WORK_DIR
trap 'rm -rf "$WORK_DIR"' EXIT

command -v python3 >/dev/null || { log_error "python3 introuvable"; exit 3; }

# Environnement Python jetable avec fonttools, sauf si on en fournit un
PYTHON="${FONT_PYTHON:-}"
if [[ -z "$PYTHON" ]]; then
    log_info "Installation de fonttools dans un environnement jetable"
    python3 -m venv "${WORK_DIR}/venv"
    "${WORK_DIR}/venv/bin/pip" install --quiet fonttools
    PYTHON="${WORK_DIR}/venv/bin/python"
fi

#-------------------------------------------------------------------------------
# build <dossier Google Fonts> <fichier source> <fichier produit> <axes> [nom]
#   axes : « wght=500 » ou « wght=700,opsz=14 » (un axe non cité reste variable,
#          donc on les cite tous) ; nom : nouveau nom de famille (nom réservé)
#-------------------------------------------------------------------------------
build() {
    local family="$1" source="$2" target="$3" axes="$4" rename="${5:-}"
    local variable="${WORK_DIR}/${source}"
    # Les noms de Google Fonts portent des crochets (« Geist[wght].ttf ») : encodés
    # dans l'adresse, et -g pour que curl n'y voie pas une plage à développer
    local name="${source//[/%5B}"
    name="${name//]/%5D}"
    if [[ ! -f "$variable" ]]; then
        curl -gfsSL --retry 3 -o "$variable" "${SOURCE}/${family}/${name}" \
            || { log_error "Téléchargement impossible : ${family}/${source}"; exit 1; }
    fi
    # -I : python n'importe rien depuis le dossier courant (fichiers téléchargés = données)
    "$PYTHON" -I - "$variable" "${OUT_DIR}/${target}" "$axes" "$UNICODES" "$rename" <<'PY'
import sys
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer
from fontTools.subset import Subsetter, Options, parse_unicodes

source, target, axes, unicodes, rename = sys.argv[1:6]
font = TTFont(source)
font = instancer.instantiateVariableFont(font, {k: float(v) for k, v in (a.split("=") for a in axes.split(","))})
options = Options()
options.layout_features = ["kern", "liga", "locl", "mark", "mkmk", "ccmp"]  # crénage, ligatures, accents
options.name_IDs = ["*"]
subsetter = Subsetter(options)
subsetter.populate(unicodes=parse_unicodes(unicodes))
subsetter.subset(font)
if rename:
    # Nom réservé par la licence : le dérivé prend un autre nom (table « name »)
    for record in font["name"].names:
        if record.nameID in (1, 3, 4, 6, 16):
            record.string = rename if record.nameID != 6 else rename.replace(" ", "")
font.save(target)
PY
    log_info "$(printf '%-28s %6s octets' "$target" "$(stat -c %s "${OUT_DIR}/${target}")")"
}

mkdir -p "$OUT_DIR"

# Cinéma : Geist (texte), Unbounded (grands titres)
build geist "Geist[wght].ttf" geist_regular.ttf  "wght=400"
build geist "Geist[wght].ttf" geist_medium.ttf   "wght=500"
build geist "Geist[wght].ttf" geist_semibold.ttf "wght=600"
build geist "Geist[wght].ttf" geist_bold.ttf     "wght=700"
build unbounded "Unbounded[wght].ttf" unbounded_medium.ttf "wght=500"

# Rail : DM Sans (taille optique 14 : dessinée pour du texte d'interface)
build dmsans "DMSans[opsz,wght].ttf" dmsans_regular.ttf "wght=400,opsz=14"
build dmsans "DMSans[opsz,wght].ttf" dmsans_medium.ttf  "wght=500,opsz=14"
build dmsans "DMSans[opsz,wght].ttf" dmsans_bold.ttf    "wght=700,opsz=14"

# Mosaïque : Bricolage Grotesque (titres de tuiles), Playfair Display italique (grands titres)
build bricolagegrotesque "BricolageGrotesque[opsz,wdth,wght].ttf" bricolage_bold.ttf      "wght=700,opsz=24,wdth=100"
build bricolagegrotesque "BricolageGrotesque[opsz,wdth,wght].ttf" bricolage_extrabold.ttf "wght=800,opsz=24,wdth=100"
build playfairdisplay "PlayfairDisplay-Italic[wght].ttf" playfair_blackitalic.ttf "wght=900" "ArrMada Display"

total=$(du -cb "${OUT_DIR}"/*.ttf | tail -1 | cut -f1)
log_info "Total : ${total} octets dans ${OUT_DIR}"
if (( total > 1000000 )); then
    log_error "Plus de 1 Mo de polices : enlever une graisse"
    exit 1
fi
