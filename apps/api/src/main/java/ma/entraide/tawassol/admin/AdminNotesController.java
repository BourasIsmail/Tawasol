package ma.entraide.tawassol.admin;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ma.entraide.tawassol.audit.AuditService;
import ma.entraide.tawassol.common.ApiException;
import ma.entraide.tawassol.security.AuthenticatedUser;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Notes annuelles gérées par l'administrateur : saisie directe, publiée à l'agent. Pas de circuit de validation. */
@RestController
@RequestMapping("/api/v1/admin/notes")
@PreAuthorize("hasRole('ADMIN')")
public class AdminNotesController {
    public record NoteRequest(String matricule, Integer annee, BigDecimal note, String appreciation) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public AdminNotesController(JdbcTemplate jdbc, AuditService audit) { this.jdbc = jdbc; this.audit = audit; }

    @GetMapping
    public List<Map<String, Object>> liste(@RequestParam(required = false) Integer annee, @RequestParam(required = false) String q) {
        StringBuilder sql = new StringBuilder("SELECT n.id, CAST(n.annee AS UNSIGNED) AS annee, n.note, n.appreciation, p.matricule, p.nom_fr AS nomFr, p.prenom_fr AS prenomFr FROM note_annuelle n JOIN personnel p ON p.id = n.personnel_id WHERE 1=1");
        java.util.ArrayList<Object> args = new java.util.ArrayList<>();
        if (annee != null) { sql.append(" AND n.annee = ?"); args.add(annee); }
        if (q != null && !q.isBlank()) { sql.append(" AND (p.matricule LIKE ? OR p.nom_fr LIKE ?)"); args.add("%" + q.trim() + "%"); args.add("%" + q.trim() + "%"); }
        sql.append(" ORDER BY n.annee DESC, p.nom_fr LIMIT 500");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    /** Création ou remplacement de la note d'un agent pour une année (matricule + année). */
    @PutMapping
    public Map<String, Object> enregistrer(@AuthenticationPrincipal AuthenticatedUser u, @RequestBody NoteRequest r) {
        if (r.matricule() == null || r.annee() == null || r.annee() < 2000 || r.annee() > 2100) throw invalide("matricule et année obligatoires");
        if (r.note() == null || r.note().signum() < 0 || r.note().compareTo(BigDecimal.valueOf(20)) > 0) throw invalide("la note doit être comprise entre 0 et 20");
        List<String> p = jdbc.queryForList("SELECT id FROM personnel WHERE matricule = ?", String.class, r.matricule().trim());
        if (p.isEmpty()) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PERSONNEL_INCONNU", "Matricule inconnu");
        List<String> ex = jdbc.queryForList("SELECT id FROM note_annuelle WHERE personnel_id = ? AND annee = ?", String.class, p.get(0), r.annee());
        String id;
        if (ex.isEmpty()) {
            id = UUID.randomUUID().toString();
            jdbc.update("INSERT INTO note_annuelle (id, personnel_id, saisie_par, annee, note, appreciation, statut, date_validation, publie_le) VALUES (?,?,?,?,?,?, 'publiee', NOW(), NOW())",
                    id, p.get(0), u.userId(), r.annee(), r.note(), r.appreciation());
        } else {
            id = ex.get(0);
            jdbc.update("UPDATE note_annuelle SET note = ?, appreciation = ?, saisie_par = ?, statut = 'publiee', date_validation = NOW(), publie_le = NOW() WHERE id = ?", r.note(), r.appreciation(), u.userId(), id);
        }
        audit.record(u.userId(), ex.isEmpty() ? "NOTE_CREEE" : "NOTE_MODIFIEE", "note_annuelle", id, null, null);   // le journal ne garde jamais la valeur de la note
        return Map.of("id", id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void supprimer(@AuthenticationPrincipal AuthenticatedUser u, @PathVariable String id) {
        if (jdbc.update("DELETE FROM note_annuelle WHERE id = ?", id) == 0) throw ApiException.notFound();
        audit.record(u.userId(), "NOTE_SUPPRIMEE", "note_annuelle", id, null, null);
    }

    private static ApiException invalide(String m) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_ERROR", m); }
}
