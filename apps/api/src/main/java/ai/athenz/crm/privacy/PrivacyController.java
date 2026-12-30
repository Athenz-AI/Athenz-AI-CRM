package ai.athenz.crm.privacy;

import ai.athenz.crm.privacy.PrivacyService.*;
import ai.athenz.crm.tenancy.WorkspaceService.*;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1")
class PrivacyController {
    private final PrivacyService service;
    PrivacyController(PrivacyService service) { this.service=service; }

    @PostMapping("/workspaces/{id}/erasures/{kind}/{record}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void erasePerson(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable String kind,@PathVariable UUID record,
            @RequestBody EraseRequest input,@RequestAttribute UUID requestId) {
        service.erase(Principal.from(user),id,kind,record,input,requestId);
    }
    @PutMapping("/workspaces/{id}/retention")
    Workspace setRetention(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@RequestBody RetentionRequest input,@RequestAttribute UUID requestId) {
        return service.retain(Principal.from(user),id,input,requestId);
    }
    @PostMapping("/workspaces/{id}/closure")
    Workspace closeWorkspace(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@RequestBody ClosureRequest input,@RequestAttribute UUID requestId) {
        return service.close(Principal.from(user),id,input,false,requestId);
    }
    @PostMapping("/workspaces/{id}/closure/cancel")
    Workspace cancelClosure(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@RequestBody ClosureRequest input,@RequestAttribute UUID requestId) {
        return service.close(Principal.from(user),id,input,true,requestId);
    }
    @GetMapping("/workspaces/{id}/usage")
    WorkspaceUse workspaceUse(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id) { return service.use(Principal.from(user),id); }

    @PostMapping("/workspaces/{id}/archive")
    ResponseEntity<byte[]> exportWorkspace(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@RequestAttribute UUID requestId) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/zip")).header("X-Content-Type-Options","nosniff")
            .header("Content-Disposition","attachment; filename=\"athenz-workspace.zip\"").body(service.export(Principal.from(user),id,requestId));
    }
}
