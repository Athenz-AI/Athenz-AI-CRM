package ai.athenz.crm.activity;

import ai.athenz.crm.activity.ActivityService.*;
import ai.athenz.crm.activity.TaskService.*;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1")
class ActivityController {
    private final ActivityService activities;
    private final TaskService tasks;
    ActivityController(ActivityService activities,TaskService tasks) { this.activities=activities; this.tasks=tasks; }

    @GetMapping("/workspaces/{id}/activities/{kind}/{record}")
    List<ActivityView> timeline(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable String kind,@PathVariable UUID record,
            @RequestParam(required=false) String after,@RequestParam(defaultValue="25") int limit,HttpServletResponse response) {
        return activities.timeline(Principal.from(user),id,kind,record,after,limit).send(response);
    }

    @PostMapping("/workspaces/{id}/activities/{kind}/{record}")
    @ResponseStatus(HttpStatus.CREATED)
    ActivityView addActivity(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable String kind,@PathVariable UUID record,
            @RequestBody ActivityDraft input,@RequestHeader("Idempotency-Key") UUID key,@RequestAttribute UUID requestId) {
        return activities.add(Principal.from(user),id,kind,record,input,key,requestId);
    }

    @GetMapping("/workspaces/{id}/tasks")
    List<TaskView> listTasks(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@RequestParam(defaultValue="OPEN") TaskService.Status status,
            @RequestParam(defaultValue="ALL") Due due,@RequestParam(defaultValue="MINE") Owner owner,@RequestParam(required=false) String kind,
            @RequestParam(required=false) UUID record,@RequestParam(required=false) String after,@RequestParam(defaultValue="25") int limit,
            HttpServletResponse response) {
        return tasks.list(Principal.from(user),id,status,due,owner,kind,record,after,limit).send(response);
    }

    @GetMapping("/workspaces/{id}/task-counts")
    TaskCounts taskCounts(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@RequestParam(defaultValue="MINE") Owner owner) {
        return tasks.counts(Principal.from(user),id,owner);
    }

    @GetMapping("/workspaces/{id}/assignees")
    List<Assignee> taskAssignees(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id) {
        return tasks.assignees(Principal.from(user),id);
    }

    @PostMapping("/workspaces/{id}/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    TaskView createTask(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@RequestBody TaskDraft input,
            @RequestHeader("Idempotency-Key") UUID key,@RequestAttribute UUID requestId) {
        return tasks.create(Principal.from(user),id,input,key,requestId);
    }

    @GetMapping("/workspaces/{id}/tasks/{task}")
    TaskView getTask(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID task) {
        return tasks.detail(Principal.from(user),id,task);
    }

    @PutMapping("/workspaces/{id}/tasks/{task}")
    ResponseEntity<TaskView> editTask(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID task,
            @RequestBody TaskEdit input,@RequestAttribute UUID requestId) {
        var view=tasks.edit(Principal.from(user),id,task,input,requestId);
        return view==null?ResponseEntity.noContent().build():ResponseEntity.ok(view);
    }

    @PatchMapping("/workspaces/{id}/tasks/{task}")
    TaskView moveTask(@AuthenticationPrincipal OidcUser user,@PathVariable UUID id,@PathVariable UUID task,
            @RequestBody TaskMove input,@RequestAttribute UUID requestId) {
        return tasks.move(Principal.from(user),id,task,input,requestId);
    }
}
