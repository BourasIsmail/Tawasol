package ma.entraide.tawassol.admin;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import ma.entraide.tawassol.audit.AuditService;
import ma.entraide.tawassol.auth.LdapService;
import ma.entraide.tawassol.common.ApiException;
import ma.entraide.tawassol.security.AuthenticatedUser;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Suppression des comptes TAWASSOL qui n'existent pas dans l'annuaire AD : d'abord une simulation (liste), puis une confirmation
 * qui ne supprime QUE la liste vue (jeton). Seuls les comptes sont supprimés : les fiches des agents, leur paie, leurs notes restent intactes.
 * Sont toujours protégés : les comptes locaux de secours (auth_locale = 1) et le compte de l'administrateur qui agit.
 */
@Service
public class PurgeComptesService {
    private final LdapRapprochementService rapprochement;
    private final LdapService ldap;
    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public PurgeComptesService(LdapRapprochementService rapprochement, LdapService ldap, JdbcTemplate jdbc, AuditService audit) {
        this.rapprochement = rapprochement; this.ldap = ldap; this.jdbc = jdbc; this.audit = audit;
    }

    private record Resultat(List<Map<String, Object>> aSupprimer, List<Map<String, Object>> proteges, int comptesTotal, int comptesAd) {}

    public Map<String, Object> simulation(AuthenticatedUser acteur) throws Exception {
        Resultat r = calculer(acteur);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("comptesTotal", r.comptesTotal()); out.put("comptesAnnuaire", r.comptesAd());
        out.put("aSupprimer", r.aSupprimer()); out.put("proteges", r.proteges());
        out.put("jeton", jeton(r.aSupprimer()));
        return out;
    }

    @Transactional
    public Map<String, Object> confirmer(AuthenticatedUser acteur, String jeton) throws Exception {
        Resultat r = calculer(acteur);
        if (jeton == null || !jeton.equals(jeton(r.aSupprimer())))
            throw new ApiException(HttpStatus.CONFLICT, "LISTE_CHANGEE", "La liste a changé depuis la simulation : relancez la simulation avant de confirmer");
        for (Map<String, Object> c : r.aSupprimer()) jdbc.update("DELETE FROM utilisateur WHERE id = ? AND auth_locale = 0", c.get("id"));
        audit.record(acteur.userId(), "COMPTES_HORS_AD_SUPPRIMES", "utilisateur", null, null, "{\"nombre\":" + r.aSupprimer().size() + "}");
        return Map.of("supprimes", r.aSupprimer().size());
    }

    private Resultat calculer(AuthenticatedUser acteur) throws Exception {
        if (!ldap.actif()) throw new ApiException(HttpStatus.CONFLICT, "LDAP_INACTIF", "L'authentification AD n'est pas activée : impossible de savoir quels comptes sont hors AD");
        List<LdapRapprochementService.Ligne> lignes = rapprochement.calculer();
        int enAd = (int) lignes.stream().filter(l -> l.identifiantWindows() != null).count();
        // garde-fou : un annuaire vide ou illisible ne doit jamais faire supprimer tous les comptes
        if (enAd == 0) throw new ApiException(HttpStatus.CONFLICT, "ANNUAIRE_VIDE", "L'annuaire n'a renvoyé aucun compte : suppression refusée");
        List<Map<String, Object>> sup = new ArrayList<>(), prot = new ArrayList<>();
        for (LdapRapprochementService.Ligne l : lignes) {
            if (!"TAWASSOL_SANS_COMPTE_AD".equals(l.statut())) continue;
            List<Map<String, Object>> u = jdbc.queryForList("SELECT id, login, role, est_actif, auth_locale FROM utilisateur WHERE login = ?", l.compteTawassol());
            if (u.isEmpty()) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", u.get(0).get("id")); m.put("login", u.get(0).get("login")); m.put("agent", l.agent()); m.put("role", u.get(0).get("role"));
            boolean local = Boolean.TRUE.equals(bool(u.get(0).get("auth_locale")));
            if (local || acteur.userId().equals(u.get(0).get("id"))) { m.put("raison", local ? "compte local de secours" : "votre propre compte"); prot.add(m); }
            else sup.add(m);
        }
        sup.sort((a, b) -> String.valueOf(a.get("login")).compareToIgnoreCase(String.valueOf(b.get("login"))));
        Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM utilisateur", Integer.class);
        return new Resultat(sup, prot, total == null ? 0 : total, enAd);
    }

    private static Boolean bool(Object o) { return o instanceof Boolean b ? b : o instanceof Number n && n.intValue() != 0; }

    private static String jeton(List<Map<String, Object>> l) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (Map<String, Object> c : l) md.update((c.get("id") + "|").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
}
