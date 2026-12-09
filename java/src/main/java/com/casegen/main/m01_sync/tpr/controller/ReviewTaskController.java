package com.casegen.main.m01_sync.tpr.controller;

import com.casegen.main.m01_sync.tpr.client.TprApiException;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskDetail;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskDetailPage;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskPage;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskQuery;
import com.casegen.main.m01_sync.tpr.service.ReviewTaskService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.HashMap;
import java.util.Map;

@RestController
@Profile("tpr-test")
@RequestMapping("/api/tpr")
public class ReviewTaskController {
    private final ReviewTaskService service;

    public ReviewTaskController(ReviewTaskService service) {
        this.service = service;
    }

    @GetMapping("/review-tasks")
    public ReviewTaskPage queryReviewTasks(@RequestParam(name = "page", defaultValue = "1") int page,
                                           @RequestParam(name = "pageSize", required = false) Integer pageSize,
                                           @RequestParam Map<String, String> parameters) {
        return service.queryReviewTasks(toReviewTaskQuery(page, pageSize, parameters));
    }

    @GetMapping("/review-tasks-detail")
    public ReviewTaskDetailPage queryReviewTaskDetails(@RequestParam(name = "page", defaultValue = "1") int page,
                                                       @RequestParam(name = "pageSize", required = false) Integer pageSize,
                                                       @RequestParam Map<String, String> parameters) {
        return service.queryReviewTaskDetails(toReviewTaskQuery(page, pageSize, parameters));
    }

    @GetMapping("/review-tasks/{tprNo}")
    public ReviewTaskDetail getReviewTask(@PathVariable("tprNo") String tprNo) {
        return service.getReviewTask(tprNo);
    }

    @ExceptionHandler({IllegalArgumentException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Map<String, Map<String, String>>> invalidQuery(Exception exception) {
        String message = exception instanceof MethodArgumentTypeMismatchException
                ? "page and pageSize must be integers." : exception.getMessage();
        return error(HttpStatus.BAD_REQUEST, "INVALID_QUERY", message);
    }

    @ExceptionHandler(TprApiException.class)
    public ResponseEntity<Map<String, Map<String, String>>> apiError(TprApiException exception) {
        HttpStatus status = switch (exception.kind()) {
            case NOT_CONFIGURED -> HttpStatus.SERVICE_UNAVAILABLE;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case TIMEOUT -> HttpStatus.GATEWAY_TIMEOUT;
            case UPSTREAM_ERROR -> HttpStatus.BAD_GATEWAY;
        };
        return error(status, exception.kind().name(), exception.getMessage());
    }

    private static ReviewTaskQuery toReviewTaskQuery(int page, Integer pageSize, Map<String, String> parameters) {
        Map<String, String> filters = new HashMap<>(parameters);
        filters.remove("page");
        filters.remove("pageSize");
        int size = pageSize == null ? ReviewTaskQuery.DEFAULT_PAGE_SIZE : pageSize;
        return new ReviewTaskQuery(page, size, filters);
    }

    private static ResponseEntity<Map<String, Map<String, String>>> error(
            HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(Map.of("error", Map.of("code", code, "message", message)));
    }
}
