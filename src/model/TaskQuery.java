package model;

/**
 * Filtering / search / sorting / paging options. Every field is optional, which
 * makes it a natural fit for the Builder pattern. Values are stored raw and
 * validated by the service (so a bad priority becomes a 400, not a crash).
 */
public final class TaskQuery {
    public static final int DEFAULT_PAGE = 1;
    public static final int DEFAULT_PAGE_SIZE = 10;

    private final Boolean completed;
    private final String priority;
    private final String search;
    private final String sortBy;
    private final String order;
    private final int page;
    private final int pageSize;

    private TaskQuery(Builder b) {
        this.completed = b.completed;
        this.priority = b.priority;
        this.search = b.search;
        this.sortBy = b.sortBy;
        this.order = b.order;
        this.page = b.page;
        this.pageSize = b.pageSize;
    }

    public Boolean getCompleted() { return completed; }
    public String getPriority() { return priority; }
    public String getSearch() { return search; }
    public String getSortBy() { return sortBy; }
    public String getOrder() { return order; }
    public int getPage() { return page; }
    public int getPageSize() { return pageSize; }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private Boolean completed;
        private String priority;
        private String search;
        private String sortBy;
        private String order;
        private int page = DEFAULT_PAGE;
        private int pageSize = DEFAULT_PAGE_SIZE;

        public Builder completed(Boolean completed) { this.completed = completed; return this; }
        public Builder priority(String priority) { this.priority = priority; return this; }
        public Builder search(String search) { this.search = search; return this; }
        public Builder sortBy(String sortBy) { this.sortBy = sortBy; return this; }
        public Builder order(String order) { this.order = order; return this; }
        public Builder page(int page) { this.page = page; return this; }
        public Builder pageSize(int pageSize) { this.pageSize = pageSize; return this; }

        public TaskQuery build() { return new TaskQuery(this); }
    }
}
