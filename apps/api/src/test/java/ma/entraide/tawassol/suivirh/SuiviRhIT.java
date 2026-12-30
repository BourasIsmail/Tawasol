package ma.entraide.tawassol.suivirh;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import ma.entraide.tawassol.common.ApiException;
import ma.entraide.tawassol.support.IntegrationTestBase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Congés et déplacements lus en direct dans Suivi RH, avec un faux serveur Suivi RH (signature HMAC vérifiée). */
class SuiviRhIT extends IntegrationTestBase {
    static final String SECRET = "secret-de-test";
    static final HttpServer SERVEUR;
    static final List<String> APPELS = new CopyOnWriteArrayList<>();

    static final String CONGES = """
            [{"id":5725,"date_debut":"2026-12-10","date_fin":"2026-12-21","nombre_jours":8,"numero_demande":"111","date_demande":"2026-12-08","lieu_conge":"ma",
              "type":{"id":1,"code":"conge_administratif_annuel","name_trans":{"ar":"س","fr":"Congé administratif annuel"}},
              "status":{"id":5,"code":"finalized","name_trans":{"ar":"م","fr":"Validé"}},"remplacant":{"id":7,"nom_prenom_fr":"REMPL ACANT","nom_prenom_ar":"ب"}},
             {"id":5800,"date_debut":"2026-03-01","date_fin":"2026-03-02","nombre_jours":2,"type":{"code":"permission_absence","name_trans":{"fr":"Permission"}},
              "status":{"code":"cancelled","name_trans":{"fr":"Annulé"}},"remplacant":null}]""";
    static final String DEPLACEMENTS = """
            [{"id":5224,"objet":"Mission","annee":2026,"date_depart":"2026-05-11 09:00:00","date_retour":null,"numero_ordm":"704","status":{"code":"paid","name_trans":{"fr":"Envoyé pour paiement"}},
              "depart_delegation":{"name_trans":{"fr":"Beni-Mellal"}},"arrival_delegation":{"name_trans":{"fr":"Settat"}},"moyen_transport":{"code":"voiture_privee","name_trans":{"fr":"Voiture"}},
              "deplacement_remboursable":true,"montant_repas":420,"montant_km":875,"montant_total":1295}]""";

    static {
        try {
            SERVEUR = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            SERVEUR.createContext("/api/internal/v1", ex -> {
                String uri = ex.getRequestURI().getRawPath();
                String ts = ex.getRequestHeaders().getFirst("X-Internal-Timestamp"), sig = ex.getRequestHeaders().getFirst("X-Internal-Signature");
                int code = 200; String body = "[]";
                if (ts == null || sig == null || !sig.equals(hmac("GET|" + uri + "|" + ts + "|"))) { code = 401; }
                else if (!ex.getRequestMethod().equals("GET")) { code = 405; }
                else if (uri.endsWith("/conges/personne/4242")) body = CONGES;
                else if (uri.endsWith("/deplacements/personne/4242")) body = DEPLACEMENTS;
                else if (uri.endsWith("/personne/9999")) code = 500;
                if (code == 200) APPELS.add(uri);
                byte[] b = body.getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(code, b.length);
                ex.getResponseBody().write(b); ex.close();
            });
            SERVEUR.start();
        } catch (Exception e) { throw new ExceptionInInitializerError(e); }
    }

    static String hmac(String payload) {
        try {
            Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(m.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    @DynamicPropertySource
    static void suivirh(DynamicPropertyRegistry r) {
        r.add("tawassol.suivirh.base-url", () -> "http://127.0.0.1:" + SERVEUR.getAddress().getPort() + "/api/internal/v1");
        r.add("tawassol.suivirh.secret", () -> SECRET);
        r.add("tawassol.suivirh.cache-ttl", () -> "5m");
    }

    @AfterAll static void arret() { SERVEUR.stop(0); }

    String ta, tb;

    @BeforeEach void fixture() throws Exception {
        APPELS.clear();
        String s = data.structure(data.delegation("SR"), null, "SRS");
        String pa = data.personnel(s, "Sra"), pb = data.personnel(s, "Srb");
        jdbc.update("UPDATE personnel SET id_legacy = 4242 WHERE id = ?", pa);
        data.user("sra", "agent", pa, false); data.user("srb", "agent", pb, false);
        ta = bearer("sra"); tb = bearer("srb");
    }

    @Test void mesConges_signatureHmac_etDonneesNonRecopiees() throws Exception {
        String r = send(HttpMethod.GET, "/api/v1/me/conges", ta, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.elements.length()").value(2))
                .andExpect(jsonPath("$.elements[0].statut.code").value("finalized")).andExpect(jsonPath("$.elements[0].type.fr").value("Congé administratif annuel"))
                .andExpect(jsonPath("$.elements[0].remplacant.nomFr").value("REMPL ACANT"))
                .andExpect(jsonPath("$.elements[1].statut.code").value("cancelled")).andReturn().getResponse().getContentAsString();
        assertFalse(r.contains("personne"), "aucun champ superflu renvoyé");
        // lecture en direct : deuxième lecture servie par le cache de quelques minutes
        send(HttpMethod.GET, "/api/v1/me/conges", ta, null).andExpect(status().isOk());
        assertTrue(APPELS.stream().filter(a -> a.contains("/conges/personne/4242")).count() <= 1, "au plus un appel : le cache sert la relecture");
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM demande", Integer.class), "rien n'est copié en base");
    }

    @Test void soldeConges_droitMoinsJoursPrisLusEnDirect() throws Exception {
        int annee = java.time.LocalDate.now(java.time.ZoneId.of("Africa/Casablanca")).getYear();
        String pid = jdbc.queryForObject("SELECT id FROM personnel WHERE id_legacy = 4242", String.class);
        // le congé annuel de la maquette de test (8 jours) est en 2026 ; on ne le compte que si l'année courante est 2026
        jdbc.update("INSERT INTO solde_conge (personnel_id, annee, droit, pris, reporte) VALUES (?,?,22,0,2)", pid, annee);
        double pris = annee == 2026 ? 8 : 0;
        send(HttpMethod.GET, "/api/v1/me/conges/solde", ta, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.annee").value(annee)).andExpect(jsonPath("$.droit").value(22.0)).andExpect(jsonPath("$.reporte").value(2.0))
                .andExpect(jsonPath("$.pris").value(pris)).andExpect(jsonPath("$.restant").value(24.0 - pris)).andExpect(jsonPath("$.droitSource").value("solde"));
        // sans ligne de solde : droit par défaut paramétré, sinon restant inconnu
        jdbc.update("DELETE FROM solde_conge WHERE personnel_id = ?", pid);
        send(HttpMethod.GET, "/api/v1/me/conges/solde", ta, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.droitSource").value(org.hamcrest.Matchers.anyOf(org.hamcrest.Matchers.is("parametre"), org.hamcrest.Matchers.nullValue())));
    }

    @Test void mesDeplacements_horairesSansConversion() throws Exception {
        send(HttpMethod.GET, "/api/v1/me/deplacements", ta, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.elements[0].dateDepart").value("2026-05-11 09:00:00")).andExpect(jsonPath("$.elements[0].dateRetour").doesNotExist())
                .andExpect(jsonPath("$.elements[0].statut.code").value("paid")).andExpect(jsonPath("$.elements[0].montantTotal").value(1295))
                .andExpect(jsonPath("$.elements[0].depart.fr").value("Beni-Mellal"));
    }

    @Test void chaqueAgentNeVoitQueSesDonnees_etSansIdentifiantSuiviRhRienNEstLu() throws Exception {
        // tb n'a ni id_legacy ni matricule numérique : aucune requête ne part avec l'identifiant d'un autre
        jdbc.update("UPDATE personnel SET matricule = 'X9' WHERE id = (SELECT personnel_id FROM utilisateur WHERE login = 'srb')");
        send(HttpMethod.GET, "/api/v1/me/conges", tb, null).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PPR_INCONNU"));
        assertEquals(0, APPELS.size());
        send(HttpMethod.GET, "/api/v1/me/conges?personne=4242", tb, null).andExpect(status().isUnprocessableEntity());
        send(HttpMethod.GET, "/api/v1/me/conges", null, null).andExpect(status().isUnauthorized());
    }

    @Test void clientGereLesErreurs() {
        String base = "http://127.0.0.1:" + SERVEUR.getAddress().getPort() + "/api/internal/v1";
        var om = new com.fasterxml.jackson.databind.ObjectMapper();
        var mauvais = new SuiviRhClient(base, "", "mauvais-secret", Duration.ofMinutes(1), Duration.ofSeconds(2), om, Clock.systemUTC());
        assertEquals("SUIVIRH_ACCES_REFUSE", assertThrows(ApiException.class, () -> mauvais.get("/conges/personne/1")).code());
        var bon = new SuiviRhClient(base, "", SECRET, Duration.ofMinutes(1), Duration.ofSeconds(2), om, Clock.systemUTC());
        assertEquals("SUIVIRH_INDISPONIBLE", assertThrows(ApiException.class, () -> bon.get("/conges/personne/9999")).code());
        JsonNode vide = bon.get("/conges/personne/123");
        assertTrue(vide.isArray() && vide.isEmpty());
        var nonConfigure = new SuiviRhClient("", "", "", Duration.ofMinutes(1), Duration.ofSeconds(2), om, Clock.systemUTC());
        assertEquals("SUIVIRH_NON_CONFIGURE", assertThrows(ApiException.class, () -> nonConfigure.get("/x")).code());
        var arret = new SuiviRhClient("http://127.0.0.1:1/api", "tok", "", Duration.ofMinutes(1), Duration.ofSeconds(1), om, Clock.systemUTC());
        assertEquals("SUIVIRH_INDISPONIBLE", assertThrows(ApiException.class, () -> arret.get("/x")).code());
    }
}
