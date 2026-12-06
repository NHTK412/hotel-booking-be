package com.example.hotelbooking.util;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

public final class PaginationUtil {

    public static final int DEFAULT_PAGE_SIZE = 10;
    public static final int MAX_PAGE_SIZE = 50;

    private PaginationUtil() {
    }

    public static int clampPage(Integer page) {
        return (page == null || page < 0) ? 0 : page;
    }

    public static int clampSize(Integer size) {
        if (size == null || size <= 0) {
            return DEFAULT_PAGE_SIZE;
        }
        return Math.min(size, MAX_PAGE_SIZE);
    }

    public static Pageable of(Integer page, Integer size) {
        return PageRequest.of(clampPage(page), clampSize(size));
    }

    public static Pageable of(Integer page, Integer size, Sort sort) {
        return PageRequest.of(clampPage(page), clampSize(size), sort);
    }
}
