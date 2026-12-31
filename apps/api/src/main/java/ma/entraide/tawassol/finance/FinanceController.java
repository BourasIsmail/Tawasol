package ma.entraide.tawassol.finance;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import ma.entraide.tawassol.audit.AuditService;
import ma.entraide.tawassol.common.ApiException;
import ma.entraide.tawassol.security.AuthenticatedUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * Lecture des données financières de l'agent connecté, publiées uniquement. Toutes les requêtes sont bornées par
 * l'identifiant de l'agent du jeton : aucun paramètre client ne peut désigner un autre agent.
 * Consultation à l'écran seulement (aucun fichier PDF) ; chaque consultation est journalisée (loi 09-08).
 */
@RestController
@RequestMapping("/api/v1/me")
public class FinanceController {
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final Clock clock;

    public FinanceController(JdbcTemplate jdbc, AuditService audit, Clock clock) {
        this.jdbc = jdbc; this.audit = audit; this.clock = clock;
    }

    @GetMapping("/bulletins")
    public List<Map<String, Object>> bulletins(@AuthenticationPrincipal AuthenticatedUser u) {
        return jdbc.queryForList("SELECT id, annee, mois, salaire_net AS salaireNet, alloc_familiale AS allocFamiliale, retenue_mutuelle AS retenueMutuelle, rappel FROM salaire WHERE personnel_id = ? AND statut = 'publie' ORDER BY annee DESC, mois DESC LIMIT 12", pid(u));
    }

    @GetMapping("/bulletins/{id}")
    public Map<String, Object> bulletin(@AuthenticationPrincipal AuthenticatedUser u, @PathVariable String id) {
        Map<String, Object> b = jdbc.queryForList("SELECT id, annee, mois, echelon, salaire_net AS salaireNet, alloc_familiale AS allocFamiliale, retenue_mutuelle AS retenueMutuelle, rappel FROM salaire WHERE id = ? AND personnel_id = ? AND statut = 'publie'", id, pid(u))
                .stream().findFirst().orElseThrow(ApiException::notFound);
        audit.record(u.userId(), "SALAIRE_READ", "salaire", id, null, null);
        Map<String, Object> out = new java.util.LinkedHashMap<>(b);
        out.put("lignes", jdbc.queryForList("SELECT code, libelle_fr AS libelleFr, libelle_ar AS libelleAr, sens, montant FROM salaire_ligne WHERE salaire_id = ? ORDER BY ordre, id", id));
        return out;
    }

    @GetMapping("/credits")
    public List<Map<String, Object>> credits(@AuthenticationPrincipal AuthenticatedUser u) {
        audit.record(u.userId(), "CREDIT_READ", "credit", null, null, null);
        return jdbc.queryForList("SELECT id, banque, num_dossier AS numDossier, type_credit AS typeCredit, mensualite, montant_global AS montantGlobal, montant_restant AS montantRestant, nb_mois_restants AS nbMoisRestants, date_debut AS dateDebut FROM credit WHERE personnel_id = ? AND statut = 'publie' ORDER BY date_debut DESC", pid(u));
    }

    private String pid(AuthenticatedUser u) {
        if (u.personnelId() == null) throw new ApiException(HttpStatus.FORBIDDEN, "NO_PERSONNEL", "Ce compte n'est lié à aucun agent");
        return u.personnelId();
    }
}
