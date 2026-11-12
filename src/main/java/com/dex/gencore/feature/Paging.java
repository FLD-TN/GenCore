package com.dex.gencore.feature;

import java.util.List;

/** Pages of a list in the 35 content slots (or fewer per page). */
public final class Paging {

    private Paging() {
    }

    public static int pages(int size, int perPage) {
        return Math.max(1, (size + perPage - 1) / perPage);
    }

    public static <T> List<T> page(List<T> all, int page, int perPage) {
        int from = Math.max(0, page * perPage);
        if (from >= all.size()) return List.of();
        return all.subList(from, Math.min(all.size(), from + perPage));
    }
}
