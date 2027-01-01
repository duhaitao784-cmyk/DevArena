package com.devarena.clienttask;

import java.util.List;
import java.util.UUID;

import com.devarena.conversation.vo.ConversationResponse;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("mysql")
@RequestMapping(value = "/api/v1/projects/{projectId}/client-tasks", produces = {"application/json", "application/*+json"})
public class ClientTaskController {

    private final ClientTaskService tasks;

    public ClientTaskController(ClientTaskService tasks) {
        this.tasks = tasks;
    }

    @GetMapping
    public ResponseEntity<List<ClientTask>> list(@PathVariable @Positive long projectId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tasks.list(projectId));
    }

    @PostMapping("/{taskId}/conversation")
    public ConversationResponse contact(@PathVariable @Positive long projectId, @PathVariable @Positive long taskId) {
        return tasks.contact(projectId, taskId);
    }

    public record Delivery(@NotNull UUID runId) {
        @JsonAnySetter
        void rejectUnknownField(String name, Object value) {
            throw new IllegalArgumentException("交付只接受验收编号");
        }
    }

    @PostMapping("/{taskId}/deliver")
    public ClientTask deliver(@PathVariable @Positive long projectId, @PathVariable @Positive long taskId,
                              @Valid @RequestBody Delivery body) {
        return tasks.deliver(projectId, taskId, body.runId());
    }
}
