package ai.athenz.crm.leads;

import ai.athenz.crm.leads.ImportService.*;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/v1")
class ImportController {
    private final ImportService service;
    ImportController(ImportService service) { this.service=service; }

    /** The body is the CSV file itself. X-File-Name is percent-encoded UTF-8. */
    @PostMapping("/workspaces/{id}/imports")
    @ResponseStatus(HttpStatus.CREATED)
    ImportView uploadImport(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@RequestBody byte[] file,
            @RequestHeader("X-File-Name") String name,@RequestHeader("Idempotency-Key") UUID key,@RequestAttribute UUID requestId) {
        try { return service.upload(Principal.from(user),id,file,java.net.URLDecoder.decode(name.replace("+","%2B"),StandardCharsets.UTF_8),key,requestId); }
        catch(IllegalArgumentException encoding) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    }
    @GetMapping("/workspaces/{id}/imports")
    List<ImportView> listImports(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id) { return service.list(Principal.from(user),id); }

    @GetMapping("/workspaces/{id}/imports/{job}")
    ImportView getImport(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID job) { return service.detail(Principal.from(user),id,job); }

    @GetMapping("/workspaces/{id}/imports/{job}/rows")
    List<ImportRow> importRows(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID job,@RequestParam String state,
            @RequestParam(required=false) String after,@RequestParam(defaultValue="25") int limit,HttpServletResponse response) {
        return service.rows(Principal.from(user),id,job,state,after,limit).send(response);
    }
    @PostMapping("/workspaces/{id}/imports/{job}/check")
    ImportView checkImport(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID job,@RequestBody ImportMapping mapping) {
        return service.check(Principal.from(user),id,job,mapping);
    }
    @PostMapping("/workspaces/{id}/imports/{job}/start")
    ImportView startImport(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID job,@RequestBody ImportStart input) {
        return service.start(Principal.from(user),id,job,input);
    }
    @PostMapping("/workspaces/{id}/imports/{job}/cancel")
    ImportView cancelImport(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID job) { return service.cancel(Principal.from(user),id,job); }

    @PostMapping("/workspaces/{id}/imports/{job}/retry")
    ImportView retryImport(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID job) { return service.retry(Principal.from(user),id,job); }

    @ExceptionHandler(InvalidLead.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    LeadController.LeadError invalid(InvalidLead invalid,@RequestAttribute UUID requestId) {
        return new LeadController.LeadError("INVALID_LEAD",invalid.getMessage(),requestId,invalid.field);
    }
}
