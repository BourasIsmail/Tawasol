package ma.entraide.tawassol.carriere;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Historique de carrière d'un agent (lecture seule).
 */
@Service
public class CarriereService {
    private final JdbcTemplate jdbc;

    public CarriereService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<Map<String, Object>> historique(String personnelId) {
        return jdbc.queryForList("SELECT id, type_evenement AS type, ancienne_valeur AS ancienneValeur, nouvelle_valeur AS nouvelleValeur, date_effet AS dateEffet, decision_ref AS decisionRef FROM historique_carriere WHERE personnel_id = ? ORDER BY date_effet DESC, cree_le DESC", personnelId);
    }
}
