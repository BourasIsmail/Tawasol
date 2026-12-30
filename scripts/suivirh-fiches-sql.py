#!/usr/bin/env python3
"""Génère maj_fiches_agents.sql : met à jour les fiches agents d'une base TAWASSOL déjà chargée, d'après un export Suivi RH.

    scripts/suivirh-fiches-sql.py <base_source> <fichier_sortie.sql> [utilisateur] [mot_de_passe]

<base_source>  copie locale de travail dans laquelle l'export Suivi RH (dump .sql) a été chargé. Jamais la base réelle.

Le SQL produit :
  * s'arrête dès la première instruction si la base sélectionnée n'est pas TAWASSOL ;
  * produit deux fichiers : *_simulation.sql (modifie dans une transaction, affiche le rapport, ANNULE) et *_appliquer.sql (idem, puis COMMIT) ;
  * ne modifie QUE les agents repris de Suivi RH (id_legacy renseigné) ; ne crée ni ne supprime aucun agent ;
  * est rejouable (une seconde exécution ne trouve plus rien à changer) ;
  * ne cite jamais deux fois une table temporaire dans une même requête (MySQL #1137).
Il contient des données personnelles : ne jamais le commiter.
"""
import json
import subprocess
import sys

PARTICULES_FR = {"EL", "AL", "AIT", "AÏT", "BEN", "BENT", "OULD", "ABOU", "ABU", "BOU", "DE", "DU", "DES", "LA", "LE", "ES", "ECH", "EN", "ER", "ET", "ID", "IDER", "AZ", "ZAIT", "OU"}
PARTICULES_AR = {"ال", "أيت", "آيت", "بن", "ابن", "أبو", "بو", "ولد", "بنت", "ايت"}

src, out = sys.argv[1], sys.argv[2]
user = sys.argv[3] if len(sys.argv) > 3 else 'root'
pwd = sys.argv[4] if len(sys.argv) > 4 else None


def run(sql):
    cmd = ['mysql', '-u' + user] + (['-p' + pwd] if pwd else []) + ['-N', '-B', '--default-character-set=utf8mb4', src, '-e', sql]
    r = subprocess.run(cmd, capture_output=True, check=True).stdout.decode('utf8')   # octets : un \r dans un nom ne doit pas couper la ligne
    rows = []
    for l in r.split('\n'):
        if l:
            rows.append([None if c == 'NULL' else ' '.join(c.replace('\\n', ' ').replace('\\t', ' ').replace('\\\\', '\\').split()) for c in l.split('\t')])
    return rows


def q(v):
    return 'NULL' if v is None else "'" + str(v).replace('\\', '\\\\').replace("'", "''") + "'"


def n(v):
    return 'NULL' if v is None or v == '' else str(v)


def mots(s):
    return (s or '').split()


def split_fr(s):
    m = mots(s)
    if not m:
        return '', ''
    if len(m) == 1:
        return m[0], ''
    return ' '.join(m[:-1]), m[-1]


def split_ar(s):
    m = mots(s)
    if not m:
        return '', ''
    if len(m) == 1:
        return m[0], ''
    d = len(m) - 1
    if len(m) >= 3 and m[-2] in PARTICULES_AR:
        d = len(m) - 2
    return ' '.join(m[d:]), ' '.join(m[:d])


def trad(js, lang):
    if not js:
        return ''
    try:
        v = json.loads(js)
        return v if isinstance(v, str) else (v.get(lang) or '')
    except Exception:
        return js


def inserts(table, cols, valeurs, taille=300):
    return ["INSERT INTO %s (%s) VALUES %s;" % (table, cols, ",".join(valeurs[i:i + taille])) for i in range(0, len(valeurs), taille)]


grades = run("SELECT id, echelle, name_trans FROM grades ORDER BY id")
personnes = run("SELECT id, matricule, nom_prenom_fr, nom_prenom_ar, grade_id, affectation_id, situation_administrative_id, deleted_at IS NOT NULL FROM personnes ORDER BY id")

L = [
    "-- Mise à jour des fiches agents d'après l'export Suivi RH. Contient des données personnelles : ne pas commiter.",
    "-- GARDE-FOU : s'arrête ici si la base sélectionnée n'est pas TAWASSOL.",
    "SELECT COUNT(id_legacy) + COUNT(situation_service) + COUNT(nom_prenom_fr_legacy) AS garde_base_tawassol FROM personnel;",
    "",
    "SET NAMES utf8mb4;",
    "START TRANSACTION;",
    "",
    "CREATE TEMPORARY TABLE src_grade (id bigint PRIMARY KEY, echelle int NULL, nom_fr varchar(250), nom_ar varchar(250)) DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;",
]
L += inserts("src_grade", "id, echelle, nom_fr, nom_ar", ["(%s,%s,%s,%s)" % (g[0], n(g[1]), q(trad(g[2], 'fr')), q(trad(g[2], 'ar'))) for g in grades])
L += ["CREATE TEMPORARY TABLE src_pers (id bigint PRIMARY KEY, grade_id bigint NULL, affectation_id bigint NULL, sortie tinyint NOT NULL, nom_prenom_fr varchar(250), nom_prenom_ar varchar(250), nom_fr varchar(250), prenom_fr varchar(250), nom_ar varchar(250), prenom_ar varchar(250), matricule varchar(40)) DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;"]
vals = []
for p in personnes:
    nf, pf = split_fr(p[2])
    na, pa = split_ar(p[3])
    sortie = 1 if (p[6] == '2' or p[7] == '1') else 0
    vals.append("(%s,%s,%s,%d,%s,%s,%s,%s,%s,%s,%s)" % (p[0], n(p[4]), n(p[5]), sortie, q(p[2]), q(p[3]), q(nf), q(pf), q(na), q(pa), q(p[1])))
L += inserts("src_pers", "id, grade_id, affectation_id, sortie, nom_prenom_fr, nom_prenom_ar, nom_fr, prenom_fr, nom_ar, prenom_ar, matricule", vals)

L += [
    "",
    "-- 1. Grades absents de TAWASSOL (le code du grade est l'identifiant Suivi RH).",
    "INSERT INTO grade (id, code, libelle_fr, libelle_ar, echelle, id_legacy)",
    "SELECT UUID(), s.id, s.nom_fr, s.nom_ar, s.echelle, s.id FROM src_grade s",
    " WHERE s.id <= 2147483647 AND NOT EXISTS (SELECT 1 FROM grade g WHERE g.id_legacy = s.id OR g.code = s.id);",
    "SET @grades_crees = ROW_COUNT();",
    "",
    "-- 2. Échelle d'un grade modifiée dans Suivi RH.",
    "UPDATE grade g JOIN src_grade s ON s.id = g.id_legacy SET g.echelle = s.echelle WHERE NOT (g.echelle <=> s.echelle);",
    "SET @grades_echelle = ROW_COUNT();",
    "",
    "-- 3. Grade de l'agent (et échelle qui en découle).",
    "UPDATE personnel p JOIN src_pers s ON s.id = p.id_legacy JOIN grade g ON g.id_legacy = s.grade_id",
    "   SET p.grade_id = g.id, p.echelle = g.echelle",
    " WHERE s.grade_id IS NOT NULL AND (p.grade_id IS NULL OR p.grade_id <> g.id);",
    "SET @agents_grade = ROW_COUNT();",
    "",
    "-- 4. Noms : seulement quand le nom complet a changé dans Suivi RH depuis la reprise (le texte d'origine est conservé).",
    "UPDATE personnel p JOIN src_pers s ON s.id = p.id_legacy",
    "   SET p.nom_fr = s.nom_fr, p.prenom_fr = s.prenom_fr, p.nom_ar = s.nom_ar, p.prenom_ar = s.prenom_ar,",
    "       p.nom_prenom_fr_legacy = s.nom_prenom_fr, p.nom_prenom_ar_legacy = s.nom_prenom_ar",
    " WHERE s.nom_prenom_fr <> '' AND s.nom_prenom_ar <> ''",
    "   AND (NOT (p.nom_prenom_fr_legacy <=> s.nom_prenom_fr) OR NOT (p.nom_prenom_ar_legacy <=> s.nom_prenom_ar));",
    "SET @agents_noms = ROW_COUNT();",
    "",
    "-- 5. Sortie de service (ou suppression) dans Suivi RH : l'agent devient inactif.",
    "UPDATE personnel p JOIN src_pers s ON s.id = p.id_legacy",
    "   SET p.situation_service = 'sortie_de_service', p.est_actif = 0",
    " WHERE s.sortie = 1 AND p.situation_service = 'en_activite';",
    "SET @agents_sortis = ROW_COUNT();",
    "",
    "-- 6. Retour en activité : seulement les agents que la reprise avait marqués « sortie de service ».",
    "UPDATE personnel p JOIN src_pers s ON s.id = p.id_legacy",
    "   SET p.situation_service = 'en_activite', p.est_actif = 1",
    " WHERE s.sortie = 0 AND p.situation_service = 'sortie_de_service';",
    "SET @agents_revenus = ROW_COUNT();",
    "",
    "-- ---- Rapport (rien n'est encore validé) ----",
    "SELECT @grades_crees AS grades_crees, @grades_echelle AS grades_echelle_modifiee, @agents_grade AS agents_grade_modifie, @agents_noms AS agents_noms_modifies, @agents_sortis AS agents_sortis, @agents_revenus AS agents_revenus;",
    "",
    "-- Agents de Suivi RH absents de TAWASSOL (non créés par ce script, à traiter à part).",
    "SELECT COUNT(*) AS agents_suivirh_absents_de_tawassol FROM src_pers s WHERE s.sortie = 0 AND NOT EXISTS (SELECT 1 FROM personnel p WHERE p.id_legacy = s.id);",
    "",
    "-- Information : agents dont la délégation d'affectation diffère de Suivi RH (non modifiés ; matricules à contrôler).",
    "SELECT p.matricule FROM personnel p JOIN src_pers s ON s.id = p.id_legacy JOIN structure st ON st.id = p.structure_id JOIN delegation_province d ON d.id = st.delegation_id",
    " WHERE s.sortie = 0 AND s.affectation_id IS NOT NULL AND d.id_legacy IS NOT NULL AND d.id_legacy <> s.affectation_id ORDER BY p.matricule;",
    "",
    "DROP TEMPORARY TABLE src_grade;",
    "DROP TEMPORARY TABLE src_pers;",
]
for suffixe, fin, entete in (('simulation', 'ROLLBACK;', "-- SIMULATION : fait les modifications, affiche le rapport puis ANNULE tout (ROLLBACK). Rien n'est modifié."),
                             ('appliquer', 'COMMIT;', "-- APPLICATION : valide les modifications (COMMIT). À n'exécuter qu'après avoir lu le rapport de la simulation.")):
    open(out.replace('.sql', '_%s.sql' % suffixe), 'w', encoding='utf8').write("\n".join([L[0], entete] + L[1:] + [fin]) + "\n")
print(len(grades), "grades,", len(personnes), "personnes")
