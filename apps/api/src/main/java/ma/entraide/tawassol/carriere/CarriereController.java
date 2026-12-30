package ma.entraide.tawassol.carriere;

import java.util.List;
import java.util.Map;
import ma.entraide.tawassol.common.ApiException;
import ma.entraide.tawassol.security.AuthenticatedUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class CarriereController {
    private final CarriereService service;

    public CarriereController(CarriereService service) { this.service = service; }

    /** Ma carrière : chacun ne voit que la sienne. */
    @GetMapping("/me/carriere")
    public List<Map<String, Object>> maCarriere(@AuthenticationPrincipal AuthenticatedUser u) {
        if (u.personnelId() == null) throw new ApiException(HttpStatus.FORBIDDEN, "NO_PERSONNEL", "Ce compte n'est lié à aucun agent");
        return service.historique(u.personnelId());
    }
}
