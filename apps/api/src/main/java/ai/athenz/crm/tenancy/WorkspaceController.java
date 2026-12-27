package ai.athenz.crm.tenancy;

import ai.athenz.crm.HttpBoundary;
import ai.athenz.crm.tenancy.WorkspaceService.*;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.io.IOException;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/v1")
class WorkspaceController {
    record Session(String email,String csrf,List<Workspace> workspaces) {}
    record Created(UUID id) {}
    record Create(@NotBlank @Size(max=80) @Pattern(regexp="[^\\p{Cntrl}]+") String name) {}
    record Invite(@NotBlank @Email @Size(max=254) String email,@NotNull @Pattern(regexp="OWNER|ADMIN|MANAGER|REP|DELIVERY|READ_ONLY") String role) {}
    record Accept() {}

    private final WorkspaceService service;
    WorkspaceController(WorkspaceService service) {
        this.service = service;
    }

    private Principal principal(OidcUser user) {
        if (user == null || !Boolean.TRUE.equals(user.getEmailVerified()) || user.getEmail() == null
                || user.getEmail().isBlank() || user.getEmail().length()>254) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return new Principal(user.getIssuer().toString(),user.getSubject(),user.getEmail().toLowerCase(Locale.ROOT));
    }

    @GetMapping("/session")
    Session session(@AuthenticationPrincipal OidcUser user, CsrfToken token,
            @RequestParam(required=false) UUID after, @RequestParam(required=false) UUID focus) {
        Principal caller = principal(user);
        return new Session(caller.email(),token.getToken(),service.list(caller,after,focus));
    }

    @PostMapping("/workspaces")
    Created create(@AuthenticationPrincipal OidcUser user, @RequestBody @Valid Create body,
            @RequestHeader("Idempotency-Key") UUID key, @RequestAttribute UUID requestId) {
        return new Created(service.create(principal(user),body.name().strip(),key,requestId));
    }

    @GetMapping("/workspaces/{id}/members")
    List<Member> members(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id,
            @RequestParam(defaultValue="") @Size(max=254) String q, @RequestParam(required=false) UUID after) {
        return service.members(principal(user),id,q.toLowerCase(Locale.ROOT),after);
    }

    @PostMapping("/workspaces/{id}/members")
    Created invite(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id, @RequestBody @Valid Invite body,
            @RequestHeader("Idempotency-Key") UUID key, @RequestAttribute UUID requestId) {
        return new Created(service.invite(principal(user),id,body.email().toLowerCase(Locale.ROOT),Role.valueOf(body.role()),key,requestId));
    }

    @PostMapping("/workspaces/{id}/accept")
    Created accept(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id, @RequestBody Accept body,
            @RequestHeader("Idempotency-Key") UUID key, @RequestAttribute UUID requestId) {
        return new Created(service.accept(principal(user),id,key,requestId));
    }

    @DeleteMapping("/workspaces/{id}/members/{member}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id, @PathVariable UUID member,
            @RequestAttribute UUID requestId) {
        service.revoke(principal(user),id,member,requestId);
    }

    @ExceptionHandler(Exception.class)
    void handle(Exception e, HttpServletRequest req, HttpServletResponse res) throws IOException {
        int status = switch (e) {
            case DuplicateKeyException ignored -> 409;
            case org.springframework.http.converter.HttpMessageNotReadableException ignored -> 400;
            case org.springframework.web.method.annotation.MethodArgumentTypeMismatchException ignored -> 400;
            case ErrorResponse response -> response.getStatusCode().value();
            default -> 500;
        };
        if (status >= 500) org.slf4j.LoggerFactory.getLogger(getClass()).error("Request failed type={}",e.getClass().getSimpleName());
        HttpBoundary.error(req,res,status);
    }
}
