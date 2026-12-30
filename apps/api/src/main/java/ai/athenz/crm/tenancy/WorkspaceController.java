package ai.athenz.crm.tenancy;

import ai.athenz.crm.tenancy.WorkspaceService.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1")
class WorkspaceController {
    record Session(String email,String csrf,List<Workspace> workspaces,Features features,boolean canCreateWorkspaces) {}
    record Created(UUID id) {}
    record Create(@NotBlank @Size(max=80) @Pattern(regexp="[^\\p{Cntrl}]+") String name) {}
    record Invite(@NotBlank @Email @Size(max=254) String email,@NotNull @Pattern(regexp="OWNER|ADMIN|MANAGER|REP|DELIVERY|READ_ONLY") String role) {}
    record Accept() {}

    private final WorkspaceService service;
    private final Features features;
    WorkspaceController(WorkspaceService service,Features features) {
        this.service = service;
        this.features = features;
    }

    @GetMapping("/session")
    Session session(@AuthenticationPrincipal OidcUser user, CsrfToken token,
            @RequestParam(required=false) UUID after, @RequestParam(required=false) UUID focus) {
        Principal caller = Principal.from(user);
        return new Session(caller.email(),token.getToken(),service.list(caller,after,focus),features,service.canCreate(caller));
    }

    @PostMapping("/workspaces")
    Created create(@AuthenticationPrincipal OidcUser user, @RequestBody @Valid Create body,
            @RequestHeader("Idempotency-Key") UUID key, @RequestAttribute UUID requestId) {
        return new Created(service.create(Principal.from(user),body.name().strip(),key,requestId));
    }

    @PatchMapping("/workspaces/{id}")
    Workspace configureWorkspace(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id, @RequestBody WorkspaceSettings body,
            @RequestAttribute UUID requestId) {
        return service.configure(Principal.from(user),id,body,requestId);
    }

    @GetMapping("/workspaces/{id}/members")
    List<Member> members(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id,
            @RequestParam(defaultValue="") @Size(max=254) String q, @RequestParam(required=false) UUID after) {
        return service.members(Principal.from(user),id,q.toLowerCase(Locale.ROOT),after);
    }

    @PostMapping("/workspaces/{id}/members")
    Created invite(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id, @RequestBody @Valid Invite body,
            @RequestHeader("Idempotency-Key") UUID key, @RequestAttribute UUID requestId) {
        return new Created(service.invite(Principal.from(user),id,body.email().toLowerCase(Locale.ROOT),Role.valueOf(body.role()),key,requestId));
    }

    @PostMapping("/workspaces/{id}/accept")
    Created accept(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id, @RequestBody Accept body,
            @RequestHeader("Idempotency-Key") UUID key, @RequestAttribute UUID requestId) {
        return new Created(service.accept(Principal.from(user),id,key,requestId));
    }

    @DeleteMapping("/workspaces/{id}/members/{member}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id, @PathVariable UUID member,
            @RequestAttribute UUID requestId) {
        service.revoke(Principal.from(user),id,member,requestId);
    }

}
