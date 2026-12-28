package ai.athenz.crm.fields;

import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;

import static ai.athenz.crm.fields.FieldService.*;

@RestController
@RequestMapping("/v1")
class FieldController {
    private final FieldService service;

    FieldController(FieldService service) {
        this.service = service;
    }

    @GetMapping("/workspaces/{id}/fields/{kind}")
    List<FieldView> listFields(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable String kind) {
        return service.list(Principal.from(user),id,kind);
    }

    @PostMapping("/workspaces/{id}/fields/{kind}")
    @ResponseStatus(HttpStatus.CREATED)
    FieldView createField(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable String kind,
                          @RequestBody FieldDraft draft,@RequestHeader("Idempotency-Key") UUID key,
                          @RequestAttribute UUID requestId) {
        return service.create(Principal.from(user),id,kind,draft,key,requestId);
    }

    @PutMapping("/workspaces/{id}/fields/{kind}/{field}")
    FieldView editField(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable String kind,
                        @PathVariable UUID field,@RequestBody FieldEdit edit,@RequestAttribute UUID requestId) {
        return service.edit(Principal.from(user),id,kind,field,edit,requestId);
    }

    @GetMapping("/workspaces/{id}/fields/{kind}/records/{record}")
    List<FieldValue> getFieldValues(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
                                    @PathVariable String kind,@PathVariable UUID record) {
        return service.values(Principal.from(user),id,kind,record);
    }
}
