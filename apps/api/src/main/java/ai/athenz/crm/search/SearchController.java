package ai.athenz.crm.search;

import ai.athenz.crm.search.SearchService.*;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1")
class SearchController {
    private final SearchService service;
    SearchController(SearchService service) { this.service=service; }

    /** A POST keeps names and addresses out of URLs, browser history and proxy logs. */
    @PostMapping("/workspaces/{id}/search")
    List<SearchGroup> searchRecords(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@RequestBody SearchQuery query) {
        return service.search(Principal.from(user),id,query);
    }
}
