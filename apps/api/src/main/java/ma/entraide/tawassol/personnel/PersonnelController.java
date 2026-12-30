package ma.entraide.tawassol.personnel;

import ma.entraide.tawassol.security.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Fiche de l'utilisateur connecté. Chacun ne voit que ses propres données personnelles. */
@RestController
@RequestMapping("/api/v1")
public class PersonnelController {
    private final PersonnelRepository repo;

    public PersonnelController(PersonnelRepository repo) { this.repo = repo; }

    @GetMapping("/me")
    public MeDto me(@AuthenticationPrincipal AuthenticatedUser user) {
        PersonnelDto p = user.personnelId() == null ? null : repo.findById(user.personnelId()).map(PersonnelDto::detail).orElse(null);
        return new MeDto(user.userId(), user.role().db(), user.mustChangePassword(), p);
    }

    public record MeDto(String userId, String role, boolean mustChangePassword, PersonnelDto personnel) {}
}
