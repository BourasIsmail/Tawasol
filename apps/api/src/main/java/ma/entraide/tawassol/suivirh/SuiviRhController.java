package ma.entraide.tawassol.suivirh;

import java.util.Map;
import ma.entraide.tawassol.security.AuthenticatedUser;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Mes congés et mes déplacements, générés par Suivi RH. Aucune donnée de congé n'est copiée dans la base ni écrite dans les journaux. */
@RestController
@RequestMapping("/api/v1/me")
public class SuiviRhController {
    private final SuiviRhService service;

    public SuiviRhController(SuiviRhService service) { this.service = service; }

    @GetMapping("/conges")
    public ResponseEntity<Map<String, Object>> conges(@AuthenticationPrincipal AuthenticatedUser u) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.conges(u));
    }

    @GetMapping("/conges/solde")
    public ResponseEntity<Map<String, Object>> solde(@AuthenticationPrincipal AuthenticatedUser u) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.solde(u));
    }

    @GetMapping("/deplacements")
    public ResponseEntity<Map<String, Object>> deplacements(@AuthenticationPrincipal AuthenticatedUser u) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.deplacements(u));
    }
}
