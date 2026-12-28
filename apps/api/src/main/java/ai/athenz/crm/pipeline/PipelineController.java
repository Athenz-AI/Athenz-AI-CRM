package ai.athenz.crm.pipeline;

import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;

import static ai.athenz.crm.pipeline.PipelineService.*;

@RestController
@RequestMapping("/v1")
class PipelineController {
    private final PipelineService service;

    PipelineController(PipelineService service) {
        this.service = service;
    }

    @GetMapping("/workspaces/{id}/pipelines")
    List<PipelineView> listPipelines(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
                                     @RequestParam(required=false) UUID after) {
        return service.list(Principal.from(user),id,after);
    }

    @PostMapping("/workspaces/{id}/pipelines")
    @ResponseStatus(HttpStatus.CREATED)
    PipelineView createPipeline(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
                                @RequestBody PipelineDraft draft,@RequestHeader("Idempotency-Key") UUID key,
                                @RequestAttribute UUID requestId) {
        return service.create(Principal.from(user),id,draft,key,requestId);
    }

    @PutMapping("/workspaces/{id}/pipelines/{pipeline}")
    PipelineView editPipeline(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID pipeline,
                              @RequestBody PipelineEdit edit,@RequestAttribute UUID requestId) {
        return service.edit(Principal.from(user),id,pipeline,edit,requestId);
    }
}
