package com.casegen.main.m01_sync.tpr.dto;

import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;

public record ReviewTaskDetail(ObjectNode issue, List<ObjectNode> improvements,
                               String reviewStatusLabel, Boolean inReviewScope) {
}
