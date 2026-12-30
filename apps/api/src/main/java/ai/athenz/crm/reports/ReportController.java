package ai.athenz.crm.reports;

import ai.athenz.crm.reports.ReportService.Dashboard;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1")
class ReportController {
    private final ReportService service;
    ReportController(ReportService service) { this.service=service; }

    @GetMapping("/workspaces/{id}/dashboard")
    Dashboard dashboard(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@RequestParam(defaultValue="30") int days) {
        return service.dashboard(Principal.from(user),id,days);
    }
}
