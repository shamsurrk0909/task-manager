package model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One page of results plus the numbers a client needs to keep paging. */
public final class PagedResult<T> {
    private final List<T> items;
    private final int page;
    private final int pageSize;
    private final int totalItems;

    public PagedResult(List<T> items, int page, int pageSize, int totalItems) {
        this.items = Collections.unmodifiableList(new ArrayList<>(items));
        this.page = page;
        this.pageSize = pageSize;
        this.totalItems = totalItems;
    }

    public List<T> getItems() { return items; }
    public int getPage() { return page; }
    public int getPageSize() { return pageSize; }
    public int getTotalItems() { return totalItems; }

    public int getTotalPages() {
        return totalItems == 0 ? 0 : (totalItems + pageSize - 1) / pageSize;
    }
}
