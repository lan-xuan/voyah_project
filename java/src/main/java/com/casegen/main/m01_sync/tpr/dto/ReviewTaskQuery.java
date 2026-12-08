package com.casegen.main.m01_sync.tpr.dto;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public record ReviewTaskQuery(int page, int pageSize, Map<String, String> filters) {
    public static final int DEFAULT_PAGE_SIZE = 10;

    private static final Set<String> FILTERS = Set.of(
            "year", "statusGroup", "keyword", "responsibleUnit", "vehicleModel",
            "testArea", "feature", "selectedArea", "reviewCategory", "reviewLevel",
            "outflowAnalysis", "reviewProgress", "reviewTag", "reviewOwnerName",
            "rpTestManagerName", "reviewConfirmatorName", "isClosedLoop", "sortField", "sortOrder");
    private static final Map<String, Set<String>> ENUM_VALUES = Map.of(
            "statusGroup", Set.of("all", "software", "addedToReview", "needsReview"),
            "isClosedLoop", Set.of("true", "false"),
            "sortField", Set.of("tprIssueDate", "lastUpdatedAt", "tprNo"),
            "sortOrder", Set.of("asc", "desc"));

    public ReviewTaskQuery {
        if (page < 1 || pageSize < 1) {
            throw new IllegalArgumentException("page and pageSize must be positive integers.");
        }
        pageSize = Math.min(pageSize, 200);
        Map<String, String> accepted = new HashMap<>();
        Objects.requireNonNull(filters, "filters").forEach((name, value) -> {
            if (!FILTERS.contains(name)) {
                throw new IllegalArgumentException("Unsupported review task filter: " + name);
            }
            if (value != null && !value.isBlank()) {
                Set<String> allowed = ENUM_VALUES.get(name);
                if (allowed != null && !allowed.contains(value)) {
                    throw new IllegalArgumentException("Invalid filter value for " + name + ".");
                }
                accepted.put(name, value);
            }
        });
        filters = Map.copyOf(accepted);
    }

    public ReviewTaskQuery(int page, int pageSize) {
        this(page, pageSize, Map.of());
    }
}
