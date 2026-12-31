package ma.entraide.tawassol.admin;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import ma.entraide.tawassol.audit.AuditService;
import ma.entraide.tawassol.common.ApiException;
import ma.entraide.tawassol.imports.ImportService.Anomalie;
import ma.entraide.tawassol.imports.ImportService.Rapport;
import ma.entraide.tawassol.security.AuthenticatedUser;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Import du tableau annuel de notation (« جدول التنقيط ») : matricule (colonne « الرقم الترتيبي ») et note du chef d'administration.
 * Contrôle sans écriture, puis import : une note existante pour la même année est remplacée. Les notes sont publiées aussitôt, comme à la saisie directe.
 */
@Service
public class NotesImportService {
    private static final Pattern MATRICULE = Pattern.compile("^(?=.*\\d)[A-Za-z0-9]{3,}$");
    private static final Pattern ANNEE = Pattern.compile("(20\\d{2})");

    public record Resultat(Integer annee, Rapport rapport, int remplacees) {}
    private record Note(int ligne, String matricule, BigDecimal note, String personnelId) {}
    private record Lu(Integer annee, List<Note> notes, List<Anomalie> anomalies, int total, int remplacees) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public NotesImportService(JdbcTemplate jdbc, AuditService audit) { this.jdbc = jdbc; this.audit = audit; }

    public Resultat controler(byte[] fichier, Integer annee) {
        Lu l = lire(fichier, annee);
        return new Resultat(l.annee(), rapport(l), l.remplacees());
    }

    @Transactional
    public Resultat importer(AuthenticatedUser actor, byte[] fichier, Integer annee) {
        Lu l = lire(fichier, annee);
        if (l.anomalies().stream().anyMatch(a -> a.ligne() == 0 && a.niveau().equals("ERREUR"))) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "FORMAT_NOTES_INCONNU", "Le fichier ne peut pas être importé : voir le contrôle");
        for (Note n : l.notes()) {
            List<String> ex = jdbc.queryForList("SELECT id FROM note_annuelle WHERE personnel_id = ? AND annee = ?", String.class, n.personnelId(), l.annee());
            if (ex.isEmpty()) jdbc.update("INSERT INTO note_annuelle (id, personnel_id, saisie_par, annee, note, statut, date_validation, publie_le) VALUES (?,?,?,?,?, 'publiee', NOW(), NOW())", UUID.randomUUID().toString(), n.personnelId(), actor.userId(), l.annee(), n.note());
            else jdbc.update("UPDATE note_annuelle SET note = ?, saisie_par = ?, statut = 'publiee', date_validation = NOW(), publie_le = NOW() WHERE id = ?", n.note(), actor.userId(), ex.get(0));
        }
        audit.record(actor.userId(), "NOTES_IMPORTEES", "note_annuelle", String.valueOf(l.annee()), null, "{\"annee\":" + l.annee() + ",\"notes\":" + l.notes().size() + "}");   // jamais la valeur des notes
        return new Resultat(l.annee(), rapport(l), l.remplacees());
    }

    private static Rapport rapport(Lu l) {
        int err = (int) l.anomalies().stream().filter(a -> a.niveau().equals("ERREUR")).count();
        List<Anomalie> a = l.anomalies();
        return new Rapport(l.total(), l.notes().size(), a.size() - err, err, a.size() > 500 ? a.subList(0, 500) : a);
    }

    private Lu lire(byte[] contenu, Integer anneeDemandee) {
        List<Anomalie> an = new ArrayList<>();
        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(contenu))) {
            Sheet sh = wb.getSheetAt(0);
            int enTete = -1, cMat = 2, cNote = 7, cSom = 3;
            Integer annee = anneeDemandee;
            for (int i = 0; i <= Math.min(sh.getLastRowNum(), 30) && enTete < 0; i++) {
                Row r = sh.getRow(i);
                if (r == null) continue;
                for (int c = 0; c < r.getLastCellNum(); c++) {
                    String t = texte(r.getCell(c));
                    if (annee == null && t.contains("التنقيط") && t.length() > 20) { Matcher m = ANNEE.matcher(t); if (m.find()) annee = Integer.valueOf(m.group(1)); }
                    if (t.startsWith("نقطة")) { enTete = i; cNote = c; if (annee == null) { Matcher m = ANNEE.matcher(t); if (m.find()) annee = Integer.valueOf(m.group(1)); } }
                    if (t.contains("الترتيب")) cMat = c;
                    if (t.contains("التأجير")) cSom = c;
                }
            }
            if (enTete < 0) { an.add(new Anomalie(0, "note", "FORMAT_NOTES_INCONNU", "Colonne « نقطة … » introuvable : ce n'est pas le tableau de notation", "ERREUR")); return new Lu(annee, List.of(), an, 0, 0); }
            if (annee == null) { an.add(new Anomalie(0, "annee", "PERIOD_REQUIRED", "Année introuvable dans le fichier : indiquez-la", "ERREUR")); return new Lu(null, List.of(), an, 0, 0); }
            Map<String, String> ids = new HashMap<>(), soms = new HashMap<>();
            jdbc.query("SELECT UPPER(matricule), id, som FROM personnel", rs -> { ids.put(rs.getString(1), rs.getString(2)); if (rs.getString(3) != null) soms.put(rs.getString(2), rs.getString(3)); });
            Set<String> existantes = new HashSet<>(), vus = new HashSet<>();
            Integer a = annee;
            jdbc.query("SELECT personnel_id FROM note_annuelle WHERE annee = ?", rs -> { existantes.add(rs.getString(1)); }, a);
            List<Note> notes = new ArrayList<>();
            List<String> inconnus = new ArrayList<>();
            int total = 0, remplacees = 0;
            for (int i = enTete + 1; i <= sh.getLastRowNum(); i++) {
                Row r = sh.getRow(i);
                if (r == null) continue;
                String mat = texte(r.getCell(cMat)).toUpperCase();
                if (!MATRICULE.matcher(mat).matches()) continue;   // lignes de titre, de total ou vides
                total++;
                int n = i + 1;
                if (!vus.add(mat)) { an.add(new Anomalie(n, "matricule", "DUPLICATE_IN_FILE", "Matricule en double dans le fichier : " + mat + " (première ligne conservée)", "ERREUR")); continue; }
                BigDecimal note;
                try {
                    note = new BigDecimal(texte(r.getCell(cNote)).replace(',', '.').replace(" ", ""));
                    if (note.signum() < 0 || note.compareTo(BigDecimal.valueOf(20)) > 0) throw new NumberFormatException();
                } catch (NumberFormatException e) { an.add(new Anomalie(n, "note", "INVALID_VALUE", "Note invalide (0 à 20) pour " + mat + " : « " + texte(r.getCell(cNote)) + " »", "ERREUR")); continue; }
                String pid = ids.get(mat);
                if (pid == null) { inconnus.add(mat); continue; }
                if (ma.entraide.tawassol.imports.ImportService.somDifferent(soms.get(pid), texte(r.getCell(cSom)))) { an.add(new Anomalie(n, "som", "SOM_MISMATCH", "Le numéro de somme du fichier (" + texte(r.getCell(cSom)) + ") ne correspond pas à celui de l'agent " + mat + " : ligne non importée", "ERREUR")); continue; }
                if (existantes.contains(pid)) remplacees++;
                notes.add(new Note(n, mat, note, pid));
            }
            if (total == 0) an.add(new Anomalie(0, "matricule", "EMPTY_FILE", "Aucune ligne avec un matricule dans le fichier", "ERREUR"));
            if (!inconnus.isEmpty()) an.add(new Anomalie(0, "matricule", "UNKNOWN_IGNORED", inconnus.size() + " lignes ignorées : matricule absent de TAWASSOL (exemples : " + String.join(", ", inconnus.subList(0, Math.min(10, inconnus.size()))) + ")", "AVERTISSEMENT"));
            if (remplacees > 0) an.add(new Anomalie(0, "note", "WILL_REPLACE", remplacees + " notes déjà enregistrées pour " + annee + " seront remplacées", "AVERTISSEMENT"));
            return new Lu(annee, notes, an, total, remplacees);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "UNREADABLE_FILE", "Fichier Excel illisible");
        }
    }

    private static String texte(Cell c) {
        if (c == null) return "";
        CellType t = c.getCellType() == CellType.FORMULA ? c.getCachedFormulaResultType() : c.getCellType();
        return switch (t) {
            case STRING -> c.getStringCellValue().trim();
            case NUMERIC -> new BigDecimal(String.valueOf(c.getNumericCellValue())).stripTrailingZeros().toPlainString();
            default -> "";
        };
    }
}
