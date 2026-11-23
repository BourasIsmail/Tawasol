#!/usr/bin/env python3
"""Génère les SQL de mise à jour d'une base TAWASSOL déjà chargée, à partir d'une reprise Suivi RH refaite sur une copie locale.

    scripts/suivirh-maj-sql.py <base_reprise> <dossier_sortie> [utilisateur] [mot_de_passe]

<base_reprise>  base TAWASSOL issue de la reprise du dernier export Suivi RH (copie locale de travail, jamais la base réelle).

Produit :
  maj_conges.sql    congés : ajoute les congés absents, aligne le STATUT (et les dates) des congés repris de Suivi RH.
  maj_missions.sql  missions propres : ajoute les missions absentes, aligne le STATUT des missions reprises.

Garanties :
  * rejouables, indexés par le numéro Suivi RH (id_legacy) et le matricule : indépendants des identifiants internes ;
  * s'arrêtent dès la première ligne si la base n'est pas TAWASSOL ;
  * ne modifient QUE les lignes reprises de Suivi RH et jamais celles qui ont déjà une action faite dans TAWASSOL (historique non migré) ;
  * ne citent jamais deux fois une table temporaire dans une requête (MySQL #1137).
Ils contiennent des données personnelles : ne jamais les commiter.
"""
import json
import subprocess
import sys

src, out = sys.argv[1], sys.argv[2]
user = sys.argv[3] if len(sys.argv) > 3 else 'tw'
pwd = sys.argv[4] if len(sys.argv) > 4 else 'tw'


def run(sql):
    cmd = ['mysql', '-u' + user, '-p' + pwd, '-N', '--default-character-set=utf8mb4', src, '-e', sql]
    r = subprocess.run(cmd, capture_output=True, text=True, check=True).stdout
    rows = []
    for l in r.split('\n'):
        if not l:
            continue
        rows.append([None if c == 'NULL' else c.replace('\\n', '\n').replace('\\t', '\t').replace('\\\\', '\\') for c in l.split('\t')])
    return rows


def q(v):
    return 'NULL' if v is None else "'" + str(v).replace('\\', '\\\\').replace("'", "''") + "'"


def n(v):
    return 'NULL' if v is None or v == '' else str(v)


def tmp_table(name, colonnes):
    return "CREATE TEMPORARY TABLE %s (%s) DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;" % (name, colonnes)


def inserts(table, cols, valeurs, taille=300):
    return ["INSERT INTO %s (%s) VALUES %s;" % (table, cols, ",".join(valeurs[i:i + taille])) for i in range(0, len(valeurs), taille)]


# ------------------------------------------------------------------ congés
conges = run("""SELECT d.id_legacy, p.matricule, rp.matricule, td.code, d.objet, d.description, d.statut,
       CAST(d.cree_le AS CHAR), CAST(d.modifie_le AS CHAR), CAST(d.date_debut AS CHAR), CAST(d.date_fin AS CHAR), d.nb_jours, d.donnees_json,
       (SELECT SUBSTRING_INDEX(SUBSTRING_INDEX(h.commentaire, ' : ', -1), ')', 1) FROM demande_historique h WHERE h.demande_id = d.id AND h.migre = 1 ORDER BY h.seq LIMIT 1)
  FROM demande d JOIN personnel p ON p.id = d.personnel_id JOIN type_demande td ON td.id = d.type_demande_id
  LEFT JOIN personnel rp ON rp.id = JSON_UNQUOTE(JSON_EXTRACT(d.donnees_json, '$.remplacantId'))
 WHERE d.source_legacy = 'conge' ORDER BY d.id_legacy""")
vals = []
for r in conges:
    idl, mat, rmat, tcode, objet, desc, statut, cree, modif, deb, fin, nbj, js, orig = r
    try:
        j = json.loads(js) if js else {}
    except ValueError:
        j = {}
    j.pop('remplacantId', None)   # identifiant interne : remplacé à l'import par celui du remplaçant (matricule)
    vals.append("(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)" % (idl, q(mat), q(rmat), q(tcode), q(objet), q(desc), q(statut), q(cree), q(modif), q(deb), q(fin), n(nbj),
                                                               q(json.dumps(j, ensure_ascii=False)), q(orig)))
o = ["-- TAWASSOL : congés repris de Suivi RH (%d) : ajout des congés absents, alignement du statut et des dates. Rejouable." % len(vals),
     "-- A charger dans la base TAWASSOL, APRÈS les migrations, AVANT maj_soldes_conge.sql. Données personnelles : ne pas diffuser.",
     "SET NAMES utf8mb4;",
     "-- GARDE-FOU : s'arrête ici si la base sélectionnée n'est pas TAWASSOL.",
     "SELECT COUNT(id_legacy) AS garde_base_tawassol FROM demande;",
     "SELECT statut, COUNT(*) AS conges_avant FROM demande WHERE source_legacy = 'conge' GROUP BY statut;",
     "DROP TEMPORARY TABLE IF EXISTS tmp_conge;",
     tmp_table("tmp_conge", "id_legacy BIGINT NOT NULL, mat VARCHAR(20) NOT NULL, remp_mat VARCHAR(20) NULL, type_code VARCHAR(40) NOT NULL, objet VARCHAR(255) NOT NULL, description TEXT NULL, "
                           "statut VARCHAR(20) NOT NULL, cree_le DATETIME NOT NULL, modifie_le DATETIME NULL, date_debut DATE NULL, date_fin DATE NULL, nb_jours DECIMAL(6,1) NULL, "
                           "donnees LONGTEXT NULL, statut_origine VARCHAR(30) NULL, PRIMARY KEY (id_legacy), KEY (mat)")]
o += inserts("tmp_conge", "id_legacy, mat, remp_mat, type_code, objet, description, statut, cree_le, modifie_le, date_debut, date_fin, nb_jours, donnees, statut_origine", vals)
o += ["-- contrôle : matricules du fichier absents de cette base (ces congés ne sont pas ajoutés)",
      "SELECT COUNT(*) AS matricules_inconnus FROM tmp_conge t LEFT JOIN personnel p ON p.matricule = t.mat WHERE p.id IS NULL;",
      "-- 1. congés absents de cette base : ajoutés",
      "INSERT INTO demande (id, numero, personnel_id, type_demande_id, objet, description, statut, cree_le, modifie_le, date_debut, date_fin, nb_jours, donnees_json, id_legacy, source_legacy) "
      "SELECT UUID(), NULL, p.id, td.id, t.objet, t.description, t.statut, t.cree_le, t.modifie_le, t.date_debut, t.date_fin, t.nb_jours, "
      "IF(rp.id IS NULL, t.donnees, JSON_SET(t.donnees, '$.remplacantId', rp.id)), t.id_legacy, 'conge' "
      "FROM tmp_conge t JOIN personnel p ON p.matricule = t.mat JOIN type_demande td ON td.code = t.type_code LEFT JOIN personnel rp ON rp.matricule = t.remp_mat "
      "WHERE NOT EXISTS (SELECT 1 FROM demande d WHERE d.source_legacy = 'conge' AND d.id_legacy = t.id_legacy);",
      "INSERT INTO demande_historique (id, demande_id, acteur_id, ancien_statut, nouveau_statut, commentaire, migre) "
      "SELECT UUID(), d.id, NULL, NULL, t.statut, CONCAT('Repris de Suivi RH (statut d''origine : ', COALESCE(t.statut_origine, '?'), ')'), 1 "
      "FROM tmp_conge t JOIN demande d ON d.source_legacy = 'conge' AND d.id_legacy = t.id_legacy "
      "WHERE NOT EXISTS (SELECT 1 FROM demande_historique h WHERE h.demande_id = d.id);",
      "-- 2. statut différent de Suivi RH : une ligne d'historique, puis alignement. Une demande déjà traitée dans TAWASSOL (historique non migré) n'est jamais modifiée.",
      "INSERT INTO demande_historique (id, demande_id, acteur_id, ancien_statut, nouveau_statut, commentaire, migre) "
      "SELECT UUID(), d.id, NULL, d.statut, t.statut, CONCAT('Statut aligné sur Suivi RH (statut d''origine : ', COALESCE(t.statut_origine, '?'), ')'), 1 "
      "FROM tmp_conge t JOIN demande d ON d.source_legacy = 'conge' AND d.id_legacy = t.id_legacy "
      "WHERE d.statut <> t.statut AND NOT EXISTS (SELECT 1 FROM demande_historique h WHERE h.demande_id = d.id AND h.migre = 0);",
      "UPDATE demande d JOIN tmp_conge t ON d.source_legacy = 'conge' AND d.id_legacy = t.id_legacy "
      "SET d.statut = t.statut, d.date_debut = t.date_debut, d.date_fin = t.date_fin, d.nb_jours = t.nb_jours, d.modifie_le = COALESCE(t.modifie_le, d.modifie_le) "
      "WHERE (d.statut <> t.statut OR NOT (d.date_debut <=> t.date_debut) OR NOT (d.date_fin <=> t.date_fin)) "
      "AND NOT EXISTS (SELECT 1 FROM demande_historique h WHERE h.demande_id = d.id AND h.migre = 0);",
      "SELECT statut, COUNT(*) AS conges_apres FROM demande WHERE source_legacy = 'conge' GROUP BY statut;",
      "DROP TEMPORARY TABLE IF EXISTS tmp_conge;"]
open(out + '/maj_conges.sql', 'w', encoding='utf8').write('\n'.join(o) + '\n')
print('maj_conges.sql : %d congés' % len(vals))

# ------------------------------------------------------------------ missions propres
missions = run("""SELECT m.id_legacy, p.matricule, dd.symbole, da.symbole, mt.code, pf.code, m.objet, CAST(m.date_depart AS CHAR), CAST(m.date_retour AS CHAR), m.annee, m.statut,
       m.numero_ordm_legacy, m.numero_etat_legacy, m.anomalie_numero, CAST(m.date_ordm AS CHAR), m.nombre_repas_taux_1, m.indemnite_taux_1, m.nombre_repas_taux_2, m.indemnite_taux_2,
       m.montant_indemnites, m.deplacement_remboursable, m.frais_transport, m.vehicule_immatriculation, m.vehicule_nom, m.distance_km, m.nombre_trajets, m.taux_km, m.montant_km, m.montant_total,
       m.date_validation_approximative, m.modifie, m.retour_non_renseigne, m.anomalie_depart_arrivee, m.ecart_moteur_historique, CAST(m.supprime_le AS CHAR), CAST(m.cree_le AS CHAR), CAST(m.modifie_le AS CHAR),
       (SELECT SUBSTRING_INDEX(SUBSTRING_INDEX(h.commentaire, ' : ', -1), ')', 1) FROM ordre_mission_historique h WHERE h.ordre_mission_id = m.id AND h.migre = 1 ORDER BY h.seq LIMIT 1)
  FROM ordre_mission m JOIN personnel p ON p.id = m.personnel_id LEFT JOIN delegation_province dd ON dd.id = m.depart_delegation_id LEFT JOIN delegation_province da ON da.id = m.arrival_delegation_id
  LEFT JOIN moyen_transport mt ON mt.id = m.moyen_transport_id LEFT JOIN puissance_fiscale pf ON pf.id = m.puissance_fiscale_id
 WHERE m.source_legacy = 'propre' ORDER BY m.id_legacy""")
vals = ["(" + ",".join([n(r[0]), q(r[1]), q(r[2]), q(r[3]), q(r[4]), q(r[5]), q(r[6]), q(r[7]), q(r[8]), n(r[9]), q(r[10]), q(r[11]), q(r[12]), q(r[13]), q(r[14])]
                       + [n(x) if i not in (22, 23) else q(x) for i, x in enumerate(r[15:34], 15)] + [q(r[34]), q(r[35]), q(r[36]), q(r[37])]) + ")" for r in missions]
cols = ("id_legacy, mat, dep_sym, arr_sym, moyen, puissance, objet, date_depart, date_retour, annee, statut, num_ordm, num_etat, anomalie_numero, date_ordm, repas1, ind1, repas2, ind2, "
        "montant_ind, remboursable, frais, immat, voiture, distance, trajets, taux_km, montant_km, montant_total, date_val_approx, modifie, retour_absent, depart_egal, ecart_moteur, "
        "supprime_le, cree_le, modifie_le, statut_origine")
o = ["-- TAWASSOL : missions propres reprises de Suivi RH (%d) : ajout des missions absentes, alignement du statut. Rejouable." % len(vals),
     "-- A charger dans la base TAWASSOL, APRÈS les migrations. Données personnelles : ne pas diffuser.",
     "SET NAMES utf8mb4;",
     "-- GARDE-FOU : s'arrête ici si la base sélectionnée n'est pas TAWASSOL.",
     "SELECT COUNT(id_legacy) AS garde_base_tawassol FROM ordre_mission;",
     "SELECT statut, COUNT(*) AS missions_avant FROM ordre_mission WHERE source_legacy = 'propre' GROUP BY statut;",
     "DROP TEMPORARY TABLE IF EXISTS tmp_mission;",
     tmp_table("tmp_mission", "id_legacy BIGINT NOT NULL, mat VARCHAR(20) NOT NULL, dep_sym VARCHAR(40) NULL, arr_sym VARCHAR(40) NULL, moyen VARCHAR(40) NULL, puissance VARCHAR(40) NULL, "
                              "objet TEXT NOT NULL, date_depart DATETIME NOT NULL, date_retour DATETIME NULL, annee SMALLINT NOT NULL, statut VARCHAR(30) NOT NULL, num_ordm VARCHAR(60) NULL, "
                              "num_etat VARCHAR(60) NULL, anomalie_numero VARCHAR(20) NOT NULL, date_ordm DATE NULL, repas1 INT NOT NULL, ind1 DECIMAL(10,2) NOT NULL, repas2 INT NOT NULL, "
                              "ind2 DECIMAL(10,2) NOT NULL, montant_ind DECIMAL(10,2) NOT NULL, remboursable TINYINT NOT NULL, frais DECIMAL(10,2) NOT NULL, immat VARCHAR(150) NULL, "
                              "voiture VARCHAR(150) NULL, distance DECIMAL(8,2) NULL, trajets INT NULL, taux_km DECIMAL(6,2) NULL, montant_km DECIMAL(10,2) NOT NULL, "
                              "montant_total DECIMAL(10,2) NOT NULL, date_val_approx TINYINT NOT NULL, modifie TINYINT NOT NULL, retour_absent TINYINT NOT NULL, depart_egal TINYINT NOT NULL, "
                              "ecart_moteur TINYINT NOT NULL, supprime_le DATETIME NULL, cree_le DATETIME NOT NULL, modifie_le DATETIME NULL, statut_origine VARCHAR(30) NULL, "
                              "PRIMARY KEY (id_legacy), KEY (mat)")]
o += inserts("tmp_mission", cols, vals, 200)
o += ["SELECT COUNT(*) AS matricules_inconnus FROM tmp_mission t LEFT JOIN personnel p ON p.matricule = t.mat WHERE p.id IS NULL;",
      "-- 1. missions absentes de cette base : ajoutées",
      "INSERT INTO ordre_mission (id, personnel_id, depart_delegation_id, arrival_delegation_id, moyen_transport_id, objet, date_depart, date_retour, annee, statut, numero_ordm_legacy, numero_etat_legacy, "
      "anomalie_numero, date_ordm, nombre_repas_taux_1, indemnite_taux_1, nombre_repas_taux_2, indemnite_taux_2, montant_indemnites, deplacement_remboursable, frais_transport, "
      "vehicule_immatriculation, vehicule_nom, puissance_fiscale_id, distance_km, nombre_trajets, taux_km, montant_km, montant_total, origine, source_legacy, id_legacy, "
      "date_validation_approximative, modifie, retour_non_renseigne, anomalie_depart_arrivee, ecart_moteur_historique, supprime_le, cree_le, modifie_le) "
      "SELECT UUID(), p.id, dd.id, da.id, mt.id, t.objet, t.date_depart, t.date_retour, t.annee, t.statut, t.num_ordm, t.num_etat, t.anomalie_numero, t.date_ordm, t.repas1, t.ind1, t.repas2, t.ind2, "
      "t.montant_ind, t.remboursable, t.frais, t.immat, t.voiture, pf.id, t.distance, t.trajets, t.taux_km, t.montant_km, t.montant_total, 'saisie', 'propre', t.id_legacy, "
      "t.date_val_approx, t.modifie, t.retour_absent, t.depart_egal, t.ecart_moteur, t.supprime_le, t.cree_le, COALESCE(t.modifie_le, t.cree_le) "
      "FROM tmp_mission t JOIN personnel p ON p.matricule = t.mat LEFT JOIN delegation_province dd ON dd.symbole = t.dep_sym LEFT JOIN delegation_province da ON da.symbole = t.arr_sym "
      "LEFT JOIN moyen_transport mt ON mt.code = t.moyen LEFT JOIN puissance_fiscale pf ON pf.code = t.puissance "
      "WHERE NOT EXISTS (SELECT 1 FROM ordre_mission m WHERE m.source_legacy = 'propre' AND m.id_legacy = t.id_legacy);",
      "INSERT INTO ordre_mission_historique (id, ordre_mission_id, acteur_id, ancien_statut, nouveau_statut, commentaire, migre, cree_le) "
      "SELECT UUID(), m.id, NULL, NULL, t.statut, CONCAT('Repris de Suivi RH (statut d''origine : ', COALESCE(t.statut_origine, '?'), ')'), 1, COALESCE(t.modifie_le, t.date_depart) "
      "FROM tmp_mission t JOIN ordre_mission m ON m.source_legacy = 'propre' AND m.id_legacy = t.id_legacy "
      "WHERE NOT EXISTS (SELECT 1 FROM ordre_mission_historique h WHERE h.ordre_mission_id = m.id);",
      "-- 2. statut différent de Suivi RH : historique puis alignement. Une mission déjà traitée dans TAWASSOL (historique non migré) n'est jamais modifiée.",
      "INSERT INTO ordre_mission_historique (id, ordre_mission_id, acteur_id, ancien_statut, nouveau_statut, commentaire, migre, cree_le) "
      "SELECT UUID(), m.id, NULL, m.statut, t.statut, CONCAT('Statut aligné sur Suivi RH (statut d''origine : ', COALESCE(t.statut_origine, '?'), ')'), 1, NOW() "
      "FROM tmp_mission t JOIN ordre_mission m ON m.source_legacy = 'propre' AND m.id_legacy = t.id_legacy "
      "WHERE m.statut <> t.statut AND NOT EXISTS (SELECT 1 FROM ordre_mission_historique h WHERE h.ordre_mission_id = m.id AND h.migre = 0);",
      "UPDATE ordre_mission m JOIN tmp_mission t ON m.source_legacy = 'propre' AND m.id_legacy = t.id_legacy "
      "SET m.statut = t.statut, m.modifie = t.modifie, m.date_validation_approximative = t.date_val_approx, m.supprime_le = t.supprime_le, m.modifie_le = COALESCE(t.modifie_le, m.modifie_le) "
      "WHERE (m.statut <> t.statut OR NOT (m.supprime_le <=> t.supprime_le)) "
      "AND NOT EXISTS (SELECT 1 FROM ordre_mission_historique h WHERE h.ordre_mission_id = m.id AND h.migre = 0);",
      "SELECT statut, COUNT(*) AS missions_apres FROM ordre_mission WHERE source_legacy = 'propre' GROUP BY statut;",
      "DROP TEMPORARY TABLE IF EXISTS tmp_mission;"]
open(out + '/maj_missions.sql', 'w', encoding='utf8').write('\n'.join(o) + '\n')
print('maj_missions.sql : %d missions' % len(vals))
