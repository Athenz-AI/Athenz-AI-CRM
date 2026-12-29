package ai.athenz.crm.agents;

import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;
import static ai.athenz.crm.agents.AgentService.*;

@RestController
@RequestMapping("/v1")
class AgentController {
    private final AgentService service;
    private final LocalVoice voice;
    private final LiveConversation live;
    AgentController(AgentService service,LocalVoice voice,LiveConversation live) {
        this.service=service; this.voice=voice; this.live=live;
    }

    @PostMapping("/workspaces/{id}/agents/{record}/{run}/conversation")
    LiveConversation.VoiceAnswer converse(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
            @PathVariable UUID record,@PathVariable UUID run,@RequestBody LiveConversation.VoiceTurn turn) {
        return live.respond(new Scope(Principal.from(user),id,record,Mode.VOICE),run,turn);
    }

    @GetMapping("/workspaces/{id}/agents")
    List<AgentActivity> agentActivity(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id) {
        return service.activity(Principal.from(user),id);
    }

    record AgentAudio(String wav) {}

    @PostMapping("/workspaces/{id}/agents/{record}/{run}/voice")
    AgentAudio renderVoice(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID record,
                           @PathVariable UUID run) {
        var scope=new Scope(Principal.from(user),id,record,Mode.VOICE);
        return new AgentAudio(voice.synthesize(service.script(scope,run)));
    }

    @GetMapping("/workspaces/{id}/agents/{record}")
    List<AgentRun> agentHistory(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,
                                @PathVariable UUID record,@RequestParam Mode mode) {
        return service.history(new Scope(Principal.from(user),id,record,mode));
    }

    @PostMapping("/workspaces/{id}/agents/{record}")
    AgentRun startAgent(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID record,
                        @RequestHeader("Idempotency-Key") UUID key,@RequestBody AgentRequest input) {
        return service.submit(new Scope(Principal.from(user),id,record,input.mode()),input,key);
    }

    @PostMapping("/workspaces/{id}/agents/{record}/{run}")
    AgentRun reviewAgent(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID record,
                         @PathVariable UUID run,@RequestBody AgentReview input) {
        return service.review(new Scope(Principal.from(user),id,record,input.mode()),run,input);
    }
}
