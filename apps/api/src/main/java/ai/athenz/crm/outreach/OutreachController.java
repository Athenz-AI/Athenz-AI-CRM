package ai.athenz.crm.outreach;

import ai.athenz.crm.outreach.OutreachService.*;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1")
class OutreachController {
    private final OutreachService service;
    OutreachController(OutreachService service) { this.service=service; }

    @GetMapping("/workspaces/{id}/outreach/{kind}/{record}")
    List<OutreachEvent> outreachHistory(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
                                        @PathVariable String kind,@PathVariable UUID record) {
        return service.history(Principal.from(user),id,kind,record);
    }

    @PostMapping("/workspaces/{id}/outreach/{kind}/{record}/opt-out")
    OutreachStatus recordOptOut(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable String kind,
                                @PathVariable UUID record,@RequestBody OptOut input,@RequestAttribute UUID requestId) {
        return service.optOut(Principal.from(user),id,kind,record,input,requestId);
    }

    @PostMapping("/workspaces/{id}/outreach/{kind}/{record}/restore")
    OutreachStatus restoreOutreach(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable String kind,
                                   @PathVariable UUID record,@RequestBody OutreachRestore input,@RequestAttribute UUID requestId) {
        return service.restore(Principal.from(user),id,kind,record,input,requestId);
    }
}
