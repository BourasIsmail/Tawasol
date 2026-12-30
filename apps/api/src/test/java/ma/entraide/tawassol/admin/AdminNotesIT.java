package ma.entraide.tawassol.admin;

import java.util.Map;
import ma.entraide.tawassol.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminNotesIT extends IntegrationTestBase {
    @Test void l_admin_saisit_l_agent_voit_sa_note() throws Exception {
        String s = data.structure(data.delegation("NT"), null, "NTS");
        String pa = data.personnel(s, "Nota"), pb = data.personnel(s, "Notb");
        String mat = jdbc.queryForObject("SELECT matricule FROM personnel WHERE id = ?", String.class, pa);
        data.user("nta", "agent", pa, false); data.user("ntb", "agent", pb, false); data.user("ntadm", "admin", null, false);
        String ta = bearer("nta"), tb = bearer("ntb"), tad = bearer("ntadm");
        send(HttpMethod.PUT, "/api/v1/admin/notes", ta, Map.of("matricule", mat, "annee", 2025, "note", 15.5)).andExpect(status().isForbidden());
        send(HttpMethod.PUT, "/api/v1/admin/notes", tad, Map.of("matricule", mat, "annee", 2025, "note", 25)).andExpect(status().isUnprocessableEntity());
        send(HttpMethod.PUT, "/api/v1/admin/notes", tad, Map.of("matricule", "inconnu", "annee", 2025, "note", 15)).andExpect(status().isUnprocessableEntity());
        send(HttpMethod.PUT, "/api/v1/admin/notes", tad, Map.of("matricule", mat, "annee", 2025, "note", 15.5, "appreciation", "Bien")).andExpect(status().isOk());
        send(HttpMethod.PUT, "/api/v1/admin/notes", tad, Map.of("matricule", mat, "annee", 2025, "note", 16.25, "appreciation", "Très bien")).andExpect(status().isOk());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM note_annuelle WHERE personnel_id = ?", Integer.class, pa));
        send(HttpMethod.GET, "/api/v1/me/notes", ta, null).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].note").value(16.25));
        send(HttpMethod.GET, "/api/v1/me/notes", tb, null).andExpect(jsonPath("$.length()").value(0));
        String id = jdbc.queryForObject("SELECT id FROM note_annuelle WHERE personnel_id = ?", String.class, pa);
        send(HttpMethod.DELETE, "/api/v1/admin/notes/" + id, tad, null).andExpect(status().isNoContent());
        send(HttpMethod.GET, "/api/v1/admin/notes?annee=2025", tad, null).andExpect(jsonPath("$.length()").value(0));
    }
}
