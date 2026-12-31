package ma.entraide.tawassol.imports;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.util.Map;
import ma.entraide.tawassol.support.IntegrationTestBase;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Import des fichiers mensuels au format natif de la RH (Personnel, paie, prêts) : aucune correspondance de colonnes. */
class ImportRhIT extends IntegrationTestBase {
    String s1, pA, pB, pRh, tRh, tA, mA, mB, mRh;

    @BeforeEach
    void fixture() throws Exception {
        s1 = data.structure(data.delegation("RH1"), null, "RHS1");
        pA = data.personnel(s1, "Rha"); pB = data.personnel(s1, "Rhb"); pRh = data.personnel(s1, "Rhadm");
        data.user("rha", "agent", pA, false); data.user("rhb", "agent", pB, false); data.user("rhadm", "admin", pRh, false);
        mA = jdbc.queryForObject("SELECT matricule FROM personnel WHERE id = ?", String.class, pA);
        mB = jdbc.queryForObject("SELECT matricule FROM personnel WHERE id = ?", String.class, pB);
        mRh = jdbc.queryForObject("SELECT matricule FROM personnel WHERE id = ?", String.class, pRh);
        tRh = bearer("rhadm"); tA = bearer("rha");
    }

    byte[] xlsx(Object[]... lignes) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sh = wb.createSheet("Feuil1");
            for (int i = 0; i < lignes.length; i++) {
                Row r = sh.createRow(i);
                for (int c = 0; c < lignes[i].length; c++) {
                    Object o = lignes[i][c];
                    if (o instanceof Number n) r.createCell(c).setCellValue(n.doubleValue()); else if (o != null) r.createCell(c).setCellValue(o.toString());
                }
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    ResultActions post(String path, String type, byte[] contenu, String nom) throws Exception {
        return mvc.perform(multipart(path).file(new MockMultipartFile("fichier", nom, "application/octet-stream", contenu)).param("type", type).param("profil", "rh").header("Authorization", tRh));
    }

    String importer(String type, byte[] f, String nom) throws Exception {
        JsonNode lot = json.readTree(post("/api/v1/admin/imports", type, f, nom).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        return lot.get("id").asText();
    }

    void publier(String id) throws Exception { send(HttpMethod.POST, "/api/v1/admin/imports/lots/" + id + "/publier", tRh, null).andExpect(status().isOk()); }

    @Test void paie_periodeLueDansLeFichier_decimalesAvecPoint_rubriquesConservees() throws Exception {
        byte[] f = xlsx(new Object[] {"ANNEE", "MOIS", "MAT", "SOM", "NOM PRENOM", "LIBELLE GRADE", "ECH", "00Net", "00Rappel", "01Brut", "09Allocations Familiales ENTRAIDE", "18Retenue Mutuelle", "28CAM"},
                new Object[] {2026, 12, mA.toLowerCase(), 1, "A", "G", 3, 14250.75, 250, 20000, 300, 120.5, 500},
                new Object[] {2026, 12, "ZZ999", 2, "B", "G", 3, 9000, null, 12000, null, null, null});
        post("/api/v1/admin/imports/controle", "salaire", f, "paie202612.xlsx").andExpect(status().isOk()).andExpect(jsonPath("$.rapport.valides").value(1)).andExpect(jsonPath("$.rapport.erreurs").value(0))
                .andExpect(jsonPath("$.rapport.anomalies[?(@.code=='PERIOD_FROM_FILE')]").exists()).andExpect(jsonPath("$.rapport.anomalies[?(@.code=='UNKNOWN_IGNORED')].niveau").value("AVERTISSEMENT"));
        String id = importer("salaire", f, "paie202612.xlsx");
        publier(id);
        send(HttpMethod.GET, "/api/v1/me/bulletins", tA, null).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].annee").value(2026)).andExpect(jsonPath("$[0].mois").value(12))
                .andExpect(jsonPath("$[0].salaireNet").value(14250.75)).andExpect(jsonPath("$[0].rappel").value(250)).andExpect(jsonPath("$[0].allocFamiliale").value(300)).andExpect(jsonPath("$[0].retenueMutuelle").value(120.5));
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM salaire_ligne", Integer.class));
        assertEquals("gain", jdbc.queryForObject("SELECT sens FROM salaire_ligne WHERE code LIKE '09%'", String.class));
        assertEquals("retenue", jdbc.queryForObject("SELECT sens FROM salaire_ligne WHERE code LIKE '28%'", String.class));
    }

    @Test void paie_deuxPeriodesDansLeMemeFichier_refuse() throws Exception {
        byte[] f = xlsx(new Object[] {"ANNEE", "MOIS", "MAT", "00Net"}, new Object[] {2026, 11, mA, 1000}, new Object[] {2026, 12, mB, 1000});
        post("/api/v1/admin/imports/controle", "salaire", f, "p.xlsx").andExpect(jsonPath("$.rapport.anomalies[?(@.code=='PERIOD_AMBIGUOUS')]").exists());
        post("/api/v1/admin/imports", "salaire", f, "p.xlsx").andExpect(status().isUnprocessableEntity());
    }

    @Test void credits_aosReconnu_etInstantaneComplet_unCreditAbsentEstSolde() throws Exception {
        String[] h = {"MAT", "SOM", "NOM PRENOM", "CODE RUBR", "LIBELLE RUBRIQUE", "MENSUALITE", "RAPPEL", "NUMERO DOSSIER", "MONTANT OCTROYE", "MONTRESTANT", "NB MOIS RESTANT"};
        byte[] f1 = xlsx(h, new Object[] {mA, 1, "A", "4973", "A.O.S. DE L'ENTRAIDE NATIONALE", 400.5, 0, "D1", 10000, 5000, 12}, new Object[] {mA, 1, "A", "4622", "BCP CREDIT CONSOMMATION", 100, 0, "D2", null, null, null},
                new Object[] {mB, 2, "B", "4622", "FOND. MOHAMMED VI", 50, 0, null, null, null, null});
        publier(importer("credit", f1, "pret1.xlsx"));
        assertEquals("interne_AOS", jdbc.queryForObject("SELECT type_credit FROM credit WHERE num_dossier = 'D1'", String.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM credit WHERE num_dossier = '4622' AND statut = 'publie'", Integer.class), "dossier absent : le code de la rubrique sert de numéro");
        assertEquals(12, jdbc.queryForObject("SELECT nb_mois_restants FROM credit WHERE num_dossier = 'D1'", Integer.class));
        byte[] f2 = xlsx(h, new Object[] {mA, 1, "A", "4973", "A.O.S. DE L'ENTRAIDE NATIONALE", 400.5, 0, "D1", 10000, 4600, 11});
        publier(importer("credit", f2, "pret2.xlsx"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM credit WHERE statut = 'publie'", Integer.class));
        assertEquals(11, jdbc.queryForObject("SELECT nb_mois_restants FROM credit WHERE statut = 'publie'", Integer.class));
    }

    @Test void personnel_metAJourSeulement_bloqueLesSortis_protegeLAdmin() throws Exception {
        String[] h = {"SOM", "Nom", "Prénom", "Grade", "Echelle", "Echelon", "Date Effet Echelon", "Situation Familiale", "CIN", "Date de Naissance", "Sexe", "Position", "Situation Statutaire", "Matricule"};
        byte[] f = xlsx(h,
                new Object[] {1, "N", "P", "INCONNU", 10, 9, "15/03/2020", "M", "ab12345", "6/5/1956", "F", "Activite", "Titulaire", mA.toLowerCase()},
                new Object[] {2, "N", "P", "INCONNU", 5, 3, "2019-01-01 00:00:00", "C", null, null, null, "Sortie de service", "Titulaire", mB},
                new Object[] {3, "N", "P", "INCONNU", 5, 3, null, "C", null, null, null, "Sortie de service", "Titulaire", mRh},
                new Object[] {4, "N", "P", "INCONNU", 5, 3, null, "C", null, null, null, "Activite", "Titulaire", "X00001"},
                new Object[] {5, "N", "P", "INCONNU", 5, 3, null, "C", null, null, null, "Sortie de service", "Titulaire", "X00002"},
                new Object[] {6, "N", "P", "INCONNU", 5, 3, null, "C", null, null, null, "Activite", "Titulaire", null});
        post("/api/v1/admin/imports/controle", "personnel", f, "Personnel.xlsx").andExpect(status().isOk()).andExpect(jsonPath("$.rapport.valides").value(3)).andExpect(jsonPath("$.rapport.erreurs").value(1))
                .andExpect(jsonPath("$.rapport.anomalies[?(@.code=='UNKNOWN_IGNORED')]").exists()).andExpect(jsonPath("$.rapport.anomalies[?(@.code=='SORTIS_IGNORES')]").exists())
                .andExpect(jsonPath("$.rapport.anomalies[?(@.code=='ADMIN_PROTEGE')]").exists());
        assertEquals(1, jdbc.queryForObject("SELECT est_actif FROM personnel WHERE id = ?", Integer.class, pB), "le contrôle n'écrit rien");
        importer("personnel", f, "Personnel.xlsx");
        Map<String, Object> a = jdbc.queryForMap("SELECT echelle, echelon, date_echelon, cin, situation_familiale, sexe, date_naissance, est_actif FROM personnel WHERE id = ?", pA);
        assertEquals(10, ((Number) a.get("echelle")).intValue()); assertEquals("9", a.get("echelon")); assertEquals("2020-03-15", a.get("date_echelon").toString());
        assertEquals("AB12345", a.get("cin")); assertEquals("marie", a.get("situation_familiale")); assertEquals("F", a.get("sexe")); assertEquals("1956-05-06", a.get("date_naissance").toString());
        assertEquals(0, jdbc.queryForObject("SELECT est_actif FROM personnel WHERE id = ?", Integer.class, pB));
        assertEquals("sortie_de_service", jdbc.queryForObject("SELECT situation_service FROM personnel WHERE id = ?", String.class, pB));
        assertEquals(0, jdbc.queryForObject("SELECT est_actif FROM utilisateur WHERE login = 'rhb'", Integer.class), "accès bloqué");
        assertEquals(1, jdbc.queryForObject("SELECT est_actif FROM utilisateur WHERE login = 'rhadm'", Integer.class), "l'administrateur n'est jamais bloqué par un fichier");
        assertEquals(1, jdbc.queryForObject("SELECT est_actif FROM personnel WHERE id = ?", Integer.class, pRh));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM personnel WHERE matricule IN ('X00001', 'X00002')", Integer.class), "aucune création");
    }

    @Test void mauvaisFichier_formatRhInconnu() throws Exception {
        post("/api/v1/admin/imports/controle", "salaire", xlsx(new Object[] {"a", "b"}, new Object[] {1, 2}), "x.xlsx").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("FORMAT_RH_INCONNU"));
        post("/api/v1/admin/imports/controle", "personnel", xlsx(new Object[] {"a", "b"}, new Object[] {1, 2}), "x.xlsx").andExpect(status().isOk()).andExpect(jsonPath("$.rapport.erreurs").value(1));
    }

    @Test void som_renseigneParLePersonnel_puisControleCroiseSurPaieEtNotes() throws Exception {
        String[] h = {"SOM", "Nom", "Prénom", "Grade", "Matricule", "Position"};
        byte[] pers = xlsx(h, new Object[] {1162726, "N", "P", "INCONNU", mA, "Activite"}, new Object[] {5, "N", "P", "INCONNU", mB, "Activite"}, new Object[] {"12x", "N", "P", "INCONNU", mRh, "Activite"});
        post("/api/v1/admin/imports/controle", "personnel", pers, "Personnel.xlsx").andExpect(jsonPath("$.rapport.anomalies[?(@.code=='INVALID_VALUE')]").exists());
        importer("personnel", pers, "Personnel.xlsx");
        importer("personnel", pers, "Personnel.xlsx");   // mise à jour idempotente : le même fichier peut être réimporté
        assertEquals("1162726", jdbc.queryForObject("SELECT som FROM personnel WHERE id = ?", String.class, pA));
        assertNull(jdbc.queryForObject("SELECT som FROM personnel WHERE id = ?", String.class, pRh));
        // paie : un SOM différent de celui de la fiche bloque la ligne ; un SOM identique ou une fiche sans SOM passe
        byte[] paie = xlsx(new Object[] {"ANNEE", "MOIS", "MAT", "SOM", "00Net"}, new Object[] {2026, 12, mA, 1162726, 1000}, new Object[] {2026, 12, mB, 999, 1000}, new Object[] {2026, 12, mRh, 42, 1000});
        post("/api/v1/admin/imports/controle", "salaire", paie, "paie.xlsx").andExpect(jsonPath("$.rapport.valides").value(2)).andExpect(jsonPath("$.rapport.anomalies[?(@.code=='SOM_MISMATCH')].niveau").value("ERREUR"));
        // changement de SOM par le fichier Personnel : signalé
        assertTrue(ImportService.cleGrade("ADJOINT TECHNIQUE 2EME GRADE").equals(ImportService.cleGrade("Adjoint technique de 2ème grade")));
        byte[] pers2 = xlsx(h, new Object[] {1162727, "N", "P", "INCONNU", mA, "Activite"});
        post("/api/v1/admin/imports/controle", "personnel", pers2, "Personnel2.xlsx").andExpect(jsonPath("$.rapport.anomalies[?(@.code=='SOM_CHANGED')]").exists());
        // fiche de l'agent : le SOM est affiché
        send(HttpMethod.GET, "/api/v1/me", tA, null).andExpect(status().isOk());
    }
}
