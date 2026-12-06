package com.aquasmart.common.api;

/**
 * Upper bounds shared by every paginated endpoint, so that a malicious or
 * careless client cannot request an unbounded result set.
 */
public final class PaginationLimits {

    public static final int DEFAULT_PAGE_SIZE = 50;
    public static final int MAX_PAGE_SIZE = 500;

    private PaginationLimits() {
    }
}
