package ma.entraide.tawassol.imports;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import ma.entraide.tawassol.common.ApiException;
import ma.entraide.tawassol.imports.ImportService.Mapping;
import ma.entraide.tawassol.imports.ImportService.Rubrique;
import ma.entraide.tawassol.imports.SheetReader.Feuille;
import org.springframework.http.HttpStatus;

/**
 * Fichiers mensuels au format natif de la RH (paie, prêts) : les colonnes sont reconnues par leur en-tête, l'admin n'a aucune correspondance à saisir.
 * Chaque fichier est converti vers les champs standard de l'import afin de passer par les mêmes contrôles, le même brouillon et la même publication.
 */
final class RhFormat {
    static final String PROFIL = "rh";
    private static final java.util.Set<String> NON_RUBRIQUES = java.util.Set.of("annee", "mois", "mat", "som", "nomprenom", "libellegrade", "ech", "echl", "indice", "00net", "00rappel", "01brut");

    record Converti(Feuille feuille, Mapping mapping) {}

    private RhFormat() {}

    static Converti convertir(String type, Feuille f) {
        return switch (type) {
            case "salaire" -> salaire(f);
            case "credit" -> credit(f);
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_IMPORT_TYPE", "Le format RH n'existe que pour le personnel, la paie et les crédits");
        };
    }

    private static Converti salaire(Feuille f) {
        String mat = col(f, "mat"), net = col(f, "00net");
        if (mat == null || net == null) throw manque("paie", "MAT, 00Net");
        String rappel = col(f, "00rappel"), af = colDebut(f, "09allocationsfamilialesentraide", "09allocationsfamiliales"), mut = col(f, "18retenuemutuelle"), ech = col(f, "ech");
        List<Rubrique> rub = new ArrayList<>();
        for (String c : f.colonnes()) {
            String n = ImportSpec.normalise(c);
            if (c.isBlank() || NON_RUBRIQUES.contains(n) || !Character.isDigit(c.charAt(0))) continue;
            int code = c.length() >= 2 && Character.isDigit(c.charAt(1)) ? Integer.parseInt(c.substring(0, 2)) : 99;
            String libelle = c.replaceFirst("^\\d+\\s*", "").replace('_', ' ').trim();
            rub.add(new Rubrique(c, c.length() > 40 ? c.substring(0, 40) : c, libelle.isEmpty() ? c : libelle, null, code <= 17 ? "gain" : "retenue"));
        }
        List<Map<String, String>> lignes = new ArrayList<>();
        for (Map<String, String> l : f.lignes()) {
            Map<String, String> m = new LinkedHashMap<>(l);
            m.put("matricule", l.getOrDefault(mat, "").toUpperCase());
            m.put("salaire_net", l.getOrDefault(net, ""));
            if (af != null) m.put("alloc_familiale", l.getOrDefault(af, ""));
            if (mut != null) m.put("retenue_mutuelle", l.getOrDefault(mut, ""));
            if (rappel != null) m.put("rappel", l.getOrDefault(rappel, ""));
            if (ech != null) m.put("echelon", l.getOrDefault(ech, ""));
            lignes.add(m);
        }
        List<String> cols = new ArrayList<>(f.colonnes());
        List<String> std = List.of("matricule", "salaire_net", "alloc_familiale", "retenue_mutuelle", "rappel", "echelon");
        cols.addAll(std);
        Map<String, String> id = new LinkedHashMap<>();
        for (String s : std) id.put(s, s);
        return new Converti(new Feuille(cols, lignes, f.numeros()), new Mapping(id, rub));
    }

    private static Converti credit(Feuille f) {
        String mat = col(f, "mat"), lib = col(f, "librubrique", "libellerubrique"), mens = col(f, "mensualite");
        if (mat == null || lib == null || mens == null) throw manque("prêts", "MAT, LIBELLE RUBRIQUE, MENSUALITE");
        String dossier = col(f, "numerodossier"), code = col(f, "coderubr"), octroye = col(f, "montantoctroye"), restant = col(f, "montrestant"), mois = col(f, "nbmoisrestant");
        List<Map<String, String>> lignes = new ArrayList<>();
        for (Map<String, String> l : f.lignes()) {
            Map<String, String> m = new LinkedHashMap<>(l);
            String lb = l.getOrDefault(lib, "");
            m.put("matricule", l.getOrDefault(mat, "").toUpperCase());
            m.put("banque", lb);
            String d = dossier == null ? "" : l.getOrDefault(dossier, "");
            m.put("num_dossier", d.isBlank() ? (code == null ? "" : l.getOrDefault(code, "")) : d);
            m.put("type_credit", ImportSpec.normalise(lb).startsWith("aos") ? "interne_AOS" : "bancaire");
            m.put("mensualite", l.getOrDefault(mens, ""));
            if (octroye != null) m.put("montant_global", l.getOrDefault(octroye, ""));
            if (restant != null) m.put("montant_restant", l.getOrDefault(restant, ""));
            if (mois != null) m.put("nb_mois_restants", l.getOrDefault(mois, ""));
            lignes.add(m);
        }
        List<String> std = List.of("matricule", "banque", "num_dossier", "type_credit", "mensualite", "montant_global", "montant_restant", "nb_mois_restants");
        List<String> cols = new ArrayList<>(f.colonnes());
        cols.addAll(std);
        Map<String, String> id = new LinkedHashMap<>();
        for (String s : std) id.put(s, s);
        return new Converti(new Feuille(cols, lignes, f.numeros()), new Mapping(id, List.of()));
    }

    /** Colonne dont l'en-tête, sans accents ni ponctuation, est l'un des noms donnés. */
    static String col(Feuille f, String... noms) {
        for (String c : f.colonnes()) {
            String n = ImportSpec.normalise(c);
            for (String x : noms) if (n.equals(x)) return c;
        }
        return null;
    }

    private static String colDebut(Feuille f, String... debuts) {
        for (String d : debuts) for (String c : f.colonnes()) if (ImportSpec.normalise(c).equals(d)) return c;
        return null;
    }

    private static ApiException manque(String fichier, String attendues) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "FORMAT_RH_INCONNU", "Ce fichier n'a pas le format RH attendu pour les " + fichier + " (colonnes attendues : " + attendues + ")");
    }
}
