package com.casegen.main.m01_sync.tpr.dto;

import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;

public record ReviewTaskPage(List<ObjectNode> items, Long total, Integer page, Integer pageSize) {
}
