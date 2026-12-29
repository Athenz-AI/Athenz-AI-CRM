package ai.athenz.crm.customers;

import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;

import static ai.athenz.crm.customers.ConversionService.*;

@RestController
@RequestMapping("/v1")
class ConversionController {
    private final ConversionService service;

    ConversionController(ConversionService service) {
        this.service = service;
    }

    @GetMapping("/workspaces/{id}/leads/{lead}/conversion")
    ConversionView getConversion(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID lead) {
        return service.status(Principal.from(user),id,lead);
    }

    @PostMapping("/workspaces/{id}/leads/{lead}/qualification")
    ConversionView qualifyLead(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID lead,
                               @RequestBody Qualification draft,@RequestAttribute UUID requestId) {
        return service.qualify(Principal.from(user),id,lead,draft,requestId);
    }

    @PostMapping("/workspaces/{id}/leads/{lead}/conversion")
    @ResponseStatus(HttpStatus.CREATED)
    ConversionView convertLead(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID lead,
                               @RequestBody ConversionDraft draft,@RequestHeader("Idempotency-Key") UUID key,
                               @RequestAttribute UUID requestId) {
        return service.convert(Principal.from(user),id,lead,draft,key,requestId);
    }
}
