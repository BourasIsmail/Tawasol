package ma.entraide.tawassol.piecejointe;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class FichierController {
    private final FichierService service;

    public FichierController(FichierService service) { this.service = service; }

    /** Téléchargement par lien signé, sans jeton Bearer : la signature et l'expiration font foi. */
    @GetMapping("/fichiers/{token}")
    public ResponseEntity<org.springframework.core.io.Resource> fichier(@PathVariable String token) {
        FichierService.Fichier f = service.ouvrir(token);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(f.nom()).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(f.typeMime()))
                .body(f.resource());
    }
}
