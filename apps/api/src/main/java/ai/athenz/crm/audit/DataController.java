package ai.athenz.crm.audit;

import ai.athenz.crm.audit.DataService.*;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1")
class DataController {
    private final DataService service;
    DataController(DataService service) { this.service=service; }

    @PostMapping("/workspaces/{id}/exports/{kind}")
    ResponseEntity<byte[]> exportRecords(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable String kind,
            @RequestBody ExportRequest input,@RequestAttribute UUID requestId) {
        String csv=service.export(Principal.from(user),id,kind,input,requestId);
        return ResponseEntity.ok().contentType(new MediaType("text","csv",StandardCharsets.UTF_8))
            .header("Content-Disposition","attachment; filename=\"athenz-"+kind+".csv\"").header("X-Content-Type-Options","nosniff")
            .body(("\ufeff"+csv).getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/workspaces/{id}/audit")
    List<AuditEvent> auditEvents(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@RequestParam(required=false) String area,
            @RequestParam(required=false) String after,@RequestParam(defaultValue="50") int limit,HttpServletResponse response) {
        return service.events(Principal.from(user),id,area,after,limit).send(response);
    }
}
