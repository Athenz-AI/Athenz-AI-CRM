package ai.athenz.crm.deals;

import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;

import static ai.athenz.crm.deals.DealService.*;

@RestController
@RequestMapping("/v1")
class DealController {
    private final DealService service;

    DealController(DealService service) { this.service = service; }

    @GetMapping("/workspaces/{id}/deals")
    List<DealView> listDeals(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
                             @RequestParam(defaultValue="ACTIVE") State state,
                             @RequestParam(defaultValue="ALL") Ownership ownership,
                             @RequestParam(defaultValue="25") int limit,
                             @RequestParam(required=false) String after,
                             @RequestParam(required=false) UUID pipelineId,
                             @RequestParam(required=false) UUID stageId,jakarta.servlet.http.HttpServletResponse response) {
        return service.list(Principal.from(user),id,state,ownership,limit,after,pipelineId,stageId).send(response);
    }

    @GetMapping("/workspaces/{id}/deals/{deal}")
    DealView getDeal(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID deal) {
        return service.detail(Principal.from(user),id,deal);
    }

    @GetMapping("/workspaces/{id}/deals/{deal}/history")
    List<DealHistory> dealHistory(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID deal,
                                  @RequestParam(required=false) Long after) {
        return service.history(Principal.from(user),id,deal,after);
    }

    @PostMapping("/workspaces/{id}/deals")
    @ResponseStatus(HttpStatus.CREATED)
    DealView createDeal(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
                        @RequestBody DealDraft draft,@RequestHeader("Idempotency-Key") UUID key,
                        @RequestAttribute UUID requestId) {
        return service.create(Principal.from(user),id,draft,key,requestId);
    }

    @PutMapping("/workspaces/{id}/deals/{deal}")
    DealView editDeal(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID deal,
                      @RequestBody DealEdit edit,@RequestAttribute UUID requestId) {
        return service.edit(Principal.from(user),id,deal,edit,requestId);
    }

    @PatchMapping("/workspaces/{id}/deals/{deal}")
    DealView moveDeal(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID deal,
                      @RequestBody DealMove move,@RequestAttribute UUID requestId) {
        return service.move(Principal.from(user),id,deal,move,requestId);
    }

    @PostMapping("/workspaces/{id}/deals/{deal}/archive")
    DealView archiveDeal(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID deal,
                         @RequestBody DealArchive input,@RequestAttribute UUID requestId) {
        return service.archive(Principal.from(user),id,deal,input.version(),requestId);
    }
}
