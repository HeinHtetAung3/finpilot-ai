package com.finpilot.dashboard.api;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.finpilot.dashboard.application.WorkQueueService;
import com.finpilot.dashboard.application.WorkTaskService;
import com.finpilot.security.DemoPrincipal;

/** What waits for the current identity (docs/api-design.md §3.14). Read-only, for every identity. */
@RestController
@RequestMapping("/api/v1/work-queue")
public class WorkQueueController {

    private final WorkQueueService queue;
    private final WorkTaskService tasks;

    public WorkQueueController(WorkQueueService queue, WorkTaskService tasks) {
        this.queue = queue;
        this.tasks = tasks;
    }

    @GetMapping
    public WorkQueueService.WorkQueue queue(@AuthenticationPrincipal DemoPrincipal principal) {
        return queue.queue(principal);
    }

    /** The records behind the queue, one row each (the task list page). */
    @GetMapping("/tasks")
    public WorkTaskService.TaskList tasks(@AuthenticationPrincipal DemoPrincipal principal) {
        return tasks.tasks(principal);
    }
}
