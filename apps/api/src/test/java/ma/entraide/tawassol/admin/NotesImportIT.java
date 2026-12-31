package ma.entraide.tawassol.admin;

import java.io.ByteArrayOutputStream;
import ma.entraide.tawassol.support.IntegrationTestBase;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Import du tableau annuel de notation (modèle « جدول التنقيط »). */
class NotesImportIT extends IntegrationTestBase {
    byte[] modele(Object[]... lignes) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sh = wb.createSheet("تنقيط 2026");
            sh.createRow(4).createCell(1).setCellValue("جدول التنقيط السنوي الخاص بمستخدمي التعاون الوطني  برسم سنة 2026 ");
            Row h = sh.createRow(8);
            String[] t = {"SOM", "الرقم", "رقم الترتيبي", "رقم التأجير", "الاسم الكامل", "الاطار", "مقر العمل", "نقطة رئيس الإدارة( أو السلطة المفوض لها ) برسم 2026"};
            for (int c = 0; c < t.length; c++) h.createCell(c).setCellValue(t[c]);
            for (int i = 0; i < lignes.length; i++) {
                Row r = sh.createRow(9 + i);
                for (int c = 0; c < lignes[i].length; c++) { Object o = lignes[i][c]; if (o instanceof Number n) r.createCell(c).setCellValue(n.doubleValue()); else if (o != null) r.createCell(c).setCellValue(o.toString()); }
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    ResultActions post(String path, String token, byte[] f) throws Exception {
        return mvc.perform(multipart(path).file(new MockMultipartFile("fichier", "n.xlsx", "application/octet-stream", f)).header("Authorization", token));
    }

    @Test void controleSansEcriture_importPubliePuisRemplace() throws Exception {
        String s1 = data.structure(data.delegation("NI1"), null, "NIS1");
        String pA = data.personnel(s1, "Nia"), pB = data.personnel(s1, "Nib"), pAdm = data.personnel(s1, "Niadm");
        data.user("nia", "agent", pA, false); data.user("niadm", "admin", pAdm, false);
        String mA = jdbc.queryForObject("SELECT matricule FROM personnel WHERE id = ?", String.class, pA), mB = jdbc.queryForObject("SELECT matricule FROM personnel WHERE id = ?", String.class, pB);
        String t = bearer("niadm");
        byte[] f = modele(new Object[] {1, mA.toLowerCase() + " ", 1, "A", "G", "L", 19.75}, new Object[] {2, mB, 2, "B", "G", "L", "18"}, new Object[] {3, "P0000X", 3, "C", "G", "L", 20},
                new Object[] {4, mA, 4, "D", "G", "L", 20}, new Object[] {5, "P99999", 5, "E", "G", "L", 25});
        // le modèle réel décale les colonnes : matricule en C (index 2), note en H (index 7)
        f = modele(new Object[] {null, 1, mA.toLowerCase() + " ", 1, "A", "G", "L", 19.75}, new Object[] {null, 2, mB, 2, "B", "G", "L", "18"}, new Object[] {null, 3, "P00001", 3, "C", "G", "L", 20},
                new Object[] {null, 4, mA, 4, "D", "G", "L", 20}, new Object[] {null, 5, "P99999", 5, "E", "G", "L", 25});
        post("/api/v1/admin/notes/import/controle", t, f).andExpect(status().isOk()).andExpect(jsonPath("$.annee").value(2026)).andExpect(jsonPath("$.rapport.total").value(5)).andExpect(jsonPath("$.rapport.valides").value(2))
                .andExpect(jsonPath("$.rapport.erreurs").value(2)).andExpect(jsonPath("$.rapport.anomalies[?(@.code=='DUPLICATE_IN_FILE')]").exists()).andExpect(jsonPath("$.rapport.anomalies[?(@.code=='INVALID_VALUE')]").exists())
                .andExpect(jsonPath("$.rapport.anomalies[?(@.code=='UNKNOWN_IGNORED')]").exists());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM note_annuelle", Integer.class));
        post("/api/v1/admin/notes/import", t, f).andExpect(status().isOk()).andExpect(jsonPath("$.rapport.valides").value(2));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM note_annuelle WHERE annee = 2026 AND statut = 'publiee'", Integer.class));
        send(HttpMethod.GET, "/api/v1/me/notes", bearer("nia"), null).andExpect(jsonPath("$[0].note").value(19.75));
        // réimport : remplacement, pas de doublon
        post("/api/v1/admin/notes/import/controle", t, f).andExpect(jsonPath("$.remplacees").value(2));
        post("/api/v1/admin/notes/import", t, f).andExpect(status().isOk());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM note_annuelle", Integer.class));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM journal_audit WHERE action = 'NOTES_IMPORTEES'", Integer.class));
        post("/api/v1/admin/notes/import", bearer("nia"), f).andExpect(status().isForbidden());
    }

    @Test void mauvaisFichier_refuse() throws Exception {
        String s1 = data.structure(data.delegation("NI2"), null, "NIS2"); String p = data.personnel(s1, "Nic"); data.user("nic", "admin", p, false);
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            wb.createSheet("x").createRow(0).createCell(0).setCellValue("rien");
            wb.write(out);
            post("/api/v1/admin/notes/import", bearer("nic"), out.toByteArray()).andExpect(status().isUnprocessableEntity());
        }
    }

    @Test void somDifferent_ligneRefusee() throws Exception {
        String s1 = data.structure(data.delegation("NI3"), null, "NIS3");
        String pA = data.personnel(s1, "Nid"), pB = data.personnel(s1, "Nie"), pAdm = data.personnel(s1, "Nif");
        data.user("nif", "admin", pAdm, false);
        jdbc.update("UPDATE personnel SET som = '1' WHERE id = ?", pA); jdbc.update("UPDATE personnel SET som = '99' WHERE id = ?", pB);
        String mA = jdbc.queryForObject("SELECT matricule FROM personnel WHERE id = ?", String.class, pA), mB = jdbc.queryForObject("SELECT matricule FROM personnel WHERE id = ?", String.class, pB);
        byte[] f = modele(new Object[] {null, 1, mA, 1, "A", "G", "L", 15}, new Object[] {null, 2, mB, 2, "B", "G", "L", 16});
        post("/api/v1/admin/notes/import/controle", bearer("nif"), f).andExpect(jsonPath("$.rapport.valides").value(1)).andExpect(jsonPath("$.rapport.anomalies[?(@.code=='SOM_MISMATCH')]").exists());
    }
}
