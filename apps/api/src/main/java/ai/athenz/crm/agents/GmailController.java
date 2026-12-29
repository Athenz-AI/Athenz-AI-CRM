package ai.athenz.crm.agents;

import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import jakarta.servlet.http.HttpSession;
import java.net.URI;
import java.time.Instant;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static ai.athenz.crm.agents.GmailService.*;

@RestController
@RequestMapping("/v1")
class GmailController {
    private final GmailService mail;
    private final GoogleMail google;
    private record Pending(UUID tenant,Principal actor,String state,String verifier,Instant expires) {}
    record MailLink(String url) {}
    GmailController(GmailService mail,GoogleMail google){this.mail=mail;this.google=google;}

    @GetMapping("/workspaces/{id}/gmail")
    MailStatus mailbox(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id) {
        return mail.status(Principal.from(user),id);
    }
    @PostMapping("/workspaces/{id}/gmail/connect")
    MailLink connectMailbox(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,HttpSession session) throws Exception {
        var actor=Principal.from(user);
        if(!mail.status(actor,id).available()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var pending=new Pending(id,actor,UUID.randomUUID().toString(),UUID.randomUUID().toString()+UUID.randomUUID(),Instant.now().plusSeconds(600));
        session.setAttribute("gmail-auth",pending);
        return new MailLink(google.authorization(pending.state,pending.verifier));
    }
    @GetMapping("/gmail/callback")
    ResponseEntity<Void> gmailCallback(@AuthenticationPrincipal OidcUser user,HttpSession session,
            @RequestParam String state,@RequestParam String code) {
        var actor=Principal.from(user);
        Pending p;
        synchronized(session) {
            p=(Pending)session.getAttribute("gmail-auth");
            if(p==null||!p.actor.equals(actor)||!p.state.equals(state)||p.expires.isBefore(Instant.now()))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            session.removeAttribute("gmail-auth");
        }
        String encrypted=google.exchange(code,p.verifier,mail.binding(actor,p.tenant));
        mail.store(actor,p.tenant,encrypted);
        return ResponseEntity.status(303).location(URI.create("/?gmail=connected")).build();
    }
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @DeleteMapping("/workspaces/{id}/gmail")
    void disconnectMailbox(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,HttpSession session) {
        session.removeAttribute("gmail-auth");
        mail.remove(Principal.from(user),id);
    }
    @GetMapping("/workspaces/{id}/agents/{record}/{run}/email")
    Delivery delivery(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID record,@PathVariable UUID run) {
        return mail.delivery(Principal.from(user),id,record,run);
    }
    @PostMapping("/workspaces/{id}/agents/{record}/{run}/email")
    Delivery approveFollowUp(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID record,
                             @PathVariable UUID run,@RequestBody MailApproval approval) {
        return mail.approve(Principal.from(user),id,record,run,approval);
    }
}
