package ai.athenz.crm.customers;

import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;

import static ai.athenz.crm.customers.CustomerData.*;
import static ai.athenz.crm.customers.CustomerService.*;
import static ai.athenz.crm.customers.CustomerService.Kind.*;

@RestController
@RequestMapping("/v1")
class CustomerController {
    private final CustomerService service;

    CustomerController(CustomerService service) { this.service = service; }

    @PostMapping("/workspaces/{id}/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    CustomerCreated createAccount(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
                                  @RequestBody AccountDraft draft,@RequestHeader("Idempotency-Key") UUID key,
                                  @RequestAttribute UUID requestId) {
        return service.create(Principal.from(user),id,ACCOUNT,draft.unassigned(),draft::profile,draft.customFields(),key,requestId);
    }

    @GetMapping("/workspaces/{id}/accounts")
    List<AccountView> listAccounts(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
                                   @RequestParam(defaultValue="ACTIVE") State state,
                                   @RequestParam(defaultValue="ALL") Ownership ownership,
                                   @RequestParam(defaultValue="25") int limit,
                                   @RequestParam(required=false) String after,jakarta.servlet.http.HttpServletResponse response) {
        return service.list(Principal.from(user),id,ACCOUNT,AccountView.class,state,ownership,limit,after).send(response);
    }

    @GetMapping("/workspaces/{id}/accounts/{record}")
    AccountView getAccount(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID record) {
        return service.detail(Principal.from(user),id,ACCOUNT,AccountView.class,record);
    }

    @PutMapping("/workspaces/{id}/accounts/{record}")
    AccountView editAccount(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID record,
                            @RequestBody AccountEdit draft,@RequestAttribute UUID requestId) {
        return service.edit(Principal.from(user),id,ACCOUNT,AccountView.class,record,draft.version(),draft::profile,draft.customFields(),requestId);
    }

    @PostMapping("/workspaces/{id}/accounts/{record}/archive")
    AccountView archiveAccount(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID record,
                               @RequestBody RecordArchive draft,@RequestAttribute UUID requestId) {
        return service.archive(Principal.from(user),id,ACCOUNT,AccountView.class,record,draft.version(),requestId);
    }

    @PostMapping("/workspaces/{id}/contacts")
    @ResponseStatus(HttpStatus.CREATED)
    CustomerCreated createContact(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
                                  @RequestBody ContactDraft draft,@RequestHeader("Idempotency-Key") UUID key,
                                  @RequestAttribute UUID requestId) {
        return service.create(Principal.from(user),id,CONTACT,draft.unassigned(),draft::profile,draft.customFields(),key,requestId);
    }

    @GetMapping("/workspaces/{id}/contacts")
    List<ContactView> listContacts(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
                                   @RequestParam(defaultValue="ACTIVE") State state,
                                   @RequestParam(defaultValue="ALL") Ownership ownership,
                                   @RequestParam(defaultValue="25") int limit,
                                   @RequestParam(required=false) String after,jakarta.servlet.http.HttpServletResponse response) {
        return service.list(Principal.from(user),id,CONTACT,ContactView.class,state,ownership,limit,after).send(response);
    }

    @GetMapping("/workspaces/{id}/contacts/{record}")
    ContactView getContact(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID record) {
        return service.detail(Principal.from(user),id,CONTACT,ContactView.class,record);
    }

    @PutMapping("/workspaces/{id}/contacts/{record}")
    ContactView editContact(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID record,
                            @RequestBody ContactEdit draft,@RequestAttribute UUID requestId) {
        return service.edit(Principal.from(user),id,CONTACT,ContactView.class,record,draft.version(),draft::profile,draft.customFields(),requestId);
    }

    @PostMapping("/workspaces/{id}/contacts/{record}/archive")
    ContactView archiveContact(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID record,
                               @RequestBody RecordArchive draft,@RequestAttribute UUID requestId) {
        return service.archive(Principal.from(user),id,CONTACT,ContactView.class,record,draft.version(),requestId);
    }

    @GetMapping("/workspaces/{id}/contacts/{record}/candidates")
    List<ContactCandidate> contactCandidates(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID record) {
        return service.candidates(Principal.from(user),id,record);
    }

    record CustomerError(String code,String message,UUID request_id,String field) {}

    @ExceptionHandler(InvalidCustomer.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    CustomerError invalid(InvalidCustomer invalid,@RequestAttribute UUID requestId) {
        return new CustomerError("INVALID_CUSTOMER",invalid.getMessage(),requestId,invalid.field);
    }
}
