package com.casegen.main.m01_sync.tpr.service;

import com.casegen.main.m01_sync.tpr.dto.ReviewTaskDetail;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskDetailPage;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskPage;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskQuery;

public interface ReviewTaskService {
    ReviewTaskPage queryReviewTasks(ReviewTaskQuery query);

    ReviewTaskDetailPage queryReviewTaskDetails(ReviewTaskQuery query);

    ReviewTaskDetail getReviewTask(String tprNo);
}
