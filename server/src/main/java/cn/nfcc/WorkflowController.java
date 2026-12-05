package cn.nfcc;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import cn.nfcc.WorkflowModels.Checklist;
import cn.nfcc.WorkflowModels.Issue;
import cn.nfcc.WorkflowModels.IssueAction;
import cn.nfcc.WorkflowModels.PublishTask;
import cn.nfcc.WorkflowModels.ReportIssue;
import cn.nfcc.WorkflowModels.Statistics;
import cn.nfcc.WorkflowModels.Task;
import cn.nfcc.WorkflowModels.Todo;

@RestController
@RequestMapping("/api")
class WorkflowController {
    private final InspectionWorkflow inspections;
    private final HazardWorkflow hazards;
    private final WorkflowStatistics statistics;

    WorkflowController(InspectionWorkflow inspections, HazardWorkflow hazards, WorkflowStatistics statistics) {
        this.inspections = inspections;
        this.hazards = hazards;
        this.statistics = statistics;
    }

    @GetMapping("/tasks")
    List<Task> tasks(@RequestParam(name = "place", defaultValue = "") String place,
                     @RequestParam(name = "state", defaultValue = "") String state) {
        return inspections.list(place, state);
    }

    @GetMapping("/tasks/{id}")
    Task task(@PathVariable("id") String id) {
        return inspections.get(id);
    }

    @PostMapping("/tasks")
    Task publish(@RequestBody PublishTask command) {
        return inspections.publish(command);
    }

    @PutMapping("/tasks/{id}/checklist")
    Task checklist(@PathVariable("id") String id, @RequestBody Checklist command) {
        return inspections.save(id, command);
    }

    @GetMapping("/issues")
    List<Issue> issues(@RequestParam(name = "place", defaultValue = "") String place,
                       @RequestParam(name = "state", defaultValue = "") String state,
                       @RequestParam(name = "open", defaultValue = "false") boolean open,
                       @RequestParam(name = "late", defaultValue = "false") boolean late,
                       @RequestParam(name = "keyword", defaultValue = "") String keyword) {
        return hazards.list(place, state, open, late, keyword);
    }

    @GetMapping("/issues/{id}")
    Issue issue(@PathVariable("id") String id) {
        return hazards.get(id);
    }

    @PostMapping("/issues")
    Issue report(@RequestBody ReportIssue command) {
        return hazards.report(command);
    }

    @PostMapping("/issues/{id}/actions/{action}")
    Issue changeIssue(@PathVariable("id") String id, @PathVariable("action") String action, @RequestBody IssueAction command) {
        return hazards.change(id, action, command);
    }

    @GetMapping("/todos")
    List<Todo> todos() {
        return hazards.todos();
    }

    @GetMapping("/stats")
    List<Statistics> stats(@RequestParam(name = "place", defaultValue = "") String place) {
        return statistics.list(place);
    }
}
