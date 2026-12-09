package com.casegen.main.m01_sync.tpr.service;

import com.casegen.main.m01_sync.tpr.client.TprApiClient;
import com.casegen.main.m01_sync.tpr.client.TprApiException;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskDetail;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskDetailPage;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskPage;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskQuery;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

import static com.casegen.main.m01_sync.tpr.client.TprApiException.Kind.UPSTREAM_ERROR;

@Service
public class ReviewTaskService {
    private final TprApiClient api;

    public ReviewTaskService(TprApiClient api) {
        this.api = api;
    }

    public ReviewTaskPage queryReviewTasks(ReviewTaskQuery query) {
        return api.queryPage(Objects.requireNonNull(query, "query"));
    }

    public ReviewTaskDetailPage queryReviewTaskDetails(ReviewTaskQuery query) {
        ReviewTaskPage page = queryReviewTasks(query);
        List<ReviewTaskDetailPage.Item> items = page.items().stream()
                .map(this::attachDetail)
                .toList();
        return new ReviewTaskDetailPage(items, page.total(), page.page(), page.pageSize());
    }

    public ReviewTaskDetail getReviewTask(String tprNo) {
        if (!isValidTprNo(tprNo)) {
            throw new IllegalArgumentException("A valid tprNo is required.");
        }
        return api.queryDetail(tprNo);
    }

    private ReviewTaskDetailPage.Item attachDetail(ObjectNode task) {
        String tprNo = task.path("tprNo").textValue();
        if (!isValidTprNo(tprNo)) {
            throw new TprApiException(UPSTREAM_ERROR, "TPR API returned a review task without a valid tprNo.");
        }
        return new ReviewTaskDetailPage.Item(task, api.queryDetail(tprNo));
    }

    private static boolean isValidTprNo(String tprNo) {
        return tprNo != null && !tprNo.isBlank() && !".".equals(tprNo) && !"..".equals(tprNo);
    }
}
