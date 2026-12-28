package ai.athenz.crm.access;

import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;

import static ai.athenz.crm.access.AccessService.*;

@RestController
@RequestMapping("/v1")
class AccessController {
    private final AccessService service;

    AccessController(AccessService service) {
        this.service = service;
    }

    @GetMapping("/workspaces/{id}/teams")
    List<TeamView> listTeams(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
                            @RequestParam(required=false) UUID after) {
        return service.listTeams(Principal.from(user),id,after);
    }

    @PostMapping("/workspaces/{id}/teams")
    @ResponseStatus(HttpStatus.CREATED)
    TeamView createTeam(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
                        @RequestBody TeamDraft draft,@RequestHeader("Idempotency-Key") UUID key,
                        @RequestAttribute UUID requestId) {
        return service.createTeam(Principal.from(user),id,draft,key,requestId);
    }

    @PutMapping("/workspaces/{id}/teams/{team}")
    TeamView editTeam(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID team,
                      @RequestBody TeamEdit edit,@RequestAttribute UUID requestId) {
        return service.editTeam(Principal.from(user),id,team,edit,requestId);
    }

    @GetMapping("/workspaces/{id}/access/{kind}/{record}")
    RecordAccess getRecordAccess(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
                                 @PathVariable String kind,@PathVariable UUID record) {
        return service.getAccess(Principal.from(user),id,kind,record);
    }

    @PutMapping("/workspaces/{id}/access/{kind}/{record}")
    RecordAccess editRecordAccess(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
                                  @PathVariable String kind,@PathVariable UUID record,
                                  @RequestBody RecordAccess edit,@RequestAttribute UUID requestId) {
        return service.editAccess(Principal.from(user),id,kind,record,edit,requestId);
    }
}
