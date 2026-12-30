package ma.entraide.tawassol.piecejointe;

import java.util.List;
import ma.entraide.tawassol.common.ApiException;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Téléchargement des documents partagés par lien signé (le jeton est de la forme « doc:ID »). */
@Service
public class FichierService {
    public record Fichier(Resource resource, String nom, String typeMime) {}

    private final StorageService storage;
    private final SignedLinkService links;
    private final JdbcTemplate jdbc;

    public FichierService(StorageService storage, SignedLinkService links, JdbcTemplate jdbc) {
        this.storage = storage; this.links = links; this.jdbc = jdbc;
    }

    public Fichier ouvrir(String token) {
        String id = links.verify(token).orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "INVALID_LINK", "Lien invalide ou expiré"));
        if (!id.startsWith("doc:")) throw ApiException.notFound();
        List<String[]> docs = jdbc.query("SELECT url_fichier, titre FROM document WHERE id = ? AND url_fichier IS NOT NULL", (rs, i) -> new String[]{rs.getString(1), rs.getString(2)}, id.substring(4));
        if (docs.isEmpty()) throw ApiException.notFound();
        Resource res = storage.open(docs.get(0)[0]);
        if (res == null) throw ApiException.notFound();
        return new Fichier(res, sanitize(docs.get(0)[1]) + ".pdf", "application/pdf");
    }

    static String sanitize(String name) {
        String n = name == null ? "fichier" : name.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[^\\p{L}\\p{N}._ -]", "_").trim();
        if (n.isEmpty()) n = "fichier";
        return n.length() > 190 ? n.substring(n.length() - 190) : n;
    }
}
