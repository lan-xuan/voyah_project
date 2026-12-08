package com.casegen.main.m01_sync.tpr.service;

import com.casegen.main.m01_sync.tpr.client.TprApiClient;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskDetail;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskPage;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskQuery;
import org.springframework.stereotype.Service;

import java.util.Objects;

@Service
public class ReviewTaskService {
    private final TprApiClient api;

    public ReviewTaskService(TprApiClient api) {
        this.api = api;
    }

    public ReviewTaskPage queryReviewTasks(ReviewTaskQuery query) {
        return api.queryPage(Objects.requireNonNull(query, "query"));
    }

    public ReviewTaskDetail getReviewTask(String tprNo) {
        if (tprNo == null || tprNo.isBlank() || ".".equals(tprNo) || "..".equals(tprNo)) {
            throw new IllegalArgumentException("A valid tprNo is required.");
        }
        return api.queryDetail(tprNo);
    }
}
