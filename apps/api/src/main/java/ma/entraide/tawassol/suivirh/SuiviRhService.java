package ma.entraide.tawassol.suivirh;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import ma.entraide.tawassol.common.ApiException;
import ma.entraide.tawassol.security.AuthenticatedUser;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Congés et déplacements d'un agent, lus en direct dans Suivi RH. Seul l'agent connecté accède à SES données :
 * l'identifiant PPR vient de sa fiche, jamais de la requête.
 */
@Service
public class SuiviRhService {
    private final SuiviRhClient client;
    private final JdbcTemplate jdbc;

    public SuiviRhService(SuiviRhClient client, JdbcTemplate jdbc) { this.client = client; this.jdbc = jdbc; }

    public Map<String, Object> conges(AuthenticatedUser u) {
        String ppr = ppr(u);
        List<Map<String, Object>> l = new ArrayList<>();
        for (JsonNode n : liste(client.get("/conges/personne/" + ppr))) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", n.path("id").asLong());
            m.put("type", libelle(n.path("type")));
            m.put("statut", statut(n.path("status")));
            m.put("dateDebut", texte(n, "date_debut")); m.put("dateFin", texte(n, "date_fin"));
            m.put("nombreJours", n.path("nombre_jours").isNull() ? null : n.path("nombre_jours").asInt());
            m.put("numeroDemande", texte(n, "numero_demande")); m.put("dateDemande", texte(n, "date_demande"));
            m.put("lieu", texte(n, "lieu_conge"));
            JsonNode r = n.path("remplacant");
            m.put("remplacant", r.isMissingNode() || r.isNull() ? null : Map.of("nomFr", r.path("nom_prenom_fr").asText(""), "nomAr", r.path("nom_prenom_ar").asText("")));
            l.add(m);
        }
        l.sort((a, b) -> String.valueOf(b.get("dateDebut")).compareTo(String.valueOf(a.get("dateDebut"))));
        return Map.of("elements", l);
    }

    public Map<String, Object> deplacements(AuthenticatedUser u) {
        String ppr = ppr(u);
        List<Map<String, Object>> l = new ArrayList<>();
        for (JsonNode n : liste(client.get("/deplacements/personne/" + ppr))) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", n.path("id").asLong());
            m.put("objet", texte(n, "objet")); m.put("annee", n.path("annee").isNull() ? null : n.path("annee").asInt());
            // horaires du Maroc sans fuseau : transmis tels quels, jamais convertis
            m.put("dateDepart", texte(n, "date_depart")); m.put("dateRetour", texte(n, "date_retour"));
            m.put("numeroOrdreMission", texte(n, "numero_ordm")); m.put("dateOrdreMission", texte(n, "date_ordm")); m.put("numeroEtat", texte(n, "numero_etat"));
            m.put("statut", statut(n.path("status")));
            m.put("depart", libelle(n.path("depart_delegation"))); m.put("arrivee", libelle(n.path("arrival_delegation")));
            m.put("transport", libelle(n.path("moyen_transport")));
            m.put("remboursable", n.path("deplacement_remboursable").asBoolean(true));
            m.put("montantRepas", montant(n, "montant_repas")); m.put("montantKm", montant(n, "montant_km")); m.put("montantTotal", montant(n, "montant_total"));
            l.add(m);
        }
        l.sort((a, b) -> String.valueOf(b.get("dateDepart")).compareTo(String.valueOf(a.get("dateDepart"))));
        return Map.of("elements", l);
    }

    /** Identifiant PPR : l'identifiant de la personne dans Suivi RH, conservé à la reprise (id_legacy), à défaut le matricule s'il est numérique. */
    String ppr(AuthenticatedUser u) {
        if (u.personnelId() == null) throw new ApiException(HttpStatus.FORBIDDEN, "NO_PERSONNEL", "Ce compte n'est lié à aucun agent");
        List<Map<String, Object>> r = jdbc.queryForList("SELECT id_legacy, matricule FROM personnel WHERE id = ?", u.personnelId());
        if (r.isEmpty()) throw ApiException.notFound();
        Object legacy = r.get(0).get("id_legacy");
        if (legacy instanceof Number n && n.longValue() > 0) return String.valueOf(n.longValue());
        String mat = String.valueOf(r.get(0).get("matricule"));
        if (mat.matches("\\d{1,12}")) return mat;
        throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PPR_INCONNU", "Votre identifiant Suivi RH n'est pas renseigné sur votre fiche");
    }

    private static Iterable<JsonNode> liste(JsonNode n) { return n != null && n.isArray() ? n : List.<JsonNode>of(); }
    private static String texte(JsonNode n, String champ) { JsonNode v = n.path(champ); return v.isMissingNode() || v.isNull() ? null : v.asText(); }
    private static Object montant(JsonNode n, String champ) { JsonNode v = n.path(champ); return v.isMissingNode() || v.isNull() ? null : v.decimalValue(); }
    private static Map<String, Object> libelle(JsonNode n) {
        if (n.isMissingNode() || n.isNull()) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", n.path("code").asText(null));
        m.put("fr", n.path("name_trans").path("fr").asText(null)); m.put("ar", n.path("name_trans").path("ar").asText(null));
        return m;
    }
    /** Le statut garde son code (created, modified, finalized, paid, cancelled) : l'écran distingue validé, en cours et annulé. */
    private static Map<String, Object> statut(JsonNode n) { return libelle(n); }
}
