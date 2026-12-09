package com.casegen.main.m01_sync.tpr.service.impl;

import com.casegen.main.m01_sync.tpr.client.TprApiClient;
import com.casegen.main.m01_sync.tpr.client.TprApiException;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskDetail;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskDetailPage;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskPage;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskQuery;
import com.casegen.main.m01_sync.tpr.service.ReviewTaskService;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

import static com.casegen.main.m01_sync.tpr.client.TprApiException.Kind.UPSTREAM_ERROR;

@Service
public class ReviewTaskServiceImpl implements ReviewTaskService {
    private static final Logger log = LoggerFactory.getLogger(ReviewTaskServiceImpl.class);

    private final TprApiClient api;

    public ReviewTaskServiceImpl(TprApiClient api) {
        this.api = api;
    }

    @Override
    public ReviewTaskPage queryReviewTasks(ReviewTaskQuery query) {
        ReviewTaskPage page = api.queryPage(Objects.requireNonNull(query, "query"));
        log.info("Review task page queried: page={}, pageSize={}, total={}",
                page.page(), page.pageSize(), page.total());
        return page;
    }

    @Override
    public ReviewTaskDetailPage queryReviewTaskDetails(ReviewTaskQuery query) {
        ReviewTaskPage page = queryReviewTasks(query);
        List<ReviewTaskDetailPage.Item> items = page.items().stream()
                .map(this::attachDetail)
                .toList();
        log.info("Review task detail page queried: page={}, pageSize={}, items={}",
                page.page(), page.pageSize(), items.size());
        return new ReviewTaskDetailPage(items, page.total(), page.page(), page.pageSize());
    }

    @Override
    public ReviewTaskDetail getReviewTask(String tprNo) {
        if (!isValidTprNo(tprNo)) {
            throw new IllegalArgumentException("A valid tprNo is required.");
        }
        ReviewTaskDetail detail = api.queryDetail(tprNo);
        log.info("Review task detail queried");
        return detail;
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
