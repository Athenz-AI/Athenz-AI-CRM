package ai.athenz.crm.leads;

import ai.athenz.crm.leads.LeadService.DuplicateCandidate;
import ai.athenz.crm.leads.LeadService.LeadCreated;
import ai.athenz.crm.leads.LeadService.LeadView;
import ai.athenz.crm.leads.LeadService.LeadMerged;
import ai.athenz.crm.leads.LeadService.MergeLead;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1")
class LeadController {
    private final LeadService service;

    LeadController(LeadService service) {
        this.service = service;
    }

    @PostMapping("/workspaces/{id}/leads")
    @ResponseStatus(HttpStatus.CREATED)
    LeadCreated createLead(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@RequestBody LeadDraft draft,
                           @RequestHeader("Idempotency-Key") UUID key,@RequestAttribute UUID requestId) {
        return service.create(Principal.from(user),id,draft,key,requestId);
    }

    @GetMapping("/workspaces/{id}/leads")
    List<LeadView> listLeads(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
                             @RequestParam(required=false) String after,
                             @RequestParam(defaultValue="ACTIVE") LeadService.State state,
                             @RequestParam(defaultValue="ALL") LeadService.Ownership ownership,
                             @RequestParam(defaultValue="25") int limit,jakarta.servlet.http.HttpServletResponse response) {
        return service.list(Principal.from(user),id,after,state,ownership,limit).send(response);
    }

    @GetMapping("/workspaces/{id}/leads/{lead}")
    LeadView getLead(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID lead) {
        return service.detail(Principal.from(user),id,lead);
    }

    @PatchMapping("/workspaces/{id}/leads/{lead}")
    LeadView editLead(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID lead,
                      @RequestBody LeadService.LeadEdit input,@RequestAttribute UUID requestId) {
        return service.edit(Principal.from(user),id,lead,input,requestId);
    }

    @PostMapping("/workspaces/{id}/leads/{lead}/archive")
    LeadView archiveLead(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID lead,
                         @RequestBody LeadService.LeadArchive input,@RequestAttribute UUID requestId) {
        return service.archive(Principal.from(user),id,lead,input,requestId);
    }

    @PatchMapping("/workspaces/{id}/leads/{lead}/permission")
    LeadView changePermission(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID lead,
                              @RequestBody LeadService.LeadPermission input,@RequestAttribute UUID requestId) {
        return service.changePermission(Principal.from(user),id,lead,input,requestId);
    }

    @GetMapping("/workspaces/{id}/leads/{lead}/candidates")
    List<DuplicateCandidate> leadCandidates(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID lead) {
        return service.candidates(Principal.from(user),id,lead);
    }

    @PostMapping("/workspaces/{id}/leads/{lead}/merge")
    LeadMerged mergeLead(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID lead,
                         @RequestBody MergeLead draft,@RequestHeader("Idempotency-Key") UUID key,
                         @RequestAttribute UUID requestId) {
        return service.merge(Principal.from(user),id,lead,draft,key,requestId);
    }

    record LeadError(String code, String message, UUID request_id, String field) {}

    @ExceptionHandler(InvalidLead.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    LeadError invalid(InvalidLead invalid,@RequestAttribute UUID requestId) {
        return new LeadError("INVALID_LEAD",invalid.getMessage(),requestId,invalid.field);
    }
}
